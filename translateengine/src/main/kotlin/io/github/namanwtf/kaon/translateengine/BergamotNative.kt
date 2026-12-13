package io.github.namanwtf.kaon.translateengine

/**
 * The JNI entry points of libkaontranslate.so (src/main/cpp/kaon_translate_jni.cpp). Text crosses as UTF-8 bytes both ways.
 * Only [BergamotEngine] calls these, on one thread at a time.
 */
internal object BergamotNative {
    @Volatile
    private var loaded = false

    /**
     * Loads the library from [path]: on a phone the engine file the app downloaded and verified against its pin (the APK has
     * none; `EngineStore.verifiedFile`), in the JVM tests a host build. False when there is none or it cannot be loaded (no
     * engine for this ABI, Android before 9, a broken file): translation is then unavailable, nothing else changes.
     */
    @Synchronized
    fun load(path: String?): Boolean {
        if (loaded) return true
        if (path == null) return false
        loaded = try {
            System.load(path)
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
