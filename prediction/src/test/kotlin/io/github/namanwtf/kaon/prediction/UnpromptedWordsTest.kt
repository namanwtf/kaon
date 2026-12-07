package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The words never offered unprompted ([UnpromptedWords]): not in the shipped word pairs and sentence starters, and never shown
 * with nothing typed, on the flick-up keys (either rule), the strip's next words or its filler words, after any word that
 * has pairs, in English and Hinglish; covered at runtime for dictionaries that still have such pairs; and still reachable
 * through the user's own pairs and by typing.
 */
class UnpromptedWordsTest {
    private val blocked = UnpromptedWords.WORDS

    @Test fun theListIsTheBuildList() {
        val file = File("../tools/dicts/curated/never_unprompted.txt")
        val words = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.flatMap { it.trim().split(Regex("\\s+")) }.toSet()
        assertEquals(words, blocked)
        // the reviewer's examples are on it
        for (w in listOf("porn", "sex", "nude", "teen", "teens", "viagra", "products", "gay", "lesbian", "black", "asian")) assertTrue(w in blocked, w)
    }

    private fun contexts(dict: KdicDictionary): List<String> {
        val out = ArrayList<String>()
        TrieSearch.allWords(dict, object : CandidateSink {
            override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
                val w = String(buf, 0, len)
                if (dict.followersOf(w).isNotEmpty()) out += w
            }
        })
        return out
    }

    private fun neverUnprompted(lang: String) {
        val dict = TestDicts.load(lang)
        val engine = TestDicts.engine(lang)
        val contexts = contexts(dict)
        assertTrue(contexts.size > 1000, "$lang: ${contexts.size} words with pairs")
        val seen = HashMap<String, String>()
        fun check(where: String, words: List<Suggestion>) {
            for (s in words) {
                val w = s.text.lowercase()
                if (w in blocked) seen.putIfAbsent(w, where)
            }
        }
        // the data itself
        for (f in dict.sentenceStarters()) assertTrue(f.word !in blocked, "$lang starts with ${f.word}")
        var pairs = 0
        for (c in contexts) for (f in dict.followersOf(c)) {
            pairs++
            if (f.word in blocked) seen.putIfAbsent(f.word, "$lang data: $c ${f.word}")
        }
        // and everything the keyboard shows with nothing typed
        check("start", engine.flickWords("", null, atSentenceStart = true))
        check("start (fill)", engine.flickWords("", null, atSentenceStart = true, fillEveryKey = true))
        check("start (strip)", engine.nextWords(null, 50))
        check("start (filler)", engine.fillerWords(null, atSentenceStart = true, max = 30))
        for (c in contexts) {
            check("after $c", engine.flickWords("", c))
            check("after $c (fill)", engine.flickWords("", c, fillEveryKey = true))
            check("after $c (strip)", engine.nextWords(c, 50))
            check("after $c (filler)", engine.fillerWords(c, atSentenceStart = false, max = 30))
        }
        assertTrue(seen.isEmpty(), "$lang, ${contexts.size} contexts, $pairs pairs: $seen")
    }

    @Test fun neverShownUnpromptedInEnglish() = neverUnprompted("en")

    @Test fun neverShownUnpromptedInHinglish() = neverUnprompted("hi-latn")

    private fun z(zipf: Double) = Math.round(zipf * 32).toInt()
    private fun w(p: Double) = KdicWriter.probabilityToWeight(p)

    /** A dictionary built before the list, with the pairs the web spam brings. */
    private val old = KdicDictionary.read(
        KdicWriter.write(
            "en",
            listOf(
                WordEntry("free", z(5.6)), WordEntry("porn", z(4.5)), WordEntry("parking", z(4.0)), WordEntry("of", z(7.4)),
                WordEntry("my", z(6.6)), WordEntry("products", z(5.0)), WordEntry("phone", z(5.0)), WordEntry("sexy", z(4.5)),
            ),
            bigrams = mapOf(
                "free" to listOf(WeightedWord("porn", w(0.3)), WeightedWord("parking", w(0.05)), WeightedWord("of", w(0.2))),
                "my" to listOf(WeightedWord("products", w(0.3)), WeightedWord("phone", w(0.1))),
            ),
            starters = listOf(WeightedWord("sexy", w(0.5)), WeightedWord("my", w(0.3))),
        ),
    )

    @Test fun anOlderDictionaryIsCoveredAtRuntime() {
        val e = PredictionEngine(listOf(old))
        for (every in listOf(false, true)) {
            val free = e.flickWords("", "free", fillEveryKey = every).map { it.text }
            assertTrue("porn" !in free, "$every: $free")
            if (!every) assertEquals("parking", free.firstOrNull { it.startsWith("p") }, "the next p-word of the pairs takes the key")
            assertTrue("products" !in e.flickWords("", "my", fillEveryKey = every).map { it.text })
            assertTrue("Sexy" !in e.flickWords("", null, atSentenceStart = true, fillEveryKey = every).map { it.text })
        }
        assertEquals(listOf("of", "parking"), e.nextWords("free", 5).map { it.text })
        assertEquals(listOf("phone"), e.nextWords("my", 5).map { it.text })
        assertEquals(listOf("My"), e.nextWords(null, 5).map { it.text })
        assertTrue(e.fillerWords("free", atSentenceStart = false, max = 10).none { it.text.lowercase() in blocked })
    }

    @Test fun theUsersOwnPairsAndTypingStillReachThem() {
        val user = UserDictionary(true) { 20000L }
        repeat(4) { user.learnBigram("my", "products", previousKnown = true, nextKnown = true) }
        val e = PredictionEngine(listOf(old), user)
        assertTrue("products" in e.flickWords("", "my").map { it.text }, "what the user typed after \"my\" themselves")
        assertTrue("products" in e.nextWords("my", 5).map { it.text })
        // typed letters: an ordinary word
        assertTrue(e.flickWords("pro", "my").any { it.text == "products" })
        // a word of the list is not on the keys even with letters typed (the strip still has it), unless the user's own
        // words bring it (above)
        assertEquals(emptyList(), e.flickWords("po", "free").map { it.text })
        assertTrue(e.predict("po", "free", 3).suggestions.any { it.text == "porn" })
        assertTrue(e.isValidWord("porn"))
    }
}
