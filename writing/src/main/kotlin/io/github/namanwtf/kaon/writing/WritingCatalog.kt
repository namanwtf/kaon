package io.github.namanwtf.kaon.writing

import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelStore
import java.io.File
import java.io.InputStream

/** A writing help model as the app downloads it: its file [name] in the release, its SHA-256 and its exact size. */
data class WritingModelPin(val id: String, val name: String, val sha256: String, val bytes: Long) {
    /** The chat template the model was trained with: IBM's for Granite, ChatML for the others (SmolLM2). */
    val template: WritingPrompt.Template get() = if (id.startsWith("granite")) WritingPrompt.Template.GRANITE else WritingPrompt.Template.CHATML

    /**
     * The kinds of help the panel offers with this model: all five, or Proofread alone with the small model (SmolLM2), whose
     * rewrites in the other kinds were mostly not the text any more on the test set (docs/WRITING_HELP.md, "Two models").
     */
    val styles: Set<WritingStyle> get() = if (id.startsWith("smollm")) setOf(WritingStyle.PROOFREAD) else WritingStyle.entries.toSet()
}

/**
 * The pins of `writing.tsv` (docs/WRITING_HELP.md): the models, [model] first (the one Download fetches) and at most one
 * [larger] after it (a bigger download that writes better), and the engine per ABI (arm64-v8a, x86_64), all on the release
 * [release] (`writing-help-N`, the file's `release` line): new pins need a new tag. Read by the app, by
 * tools/writing/build_engine.sh, tools/downloads/downloads.py and CI.
 */
class WritingCatalog(val models: List<WritingModelPin>, val engines: List<EnginePin>, val release: String) {
    init {
        require(models.size in 1..2) { "writing.tsv pins one or two models, has ${models.size}" }
    }

    /** The model Download fetches. */
    val model: WritingModelPin get() = models[0]

    /** The larger model offered beside it, if any. */
    val larger: WritingModelPin? get() = models.getOrNull(1)

    fun engine(abi: String?): EnginePin? = engines.firstOrNull { it.abi == abi }

    /** Bytes to download for this phone: [pin] (the first model unless named) and the engine of [abi] (null: none for it). */
    fun downloadBytes(abi: String?, pin: WritingModelPin = model): Long = pin.bytes + (engine(abi)?.bytes ?: 0L)

    companion object {
        /** Where the pins are among the app's Java resources (an absolute path: a minified build finds it too). */
        const val RESOURCE = "/io/github/namanwtf/kaon/writing/writing.tsv"

        val BUILT_IN: WritingCatalog by lazy {
            val stream = WritingCatalog::class.java.getResourceAsStream(RESOURCE) ?: error("writing.tsv is missing from the build")
            stream.use { parse(it) }
        }

        private val RELEASE = Regex("writing-help-[1-9][0-9]{0,3}")
        private val PIN = Regex("[0-9a-f]{64}")
        private val ABI = Regex("arm64-v8a|x86_64")
        private val MODEL_NAME = Regex("[A-Za-z0-9._-]+\\.gguf")

        /**
         * `engine abi name sha256 bytes` and `model id name sha256 bytes`, tab separated, `#` starts a comment, and one
         * `release<TAB>writing-help-N` line. A malformed line is an error (a test reads the file).
         */
        fun parse(input: InputStream): WritingCatalog {
            val engines = ArrayList<EnginePin>()
            val models = ArrayList<WritingModelPin>()
            val releases = ArrayList<String>()
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && RELEASE.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                require(f.size == 5) { "line has ${f.size} fields: $line" }
                require(PIN.matches(f[3])) { "bad SHA-256 for ${f[2]}" }
                val bytes = f[4].toLong()
                require(bytes > 0) { "bad size for ${f[2]}" }
                when (f[0]) {
                    "engine" -> {
                        require(ABI.matches(f[1])) { "bad ABI: ${f[1]}" }
                        require(f[2] == "libkaonwriting-${f[1]}.so") { "bad engine file name: ${f[2]}" }
                        engines += EnginePin(f[1], f[2], f[3], bytes)
                    }
                    "model" -> {
                        require(MODEL_NAME.matches(f[2])) { "bad model file name: ${f[2]}" }
                        models += WritingModelPin(f[1], f[2], f[3], bytes)
                    }
                    else -> error("unknown kind: ${f[0]}")
                }
            }
            require(engines.map { it.abi }.toSet().size == engines.size) { "an ABI is pinned twice" }
            require(models.size in 1..2) { "writing.tsv pins one or two models, has ${models.size}" }
            require(models.map { it.name }.toSet().size == models.size && models.map { it.id }.toSet().size == models.size) { "a model is pinned twice" }
            require(releases.size == 1) { "writing.tsv needs one release line, has ${releases.size}" }
            return WritingCatalog(models, engines, releases[0])
        }
    }
}

/**
 * The writing help files on the phone (docs/WRITING_HELP.md): `<root>/<model>` with its pin note (one of the catalog's models;
 * the settings keep one, deleting the other once a switch has arrived), and the engine in
 * `<root>/engine/` (an [EngineStore], checked exactly as the translation engine is: the note and the size for [installed], the
 * whole SHA-256 before it is loaded). [engine] is null where there is no engine for the phone: nothing is ever installed there.
 */
class WritingStore(val root: File, val catalog: WritingCatalog, abi: String?) {
    val engine = EngineStore(root, catalog.engine(abi))

    fun modelFile(pin: WritingModelPin = catalog.model): File = File(root, pin.name)

    fun modelInstalled(pin: WritingModelPin = catalog.model): Boolean = ModelStore.verified(root, pin.name, pin.sha256, pin.bytes)

    /** The model on the phone (the larger one when, for a moment, both are), or null. */
    fun installedModel(): WritingModelPin? = catalog.models.lastOrNull { modelInstalled(it) }

    /** A model and the engine are on the phone, verified for this build's pins (the cheap check: notes and sizes). */
    fun installed(): Boolean = engine.pin != null && installedModel() != null && engine.installed()

    /** Deletes the models other than [keep], with their notes and partial downloads (after a switch arrived). */
    fun removeOtherModels(keep: WritingModelPin) {
        for (m in catalog.models) {
            if (m.name == keep.name) continue
            root.listFiles()?.filter { it.isFile && it.name.startsWith(m.name) }?.forEach { it.delete() }
        }
    }

    /** The room writing help takes: the model, its note, partial downloads, and the engine. */
    fun bytesOnDisk(): Long = (root.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L) + engine.bytesOnDisk()

    /** Deletes everything writing help downloaded. */
    fun remove(): Boolean = !root.exists() || root.deleteRecursively()
}
