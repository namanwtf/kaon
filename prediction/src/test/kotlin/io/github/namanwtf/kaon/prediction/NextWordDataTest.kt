package io.github.namanwtf.kaon.prediction

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The next-word tables of the languages other than English, built from openly licensed text (tools/dicts/fetch_ngrams.py,
 * tools/dicts/README.md "Next-word tables of the other languages"): every language with counts in tools/dicts/ngrams/ ships
 * a table, none offers an offensive, never-unprompted or sexual word as a next word or sentence start, and the tables stay
 * within their size budget.
 */
class NextWordDataTest {
    private val tools: File = listOf("../tools/dicts", "tools/dicts").map(::File).first { it.isDirectory }

    /** Languages with corpus counts (ngrams/<lang>.tsv.gz). */
    private fun counted(): List<String> = File(tools, "ngrams").listFiles { f -> f.name.endsWith(".tsv.gz") }!!
        .map { it.name.removeSuffix(".tsv.gz") }.sorted()

    /** curated/never_unprompted_langs.txt: "lang: words". */
    private fun neverFor(lang: String): Set<String> = File(tools, "curated/never_unprompted_langs.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") && it.substringBefore(':').trim() == lang }
        .flatMap { it.substringAfter(':').trim().split(Regex("\\s+")) }
        .map { Normalizer.normalize(it.lowercase(), Normalizer.Form.NFC) }.toSet()

    private val sexual = Regex("sexu|seksu|σεξ|секс|^porn|^порн|^πορν")

    /** Byte length of the bigram section, read from the header (prediction/docs/kdic-format.md). */
    private fun bigramBytes(lang: String): Int {
        val b = ByteBuffer.wrap(File(TestDicts.dir, "$lang.kdic").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 6
        pos += 1 + (b.get(pos).toInt() and 0xFF) // lang
        pos += 4 // word count
        pos += 1 + 2 * (b.get(pos).toInt() and 0xFF) // alphabet
        return b.getInt(pos + 4)
    }

    @Test fun everyCountedLanguageShipsATable() {
        val langs = counted()
        assertTrue(langs.size >= 28, "corpus counts for $langs")
        for (lang in langs) {
            val d = TestDicts.load(lang)
            assertTrue(d.hasBigrams, "$lang has no next-word table")
            assertTrue(d.sentenceStarters().size >= 10, "$lang starters: ${d.sentenceStarters().size}")
            val firsts = d.words().count { d.followersOf(it).isNotEmpty() }
            assertTrue(firsts >= 800, "$lang: only $firsts words have followers")
        }
    }

    @Test fun commonPairsAreThere() {
        fun follows(lang: String, a: String, b: String) =
            assertTrue(TestDicts.load(lang).followersOf(a).any { it.word == b }, "$lang: $b after $a: ${TestDicts.load(lang).followersOf(a).map { it.word }}")
        follows("de", "vielen", "dank")
        follows("de", "ich", "habe")
        follows("fr", "je", "suis")
        follows("es", "muchas", "veces")
        follows("it", "non", "è")
        follows("ru", "добрый", "день")
        follows("tr", "teşekkür", "ederim")
        follows("pl", "nie", "jest")
        follows("nb", "takk", "for")
        follows("hi", "क्या", "है")
        follows("hi-latn", "ke", "liye")
        follows("hi-latn", "kya", "hai")
    }

    @Test fun noOffensiveNeverUnpromptedOrSexualNextWord() {
        for (lang in TestDicts.languages()) {
            val d = TestDicts.load(lang)
            if (!d.hasBigrams) continue
            val never = neverFor(lang)
            val next = d.sentenceStarters().map { it.word } + d.words().flatMap { w -> d.followersOf(w).map { it.word } }
            val bad = next.toSet().filter { w ->
                d.flags(w) and WordFlags.OFFENSIVE != 0 || UnpromptedWords.blocked(w) || w in never ||
                    (lang != "en" && sexual.containsMatchIn(w))
            }
            assertEquals(emptyList(), bad, "$lang offers these as a next word")
        }
    }

    @Test fun tablesStayWithinTheirBudget() {
        var total = 0
        for (lang in TestDicts.languages().filter { it != "en" }) {
            val n = bigramBytes(lang)
            assertTrue(n <= 400_000, "$lang next-word table is $n bytes")
            total += n
        }
        // about 3.5 MB for all the other languages together (0.1.13: the Hinglish table only, 51 KB)
        assertTrue(total <= 4_000_000, "next-word tables of the other languages: $total bytes")
    }
}
