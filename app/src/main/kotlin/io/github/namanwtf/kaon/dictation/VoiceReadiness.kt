package io.github.namanwtf.kaon.dictation

import android.content.Context
import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.ime.swipe.PersistentNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.PrefsGuardState
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * What a mic tap needs to know from the disk (is the verified speech model there; the crash sentinel's small preferences
 * file), read on a background thread when a field starts, so that the tap itself does no disk work on the main thread.
 *
 * [refresh] queues one short read; [current] answers from the last read, and reads in place only if none has finished yet
 * (a tap in the first instant after the keyboard came up). Between a refresh and the next, a model downloaded meanwhile is
 * seen when the next field starts (coming back from the setup screen starts it again).
 */
class VoiceReadiness(private val read: () -> Boolean, private val io: Executor) {
    @Volatile
    private var modelReady: Boolean? = null

    fun refresh() {
        io.execute { modelReady = runCatching(read).getOrDefault(false) }
    }

    /** The verified speech model is on the phone (as of the last read). */
    fun modelReady(): Boolean = modelReady ?: runCatching(read).getOrDefault(false).also { modelReady = it }

    companion object {
        /** One background thread for these reads, created on the first one and ended after a few idle seconds. */
        val IO: Executor by lazy {
            ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
                Thread(r, "kaon-voice-io").apply { isDaemon = true }
            }
        }
    }
}

/**
 * The crash sentinel of the built-in voice typing: the swipe model's scheme ([PersistentNeuralGuard]) with its own
 * preferences file, so one cannot switch the other off. [isOff] and [reset] are for the settings side (Settings, Voice typing,
 * and the setup screen show "Voice typing stopped working on this phone" with Try again).
 */
object VoiceEngineGuard {
    /** The sentinel's own preferences file. */
    const val FILE = "kaon_voice_guard"

    fun create(context: Context): NeuralGuard {
        val app = context.applicationContext ?: context
        return PersistentNeuralGuard(
            PrefsGuardState(app.getSharedPreferences(FILE, Context.MODE_PRIVATE)),
            cpuHasSme = { false }, // whisper.cpp is built without the matrix kernels the swipe model's runtime picks
            stamp = NeuralGuards.stampOf(app),
        )
    }

    /** Built-in voice typing is off on this phone after a crash (a small preferences read). */
    fun isOff(context: Context): Boolean = create(context).status() == NeuralStatus.DISABLED_AFTER_CRASH

    /**
     * "Try again": forgets the verdict, the sentinel and the proof; the next dictation is again a guarded first use. The stamp
     * (this build on this system) is kept, so that a crash in that next dictation switches the engine off again instead of
     * being taken for a leftover of an older build. Synchronous (a few small commits).
     */
    fun reset(context: Context) {
        val app = context.applicationContext ?: context
        val state = PrefsGuardState(app.getSharedPreferences(FILE, Context.MODE_PRIVATE))
        state.attempting = false
        state.disabled = false
        state.proven = false
        state.stamp = NeuralGuards.stampOf(app)
    }
}
