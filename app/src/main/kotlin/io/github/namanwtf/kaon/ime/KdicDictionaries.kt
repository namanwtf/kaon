package io.github.namanwtf.kaon.ime

import android.content.res.AssetManager
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.Shorthand
import java.io.IOException
import java.io.InputStream

/** Where the `.kdic` dictionary files come from. */
interface DictionarySource {
    /** Is there a dictionary for [language] (a code such as "en")? Cheap. */
    fun has(language: String): Boolean

    /** The raw `<language>.kdic` bytes. */
    fun open(language: String): InputStream

    /** The chat shorthand file (`assets/shorthand/shorthand.txt`, see [Shorthand]), or null if there is none. */
    fun openShorthand(): InputStream? = null

    /**
     * The word pairs [language] had in 0.1.16 (`<language>.kdp`, see [KdicDictionary.withPairsFrom]), or null if there are none:
     * only the languages of [KdicDictionaries.OLDER_PAIRS] have them.
     */
    fun openOlderPairs(language: String): InputStream? = null

    /**
     * The next-word pairs of [language] that come in a file of their own (`<language>.kdp`, see
     * [KdicDictionary.withPairsFrom]), or null: only a language pack has them, for a language whose dictionary has no pairs of
     * its own (docs/MULTILANGUAGE.md, "Language packs"). [KdicDictionaries] reads them with the dictionary.
     */
    fun openPairs(language: String): InputStream? = null
}

/** Reads `assets/dicts/<language>.kdic` from the APK (compressed there like every asset; the stream inflates it as it is read). */
class AssetDictionarySource(private val assets: AssetManager) : DictionarySource {
    private val present: Set<String> by lazy {
        (assets.list(DIR) ?: emptyArray()).filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }.toSet()
    }

    override fun has(language: String) = language in present
    override fun open(language: String): InputStream = assets.open("$DIR/$language$SUFFIX")
    override fun openShorthand(): InputStream? = try { assets.open(SHORTHAND) } catch (_: IOException) { null }
    override fun openOlderPairs(language: String): InputStream? = try { assets.open("$DIR/older/$language.kdp") } catch (_: IOException) { null }

    private companion object {
        const val DIR = "dicts"
        const val SUFFIX = ".kdic"
        const val SHORTHAND = "shorthand/shorthand.txt"
    }
}

/**
 * The dictionary of the language being typed: exactly one is held in memory (about 0.6 MB for English); asking for another
 * language replaces it, [release] drops it. Shared by the suggestion provider and the swipe word source so the file is read
 * once. Thread safe.
 *
 * Besides it, up to [MAX_OTHERS] dictionaries of the user's other enabled languages can be held ([getOther]), only to tell
 * that a typed word is a real word of one of them (see `docs/MULTILANGUAGE.md`); they are never searched.
 */
class KdicDictionaries(private val source: DictionarySource) {
    /** What is held: the language asked for last and its dictionary (null: none, or the file is damaged). One volatile read. */
    private class Slot(val language: String?, val dictionary: KdicDictionary?)

    @Volatile
    private var slot = Slot(null, null)

    /** Serialises file reads only: [release] never takes it, so freeing the dictionary does not wait for a read. */
    private val readLock = Any()

    /** Guards [slot] changes and [generation]; held for a few instructions, never across a read. */
    private val stateLock = Any()

    /** Counts [release] calls: a read that finds it changed was released while it ran and is not kept. */
    @Volatile
    private var generation = 0

    @Volatile
    private var shorthandTable: Shorthand? = null

    /**
     * The chat shorthand of every language ([Shorthand]), read once (a few KB) and kept: [Shorthand.NONE] if there is no file
     * or it cannot be read. Reads the file on first use: the keyboard calls it on its loading thread ([shorthandNow] on the
     * typing thread).
     */
    fun shorthand(): Shorthand {
        shorthandTable?.let { return it }
        val t = try {
            source.openShorthand()?.use { Shorthand.parse(String(it.readBytes(), Charsets.UTF_8)) } ?: Shorthand.NONE
        } catch (e: IOException) {
            Shorthand.NONE
        } catch (e: RuntimeException) {
            Shorthand.NONE
        }
        shorthandTable = t
        return t
    }

    /** [shorthand] if it was read already, else null: never reads a file. */
    fun shorthandNow(): Shorthand? = shorthandTable

    /** True if a dictionary file exists for the language of [layoutId] (see [languageOf]). */
    fun isAvailable(layoutId: String): Boolean = source.has(languageOf(layoutId))

    /**
     * The dictionary for the language of [layoutId], read on first use; null if there is none or the file is damaged. A
     * caller that arrives while another thread is reading the file waits for it: the keyboard asks for this on a
     * background thread only (see [peek] for the typing thread).
     */
    fun get(layoutId: String): KdicDictionary? {
        val lang = languageOf(layoutId)
        val s = slot
        if (s.language == lang) return s.dictionary
        return load(lang)
    }

    private fun load(lang: String): KdicDictionary? = synchronized(readLock) {
        val held = slot
        if (held.language == lang) return held.dictionary // another thread read it while this one waited
        // already held as an "other" language: the same object becomes the main one, nothing is read twice
        synchronized(stateLock) {
            val reuse = others[lang]
            if (reuse != null) {
                others.remove(lang)
                parkOld(held)
                slot = Slot(lang, reuse)
                dropOlderIfUnheld()
                return reuse
            }
        }
        if (!source.has(lang)) return null
        val gen = generation
        val d = try {
            read(lang)
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null // KdicFormatException and friends: a damaged file means no suggestions, not a crash
        } catch (e: OutOfMemoryError) {
            null // no room for the words: no suggestions, the keyboard stays up
        }
        // released while the file was being read: the caller still gets the words it asked for, but nothing keeps them
        synchronized(stateLock) {
            if (gen == generation) {
                parkOld(held)
                slot = Slot(lang, d)
                dropOlderIfUnheld()
            }
        }
        d
    }

    /**
     * Reads the dictionary of [lang]; one without pairs of its own gets those of its pairs file if the source has one
     * ([DictionarySource.openPairs], a language pack's `<language>.kdp`). A pairs file that is unreadable, damaged or made for
     * another word list is left out: the dictionary is read without it, as without the file.
     */
    private fun read(lang: String): KdicDictionary {
        val d = source.open(lang).use { KdicDictionary.read(it) }
        if (d.hasBigrams) return d
        return try {
            source.openPairs(lang)?.use { d.withPairsFrom(it.readBytes()) } ?: d
        } catch (e: IOException) {
            d
        } catch (e: RuntimeException) {
            d
        } catch (e: OutOfMemoryError) {
            d
        }
    }

    /**
     * The main dictionary being replaced stays available as an "other" one (the language may be wanted next); [getOthers] prunes.
     * The caller sets the new main dictionary, then calls [dropOlderIfUnheld]. Guarded by [stateLock].
     */
    private fun parkOld(old: Slot) {
        val lang = old.language ?: return
        val d = old.dictionary ?: return
        others.remove(lang)
        others[lang] = d
        while (others.size > MAX_OTHERS) others.remove(others.keys.first())
    }

    /** Whether [d] is held, as the main dictionary or as an "other" one. Guarded by [stateLock]. */
    private fun isHeld(d: KdicDictionary): Boolean = slot.dictionary === d || others.values.any { it === d }

    /**
     * Lets the copy with the 0.1.16 pairs ([older], about the size of its dictionary) go once its dictionary is held nowhere
     * (neither main nor "other"): not on every change of the main dictionary, since an engine of a mix may still read it.
     * Guarded by [stateLock].
     */
    private fun dropOlderIfUnheld() {
        val o = older ?: return
        if (!isHeld(o.source)) older = null
    }

    /** Dictionaries of other enabled languages, by language code, oldest request first. Guarded by [stateLock]. */
    private val others = LinkedHashMap<String, KdicDictionary>()

    /**
     * The dictionary of the language [language] (a code such as "de") as an "other language": read on first use, kept next
     * to the main one; null if there is none or the file is damaged. Never read twice: the main dictionary and the ones already
     * held are used as they are. Reads like [get], so call it on a background thread. At most [MAX_OTHERS] are held; asking
     * for one more drops the one asked for longest ago.
     */
    fun getOther(language: String): KdicDictionary? {
        val lang = languageOf(language)
        synchronized(stateLock) {
            others[lang]?.let { return it }
            slot.takeIf { it.language == lang }?.dictionary?.let { return it }
        }
        synchronized(readLock) {
            synchronized(stateLock) {
                others[lang]?.let { return it }
                slot.takeIf { it.language == lang }?.dictionary?.let { return it }
            }
            if (!source.has(lang)) return null
            val gen = generation
            val d = try {
                read(lang)
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            if (d != null) synchronized(stateLock) {
                if (gen == generation) {
                    others[lang] = d
                    while (others.size > MAX_OTHERS) others.remove(others.keys.first())
                    dropOlderIfUnheld()
                }
            }
            return d
        }
    }

    /**
     * The dictionaries of [codes] (language codes or layout ids) next to the main language [main], and nothing else is kept as
     * an "other": a dictionary no longer wanted is dropped. So at most `1 + MAX_OTHERS` dictionaries are ever held, and one that
     * is the main language or already held is not read again. Call it on the loading thread. Empty [codes] frees them all.
     */
    fun getOthers(main: String, codes: List<String>): List<KdicDictionary> {
        val mainLang = languageOf(main)
        val wanted = codes.map { languageOf(it) }.filter { it != mainLang }.distinct().take(MAX_OTHERS)
        val out = ArrayList<KdicDictionary>(wanted.size)
        for (l in wanted) getOther(l)?.let { out += it }
        synchronized(stateLock) {
            others.keys.retainAll(wanted.toSet())
            dropOlderIfUnheld()
        }
        return out
    }

    /** A dictionary and the same with its 0.1.16 word pairs ([olderPairs]); at most one is kept. */
    private class Older(val source: KdicDictionary, val view: KdicDictionary)

    @Volatile
    private var older: Older? = null

    /**
     * The languages whose 0.1.16 pairs file was missing or damaged ([olderPairs]): it is not read again for as long as this
     * object lives (an asset does not mend itself), so an engine rebuilt on every change of field or setting does not read a
     * bad file each time. Not cleared by [release]. A read cut short by low memory is not remembered.
     */
    @Volatile
    private var olderFailed: Set<String> = emptySet()

    /**
     * [dictionary] with the word pairs and sentence starters its language had in 0.1.16 ([OLDER_PAIRS]: Hinglish), for "Next-word
     * suggestions from the new language data" off. Reads the small pairs file on first use (call it off the main thread) and
     * keeps the result while this dictionary is held (main or other) and until [release]. Null for the other languages, and if
     * the file is missing or damaged (then the setting off reads no pairs of the dictionary in that language, and the file is
     * not tried again: [olderFailed]).
     */
    fun olderPairs(dictionary: KdicDictionary): KdicDictionary? {
        older?.let { if (it.source === dictionary) return it.view }
        val lang = dictionary.language
        if (lang !in OLDER_PAIRS || lang in olderFailed) return null
        // one read at a time: the bar's loading thread and the flick-up words' thread ask at the same moment at keyboard start
        synchronized(olderLock) {
            older?.let { if (it.source === dictionary) return it.view }
            if (lang in olderFailed) return null
            val gen = generation
            val view = try {
                source.openOlderPairs(lang)?.use { dictionary.withPairsFrom(it.readBytes()) }
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            } catch (e: OutOfMemoryError) {
                return null // perhaps not the file: tried again next time
            }
            if (view == null) {
                synchronized(stateLock) { olderFailed = olderFailed + lang }
                return null
            }
            // kept only while its dictionary is held ([dropOlderIfUnheld]); the caller gets it either way
            synchronized(stateLock) { if (gen == generation && isHeld(dictionary)) older = Older(dictionary, view) }
            return view
        }
    }

    /** Serialises [olderPairs]' reads; taken before [stateLock], never after. */
    private val olderLock = Any()

    /** [olderPairs] if it is in memory already for [dictionary], else null. Never reads a file. */
    fun olderPairsNow(dictionary: KdicDictionary): KdicDictionary? = older?.takeIf { it.source === dictionary }?.view

    /**
     * The dictionary whose word pairs and sentence starters are read for [dictionary]'s language with "Next-word suggestions
     * from the new language data" [on] or off: the dictionary itself when on, and in English either way; off, Hinglish's
     * 0.1.16 pairs ([olderPairs]) and in the other languages none ([KdicDictionary.withoutPairs]), as in 0.1.16. May read the
     * pairs file: off the main thread.
     */
    fun forNextWordData(dictionary: KdicDictionary, on: Boolean): KdicDictionary = when {
        usesNewPairs(dictionary.language, on) -> dictionary
        dictionary.language in OLDER_PAIRS -> olderPairs(dictionary) ?: dictionary.withoutPairs()
        else -> dictionary.withoutPairs()
    }

    /** How many dictionaries are in memory now (the main one and the others); for tests and the memory note in the docs. */
    fun heldCount(): Int = synchronized(stateLock) {
        val set = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<KdicDictionary, Boolean>())
        slot.dictionary?.let { set += it }
        set += others.values
        set.size
    }

    /**
     * The dictionary of [language] for a one-off check off the keyboard (importing a backup): the one in memory if it is held
     * (main or other), else read for the caller only and never kept, so what the keyboard holds stays as it is (nothing of its
     * is dropped to make room). Null if there is none or the file is damaged. Reads a file: a background thread.
     */
    fun readUnkept(language: String): KdicDictionary? {
        val lang = languageOf(language)
        synchronized(stateLock) {
            others[lang]?.let { return it }
            slot.takeIf { it.language == lang }?.dictionary?.let { return it }
        }
        if (!source.has(lang)) return null
        return try {
            source.open(lang).use { KdicDictionary.read(it) }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** The other-language dictionary if it is in memory already, else null. Never reads a file. */
    fun peekOther(language: String): KdicDictionary? = synchronized(stateLock) { others[languageOf(language)] }

    /** The dictionary if it is in memory already, else null. Never reads a file and never waits for one being read. */
    fun peek(layoutId: String): KdicDictionary? {
        val s = slot
        return if (languageOf(layoutId) == s.language) s.dictionary else null
    }

    /** True once the language of [layoutId] was read (or found unreadable): [peek] then says all there is to say. */
    fun isLoaded(layoutId: String): Boolean = languageOf(layoutId) == slot.language

    /**
     * Frees the dictionary (the keyboard is hidden for good, or memory is short). Never waits for a file being read; that
     * read finishes, finds it was released and drops its result.
     */
    fun release() {
        synchronized(stateLock) {
            generation++
            slot = Slot(null, null)
            others.clear()
            older = null
        }
    }

    companion object {
        /** How many other-language dictionaries are held next to the main one (about 1 MB each of heap). */
        const val MAX_OTHERS = 3

        /**
         * The languages whose dictionaries had word pairs and sentence starters in 0.1.15: they use them whatever the "Next-word
         * suggestions from the new language data" setting says. The other languages got theirs later, and with the setting off
         * read none, as in 0.1.15.
         */
        val PAIRS_IN_0_1_15: Set<String> = setOf("en", "hi-latn")

        /**
         * The languages of [PAIRS_IN_0_1_15] whose pairs the new language data changed (Hinglish): with the setting off they read
         * the pairs of 0.1.16, shipped next to the dictionary in `assets/dicts/older/<language>.kdp` ([olderPairs]).
         */
        val OLDER_PAIRS: Set<String> = setOf("hi-latn")

        /**
         * Whether [language] reads the word pairs of the dictionary as shipped with the setting [on] or off: always in English,
         * which the new language data did not change; otherwise only with the setting on.
         */
        fun usesNewPairs(language: String, on: Boolean): Boolean =
            on || languageOf(language).let { it in PAIRS_IN_0_1_15 && it !in OLDER_PAIRS }

        /**
         * How many other languages are typed at once with the layout's ("Type in several languages at once"): two, so three
         * languages at most. They are among the [MAX_OTHERS] held anyway, so mixing holds no extra dictionary.
         */
        const val MAX_MIX = 2

        /**
         * The languages typed at once with [layoutId]'s language: the other [enabled] layouts' languages (dictionary codes, in
         * the user's order, each once) that are written in the same alphabet ([scriptOf]) and have a dictionary, at most
         * [MAX_MIX]. The layout family does not matter (a German QWERTZ word is typed on English QWERTY with the same letters,
         * judged by the keys on screen); the alphabet does (a Russian word cannot be typed on Latin keys).
         */
        fun mixPartners(layoutId: String, enabled: List<String>, available: (String) -> Boolean): List<String> {
            val lang = languageOf(layoutId)
            val script = scriptOf(lang)
            return enabled.map { languageOf(it) }.distinct()
                .filter { it != lang && scriptOf(it) == script && available(it) }
                .take(MAX_MIX)
        }

        /**
         * Languages typed with another language's dictionary. Croatian, Bosnian and Serbian in Latin letters share one,
         * Serbo-Croatian ("sh"; app/build.gradle.kts packages it for their layouts by the same aliases); Serbian in Cyrillic
         * ("sr") has its own.
         */
        private val ALIASES = mapOf(
            "no" to "nb", "nn" to "nb", "iw" to "he", "tl" to "fil", "in" to "id",
            "hr" to "sh", "bs" to "sh", "sr-$LATIN_SCRIPT" to "sh",
        )
        private val CYRILLIC = setOf("bg", "mk", "ru", "uk", "sr", "be")
        private val ARABIC = setOf("ar", "fa", "ur")

        /** The Indian languages with a script of their own (Urdu is [ARABIC]); Hindi, Marathi and Nepali share Devanagari. */
        private val INDIC = mapOf(
            "hi" to "deva", "mr" to "deva", "ne" to "deva", "bn" to "beng", "as" to "beng", "pa" to "guru", "gu" to "gujr",
            "or" to "orya", "ta" to "taml", "te" to "telu", "kn" to "knda", "ml" to "mlym",
        )

        /**
         * The writing system of a dictionary language, in four letters, enough to tell which languages can be typed on the same
         * letter keys: Latin words can only be typed on a Latin layout, so a Russian dictionary says nothing about English typing.
         */
        fun scriptOf(language: String): String {
            val lang = languageOf(language)
            return when {
                lang in CYRILLIC -> "cyrl"
                lang in ARABIC -> "arab"
                lang == "el" -> "grek"
                lang == "he" -> "hebr"
                lang in INDIC -> INDIC.getValue(lang)
                lang == "ka" -> "geor"
                lang == "hy" -> "armn"
                // Korean (its dictionary holds the keys of the words, jamo), and Japanese and Chinese, which are typed in Latin
                // letters but are no Latin language: none is mixed with another language or checked as one
                lang == "ko" -> "kore"
                lang == "ja" -> "jpan"
                lang == "zh" -> "hans"
                else -> "latn"
            }
        }

        /**
         * The alphabet [scriptOf] gave [language] in 0.1.30, before the Indian scripts, Georgian and Armenian had their own:
         * Cyrillic, Arabic, Greek, Hebrew and Hindi's Devanagari, every other language Latin. The spell checker reads a session
         * language the user has not switched on with it ([io.github.namanwtf.kaon.spell.SpellLanguages.plan]), so that a phone
         * in Marathi, Nepali or Bengali is checked exactly as in 0.1.30 until the user adds that language.
         */
        fun legacyScriptOf(language: String): String {
            val lang = languageOf(language)
            return when {
                lang in CYRILLIC -> "cyrl"
                lang in ARABIC -> "arab"
                lang == "el" -> "grek"
                lang == "he" -> "hebr"
                lang == "hi" -> "deva"
                else -> "latn"
            }
        }

        /**
         * `en_qwerty` -> `en`, `de-CH_qwertz` -> `de`: the dictionary language of a layout id or language tag. A language in
         * Latin letters whose own script is another one carries it: `hi_latn_qwerty` and `hi-Latn-IN` -> `hi-latn` (Hinglish),
         * so that it does not share the dictionary and the learned words of the Devanagari `hi`. [ALIASES] apply to both forms:
         * `hr_qwertz` and `sr_latn_qwertz` -> `sh`.
         */
        fun languageOf(layoutId: String): String {
            val lang = layoutId.substringBefore('_').substringBefore('-').lowercase()
            val parts = layoutId.split('_', '-')
            if (parts.size >= 2 && parts[1].equals(LATIN_SCRIPT, ignoreCase = true)) return "$lang-$LATIN_SCRIPT".let { ALIASES[it] ?: it }
            return ALIASES[lang] ?: lang
        }

        private const val LATIN_SCRIPT = "latn"
    }
}
