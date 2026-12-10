package io.github.namanwtf.kaon.dictation

import android.content.Context
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.PersistentNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.PrefsGuardState
import io.github.namanwtf.kaon.ime.swipe.ProcessExits
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * What a mic tap needs to know from the disk (is the verified speech model there; the crash sentinel's small preferences
 * file), read on a background thread when a field starts, so that the tap itself does no disk work on the main thread.
 *
 * [refresh] queues one short read; [modelReady] answers from the last read, and reads in place only if none has finished yet
 * (a tap in the first instant after the keyboard came up). A model downloaded or removed in this process meanwhile (the setup
 * screen and Settings run in the keyboard's process) is seen at once: the settings side's download controller reports it
 * through [modelChanged]. [modelReadyForTap] is what a mic tap asks: when the last answer was "missing" it reads
 * the pin note again before the tap opens the setup screen (a file lookup and a read of at most 256 bytes of the app's own
 * private storage, only on a tap that would otherwise start an activity, which costs far more), so a model that appeared
 * some other way is never asked for again.
 */
class VoiceReadiness(private val read: () -> Boolean, private val io: Executor) {
    @Volatile
    private var modelReady: Boolean? = null

    /** The last [changes] this instance has taken in. */
    @Volatile
    private var seen = changes.get()

    fun refresh() {
        val at = changes.get()
        io.execute {
            val ready = runCatching(read).getOrDefault(false)
            // a download or removal reported while this read ran is newer than it
            if (changes.get() == at) modelReady = ready
        }
    }

    /** The verified speech model is on the phone (as of the last read, or the last change reported in this process). */
    fun modelReady(): Boolean {
        val now = changes.get()
        if (now != seen) {
            seen = now
            lastChange?.let { modelReady = it }
        }
        return modelReady ?: runCatching(read).getOrDefault(false).also { modelReady = it }
    }

    /** [modelReady] for a mic tap: a "missing" is checked once more on the disk before the setup screen is opened. */
    fun modelReadyForTap(): Boolean {
        if (modelReady()) return true
        return runCatching(read).getOrDefault(false).also { modelReady = it }
    }

    companion object {
        /** One background thread for these reads, created on the first one and ended after a few idle seconds. */
        val IO: Executor by lazy {
            ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
                Thread(r, "kaon-voice-io").apply { isDaemon = true }
            }
        }

        private val changes = AtomicInteger(0)

        @Volatile
        private var lastChange: Boolean? = null

        /** The model was downloaded and verified ([ready]) or removed in this process: every keyboard's answer follows at once. */
        fun modelChanged(ready: Boolean) {
            lastChange = ready
            changes.incrementAndGet()
        }
    }
}

/**
 * The crash sentinel of the built-in voice typing: the swipe model's scheme ([PersistentNeuralGuard]) with its own
 * preferences file, so one cannot switch the other off. One guard per process ([get]), shared by the keyboard's engine, by
 * [isOff] and by [reset]: a second guard over the same file would read the sentinel of a dictation running in this process
 * as the leftover of a crash and switch voice typing off after it worked (Settings and the setup screen read the verdict on
 * every resume, while the keyboard's first dictation may be running). [isOff] and [reset] are for the settings side
 * (Settings, Voice typing, and the setup screen show "Voice typing stopped working on this phone" with Try again).
 */
object VoiceEngineGuard {
    /** The sentinel's own preferences file. */
    const val FILE = "kaon_voice_guard"

    @Volatile
    private var instance: PersistentNeuralGuard? = null

    /** Replaces the process's guard (tests); null builds the real one again on the next [get]. */
    @androidx.annotation.VisibleForTesting
    internal fun install(guard: PersistentNeuralGuard?) {
        instance = guard
    }

    /** The process's guard (built on first use: a small preferences file, and the exit record only if a sentinel was left). */
    fun get(context: Context): PersistentNeuralGuard = instance ?: synchronized(this) {
        // never kept when made before the first unlock (its state would be a file in memory, see AppStorage)
        val keep = io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)
        instance ?: run {
            val app = context.applicationContext ?: context
            PersistentNeuralGuard(
                PrefsGuardState(io.github.namanwtf.kaon.directboot.AppStorage.prefs(app, FILE)),
                cpuHasSme = { false }, // whisper.cpp is built without the matrix kernels the swipe model's runtime picks
                stamp = NeuralGuards.stampOf(app),
                note = { android.util.Log.i("KaonVoice", it) },
                lastExit = ProcessExits.reader(app),
            )
        }.also { if (keep) instance = it }
    }

    /**
     * Built-in voice typing is off on this phone after a crash (a small preferences read). Only the stored verdict: this never
     * reads the sentinel, so it cannot take a dictation that is running for a crash.
     */
    fun isOff(context: Context): Boolean = get(context).storedVerdictOff()

    /**
     * "Try again": forgets the verdict, the sentinel and the proof; the next dictation is again a guarded first use. The stamp
     * (this build on this system) is kept, so that a crash in that next dictation switches the engine off again instead of
     * being taken for a leftover of an older build. Synchronous (a few small commits).
     */
    fun reset(context: Context) = get(context).forget()
}
