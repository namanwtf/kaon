package io.github.namanwtf.kaon.translateengine

/**
 * The JNI entry points of libkaontranslate.so (src/main/cpp/kaon_translate_jni.cpp). Text crosses as UTF-8 bytes both ways.
 * Only [BergamotEngine] calls these, on one thread at a time.
 */
internal object BergamotNative {
    @Volatile
    private var loaded = false

    /** The path the library was loaded from (the first of [load]'s paths that loaded), or null. */
    @Volatile
    var loadedFrom: String? = null
        private set

    /**
     * Loads the library from the first of [paths] that loads: on a phone the engine file the app downloaded, opened once and
     * verified against its pin through that open file (`/proc/self/fd/N`, the very bytes that were checked), then the file's
     * path as a fallback the caller allows only for the same file; in the JVM tests a host build. False when none is given or
     * none can be loaded (no engine for this ABI, Android before 9, a broken file): translation is then unavailable, nothing
     * else changes.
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

    /** Opens one direction's model from the YAML configuration (see EngineConfig); 0 when it cannot be opened. */
    @JvmStatic external fun nativeOpen(configYaml: ByteArray): Long

    /** [text] through [first], then through [second] when it is not 0; null on an error. */
    @JvmStatic external fun nativeTranslate(first: Long, second: Long, text: ByteArray): ByteArray?

    @JvmStatic external fun nativeClose(handle: Long)
}
