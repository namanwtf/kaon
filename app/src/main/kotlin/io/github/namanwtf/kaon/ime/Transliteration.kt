package io.github.namanwtf.kaon.ime

import android.content.res.AssetManager
import io.github.namanwtf.kaon.prediction.translit.TranslitTable
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Hindi (Latin to Devanagari)", the layout `hi_translit_qwerty`: Hindi typed in Latin letters on a QWERTY keyboard and written
 * in Devanagari ("kya haal hai" becomes क्या हाल है). Opt-in like any language: nothing changes for anyone who does not add it,
 * and Hinglish (`hi_latn_qwerty`, Hindi in Latin letters) is a separate layout that stays as it is.
 *
 * The layout's dictionary language is `hi` ([KdicDictionaries.languageOf]): the words it writes are Devanagari Hindi, so they
 * are learned with (and next words come from) the Devanagari Hindi of the InScript layout. The Latin side is
 * [TransliteratingSuggestionProvider]: the table of Latin spellings ([TranslitTable], `assets/translit/hi.tsv`) and the rules.
 * See docs/MULTILANGUAGE.md, "Hindi in Latin letters, written in Devanagari".
 */
object Transliteration {
    /** The layout id; its second part ("translit") marks a transliterating layout. */
    const val LAYOUT_ID = "hi_translit_qwerty"

    /** The table, in the app's assets. */
    const val TABLE_ASSET = "translit/hi.tsv"

    private const val MARK = "translit"

    /** True if [layoutId] types Latin letters that are written in another script (`hi_translit_qwerty`). */
    fun isLayout(layoutId: String?): Boolean = layoutId != null && layoutId.split('_').getOrNull(1) == MARK

    /** True if [word] is letters a-z only (either case): what the table and the rules write in Devanagari. */
    fun isLatinWord(word: String): Boolean = word.isNotEmpty() && word.all { it in 'a'..'z' || it in 'A'..'Z' }

    /**
     * True if every letter of [word] is Devanagari (and it has one): a word the layout wrote, which is learned as Hindi. A word
     * of both scripts ("क्याh", a Latin letter typed onto a Devanagari word) is not.
     */
    fun isDevanagari(word: String): Boolean {
        var any = false
        for (c in word) {
            if (c in 'ऀ'..'ॿ') any = true else if (Character.isLetter(c)) return false
        }
        return any
    }

    /**
     * The script voice typing writes on [layoutId], whose keys are in [script]: Devanagari on this layout (its text is
     * Devanagari Hindi, so dictation is the Hindi of hi-IN, not Hinglish's Latin letters), [script] on every other layout.
     */
    fun voiceScript(layoutId: String?, script: String): String = if (isLayout(layoutId)) "devanagari" else script
}

/**
 * The transliteration table of [Transliteration], read on first use (about 1.5 MB of text, kept as about 1.1 MB) and shared by the
 * suggestions and the swipe words, so it is read once. It is kept only while the layout is in use ([use]): when another layout
 * is used or the keyboard is released ([release]) it is freed, and a reader that comes late (the swipe thread building its word
 * list after the switch) still gets a table but nothing is kept. A missing or damaged file means no table: the rules alone then
 * (it is not read again until [release]). Thread safe; [release] and [use] never wait for a read in progress.
 */
class TranslitTables(private val open: () -> InputStream?) {
    @Volatile
    private var table: TranslitTable? = null

    @Volatile
    private var failed = false

    /** Whether the layout is in use, so a table read is kept. */
    @Volatile
    private var inUse = false

    /** Bumped by [release]: a read that started before it does not keep its table. */
    private val generation = AtomicInteger()

    private val lock = Any()

    private val present: Boolean by lazy { runCatching { open()?.use { true } ?: false }.getOrDefault(false) }

    /** True if there is a table file and it was not found damaged. Cheap after the first call. */
    fun isAvailable(): Boolean = table != null || (!failed && present)

    /** The layout is in use ([on]): a table read from now on is kept. Off frees it, as [release] does. Never waits. */
    fun use(on: Boolean) {
        if (on) {
            inUse = true
        } else if (inUse || table != null) {
            release()
        }
    }

    /**
     * The table, read on first use (a background thread: it takes a few tens of milliseconds); null if there is none or it is
     * damaged. Kept for the next call only while the layout is in use ([use]).
     */
    fun get(): TranslitTable? {
        table?.let { return it }
        if (failed) return null
        synchronized(lock) {
            table?.let { return it }
            if (failed) return null
            val gen = generation.get()
            val t = try {
                open()?.use { TranslitTable.read(it) }
            } catch (e: IOException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: OutOfMemoryError) {
                return null // perhaps not the file: tried again next time
            }
            if (gen == generation.get()) {
                if (t == null) failed = true else if (inUse) table = t
            }
            return t
        }
    }

    /** The table if it is held, else null: never reads a file. */
    fun peek(): TranslitTable? = table

    /** Frees the table (another layout, the keyboard is gone, or memory is short); the next [get] reads it again. Never waits. */
    fun release() {
        generation.incrementAndGet()
        inUse = false
        table = null
        failed = false
    }

    companion object {
        fun fromAssets(assets: AssetManager): TranslitTables = TranslitTables {
            try {
                assets.open(Transliteration.TABLE_ASSET)
            } catch (_: IOException) {
                null
            }
        }
    }
}
