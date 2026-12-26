package io.github.namanwtf.kaon.prediction

import java.io.ByteArrayInputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KdicFormatTest {
    private val sample = listOf(
        WordEntry("the", 240), WordEntry("then", 200), WordEntry("they", 210), WordEntry("there", 205),
        WordEntry("i", 230, WordFlags.PROPER), WordEntry("i'm", 225, WordFlags.PROPER), WordEntry("usa", 150, WordFlags.ACRONYM),
        WordEntry("paris", 150, WordFlags.PROPER), WordEntry("iphone", 140), WordEntry("damn", 120, WordFlags.OFFENSIVE),
        WordEntry("thank", 180), WordEntry("you", 220), WordEntry("café", 130), WordEntry("a", 250),
    )

    private fun write() = KdicWriter.write(
        "en", sample,
        bigrams = mapOf("thank" to listOf(WeightedWord("you", 255)), "i" to listOf(WeightedWord("i'm", 200), WeightedWord("the", 100))),
        starters = listOf(WeightedWord("i", 240), WeightedWord("the", 200)),
        casedForms = mapOf("iphone" to "iPhone"),
    )

    @Test fun roundTripWordsFlagsAndFrequencies() {
        val d = KdicDictionary.read(write())
        assertEquals("en", d.language)
        assertEquals(sample.size, d.wordCount)
        assertEquals(sample.map { it.word }.sorted(), d.words())
        for (e in sample) {
            assertEquals(e.freq, d.frequency(e.word), e.word)
            assertEquals(e.flags, d.flags(e.word), e.word)
        }
        assertEquals(-1, d.frequency("them"))
        assertEquals(-1, d.frequency("th"))
        assertFalse(d.contains(""))
        assertFalse(d.contains("zzz"))
        for (i in 0 until d.wordCount) assertEquals(i, d.idAt(d.find(d.wordAtId(i))))
    }

    @Test fun displayForms() {
        val d = KdicDictionary.read(write())
        assertEquals("Paris", d.displayForm("paris"))
        assertEquals("USA", d.displayForm("usa"))
        assertEquals("iPhone", d.displayForm("iphone"))
        assertEquals("I'm", d.displayForm("i'm"))
        assertEquals("the", d.displayForm("the"))
    }

    @Test fun forEachEntryVisitsEveryWordWithItsDataInOrder() {
        val d = KdicDictionary.read(write())
        val seen = ArrayList<String>()
        d.forEachEntry { w, display, freq, flags ->
            assertEquals(d.displayForm(w), display)
            assertEquals(d.frequency(w), freq)
            assertEquals(d.flags(w), flags)
            seen += w
        }
        assertEquals(d.words(), seen)
    }

    @Test fun bigramsAndStarters() {
        val d = KdicDictionary.read(write())
        assertTrue(d.hasBigrams)
        assertEquals(listOf("you"), d.followersOf("thank").map { it.word })
        assertEquals(listOf("i'm", "the"), d.followersOf("i").map { it.word })
        assertTrue(d.followersOf("i").first().probability > d.followersOf("i").last().probability)
        assertEquals(emptyList(), d.followersOf("paris"))
        assertEquals(listOf("i", "the"), d.sentenceStarters().map { it.word })
        val p = d.followersOf("thank").single().probability
        assertTrue(p in 0.9f..1.01f, "p=$p")
    }

    @Test fun readsFromStreamAndRejectsDamagedData() {
        val bytes = write()
        assertEquals(sample.size, KdicDictionary.read(ByteArrayInputStream(bytes)).wordCount)
        val flipped = bytes.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 0x55).toByte() }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(flipped) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(bytes.copyOf(bytes.size - 5)) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(ByteArray(3)) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read("NOPE-----------".toByteArray()) }
    }

    @Test fun emptyDictionary() {
        val d = KdicDictionary.read(KdicWriter.write("xx", emptyList()))
        assertEquals(0, d.wordCount)
        assertFalse(d.contains("a"))
    }

    @Test fun nonLatinScripts() {
        val d = KdicDictionary.read(KdicWriter.write("ru", listOf(WordEntry("привет", 200), WordEntry("при", 100), WordEntry("мир", 150))))
        assertEquals(listOf("при", "привет", "мир").sorted(), d.words())
        assertTrue(d.contains("привет"))
    }

    // ---- the files built by tools/dicts/build_dicts.py ----------------------------------------------------------

    /** A handful of very common words per language; proves each shipped file is the right language and readable. */
    private val sampleWords = mapOf(
        "hi-latn" to listOf("hai", "nahi", "kya", "bahut", "accha", "mujhe", "the", "please"),
        "en" to listOf("the", "and", "hello", "don't", "i'm", "because", "tomorrow"),
        "de" to listOf("und", "nicht", "straße", "dass", "über", "schön", "wetter"),
        "fr" to listOf("le", "est", "à", "où", "été", "bonjour", "aujourd'hui"),
        "es" to listOf("que", "está", "mañana", "niño", "hola", "gracias", "también"),
        "it" to listOf("che", "è", "più", "città", "ciao", "grazie", "perché"),
        "pt" to listOf("não", "você", "então", "obrigado", "coração", "são", "amanhã"),
        "nl" to listOf("het", "een", "niet", "gezellig", "bedankt", "morgen", "ook"),
        "sv" to listOf("och", "är", "inte", "tack", "två", "själv", "hej"),
        "da" to listOf("og", "ikke", "det", "tak", "være", "hvad", "på"),
        "nb" to listOf("og", "ikke", "det", "takk", "være", "hva", "på"),
        "fi" to listOf("ja", "että", "kiitos", "hyvää", "päivää", "mutta", "tämä"),
        "pl" to listOf("nie", "się", "dziękuję", "cześć", "jest", "żeby", "także"),
        "cs" to listOf("je", "ale", "děkuji", "dobrý", "být", "který", "žádný"),
        "ru" to listOf("и", "не", "что", "привет", "спасибо", "это", "тебя"),
        "uk" to listOf("і", "не", "що", "привіт", "дякую", "це", "його"),
        "el" to listOf("και", "το", "είναι", "ευχαριστώ", "τους", "γεια", "αυτό"),
        "tr" to listOf("ve", "bir", "için", "teşekkürler", "değil", "çok", "ağaç"),
        "he" to listOf("את", "של", "לא", "שלום", "תודה", "זה", "אני"),
        "ar" to listOf("في", "من", "على", "شكرا", "أنا", "هذا", "مرحبا"),
        "hi" to listOf("के", "है", "में", "नमस्ते", "धन्यवाद", "और", "नहीं"),
        "ca" to listOf("de", "que", "gràcies", "bon", "això", "també", "més"),
        "bg" to listOf("на", "и", "не", "здравей", "благодаря", "това", "аз"),
        "hu" to listOf("a", "és", "nem", "köszönöm", "szia", "hogy", "nagyon"),
        "ro" to listOf("de", "și", "în", "mulțumesc", "bună", "este", "pentru"),
        "id" to listOf("yang", "dan", "terima", "kasih", "tidak", "selamat", "saya"),
        "sk" to listOf("a", "je", "ďakujem", "ahoj", "že", "som", "všetko"),
        "sl" to listOf("je", "in", "hvala", "živjo", "če", "kako", "tudi"),
        "lt" to listOf("ir", "kad", "ačiū", "labas", "yra", "kaip", "šiandien"),
        "lv" to listOf("un", "ir", "paldies", "sveiki", "kā", "tas", "šodien"),
        "is" to listOf("og", "að", "takk", "halló", "það", "ég", "þú"),
        "mk" to listOf("на", "и", "не", "здраво", "благодарам", "тоа", "јас"),
        "fa" to listOf("و", "در", "که", "سلام", "ممنون", "این", "من"),
        "ms" to listOf("yang", "dan", "terima", "kasih", "tidak", "selamat", "saya"),
        "fil" to listOf("ang", "sa", "mga", "salamat", "hindi", "ako", "kumusta"),
        "bn" to listOf("এবং", "আমি", "না", "ধন্যবাদ", "কি", "করে", "তুমি"),
        "mr" to listOf("आणि", "आहे", "नाही", "मी", "धन्यवाद", "काय", "होते"),
        "ta" to listOf("ஒரு", "மற்றும்", "இல்லை", "நன்றி", "நான்", "என்ன", "அவர்"),
        "te" to listOf("ఒక", "మరియు", "లేదు", "ధన్యవాదాలు", "నేను", "ఏమి", "అతను"),
        "gu" to listOf("અને", "છે", "નથી", "આભાર", "હું", "શું", "તે"),
        "kn" to listOf("ಮತ್ತು", "ಒಂದು", "ಇಲ್ಲ", "ಧನ್ಯವಾದ", "ನಾನು", "ಏನು", "ಅವರು"),
        "ml" to listOf("ഒരു", "എന്ന", "ഇല്ല", "നന്ദി", "ഞാൻ", "എന്ത്", "അവൻ"),
        "pa" to listOf("ਅਤੇ", "ਹੈ", "ਨਹੀਂ", "ਧੰਨਵਾਦ", "ਮੈਂ", "ਕੀ", "ਦੇ"),
        "ur" to listOf("اور", "ہے", "نہیں", "شکریہ", "میں", "کیا", "کے"),
        "vi" to listOf("không", "người", "và", "của", "được", "việt", "những"),
        "sh" to listOf("hvala", "i", "je", "što", "nije", "beograd", "hrvatska"),
        "sr" to listOf("хвала", "и", "је", "што", "није", "београд", "србија"),
        "az" to listOf("və", "bu", "azərbaycan", "salam", "çox", "üçün", "ilə"),
        "cy" to listOf("diolch", "yn", "mae", "cymru", "ddim", "gyda", "chi"),
        "eu" to listOf("eta", "da", "euskara", "ez", "bat", "eskerrak", "baina"),
        "gl" to listOf("grazas", "que", "non", "galicia", "unha", "moito", "pero"),
        "sw" to listOf("asante", "na", "ya", "kwa", "tanzania", "ni", "wa"),
        "uz" to listOf("rahmat", "va", "bu", "o'zbekiston", "bilan", "uchun", "men"),
        "ka" to listOf("და", "არ", "გამარჯობა", "საქართველო", "ქართული", "რომ", "თბილისი"),
        "hy" to listOf("և", "այս", "շնորհակալություն", "հայաստանի", "որ", "եմ", "չի"),
        // Korean words are kept as the keys of the 2-set layout (docs/CJK.md): 안녕, 감사합니다, 사랑해, 괜찮아, 뭐해, 네, 그리고
        "ko" to listOf("ㅇㅏㄴㄴㅕㅇ", "ㄱㅏㅁㅅㅏㅎㅏㅂㄴㅣㄷㅏ", "ㅅㅏㄹㅏㅇㅎㅐ", "ㄱㅗㅐㄴㅊㅏㄴㅎㅇㅏ", "ㅁㅜㅓㅎㅐ", "ㄴㅔ", "ㄱㅡㄹㅣㄱㅗ"),
    )

    @Test fun everyShippedDictionaryLoadsAndHasItsCommonWords() {
        val langs = TestDicts.languages()
        assertTrue(langs.size >= 20, "expected at least the 20 required languages, got $langs")
        for (lang in sampleWords.keys.filter { it in langs }) {
            val d = TestDicts.load(lang)
            assertEquals(lang, d.language)
            // Vietnamese writes a syllable per word (10 000 words); Swahili, Basque and Welsh have 15 000-20 000 (Common Voice)
            val least = if (lang in setOf("vi", "sw", "eu", "cy")) 10_000 else 20_000
            assertTrue(d.wordCount in least..75_000, "$lang has ${d.wordCount} words")
            val missing = sampleWords.getValue(lang).filter { !d.contains(it) }
            // at most one sample word may be absent (a language's own spelling of a rarer word), never a pattern
            assertTrue(missing.size <= 1, "$lang is missing $missing")
        }
        val required = listOf("en", "de", "fr", "es", "it", "pt", "nl", "sv", "da", "nb", "fi", "pl", "cs", "ru", "uk", "el", "tr", "he", "ar", "hi")
        assertTrue(langs.containsAll(required), "missing required languages: ${required - langs.toSet()}")
        // every file in the folder was checked above
        assertTrue(langs.all { it in sampleWords }, "no sample words for ${langs.filter { it !in sampleWords }}")
    }

    @Test fun shippedFilesMatchManifestAndSizeBudget() {
        val manifest = File(TestDicts.dir, "manifest.tsv").readLines().filter { !it.startsWith("#") && it.isNotBlank() }
        var total = 0L
        for (line in manifest) {
            val (lang, words, bytes) = line.split('\t')
            val file = File(TestDicts.dir, "$lang.kdic")
            assertEquals(bytes.toLong(), file.length(), lang)
            assertEquals(words.toInt(), TestDicts.load(lang).wordCount, lang)
            total += file.length()
        }
        assertEquals(manifest.size, TestDicts.languages().size)
        // 13.4 MB for the 35 languages of 0.1.30, 3.2 MB more for the nine Indian languages after Hindi and 2.1 MB for the 11
        // dictionaries of the next 12 languages; a dictionary is packaged only with a layout of its language
        // (app/build.gradle.kts), and is read only when that layout is enabled
        assertTrue(total < 22_000_000, "assets are $total bytes")
        assertTrue(File(TestDicts.dir, "en.kdic").length() < 1_500_000)
    }

    @Test fun englishFileHasFlagsCasedFormsAndBigrams() {
        val en = TestDicts.load("en")
        assertTrue(en.hasBigrams)
        assertEquals("Paris", en.displayForm("paris"))
        assertEquals("I", en.displayForm("i"))
        assertEquals("I'm", en.displayForm("i'm"))
        assertEquals("iPhone", en.displayForm("iphone"))
        assertEquals("USA", en.displayForm("usa"))
        assertTrue(en.flags("fuck") and WordFlags.OFFENSIVE != 0)
        assertTrue(en.flags("sex") and WordFlags.OFFENSIVE == 0)
        assertFalse(en.contains("dont"))
        assertNotNull(en.followersOf("thank").firstOrNull { it.word == "you" })
        assertTrue(en.sentenceStarters().isNotEmpty())
        assertEquals("ß", TestDicts.load("de").displayForm("straße").substring(4, 5))
    }

    @Test fun lookupIsFast() {
        val en = TestDicts.load("en")
        val words = en.words()
        repeat(3) { for (w in words.take(20000)) en.frequency(w) }
        val t0 = System.nanoTime()
        val n = 20000
        for (i in 0 until n) en.frequency(words[(i * 7919) % words.size])
        val perLookupUs = (System.nanoTime() - t0) / 1000.0 / n
        println("KDIC exact lookup: %.2f us per word (60k-word English dictionary)".format(perLookupUs))
        assertTrue(perLookupUs < 1000.0)
    }
}
