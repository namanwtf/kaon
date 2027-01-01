/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.translit.IndicRules
import io.github.namanwtf.kaon.prediction.translit.LatinToDevanagari
import io.github.namanwtf.kaon.prediction.translit.TranslitTable
import io.github.namanwtf.kaon.prediction.translit.Transliterator
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import java.io.File

/**
 * The layouts that type Latin letters and write an Indian script (`hi_translit_qwerty`, `bn_translit_qwerty`, ...; the app's
 * `ime/Transliteration.kt`), as the keyboard swipes on them: the swipe words are the Latin spellings of the language's table
 * (`TranslitSwipeWordSource`: each with the frequency of its best word), and the word written is the best word of the swiped
 * spelling (`TransliteratingSuggestionProvider.swipeWords`, kept equal by hand in [written]).
 */
object TranslitSwipes {
    private val assets = listOf("../app/src/main/assets", "app/src/main/assets").map(::File).first { it.isDirectory }
    private val root = assets.canonicalFile.parentFile.parentFile.parentFile.parentFile
    private val resources = File(root, "prediction/src/test/resources")

    /** The language of a transliterating layout ("bn" for `bn_translit_qwerty`), or null. */
    fun languageOf(layout: String): String? = layout.split('_').takeIf { it.getOrNull(1) == "translit" }?.get(0)

    class Language(val table: TranslitTable, val transliterator: Transliterator, val lexicon: SwipeLexicon, val spellings: List<Pair<String, Int>>)

    fun load(lang: String, layout: SwipeLayout): Language {
        val table = File(assets, "translit/$lang.tsv").inputStream().use { TranslitTable.read(it) }
        val rules: (String) -> List<String> = if (lang == "hi") LatinToDevanagari::transliterate
        else IndicRules.parse(File(assets, "translit/$lang.rules").readText())::transliterate
        val spellings = ArrayList<Pair<String, Int>>()
        table.forEachSpelling { s, f -> spellings += s to f }
        spellings.sortByDescending { it.second }
        return Language(table, Transliterator(table, rules), SwipeLexiconBuilder.build(layout.letters, spellings), spellings)
    }

    /** What the strip shows for a swipe's Latin [candidates] (best first): the word written first. */
    fun written(candidates: List<String>, t: Transliterator): List<String> {
        if (candidates.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val first = t.choices(candidates[0], 2)
        first.best?.let { out += it }
        out += candidates[0]
        for (w in candidates.drop(1)) t.choices(w, 1).best?.let { out += it }
        out.addAll(first.ranked)
        return out.toList()
    }

    /**
     * Held-out sentences written in Latin letters by people, word for word with the native-script sentence, as (native, Latin)
     * pairs: Dakshina's romanised test split (prediction/src/test/resources/translit/<lang>_heldout.tsv, never used for a
     * table), Hindi's chat sentences written for Kaon (tools/voice/hinglish/heldout.tsv, never used for its table).
     */
    fun heldOut(lang: String): List<List<Pair<String, String>>> {
        val f = if (lang == "hi") File(root, "tools/voice/hinglish/heldout.tsv") else File(resources, "translit/${lang}_heldout.tsv")
        val out = ArrayList<List<Pair<String, String>>>()
        for (line in f.readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val n = parts[0].split(' ')
            val l = parts[1].split(' ')
            if (n.size == l.size) out += n.zip(l)
        }
        return out
    }

    /** The key path of a Latin word ([word] lower-cased, a-z only) or null. */
    fun path(word: String): String? = word.lowercase().takeIf { w -> w.isNotEmpty() && w.all { it in 'a'..'z' } }
}
