/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.WordFolding
import java.io.File

/**
 * Swipes of the words of whole sentences, each with the word before it: what the sentence context ([SwipeContextPrior]) is
 * measured and tuned on. Each word is decoded once (the engine's best [POOL] candidates, without any prior), so the prior can
 * then be applied to the same candidates with any parameters: the decode is the slow part.
 */
object SentenceSwipes {
    const val POOL = SwipeEngine.PRIOR_POOL

    /** One swiped word: the word meant, the word before it (null at the start of a sentence), the decoder's candidates. */
    class Case(val word: String, val previous: String?, val candidates: List<SwipeCandidate>)

    private val token = Regex("[\\p{L}][\\p{L}'’]*|[.!?]")

    /** (previous word or null, word) for every word of [lines], sentence ends (. ! ?) and line starts resetting the context. */
    fun pairs(lines: List<String>): List<Pair<String?, String>> {
        val out = ArrayList<Pair<String?, String>>()
        for (line in lines) {
            var prev: String? = null
            for (m in token.findAll(line)) {
                val v = m.value
                if (v == "." || v == "!" || v == "?") {
                    prev = null
                    continue
                }
                val w = v.trimEnd('\'', '’')
                out += prev to w
                prev = w
            }
        }
        return out
    }

    /** The text lines of [file] (comment lines and anything after a "## " line dropped). */
    fun lines(file: File): List<String> =
        file.readLines().takeWhile { !it.startsWith("## ") }.filter { it.isNotBlank() && !it.startsWith("#") }

    /** Decodes a seeded synthetic stroke of every word of [pairs] that is a swipe (two keys or more) on [layout]. */
    fun decode(
        pairs: List<Pair<String?, String>>, engine: SwipeEngine, layout: SwipeLayout, lexicon: SwipeLexicon, gen: SyntheticSwipes,
    ): List<Case> {
        val out = ArrayList<Case>(pairs.size)
        for ((prev, w) in pairs) {
            val path = WordFolding.fold(w, lexicon::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            val t = gen.generate(path) ?: continue
            out += Case(w, prev, engine.decode(t.xs, t.ys, t.ts, t.size, layout, lexicon, POOL))
        }
        return out
    }

    /** The prior the keyboard would build for [previous] from [dict] alone (no learned pairs in a bench). */
    fun prior(dict: KdicDictionary, previous: String?, params: SwipeContextPrior.Params): SwipeContextPrior {
        val followers = if (previous == null) dict.sentenceStarters() else dict.followersOf(previous.replace('’', '\'').lowercase(dict.locale))
        val next = HashMap<String, Float>(followers.size * 2)
        for (f in followers) {
            val k = SwipeContextPrior.key(f.word)
            if ((next[k] ?: 0f) < f.probability) next[k] = f.probability
        }
        return SwipeContextPrior(next, emptyMap(), params)
    }

    class Result(val n: Int, val top1: Int, val top3: Int, val fixed: Int, val broken: Int) {
        fun pct(k: Int) = 100.0 * k / n.coerceAtLeast(1)
        override fun toString() = "top1 %.2f top3 %.2f fixed %d broken %d (n %d)".format(pct(top1), pct(top3), fixed, broken, n)
    }

    private fun rankOf(list: List<SwipeCandidate>, word: String) = list.indexOfFirst { SwipeContextPrior.key(it.surface) == SwipeContextPrior.key(word) }

    /** Top-1 and top-3 of [cases] with [params] (null: without context), and the top-1 fixes and breaks against none. */
    fun score(cases: List<Case>, dict: KdicDictionary, params: SwipeContextPrior.Params?): Result {
        var top1 = 0
        var top3 = 0
        var fixed = 0
        var broken = 0
        val priors = HashMap<String?, SwipeContextPrior>()
        for (c in cases) {
            val base = rankOf(c.candidates, c.word)
            val r = if (params == null) base else {
                val p = priors.getOrPut(c.previous?.lowercase()) { prior(dict, c.previous, params) }
                rankOf(withPrior(c.candidates, p), c.word)
            }
            if (r == 0) top1++
            if (r in 0..2) top3++
            if (r == 0 && base != 0) fixed++
            if (r != 0 && base == 0) broken++
        }
        return Result(cases.size, top1, top3, fixed, broken)
    }

    fun withPrior(candidates: List<SwipeCandidate>, prior: SwipeContextPrior): List<SwipeCandidate> =
        candidates.map { it.copy(score = it.score + prior.bonus(it.surface, it.freq)) }.sortedByDescending { it.score }
}
