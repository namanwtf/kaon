package io.github.namanwtf.kaon.ime.swipe

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * Keeps a native crash of the swipe model from ever repeating, and from happening where it hurts.
 *
 * The neural swipe encoder runs in ONNX Runtime, native code. A Java `try`/`catch` cannot stop a native crash (a SIGILL
 * from an instruction the phone lacks, a SIGSEGV): it ends the whole process, which is the keyboard and Kaon's own settings
 * app together. Swipe typing is optional and has a model-free fallback ([io.github.namanwtf.kaon.swipe.SwipeEngine.geometricOnly]),
 * so the rule is: never take the keyboard down for it.
 *
 *  - [mayUseNeural] is false on a CPU that advertises the ARM scalable matrix extension ([CpuFeatures.hasSme]): the ONNX
 *    Runtime build in the app carries matrix kernels for it (KleidiAI SME/SME2) that it picks by CPU feature and that no
 *    emulator can run, so they have never been seen working here.
 *  - The first time the model is created on a device is guarded by a sentinel written (synchronously) before and cleared
 *    after. If the process dies in between, the sentinel is still there at the next start and the neural model is switched
 *    off on that device for as long as the verdict holds (see below): one bad start, then geometric swipe typing, never a loop.
 *  - Until the model has run once without dying ([proven]), the keyboard does not build it when it shows, only when a
 *    swipe actually needs it, so the model can no longer be what crashes the keyboard as it opens (onboarding's text box).
 *  - A process ended from outside during the first use (low memory, the user; Android 11+ says so) is no crash and the
 *    model gets another try, but only [PersistentNeuralGuard.MAX_OUTSIDE_KILLS] times in a row: a phone without the memory
 *    for the model would otherwise load it and be killed for ever. The count starts over once a first use comes back.
 *  - The verdict is not for ever: it is remembered together with the app's version code and the phone's build fingerprint,
 *    and when either differs from what was stored (a new Kaon release that may have fixed the cause, or a system update)
 *    the sentinel, the "disabled" verdict and "proven" are cleared, so the model gets one new try. [status] says why the
 *    model is off, for the settings screen.
 *
 * This lowers the risk; it cannot remove it: a first start on a phone whose crash the CPU check does not predict still
 * costs one process death, at the first swipe.
 */
interface NeuralGuard {
    /** May the neural model be created now? */
    fun mayUseNeural(): Boolean

    /** Why the model is off on this phone, or [NeuralStatus.AVAILABLE]. Cheap after the first call. */
    fun status(): NeuralStatus = if (mayUseNeural()) NeuralStatus.AVAILABLE else NeuralStatus.CPU_UNSUPPORTED

    /** True once the model has been created and run on this device without the process dying. */
    val proven: Boolean

    /** Called right before the model is created for the first time (no-op once [proven]); must be durable on return. */
    fun beginFirstUse()

    /** Called after the first use came back (no-op once [proven]); [ran] says the model really produced output. */
    fun endFirstUse(ran: Boolean)
}

enum class NeuralStatus {
    AVAILABLE,

    /** The CPU advertises an instruction set the model's native code is not trusted with. */
    CPU_UNSUPPORTED,

    /** The process died while the model was created on this phone, with this version of Kaon and this system build. */
    DISABLED_AFTER_CRASH,
}

/** No guarding: tests and tools. */
object OpenNeuralGuard : NeuralGuard {
    override fun mayUseNeural() = true
    override val proven = true
    override fun beginFirstUse() {}
    override fun endFirstUse(ran: Boolean) {}
}

/** The few bits [PersistentNeuralGuard] keeps; [commit] must be synchronous. */
interface GuardState {
    /** What the verdict below was reached under: the app's version code and the phone's build fingerprint. */
    var stamp: String?
    var attempting: Boolean
    var disabled: Boolean
    var proven: Boolean
    /** Processes in a row that were ended from outside (not a crash) during a first use; see [PersistentNeuralGuard]. */
    var outsideKills: Int
}

class PersistentNeuralGuard(
    private val state: GuardState,
    private val cpuHasSme: () -> Boolean,
    /** The app's version code and the system's build fingerprint, joined: a verdict is only valid for the same stamp. */
    private val stamp: String,
    /** One line about what the guard decided; no user data, ever. Android's log in the app. */
    private val note: (String) -> Unit = {},
    /**
     * How this process ended last time, asked only when a sentinel was left over ([ProcessExits]): a kill that is not a crash
     * (low memory, the user swiping the app away) does not switch the model off. [LastExit.UNKNOWN] (before Android 11, or no
     * record) keeps the old rule: the sentinel alone switches it off.
     */
    private val lastExit: () -> LastExit = { LastExit.UNKNOWN },
) : NeuralGuard {

    private var recovered = false

    /**
     * A sentinel left over from an earlier run means that run died while creating the model. It is read once per guard, and
     * there must be one guard per process and state (see [NeuralGuards.get], `VoiceEngineGuard.get`): a second guard over the
     * same state would take a first use that is under way in this process for a leftover and switch the model off.
     */
    @Synchronized
    private fun recover() {
        if (recovered) return
        recovered = true
        if (state.stamp != stamp) {
            // a new release or a system update: earlier verdicts (and a sentinel left by an older build) no longer count
            state.attempting = false
            state.disabled = false
            state.proven = false
            state.outsideKills = 0
            state.stamp = stamp
        }
        if (state.attempting) {
            val exit = runCatching(lastExit).getOrDefault(LastExit.UNKNOWN)
            val kills = if (exit == LastExit.NOT_A_CRASH) state.outsideKills + 1 else 0
            if (exit == LastExit.NOT_A_CRASH && kills < MAX_OUTSIDE_KILLS) {
                // killed from outside (low memory, the user, an update): the next use is again a guarded first use
                state.outsideKills = kills
                note("the process was ended from outside during the first use; the model gets another try")
            } else {
                // a crash, or killed from outside during the first use several times in a row (a phone without the memory
                // for the model would load it and be killed for ever): the same "stopped working" verdict, with Try again
                state.disabled = true
                if (state.outsideKills != 0) state.outsideKills = 0
                note(
                    if (exit == LastExit.NOT_A_CRASH) "neural model switched off: the process was ended from outside $kills times in a row while it was used first"
                    else "neural model switched off: the process died while it was created last time",
                )
            }
            state.attempting = false
        }
    }

    /**
     * Whether the model is off after a crash, as far as the stored verdict says, without reading the sentinel: for screens that
     * only show the verdict (they must never turn a first use that is running in this process into a verdict). A sentinel left
     * by a dead process is turned into a verdict by the next real use ([status], at the next field), and the screens show it then.
     */
    @Synchronized
    fun storedVerdictOff(): Boolean = state.stamp == stamp && state.disabled

    /**
     * "Try again": forgets the verdict, the sentinel and the proof; the next use is again a guarded first use. The stamp is
     * written, so that a crash in that next use is not taken for a leftover of an older build. Synchronous (small commits).
     */
    @Synchronized
    fun forget() {
        recovered = true
        state.attempting = false
        state.disabled = false
        state.proven = false
        state.outsideKills = 0
        state.stamp = stamp
    }

    @Synchronized
    override fun status(): NeuralStatus {
        recover()
        if (state.disabled) return NeuralStatus.DISABLED_AFTER_CRASH
        if (cpuHasSme()) {
            if (!smeNoted) note("neural swipe model not used: this CPU has the scalable matrix extension")
            smeNoted = true
            return NeuralStatus.CPU_UNSUPPORTED
        }
        return NeuralStatus.AVAILABLE
    }

    override fun mayUseNeural(): Boolean = status() == NeuralStatus.AVAILABLE

    private var smeNoted = false

    override val proven: Boolean
        @Synchronized get() {
            recover()
            return state.proven && !state.disabled
        }

    @Synchronized
    override fun beginFirstUse() {
        recover()
        if (state.proven) return
        state.attempting = true
    }

    @Synchronized
    override fun endFirstUse(ran: Boolean) {
        if (!state.attempting) return
        if (ran) {
            state.proven = true
            note("neural swipe model ran")
        }
        // the load and the use came back without the process dying: earlier kills from outside were not in a row
        if (state.outsideKills != 0) state.outsideKills = 0
        state.attempting = false
    }

    companion object {
        /** Kills from outside during a first use, in a row, after which the model is switched off as after a crash. */
        const val MAX_OUTSIDE_KILLS = 3
    }
}

/** [GuardState] in its own preferences file, written with `commit()` so that it survives the process being killed next. */
class PrefsGuardState(private val prefs: SharedPreferences) : GuardState {
    override var stamp: String?
        get() = prefs.getString(STAMP, null)
        set(value) { prefs.edit().putString(STAMP, value).commit() }
    override var attempting: Boolean
        get() = prefs.getBoolean(ATTEMPTING, false)
        set(value) { prefs.edit().putBoolean(ATTEMPTING, value).commit() }
    override var disabled: Boolean
        get() = prefs.getBoolean(DISABLED, false)
        set(value) { prefs.edit().putBoolean(DISABLED, value).commit() }
    override var proven: Boolean
        get() = prefs.getBoolean(PROVEN, false)
        set(value) { prefs.edit().putBoolean(PROVEN, value).commit() }
    override var outsideKills: Int
        get() = prefs.getInt(OUTSIDE_KILLS, 0)
        set(value) { prefs.edit().putInt(OUTSIDE_KILLS, value).commit() }

    companion object {
        const val FILE = "kaon_neural_guard"
        private const val STAMP = "stamp"
        private const val ATTEMPTING = "attempting"
        private const val DISABLED = "disabled"
        private const val PROVEN = "proven"
        private const val OUTSIDE_KILLS = "outside_kills"
    }
}

/** What the CPU says it can do. */
object CpuFeatures {
    /**
     * True when the `Features` line of `/proc/cpuinfo` (arm64) lists the scalable matrix extension: `sme`, `sme2`, `smei16i32`,
     * `smef64f64` and the like: every feature word that starts with `sme`. Case-insensitive.
     */
    fun hasSme(cpuinfo: String): Boolean {
        for (line in cpuinfo.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val key = line.substring(0, colon).trim()
            if (!key.equals("Features", ignoreCase = true)) continue
            for (word in line.substring(colon + 1).trim().split(' ', '\t')) {
                if (word.startsWith("sme", ignoreCase = true)) return true
            }
        }
        return false
    }

    /** [deviceHasSme] for `/proc/cpuinfo`, read once per process (a CPU does not change). */
    val device: Boolean by lazy { deviceHasSme() }

    /** [hasSme] for this device. Unreadable means "unknown", which counts as no SME (the sentinel still guards the first use). */
    fun deviceHasSme(file: File = File("/proc/cpuinfo")): Boolean =
        try {
            hasSme(file.readText())
        } catch (_: Exception) {
            false
        }
}

/** How the process ended the last time, as far as it matters to [PersistentNeuralGuard]. */
enum class LastExit {
    /** A crash: Java or native, a fatal signal, a hang that Android ended, or a failed start. */
    CRASH,

    /** Ended from outside without a fault of its own: low memory, the user, an update, a permission change. */
    NOT_A_CRASH,

    /** Not known (Android 10 and older, or no record): treated as a crash, as before. */
    UNKNOWN,
}

/**
 * Why this process ended last time, from Android's own record (`ActivityManager.getHistoricalProcessExitReasons`, Android 11+).
 * Read only when a guard finds a sentinel left over, so at most once per process start, never on a hot path.
 */
object ProcessExits {
    // android.app.ApplicationExitInfo reasons (literals, so that this file compiles the same for every API level)
    private const val REASON_SIGNALED = 2
    private const val REASON_CRASH = 4
    private const val REASON_CRASH_NATIVE = 5
    private const val REASON_ANR = 6
    private const val REASON_INITIALIZATION_FAILURE = 7

    // fatal signals of a native fault: SIGILL, SIGTRAP, SIGABRT, SIGBUS, SIGFPE, SIGSEGV
    private val FAULT_SIGNALS = intArrayOf(4, 5, 6, 7, 8, 11)

    /**
     * The verdict for one exit record. A crash is a Java or native crash, a fatal fault signal, an ANR (a model that hangs would
     * hang again) and a failed start; everything else (low memory, the user, an update, a plain SIGKILL...) is not.
     */
    fun classify(reason: Int, status: Int): LastExit = when (reason) {
        REASON_CRASH, REASON_CRASH_NATIVE, REASON_ANR, REASON_INITIALIZATION_FAILURE -> LastExit.CRASH
        REASON_SIGNALED -> if (status in FAULT_SIGNALS) LastExit.CRASH else LastExit.NOT_A_CRASH
        0 -> LastExit.UNKNOWN // REASON_UNKNOWN
        else -> LastExit.NOT_A_CRASH
    }

    /** One exit record: the process it was for, why it ended and its status (the signal for SIGNALED). Newest first. */
    class Record(val processName: String?, val reason: Int, val status: Int)

    /** The verdict for the newest record of [processName] in [records] (newest first); UNKNOWN when there is none. */
    fun lastExitOf(records: List<Record>, processName: String?): LastExit {
        val r = records.firstOrNull { processName == null || it.processName == processName } ?: return LastExit.UNKNOWN
        return classify(r.reason, r.status)
    }

    /** Android's records for this app (empty before Android 11 or when they cannot be read). */
    @SuppressLint("NewApi") // guarded by sdk, which is Build.VERSION.SDK_INT outside tests
    fun records(context: Context, sdk: Int = android.os.Build.VERSION.SDK_INT): List<Record> {
        if (sdk < android.os.Build.VERSION_CODES.R) return emptyList()
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return emptyList()
            am.getHistoricalProcessExitReasons(context.packageName, 0, MAX_RECORDS).map { Record(it.processName, it.reason, it.status) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** How this process (by name) ended last time, for [PersistentNeuralGuard]'s `lastExit`. */
    fun reader(context: Context, sdk: Int = android.os.Build.VERSION.SDK_INT): () -> LastExit = {
        val app = context.applicationContext ?: context
        lastExitOf(records(app, sdk), processName(sdk) ?: app.packageName)
    }

    @SuppressLint("NewApi") // guarded by sdk, which is Build.VERSION.SDK_INT outside tests
    private fun processName(sdk: Int): String? =
        if (sdk >= android.os.Build.VERSION_CODES.P) runCatching { android.app.Application.getProcessName() }.getOrNull() else null

    private const val MAX_RECORDS = 8
}

object NeuralGuards {
    /** The app's version code and the system's build fingerprint: what a verdict about the model is valid for. */
    @Suppress("DEPRECATION")
    fun stampOf(context: Context): String {
        val code = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        } catch (_: Exception) {
            -1L
        }
        return "$code|${android.os.Build.FINGERPRINT}"
    }

    @Volatile
    private var instance: NeuralGuard? = null

    /** Replaces the process's guard (tests); null puts the real one back on the next [get]. */
    @androidx.annotation.VisibleForTesting
    internal fun install(guard: NeuralGuard?) {
        instance = guard
    }

    fun get(context: Context): NeuralGuard = instance ?: synchronized(this) {
        // never kept when made before the first unlock (its state would be a file in memory, see AppStorage)
        val keep = io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)
        instance ?: PersistentNeuralGuard(
            PrefsGuardState(io.github.namanwtf.kaon.directboot.AppStorage.prefs(context, PrefsGuardState.FILE)),
            cpuHasSme = { CpuFeatures.device },
            stamp = stampOf(context.applicationContext),
            note = { android.util.Log.i("KaonSwipe", it) },
            lastExit = ProcessExits.reader(context.applicationContext),
        ).also { if (keep) instance = it }
    }
}
