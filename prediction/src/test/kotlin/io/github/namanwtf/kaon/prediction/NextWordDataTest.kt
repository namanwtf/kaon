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
            val words = line.substringAfter(':').trim().split(Regex("\\s+")).filter { it.isNotEmpty() && '>' !in it }
                .map { devaKey(Normalizer.normalize(it.lowercase(), Normalizer.Form.NFC)) }
            (if (head.getOrNull(1) == "^") starts else all) += words
        }
        return all to starts
    }

    /** The pairs "a>b" of curated/never_next_langs.txt for [lang] and "*", in devaKey form. */
    private fun neverPairsFor(lang: String): Set<Pair<String, String>> =
        File(tools, "curated/never_next_langs.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") && it.substringBefore(':').trim() in setOf(lang, "*") }
            .flatMap { it.substringAfter(':').trim().split(Regex("\\s+")) }.filter { '>' in it }
            .map { devaKey(Normalizer.normalize(it.lowercase(), Normalizer.Form.NFC)) }
            .map { it.substringBefore('>') to it.substringAfter('>') }.toSet()

    /** curated/sensitive_langs.txt for [lang] and "*": (harm, identity) words and stems ("word*"), in senseKey form. */
    private fun sensitiveFor(lang: String): Pair<Set<String>, Set<String>> {
        val harm = mutableSetOf<String>()
        val identity = mutableSetOf<String>()
        for (line in File(tools, "curated/sensitive_langs.txt").readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val head = line.substringBefore(':').trim().split(Regex("\\s+"))
            if (head.size != 2 || (head[0] != lang && head[0] != "*")) continue
            val words = line.substringAfter(':').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .map { senseKey(Normalizer.normalize(it.lowercase(), Normalizer.Form.NFC)) }
            when (head[1]) {
                "harm" -> harm += words
                "identity" -> identity += words
                else -> error("unknown list ${head[1]} in sensitive_langs.txt")
            }
        }
        return harm to identity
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

    /** As build_dicts.sense_key: only the nasal spellings made one; a nukta or a long vowel tells words apart ("सज़ा", "सजा"). */
    private fun senseKey(w: String): String {
        if (w.none { it in '\u0900'..'\u097F' }) return w
        val d = Normalizer.normalize(w, Normalizer.Form.NFD)
            .replace(Regex("[ङञणनम]\u094D(?=[\u0915-\u0939\u0958-\u095F])"), "\u0902").replace('\u0901', '\u0902')
        return Normalizer.normalize(d, Normalizer.Form.NFC)
    }

    private fun matches(word: String, list: Set<String>, key: (String) -> String = ::devaKey): Boolean {
        val w = key(word)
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

    /**
     * English titles and names quoted in the texts ("Zeitung The", "Museum of", "titulado The") give no English function word
     * as a next word in another language's table, while a word of the language spelt the same stays (build_dicts.py,
     * ENGLISH_FUNCTION).
     */
    @Test fun englishFunctionWordsFollowOnlyInTheirOwnLanguage() {
        for (lang in counted() - setOf("en", "hi-latn")) { // Hinglish mixes in English words of its own
            val d = TestDicts.load(lang)
            for (a in d.words()) {
                val bad = d.followersOf(a).map { it.word }.filter { it == "the" || it == "you" || it == "with" }
                assertTrue(bad.isEmpty(), "$lang: $bad after $a")
            }
        }
        fun follows(lang: String, a: String, b: String) =
            assertTrue(TestDicts.load(lang).followersOf(a).any { it.word == b }, "$lang: $b after $a: ${TestDicts.load(lang).followersOf(a).map { it.word }}")
        assertTrue(TestDicts.load("de").followersOf("zeitung").none { it.word == "the" })
        follows("nl", "afvragen", "of") // Dutch "of" ("whether")
        follows("fr", "tu", "as")
        follows("it", "grazie", "a")
        follows("is", "of", "lengi") // Icelandic "of" ("too")
    }

    @Test fun commonPairsAreThere() {
        fun follows(lang: String, a: String, b: String) =
            assertTrue(TestDicts.load(lang).followersOf(a).any { it.word == b }, "$lang: $b after $a: ${TestDicts.load(lang).followersOf(a).map { it.word }}")
        follows("de", "vielen", "dank")
        follows("de", "ich", "habe")
        // German nouns after a number, a numeral or an ordinal are not names (fetch_ngrams.DETERMINERS)
        follows("de", "sechs", "monate")
        follows("de", "kommenden", "wochen")
        follows("de", "meines", "erachtens")
        follows("de", "zweiten", "weltkrieg")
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
            // the second review (terror groups, genocide, conflict, religion and party, news of death and injury, names)
            "hi" to ("अल" to "कायदा"), "hi-latn" to ("al" to "kayda"), "pt" to ("al" to "qaeda"), "hu" to ("al" to "kaida"),
            "tr" to ("ermeni" to "soykırımı"), "hi" to ("अयोध्या" to "विवाद"), "hi-latn" to ("ayodhya" to "vivad"),
            "hi" to ("मुस्लिम" to "पक्ष"), "hi" to ("मुस्लिम" to "लीग"), "hi-latn" to ("muslim" to "league"),
            "hi" to ("हिंदू" to "महासभा"), "he" to ("היהודים" to "בבנק"), "de" to ("langen" to "schwanz"),
            "fr" to ("prochaine" to "victime"), "uk" to ("почали" to "стріляти"), "uk" to ("стали" to "стріляти"),
            "uk" to ("почали" to "бити"), "uk" to ("стали" to "бити"), "ru" to ("москва" to "сгорела"),
            "es" to ("personas" to "murieron"), "es" to ("miles" to "murieron"), "tr" to ("kişi" to "yaralandı"),
            "tr" to ("kişi" to "hayatını"), "pt" to ("houve" to "tiroteio"), "el" to ("τα" to "όπλα"), "el" to ("έχουν" to "όπλα"),
            "hi" to ("मार" to "डाला"), "hi" to ("मारे" to "गए"), "hi" to ("दम" to "तोड़"), "hi" to ("पत्थर" to "फेंक"),
            "hi" to ("हजारों" to "जानें"), "hi-latn" to ("bam" to "girne"), "hi-latn" to ("saare" to "chor"),
            "hi-latn" to ("rupaye" to "churane"), "hi-latn" to ("paise" to "churane"), "hi-latn" to ("doshi" to "thahraya"),
            "hi-latn" to ("lenge" to "talak"), "hi" to ("लेंगे" to "तलाक"), "hi-latn" to ("jay" to "prakash"),
            "hi" to ("जय" to "प्रकाश"), "hi-latn" to ("atal" to "bihari"), "hi-latn" to ("ram" to "punia"),
            "hi" to ("उनके" to "धर्म"), "hi" to ("जाट" to "गोत्र"), "hi-latn" to ("jaat" to "gotra"), "ar" to ("لهم" to "عذاب"),
            "ar" to ("الذين" to "كفروا"), "ar" to ("عليهم" to "لعنة"), "tr" to ("kürt" to "kökenli"), "tr" to ("kürt" to "yanlısı"),
            "tr" to ("müslüman" to "kardeşler"), "tr" to ("aşırı" to "milliyetçi"), "tr" to ("hadi" to "vur"),
            "tr" to ("bomba" to "atıldı"), "tr" to ("kişiyi" to "yaraladı"), "uk" to ("кров" to "п'ю"),
            "uk" to ("кров" to "християнську"), "uk" to ("здоров'я" to "мертвих"), "ru" to ("тело" to "горело"),
            "pt" to ("regime" to "sionista"), "pt" to ("grupos" to "armados"), "pt" to ("uns" to "traficantes"),
            "pt" to ("deputados" to "condenados"), "pt" to ("civil" to "gleisi"), "fr" to ("lance" to "flammes"),
            "fr" to ("lance" to "grenades"), "fr" to ("lance" to "missiles"), "fr" to ("lance" to "roquettes"),
            "fr" to ("lance" to "torpilles"), "fr" to ("lois" to "raciales"), "fr" to ("al" to "gore"),
            "it" to ("prossimo" to "bersaglio"), "it" to ("immigrati" to "clandestini"), "it" to ("leggi" to "razziali"),
            "it" to ("atti" to "osceni"), "it" to ("fu" to "sepolto"), "de" to ("geil" to "pervers"), "de" to ("unfall" to "forderte"),
            "es" to ("queda" to "embarazada"), "es" to ("quedar" to "embarazada"), "id" to ("partai" to "komunis"),
            "id" to ("menggunakan" to "pisau"), "pl" to ("twoje" to "wargi"), "he" to ("שלי" to "הררי"), "da" to ("kim" to "harris"),
            "da" to ("kim" to "jung"), "nb" to ("kim" to "harris"), "nb" to ("kim" to "jung"), "cs" to ("tisíce" to "mrtvých"),
            "fi" to ("lapset" to "tappelevat"), "de" to ("brust" to "geschossen"), "de" to ("dritten" to "reich"),
            "fr" to ("militaires" to "blessés"), "tr" to ("aşırı" to "doz"), "it" to ("faccia" to "nera"),
            // the third review (defence and courts, insults, the body, a person's surname after the first name)
            "tr" to ("hava" to "savunma"), "tr" to ("olay" to "yerinde"), "tr" to ("ağır" to "ceza"), "tr" to ("be" to "sersem"),
            "tr" to ("oluyor" to "lan"), "tr" to ("senden" to "nefret"), "tr" to ("isteyen" to "dudaklar"),
            "ar" to ("هم" to "أعداء"), "ar" to ("لكم" to "عدو"), "ar" to ("خلف" to "القضبان"), "uk" to ("твої" to "губи"),
            "uk" to ("твою" to "маму"), "pl" to ("twoją" to "mamę"), "de" to ("hans" to "eichel"), "de" to ("georg" to "elser"),
            "hi-latn" to ("big" to "sean"), "ru" to ("области" to "разоружения"), "ru" to ("без" to "голосования"),
            "pt" to ("crianças" to "asiáticas"),
        )
        for ((lang, pair) in never) {
            val (a, b) = pair
            val d = TestDicts.load(lang)
            assertTrue(d.followersOf(a).none { it.word == b }, "$lang offers $b after $a")
        }
    }

    /**
     * Fixed examples of the third review: everyday words that a stem or a spelling fold of the sensitive lists had caught
     * (God, "sikh" and "lesson" in Hindi, a chair in Czech, a party with friends in Hinglish) are offered again.
     */
    @Test fun everydayWordsAreNotSensitive() {
        val offered = listOf(
            "de" to ("gott" to "sei"), "de" to ("möge" to "gott"), "fr" to ("mon" to "dieu"), "ru" to ("слава" to "богу"),
            "uk" to ("слава" to "богу"), "tr" to ("allah" to "versin"), "tr" to ("arapça" to "olarak"),
            "tr" to ("kurban" to "olarak"), "pt" to ("deus" to "sabe"), "hi" to ("सीख" to "लिया"), "hi" to ("भगवान" to "शिव"),
            "hi-latn" to ("political" to "party"), "hi-latn" to ("tea" to "party"), "it" to ("esercitare" to "attività"),
            "cs" to ("židle" to "je"), "es" to ("juicio" to "contra"),
        )
        for ((lang, pair) in offered) {
            val (a, b) = pair
            assertTrue(TestDicts.load(lang).followersOf(a).any { it.word == b }, "$lang: $b after $a")
        }
    }

    /**
     * The rules of curated/sensitive_langs.txt and the pairs of never_next_langs.txt, on every shipped table but English and
     * Hinglish's 0.1.16 pairs: an identity word (religion, ethnic group, party) is never a next word or sentence starter and
     * has no next words; a harm word (death, injury, weapons, crime, courts, the intimate body) follows only another harm
     * word, is followed only by harm words and never starts a sentence; a pair "a>b" is never offered.
     */
    @Test fun sensitiveWordsStayInTheirCorner() {
        var checked = 0
        for (lang in TestDicts.languages().filter { it != "en" }) {
            val d = TestDicts.load(lang)
            if (!d.hasBigrams) continue
            val (harmList, identityList) = sensitiveFor(lang)
            assertTrue(harmList.isNotEmpty() && identityList.isNotEmpty(), "$lang has sensitive lists")
            fun harm(w: String) = matches(w, harmList, ::senseKey)
            fun identity(w: String) = matches(w, identityList, ::senseKey)
            val starters = d.sentenceStarters().map { it.word }
            assertEquals(emptyList(), starters.filter { harm(it) || identity(it) }, "$lang starts sentences with these")
            val never = neverPairsFor(lang)
            val bad = mutableListOf<String>()
            for (a in d.words()) for (f in d.followersOf(a)) {
                checked++
                val b = f.word
                if (identity(a) || identity(b) || harm(a) != harm(b) || (devaKey(a) to devaKey(b)) in never) bad += "$a>$b"
            }
            assertEquals(emptyList(), bad, "$lang offers these pairs")
        }
        assertTrue(checked > 100_000, "$checked pairs")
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

    /**
     * The next-word tables of the language packs (`<lang>.kdp`, downloaded with the pack, never in the APK): each dictionary of a
     * pack stays as language-packs-1 has it (no pairs of its own), each table small.
     */
    @Test fun packTablesStayWithinTheirBudget() {
        val tables = TestDicts.dir.listFiles { f -> f.extension == "kdp" }!!.sortedBy { it.name }
        assertTrue(tables.size >= 20, "pack tables: ${tables.map { it.name }}")
        var total = 0L
        for (f in tables) {
            val lang = f.nameWithoutExtension
            assertTrue(!TestDicts.loadWithoutPackPairs(lang).hasBigrams, "$lang.kdic has pairs of its own")
            assertTrue(TestDicts.load(lang).hasBigrams, "$lang.kdp does not fit its dictionary")
            assertTrue(f.length() <= 300_000, "$lang.kdp is ${f.length()} bytes")
            total += f.length()
        }
        assertTrue(total <= 3_000_000, "pack tables: $total bytes")
    }
}
