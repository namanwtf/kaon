package io.github.namanwtf.kaon.prediction.translit

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The "Latin letters" layouts of the Indian languages after Hindi: their rules ([IndicRules], `assets/translit/<lang>.rules`),
 * their tables (`assets/translit/<lang>.tsv`, `tools/dicts/build_translit_indic.py`) and the two together ([Transliterator]),
 * measured on held-out sentences that native speakers romanised (Dakshina's test split, never used to build a table).
 */
class IndicTransliterationTest {

    private val assets: File = listOf("../app/src/main/assets/translit", "app/src/main/assets/translit").map(::File)
        .firstOrNull { it.isDirectory } ?: error("assets/translit not found from ${File(".").absolutePath}")

    private val resources: File = listOf("src/test/resources/translit", "prediction/src/test/resources/translit").map(::File)
        .first { it.isDirectory }

    private val langs = listOf("bn", "mr", "ta", "te", "gu", "kn", "ml", "pa")

    /** The first code point of each language's Unicode block. */
    private val blocks = mapOf("bn" to 0x980, "mr" to 0x900, "ta" to 0xB80, "te" to 0xC00, "gu" to 0xA80, "kn" to 0xC80, "ml" to 0xD00, "pa" to 0xA00)

    private val tables = HashMap<String, TranslitTable>()
    private fun table(lang: String) = tables.getOrPut(lang) { TranslitTable.parse(File(assets, "$lang.tsv").readBytes()) }
    private fun rules(lang: String) = IndicRules.parse(File(assets, "$lang.rules").readText())
    private fun translit(lang: String) = Transliterator(table(lang), rules(lang)::transliterate)

    // ---- the rules engine is Hindi's ----

    /** Hindi's rules written as a rules file give exactly what [LatinToDevanagari] gives: the engine is the same. */
    @Test
    fun theEngineWritesHindiExactlyAsHindisOwnRulesDo() {
        val hindi = IndicRules.parse(File(resources, "hi.rules").readText())
        val spellings = File(assets, "hi.tsv").readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.substringBefore('\t') }
        assertTrue(spellings.size > 40_000)
        val extra = listOf("kya", "pata", "hain", "mein", "logon", "hoon", "namaste", "kaon", "bhi", "aae", "x", "Kya", "a", "i", "ai", "kshatriya", "don't", "", "abc1")
        for (s in spellings + extra) assertEquals(LatinToDevanagari.transliterate(s), hindi.transliterate(s), s)
    }

    @Test
    fun aDamagedRulesFileIsRefused() {
        assertFailsWith<IllegalArgumentException> { IndicRules.parse("c k क\nv a अ -\n") } // no virama
        assertFailsWith<IllegalArgumentException> { IndicRules.parse("virama ्\nc K क\nv a अ -\n") } // capital Latin
        assertFailsWith<IllegalArgumentException> { IndicRules.parse("virama ्\nwhat is this\n") }
    }

    // ---- the rules of each language ----

    @Test
    fun theRulesWriteEachScript() {
        val cases = mapOf(
            "bn" to listOf("ami" to "আমি", "kemon" to "কেমন", "valo" to "ভাল", "kheye" to "খেয়ে", "tumi" to "তুমি",
                // y: য at the start, the য-phala after a consonant, য় after a vowel
                "kya" to "ক্যা", "byokti" to "ব্যক্তি", "jaoya" to "জাওয়া", "yatra" to "যাত্রা"),
            "mr" to listOf("mi" to "मी", "kaay" to "काय", "zaalaa" to "झाला", "naahi" to "नाही", "kasa" to "कसा"),
            "ta" to listOf("naan" to "நான்", "enna" to "என்ன", "konjam" to "கொஞ்சம்", "avan" to "அவன்", "thamizh" to "தமிழ்"),
            "te" to listOf("manam" to "మనం", "ela" to "ఎలా", "cheppu" to "చెప్పు", "illu" to "ఇల్లు"),
            "gu" to listOf("kem" to "કેમ", "majaama" to "મજામા", "tame" to "તમે", "aavo" to "આવો"),
            "kn" to listOf("illa" to "ಇಲ್ಲ", "banni" to "ಬನ್ನಿ", "namaskaara" to "ನಮಸ್ಕಾರ", "oota" to "ಊಟ"),
            "ml" to listOf("illa" to "ഇല്ല", "maram" to "മരം", "vazhi" to "വഴി", "kutti" to "കുട്ടി"),
            "pa" to listOf("ghar" to "ਘਰ", "tusi" to "ਤੁਸੀ", "kitaab" to "ਕਿਤਾਬ", "kara" to "ਕਰਾ"),
        )
        val wrong = ArrayList<String>()
        for ((lang, pairs) in cases) {
            val r = rules(lang)
            for ((latin, native) in pairs) r.transliterate(latin).first().let { if (it != native) wrong += "$lang $latin -> $it (not $native)" }
            assertEquals(emptyList(), r.transliterate("don't"), lang)
            assertEquals(emptyList(), r.transliterate(""), lang)
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun everyRuleWritesOnlyItsScript() {
        for (lang in langs) {
            val base = blocks.getValue(lang)
            val r = rules(lang)
            for (w in listOf("a", "aa", "kshatriya", "xyz", "qwertyuiopasdfghjklzxcvbnm", "nnn", "chhota", "zhong")) {
                for (out in r.transliterate(w)) assertTrue(out.all { it.code in base until base + 0x80 }, "$lang $w -> $out")
            }
        }
    }

    // ---- the tables ----

    @Test
    fun everyTableIsReadInItsOwnScript() {
        for (lang in langs) {
            val t = table(lang)
            assertEquals(blocks.getValue(lang), t.base, lang)
            assertTrue(t.size > 30_000, "$lang: ${t.size} spellings")
            assertTrue(t.wordCount > 15_000, "$lang: ${t.wordCount} words")
        }
        // a table with words of two scripts is refused
        assertFailsWith<IllegalArgumentException> { TranslitTable.parse("ami\tআমি 200\nhai\tहै 200\n".toByteArray()) }
    }

    @Test
    fun theCommonSpellingWins() {
        val cases = mapOf(
            "bn" to listOf("aami" to "আমি", "dekhi" to "দেখি", "achi" to "আছি", "tumi" to "তুমি", "ki" to "কি"),
            "mr" to listOf("ahe" to "आहे", "mi" to "मी", "ani" to "आणि", "kay" to "काय"),
            "ta" to listOf("naan" to "நான்", "enna" to "என்ன", "illa" to "இல்ல", "oru" to "ஒரு"),
            "te" to listOf("nenu" to "నేను", "meeru" to "మీరు", "oka" to "ఒక", "ledu" to "లేదు"),
            "gu" to listOf("che" to "છે", "ane" to "અને", "kem" to "કેમ", "tame" to "તમે"),
            "kn" to listOf("naanu" to "ನಾನು", "illa" to "ಇಲ್ಲ", "mattu" to "ಮತ್ತು", "ondu" to "ಒಂದು"),
            "ml" to listOf("njan" to "ഞാൻ", "ente" to "എന്റെ", "alla" to "അല്ല", "oru" to "ഒരു"),
            "pa" to listOf("hai" to "ਹੈ", "nahi" to "ਨਹੀਂ", "ate" to "ਅਤੇ", "vich" to "ਵਿੱਚ"),
        )
        for ((lang, pairs) in cases) {
            val t = translit(lang)
            for ((latin, native) in pairs) {
                val r = t.choices(latin, 3)
                assertEquals(native, r.best, "$lang $latin: ${r.ranked}")
                assertTrue(r.bestFromTable, "$lang $latin")
            }
        }
    }

    @Test
    fun aWordTheTableDoesNotHaveIsWrittenByTheRules() {
        for (lang in langs) {
            val r = translit(lang).choices("kaonx", 3)
            assertEquals(rules(lang).transliterate("kaonx").first(), r.best, lang)
            assertTrue(!r.bestFromTable, lang)
        }
    }

    @Test
    fun longerWordsAreOfferedButASpaceWritesWhatWasTyped() {
        val r = translit("ta").choices("vanak", 4)
        assertTrue(r.ranked.any { it.startsWith("வணக்க") }, "${r.ranked}")
        assertTrue(r.best != null && !r.best!!.startsWith("வணக்கம்") || table("ta").contains("vanak"), "${r.best}")
    }

    /**
     * Held-out sentences (Dakshina's romanised test split; prediction/src/test/resources/translit/<lang>_heldout.tsv): every Latin
     * word typed alone, the space's word compared with what the native speaker's sentence has. These are Wikipedia sentences, not
     * chat: names, numbers written out and rare words are many, so the numbers are lower than on everyday text.
     */
    @Test
    fun heldOutSentences() {
        val report = StringBuilder()
        for (lang in langs) {
            val t = translit(lang)
            var words = 0
            var top1 = 0
            var top3 = 0
            var inTable = 0
            File(resources, "${lang}_heldout.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
                val (native, latin) = line.split('\t')
                for ((n, l) in native.split(' ').zip(latin.split(' '))) {
                    val r = t.choices(l, 3)
                    words++
                    if (r.bestFromTable) inTable++
                    if (r.best == n) top1++
                    if (n in r.ranked) top3++
                }
            }
            val p1 = 100.0 * top1 / words
            val p3 = 100.0 * top3 / words
            report.append("translit %s: %d words, space writes the right word %.1f %%, in the first three %.1f %%, spelling in the table %.1f %%\n"
                .format(lang, words, p1, p3, 100.0 * inTable / words))
            assertTrue(p1 >= 35.0, "$lang top-1 $p1")
            assertTrue(p3 >= 50.0, "$lang top-3 $p3")
        }
        print(report)
    }

    @Test
    fun lookupsAreFast() {
        val t = translit("ta")
        val words = listOf("naan", "enna", "vanakkam", "konjam", "illa", "k", "a", "thamizh")
        repeat(200) { for (w in words) t.choices(w, 3) }
        val t0 = System.nanoTime()
        repeat(500) { for (w in words) t.choices(w, 3) }
        val perWord = (System.nanoTime() - t0) / 1e3 / (500 * words.size)
        println("translit ta: %.1f us per word".format(perWord))
        assertTrue(perWord < 2000, "too slow: $perWord us")
    }
}
