package io.github.namanwtf.kaon.writingengine

/**
 * The JNI entry points of libkaonwriting.so (src/main/cpp/kaon_writing_jni.cpp). Text crosses as UTF-8 bytes both ways. Only
 * [LlamaEngine] calls these: [nativeGenerate] on one thread at a time, [nativeCancel] from any.
 */
internal object LlamaNative {
    @Volatile
    private var loaded = false

    /** The path the library was loaded from (the first of [load]'s paths that loaded), or null. */
    @Volatile
    var loadedFrom: String? = null
        private set

    /**
     * Loads the library from the first of [paths] that loads: on a phone the engine file the app downloaded, opened once and
     * verified against its pin through that open file (`/proc/self/fd/N`), then the file's path as a fallback the caller
     * allows only for the same file; in the JVM tests a host build. False when none loads: writing help is then unavailable,
     * nothing else changes.
     */
    @Synchronized
    fun load(vararg paths: String?): Boolean {
        if (loaded) return true
        for (path in paths) {
            if (path == null) continue
            val ok = try {
                System.load(path)
                true
            } catch (_: UnsatisfiedLinkError) {
                false
            } catch (_: SecurityException) {
                false
            }
            if (ok) {
                loaded = true
                loadedFrom = path
                return true
            }
        }
        return false
    }

    /** Opens the model file [path] with [threads] threads and a context of [contextTokens]; 0 when it cannot be opened. */
    @JvmStatic external fun nativeOpen(path: ByteArray, threads: Int, contextTokens: Int): Long

    @JvmStatic external fun nativeCountTokens(handle: Long, text: ByteArray): Int

    @JvmStatic external fun nativeReset(handle: Long)

    @JvmStatic external fun nativeCancel(handle: Long)

    /**
     * What the model writes after [prefix] + [rest]; [status] gets {code, prompt tokens, written tokens}. Null unless code is
     * 0. The state of [prefix] (never text of the user) stays in the context for the next request; nothing of [rest] does.
     */
    @JvmStatic external fun nativeGenerate(handle: Long, prefix: ByteArray, rest: ByteArray, maxTokens: Int, status: IntArray): ByteArray?

    @JvmStatic external fun nativeClose(handle: Long)

    const val OK = 0
    const val CANCELLED = 1
    const val TOO_LONG = 2
}
