package io.github.namanwtf.kaon.ime.swipe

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
}

class PersistentNeuralGuard(
    private val state: GuardState,
    private val cpuHasSme: () -> Boolean,
    /** The app's version code and the system's build fingerprint, joined: a verdict is only valid for the same stamp. */
    private val stamp: String,
    /** One line about what the guard decided; no user data, ever. Android's log in the app. */
    private val note: (String) -> Unit = {},
) : NeuralGuard {

    private var recovered = false

    /** A sentinel left over from an earlier run means that run died while creating the model. */
    @Synchronized
    private fun recover() {
        if (recovered) return
        recovered = true
        if (state.stamp != stamp) {
            // a new release or a system update: earlier verdicts (and a sentinel left by an older build) no longer count
            state.attempting = false
            state.disabled = false
            state.proven = false
            state.stamp = stamp
        }
        if (state.attempting) {
            state.disabled = true
            state.attempting = false
            note("neural swipe model switched off: the process died while it was created last time")
        }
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
        state.attempting = false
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

    companion object {
        const val FILE = "kaon_neural_guard"
        private const val STAMP = "stamp"
        private const val ATTEMPTING = "attempting"
        private const val DISABLED = "disabled"
        private const val PROVEN = "proven"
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
        instance ?: PersistentNeuralGuard(
            PrefsGuardState(context.applicationContext.getSharedPreferences(PrefsGuardState.FILE, Context.MODE_PRIVATE)),
            cpuHasSme = { CpuFeatures.device },
            stamp = stampOf(context.applicationContext),
            note = { android.util.Log.i("KaonSwipe", it) },
        ).also { instance = it }
    }
}
