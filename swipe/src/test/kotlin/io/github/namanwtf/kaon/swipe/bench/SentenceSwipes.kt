/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeElisions
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipePrior
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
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

    // a word's marks are part of it (the vowel signs of the Indian scripts: किताब is one word, not क, त and ब; only the Indian
    // held-out texts have marks), and their danda ends a sentence
    private val token = Regex("[\\p{L}][\\p{L}\\p{M}'’]*|[.!?।]")

    /** (previous word or null, word) for every word of [lines], sentence ends (. ! ?) and line starts resetting the context. */
    fun pairs(lines: List<String>): List<Pair<String?, String>> {
        val out = ArrayList<Pair<String?, String>>()
        for (line in lines) {
            var prev: String? = null
            for (m in token.findAll(line)) {
                val v = m.value
                if (v == "." || v == "!" || v == "?" || v == "।") {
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
            val path = lexicon.pathOf(w) ?: continue
            if (path.toSet().size < 2) continue
            val t = gen.generate(path) ?: continue
            out += Case(w, prev, engine.decode(t.xs, t.ys, t.ts, t.size, layout, lexicon, POOL))
        }
        return out
    }

    /**
     * The prior the keyboard builds for [previous] (`SwipeContextSource` in the app): the dictionary's followers of the word
     * (or its sentence starters), and [user], the user's own followers of it with their weights (none in the text benches).
     */
    fun prior(
        dict: KdicDictionary, previous: String?, params: SwipeContextPrior.Params, user: List<Pair<String, Float>> = emptyList(),
    ): SwipeContextPrior? {
        val prev = previous?.let { normalisePrevious(java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC)) }
            ?.takeIf { it.isNotEmpty() }?.lowercase(dict.locale)
        val followers = if (prev == null) dict.sentenceStarters() else dict.followersOf(prev)
        return SwipeContextPrior.fromPairs(followers.map { it.word to it.probability }, user, dict.locale, params)
    }

    private fun normalisePrevious(w: String): String = w.trim().replace('\u2019', '\'').trimEnd('.', ',', '!', '?', ';', ':')

    class Result(val n: Int, val top1: Int, val top3: Int, val fixed: Int, val broken: Int) {
        fun pct(k: Int) = 100.0 * k / n.coerceAtLeast(1)
        override fun toString() = "top1 %.2f top3 %.2f fixed %d broken %d (n %d)".format(pct(top1), pct(top3), fixed, broken, n)
    }

    private fun rankOf(list: List<SwipeCandidate>, word: String) = list.indexOfFirst { SwipeContextPrior.key(it.surface) == SwipeContextPrior.key(word) }

    /**
     * Top-1 and top-3 of [cases] with [params] (null: without context), and the top-1 fixes and breaks against none. With
     * [elisions] (a dictionary language, "Elided words in one swipe"), the prior as the keyboard builds it then: the word before
     * without its elision head, a glued candidate asked about by the word after its apostrophe ([SwipeElisions.prior]).
     */
    fun score(cases: List<Case>, dict: KdicDictionary, params: SwipeContextPrior.Params?, elisions: String? = null): Result {
        var top1 = 0
        var top3 = 0
        var fixed = 0
        var broken = 0
        val priors = HashMap<String?, SwipePrior?>()
        for (c in cases) {
            val base = rankOf(c.candidates, c.word)
            val r = if (params == null) base else {
                val key = c.previous?.lowercase()
                val p = if (priors.containsKey(key)) priors[key] else {
                    if (elisions == null) prior(dict, c.previous, params)
                    else SwipeElisions.prior(prior(dict, c.previous?.let { SwipeElisions.content(it, elisions) }, params), elisions)
                }.also { priors[key] = it }
                rankOf(withPrior(c.candidates, p), c.word)
            }
            if (r == 0) top1++
            if (r in 0..2) top3++
            if (r == 0 && base != 0) fixed++
            if (r != 0 && base == 0) broken++
        }
        return Result(cases.size, top1, top3, fixed, broken)
    }

    /** [candidates] reordered as [SwipeEngine.decode] does with [prior] (none: unchanged). */
    fun withPrior(candidates: List<SwipeCandidate>, prior: SwipePrior?): List<SwipeCandidate> =
        if (prior == null) candidates else SwipeEngine.withPrior(candidates, prior, candidates.size)
}
