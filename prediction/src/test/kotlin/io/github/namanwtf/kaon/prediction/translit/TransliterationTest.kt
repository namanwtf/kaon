package io.github.namanwtf.kaon.prediction.translit

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Hindi (Latin to Devanagari)": the rules, the shipped table and how the two are combined. */
class TransliterationTest {

    private val file: File = listOf("../app/src/main/assets/translit/hi.tsv", "app/src/main/assets/translit/hi.tsv").map(::File)
        .firstOrNull { it.isFile } ?: error("assets/translit/hi.tsv not found from ${File(".").absolutePath}")

    private val table: TranslitTable by lazy { TranslitTable.parse(file.readBytes()) }
    private val translit by lazy { Transliterator(table) }

    private fun best(typed: String) = translit.choices(typed, 3).best

    // ---- the rules ----

    @Test
    fun theRulesWriteChatSpellingsInDevanagari() {
        val cases = mapOf(
            "kya" to "क्या", "namaste" to "नमस्ते", "namste" to "नम्स्ते", "hai" to "है", "hain" to "हैं", "mein" to "में",
            "haal" to "हाल", "kal" to "कल", "accha" to "अच्छा", "pakka" to "पक्का", "aap" to "आप", "gae" to "गए", "bhi" to "भी",
            "raha" to "रहा", "logon" to "लोगों", "hoon" to "हूं", "khaana" to "खाना", "shaam" to "शाम", "zara" to "ज़रा",
            "phir" to "फिर", "kshama" to "क्षमा", "dost" to "दोस्त", "aai" to "आई",
        )
        for ((latin, deva) in cases) assertEquals(deva, LatinToDevanagari.transliterate(latin).first(), latin)
    }

    @Test
    fun theSecondSpellingKeepsTheInherentVowelAtTheEnd() {
        assertEquals(listOf("पता", "पत"), LatinToDevanagari.transliterate("pata"))
        assertEquals(listOf("कल"), LatinToDevanagari.transliterate("kal"))
    }

    @Test
    fun caseDoesNotMatterAndOnlyLettersAreWritten() {
        assertEquals(LatinToDevanagari.transliterate("kya"), LatinToDevanagari.transliterate("Kya"))
        for (w in listOf("", "don't", "a1", "e-mail", "ना", "x".repeat(LatinToDevanagari.MAX_LENGTH + 1))) {
            assertEquals(emptyList(), LatinToDevanagari.transliterate(w), w)
        }
    }

    // ---- the table ----

    @Test
    fun theTableIsReadCompletelyAndSearchedInPlace() {
        assertTrue(table.size > 40_000, "spellings: ${table.size}")
        assertTrue(table.wordCount > 20_000, "words: ${table.wordCount}")
        assertEquals("है", table.lookup("hai").first().word)
        assertEquals("है", table.lookup("HAI").first().word)
        assertTrue(table.contains("namaste"))
        assertTrue(!table.contains("qqqq") && !table.contains("") && !table.contains("ha i"))
        var n = 0
        var last = ""
        table.forEachSpelling { s, f ->
            assertTrue(s > last, "sorted: $last, $s")
            assertTrue(f in 1..255)
            last = s
            n++
        }
        assertEquals(table.size, n)
    }

    @Test
    fun aDamagedTableIsRefusedNotHalfRead() {
        val bad = listOf("hai\tहै 241\nabc\tअ 10\n", "hai\tहै\n", "hai\tहै 999\n", "Hai\tहै 20\n", "hai\thello 20\n", "hai\n")
        for (b in bad) assertFailsWith<IllegalArgumentException>(b) { TranslitTable.parse(b.toByteArray()) }
        val ok = TranslitTable.parse("# comment\nabc\tअ 10\nhai\tहै 241\tहैं 200\n".toByteArray())
        assertEquals(listOf(TranslitTable.Entry("है", 241), TranslitTable.Entry("हैं", 200)), ok.lookup("hai"))
    }

    // ---- the combination ----

    @Test
    fun theCommonSpellingWins() {
        assertEquals("है", best("hai"))
        assertEquals("हैं", best("hain"))
        assertEquals("में", best("mein"))
        assertEquals("में", best("me"))
        assertEquals("क्या", best("kya"))
        assertEquals("हाल", best("haal"))
        assertEquals("नमस्ते", best("namaste"))
        assertEquals("नहीं", best("nahi"))
        assertEquals("नहीं", best("nhi"))
        assertEquals("बहुत", best("bahut"))
        assertEquals("ठीक", best("theek"))
        // where chat writes a spelling for another word than the word list's frequencies say
        assertEquals("उससे", best("usse"), "usse is 'from him' in chat; उसे is 'use'")
        assertEquals(listOf("उससे", "उसे"), table.lookup("usse").map { it.word }.take(2))
        assertEquals("का", table.lookup("ka").first().word)
        assertEquals("का", best("ka"))
        assertTrue(translit.choices("aaj", 3).bestFromTable)
        assertTrue(!translit.choices("kaon", 3).bestFromTable, "only the rules wrote it")
    }

    @Test
    fun theTableHoldsWordsNotFragmentsOfWords() {
        // one consonant with a virama, a lone vowel with a nasal sign, a digit or the abbreviation sign: pieces of words
        val fragment = Regex("^[क-ह][़]?्$|^[ऄ-औ][ँंः]+$|[०-९॰]")
        val found = ArrayList<String>()
        table.forEachSpelling { s, _ -> for (e in table.lookup(s)) if (fragment.containsMatchIn(e.word)) found += "$s=${e.word}" }
        assertEquals(emptyList(), found)
        for (s in listOf("k", "v", "w", "ch", "sh", "e", "o", "an", "va")) {
            val words = table.lookup(s).map { it.word }
            assertTrue(words.none { fragment.containsMatchIn(it) }, "$s: $words")
        }
        assertEquals(emptyList(), table.lookup("k"), "k is chat for ok: no क्")
    }

    @Test
    fun theOtherWordsOfTheSpellingAreOfferedToo() {
        val r = translit.choices("hai", 3)
        assertEquals("है", r.ranked.first())
        assertTrue("हैं" in r.ranked, r.ranked.toString())
    }

    @Test
    fun aWordTheTableDoesNotHaveIsWrittenByTheRules() {
        assertTrue(!table.contains("kaon"))
        val r = translit.choices("kaon", 3)
        assertEquals("कओन", r.best)
        assertEquals("कओन", LatinToDevanagari.transliterate("kaon").first())
        val none = Transliterator(null).choices("namaste", 3)
        assertEquals("नमस्ते", none.best, "without the table the rules still write")
    }

    @Test
    fun longerWordsAreOfferedButASpaceWritesWhatWasTyped() {
        val r = translit.choices("namas", 3)
        assertTrue("नमस्ते" in r.ranked, r.ranked.toString())
        assertTrue(r.best != "नमस्ते", "a space writes the word typed, not a longer one: ${r.best}")
    }

    @Test
    fun whatTheUserChoseBeforeComesFirst() {
        val plain = translit.choices("gaye", 3)
        assertEquals("गए", plain.best)
        val picked = translit.choices("gaye", 3) { w -> if (w == "गये") 1.6f else 0f }
        assertEquals("गये", picked.best, "a spelling of about the same frequency the user prefers")
        // a name the user taught comes first
        val name = translit.choices("kaon", 3) { w -> if (w == "कओन") 3f else 0f }
        assertEquals("कओन", name.best)
        assertEquals("कओन", name.ranked.first())
    }

    @Test
    fun whatTheUserPickedForOneSpellingDoesNotTakeOverAnother() {
        // डॉ picked often for "dr" (the most a pick gives): "dr" writes it, but "do" still writes दो, ten times more common there
        val drPicked = { w: String -> if (w == "डॉ") 1.6f else 0f }
        assertEquals("डॉ", translit.choices("dr", 3, drPicked).best)
        val doo = translit.choices("do", 3, drPicked)
        assertEquals("दो", doo.best)
        assertTrue("डॉ" in doo.ranked, "still on the strip, to tap")
        assertEquals("दो", translit.choices("do", 3).best)
        // "hai": है is more than ten times as common as हैं there, so a pick of हैं elsewhere does not change it
        assertEquals("है", translit.choices("hai", 3) { w -> if (w == "हैं") 1.6f else 0f }.best)
    }

    @Test
    fun notAWordGivesNothing() {
        for (w in listOf("don't", "12", "", "a b")) {
            val r = translit.choices(w, 3)
            assertNull(r.best, w)
            assertEquals(emptyList(), r.ranked)
        }
        assertEquals(emptyList(), translit.choices("hai", 0).ranked)
    }

    /**
     * Chat sentences written for Kaon (CC0, tools/voice/hinglish/): the Latin words typed one by one, the space's word compared
     * with the Devanagari as Whisper writes the sentence. The words of the held-out file were never used to build the table.
     * Spelling variants that are both right (हूँ / हूं, पहुँच / पहुंच) count as one.
     */
    @Test
    fun heldOutChatSentences() {
        val dir = listOf("../tools/voice/hinglish", "tools/voice/hinglish").map(::File).first { it.isDirectory }
        for (name in listOf("dev.tsv", "heldout.tsv")) {
            var words = 0
            var top1 = 0
            var top3 = 0
            val misses = ArrayList<String>()
            File(dir, name).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
                val (deva, latin) = line.split('\t')
                val d = deva.split(' ')
                val l = latin.split(' ')
                if (d.size != l.size) return@forEach
                for ((dw, lw) in d.zip(l)) {
                    val r = translit.choices(lw, 3)
                    words++
                    if (r.best != null && fold(r.best!!) == fold(dw)) top1++ else misses += "$lw -> ${r.best} (not $dw)"
                    if (r.ranked.any { fold(it) == fold(dw) }) top3++
                }
            }
            val p1 = 100.0 * top1 / words
            val p3 = 100.0 * top3 / words
            println("translit $name: $words words, space writes the right word ${"%.1f".format(p1)} %, in the first three ${"%.1f".format(p3)} %; missed: ${misses.joinToString()}")
            assertTrue(p1 >= 70.0, "$name top-1 $p1")
            assertTrue(p3 >= 80.0, "$name top-3 $p3")
        }
    }

    /** Candrabindu and anusvara, and the nukta, are written either way in everyday Hindi. */
    private fun fold(s: String) = s.replace('ँ', 'ं').replace("़", "")

    @Test
    fun lookupsAreFast() {
        val words = listOf("kya", "haal", "hai", "namas", "bahut", "accha", "mein", "kaon", "zindagi", "k", "a")
        repeat(200) { for (w in words) translit.choices(w, 3) } // warm up
        val t0 = System.nanoTime()
        repeat(500) { for (w in words) translit.choices(w, 3) }
        val perWord = (System.nanoTime() - t0) / 1e3 / (500 * words.size)
        println("translit: %.1f us per word".format(perWord))
        assertTrue(perWord < 2000, "too slow: $perWord us")
    }
}
