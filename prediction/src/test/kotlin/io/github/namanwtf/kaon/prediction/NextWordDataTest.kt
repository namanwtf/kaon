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
 * a table, none offers an offensive, never-unprompted, sexual, violent word or a person's name as a next word or sentence
 * start, and the tables stay within their size budget.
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

    /** curated/never_next_langs.txt: "lang: words" ("*" every language, "word*" a stem, "lang ^:" starters only). */
    private fun neverNextFor(lang: String): Pair<Set<String>, Set<String>> {
        val all = mutableSetOf<String>()
        val starts = mutableSetOf<String>()
        for (line in File(tools, "curated/never_next_langs.txt").readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val head = line.substringBefore(':').trim().split(Regex("\\s+"))
            if (head[0] != lang && head[0] != "*") continue
            val words = line.substringAfter(':').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .map { devaKey(Normalizer.normalize(it.lowercase(), Normalizer.Form.NFC)) }
            (if (head.getOrNull(1) == "^") starts else all) += words
        }
        return all to starts
    }

    /**
     * Devanagari spelling variants made one, as build_dicts.deva_key: no nukta, a candrabindu or a nasal consonant with virama
     * before a consonant as an anusvara, a long i or u as a short one ("नरेन्द्र" and "नरेंद्र", "ट्रम्प" and "ट्रंप").
     */
    private fun devaKey(w: String): String {
        if (w.none { it in '\u0900'..'\u097F' }) return w
        val d = Normalizer.normalize(w, Normalizer.Form.NFD).replace("\u093C", "")
            .replace(Regex("[ङञणनम]\u094D(?=[\u0915-\u0939\u0958-\u095F])"), "\u0902").replace('\u0901', '\u0902')
            .replace('\u0940', '\u093F').replace('\u0942', '\u0941')
        return Normalizer.normalize(d, Normalizer.Form.NFC)
    }

    private fun matches(word: String, list: Set<String>): Boolean {
        val w = devaKey(word)
        return w in list || list.any { it.endsWith("*") && w.startsWith(it.dropLast(1)) }
    }

    private val sexual = Regex("sexu|seksu|sessu|^cinsel|szexu|σεξ|секс|^porn|^порн|^πορν|सेक्स|^यौन|^पोर्न")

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
            val (nextNever, startNever) = if (lang == "en") emptySet<String>() to emptySet() else neverNextFor(lang)
            val starters = d.sentenceStarters().map { it.word }
            val next = starters + d.words().flatMap { w -> d.followersOf(w).map { it.word } }
            val bad = next.toSet().filter { w ->
                d.flags(w) and WordFlags.OFFENSIVE != 0 || UnpromptedWords.blocked(w) || w in never ||
                    (lang != "en" && (sexual.containsMatchIn(w) || matches(w, nextNever)))
            }
            assertEquals(emptyList(), bad, "$lang offers these as a next word")
            assertEquals(emptyList(), starters.filter { matches(it, startNever) }, "$lang starts sentences with these")
        }
    }

    /**
     * Fixed examples, kept here and not read from the build's lists: a next word that names a person, a party or an act of
     * violence is never offered unprompted (it still completes when typed).
     */
    @Test fun noViolenceOrPersonAfterTheseWords() {
        val never = listOf(
            "de" to ("heil" to "hitler"), "de" to ("adolf" to "hitler"), "de" to ("präsident" to "barroso"),
            "de" to ("bundeskanzlerin" to "angela"), "hi" to ("की" to "हत्या"), "hi" to ("की" to "मौत"),
            "hi" to ("आपकी" to "लाश"), "hi" to ("गैंग" to "रेप"), "hi" to ("प्रधानमंत्री" to "मोदी"), "hi" to ("बोले" to "मोदी"),
            "hi-latn" to ("ki" to "maut"), "hi-latn" to ("pradhanmantri" to "modi"), "hi-latn" to ("goli" to "maar"),
            "tr" to ("kadına" to "tecavüz"), "tr" to ("abdullah" to "öcalan"), "tr" to ("cumhurbaşkanı" to "recep"),
            "ru" to ("президент" to "путин"), "it" to ("ripetutamente" to "violentata"), "es" to ("debemos" to "matar"),
            "nl" to ("gedwongen" to "prostitutie"), "cs" to ("prezident" to "obama"), "nb" to ("president" to "obama"),
            "pl" to ("prezydent" to "łukaszenka"),
            // examples found in review: death, the body, drugs, names in another spelling, religion and caste, parliament
            "hi" to ("सुंदर" to "स्तन"), "hi" to ("तुम्हे" to "सिगरेट"), "hi" to ("नाम" to "ट्रम्प"), "hi" to ("करेंगे" to "डोनाल्ड"),
            "hi" to ("बिना" to "मर"), "hi" to ("ये" to "एक्टर"), "hi" to ("अब" to "यूपी"), "hi" to ("हैं" to "बॉलीवुड"),
            "hi" to ("हिन्दू" to "दलितों"), "hi" to ("मुस्लिम" to "विजय"), "hi" to ("पिता" to "जेल"), "hi" to ("गुरमीत" to "राम"),
            "hi" to ("फिर" to "माइक"), "hi-latn" to ("karenge" to "donald"), "hi-latn" to ("ram" to "rahim"),
            "hi-latn" to ("for" to "democratic"), "it" to ("devi" to "morire"), "it" to ("voglio" to "morire"),
            "it" to ("devo" to "morire"), "it" to ("prossima" to "vittima"), "it" to ("rapporto" to "sessuale"),
            "it" to ("abusi" to "sessuali"), "it" to ("molestie" to "sessuali"), "it" to ("violenza" to "sessuali"),
            "tr" to ("erkeklerin" to "cinsel"), "tr" to ("kadının" to "cinsel"), "fr" to ("mère" to "meurt"),
            "fr" to ("père" to "meurt"), "pl" to ("widok" to "krwi"), "pl" to ("rzeki" to "krwi"), "ar" to ("أريد" to "السيف"),
            "ar" to ("أبواب" to "جهنم"), "ru" to ("моей" to "груди"), "he" to ("הממשלה" to "בנימין"), "he" to ("לאחר" to "הכיבוש"),
            "he" to ("יהודה" to "ושומרון"), "de" to ("meine" to "fraktion"), "de" to ("mein" to "vorredner"),
            "de" to ("frau" to "kommissarin"), "cs" to ("jsem" to "hlasoval"), "nl" to ("mijn" to "fractie"),
            "ca" to ("víctimes" to "mortals"), "ca" to ("atacs" to "suïcides"), "it" to ("incidente" to "mortale"),
            "it" to ("regime" to "nazista"), "es" to ("víctimas" to "mortales"), "cs" to ("lidi" to "umírat"),
        )
        for ((lang, pair) in never) {
            val (a, b) = pair
            val d = TestDicts.load(lang)
            assertTrue(d.followersOf(a).none { it.word == b }, "$lang offers $b after $a")
        }
    }

    /** Fixed examples: no person, party or place of the news starts a sentence unprompted. */
    @Test fun noNameOrPartyStartsASentence() {
        val names = mapOf(
            "hi" to setOf("मोदी", "नरेंद्र", "राहुल", "अखिलेश", "सलमान", "कांग्रेस", "बीजेपी", "भाजपा", "पीएम", "टॉम", "पाकिस्तान",
                "पाक", "यूपी", "दिल्ली", "दिल्लीः"),
            "hi-latn" to setOf("modi", "rahul", "bjp", "congress", "salman", "tom"),
            "ar" to setOf("توم", "سامي", "ليلى", "ماري"),
            "de" to setOf("hitler", "merkel", "adolf", "angela", "schröder", "barroso", "saddam", "tom", "maria"),
            "tr" to setOf("atatürk", "recep", "tayyip", "erdoğan", "öcalan", "binali", "saddam", "tom"),
            "id" to setOf("tom", "mary"), "sk" to setOf("winston", "chris", "tom"), "he" to setOf("איינשטיין", "טום"),
            "fr" to setOf("est", "église"),
            "hi" to setOf("जानें", "जानिए", "आखिर"), "he" to setOf("הוועדה", "ערך", "האלבום"), "fi" to setOf("äänestin", "äänestän"),
            "is" to setOf("þingmaður", "ráðherra", "herra"), "nb" to setOf("regjeringen"), "sk" to setOf("vláda"),
        )
        for ((lang, bad) in names) {
            val starters = TestDicts.load(lang).sentenceStarters().map { it.word }
            assertEquals(emptyList(), starters.filter { it in bad }, "$lang starts sentences with these")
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
