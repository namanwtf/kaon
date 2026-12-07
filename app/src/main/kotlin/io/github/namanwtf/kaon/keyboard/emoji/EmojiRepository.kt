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
    /** The language of the layout this was loaded for ("de" for "de_qwertz"), which may differ from [nameLanguage] (names fall back to English). */
    val layoutLanguage: String = nameLanguage,
    /** The words that suggest an emoji while typing, only for a language that has its own list (English words are not suggested in a German field). */
    val suggest: EmojiWordIndex? = null,
    /** The chat words and short phrases that suggest an emoji ("happy birthday", "omw"), for the same languages as [suggest]. */
    val chat: EmojiWordIndex? = null,
) {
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
     * Makes the data for [layoutId]'s language available; [onReady] runs on the main thread when it is (at once if it is). Names fall
     * back to English when there is no names file for the language. Main thread only.
     */
    fun ensureLoaded(layoutId: String, onReady: () -> Unit = {}) {
        val wanted = languageOf(layoutId)
        val current = data
        if (current != null && current.layoutLanguage == wanted) {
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
            val loaded = try { read(wanted) } catch (_: IOException) { null } catch (_: RuntimeException) { null }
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
    fun hasFailed(layoutId: String): Boolean = failedLanguage == languageOf(layoutId)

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

    private fun read(lang: String): EmojiData {
        val list = (source.open("emoji.txt") ?: throw IOException("emoji.txt is missing")).use { EmojiParser.parseList(InputStreamReader(it, Charsets.UTF_8)) }
        var language = lang
        for (candidate in listOf(lang, FALLBACK_LANGUAGE).distinct()) {
            val names = source.open("names_$candidate.txt")?.use { EmojiParser.parseNames(InputStreamReader(it, Charsets.UTF_8)) } ?: continue
            if (list.applyNames(names)) {
                language = candidate
                break
            }
        }
        val (sdk, fingerprint, font) = keyParts()
        val flags = EmojiSupport.load(list, EmojiSupport.cacheKey(sdk, fingerprint, list.setHash, font), cacheFile, probe)
        val suggest = if (source.has("suggest_$lang.txt")) {
            source.open("suggest_$lang.txt")?.use { EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size) }
        } else null
        val chat = if (suggest != null && source.has("chat_$lang.txt")) {
            source.open("chat_$lang.txt")?.use { EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size) }
        } else null
        return EmojiData(list, flags, language, probe, lang, suggest, chat)
    }

    companion object {
        const val FALLBACK_LANGUAGE = "en"
    }
}
