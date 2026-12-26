package io.github.namanwtf.kaon.translateengine

import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.EngineConfig
import io.github.namanwtf.kaon.translate.FileKind
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translate.TranslationEngine
import io.github.namanwtf.kaon.translate.TranslationException

/**
 * [TranslationEngine] on Bergamot. A direction's model is opened on first use (its files are read into memory: about 20 MB for
 * the small models, 35 MB for the others, 50 MB for Japanese, Korean and Chinese, plus Marian's workspace) and stays open until
 * [close] or until another direction is needed: one is open at a time ([MAX_OPEN]). Each open model has its own Bergamot
 * service, and a second service cannot be made while one lives (Marian's loggers are process-wide: "logger with name 'general'
 * already exists"), so a route through English translates with its first model, closes it, then translates the English with
 * its second. Not thread safe: one caller thread.
 *
 * [libraryPath]: the library to load. On a phone the engine file the app downloaded, opened once and its SHA-256 checked
 * through that open file just before (`/proc/self/fd/N`; the app's VerifiedEngine); in the JVM tests a host build. Null:
 * there is no engine, nothing translates. [fallbackPath]: asked only when [libraryPath] does not load, right before the
 * path it gives is loaded (the caller gives the file's own path only while it is still the file that was checked).
 */
class BergamotEngine(
    private val store: ModelStore,
    private val catalog: ModelCatalog = ModelCatalog.BUILT_IN,
    private val libraryPath: String?,
    private val workspaceMb: Int = EngineConfig.DEFAULT_WORKSPACE_MB,
    private val fallbackPath: () -> String? = { null },
) : TranslationEngine {

    private val open = LinkedHashMap<Direction, Long>(4, 0.75f, true)

    /** Whether the native library is there and loads (see [BergamotNative.load]). */
    fun available(): Boolean = BergamotNative.load(libraryPath) || fallbackPath()?.let { BergamotNative.load(it) } == true

    /** Where the library was loaded from, once it is (for the log and the device test). */
    fun loadedFrom(): String? = BergamotNative.loadedFrom

    private fun handle(d: Direction): Long {
        open[d]?.let { return it }
        if (!available()) throw TranslationException("no engine on this phone")
        val model = catalog.model(d) ?: throw TranslationException("no model for $d")
        if (!store.installed(d)) throw TranslationException("$d is not installed")
        while (open.size >= MAX_OPEN) {
            val oldest = open.keys.first()
            BergamotNative.nativeClose(open.remove(oldest)!!)
        }
        val dir = store.dir(d)
        val yaml = EngineConfig.yaml(
            store.file(model, FileKind.MODEL), java.io.File(dir, model.sourceVocab.localName), java.io.File(dir, model.targetVocab.localName),
            store.file(model, FileKind.LEX), workspaceMb,
        )
        val h = BergamotNative.nativeOpen(yaml.toByteArray(Charsets.UTF_8))
        if (h == 0L) throw TranslationException("$d could not be opened")
        open[d] = h
        return h
    }

    override fun translate(text: String, route: List<Direction>): String {
        require(route.size in 1..2) { "a route is one or two directions" }
        // one model at a time: through English, the English of the first step is what the second translates
        var t = text
        for (d in route) {
            val out = BergamotNative.nativeTranslate(handle(d), 0L, t.toByteArray(Charsets.UTF_8))
                ?: throw TranslationException("the engine failed")
            t = String(out, Charsets.UTF_8)
        }
        return t
    }

    /** Which directions are open now (for the tests and the memory report). */
    fun openDirections(): Set<Direction> = open.keys.toSet()

    override fun close() {
        for (h in open.values) BergamotNative.nativeClose(h)
        open.clear()
    }

    companion object {
        /** One: the engine cannot hold a second model while one is open (see [BergamotEngine]). */
        const val MAX_OPEN = 1
    }
}
