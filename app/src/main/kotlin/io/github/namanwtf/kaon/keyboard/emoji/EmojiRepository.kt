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
) {
    val search: EmojiSearch by lazy { EmojiSearch(list.entries) }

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
                val callbacks = ArrayList(waiting)
                waiting.clear()
                for (cb in callbacks) cb()
            })
        }
    }

    /** Frees the data (memory pressure, or the keyboard is gone); it is read again when needed. */
    fun release() {
        generation++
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
        return EmojiData(list, flags, language, probe, lang, suggest)
    }

    companion object {
        const val FALLBACK_LANGUAGE = "en"
    }
}
