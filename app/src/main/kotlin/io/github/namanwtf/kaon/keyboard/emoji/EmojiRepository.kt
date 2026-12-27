package io.github.namanwtf.kaon.keyboard.emoji

import android.content.res.AssetManager
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.Executor

/** A loaded emoji list with the answer to "can this phone draw it", and the search over its names. */
class EmojiData(
    val list: EmojiList,
    private val supported: BooleanArray,
    val nameLanguage: String,
    private val probe: GlyphProbe,
    /**
     * The language of the layout this was loaded for, as [EmojiRepository.suggestLanguageOf] gives it ("de" for "de_qwertz",
     * "hi_latn" for Hinglish), which may differ from [nameLanguage] (names fall back to English).
     */
    val layoutLanguage: String = nameLanguage,
    /** The words that suggest an emoji while typing, only for a language that has its own list (English words are not suggested in a German field). */
    val suggest: EmojiWordIndex? = null,
    /** The chat words and short phrases that suggest an emoji ("happy birthday", "omw"), for the same languages as [suggest]. */
    val chat: EmojiWordIndex? = null,
    /**
     * The names language this was loaded for: the layout's ("hi_latn" for Hinglish) with "Emoji search in your language" on,
     * "en" with it off (the names of 0.1.13). [nameLanguage] is what was found for it.
     */
    val namesWanted: String = nameLanguage,
    /** Every kaomoji group of the file ([Kaomoji]); empty when there is no file. */
    private val kaomojiAll: List<KaomojiGroup> = emptyList(),
) {
    /**
     * The kaomoji groups of the panel's kaomoji tab, with only the kaomoji this phone can draw. Checked the first time they are
     * asked for: on the loading thread when the tab is on ([EmojiRepository.kaomojiWanted]), never when it is off.
     */
    val kaomoji: List<KaomojiGroup> by lazy { Kaomoji.drawable(kaomojiAll, probe) }

    /** The kaomoji tab's label this phone can draw ([Kaomoji.tabLabel]); asked for with [kaomoji]. */
    val kaomojiTab: String by lazy { Kaomoji.tabLabel(probe) }

    @Volatile
    private var built: EmojiSearch? = null

    /** The search over the names, or null while it has not been built ([buildSearch] does that, on the loading thread). */
    fun searchIfReady(): EmojiSearch? = built

    /** Builds the search index once (a moment's work: not for the main thread). */
    fun buildSearch(): EmojiSearch = built ?: synchronized(this) { built ?: EmojiSearch(list.entries).also { built = it } }

    /** The search; built on the spot if nobody did yet (tests and tools). */
    val search: EmojiSearch get() = buildSearch()

    fun isSupported(e: EmojiEntry): Boolean = supported[e.index]

    private val toneChecked = HashMap<String, Boolean>()

    /** The text to show and to insert for [e] with skin tone [tone] (0..4, or -1 for the plain emoji); the plain one when the font lacks the variant. */
    fun textFor(e: EmojiEntry, tone: Int): String {
        val variants = e.tones ?: return e.text
        if (tone !in 0..4) return e.text
        val v = variants[tone]
        val ok = synchronized(toneChecked) { toneChecked.getOrPut(v) { probe.canDraw(v) } }
        return if (ok) v else e.text
    }

    /** Whether the five variants of [e] can all be drawn (the tone popup is offered only then). */
    fun hasTones(e: EmojiEntry): Boolean = e.tones?.all { v -> synchronized(toneChecked) { toneChecked.getOrPut(v) { probe.canDraw(v) } } } == true
}

/** Where the emoji files come from: the APK's assets. */
interface EmojiSource {
    fun open(file: String): java.io.InputStream?
    fun has(file: String): Boolean
}

class AssetEmojiSource(private val assets: AssetManager) : EmojiSource {
    private val present: Set<String> by lazy { (assets.list(DIR) ?: emptyArray()).toSet() }
    override fun has(file: String) = file in present
    override fun open(file: String): java.io.InputStream? = try { assets.open("$DIR/$file") } catch (_: IOException) { null }

    private companion object {
        const val DIR = "emoji"
    }
}

/**
 * Loads the emoji list lazily, once, on a background thread (never on the main one), and keeps it until [release]. The
 * answer to "which emoji can this phone draw" is read from a small cache file keyed by the Android build and the emoji font
 * (see [EmojiSupport]). [post] hands a callback to the main thread.
 */
class EmojiRepository(
    private val source: EmojiSource,
    private val cacheFile: File?,
    private val executor: Executor,
    private val post: (Runnable) -> Unit,
    private val probe: GlyphProbe,
    private val keyParts: () -> Triple<Int, String, String>,
) {
    @Volatile
    var data: EmojiData? = null
        private set

    private var generation = 0
    private var loadingLanguage: String? = null
    private var failedLanguage: String? = null
    private val waiting = ArrayList<() -> Unit>()

    /** The language code of a layout id ("de_qwertz" is "de"). */
    fun languageOf(layoutId: String): String = layoutId.substringBefore('_').lowercase()

    /**
     * The language whose suggestion lists (suggest_<lang>.txt, chat_<lang>.txt) are read for [layoutId]: its language, or
     * "hi_latn" for Hinglish, which is written in Latin letters ("Hindi (Latin to Devanagari)" writes Devanagari: "hi").
     */
    fun suggestLanguageOf(layoutId: String): String {
        val l = layoutId.lowercase()
        return if (l.startsWith("hi_latn")) "hi_latn" else languageOf(l)
    }

    /**
     * "Emoji search in your language" (on by default): the names and search keywords of the layout's language, English words
     * still finding every emoji. Off: English names only, as in 0.1.13. Main thread; data for the other choice is read again.
     */
    var localNames = true

    /** The kaomoji tab is on: the kaomoji are checked against the fonts while the data is read, off the main thread. */
    @Volatile
    var kaomojiWanted = false

    /** The names file wanted for [layoutId]: its language, with the script when the layout gives one ("hi_latn"), or English. */
    fun namesFor(layoutId: String): String = if (localNames) namesLanguageOf(layoutId) else FALLBACK_LANGUAGE

    /** Whether [d] is the data for [layoutId] as things are set now. */
    fun isFor(d: EmojiData, layoutId: String): Boolean = d.layoutLanguage == suggestLanguageOf(layoutId) && d.namesWanted == namesFor(layoutId)

    private fun keyOf(layoutId: String) = suggestLanguageOf(layoutId) + "|" + namesFor(layoutId)

    /**
     * Makes the data for [layoutId]'s language available; [onReady] runs on the main thread when it is (at once if it is). Names fall
     * back to English when there is no names file for the language. Main thread only.
     */
    fun ensureLoaded(layoutId: String, onReady: () -> Unit = {}) {
        val wanted = keyOf(layoutId)
        val lang = suggestLanguageOf(layoutId)
        val names = namesFor(layoutId)
        val current = data
        if (current != null && isFor(current, layoutId)) {
            onReady()
            return
        }
        // a load that failed is not tried again until something changes (see [clearFailure]), so there is no loop of reads
        if (failedLanguage == wanted) {
            onReady()
            return
        }
        waiting += onReady
        if (loadingLanguage == wanted) return
        loadingLanguage = wanted
        val gen = ++generation
        executor.execute {
            val loaded = try { read(lang, names) } catch (_: IOException) { null } catch (_: RuntimeException) { null }
            post(Runnable {
                if (gen != generation) return@Runnable // released, or another language asked for meanwhile
                loadingLanguage = null
                data = loaded
                failedLanguage = if (loaded == null) wanted else null
                val callbacks = ArrayList(waiting)
                waiting.clear()
                for (cb in callbacks) cb()
            })
        }
    }

    /** Whether the last read for [layoutId]'s language failed (and none has been tried since). */
    fun hasFailed(layoutId: String): Boolean = failedLanguage == keyOf(layoutId)

    /** Allows a new try after a failed read: a new field, another language, or the user opening the panel again. */
    fun clearFailure() {
        failedLanguage = null
    }

    /**
     * Builds the search index on the loading thread; [onReady] runs on the main thread (at once when it exists already). Without
     * this the first search would build it while the user waits on the main thread.
     */
    fun prepareSearch(d: EmojiData, onReady: () -> Unit) {
        if (d.searchIfReady() != null) {
            onReady()
            return
        }
        executor.execute {
            d.buildSearch()
            post(Runnable { onReady() })
        }
    }

    /** Frees the data (memory pressure, or the keyboard is gone); it is read again when needed. */
    fun release() {
        generation++
        failedLanguage = null
        loadingLanguage = null
        waiting.clear()
        data = null
    }

    private fun read(lang: String, namesWanted: String): EmojiData {
        val list = (source.open("emoji.txt") ?: throw IOException("emoji.txt is missing")).use { EmojiParser.parseList(InputStreamReader(it, Charsets.UTF_8)) }
        fun names(l: String) = source.open("names_$l.txt")?.use { EmojiParser.parseNames(InputStreamReader(it, Charsets.UTF_8)) }
        var language = namesWanted
        if (namesWanted != FALLBACK_LANGUAGE) {
            // the layout's language first, English beside it (so English words still find an emoji) and where it has no name;
            // a language that has no file of its own (or a file for another emoji list) gets English, as before
            val own = names(namesWanted)
            val english = names(FALLBACK_LANGUAGE)
            language = when {
                own != null && english != null && list.applyNames(english) && list.applyLocalNames(own) -> namesWanted
                english != null && list.applyNames(english) -> FALLBACK_LANGUAGE
                own != null && list.applyNames(own) -> namesWanted // no English file (tests, tools): the file as it is
                else -> namesWanted
            }
        } else {
            names(FALLBACK_LANGUAGE)?.let { list.applyNames(it) }
        }
        val (sdk, fingerprint, font) = keyParts()
        val flags = EmojiSupport.load(list, EmojiSupport.cacheKey(sdk, fingerprint, list.setHash, font), cacheFile, probe)
        val suggest = if (source.has("suggest_$lang.txt")) {
            source.open("suggest_$lang.txt")?.use { EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size) }
        } else null
        val chat = if (suggest != null && source.has("chat_$lang.txt")) {
            source.open("chat_$lang.txt")?.use { EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size) }
        } else null
        val kaomoji = source.open(Kaomoji.FILE)?.use { Kaomoji.parse(InputStreamReader(it, Charsets.UTF_8)) }.orEmpty()
        return EmojiData(list, flags, language, probe, lang, suggest, chat, namesWanted, kaomoji).also {
            if (kaomojiWanted) {
                it.kaomoji
                it.kaomojiTab
            }
        }
    }

    companion object {
        const val FALLBACK_LANGUAGE = "en"

        /** The names language whose search composes the keys into Hangul syllables ([EmojiController.typeSearch]). */
        const val KOREAN = "ko"

        /**
         * "hi_latn" for "hi_latn_qwerty" (Hinglish, Hindi in Latin letters), "de" for "de_qwertz". "hi_translit_qwerty" (Hindi
         * typed in Latin letters, written in Devanagari) searches with Hinglish's names too: the search is typed on its Latin keys.
         * The other Latin-letters layouts of the Indian languages ("bn_translit_qwerty") have no such names: English.
         */
        fun namesLanguageOf(layoutId: String): String {
            // Korean's names come with its emoji download (English until then); Japanese and Chinese are typed in romaji and
            // Pinyin, which names in kanji and Hanzi cannot be searched with: English's (docs/CJK.md)
            if (io.github.namanwtf.kaon.ime.cjk.Cjk.isLayout(layoutId)) {
                return if (io.github.namanwtf.kaon.ime.cjk.Cjk.isKorean(layoutId)) KOREAN else FALLBACK_LANGUAGE
            }
            val parts = layoutId.lowercase().split('_')
            if (parts.size >= 2 && parts[1] == "translit" && parts[0] != "hi") return FALLBACK_LANGUAGE
            return if (parts.size >= 2 && (parts[1] == "latn" || parts[1] == "translit")) parts[0] + "_latn" else parts[0]
        }
    }
}
