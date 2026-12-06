package io.github.namanwtf.kaon.ime

import android.content.res.AssetManager
import io.github.namanwtf.kaon.prediction.KdicDictionary
import java.io.IOException
import java.io.InputStream

/** Where the `.kdic` dictionary files come from. */
interface DictionarySource {
    /** Is there a dictionary for [language] (a code such as "en")? Cheap. */
    fun has(language: String): Boolean

    /** The raw `<language>.kdic` bytes. */
    fun open(language: String): InputStream
}

/** Reads `assets/dicts/<language>.kdic` from the APK (stored uncompressed, see `noCompress` in the app's build file). */
class AssetDictionarySource(private val assets: AssetManager) : DictionarySource {
    private val present: Set<String> by lazy {
        (assets.list(DIR) ?: emptyArray()).filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }.toSet()
    }

    override fun has(language: String) = language in present
    override fun open(language: String): InputStream = assets.open("$DIR/$language$SUFFIX")

    private companion object {
        const val DIR = "dicts"
        const val SUFFIX = ".kdic"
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
        if (!source.has(lang)) return null
        val gen = generation
        val d = try {
            source.open(lang).use { KdicDictionary.read(it) }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null // KdicFormatException and friends: a damaged file means no suggestions, not a crash
        } catch (e: OutOfMemoryError) {
            null // no room for the words: no suggestions, the keyboard stays up
        }
        // released while the file was being read: the caller still gets the words it asked for, but nothing keeps them
        synchronized(stateLock) { if (gen == generation) slot = Slot(lang, d) }
        d
    }

    /** Dictionaries of other enabled languages, by language code, oldest request first. Guarded by [stateLock]. */
    private val others = LinkedHashMap<String, KdicDictionary>()

    /**
     * The dictionary of the language [language] (a code such as "de") as an "other language": read on first use, kept next
     * to the main one; null if there is none or the file is damaged. Reads like [get], so call it on a background thread.
     * At most [MAX_OTHERS] are held; asking for one more drops the one asked for longest ago.
     */
    fun getOther(language: String): KdicDictionary? {
        val lang = languageOf(language)
        synchronized(stateLock) { others[lang]?.let { return it } }
        synchronized(readLock) {
            synchronized(stateLock) { others[lang]?.let { return it } }
            if (!source.has(lang)) return null
            val gen = generation
            val d = try {
                source.open(lang).use { KdicDictionary.read(it) }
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
                }
            }
            return d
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
        }
    }

    companion object {
        /** How many other-language dictionaries are held next to the main one (about 1 MB each of heap). */
        const val MAX_OTHERS = 3

        private val ALIASES = mapOf("no" to "nb", "nn" to "nb", "iw" to "he", "tl" to "fil", "in" to "id")
        private val CYRILLIC = setOf("bg", "mk", "ru", "uk", "sr", "be")
        private val ARABIC = setOf("ar", "fa", "ur")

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
                lang == "hi" -> "deva"
                else -> "latn"
            }
        }

        /** `en_qwerty` -> `en`, `de-CH_qwertz` -> `de`: the dictionary language of a layout id or language tag. */
        fun languageOf(layoutId: String): String {
            val lang = layoutId.substringBefore('_').substringBefore('-').lowercase()
            return ALIASES[lang] ?: lang
        }
    }
}
