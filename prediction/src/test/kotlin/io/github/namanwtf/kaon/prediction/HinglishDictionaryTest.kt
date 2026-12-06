package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Hinglish (`hi-latn.kdic`): romanised Hindi and the most frequent English words in one list. Hinglish has no standard
 * spelling, so these tests measure on a fixed corpus of everyday messages (src/test/resources/hinglish_corpus.txt, written
 * before the dictionary was built and not changed to fit it) and print the numbers; the thresholds are floors under what
 * the shipped file reaches today.
 */
class HinglishDictionaryTest {
    private val dict = TestDicts.load("hi-latn")
    private val engine = TestDicts.engine("hi-latn")

    private val corpusLines = File("src/test/resources/hinglish_corpus.txt").takeIf { it.isFile }?.readLines()
        ?: File("prediction/src/test/resources/hinglish_corpus.txt").readLines()
    private val phrases = corpusLines.filter { it.isNotBlank() && !it.startsWith("#") && '\t' !in it }
    private val typos = corpusLines.filter { '\t' in it && !it.startsWith("#") }.map { it.split('\t') }.map { it[0] to it[1] }
    private val tokens = phrases.flatMap { it.split(' ') }

    @Test fun theFileIsHinglishAndSmall() {
        assertEquals("hi-latn", dict.language)
        assertTrue(dict.wordCount in 30_000..60_000, "${dict.wordCount} words")
        assertTrue(File(TestDicts.dir, "hi-latn.kdic").length() < 450_000, "size budget")
        assertTrue(dict.hasBigrams)
        // plain letters only: the keyboard has no other keys for it
        for (w in dict.words()) assertTrue(w.all { it in 'a'..'z' }, "'$w' has a character the keyboard cannot type")
    }

    @Test fun hindiAndEnglishWordsShareOneList() {
        for (w in listOf("hai", "hain", "nahi", "nahin", "kya", "bahut", "accha", "achha", "mujhe", "tumhara", "kal", "yaar", "bhai", "chalo", "mein", "yeh", "wo", "kyun"))
            assertTrue(dict.contains(w), "Hindi word $w")
        for (w in listOf("please", "sorry", "thanks", "office", "phone", "meeting", "ok", "okay", "time", "birthday", "morning", "message", "weekend", "dont", "im"))
            assertTrue(dict.contains(w), "English word $w")
    }

    @Test fun commonHindiWordsOutrankTheirEnglishLookAlikes() {
        // the pairs where a Hinglish spelling is also an English word: the Hinglish meaning is the likelier one in a message
        val pairs = listOf("me" to "who", "ho" to "who", "ye" to "yes", "kar" to "car", "ki" to "key", "bas" to "bus", "hum" to "hub", "tab" to "tub", "kam" to "come", "mat" to "mate", "pe" to "pay", "sab" to "sub")
        for ((hindi, english) in pairs) {
            assertTrue(dict.frequency(hindi) > dict.frequency(english), "$hindi (${dict.frequency(hindi)}) should outrank $english (${dict.frequency(english)})")
        }
        // and the very common Hindi words are above the English words that Hindi grammar replaces
        for (w in listOf("of", "and", "a", "in", "for", "with")) assertTrue(dict.frequency("hai") > dict.frequency(w) + 20, w)
    }

    @Test fun theCorpusIsCoveredAlmostCompletely() {
        val missing = tokens.filter { !dict.contains(it) }
        val coverage = 100.0 * (tokens.size - missing.size) / tokens.size
        println("Hinglish corpus: ${phrases.size} messages, ${tokens.size} words, coverage %.1f%%, missing %s".format(coverage, missing.toSet()))
        assertTrue(phrases.size >= 150)
        assertTrue(coverage >= 98.5, "coverage $coverage, missing ${missing.toSet()}")
    }

    @Test fun completionsOfTheFirstLettersFindTheWord() {
        val report = StringBuilder("Hinglish next-letter completion on the corpus (typed prefix -> is the word the 1st / among the 3 suggestions):\n")
        val floors = mapOf(1 to (8.0 to 25.0), 2 to (25.0 to 42.0), 3 to (42.0 to 68.0))
        for (k in 1..3) {
            var n = 0
            var top1 = 0
            var top3 = 0
            for (t in tokens) {
                if (t.length <= k || !dict.contains(t)) continue
                n++
                val s = engine.predict(t.substring(0, k), null, 3).suggestions.map { it.text }
                if (s.firstOrNull() == t) top1++
                if (t in s) top3++
            }
            val (p1, p3) = 100.0 * top1 / n to 100.0 * top3 / n
            report.appendLine("  %d letters: n=%d  top-1 %.1f%%  top-3 %.1f%%".format(k, n, p1, p3))
            assertTrue(p1 >= floors.getValue(k).first && p3 >= floors.getValue(k).second, "$k letters: top-1 $p1 top-3 $p3")
        }
        println(report)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("hinglish-accuracy.txt").writeText(report.toString())
    }

    @Test fun validHinglishIsNeverAutoCorrected() {
        val changed = ArrayList<String>()
        for (p in phrases) {
            var prev: String? = null
            for (t in p.split(' ')) {
                if (dict.contains(t)) {
                    val r = engine.predict(t, prev, 3)
                    if (r.autoCorrect != null) changed += "$t -> ${r.autoCorrect!!.text}"
                }
                prev = t
            }
        }
        println("Hinglish: valid corpus words changed by auto-correct: ${changed.size} $changed")
        assertEquals(emptyList(), changed)
    }

    @Test fun riskyPairsAreLeftAlone() {
        // a Hinglish word that looks like an English one (and the reverse) is valid either way and must not be swapped
        val words = listOf(
            "me", "main", "mai", "ho", "who", "hi", "to", "toh", "ye", "yes", "kar", "car", "na", "no", "bas", "bus", "ki", "key", "us", "use",
            "is", "as", "ab", "ap", "aap", "hum", "ham", "tum", "tu", "too", "do", "dow", "den", "dena", "kal", "call", "ek", "ex", "pe", "par", "per",
            "mat", "mate", "sab", "sub", "dil", "kam", "come", "pass", "paas", "pas", "log", "logo", "ghar", "yar", "yaar", "kyu", "kyun",
        )
        val changed = words.filter { dict.contains(it) }.mapNotNull { w ->
            val r = engine.predict(w, "ok", 3)
            r.autoCorrect?.let { "$w -> ${it.text}" }
        }
        assertEquals(emptyList(), changed)
        for (w in listOf("me", "main", "ho", "hi", "to", "ye", "kar", "na", "bas")) {
            assertTrue(engine.predict(w, null, 3).typedIsValid, w)
        }
    }

    @Test fun aValidEnglishWordIsNeverAutoCorrectedIntoAHindiLookAlike() {
        // yay -> yah, ouch -> kuch, noon -> hoon, surf -> sirf ...: every word of the list that is a common English word
        // (en.kdic frequency >= 100, zipf 3.1) is protected, typed in full, with or without a word before it. A change of
        // letter case only is not a correction.
        val english = TestDicts.load("en")
        val checked = ArrayList<String>()
        val changed = ArrayList<String>()
        for (w in dict.words()) {
            if (w.length < 3 || !english.contains(w) || english.frequency(w) < 100) continue
            checked += w
            for (prev in listOf(null, "ok")) {
                val c = engine.predict(w, prev, 3).autoCorrect
                if (c != null && !c.text.equals(w, ignoreCase = true)) changed += "$w -> ${c.text}"
            }
        }
        println("Hinglish: ${checked.size} common English words typed in full, auto-corrected: ${changed.size} $changed")
        assertTrue(checked.size > 5_000, "only ${checked.size} words checked")
        assertEquals(emptyList(), changed)
        // the reported ones
        for (w in listOf("yay", "ouch", "noon", "surf", "skate", "rage", "meta", "isle", "heh", "woo", "inn", "fur", "abs", "aide"))
            assertTrue(dict.frequency(w) >= 109, "$w ${dict.frequency(w)}")
    }

    @Test fun commonTyposAreCorrected() {
        var fixed = 0
        val missed = ArrayList<String>()
        for ((typo, intended) in typos) {
            if (dict.contains(typo)) continue
            val r = engine.predict(typo, "ok", 3)
            if (r.suggestions.any { it.text == intended }) fixed++ else missed += "$typo -> $intended (got ${r.suggestions.map { it.text }})"
        }
        println("Hinglish typos: $fixed of ${typos.size} have the intended word in the top 3. Missed: $missed")
        assertTrue(fixed >= typos.size - 3, "missed $missed")
    }

    @Test fun nextWordSuggestionsKnowMessages() {
        val start = engine.nextWords(null, 3).map { it.text.lowercase() }
        assertTrue(start.isNotEmpty(), "sentence starters")
        val afterKya = engine.nextWords("kya", 5).map { it.text }
        assertTrue(afterKya.any { it == "hua" || it == "hai" || it == "kar" || it == "tum" }, "after kya: $afterKya")
        assertTrue(engine.nextWords("thank", 3).map { it.text }.contains("you"))
    }

    @Test fun offensiveWordsAreFlaggedButOrdinaryOnesAreNot() {
        assertTrue(dict.flags("chutiya") and WordFlags.OFFENSIVE != 0)
        assertTrue(dict.flags("fuck") and WordFlags.OFFENSIVE != 0)
        for (w in listOf("land", "chod", "ghar", "yaar", "bhai", "dost", "kaam", "hello", "class")) {
            if (dict.contains(w)) assertEquals(0, dict.flags(w) and WordFlags.OFFENSIVE, w)
        }
        // the rule: a strongly abusive word is flagged in every spelling, an ordinary word that is sometimes an insult in none
        val strong = listOf(
            listOf("chut", "choot", "chutiya", "chutiye", "chootiya"), listOf("gaand", "gand", "gaandu", "gaandoo"),
            listOf("madarchod", "maadarchod"), listOf("randi", "raand"), listOf("harami", "haraami", "haramkhor", "haraamkhor"),
            listOf("bhosdi", "bhosdike", "bhosri", "bhosda"), listOf("bhadva", "bhadwa", "bhadve", "bhadwe"), listOf("lauda", "laude"),
        )
        for (group in strong) {
            val present = group.filter { dict.contains(it) }
            assertTrue(present.size >= 2, "$group")
            assertEquals(1, present.map { dict.flags(it) and WordFlags.OFFENSIVE }.toSet().size, "$present are not flagged alike")
            assertTrue(dict.flags(present[0]) and WordFlags.OFFENSIVE != 0, "$present")
        }
        val ordinary = listOf("kutta", "kutte", "kuttiya", "suar", "saala", "sala", "saale", "saali", "sali", "kamina", "kamine", "bakchodi")
        for (w in ordinary) if (dict.contains(w)) assertEquals(0, dict.flags(w) and WordFlags.OFFENSIVE, "$w is an ordinary word")
        assertTrue(ordinary.count { dict.contains(it) } >= 6)
        // never suggested, but accepted when typed in full
        assertFalse(engine.predict("chutiy", null, 8).suggestions.any { it.text == "chutiya" })
        assertTrue(engine.predict("chutiya", null, 3).typedIsValid)
    }

    @Test fun learnedWordsAreSeparateFromDevanagariHindi() {
        // the Hinglish dictionary is its own language: nothing of it leaks into hi (and the reverse)
        val hi = TestDicts.load("hi")
        assertFalse(hi.contains("hai"))
        assertNotNull(dict.find("hai").takeIf { it >= 0 })
        assertTrue(dict.locale.language == "hi" && dict.locale.script == "Latn")
    }

    @Test fun loadsFast() {
        val bytes = File(TestDicts.dir, "hi-latn.kdic").readBytes()
        repeat(3) { KdicDictionary.read(bytes) } // warm up
        val t0 = System.nanoTime()
        repeat(10) { KdicDictionary.read(bytes) }
        val ms = (System.nanoTime() - t0) / 10 / 1e6
        println("Hinglish: ${bytes.size} bytes, parse+index ${"%.1f".format(ms)} ms per load on this JVM")
        assertTrue(ms < 200, "$ms ms")
    }
}
