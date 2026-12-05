package io.github.namanwtf.kaon.ime.swipe

import android.content.res.AssetManager
import java.io.BufferedReader
import java.io.Reader

/**
 * Where swipe typing gets its words. The prediction module replaces [AssetSwipeWordSource] later with its real dictionary;
 * until then a small bundled English list is all there is.
 */
interface SwipeWordSource {
    /** Cheap check: are there words for this layout id (such as "en_qwerty")? Swipe typing stays off when not. */
    fun isAvailable(languageId: String): Boolean

    /** (word, frequency 0..255) pairs. Called on the swipe worker thread; may take a few milliseconds. */
    fun load(languageId: String): List<Pair<String, Int>>
}

/** Parsing of the bundled `word<TAB>frequency` lists. */
object SwipeSeed {
    /** `en_qwerty` and `en_dvorak` both use the English list: the file is named after the language part of the id. */
    fun fileName(languageId: String): String = "${languageId.substringBefore('_')}_swipe_seed.tsv"

    fun assetPath(languageId: String): String = "dicts/" + fileName(languageId)

    /** Lines starting with `#` and malformed lines are ignored; frequencies are clamped to 1..255. */
    fun parse(reader: Reader): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>(2048)
        val br = if (reader is BufferedReader) reader else BufferedReader(reader)
        while (true) {
            val line = br.readLine() ?: break
            if (line.isEmpty() || line[0] == '#') continue
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val word = line.substring(0, tab).trim()
            val freq = line.substring(tab + 1).trim().toIntOrNull() ?: continue
            if (word.isEmpty()) continue
            out += word to freq.coerceIn(1, 255)
        }
        return out
    }
}

/** Reads the seed lists from the APK's `assets/dicts/`. */
class AssetSwipeWordSource(private val assets: AssetManager) : SwipeWordSource {
    private val present: Set<String> by lazy { assets.list("dicts")?.toSet() ?: emptySet() }

    override fun isAvailable(languageId: String): Boolean = SwipeSeed.fileName(languageId) in present

    override fun load(languageId: String): List<Pair<String, Int>> =
        assets.open(SwipeSeed.assetPath(languageId)).bufferedReader(Charsets.UTF_8).use { SwipeSeed.parse(it) }
}
