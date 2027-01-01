/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.prediction.translit.IndicRules
import io.github.namanwtf.kaon.prediction.translit.LatinToDevanagari
import io.github.namanwtf.kaon.prediction.translit.TranslitTable
import io.github.namanwtf.kaon.prediction.translit.Transliterator
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Diagnostics for swipe on the Indian-script layouts, not part of Kaon Bench (its numbers are [SwipeBench.indic]'s):
 * `KAON_INDIC_LAB=inscript|translit|context` (several with commas), `KAON_INDIC_SPLIT=tune` (default: the tuning sentences,
 * tune_cv_<lang>.txt and Hindi's dev.tsv; the other Latin-letters layouts have no tuning sentences and are skipped) or `heldout`, `KAON_INDIC_LANGS=hi,bn` to pick languages. Run with
 * `./gradlew :swipe:test --tests '*IndicSwipeLab*' -i`. Prints the words that were a swipe on 0.1.39's keys and on every key,
 * top-1 on both, the model-free decoder, the most frequent misses, and the sentence context on both kinds of layout.
 */
class IndicSwipeLab {
    private val dictDir = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).first { it.isDirectory }
    private val corpusDir = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    private fun words(dict: KdicDictionary): List<Pair<String, Int>> {
        val list = ArrayList<Pair<String, Int>>(dict.wordCount)
        dict.forEachEntry { _, display, frequency, flags -> if (flags and WordFlags.OFFENSIVE == 0 && frequency > 0) list += display to frequency }
        list.sortByDescending { it.second }
        return list
    }

    private fun same(a: String, b: String) = SwipeContextPrior.key(a) == SwipeContextPrior.key(b)

    private fun rank(e: SwipeEngine, t: SyntheticSwipes.Trace, l: SwipeLayout, lex: SwipeLexicon, w: String): Int =
        e.decode(t.xs, t.ys, t.ts, t.size, l, lex, 5).indexOfFirst { same(it.surface, w) }

    private val token = Regex("[\\p{L}][\\p{L}\\p{M}'’]*")

    @Test fun inscript() {
        val mode = System.getenv("KAON_INDIC_LAB") ?: ""
        assumeTrue(mode.contains("inscript"))
        val split = System.getenv("KAON_INDIC_SPLIT") ?: "tune"
        val neural = SwipeEngine.withBundledModel()
        val geo = SwipeEngine.geometricOnly()
        val only = System.getenv("KAON_INDIC_LANGS")?.split(',')?.toSet()
        for (name in BenchLayouts.letterLayouts().filter { BenchLayouts.isIndic(it) }) {
            val lang = BenchLayouts.languageOf(name)
            if (only != null && lang !in only) continue
            val oldL = BenchLayouts.load(name)!!
            val newL = BenchLayouts.load(name, indicKeys = true)!!
            val dict = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
            val list = words(dict)
            val oldLex = SwipeLexiconBuilder.build(oldL.letters, list)
            val newLex = SwipeLexiconBuilder.build(newL.letters, list, newL.folds)
            println("LAB $name keys old ${oldL.size} new ${newL.size} folds ${newL.folds.size} lexicon words old ${oldLex.wordCount} new ${newLex.wordCount} of ${list.size}")
            val file = File(corpusDir, if (split == "tune") "bench/tune_cv_$lang.txt" else "bench/cv_$lang.txt")
            val toks = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.flatMap { l -> token.findAll(l).map { it.value }.toList() }
            var oldOk = 0
            var newOk = 0
            for (w in toks) {
                if (oldLex.pathOf(w)?.toSet()?.size ?: 0 >= 2) oldOk++
                if (newLex.pathOf(w)?.toSet()?.size ?: 0 >= 2) newOk++
            }
            println("LAB $name tokens ${toks.size}: a swipe on 0.1.39 keys ${"%.1f".format(100.0 * oldOk / toks.size)} %, on every key ${"%.1f".format(100.0 * newOk / toks.size)} %, in dict ${"%.1f".format(100.0 * toks.count { dict.contains(it) } / toks.size)} %")
            for ((eid, e) in listOf("neural" to neural, "geo" to geo)) {
                val gen = SyntheticSwipes(newL, 7L + name.hashCode(), 0.18, 0.0)
                val genOld = SyntheticSwipes(oldL, 7L + name.hashCode(), 0.18, 0.0)
                var n = 0; var aOld = 0; var aNew = 0; var aNew3 = 0; var aOldWay = 0; var nOldWay = 0
                val misses = HashMap<String, Int>()
                for (w in toks) {
                    val p = newLex.pathOf(w) ?: continue
                    if (p.toSet().size < 2) continue
                    val t = gen.generate(p) ?: continue
                    n++
                    if (rank(e, t, oldL, oldLex, w) == 0) aOld++
                    val r = e.decode(t.xs, t.ys, t.ts, t.size, newL, newLex, 5)
                    val rk = r.indexOfFirst { same(it.surface, w) }
                    if (rk == 0) aNew++ else misses.merge("$w->${r.firstOrNull()?.surface}${if (newLex.lookup(w).isEmpty()) " (oov)" else ""}", 1, Int::plus)
                    if (rk in 0..2) aNew3++
                    val po = oldLex.pathOf(w)
                    if (po != null && po.toSet().size >= 2) {
                        genOld.generate(po)?.let { to -> nOldWay++; if (rank(e, to, oldL, oldLex, w) == 0) aOldWay++ }
                    }
                }
                println("LAB $name $eid $split: n $n every-key strokes: old decoder ${pc(aOld, n)} new ${pc(aNew, n)} (top3 ${pc(aNew3, n)}); consonant strokes on 0.1.39: ${pc(aOldWay, nOldWay)} of $nOldWay (${pc(aOldWay, n)} of all)")
                if (eid == "neural") println("LAB misses " + misses.entries.sortedByDescending { it.value }.take(25).joinToString(", ") { "${it.key} ${it.value}" })
            }
        }
        neural.close(); geo.close()
    }

    private fun table(lang: String): TranslitTable =
        File(dictDir.parentFile, "translit/$lang.tsv").inputStream().use { TranslitTable.read(it) }

    private fun rules(lang: String): (String) -> List<String> =
        if (lang == "hi") LatinToDevanagari::transliterate
        else IndicRules.parse(File(dictDir.parentFile, "translit/$lang.rules").readText())::transliterate

    /**
     * (native, latin) word pairs of romanised sentences of [lang]: Hindi's dev.tsv to tune, heldout.tsv to report. The other
     * languages have only Dakshina's test split, so they have no tuning sentences: with [split] "tune" they are skipped.
     */
    private fun translitPairs(lang: String, split: String): List<Pair<String, String>> {
        if (split == "tune" && lang != "hi") return emptyList()
        val f = if (lang == "hi") File(corpusDir.parentFile.parentFile.parentFile.parentFile, "tools/voice/hinglish/${if (split == "tune") "dev" else "heldout"}.tsv")
        else File(corpusDir, "translit/${lang}_heldout.tsv")
        val out = ArrayList<Pair<String, String>>()
        for (line in f.readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val (n, l) = line.split('\t')
            val ns = n.split(' ')
            val ls = l.split(' ')
            if (ns.size != ls.size) continue
            out += ns.zip(ls)
        }
        return out
    }

    @Test fun translit() {
        val mode = System.getenv("KAON_INDIC_LAB") ?: ""
        assumeTrue(mode.contains("translit"))
        val split = System.getenv("KAON_INDIC_SPLIT") ?: "tune"
        val neural = SwipeEngine.withBundledModel()
        val only = System.getenv("KAON_INDIC_LANGS")?.split(',')?.toSet()
        for (lang in listOf("hi", "bn", "mr", "ta", "te", "gu", "kn", "ml", "pa")) {
            if (only != null && lang !in only) continue
            val name = "${lang}_translit_qwerty"
            val l = BenchLayouts.load(name)!!
            val t = table(lang)
            val tr = Transliterator(t, rules(lang))
            val spellings = ArrayList<Pair<String, Int>>()
            t.forEachSpelling { sp, f -> spellings += sp to f }
            spellings.sortByDescending { it.second }
            val lex = SwipeLexiconBuilder.build(l.letters, spellings)
            val pairs = translitPairs(lang, split)
            val gen = SyntheticSwipes(l, 11L + name.hashCode(), 0.18, 0.0)
            var n = 0; var typed = 0; var latin1 = 0; var native1 = 0; var native3 = 0; var inLex = 0; var skipped = 0
            val misses = HashMap<String, Int>()
            for ((nat, lat0) in pairs) {
                val lat = lat0.lowercase()
                if (!lat.all { it in 'a'..'z' }) { skipped++; continue }
                if (lat.toSet().size < 2) { skipped++; continue }
                val tr0 = gen.generate(lat) ?: continue
                n++
                if (tr.choices(lat, 3).best == nat) typed++
                if (lex.lookup(lat).isNotEmpty()) inLex++
                val c = neural.decode(tr0.xs, tr0.ys, tr0.ts, tr0.size, l, lex, 5).map { it.surface }
                if (c.firstOrNull() == lat) latin1++
                // as the keyboard writes them (TransliteratingSuggestionProvider.swipeWords)
                val out = LinkedHashSet<String>()
                if (c.isNotEmpty()) {
                    val first = tr.choices(c[0], 2)
                    first.best?.let { out += it }
                    out += c[0]
                    for (w in c.drop(1)) tr.choices(w, 1).best?.let { out += it }
                    out.addAll(first.ranked)
                }
                val strip = out.toList()
                if (strip.firstOrNull() == nat) native1++ else misses.merge("$lat:$nat->${c.firstOrNull()}:${strip.firstOrNull()}", 1, Int::plus)
                if (nat in strip.take(3)) native3++
            }
            println("LAB $name $split: n $n (skipped $skipped) typed+space ${pc(typed, n)}, latin in lexicon ${pc(inLex, n)}, swipe latin top1 ${pc(latin1, n)}, swipe writes the word ${pc(native1, n)}, in first three ${pc(native3, n)}")
            println("LAB misses " + misses.entries.sortedByDescending { it.value }.take(20).joinToString(", ") { "${it.key} ${it.value}" })
        }
        neural.close()
    }

    private fun dictWithPairs(lang: String): KdicDictionary {
        val d = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
        val kdp = File(dictDir, "$lang.kdp")
        return if (kdp.isFile) d.withPairsFrom(kdp.readBytes()) else d
    }

    private fun prior(dict: KdicDictionary, prev: String?): SwipeContextPrior? {
        val p = prev?.lowercase(dict.locale)
        val f = if (p == null) dict.sentenceStarters() else dict.followersOf(p)
        return SwipeContextPrior.fromPairs(f.map { it.word to it.probability }, emptyList(), dict.locale, SwipeContextPrior.Params.SHARPER)
    }

    /** Both kinds of layout on sentences in order, with the sentence context (native-script pairs, as on a phone with the pack). */
    @Test fun context() {
        val mode = System.getenv("KAON_INDIC_LAB") ?: ""
        assumeTrue(mode.contains("context"))
        val split = System.getenv("KAON_INDIC_SPLIT") ?: "tune"
        val neural = SwipeEngine.withBundledModel()
        val only = System.getenv("KAON_INDIC_LANGS")?.split(',')?.toSet()
        for (lang in listOf("hi", "bn", "mr", "ta", "te", "gu", "kn", "ml", "pa")) {
            if (only != null && lang !in only) continue
            val dict = dictWithPairs(lang)
            // InScript, every key
            run {
                val name = "${lang}_inscript"
                val newL = BenchLayouts.load(name, indicKeys = true)!!
                val newLex = SwipeLexiconBuilder.build(newL.letters, words(dict), newL.folds)
                val file = File(corpusDir, if (split == "tune") "bench/tune_cv_$lang.txt" else "bench/cv_$lang.txt")
                val pairs = SentenceSwipes.pairs(SentenceSwipes.lines(file))
                val cases = SentenceSwipes.decode(pairs, neural, newL, newLex, SyntheticSwipes(newL, 3L + name.hashCode(), 0.18, 0.0))
                val base = SentenceSwipes.score(cases, dict, null)
                val ctx = SentenceSwipes.score(cases, dict, SwipeContextPrior.Params.SHARPER)
                println("LAB ctx $name $split: none $base / context $ctx")
            }
            // Latin letters
            run {
                val name = "${lang}_translit_qwerty"
                val l = BenchLayouts.load(name)!!
                val t = table(lang)
                val tr = Transliterator(t, rules(lang))
                val spellings = ArrayList<Pair<String, Int>>()
                t.forEachSpelling { sp, f -> spellings += sp to f }
                spellings.sortByDescending { it.second }
                val lex = SwipeLexiconBuilder.build(l.letters, spellings)
                val gen = SyntheticSwipes(l, 13L + name.hashCode(), 0.18, 0.0)
                if (split == "tune" && lang != "hi") return@run // no tuning sentences but Hindi's (see [translitPairs])
                val f = if (lang == "hi") File(corpusDir.parentFile.parentFile.parentFile.parentFile, "tools/voice/hinglish/${if (split == "tune") "dev" else "heldout"}.tsv")
                else File(corpusDir, "translit/${lang}_heldout.tsv")
                var n = 0; var w0 = 0; var w1 = 0; var w3 = 0
                for (line in f.readLines()) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    val (ns, ls) = line.split('\t').let { it[0].split(' ') to it[1].split(' ') }
                    if (ns.size != ls.size) continue
                    var prev: String? = null
                    for ((nat, lat0) in ns.zip(ls)) {
                        val lat = lat0.lowercase()
                        val pr = prev
                        prev = nat
                        if (!lat.all { it in 'a'..'z' } || lat.toSet().size < 2) continue
                        val st = gen.generate(lat) ?: continue
                        n++
                        val cands = neural.decode(st.xs, st.ys, st.ts, st.size, l, lex, SentenceSwipes.POOL)
                        fun written(c: List<String>): List<String> {
                            val out = LinkedHashSet<String>()
                            if (c.isEmpty()) return emptyList()
                            val first = tr.choices(c[0], 2)
                            first.best?.let { out += it }
                            out += c[0]
                            for (w in c.drop(1).take(4)) tr.choices(w, 1).best?.let { out += it }
                            out.addAll(first.ranked)
                            return out.toList()
                        }
                        if (written(cands.take(5).map { it.surface }).firstOrNull() == nat) w0++
                        val p = prior(dict, pr)
                        val re = if (p == null) cands else SwipeEngine.withPrior(cands, io.github.namanwtf.kaon.swipe.SwipePrior { s, fq ->
                            val native = t.lookup(s).firstOrNull()?.word ?: return@SwipePrior 0.0
                            p.bonus(native, fq)
                        }, cands.size)
                        val wr = written(re.take(5).map { it.surface })
                        if (wr.firstOrNull() == nat) w1++
                        if (nat in wr.take(3)) w3++
                    }
                }
                println("LAB ctx $name $split: n $n written right without context ${pc(w0, n)}, with the native pairs ${pc(w1, n)} (first three ${pc(w3, n)})")
            }
        }
        neural.close()
    }

    private fun pc(a: Int, n: Int) = "%.1f %%".format(100.0 * a / n.coerceAtLeast(1))
}
