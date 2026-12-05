package io.github.namanwtf.kaon.keyboard

import android.content.res.AssetManager

/** Where layout text comes from; the app reads assets, tests use a map. */
interface LayoutSource {
    /** Ids (file names without `.layout`) of every available layout. */
    fun ids(): List<String>

    /** The text of layout [id], or null if it does not exist. */
    fun read(id: String): String?
}

class AssetLayoutSource(private val assets: AssetManager, private val dir: String = "layouts") : LayoutSource {
    override fun ids(): List<String> =
        (assets.list(dir) ?: emptyArray()).filter { it.endsWith(EXT) }.map { it.removeSuffix(EXT) }.sorted()

    override fun read(id: String): String? = try {
        assets.open("$dir/$id$EXT").bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: java.io.FileNotFoundException) {
        null
    }

    companion object {
        const val EXT = ".layout"
    }
}

/** Loads, parses and caches layouts, and derives the variants (number row, email, URL). Not thread safe: use from the main thread. */
class LayoutRepository(private val source: LayoutSource) {
    private val parsed = HashMap<String, KeyboardLayout>()
    private val derived = HashMap<String, KeyboardLayout>()

    /** Ids of the language (letters) layouts, in file name order. */
    val languageIds: List<String> by lazy {
        source.ids().filter { id -> runCatching { get(id).isLetterPage }.getOrDefault(false) }
    }

    fun get(id: String): KeyboardLayout = parsed.getOrPut(id) {
        val text = source.read(id) ?: throw IllegalArgumentException("no layout '$id'")
        LayoutParser.parse(id, text)
    }

    fun getOrNull(id: String): KeyboardLayout? = runCatching { get(id) }.getOrNull()

    /** The language layouts with their names, for pickers: pairs of (id, name), sorted by name (accents and case ignored). */
    fun languages(): List<Pair<String, String>> {
        val collator = java.text.Collator.getInstance(java.util.Locale.ROOT).apply { strength = java.text.Collator.PRIMARY }
        return languageIds.map { it to get(it).name }.sortedWith { a, b -> collator.compare(a.second, b.second) }
    }

    /**
     * The page to show for a request.
     *
     * @param languageId language layout id, falls back to [DEFAULT_LANGUAGE] if unknown
     * @param layer which page; for [LayerKind.LETTERS] the language layout, otherwise the shared page
     * @param voiceKey add the microphone key to a plain text letters page
     */
    fun resolve(
        languageId: String,
        layer: LayerKind,
        variant: FieldVariant,
        numberRow: Boolean,
        voiceKey: Boolean = false,
    ): KeyboardLayout {
        val key = "$languageId|${layer.id}|${variant.name}|$numberRow|$voiceKey"
        return derived.getOrPut(key) {
            when (layer) {
                LayerKind.LETTERS -> {
                    val base = getOrNull(languageId) ?: get(DEFAULT_LANGUAGE)
                    val withVariant = LayoutTransforms.forVariant(base, variant)
                    val withNumbers = if (numberRow) LayoutTransforms.withNumberRow(withVariant) else withVariant
                    if (voiceKey) LayoutTransforms.withVoiceKey(withNumbers, variant) else withNumbers
                }
                else -> relabelLettersKey(get(layer.id), getOrNull(languageId)?.lettersLabel ?: "ABC")
            }
        }
    }

    /** The shared pages say "ABC" on their way-back key; show the active language's own label instead. */
    private fun relabelLettersKey(page: KeyboardLayout, label: String): KeyboardLayout {
        if (page.lettersLabel == label) return page
        val rows = page.rows.map { row ->
            RowDef(row.keys.map { k -> if (k.type == KeyType.LAYER_SWITCH && k.target == LayerKind.LETTERS) k.copy(label = label, shiftedLabel = label) else k })
        }
        return page.withRows(rows)
    }

    companion object {
        const val DEFAULT_LANGUAGE = "en_qwerty"
    }
}
