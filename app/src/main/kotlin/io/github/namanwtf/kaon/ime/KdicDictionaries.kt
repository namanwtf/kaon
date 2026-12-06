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
 */
class KdicDictionaries(private val source: DictionarySource) {
    private var language: String? = null
    private var dictionary: KdicDictionary? = null

    /** True if a dictionary file exists for the language of [layoutId] (see [languageOf]). */
    fun isAvailable(layoutId: String): Boolean = source.has(languageOf(layoutId))

    /** The dictionary for the language of [layoutId], read on first use; null if there is none or the file is damaged. */
    @Synchronized
    fun get(layoutId: String): KdicDictionary? {
        val lang = languageOf(layoutId)
        if (lang == language) return dictionary
        if (!source.has(lang)) return null
        val d = try {
            source.open(lang).use { KdicDictionary.read(it) }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null // KdicFormatException and friends: a damaged file means no suggestions, not a crash
        } catch (e: OutOfMemoryError) {
            null // no room for the words: no suggestions, the keyboard stays up
        }
        language = lang
        dictionary = d
        return d
    }

    /** The dictionary if it is in memory already, else null. Never reads a file. */
    @Synchronized
    fun peek(layoutId: String): KdicDictionary? = if (languageOf(layoutId) == language) dictionary else null

    /** Frees the dictionary (the keyboard is hidden). */
    @Synchronized
    fun release() {
        language = null
        dictionary = null
    }

    companion object {
        private val ALIASES = mapOf("no" to "nb", "nn" to "nb", "iw" to "he", "tl" to "fil", "in" to "id")

        /** `en_qwerty` -> `en`, `de-CH_qwertz` -> `de`: the dictionary language of a layout id or language tag. */
        fun languageOf(layoutId: String): String {
            val lang = layoutId.substringBefore('_').substringBefore('-').lowercase()
            return ALIASES[lang] ?: lang
        }
    }
}
