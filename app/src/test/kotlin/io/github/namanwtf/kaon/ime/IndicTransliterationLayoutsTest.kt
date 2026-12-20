package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.TranslitSwipeWordSource
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Latin-letters layouts of Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam and Punjabi (`bn_translit_qwerty`...): what
 * "Hindi (Latin → देवनागरी)" does for Hindi (HindiTransliterationTest), each with its own table and rules and learning into its
 * own language; Hindi and every other layout are as they were.
 */
class IndicTransliterationLayoutsTest {
    private val repo = SwipeTestSupport.repo
    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val opened = ArrayList<String>()
    private val tables = TranslitTables(openRules = { File("src/main/assets/translit/$it.rules").takeIf { f -> f.isFile }?.inputStream() }) {
        synchronized(opened) { opened += it }
        File("src/main/assets/translit/$it.tsv").takeIf { f -> f.isFile }?.inputStream()
    }
    private val provider = TransliteratingSuggestionProvider(KdicSuggestionProvider(dictionaries, store), store, tables)

    @AfterTest
    fun tearDown() = provider.release()

    /** The language, its script's name and examples: a Latin word and the word a space writes for it. */
    private val cases = mapOf(
        "bn" to ("বাংলা" to listOf("aami" to "আমি", "tumi" to "তুমি", "ki" to "কি")),
        "mr" to ("देवनागरी" to listOf("ahe" to "आहे", "mi" to "मी", "ani" to "आणि")),
        "ta" to ("தமிழ்" to listOf("naan" to "நான்", "enna" to "என்ன", "oru" to "ஒரு")),
        "te" to ("తెలుగు" to listOf("nenu" to "నేను", "ledu" to "లేదు", "oka" to "ఒక")),
        "gu" to ("ગુજરાતી" to listOf("che" to "છે", "ane" to "અને", "tame" to "તમે")),
        "kn" to ("ಕನ್ನಡ" to listOf("naanu" to "ನಾನು", "illa" to "ಇಲ್ಲ", "mattu" to "ಮತ್ತು")),
        "ml" to ("മലയാളം" to listOf("njan" to "ഞാൻ", "alla" to "അല്ല", "oru" to "ഒരു")),
        "pa" to ("ਪੰਜਾਬੀ" to listOf("hai" to "ਹੈ", "ate" to "ਅਤੇ", "vich" to "ਵਿੱਚ")),
    )

    private fun id(lang: String) = "${lang}_translit_qwerty"

    private fun request(composing: String, lang: String, previous: List<String> = emptyList(), autoCorrect: Boolean = true) =
        SuggestionRequest(composing, previous, id(lang), repo.get(id(lang)).locale, 3, false, autoCorrect, learnCorrections = true)

    @Test
    fun eachLayoutIsQwertyNamedForItsLanguageAndScript() {
        fun letterRows(layoutId: String) = repo.get(layoutId).rows.map { r -> r.keys.filter { it.type == KeyType.LETTER }.joinToString("") { it.text } }
        val method = File("src/main/res/xml/method.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        for ((lang, c) in cases) {
            val l = repo.get(id(lang))
            assertEquals(letterRows("en_qwerty"), letterRows(l.id), lang)
            assertEquals("latin", l.script)
            assertTrue(l.name.endsWith("(Latin → ${c.first})"), l.name)
            assertEquals(lang, Transliteration.language(l.id))
            assertEquals(lang, KdicDictionaries.languageOf(l.id), "its words are the language's own, learned with its InScript layout")
            assertEquals(SpaceBarText.languageOf(l.name), l.name.substringBefore(" ("))
            assertEquals(1, Regex("KeyboardLayoutSet=${l.id}\"").findAll(method).count(), lang)
            assertTrue("<string name=\"subtype_${lang}_translit\">${l.name}</string>" in strings, lang)
            assertEquals(repo.get("${lang}_inscript").script, Transliteration.voiceScript(l.id, l.script), "voice typing writes the script")
        }
    }

    @Test
    fun theLatinWordComesFirstAndASpaceWritesTheWordInTheScript() {
        for ((lang, c) in cases) {
            provider.onInputStarted(id(lang), incognito = false)
            for ((latin, native) in c.second) {
                val r = provider.suggest(request(latin, lang))
                assertEquals(Candidate(latin, CandidateKind.TYPED), r[0], lang)
                assertEquals(native, r.single { it.autoCorrect }.text, "$lang $latin: $r")
            }
            // with no change on space allowed, the words are offered but none is written
            assertTrue(provider.suggest(request(c.second[0].first, lang, autoCorrect = false)).none { it.autoCorrect })
            // a word the table lacks comes from the language's rules, in its script
            val rules = provider.suggest(request("kaonx", lang)).single { it.autoCorrect }.text
            assertTrue(Transliteration.isNative(rules, lang), "$lang: $rules")
            // anything but letters is left alone
            assertEquals(listOf(Candidate("don't", CandidateKind.TYPED)), provider.suggest(request("don't", lang)))
        }
    }

    @Test
    fun onlyWordsInTheScriptAreLearnedAndIntoTheirOwnLanguage() {
        for ((lang, c) in cases) {
            val (latin, native) = c.second[0]
            provider.onInputStarted(id(lang), incognito = false)
            repeat(2) { provider.onWordCommitted("kaonword", null, id(lang)) }
            assertFalse(store.dictionaryNow(lang).isLearnedWord("kaonword"), lang)
            val made = provider.suggest(request("kaonx", lang)).single { it.autoCorrect }.text
            repeat(2) { provider.onWordCommitted(made, null, id(lang)) }
            assertTrue(store.dictionaryNow(lang).isLearnedWord(made), "$lang: $made")
            assertFalse(store.dictionaryNow("hi").isLearnedWord(made), lang)
            assertTrue(Transliteration.isNative(native, lang) && !Transliteration.isNative(latin, lang))
        }
        // a word of another script is not this language's
        assertFalse(Transliteration.isNative("আমি", "ta"))
        assertFalse(Transliteration.isNative("आमि", "bn"))
        assertTrue(Transliteration.isNative("मी", "mr") && Transliteration.isNative("मी", "hi"))
    }

    @Test
    fun whatIsLearnedGoesToTheLanguageOfTheCallbackEvenAfterAnotherLayoutStarted() {
        // Bengali offers আমি for "aami"; the user switches to Tamil before the backspace that takes it back arrives
        provider.onInputStarted(id("bn"), incognito = false)
        assertEquals("আমি", provider.suggest(request("aami", "bn")).single { it.autoCorrect }.text)
        provider.onInputStarted(id("ta"), incognito = false)
        provider.suggest(request("naan", "ta"))
        provider.onAutoCorrectRejected("aami", "আমি", id("bn"))
        assertTrue(store.dictionaryNow("bn").isReverted("aami", "আমি"), "remembered for Bengali")
        assertFalse(store.dictionaryNow("ta").isReverted("aami", "আমি"), "not for Tamil")
        assertFalse(store.dictionaryNow("hi").isReverted("aami", "আমি"))
        // and the other way: Tamil's offer, taken back with a tap on the Latin word, after Bengali started again
        assertEquals("நான்", provider.suggest(request("naan", "ta")).single { it.autoCorrect }.text)
        provider.onSuggestionPicked("naan", null, id("ta"))
        provider.onInputStarted(id("bn"), incognito = false)
        assertTrue(store.dictionaryNow("ta").isReverted("naan", "நான்"))
        assertFalse(store.dictionaryNow("bn").isReverted("naan", "நான்"))
        provider.onInputStarted(id("ta"), incognito = false)
        assertTrue(provider.suggest(request("naan", "ta")).none { it.autoCorrect }, "a space keeps naan Latin in Tamil")
        provider.onInputStarted(id("bn"), incognito = false)
        assertTrue(provider.suggest(request("aami", "bn")).none { it.autoCorrect }, "and aami in Bengali")
    }

    @Test
    fun oneTableIsKeptAtATimeAndAnotherLayoutFreesIt() {
        provider.onInputStarted(id("bn"), incognito = false)
        assertNotNull(tables.peek("bn"))
        provider.onInputStarted(id("ta"), incognito = false)
        assertEquals(null, tables.peek("bn"), "another language's layout: Bengali's table is freed")
        assertNotNull(tables.peek("ta"))
        provider.onInputStarted("en_qwerty", incognito = false)
        assertEquals(null, tables.peek("ta"))
        provider.onInputStarted(Transliteration.LAYOUT_ID, incognito = false)
        assertEquals(listOf("bn", "ta", "hi"), synchronized(opened) { opened.distinct() }, "each table read when its layout starts")
        assertNotNull(tables.peek("hi"))
        provider.release()
        assertEquals(null, tables.peek("hi"))
    }

    @Test
    fun aTableInAnotherScriptOrAMissingOneIsRefusedAndTheRulesStillWrite() {
        // the Bengali table handed over as Tamil's: refused (its words are not Tamil)
        val wrong = TranslitTables(openRules = { File("src/main/assets/translit/$it.rules").inputStream() }) { File("src/main/assets/translit/bn.tsv").inputStream() }
        wrong.use("ta")
        assertEquals(null, wrong.get("ta"))
        assertFalse(wrong.isAvailable("ta"))
        assertTrue(wrong.rules("ta")("naan").first().let { Transliteration.isNative(it, "ta") })
        // no rules file: no rules words (the table alone)
        val none = TranslitTables { null }
        assertEquals(emptyList(), none.rules("bn")("aami"))
        assertEquals(null, none.get("bn"))
    }

    @Test
    fun swipesAreTheLatinSpellingsOfTheLanguagesTable() {
        val source = TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries), tables)
        for (lang in cases.keys) {
            tables.use(lang)
            assertTrue(source.isAvailable(id(lang)), lang)
            val words = source.load(id(lang))
            assertTrue(words.size > 30_000 && words.all { (w, _) -> Transliteration.isLatinWord(w) }, lang)
            val swiped = provider.swipeWords(listOf(cases.getValue(lang).second[0].first), id(lang))
            assertEquals(cases.getValue(lang).second[0].second, swiped.first(), lang)
        }
        // the native-script layouts keep their dictionaries' words
        assertTrue(source.load("bn_inscript").first().first.let { Transliteration.isNative(it, "bn") })
    }
}
