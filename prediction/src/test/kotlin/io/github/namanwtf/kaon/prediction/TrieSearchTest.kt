package io.github.namanwtf.kaon.prediction

import java.util.Random
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrieSearchTest {
    private class Collect : CandidateSink {
        val found = HashMap<String, Float>()
        override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
            val w = String(buf, 0, len)
            val old = found[w]
            if (old == null || cost < old) found[w] = cost
        }
    }

    private val costs = EditCosts()
    private val nb = TestDicts.qwerty

    @Test fun fuzzySearchAgreesWithBruteForceDistance() {
        // A 4000-word slice of the real English dictionary, random mangled queries: the trie walk with pruning must
        // return exactly the words the plain O(n*m) weighted distance accepts, with the same costs.
        val en = TestDicts.load("en")
        val rnd = Random(5)
        val all = en.words().filter { it.all { c -> c in 'a'..'z' || c == '\'' } }
        val slice = (0 until 4000).map { all[rnd.nextInt(all.size)] }.toSet()
        val dict = KdicDictionary.read(KdicWriter.write("en", slice.map { WordEntry(it, 100) }))
        val letters = "abcdefghijklmnopqrstuvwxyz"
        repeat(150) {
            val base = slice.elementAt(rnd.nextInt(slice.size))
            val sb = StringBuilder(base)
            repeat(1 + rnd.nextInt(2)) {
                if (sb.isEmpty()) return@repeat
                val pos = rnd.nextInt(sb.length)
                when (rnd.nextInt(4)) {
                    0 -> sb.setCharAt(pos, letters[rnd.nextInt(26)])
                    1 -> sb.deleteCharAt(pos)
                    2 -> sb.insert(pos, letters[rnd.nextInt(26)])
                    else -> if (pos + 1 < sb.length) { val c = sb[pos]; sb.setCharAt(pos, sb[pos + 1]); sb.setCharAt(pos + 1, c) }
                }
            }
            val typed = sb.toString().ifEmpty { "a" }
            val budget = 1.6f
            val sink = Collect()
            TrieSearch.fuzzy(dict, typed.toCharArray(), budget, costs, nb, sink)
            val expected = slice.associateWith { weightedDistance(typed, it, costs, nb, budget) }.filterValues { it <= budget + 1e-4f }
            assertEquals(expected.keys, sink.found.keys, "query '$typed'")
            for ((w, c) in expected) assertTrue(abs(sink.found.getValue(w) - c) < 1e-3f, "$typed vs $w: ${sink.found[w]} != $c")
        }
    }

    @Test fun completionsFindEveryWordWithThePrefix() {
        val en = TestDicts.load("en")
        val all = en.words()
        for (prefix in listOf("th", "pre", "zy", "a", "inter", "x")) {
            val sink = Collect()
            TrieSearch.completions(en, prefix.toCharArray(), costs, sink)
            val expected = all.filter { it.startsWith(prefix) }.toSet()
            assertEquals(expected, sink.found.keys, prefix)
        }
    }

    @Test fun completionsIgnoreAccentsAtASmallCost() {
        val d = KdicDictionary.read(KdicWriter.write("fr", listOf(WordEntry("café", 100), WordEntry("cafe", 90), WordEntry("été", 120))))
        val sink = Collect()
        TrieSearch.completions(d, "ete".toCharArray(), costs, sink)
        assertEquals(setOf("été"), sink.found.keys)
        assertEquals(costs.accent * 2, sink.found["été"]!!, 1e-4f)
        val s2 = Collect()
        TrieSearch.completions(d, "cafe".toCharArray(), costs, s2)
        assertEquals(0f, s2.found["cafe"]!!)
        assertEquals(costs.accent, s2.found["café"]!!, 1e-4f)
    }

    @Test fun transpositionAndNeighbourCosts() {
        val d = KdicDictionary.read(KdicWriter.write("en", listOf(WordEntry("the", 200), WordEntry("hello", 150), WordEntry("don't", 150))))
        fun cost(typed: String, word: String): Float? {
            val s = Collect(); TrieSearch.fuzzy(d, typed.toCharArray(), 3f, costs, nb, s); return s.found[word]
        }
        assertEquals(costs.transposition, cost("teh", "the")!!, 1e-4f)
        assertEquals(costs.adjacentSubstitution, cost("thw", "the")!!, 1e-4f) // w is next to e
        assertEquals(costs.substitution * costs.firstLetterFactor, cost("zhe", "the")!!, 1e-4f)
        assertEquals(costs.doubledLetter, cost("helo", "hello")!!, 1e-4f)
        assertEquals(costs.apostropheMissing, cost("dont", "don't")!!, 1e-4f)
        assertEquals(costs.missingLetter, cost("he", "the")!! , 1e-4f) // letter left out
    }
}
