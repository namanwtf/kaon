package io.github.namanwtf.kaon.translateengine

/**
 * The JNI entry points of libkaontranslate.so (src/main/cpp/kaon_translate_jni.cpp). Text crosses as UTF-8 bytes both ways.
 * Only [BergamotEngine] calls these, on one thread at a time.
 */
internal object BergamotNative {
    @Volatile
    private var loaded = false

    /**
     * Loads the library: by name on a phone, or from [path] (a host build, for the JVM tests). False when it cannot be loaded
     * (no engine for this ABI, Android before 9, or a broken install): translation is then unavailable, nothing else changes.
     */
    @Synchronized
    fun load(path: String? = null): Boolean {
        if (loaded) return true
        loaded = try {
            if (path != null) System.load(path) else System.loadLibrary("kaontranslate")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
        return loaded
    }

    /** Opens one direction's model from the YAML configuration (see EngineConfig); 0 when it cannot be opened. */
    @JvmStatic external fun nativeOpen(configYaml: ByteArray): Long

    /** [text] through [first], then through [second] when it is not 0; null on an error. */
    @JvmStatic external fun nativeTranslate(first: Long, second: Long, text: ByteArray): ByteArray?

    @JvmStatic external fun nativeClose(handle: Long)
}
