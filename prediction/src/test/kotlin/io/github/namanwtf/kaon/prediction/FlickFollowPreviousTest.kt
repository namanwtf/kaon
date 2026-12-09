package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The flick-up words of the languages that got a next-word table after 0.1.15 (the "Next-word suggestions from the new language data"
 * setting, KdicFlickPredictor): [PredictionEngine.flickWords] with `dictionaryPairs = false` is the fill of 0.1.15, and with
 * `topUp = true` a key the pairs leave empty gets the language's most frequent word, so the keys are never left empty; a pair
 * the table gives less than [PredictionConfig.flickMinTablePair] leaves its key to that word too.
 *
 * The dictionaries of 0.1.15 had the same words, frequencies and flags as the shipped ones, and no pairs or starters (checked
 * when the tables were added; `tools/dicts/build_dicts.py` changed only the bigram section of these languages): [as0115]
 * writes the shipped dictionary again without them.
 */
class FlickFollowPreviousTest {
    private val languages = listOf("de", "fr", "hi")

    /** The shipped dictionary of [lang] without its word pairs and sentence starters: the dictionary of 0.1.15. */
    private fun as0115(lang: String): KdicDictionary {
        val d = TestDicts.load(lang)
        val words = ArrayList<WordEntry>(d.wordCount)
        TrieSearch.allWords(d, object : CandidateSink {
            override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
                words += WordEntry(String(buf, 0, len), freq, flags)
            }
        })
        val old = KdicDictionary.read(KdicWriter.write(d.language, words))
        assertEquals(d.wordCount, old.wordCount, lang)
        assertTrue(d.hasBigrams && !old.hasBigrams, lang)
        return old
    }

    /** Previous words: common ones with followers, one the table does not know, none (mid-sentence) and the sentence start. */
    private val contexts: Map<String, List<String?>> = mapOf(
        "de" to listOf("und", "ich", "vielen", "die", "zwetschgenbaum", null),
        "fr" to listOf("je", "de", "merci", "il", "anticonstitutionnellement", null),
        "hi" to listOf("क्या", "के", "में", "है", "अँगूठी", null),
    )
    private val typed: Map<String, List<String>> = mapOf(
        "de" to listOf("", "s", "ge", "Ha"),
        "fr" to listOf("", "p", "co", "ec"),
        "hi" to listOf("", "क", "है", "प्र"),
    )

    private fun texts(list: List<Suggestion>) = list.map { it.text to it.fromUser }

    @Test fun offIsThe0115FillForEveryRuleAndContext() {
        for (lang in languages) {
            val now = PredictionEngine(listOf(TestDicts.load(lang)), null)
            val then = PredictionEngine(listOf(as0115(lang)), null)
            for (every in listOf(false, true)) for (t in typed.getValue(lang)) for (prev in contexts.getValue(lang)) {
                for (start in if (prev == null) listOf(false, true) else listOf(false)) for (cap in listOf(true, false)) {
                    val expected = texts(then.flickWords(t, prev, atSentenceStart = start, fillEveryKey = every, capitalise = cap))
                    val got = texts(now.flickWords(t, prev, atSentenceStart = start, fillEveryKey = every, capitalise = cap, dictionaryPairs = false))
                    assertEquals(expected, got, "$lang typed '$t' after $prev start=$start every=$every cap=$cap")
                }
            }
        }
    }

    @Test fun offKeepsTheUsersOwnPairsAsIn0115() {
        for (lang in languages) {
            val old = as0115(lang)
            val prev = contexts.getValue(lang)[0]!!
            val next = TestDicts.engine(lang).flickWords("", null, atSentenceStart = true).last().text.lowercase(old.locale)
            fun user() = UserDictionary(true, locale = old.locale) { 20000L }.also { u ->
                repeat(4) { u.learnBigram(prev, next, previousKnown = true, nextKnown = true) }
            }
            val then = PredictionEngine(listOf(old), user()).flickWords("", prev)
            val now = PredictionEngine(listOf(TestDicts.load(lang)), user()).flickWords("", prev, dictionaryPairs = false)
            assertEquals(texts(then), texts(now), lang)
            assertEquals(next, now.first().text, lang)
        }
    }

    @Test fun onAKeyIsNeverLeftEmptyAfterAWordTheTableDoesNotKnow() {
        for (lang in languages) {
            val d = TestDicts.load(lang)
            val e = TestDicts.engine(lang)
            val unknown = contexts.getValue(lang)[4]!!
            assertTrue(d.followersOf(unknown).isEmpty(), "$lang: $unknown has no followers")
            // without the top-up (the rule of a language that had pairs in 0.1.15, English) the keys stay empty
            assertEquals(emptyList(), e.flickWords("", unknown))
            assertEquals(emptyList(), e.flickWords("", null))
            val fill = texts(PredictionEngine(listOf(as0115(lang)), null).flickWords("", unknown))
            assertTrue(fill.size >= 12, "$lang: $fill")
            // topped up: the 0.1.15 fill, word for word
            assertEquals(fill, texts(e.flickWords("", unknown, topUp = true)), lang)
            assertEquals(fill, texts(e.flickWords("", null, topUp = true)), lang)
        }
    }

    @Test fun onThePairsComeFirstAndTheMostFrequentWordsFillTheOtherKeys() {
        for (lang in languages) {
            val d = TestDicts.load(lang)
            // every pair may take a key (the minimum of the table's probability is tested below)
            val e = TestDicts.engine(lang, config = PredictionConfig(flickMinTablePair = 0f))
            for (prev in contexts.getValue(lang).take(4) + null) {
                val start = prev == null
                val pairs = e.flickWords("", prev, atSentenceStart = start)
                val topped = e.flickWords("", prev, atSentenceStart = start, topUp = true)
                assertTrue(pairs.isNotEmpty(), "$lang after $prev")
                // the words the pairs put on keys are still there, on the same keys and first, in the same order
                assertEquals(pairs.map { it.text }, topped.take(pairs.size).map { it.text }, "$lang after $prev")
                val fill = PredictionEngine(listOf(as0115(lang)), null).flickWords("", prev, atSentenceStart = start)
                assertTrue(topped.size >= fill.size, "$lang after $prev: $topped")
                val keys = topped.map { it.text[0].lowercaseChar() }
                assertEquals(keys.distinct(), keys, "one word per key")
                // every other key has the word 0.1.15 put there
                val pairKeys = pairs.map { it.text[0].lowercaseChar() }.toSet()
                for (s in fill) if (s.text[0].lowercaseChar() !in pairKeys) assertTrue(s.text in topped.map { it.text }, "$lang after $prev: ${s.text}")
                // and never a word that may not be offered unprompted or is flagged
                for (s in topped) {
                    val node = d.find(s.text.lowercase(d.locale))
                    assertTrue(node >= 0 && d.flagsAt(node) and WordFlags.OFFENSIVE == 0, s.text)
                    assertTrue(!UnpromptedWords.blocked(s.text.lowercase(d.locale)), s.text)
                }
            }
        }
    }

    @Test fun onAPairBelowTheMinimumGivesItsKeyBackToTheFrequentWord() {
        val min = PredictionConfig().flickMinTablePair
        assertTrue(min > 0f)
        for (lang in languages) {
            val d = TestDicts.load(lang)
            val e = TestDicts.engine(lang)
            val all = TestDicts.engine(lang, config = PredictionConfig(flickMinTablePair = 0f))
            val then = PredictionEngine(listOf(as0115(lang)), null)
            var below = 0
            for (prev in contexts.getValue(lang).take(4) + null) {
                val start = prev == null
                val table = (if (start) d.sentenceStarters() else d.followersOf(prev!!)).associate { it.word to it.probability }
                val fill = then.flickWords("", prev, atSentenceStart = start).associateBy { it.text[0].lowercaseChar() }
                val topped = e.flickWords("", prev, atSentenceStart = start, topUp = true)
                for (s in topped) {
                    val w = s.text.lowercase(d.locale)
                    val key = w[0]
                    // a word of the table on its key has at least the minimum; any other word is the fill of 0.1.15
                    if (fill[key]?.text?.lowercase(d.locale) != w) assertTrue((table[w] ?: 0f) >= min, "$lang after $prev: $w ${table[w]}")
                }
                // a key that every pair leaves below the minimum shows the word of 0.1.15, or nothing
                val shown = topped.associateBy { it.text[0].lowercaseChar() }
                for (s in all.flickWords("", prev, atSentenceStart = start, topUp = true)) {
                    val w = s.text.lowercase(d.locale)
                    val p = table[w] ?: continue
                    if (p >= min) continue
                    val key = w[0]
                    if (table.any { (x, q) -> x[0] == key && q >= min }) continue
                    below++
                    assertEquals(fill[key]?.text, shown[key]?.text, "$lang after $prev: $w ($p)")
                }
            }
            assertTrue(below > 0, "$lang: some pair is below the minimum")
        }
    }

    @Test fun withLettersTypedTheTopUpChangesNothing() {
        for (lang in languages) {
            val e = TestDicts.engine(lang)
            for (t in typed.getValue(lang).drop(1)) for (prev in contexts.getValue(lang)) {
                assertEquals(texts(e.flickWords(t, prev)), texts(e.flickWords(t, prev, topUp = true)), "$lang '$t' after $prev")
            }
        }
    }

    @Test fun englishIsAsBefore() {
        // English had its table in 0.1.15 and is asked with the defaults (pairs read, no top-up): after a word it does not
        // know, the keys stay empty, as they did
        val en = TestDicts.engine("en")
        assertEquals(emptyList(), en.flickWords("", "zwxq"))
        assertEquals(texts(en.flickWords("", "thank")), texts(en.flickWords("", "thank", dictionaryPairs = true, topUp = false)))
        assertEquals("you", en.flickWords("", "thank").first().text)
    }
}
