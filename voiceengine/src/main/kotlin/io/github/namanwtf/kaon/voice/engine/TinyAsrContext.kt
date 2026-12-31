package io.github.namanwtf.kaon.voice.engine

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Raw JNI entry points of the voice packs' speech engine, libkaontinyasr.so (TinyASR and Kaon's glue, voiceengine/src/tinyasr/;
 * docs/VOICE.md, "Voice packs"). The library is a download, not part of the APK: [loadLibrary] loads it from the path the
 * app gives once it has checked the file against its pin. Use [TinyAsrContext].
 */
internal object TinyAsrNative {
    @Volatile private var loaded: String? = null

    /** The path the library was loaded from, null until it is. */
    val loadedFrom: String? get() = loaded

    /**
     * Loads the library at [path] once per process (later calls do nothing); false when it cannot be loaded, or when its code
     * does not answer: Android's runtime knows a loaded library by its path name, so a `/proc/self/fd/N` that another engine
     * was loaded under (from a descriptor since closed, the number now this file's) counts as loaded without this file being
     * opened at all. [nativeVersion] tells.
     */
    @Synchronized
    fun loadLibrary(path: String): Boolean {
        if (loaded != null) return true
        return try {
            System.load(path)
            nativeVersion()
            loaded = path
            true
        } catch (_: Throwable) { // UnsatisfiedLinkError, SecurityException
            false
        }
    }

    @JvmStatic external fun nativeVersion(): Int
    @JvmStatic external fun nativeLoad(asr: String, vad: String, threads: Int): Long
    @JvmStatic external fun nativeLoadError(): String?
    @JvmStatic external fun nativeLanguages(handle: Long): Array<String>?
    @JvmStatic external fun nativeTranscribe(handle: Long, pcm: FloatArray, n: Int, lang: String, beam: Int, ticket: Int): String?
    @JvmStatic external fun nativeAbort(handle: Long, ticket: Int)
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
}

/** What [TinyAsrContext] needs from the native library: the real one ([TinyAsrNative]) or a fake in the tests. */
interface TinyAsrBackend {
    fun load(asr: String, vad: String, threads: Int): Long

    /** Why the last [load] gave 0 (TinyASR's reason, "model file: cannot open"), null when it did not. */
    fun loadError(): String? = null
    fun transcribe(handle: Long, pcm: FloatArray, n: Int, lang: String, beam: Int, ticket: Int): String?
    fun abort(handle: Long, ticket: Int)
    fun cancel(handle: Long)
    fun free(handle: Long)

    /** The real library, once loaded with [TinyAsrNative.loadLibrary]. */
    object Native : TinyAsrBackend {
        override fun load(asr: String, vad: String, threads: Int) = TinyAsrNative.nativeLoad(asr, vad, threads)
        override fun loadError() = TinyAsrNative.nativeLoadError()
        override fun transcribe(handle: Long, pcm: FloatArray, n: Int, lang: String, beam: Int, ticket: Int) =
            TinyAsrNative.nativeTranscribe(handle, pcm, n, lang, beam, ticket)
        override fun abort(handle: Long, ticket: Int) = TinyAsrNative.nativeAbort(handle, ticket)
        override fun cancel(handle: Long) = TinyAsrNative.nativeCancel(handle)
        override fun free(handle: Long) = TinyAsrNative.nativeFree(handle)
    }
}

/**
 * A loaded TinyASR speech pack, as a [Recognizer] of the dictation session: the session's own microphone, gain stage, voice
 * detector and endpointer find the utterances, exactly as with Whisper, and each one is given to TinyASR's full-context pass
 * (beam search of 4, TinyASR's default) for the final text, or to its greedy pass for a live preview. TinyASR recognises one
 * language per pass: [language] is its code for the dictation's language ("hi", "no-Bokmål", ...), whatever the session passes;
 * [reportAs] is the language the text is reported in (the keyboard's code, "hi", "no").
 *
 * Ownership as in [WhisperContext]: every use of the native handle happens under [lock] (shared), [close] takes it exclusively
 * after setting the sticky cancel flag, which the native side checks between one-second pieces of audio and before the last
 * step, so a decode in flight stops at the next of those points and the pack is never freed under it. The pack takes about 70-90 MB of memory while
 * loaded (peak resident size of a whole pass on a computer: 69 MB English, 87 MB Hindi; Whisper base 151 MB, small 345 MB) and
 * nothing once [close]d; the session closes it at the end of every dictation.
 */
class TinyAsrContext internal constructor(
    handle: Long,
    private val language: String,
    private val reportAs: String,
    private val backend: TinyAsrBackend,
) : Recognizer {
    private val lock = ReentrantReadWriteLock()
    private var handle: Long = handle // guarded by lock

    override fun transcribe(
        pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int,
    ): Transcription? = run(pcm, length, if (fast) BEAM_PREVIEW else BEAM_FINAL, ticket)

    override fun preview(
        pcm: FloatArray, length: Int, language: String, threads: Int, prompt: String?, ticket: Int, window: Int,
    ): Transcription? = run(pcm, length, BEAM_PREVIEW, ticket)

    private fun run(pcm: FloatArray, length: Int, beam: Int, ticket: Int): Transcription? {
        val n = minOf(length, pcm.size)
        if (n <= 0) return Transcription("", reportAs)
        val text = lock.read {
            if (handle == 0L) return null
            backend.transcribe(handle, pcm, n, language, beam, ticket)
        } ?: return null
        return Transcription(tidy(text), reportAs)
    }

    override fun cancel() {
        val r = lock.readLock()
        if (r.tryLock()) {
            try {
                if (handle != 0L) backend.cancel(handle)
            } finally {
                r.unlock()
            }
        }
    }

    override fun abort(ticket: Int) {
        val r = lock.readLock()
        if (r.tryLock()) {
            try {
                if (handle != 0L) backend.abort(handle, ticket)
            } finally {
                r.unlock()
            }
        }
    }

    override fun close() {
        cancel()
        lock.write {
            val h = handle
            handle = 0L
            if (h != 0L) backend.free(h)
        }
    }

    companion object {
        /** TinyASR's default beam for the full-context pass (its `beam = 0`), and greedy for live previews. */
        const val BEAM_FINAL = 0
        const val BEAM_PREVIEW = 1

        /**
         * The words as the keyboard types them: TinyASR marks a sentence it thinks was cut off with "..." on its last word
         * ("upon the crowd...", in about one English utterance of six); a dictated utterance ends where the user stopped, so that
         * mark is left out at the end, and is a full stop before the next sentence of the same utterance ("this... The" gives
         * "this. The"). Spaces are those between TinyASR's words.
         */
        fun tidy(text: String): String {
            var t = text.trim().replace(Regex("\\s+"), " ").replace(Regex("(?<=\\p{L})\\.\\.\\.(?= \\p{Lu})"), ".")
            if (t.endsWith("...") && !t.endsWith("....")) t = t.dropLast(3).trimEnd()
            else if (t.endsWith("…")) t = t.dropLast(1).trimEnd()
            return t
        }

        /**
         * Loads the pack [asr] with TinyASR's voice detector [vad] (the native library must already be loaded: see
         * [TinyAsrNative.loadLibrary]); null when a file is missing or not a TinyASR file of this library's version.
         */
        fun load(
            asr: String, vad: String, language: String, reportAs: String, threads: Int,
            backend: TinyAsrBackend = TinyAsrBackend.Native,
        ): TinyAsrContext? {
            val h = try {
                backend.load(asr, vad, threads)
            } catch (e: UnsatisfiedLinkError) {
                lastLoadError = "$e"
                return null
            }
            lastLoadError = if (h != 0L) null else try { backend.loadError() } catch (e: UnsatisfiedLinkError) { "$e" } ?: "not loaded"
            return if (h == 0L) null else TinyAsrContext(h, language, reportAs, backend)
        }

        /**
         * Why the last [load] gave null (TinyASR's reason, or the link error), null after one that worked: the voice pack E2E
         * test reports it. Nothing else reads it; it never holds anything of what was said.
         */
        @Volatile var lastLoadError: String? = null
            private set

        /** Loads the downloaded library at [path] (already checked against its pin by the app); false when it cannot be loaded. */
        fun loadLibrary(path: String): Boolean = TinyAsrNative.loadLibrary(path)

        /** Where the library was loaded from (`/proc/self/fd/N`, or the file's own path), null until it is: the E2E test logs it. */
        val libraryPath: String? get() = TinyAsrNative.loadedFrom
    }
}
