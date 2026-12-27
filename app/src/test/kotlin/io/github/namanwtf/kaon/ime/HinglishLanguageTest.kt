package io.github.namanwtf.kaon.ime

import android.text.InputType
import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.ime.swipe.SwipeLayouts
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.swipe.WordFolding
import java.io.File
import java.io.InputStream
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hinglish (Hindi in English letters) is one more language: its layout, subtype, dictionary and learned words are its own, and
 * what the other languages do is unchanged.
 */
class HinglishLanguageTest {
    private val id = "hi_latn_qwerty"
    private val repo = SwipeTestSupport.repo

    private val scheduler = PredictionTestSupport.ManualScheduler()
    private val dir = PredictionTestSupport.tempDir()
    private val store = PredictionTestSupport.store(dir, scheduler)
    private val provider = PredictionTestSupport.provider(store, KdicDictionaries(PredictionTestSupport.source))

    @AfterTest
    fun tearDown() = provider.release()

    // ---- layout and registration ----

    @Test
    fun theLayoutIsAnEnglishLikeQwertyKeyboardNamedInPlainWords() {
        val l = repo.get(id)
        assertTrue(l.isLetterPage)
        assertEquals("Hinglish", l.name, "short: the space bar, Settings > Languages and the keyboard picker all show it")
        assertEquals("hi-Latn-IN", l.locale)
        assertEquals("latin", l.script)
        fun letterRows(layoutId: String) = repo.get(layoutId).rows.map { r -> r.keys.filter { it.type == KeyType.LETTER }.joinToString("") { it.text } }
        assertEquals(letterRows("en_qwerty"), letterRows(id), "the same letters on the same rows as English")
        assertEquals(repo.get("en_qwerty").rows.map { it.totalWeight }, l.rows.map { it.totalWeight }, "and the same key widths")
        assertTrue(l.keys.filter { it.type == KeyType.LETTER }.all { it.hasCase })
        assertEquals("1234567890", l.rows[0].keys.mapNotNull { it.hint }.joinToString(""))
        val period = l.keys.first { it.type == KeyType.PERIOD }
        assertTrue(period.popups.containsAll(listOf(",", "?", "!", "'", "\"")), "handy punctuation on a long press of the full stop")
        for (e in "abcdefghijklmnopqrstuvwxyz") assertTrue(l.keys.any { it.type == KeyType.LETTER && it.text == e.toString() }, "$e")
        for (t in listOf(KeyType.SHIFT, KeyType.DELETE, KeyType.ENTER, KeyType.SPACE, KeyType.LANGUAGE_SWITCH, KeyType.LAYER_SWITCH, KeyType.COMMA)) {
            assertTrue(l.keys.any { it.type == t }, "$t")
        }
    }

    @Test
    fun theLanguagePickerListsItAndStillListsTheDevanagariHindi() {
        val names = repo.languages().toMap()
        assertEquals("Hinglish", names[id])
        assertTrue(names.getValue("hi_inscript").startsWith("हिन्दी"))
        assertEquals(70, names.size, "33 languages and layouts of before, Hinglish, Hindi (Latin → देवनागरी), and after 0.1.30 nine Indian languages, eight of their Latin-letters layouts, 13 layouts of 12 more languages, Korean, Japanese and Chinese, the 12 kana keys and Traditional Chinese")
        assertEquals("Hindi (Latin → देवनागरी)", names["hi_translit_qwerty"])
    }

    @Test
    fun theSubtypeIsDeclaredAndTheOldHindiSubtypeIsUnchanged() {
        val method = File("src/main/res/xml/method.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        val sub = Regex("<subtype[^>]*KeyboardLayoutSet=$id\"[^>]*/>", RegexOption.DOT_MATCHES_ALL).find(method)?.value
        assertNotNull(sub)
        assertTrue("android:label=\"@string/subtype_hi_latn\"" in sub)
        assertTrue("android:languageTag=\"hi-Latn-IN\"" in sub)
        assertTrue("android:isAsciiCapable=\"true\"" in sub, "Latin letters: usable where an ASCII keyboard is required")
        assertTrue("<string name=\"subtype_hi_latn\">Hinglish</string>" in strings)
        assertTrue("<string name=\"subtype_hi\">हिन्दी (experimental)</string>" in strings)
        val old = Regex("<subtype[^>]*KeyboardLayoutSet=hi_inscript\"[^>]*/>", RegexOption.DOT_MATCHES_ALL).find(method)?.value
        assertNotNull(old)
        assertTrue("android:languageTag=\"hi-IN\"" in old && "@string/subtype_hi\"" in old)
        assertEquals(1, Regex("KeyboardLayoutSet=hi_inscript\"").findAll(method).count())
    }

    @Test
    fun dictionaryLanguageOfEveryExistingLayoutIsUnchanged() {
        val expected = mapOf(
            "en_qwerty" to "en", "en_dvorak" to "en", "de_qwertz" to "de", "de-CH_qwertz" to "de", "fr_azerty" to "fr", "es_qwerty" to "es",
            "hi_inscript" to "hi", "hi-IN" to "hi", "hi" to "hi", "he_standard" to "he", "iw-IL" to "he", "no" to "nb", "nn-NO" to "nb", "tl-PH" to "fil",
            "fil_qwerty" to "fil", "in-ID" to "id", "tr_q" to "tr", "pt_qwerty" to "pt", "uk_jcuken" to "uk", "ar_standard" to "ar", "bg_bds" to "bg",
        )
        for ((layout, lang) in expected) assertEquals(lang, KdicDictionaries.languageOf(layout), layout)
    }

    @Test
    fun everyShippedLayoutMapsToADictionaryThatIsPackagedForIt() {
        // the layout files and the dictionary language of each: nothing is mapped to a language that has no file
        for (layout in repo.languageIds) {
            val lang = KdicDictionaries.languageOf(layout)
            // Japanese and Chinese convert with a dictionary of another kind (docs/CJK.md)
            val file = if (io.github.namanwtf.kaon.ime.cjk.Cjk.converts(layout)) "$lang.kconv" else "$lang.kdic"
            assertTrue(File("src/main/assets/dicts/$file").isFile, "$layout -> $lang")
        }
    }

    @Test
    fun theLatinScriptRuleIsTheSameInTheCodeAndInTheGradlePackagingRule() {
        // build.gradle.kts and languageOf read a '-Latn' id the same way: the second part of the id is the script.
        // Documented behaviour: a second part "Latn" (hi_Latn, hi-Latn-IN, hi_latn_qwerty) means the Latin-letter dictionary; hi_IN_Latn does not.
        val gradle = File("build.gradle.kts").readText()
        assertTrue("parts.size >= 2 && parts[1].equals(\"latn\", ignoreCase = true)" in gradle, "the packaging rule")
        for (id in listOf("hi_latn_qwerty", "hi-Latn", "hi_Latn", "hi-Latn-IN", "hi_Latn_IN")) assertEquals("hi-latn", KdicDictionaries.languageOf(id), id)
        // the region in second place is not a script
        for ((id, lang) in mapOf("hi_IN_Latn" to "hi", "hi-IN" to "hi", "hi_inscript" to "hi", "en_US" to "en"))
            assertEquals(lang, KdicDictionaries.languageOf(id), id)
        val packaged = File("src/main/assets/layouts").listFiles()!!.map {
            val parts = it.name.split('_', '-')
            if (parts.size >= 2 && parts[1].equals("latn", ignoreCase = true)) "${parts[0].lowercase()}-latn" else it.name.substringBefore('_')
        }.toSet()
        // Hinglish and Serbian in Latin letters (sr_latn_qwertz, which types with the Serbo-Croatian "sh" of Croatian and Bosnian)
        assertEquals(setOf("hi-latn", "sr-latn"), packaged.filter { it.endsWith("-latn") }.toSet(), "the Latin-script layouts of today")
        assertEquals("sh", KdicDictionaries.languageOf("sr_latn_qwertz"))
        assertEquals("sr", KdicDictionaries.languageOf("sr_cyrillic"))
        // the aliases of the packaging rule are those of the code
        val aliases = Regex("val dictionaryAliases = mapOf\\(([^)]*)\\)").find(gradle)!!.groupValues[1]
        val pairs = Regex("\"([a-z-]+)\" to \"([a-z-]+)\"").findAll(aliases).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(listOf("hr" to "sh", "bs" to "sh", "sr-latn" to "sh"), pairs)
        for ((from, to) in pairs) assertEquals(to, KdicDictionaries.languageOf(from.replace("-latn", "_latn_qwertz")), from)
        assertTrue(KdicDictionaries.languageOf(id) in packaged, "the code and the packaging rule give the same language")
    }

    @Test
    fun hinglishHasItsOwnDictionaryLanguageSeparateFromHindi() {
        assertEquals("hi-latn", KdicDictionaries.languageOf(id))
        assertEquals("hi-latn", KdicDictionaries.languageOf("hi-Latn-IN"))
        assertEquals("hi-latn", KdicDictionaries.languageOf("hi_Latn_IN"))
        assertEquals("hi", KdicDictionaries.languageOf("hi_inscript"))
        assertTrue(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})?").matches("hi-latn"), "the learned-words store accepts the code")
        val dicts = KdicDictionaries(PredictionTestSupport.source)
        assertTrue(dicts.isAvailable(id))
        assertEquals("hi-latn", dicts.get(id)!!.language)
        assertEquals("hi", dicts.get("hi_inscript")!!.language)
    }

    @Test
    fun theDictionaryIsPackagedBecauseALayoutNeedsIt() {
        assertTrue(File("src/main/assets/dicts/hi-latn.kdic").isFile)
        assertTrue(File("src/main/assets/dicts/hi-latn.kdic").length() < 450_000)
        assertTrue(File("src/main/assets/layouts/hi_latn_qwerty.layout").isFile)
    }

    // ---- typing ----

    private fun hinglish(composing: String, previous: List<String> = emptyList(), autoCorrect: Boolean = true) =
        request(composing, previous, language = id, autoCorrect = autoCorrect)

    @Test
    fun suggestionsCompleteRomanisedHindiAndEnglishWords() {
        val a = provider.suggest(hinglish("bahu"))
        assertTrue(a.any { it.text == "bahut" }, a.toString())
        val b = provider.suggest(hinglish("kaise"))
        assertTrue(b.none { it.autoCorrect }, "a valid word is left alone")
        val c = provider.suggest(hinglish("tumh"))
        assertTrue(c.any { it.text.startsWith("tumh") }, c.toString())
        val d = provider.suggest(hinglish("pleas"))
        assertTrue(d.any { it.text == "please" }, d.toString())
    }

    @Test
    fun autoCorrectFixesATypoAndLeavesValidHinglishAlone() {
        val typo = provider.suggest(hinglish("bahyt"))
        assertEquals("bahyt", typo[0].text)
        assertTrue(typo.any { it.text == "bahut" && it.autoCorrect }, typo.toString())
        for (w in listOf("me", "main", "ho", "hi", "to", "ye", "kar", "na", "bas", "ki", "hai", "nahi", "nahin", "accha", "achha", "yaar", "mein", "kyun")) {
            assertTrue(provider.suggest(hinglish(w, listOf("ok"))).none { it.autoCorrect }, w)
        }
    }

    @Test
    fun nextWordsComeFromTheHinglishTable() {
        val out = provider.suggest(hinglish("", listOf("kya"))).map { it.text }
        assertTrue(out.isNotEmpty(), "words after kya")
    }

    @Test
    fun learnedWordsGoToHinglishNotToDevanagariHindi() {
        provider.suggest(hinglish("x")) // loads the dictionary (on the caller in this test setup)
        provider.onWordCommitted("jugaadu", "yaar", id)
        provider.onWordCommitted("jugaadu", "yaar", id)
        provider.onHidden()
        scheduler.runAll()
        assertTrue(File(dir, "userdict_hi-latn.txt").isFile, "its own learned-words file")
        assertFalse(File(dir, "userdict_hi.txt").exists(), "nothing for Devanagari Hindi")
        assertTrue(provider.suggest(hinglish("jugaad")).any { it.text == "jugaadu" })
        assertTrue(store.dictionary("hi-latn").isLearnedWord("jugaadu"))
    }

    @Test
    fun noLearningInIncognito() {
        provider.suggest(request("x", language = id, incognito = true))
        provider.onInputStarted(id, incognito = true)
        provider.onWordCommitted("zzzkaon", "yaar", id)
        provider.onHidden()
        scheduler.runAll()
        assertFalse(File(dir, "userdict_hi-latn.txt").exists())
    }

    @Test
    fun swipeTypingHasAPathForAlmostEveryWord() {
        val (geo, _) = SwipeTestSupport.geometry(id)
        val layout = assertNotNull(SwipeLayouts.fromGeometry(geo))
        val columns = layout.letters.withIndex().associate { it.value to it.index }
        val d = KdicDictionary.read(File("src/main/assets/dicts/hi-latn.kdic").readBytes())
        var total = 0
        var ok = 0
        d.forEachEntry { word, _, _, _ ->
            total++
            if (WordFolding.fold(word) { columns[it] ?: -1 } != null) ok++
        }
        assertTrue(ok == total, "$ok of $total")
        assertTrue(SwipeTestSupport.dictionaries.isAvailable(id))
    }

    // ---- loading ----

    private class ManualExecutor : AbstractExecutorService() {
        val queue = ArrayList<Runnable>()
        var down = false
        override fun execute(command: Runnable) {
            queue += command
        }

        override fun shutdown() {
            down = true
        }

        override fun shutdownNow(): MutableList<Runnable> = queue.toMutableList().also { queue.clear() }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    @Test
    fun theDictionaryIsReadInTheBackgroundNotWhileTyping() {
        val opened = AtomicInteger()
        val source = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): InputStream {
                opened.incrementAndGet()
                return PredictionTestSupport.source.open(language)
            }
        }
        val dicts = KdicDictionaries(source)
        val ex = ManualExecutor()
        val bg = KdicSuggestionProvider(dicts, PredictionTestSupport.store(PredictionTestSupport.tempDir()), loadOnCaller = false) { ex as ExecutorService }
        try {
            val out = bg.suggest(hinglish("bahu"))
            assertEquals(listOf("bahu"), out.map { it.text }, "only what was typed while the file loads")
            assertEquals(0, opened.get(), "nothing was read on the typing thread")
            assertNull(dicts.peek(id))
            assertEquals(1, ex.queue.size)
            ex.queue.removeAt(0).run()
            assertEquals(1, opened.get())
            assertTrue(bg.suggest(hinglish("bahu")).any { it.text == "bahut" })
        } finally {
            bg.release()
        }
    }

    // ---- punctuation ----

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private class Plain : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))
    }

    private fun doubleSpace(locale: String): String {
        var now = 10_000L
        val logic = InputLogic(Plain(), Recorder()) { now }
        val ed = FakeTextEditor()
        logic.locale = locale
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        logic.onText("a")
        logic.onText("b")
        logic.onSpace()
        now += 200
        logic.onSpace()
        return ed.dump()
    }

    @Test
    fun doubleSpaceInHinglishMakesAFullStopAndInDevanagariHindiTheDanda() {
        assertEquals("ab. |", doubleSpace("hi-Latn-IN"))
        assertEquals("ab। |", doubleSpace("hi-IN"))
        assertEquals("ab. |", doubleSpace("en-US"))
    }
}
