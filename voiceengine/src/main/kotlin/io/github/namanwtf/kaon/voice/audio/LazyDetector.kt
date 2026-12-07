package io.github.namanwtf.kaon.voice.audio

import java.io.Closeable

/**
 * A [SpeechDetector] that opens the real one ([open], e.g. Silero through whisper.cpp) on its first use, which is on the
 * dictation's capture thread, not on the thread that starts the dictation (the keyboard's main thread): opening it loads
 * the native library and a model file. If [open] returns null or throws (a missing or damaged file, a library that does
 * not load) [process] reports a failure and the session goes on with its energy detector, as it does when the neural
 * detector fails later.
 */
class LazyDetector(
    override val frameSize: Int,
    private val open: () -> SpeechDetector?,
) : SpeechDetector, Closeable {
    private var inner: SpeechDetector? = null
    private var tried = false

    override fun reset() {
        inner?.reset()
    }

    override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int {
        if (!tried) {
            tried = true
            inner = try {
                open()?.takeIf { it.frameSize == frameSize }?.also { it.reset() } // never from a state left by anything else
            } catch (_: Throwable) {
                null
            }
        }
        return inner?.process(pcm, count, out) ?: -1
    }

    /** Frees the real detector, if it was opened. */
    override fun close() {
        val d = inner
        inner = null
        try {
            (d as? Closeable)?.close()
        } catch (_: Throwable) {
        }
    }
}
