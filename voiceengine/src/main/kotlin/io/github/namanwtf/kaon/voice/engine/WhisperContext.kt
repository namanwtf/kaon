package io.github.namanwtf.kaon.voice.engine

import android.content.res.AssetManager
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import java.io.Closeable
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Where a model file lives. */
sealed interface ModelSource {
    data class Asset(val assets: AssetManager, val path: String) : ModelSource
    data class File(val path: String) : ModelSource
}

/** Result of one model run. */
data class Transcription(val text: String, val language: String)

/**
 * A loaded whisper.cpp model. [transcribe] must be called from one thread at a time; [cancel], [abort] and
 * [close] are safe from any thread. The model holds roughly its file size plus compute buffers in native memory;
 * always [close] it as soon as the dictation is over.
 *
 * Ownership: every use of the native handle happens under [lock] (shared), and [close] takes it exclusively, so
 * the native object can never be freed while a decode, a cancel or a query is touching it. [close] first sets the
 * sticky cancel flag, so a decode in flight stops at its next checkpoint and [close] returns promptly.
 */
class WhisperContext private constructor(handle: Long) : Recognizer {
    private val lock = ReentrantReadWriteLock()
    private var handle: Long = handle // guarded by lock

    val isMultilingual: Boolean
        get() = lock.read { handle != 0L && WhisperNative.isMultilingual(handle) }

    /**
     * Transcribes 16 kHz mono float PCM. Audio shorter than 1.1 s is padded with silence (the model rejects
     * shorter input). Returns null if cancelled or the model failed.
     *
     * @param language ISO 639-1 code, or "auto"
     * @param fast partial-result mode: greedy decoding without fallback and a shortened encoder window
     * @param ticket non-zero: this decode can be aborted on its own with [abort]
     */
    override fun transcribe(
        pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int,
    ): Transcription? {
        val padded = if (length >= MIN_SAMPLES) pcm else pcm.copyOf(MIN_SAMPLES)
        val n = maxOf(minOf(length, pcm.size), MIN_SAMPLES)
        val audioCtx = if (fast) fastAudioContext(n) else 0
        val out = lock.read {
            if (handle == 0L) return null // closed (or cancelled and closed) while the decode was queued
            WhisperNative.transcribe(handle, padded, n, language, threads, audioCtx, fast, prompt, ticket)
        } ?: return null
        if (out.isEmpty()) return Transcription("", language)
        val lang = String(out[0], Charsets.US_ASCII)
        val text = buildString { for (i in 1 until out.size) append(String(out[i], Charsets.UTF_8)) }.trim()
        return Transcription(text, lang.ifEmpty { language })
    }

    /** The live preview of "Show words as I speak": [transcribe]'s fast mode with the encoder window [window] (whisper.cpp's audio_ctx). */
    override fun preview(
        pcm: FloatArray, length: Int, language: String, threads: Int, prompt: String?, ticket: Int, window: Int,
    ): Transcription? {
        val padded = if (length >= MIN_SAMPLES) pcm else pcm.copyOf(MIN_SAMPLES)
        val n = maxOf(minOf(length, pcm.size), MIN_SAMPLES)
        val out = lock.read {
            if (handle == 0L) return null
            WhisperNative.transcribePreview(handle, padded, n, language, threads, window.coerceIn(MIN_WINDOW, FULL_WINDOW), prompt, ticket, previewTokens(length))
        } ?: return null
        if (out.isEmpty()) return Transcription("", language)
        val lang = String(out[0], Charsets.US_ASCII)
        val text = buildString { for (i in 1 until out.size) append(String(out[i], Charsets.UTF_8)) }.trim()
        return Transcription(text, lang.ifEmpty { language })
    }

    /** Aborts the running decode and every later one. Never blocks behind a decode; no-op once closed. */
    override fun cancel() {
        val r = lock.readLock()
        // tryLock: barges past a waiting close() (which is about to cancel anyway) and never queues behind it.
        if (r.tryLock()) {
            try {
                if (handle != 0L) WhisperNative.setCancelled(handle)
            } finally {
                r.unlock()
            }
        }
    }

    /** Aborts only the decode started with [ticket] (a partial that a final has overtaken). */
    override fun abort(ticket: Int) {
        val r = lock.readLock()
        if (r.tryLock()) {
            try {
                if (handle != 0L) WhisperNative.abortTicket(handle, ticket)
            } finally {
                r.unlock()
            }
        }
    }

    /** Stops any running decode, waits for it to return, then frees the native model. Idempotent. */
    override fun close() {
        cancel()
        lock.write {
            val h = handle
            handle = 0L
            if (h != 0L) WhisperNative.free(h)
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val MIN_SAMPLES = SAMPLE_RATE + SAMPLE_RATE / 10 // 1.1 s

        /**
         * Encoder context (50 per second of audio, plus headroom) for partial results; the full window is 1500.
         * This is the "audio_ctx" speed-up from whisper.cpp: cheaper, slightly less accurate, so finals never use it.
         */
        fun fastAudioContext(samples: Int): Int {
            val frames = (samples.toLong() * 50 / SAMPLE_RATE).toInt() + 100
            return frames.coerceIn(384, 1500)
        }

        /**
         * The most text tokens a live preview of [samples] may produce: 30 a second and 32 more (English speech is about 4 a
         * second; Hindi in Devanagari takes several tokens a word, so it gets room too), at most the model's 224. A decoder
         * that starts repeating itself stops there instead of running on.
         */
        fun previewTokens(samples: Int): Int = ((samples.toLong() * 30 / SAMPLE_RATE).toInt() + 32).coerceAtMost(224)

        /** The full encoder window (30 s) and the smallest one a live preview is given. */
        const val FULL_WINDOW = 1500
        const val MIN_WINDOW = 64

        /**
         * Flash attention when a model is loaded without saying: on, as whisper.cpp's own default. Measured on the x86_64
         * emulator (docs/VOICE.md, "Memory"): about 55 MB less memory at the peak of a dictation and a little faster, the
         * same text. Not run on an arm phone yet.
         */
        const val FLASH_ATTENTION = true

        private val loadLock = Any()

        /** Loads a model, or returns null if the file is missing or not a valid whisper model. */
        fun load(source: ModelSource, flashAttention: Boolean = FLASH_ATTENTION): WhisperContext? {
            val h = synchronized(loadLock) {
                WhisperNative.setFlashAttention(flashAttention)
                when (source) {
                    is ModelSource.Asset -> WhisperNative.initFromAsset(source.assets, source.path)
                    is ModelSource.File -> WhisperNative.initFromFile(source.path)
                }
            }
            return if (h == 0L) null else WhisperContext(h)
        }
    }
}

/** Silero voice-activity detection through whisper.cpp's streaming API. */
class SileroVad private constructor(private var handle: Long) : SpeechDetector, Closeable {
    override val frameSize: Int = FRAME

    override fun reset() {
        if (handle != 0L) WhisperNative.vadReset(handle)
    }

    override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int {
        require(count % FRAME == 0) { "count must be a multiple of $FRAME" }
        if (handle == 0L) return -1
        val n = WhisperNative.vadProcess(handle, pcm, count, out)
        return if (n == count / FRAME) n else -1
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) WhisperNative.vadFree(h)
    }

    companion object {
        const val FRAME = 512 // 32 ms at 16 kHz, the Silero window

        fun load(source: ModelSource): SileroVad? {
            val h = when (source) {
                is ModelSource.Asset -> WhisperNative.vadInitFromAsset(source.assets, source.path)
                is ModelSource.File -> WhisperNative.vadInitFromFile(source.path)
            }
            // a fresh detector starts from a cleared state (the native side clears it too; see wrap_vad)
            return if (h == 0L) null else SileroVad(h).also { it.reset() }
        }
    }
}

/** What the dictation session needs from a speech model; lets tests run the whole pipeline without native code. */
interface Recognizer : Closeable {
    /** Returns null if cancelled or the model failed. [ticket] != 0 lets [abort] stop this decode alone. */
    fun transcribe(
        pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int = 0,
    ): Transcription?

    /**
     * A live preview (after 0.1.36, "Show words as I speak"): like [transcribe] in its fast mode, with an encoder window of
     * [window] (whisper.cpp's audio_ctx: 50 a second of audio, 1500 for the full 30 s). A recognizer without windows runs the
     * fast mode.
     */
    fun preview(
        pcm: FloatArray, length: Int, language: String, threads: Int, prompt: String?, ticket: Int, window: Int,
    ): Transcription? = transcribe(pcm, length, language, threads, true, prompt, ticket)

    /** Stops the running [transcribe] and every later one (the dictation is over). Safe from any thread. */
    fun cancel()

    /** Stops the decode started with [ticket], if it is the running one; later decodes are unaffected. */
    fun abort(ticket: Int)
}
