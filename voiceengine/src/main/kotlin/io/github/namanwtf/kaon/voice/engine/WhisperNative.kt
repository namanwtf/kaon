package io.github.namanwtf.kaon.voice.engine

import android.content.res.AssetManager

/** Raw JNI entry points of libkaonwhisper.so (see src/main/cpp/kaon_whisper_jni.cpp). Use [WhisperContext]. */
internal object WhisperNative {
    init {
        System.loadLibrary("kaonwhisper")
    }

    @JvmStatic external fun initFromAsset(assets: AssetManager, path: String): Long
    @JvmStatic external fun initFromFile(path: String): Long

    /** Flash attention for the models loaded after this call (process-wide; [WhisperContext.load] sets it under a lock). */
    @JvmStatic external fun setFlashAttention(enabled: Boolean)
    @JvmStatic external fun free(handle: Long)

    /** Sticky cancel: stops the running decode and every later one on this handle. */
    @JvmStatic external fun setCancelled(handle: Long)

    /** Aborts only the decode that was started with this non-zero ticket, if it is the running one. */
    @JvmStatic external fun abortTicket(handle: Long, ticket: Int)
    @JvmStatic external fun isMultilingual(handle: Long): Boolean

    /** Element 0 is the language code, the rest are UTF-8 segment texts; null on failure or cancellation. */
    @JvmStatic external fun transcribe(
        handle: Long, pcm: FloatArray, nSamples: Int, language: String,
        threads: Int, audioCtx: Int, fast: Boolean, prompt: String?, ticket: Int,
    ): Array<ByteArray>?

    /** [transcribe]'s fast mode with at most [maxTokens] text tokens (a live preview, "Show words as I speak"). */
    @JvmStatic external fun transcribePreview(
        handle: Long, pcm: FloatArray, nSamples: Int, language: String,
        threads: Int, audioCtx: Int, prompt: String?, ticket: Int, maxTokens: Int,
    ): Array<ByteArray>?

    @JvmStatic external fun vadInitFromAsset(assets: AssetManager, path: String): Long
    @JvmStatic external fun vadInitFromFile(path: String): Long
    @JvmStatic external fun vadFree(handle: Long)
    @JvmStatic external fun vadReset(handle: Long)
    @JvmStatic external fun vadProcess(handle: Long, pcm: FloatArray, nSamples: Int, out: FloatArray): Int
}
