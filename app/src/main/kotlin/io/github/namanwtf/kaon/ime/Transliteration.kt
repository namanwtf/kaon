package io.github.namanwtf.kaon.ime

import android.content.Context
import android.content.res.AssetManager
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.prediction.translit.IndicRules
import io.github.namanwtf.kaon.prediction.translit.LatinToDevanagari
import io.github.namanwtf.kaon.prediction.translit.TranslitTable
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The layouts that type Latin letters and write another script: "Hindi (Latin to Devanagari)", `hi_translit_qwerty` (Hindi typed
 * in Latin letters on a QWERTY keyboard and written in Devanagari: "kya haal hai" becomes क्या हाल है), and the same for Bengali,
 * Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam and Punjabi (`bn_translit_qwerty` and so on). Opt-in like any language: nothing changes for
 * anyone who does not add one, and Hinglish (`hi_latn_qwerty`, Hindi in Latin letters) is a separate layout that stays as it is.
 *
 * A layout's dictionary language is its first part ([KdicDictionaries.languageOf]: `hi`, `bn`, ...): the words it writes are in
 * the language's own script, so they are learned with (and next words come from) the words of its native-script layout. The
 * Latin side is [TransliteratingSuggestionProvider]: the table of Latin spellings ([TranslitTable], `assets/translit/<lang>.tsv`)
 * and the rules (Hindi's [LatinToDevanagari]; the others' `assets/translit/<lang>.rules`, read by [IndicRules]).
 * See docs/MULTILANGUAGE.md, "Hindi in Latin letters, written in Devanagari" and "The other Indian languages in Latin letters".
 */
object Transliteration {
    /** The Hindi layout's id; its second part ("translit") marks a transliterating layout. */
    const val LAYOUT_ID = "hi_translit_qwerty"

    /** Hindi's table, in the app's assets. */
    const val TABLE_ASSET = "translit/hi.tsv"

    private const val MARK = "translit"

    /** The language of the first layout, whose rules are code ([LatinToDevanagari]) rather than a file. */
    const val HINDI = "hi"

    /**
     * The languages a transliterating layout writes: the first code point of the script's Unicode block (each Indian script
     * has a block of 128) and the script's name as the layouts write it.
     */
    private val SCRIPTS = mapOf(
        "hi" to (0x900 to "devanagari"), "mr" to (0x900 to "devanagari"), "bn" to (0x980 to "bengali"),
        "gu" to (0xA80 to "gujarati"), "ta" to (0xB80 to "tamil"), "te" to (0xC00 to "telugu"), "kn" to (0xC80 to "kannada"),
        "ml" to (0xD00 to "malayalam"), "pa" to (0xA00 to "gurmukhi"),
    )

    /** The languages that have a transliterating layout, Hindi first. */
    val LANGUAGES: List<String> = SCRIPTS.keys.toList()

    /** True if [layoutId] types Latin letters that are written in another script (`hi_translit_qwerty`, `bn_translit_qwerty`). */
    fun isLayout(layoutId: String?): Boolean = layoutId != null && layoutId.split('_').getOrNull(1) == MARK

    /** The language [layoutId] writes (`hi`, `bn`, ...) if it is a transliterating layout of a language listed here, else null. */
    fun language(layoutId: String?): String? =
        if (isLayout(layoutId)) layoutId!!.substringBefore('_').takeIf { it in SCRIPTS } else null

    /** The table of [language], in the app's assets. */
    fun tableAsset(language: String): String = "translit/$language.tsv"

    /** The rules of [language] (not Hindi's, which are [LatinToDevanagari]), in the app's assets. */
    fun rulesAsset(language: String): String = "translit/$language.rules"

    /** The first code point of the Unicode block [language] is written in, or -1 for a language not listed here. */
    fun block(language: String): Int = SCRIPTS[language]?.first ?: -1

    /** True if [word] is letters a-z only (either case): what the table and the rules write in the native script. */
    fun isLatinWord(word: String): Boolean = word.isNotEmpty() && word.all { it in 'a'..'z' || it in 'A'..'Z' }

    /**
     * True if every letter of [word] is Devanagari (and it has one): a word the layout wrote, which is learned as Hindi. A word
     * of both scripts ("क्याh", a Latin letter typed onto a Devanagari word) is not.
     */
    fun isDevanagari(word: String): Boolean = isNative(word, HINDI)

    /**
     * True if every letter of [word] is in the script of [language] (and it has one): a word its layout wrote, which is learned
     * in that language. A word of both scripts (a Latin letter typed onto a Bengali word) is not; nor any word of a language
     * not listed here.
     */
    fun isNative(word: String, language: String): Boolean {
        val base = block(language)
        if (base < 0) return false
        var any = false
        for (c in word) {
            if (c.code in base until base + BLOCK) any = true else if (Character.isLetter(c)) return false
        }
        return any
    }

    /**
     * The script voice typing writes on [layoutId], whose keys are in [script]: on a transliterating layout its language's
     * script (Devanagari on Hindi's: its text is Devanagari Hindi, so dictation is the Hindi of hi-IN, not Hinglish's Latin
     * letters), [script] on every other layout.
     */
    fun voiceScript(layoutId: String?, script: String): String =
        if (isLayout(layoutId)) SCRIPTS[language(layoutId)]?.second ?: "devanagari" else script

    private const val BLOCK = 0x80
}

/**
 * The transliteration tables of [Transliteration], each read on first use (Hindi's is about 1.5 MB of text, kept as about 1.1 MB;
 * the others 1.7 to 2.5 MB, kept as 1.2 to 1.8 MB) and shared by the suggestions and the swipe words, so it is read once. One
 * table is kept at a time, and only while its layout is in use ([use]): when another layout is used or the keyboard is released
 * ([release]) it is freed, and a reader that comes late (the swipe thread building its word list after the switch) still gets a
 * table but nothing is kept. A missing or damaged file (or one in another script than its language's) means no table: the rules
 * alone then (it is not read again until [release]). [open] opens the table of a language (the last parameter, so that
 * `TranslitTables { ... }` gives it), [openRules] its rules file (a few hundred bytes, read once and kept: Hindi's rules are code). Thread safe; [release] and [use] never wait for a read in progress.
 */
class TranslitTables(
    private val openRules: (language: String) -> InputStream? = { null },
    private val open: (language: String) -> InputStream?,
) {
    /** The table held, with its language. */
    @Volatile
    private var held: Pair<String, TranslitTable>? = null

    /** The languages whose table was found missing or damaged (cleared by [release]). */
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The language whose layout is in use, so its table read is kept; null for none. */
    @Volatile
    private var inUse: String? = null

    /** Bumped by [release]: a read that started before it does not keep its table. */
    private val generation = AtomicInteger()

    private val lock = Any()

    private val present = ConcurrentHashMap<String, Boolean>()

    private val rules = ConcurrentHashMap<String, (String) -> List<String>>()

    /** True if there is a table file for [language] and it was not found damaged. Cheap after the first call. */
    fun isAvailable(language: String): Boolean = peek(language) != null || (language !in failed &&
        present.getOrPut(language) { runCatching { open(language)?.use { true } ?: false }.getOrDefault(false) })

    /**
     * The layout of [language] is in use: a table of it read from now on is kept, and another language's table is freed. Null
     * (no transliterating layout) frees it, as [release] does. Never waits.
     */
    fun use(language: String?) {
        if (language != null) {
            if (held?.first.let { it != null && it != language }) release()
            inUse = language
        } else if (inUse != null || held != null) {
            release()
        }
    }

    /**
     * The table of [language], read on first use (a background thread: it takes a few tens of milliseconds); null if there is
     * none or it is damaged. Kept for the next call only while the layout of [language] is in use ([use]).
     */
    fun get(language: String): TranslitTable? {
        peek(language)?.let { return it }
        if (language in failed) return null
        synchronized(lock) {
            peek(language)?.let { return it }
            if (language in failed) return null
            val gen = generation.get()
            val t = try {
                open(language)?.use { TranslitTable.read(it) }?.takeIf { it.base == Transliteration.block(language) }
            } catch (e: IOException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: OutOfMemoryError) {
                return null // perhaps not the file: tried again next time
            }
            if (gen == generation.get()) {
                if (t == null) failed += language else if (inUse == language) held = language to t
            }
            return t
        }
    }

    /** The table of [language] if it is held, else null: never reads a file. */
    fun peek(language: String): TranslitTable? = held?.takeIf { it.first == language }?.second

    /**
     * The rules of [language]: what a Latin word is in its script when the table does not have it ([LatinToDevanagari] for
     * Hindi; the language's rules file, read once, for the others). A missing or damaged file gives no words (the table alone).
     */
    fun rules(language: String): (String) -> List<String> {
        if (language == Transliteration.HINDI) return LatinToDevanagari::transliterate
        rules[language]?.let { return it }
        val r: (String) -> List<String> = try {
            openRules(language)?.use { IndicRules.parse(it.readBytes().toString(Charsets.UTF_8)) }?.let { it::transliterate }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } ?: run {
            rulesMissing += language
            { _ -> emptyList() }
        }
        return rules.putIfAbsent(language, r) ?: r
    }

    /** The languages whose rules file was not there: looked for again after [release] (a language pack may have come). */
    private val rulesMissing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Frees the table (another layout, the keyboard is gone, or memory is short); the next [get] reads it again. Never waits. */
    fun release() {
        generation.incrementAndGet()
        inUse = null
        held = null
        failed.clear()
        // a file found missing is looked for again (its language pack may have been downloaded); what was found stays known
        present.values.removeIf { !it }
        for (language in rulesMissing) rules.remove(language)
        rulesMissing.clear()
    }

    companion object {
        /**
         * The tables and rules of the APK (Hindi's), then of the language packs on the phone (the other Indian languages',
         * downloaded with their language: docs/MULTILANGUAGE.md, "Language packs").
         */
        fun fromAssetsAndPacks(context: Context): TranslitTables = TranslitTables(
            open = { language -> LanguagePacks.openTranslit(context, context.assets, Transliteration.tableAsset(language)) },
            openRules = { language -> LanguagePacks.openTranslit(context, context.assets, Transliteration.rulesAsset(language)) },
        )

        fun fromAssets(assets: AssetManager): TranslitTables = TranslitTables(
            open = { language -> openAsset(assets, Transliteration.tableAsset(language)) },
            openRules = { language -> openAsset(assets, Transliteration.rulesAsset(language)) },
        )

        private fun openAsset(assets: AssetManager, name: String): InputStream? = try {
            assets.open(name)
        } catch (_: IOException) {
            null
        }
    }
}
