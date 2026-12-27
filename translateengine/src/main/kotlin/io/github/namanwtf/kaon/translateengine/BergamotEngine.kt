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
 * [close]; at most [MAX_OPEN] are open at once, the one used longest ago is closed first. All open models share one Bergamot
 * service in the native library since translate-engine-2 (with translate-engine-1 a second model could not be opened while one
 * was: a route through English, or switching back to the other direction, failed). Not thread safe: one caller thread.
 *
 * [libraryPath]: the library to load. On a phone the engine file the app downloaded, opened once and its SHA-256 checked
 * through that open file just before (`/proc/self/fd/N`; the app's VerifiedEngine); in the JVM tests a host build. Null:
 * there is no engine, nothing translates. [fallbackPath]: asked only when [libraryPath] does not load, right before the
 * path it gives is loaded (the caller gives the file's own path only while it is still the file that was checked).
 *
 * [oneModelAtATime]: the library is translate-engine-1 (kept on a phone from 0.1.37, docs/TRANSLATE.md), which cannot hold a
 * second model: one is open at a time, a direct route works as it did, and a route through English runs its two models one
 * after the other (the first is closed before the second opens), slower but no longer failing.
 */
class BergamotEngine(
    private val store: ModelStore,
    private val catalog: ModelCatalog = ModelCatalog.BUILT_IN,
    private val libraryPath: String?,
    private val workspaceMb: Int = EngineConfig.DEFAULT_WORKSPACE_MB,
    private val fallbackPath: () -> String? = { null },
    private val oneModelAtATime: Boolean = false,
) : TranslationEngine {

    private val maxOpen = if (oneModelAtATime) 1 else MAX_OPEN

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
        while (open.size >= maxOpen) {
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
        if (oneModelAtATime && route.size == 2) {
            // translate-engine-1: through English one model after the other, each alone (opening the second closes the first)
            val english = run(handle(route[0]), text)
            return run(handle(route[1]), english)
        }
        // the first is opened (or touched) first, so opening the second never closes it (the least recently used goes)
        val first = handle(route[0])
        val second = if (route.size == 2) handle(route[1]) else 0L
        val out = BergamotNative.nativeTranslate(first, second, text.toByteArray(Charsets.UTF_8))
            ?: throw TranslationException("the engine failed")
        return String(out, Charsets.UTF_8)
    }

    private fun run(h: Long, text: String): String {
        val out = BergamotNative.nativeTranslate(h, 0L, text.toByteArray(Charsets.UTF_8)) ?: throw TranslationException("the engine failed")
        return String(out, Charsets.UTF_8)
    }

    /** Which directions are open now (for the tests and the memory report). */
    fun openDirections(): Set<Direction> = open.keys.toSet()

    override fun close() {
        for (h in open.values) BergamotNative.nativeClose(h)
        open.clear()
    }

    companion object {
        /** Two: a route through English needs both of its models at once. */
        const val MAX_OPEN = 2
    }
}
