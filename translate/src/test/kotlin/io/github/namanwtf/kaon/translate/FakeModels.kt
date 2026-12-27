package io.github.namanwtf.kaon.translate

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

/**
 * A tiny fake "model" for the tests: the model file of a direction is a word list (`word<TAB>translation` per line), and
 * [FakeEngine] translates word by word with it, keeping the words it does not know. Three directions are in [CATALOG]:
 * English to Hindi, Hindi to English and English to Spanish with Spanish to English, so that a route through English can be
 * tested too. [install] writes a direction's files and pin notes into a [ModelStore] the way the downloader leaves them.
 */
object FakeModels {
    val WORDS: Map<String, Map<String, String>> = mapOf(
        "en-hi" to mapOf("hello" to "नमस्ते", "friend" to "दोस्त", "water" to "पानी"),
        "hi-en" to mapOf("नमस्ते" to "hello", "दोस्त" to "friend", "पानी" to "water", "कल" to "tomorrow", "मिलते" to "meet", "हैं" to "we"),
        "en-es" to mapOf("hello" to "hola", "friend" to "amigo", "water" to "agua", "tomorrow" to "mañana", "meet" to "vemos", "we" to "nos"),
        "es-en" to mapOf("hola" to "hello", "amigo" to "friend", "agua" to "water"),
    )

    fun modelText(direction: String): String = WORDS.getValue(direction).entries.joinToString("\n") { "${it.key}\t${it.value}" } + "\n"

    fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun vocab(direction: String) = "vocab of $direction\n".toByteArray()
    private fun lex(direction: String) = "lex of $direction\n".toByteArray()

    /** A catalog of the four fake directions, in the format of models.tsv. */
    val CATALOG: ModelCatalog by lazy {
        val tsv = buildString {
            append("# fake catalog\nrelease\ttranslate-models-1\n")
            for (d in WORDS.keys) {
                val c = d.replace("-", "")
                fun row(kind: String, name: String, bytes: ByteArray) =
                    append("$d\ttiny\t$kind\t$name.gz\t${sha(bytes)}\t${bytes.size}\t${bytes.size}\n")
                row("model", "model.$c.intgemm.alphas.bin", modelText(d).toByteArray())
                row("vocab", "vocab.$c.spm", vocab(d))
                row("lex", "lex.50.50.$c.s2t.bin", lex(d))
            }
        }
        ModelCatalog.parse(ByteArrayInputStream(tsv.toByteArray()))
    }

    /** Writes [direction]'s files with pin notes into [store], as a finished download leaves them. */
    fun install(store: ModelStore, direction: String) {
        val model = CATALOG.model(Direction.parse(direction)!!)!!
        val dir = store.dir(model.direction).apply { mkdirs() }
        for (f in model.files) {
            val bytes = when (f.kind) {
                FileKind.MODEL -> modelText(direction).toByteArray()
                FileKind.VOCAB, FileKind.SRC_VOCAB, FileKind.TRG_VOCAB -> vocab(direction)
                FileKind.LEX -> lex(direction)
            }
            File(dir, f.localName).writeBytes(bytes)
            File(dir, f.localName + ModelStore.NOTE_SUFFIX).writeText(f.sha256)
        }
    }
}

/** Translates word by word with the fake model files of [store] (see [FakeModels]); counts what it was asked. */
class FakeEngine(private val store: ModelStore, private val catalog: ModelCatalog = FakeModels.CATALOG) : TranslationEngine {
    var calls = 0
    var opened = 0
    var closed = 0
    var failWith: String? = null
    val routes = mutableListOf<List<Direction>>()
    private val open = HashMap<Direction, Map<String, String>>()

    private fun table(d: Direction): Map<String, String> = open.getOrPut(d) {
        opened++
        val model = catalog.model(d) ?: throw TranslationException("no model for $d")
        val file = store.file(model, FileKind.MODEL)
        if (!file.isFile) throw TranslationException("missing $file")
        file.readLines().filter { it.contains('\t') }.associate { it.substringBefore('\t') to it.substringAfter('\t') }
    }

    override fun translate(text: String, route: List<Direction>): String {
        calls++
        routes += route
        failWith?.let { throw TranslationException(it) }
        var out = text
        for (d in route) {
            val t = table(d)
            out = out.split(' ').joinToString(" ") { w -> t[w.lowercase()] ?: w }
        }
        return out
    }

    override fun close() {
        if (open.isNotEmpty()) closed++
        open.clear()
    }
}
