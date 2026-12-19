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

    private var languageIdsRead: List<String>? = null

    /** Ids of the language (letters) layouts, in file name order. */
    val languageIds: List<String>
        get() = languageIdsRead ?: source.ids().filter { id -> runCatching { get(id).isLetterPage }.getOrDefault(false) }.also { languageIdsRead = it }

    /** Forgets every layout read so far: the next request reads the source again (the user saved or deleted a layout of their own). */
    fun invalidate() {
        parsed.clear()
        derived.clear()
        languageIdsRead = null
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
     * @param emojiKey add the emoji key to a plain text letters page (where the microphone key would go)
     * @param languageKey keep the globe key; false leaves it out of every page and gives its width to the space bar (a symbols
     *   page then offers the keyboard picker on its comma's long press)
     * @param commaActions [PopupActions] added to the comma key's long press on a letters page
     */
    fun resolve(
        languageId: String,
        layer: LayerKind,
        variant: FieldVariant,
        numberRow: Boolean,
        voiceKey: Boolean = false,
        emojiKey: Boolean = false,
        languageKey: Boolean = true,
        commaActions: List<String> = emptyList(),
    ): KeyboardLayout {
        val key = "$languageId|${layer.id}|${variant.name}|$numberRow|$voiceKey|$emojiKey|$languageKey|${commaActions.joinToString("")}"
        return derived.getOrPut(key) {
            val page = when (layer) {
                LayerKind.LETTERS -> {
                    val base = getOrNull(languageId) ?: get(DEFAULT_LANGUAGE)
                    val withVariant = LayoutTransforms.forVariant(base, variant)
                    val withNumbers = if (numberRow) LayoutTransforms.withNumberRow(withVariant) else withVariant
                    val withVoice = if (voiceKey) LayoutTransforms.withVoiceKey(withNumbers, variant) else withNumbers
                    val withEmoji = if (emojiKey) LayoutTransforms.withEmojiKey(withVoice, variant) else withVoice
                    LayoutTransforms.withCommaActions(withEmoji, commaActions)
                }
                else -> relabelLettersKey(get(layer.id), getOrNull(languageId)?.lettersLabel ?: "ABC")
            }
            // without the globe a symbols page keeps a way to other keyboards: its comma's long press
            if (languageKey) page else LayoutTransforms.withoutLanguageKeyKeepingPicker(page)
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
