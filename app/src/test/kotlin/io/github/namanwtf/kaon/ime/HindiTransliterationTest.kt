package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.TranslitSwipeWordSource
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Hindi (Latin → देवनागरी)" (`hi_translit_qwerty`): Hindi typed in Latin letters is written in Devanagari, the Latin word is
 * always on the strip, learning keeps the usual rules, and every other layout (Hinglish above all) is exactly as it was.
 */
class HindiTransliterationTest {
    private val id = Transliteration.LAYOUT_ID
    private val repo = SwipeTestSupport.repo

    private val scheduler = PredictionTestSupport.ManualScheduler()
    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), scheduler)
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val tables = TranslitTables { File("src/main/assets/translit/hi.tsv").inputStream() }
    private val provider = TransliteratingSuggestionProvider(KdicSuggestionProvider(dictionaries, store), store, tables)

    @AfterTest
    fun tearDown() = provider.release()

    private fun request(
        composing: String,
        previous: List<String> = emptyList(),
        language: String = id,
        incognito: Boolean = false,
        autoCorrect: Boolean = true,
        learnCorrections: Boolean = true,
    ) = SuggestionRequest(composing, previous, language, "hi-IN", 3, incognito, autoCorrect, learnCorrections = learnCorrections)

    private fun hindi() = store.dictionaryNow("hi")

    // ---- the layout ----

    @Test
    fun theLayoutIsQwertyWithLatinKeysAndItsWordsAreDevanagariHindi() {
        val l = repo.get(id)
        assertTrue(l.isLetterPage)
        assertEquals("Hindi (Latin → देवनागरी)", l.name)
        assertEquals("hi-IN", l.locale, "the text is Hindi in Devanagari: the danda on a double space, Devanagari voice typing")
        assertEquals("latin", l.script)
        fun letterRows(layoutId: String) = repo.get(layoutId).rows.map { r -> r.keys.filter { it.type == KeyType.LETTER }.joinToString("") { it.text } }
        assertEquals(letterRows("en_qwerty"), letterRows(id))
        assertTrue(l.keys.first { it.type == KeyType.PERIOD }.popups.first() == "।", "the danda first on the full stop key")
        assertEquals("hi", KdicDictionaries.languageOf(id), "learned with, and predicted from, Devanagari Hindi")
        assertEquals("deva", KdicDictionaries.scriptOf(KdicDictionaries.languageOf(id)))
        assertEquals("Hindi", SpaceBarText.languageOf(l.name), "the space bar says Hindi, the bracket is the way of typing")
        assertEquals("Hinglish", SpaceBarText.languageOf("Hinglish"))
    }

    @Test
    fun onlyThisLayoutTransliteratesAndTheOthersKeepTheirDictionaries() {
        for (layout in repo.languageIds) assertEquals(layout.split('_').getOrNull(1) == "translit", Transliteration.isLayout(layout), layout)
        // one transliterating layout per language that has one, each writing its own language
        assertEquals(Transliteration.LANGUAGES.map { "${it}_translit_qwerty" }.toSet(), repo.languageIds.filter { Transliteration.isLayout(it) }.toSet())
        for (lang in Transliteration.LANGUAGES) assertEquals(lang, Transliteration.language("${lang}_translit_qwerty"))
        assertEquals(null, Transliteration.language("hi_inscript"))
        assertEquals("hi-latn", KdicDictionaries.languageOf("hi_latn_qwerty"))
        assertEquals("hi", KdicDictionaries.languageOf("hi_inscript"))
        assertFalse(Transliteration.isLayout(null))
    }

    @Test
    fun voiceTypingWritesDevanagariAndEmojiSearchReadsTheLatinKeys() {
        val l = repo.get(id)
        val voice = io.github.namanwtf.kaon.dictation.HinglishVoice({ error("no table is read for this layout") }, { it.run() })
        val script = Transliteration.voiceScript(id, l.script)
        assertEquals("devanagari", script)
        assertEquals(io.github.namanwtf.kaon.dictation.DictationStyle.PLAIN, voice.style(l.locale, script, latin = true, autoLanguage = false),
            "the Devanagari Hindi of hi-IN, as on InScript, even with Hinglish voice typing in Latin letters chosen")
        // every other layout passes its own script, Hinglish included
        val hinglish = repo.get("hi_latn_qwerty")
        assertEquals("latin", Transliteration.voiceScript(hinglish.id, hinglish.script))
        assertEquals("devanagari", Transliteration.voiceScript("hi_inscript", "devanagari"))
        assertEquals("latin", Transliteration.voiceScript("en_qwerty", "latin"))
        // emoji search is typed on the Latin keys: Hinglish's names
        assertEquals("hi_latn", io.github.namanwtf.kaon.keyboard.emoji.EmojiRepository.namesLanguageOf(id))
        assertEquals("hi_latn", io.github.namanwtf.kaon.keyboard.emoji.EmojiRepository.namesLanguageOf("hi_latn_qwerty"))
        assertEquals("hi", io.github.namanwtf.kaon.keyboard.emoji.EmojiRepository.namesLanguageOf("hi_inscript"))
    }

    @Test
    fun theSubtypeIsDeclaredAndTheOtherHindiSubtypesAreUnchanged() {
        val method = File("src/main/res/xml/method.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        val sub = Regex("<subtype[^>]*KeyboardLayoutSet=$id\"[^>]*/>", RegexOption.DOT_MATCHES_ALL).find(method)?.value
        assertNotNull(sub)
        assertTrue("android:label=\"@string/subtype_hi_translit\"" in sub && "android:languageTag=\"hi-IN\"" in sub)
        assertTrue("<string name=\"subtype_hi_translit\">Hindi (Latin → देवनागरी)</string>" in strings)
        assertTrue("<string name=\"subtype_hi_latn\">Hinglish</string>" in strings)
        assertEquals(1, Regex("KeyboardLayoutSet=hi_latn_qwerty\"").findAll(method).count())
        assertEquals(1, Regex("KeyboardLayoutSet=hi_inscript\"").findAll(method).count())
    }

    // ---- suggestions ----

    @Test
    fun theLatinWordComesFirstAndTheCommonSpellingIsWhatASpaceWrites() {
        provider.onInputStarted(id, incognito = false)
        val r = provider.suggest(request("hai"))
        assertEquals(Candidate("hai", CandidateKind.TYPED), r[0])
        assertEquals(Candidate("है", CandidateKind.CORRECTION, autoCorrect = true), r[1])
        assertEquals(3, r.size)
        for ((latin, deva) in listOf("mein" to "में", "me" to "में", "kya" to "क्या", "namaste" to "नमस्ते", "haal" to "हाल", "Kya" to "क्या")) {
            val c = provider.suggest(request(latin))
            assertEquals(latin, c[0].text)
            assertEquals(deva, c.single { it.autoCorrect }.text, latin)
        }
    }

    @Test
    fun aFieldOrASettingThatAllowsNoChangeOnSpaceStillGetsTheDevanagariWords() {
        val r = provider.suggest(request("hai", autoCorrect = false))
        assertEquals(listOf("hai", "है"), r.take(2).map { it.text })
        assertTrue(r.none { it.autoCorrect })
    }

    @Test
    fun aWordTheTableLacksIsWrittenByTheRulesAndOtherCharactersAreLeftAlone() {
        assertEquals("कओन", provider.suggest(request("kaon")).single { it.autoCorrect }.text)
        assertEquals(listOf(Candidate("don't", CandidateKind.TYPED)), provider.suggest(request("don't")))
    }

    @Test
    fun betweenWordsTheNextWordsAreDevanagariHindi() {
        val next = provider.suggest(request("", previous = listOf("क्या")))
        assertTrue(next.isNotEmpty())
        assertTrue(next.all { it.kind == CandidateKind.NEXT_WORD && Transliteration.isDevanagari(it.text) }, next.toString())
    }

    @Test
    fun everyOtherLayoutGetsExactlyWhatItGotBefore() {
        val plain = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.store())
        try {
            for ((layout, words) in mapOf("hi_latn_qwerty" to listOf("hai", "kya", "mein", "", "nahi"), "en_qwerty" to listOf("teh", "hel", ""), "hi_inscript" to listOf("है", "क"))) {
                for (w in words) {
                    val prev = if (w.isEmpty()) listOf("kya") else emptyList()
                    val rq = request(w, previous = prev, language = layout)
                    assertEquals(plain.suggest(rq), provider.suggest(rq), "$layout '$w'")
                }
            }
        } finally {
            plain.release()
        }
    }

    // ---- learning ----

    @Test
    fun onlyDevanagariWordsAreLearnedAndOnlyOnceSeenTwice() {
        provider.suggest(request(""))
        provider.onWordCommitted("hello", null, id) // left in Latin letters: not a Hindi word
        provider.onWordCommitted("hello", null, id)
        assertFalse(hindi().isLearnedWord("hello"))
        provider.onWordCommitted("कओन", null, id) // a name the rules wrote: once is not enough (a slip is never learned)
        assertFalse(hindi().isLearnedWord("कओन"))
        provider.onWordCommitted("कओन", null, id)
        assertTrue(hindi().isLearnedWord("कओन"))
    }

    @Test
    fun nothingIsLearnedInAnIncognitoField() {
        provider.onInputStarted(id, incognito = true)
        provider.suggest(request("kaon", incognito = true))
        repeat(3) { provider.onWordCommitted("कओन", null, id) }
        provider.onSuggestionPicked("हैं", null, id)
        assertFalse(hindi().isLearnedWord("कओन"))
        assertEquals(0f, hindi().boostFor("हैं"))
    }

    @Test
    fun aPickedWordComesFirstNextTimeAndAForgottenOneGoesBack() {
        provider.onInputStarted(id, incognito = false)
        // a spelling the user prefers ("gaye": गए first in the word list, गये picked) comes first from then on
        assertEquals("गए", provider.suggest(request("gaye")).single { it.autoCorrect }.text)
        repeat(3) {
            provider.onWordCommitted("गये", null, id)
            provider.onSuggestionPicked("गये", null, id)
        }
        assertEquals("गये", provider.suggest(request("gaye")).single { it.autoCorrect }.text)
        assertTrue(provider.suggest(request("gaye")).any { it.text == "गए" }, "the other spelling is still there to tap")
        // a learned name is forgotten with a long press, and stays forgotten
        repeat(2) { provider.onWordCommitted("कओन", null, id) }
        assertTrue(hindi().isLearnedWord("कओन"))
        assertTrue(provider.forgetWord("कओन", id))
        assertFalse(hindi().isLearnedWord("कओन"))
        provider.onWordCommitted("कओन", null, id)
        assertFalse(hindi().isLearnedWord("कओन"), "one more sighting does not bring a removed word back")
    }

    @Test
    fun aDevanagariWordUndoneWithBackspaceIsNotWrittenForThatLatinWordAgain() {
        provider.onInputStarted(id, incognito = false)
        assertEquals("नमन", provider.suggest(request("naman")).single { it.autoCorrect }.text)
        provider.onAutoCorrectRejected("naman", "नमन", id)
        val again = provider.suggest(request("naman"))
        assertTrue(again.none { it.autoCorrect }, again.toString())
        assertTrue(again.any { it.text == "नमन" }, "still offered to tap")
        assertFalse(hindi().isLearnedWord("naman"), "the Latin word is not stored as a Hindi word")
        // with both "Careful auto-correct" and "Learn from your corrections" off nothing is remembered, as on the other layouts
        provider.suggest(request("kal", learnCorrections = false))
        provider.onAutoCorrectRejected("kal", "कल", id)
        assertTrue(provider.suggest(request("kal")).any { it.autoCorrect })
    }

    @Test
    fun pickingADevanagariWordForALatinOneIsNoTypoFixed() {
        provider.suggest(request("hai"))
        provider.onWordCommitted("हैं", null, id)
        provider.onWordFixed("hai", "हैं", null, viaBar = true, languageId = id)
        provider.onWordFixed("hai", "हैं", null, viaBar = true, languageId = id)
        assertTrue(hindi().correctionPairs().isEmpty(), hindi().correctionPairs().toString())
    }

    @Test
    fun aMixedScriptWordIsNeverLearned() {
        assertFalse(Transliteration.isDevanagari("क्याh"))
        assertFalse(Transliteration.isDevanagari("hक्या"))
        assertTrue(Transliteration.isDevanagari("क्या"))
        assertTrue(Transliteration.isDevanagari("क्या।"))
        provider.suggest(request(""))
        repeat(3) { provider.onWordCommitted("कओनh", null, id) }
        repeat(3) { provider.onSuggestionPicked("कओनh", null, id) }
        assertFalse(hindi().isLearnedWord("कओनh"))
        assertFalse(hindi().isLearnedWord("कओन"))
        // its suggestions come from the Hindi words, with nothing written by a space
        assertTrue(provider.suggest(request("कओनh")).none { it.autoCorrect })
    }

    @Test
    fun anUndoneRulesWordIsNotLearnedEvenWithBothCorrectionSwitchesOff() {
        provider.suggest(request("kaon", learnCorrections = false)) // careful is off too
        provider.onWordCommitted("कओन", null, id) // the space wrote it: one sighting
        provider.onAutoCorrectRejected("kaon", "कओन", id) // backspace, and kaon kept
        provider.onWordCommitted("कओन", null, id) // written once more later
        assertFalse(hindi().isLearnedWord("कओन"), "the undone space was no use of the word")
        provider.onWordCommitted("कओन", null, id)
        assertTrue(hindi().isLearnedWord("कओन"), "two real uses still teach it")
    }

    @Test
    fun aTapOnTheLatinWordKeepsItLikeABackspaceDoes() {
        assertEquals("नमन", provider.suggest(request("naman")).single { it.autoCorrect }.text)
        provider.onWordCommitted("naman", null, id)
        provider.onSuggestionPicked("naman", null, id) // the strip's Latin word, tapped
        val again = provider.suggest(request("naman"))
        assertTrue(again.none { it.autoCorrect }, again.toString())
        assertTrue(again.any { it.text == "नमन" })
        assertFalse(hindi().isLearnedWord("naman"))
        // a tap on the Latin word where a space would write nothing remembers nothing
        provider.suggest(request("kal", autoCorrect = false))
        provider.onSuggestionPicked("kal", null, id)
        assertTrue(provider.suggest(request("kal")).any { it.autoCorrect })
    }

    // ---- the table: before it is read, freed, read again ----

    /** An executor that runs nothing until asked: the table's background read waits. */
    private class HeldExecutor : java.util.concurrent.AbstractExecutorService() {
        val tasks = ArrayList<Runnable>()
        private var down = false
        override fun execute(command: Runnable) {
            tasks += command
        }
        fun runAll() {
            val t = tasks.toList()
            tasks.clear()
            t.forEach { it.run() }
        }
        override fun shutdown() {
            down = true
        }
        override fun shutdownNow(): MutableList<Runnable> = tasks.toMutableList().also { down = true }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
    }

    @Test
    fun beforeTheTableIsReadTheRulesOfferWordsButASpaceWritesNone() {
        val held = HeldExecutor()
        val own = TranslitTables { File("src/main/assets/translit/hi.tsv").inputStream() }
        val p = TransliteratingSuggestionProvider(KdicSuggestionProvider(dictionaries, store), store, own, loadOnCaller = false) { held }
        try {
            p.onInputStarted(id, incognito = false)
            for (w in listOf("kuch", "nahi")) {
                val r = p.suggest(request(w))
                assertTrue(r.none { it.autoCorrect }, "$w before the table: ${r.map { it.text }}")
                assertEquals(w, r[0].text)
                assertTrue(r.size > 1, "the rules' word is still offered")
            }
            held.runAll()
            assertNotNull(own.peek("hi"))
            assertEquals("कुछ", p.suggest(request("kuch")).single { it.autoCorrect }.text)
            assertEquals("नहीं", p.suggest(request("nahi")).single { it.autoCorrect }.text)
        } finally {
            p.release()
        }
        // no table at all (missing or damaged): the rules' word is written, as before
        for (broken in listOf(TranslitTables { null }, TranslitTables { "hai\tnot devanagari 3\n".byteInputStream() })) {
            val q = TransliteratingSuggestionProvider(KdicSuggestionProvider(dictionaries, store), store, broken)
            try {
                q.onInputStarted(id, incognito = false)
                assertEquals("कओन", q.suggest(request("kaon")).single { it.autoCorrect }.text)
                assertFalse(broken.isAvailable("hi"))
            } finally {
                q.release()
            }
        }
    }

    @Test
    fun theTableIsKeptOnlyWhileTheLayoutIsInUseAndReadAgainWhenItComesBack() {
        provider.onInputStarted(id, incognito = false)
        val first = tables.peek("hi")
        assertNotNull(first)
        provider.onInputStarted("en_qwerty", incognito = false)
        assertEquals(null, tables.peek("hi"), "another layout: freed")
        // the swipe thread coming late (its word list built after the switch) gets the words, but nothing is kept
        val source = TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries), tables)
        assertTrue(source.load(id).isNotEmpty())
        assertEquals(null, tables.peek("hi"))
        provider.onInputStarted(id, incognito = false)
        assertNotNull(tables.peek("hi"))
        assertEquals("है", provider.suggest(request("hai")).single { it.autoCorrect }.text)
        provider.release()
        assertEquals(null, tables.peek("hi"), "released with the keyboard")
        assertTrue(source.load(id).isNotEmpty())
        assertEquals(null, tables.peek("hi"), "and not read back in by a late swipe")
    }

    @Test
    fun releaseNeverWaitsForAReadInProgress() {
        val reading = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val bytes = File("src/main/assets/translit/hi.tsv").readBytes()
        val slow = TranslitTables {
            object : java.io.InputStream() {
                private val inner = bytes.inputStream()
                private var first = true
                override fun read(): Int {
                    if (first) {
                        first = false
                        reading.countDown()
                        go.await()
                    }
                    return inner.read()
                }
            }
        }
        slow.use("hi")
        val result = java.util.concurrent.atomic.AtomicReference<Any?>()
        val reader = Thread { result.set(slow.get("hi")) }.apply { start() }
        assertTrue(reading.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        slow.release()
        assertTrue(System.nanoTime() - t0 < 1_000_000_000L, "release returned at once")
        go.countDown()
        reader.join(30_000)
        assertNotNull(result.get(), "the reader still gets its table")
        assertEquals(null, slow.peek("hi"), "but it is not kept after the release")
    }

    // ---- offensive words ----

    @Test
    fun noOffensiveWordIsOfferedCompletedOrSwiped() {
        val hinglish = dictionaries.get("hi_latn_qwerty")!!
        val offensiveLatin = HashSet<String>()
        hinglish.forEachEntry { _, display, _, flags -> if (flags and io.github.namanwtf.kaon.prediction.WordFlags.OFFENSIVE != 0) offensiveLatin += display.lowercase() }
        assertTrue(offensiveLatin.size > 50 && "chutiya" in offensiveLatin)
        val offensiveDeva = File("../tools/dicts/offensive/hi.extra.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue(offensiveDeva.size > 20)
        val table = tables.get("hi")!!
        val found = ArrayList<String>()
        table.forEachSpelling { s, _ ->
            if (s in offensiveLatin) found += s
            for (e in table.lookup(s)) if (e.word in offensiveDeva) found += "$s=${e.word}"
        }
        assertEquals(emptyList(), found)
        val words = HashSet<String>()
        table.forEachSpelling { s, _ -> table.lookup(s).forEach { words += it.word } }
        for (w in listOf("चुतिया", "चुत", "गान्ड", "रांड", "भड़वा", "चूची", "गश्ती")) assertFalse(w in words, w)
        // nothing on the strip from a prefix, nothing a swipe can draw
        for (prefix in listOf("chuti", "chut", "gaan", "bhad", "raan")) {
            val r = provider.suggest(request(prefix)).map { it.text }
            assertTrue(r.none { it in setOf("चुतिया", "चुतिये", "गान्ड", "भड़वा", "रांड") }, "$prefix: $r")
        }
        val swipe = TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries), tables).load(id).map { it.first }.toSet()
        for (w in listOf("chutiya", "chut", "gaand", "raand", "bhadva", "chinaal", "choochi", "gashti")) assertFalse(w in swipe, w)
        // typed in full, the rules may still write it, as the Hinglish layout keeps a word typed in full
        assertFalse(table.contains("chut"))
    }

    // ---- swipe ----

    @Test
    fun swipesDrawLatinSpellingsAndWriteTheirDevanagariWord() {
        val source = TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries), tables)
        assertTrue(source.isAvailable(id))
        val words = source.load(id)
        assertTrue(words.size > 40_000 && words.all { (w, _) -> Transliteration.isLatinWord(w) })
        assertEquals("hai", words.first { it.first == "hai" }.first)
        assertEquals(KdicSwipeWordSource(dictionaries).load("en_qwerty"), source.load("en_qwerty"), "other layouts: their dictionary")
        provider.onInputStarted(id, incognito = false)
        assertEquals(listOf("क्या", "kya", "है"), provider.swipeWords(listOf("kya", "hai"), id).take(3))
        assertEquals(listOf("kya", "hai"), provider.swipeWords(listOf("kya", "hai"), "hi_latn_qwerty"))
    }

    // ---- typing ----

    private val editor = FakeTextEditor()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }

    private fun start(layout: String = id, locale: String = "hi-IN") {
        logic.languageId = layout
        logic.locale = locale
        logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    @Test
    fun typingLatinWritesDevanagariAndBackspaceBringsTheLatinWordBack() {
        start()
        type("kya haal hai ")
        assertEquals("क्या हाल है |", editor.dump())
        logic.onDelete(0)
        assertEquals("क्या हाल [hai|]", editor.dump())
        type(" ")
        assertEquals("क्या हाल hai |", editor.dump(), "undone: the Latin word stays")
    }

    @Test
    fun theSpaceSwitchOffLeavesLatinAndAutoCorrectOffDoesNotStopTheLayout() {
        logic.config.autoCorrect = false // the user's auto-correct is for the other layouts
        start()
        type("kya ")
        assertEquals("क्या |", editor.dump())
        logic.config.translitSpace = false
        type("haal ")
        assertEquals("क्या haal |", editor.dump())
    }

    @Test
    fun hinglishAndEnglishTypeAsBefore() {
        start("hi_latn_qwerty", "hi-Latn-IN")
        type("kya haal hai ")
        assertEquals("kya haal hai |", editor.dump())
        logic.config.translitSpace = false // means nothing on another layout
        logic.config.autoCorrect = true
        start("en_qwerty", "en-US")
        type("teh ")
        assertEquals("kya haal hai the |", editor.dump())
    }

    @Test
    fun aSwipeWritesTheDevanagariWordUnlessSwitchedOff() {
        start()
        logic.onSwipeWords(listOf("kya", "kyaa"))
        assertEquals("क्या |", editor.dump())
        logic.config.translitSwipe = false
        logic.onSwipeWords(listOf("haal"))
        assertEquals("क्या haal |", editor.dump())
        start("hi_latn_qwerty", "hi-Latn-IN")
        logic.config.translitSwipe = true
        logic.onSwipeWords(listOf("hai"))
        assertEquals("क्या haal hai |", editor.dump(), "Hinglish swipes stay Latin")
    }

    @Test
    fun aConversionIsNoCorrectionNoChipAndNotCountedButBackspaceStillUndoesIt() {
        val stats = io.github.namanwtf.kaon.stats.TypingStats(io.github.namanwtf.kaon.stats.MemoryStatsStore(enabled = true))
        logic.stats = stats
        start()
        type("kya ")
        assertEquals("क्या |", editor.dump())
        assertEquals(null, logic.undoOffer(), "no Undo chip after every space of the layout")
        val snap = stats.snapshot()
        assertEquals(0L, snap[io.github.namanwtf.kaon.stats.Counter.AUTOCORRECTED], "a conversion is not a correction")
        assertEquals(1L, snap[io.github.namanwtf.kaon.stats.Counter.WORDS_TAPPED])
        logic.onDelete(0)
        assertEquals("[kya|]", editor.dump(), "backspace still brings the Latin word back")
        type(" ")
        val after = stats.snapshot()
        assertEquals(0L, after[io.github.namanwtf.kaon.stats.Counter.AUTOCORRECT_UNDONE])
        assertEquals(1L, after[io.github.namanwtf.kaon.stats.Counter.WORDS_TAPPED], "the word is counted once")
        // a real correction on another layout still gets its chip and its count
        logic.config.autoCorrect = true
        start("en_qwerty", "en-US")
        type("teh ")
        assertNotNull(logic.undoOffer())
        assertEquals(1L, stats.snapshot()[io.github.namanwtf.kaon.stats.Counter.AUTOCORRECTED])
    }

    @Test
    fun aOneLetterWordIsNotWrittenInDevanagariByASpace() {
        start()
        type("k ")
        assertEquals("k |", editor.dump(), "k is chat for ok: no क्, no क")
        val r = provider.suggest(request("k"))
        assertTrue(r.none { it.autoCorrect || it.text == "क्" }, r.toString())
        for (s in listOf("v", "w", "ch", "sh", "e", "o", "an")) {
            val c = provider.suggest(request(s))
            assertTrue(c.none { it.text.endsWith("्") || it.text in setOf("एं", "ओं", "अं") }, "$s: $c")
        }
    }

    @Test
    fun switchingTheLayoutMidWordKeepsTheWordAsTypedAndFreesTheTable() {
        start()
        type("kya")
        assertEquals("[kya|]", editor.dump())
        assertNotNull(tables.peek("hi"))
        logic.languageId = "en_qwerty"
        logic.locale = "en-US"
        logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0), sameField = true)
        assertEquals("kya|", editor.dump(), "the word stays as it was typed")
        assertEquals(null, tables.peek("hi"), "another layout: the table is freed")
        logic.config.autoCorrect = true
        type(" teh ")
        assertEquals("kya the |", editor.dump(), "English types as English")
        // and back: read again, and the layout writes Devanagari again
        logic.languageId = id
        logic.locale = "hi-IN"
        logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0), sameField = true)
        type("hai ")
        assertEquals("kya the है |", editor.dump())
        assertNotNull(tables.peek("hi"))
    }

    // ---- settings ----

    @Test
    fun bothSwitchesAreOnByDefaultAndOnlyThisLayoutReadsThem() {
        assertEquals(true, KaonPrefs.Defaults.TRANSLIT_SPACE)
        assertEquals(true, KaonPrefs.Defaults.TRANSLIT_SWIPE)
        assertTrue(KaonPrefs.Keys.TRANSLIT_SPACE in KaonPrefs.Keys.ALL && KaonPrefs.Keys.TRANSLIT_SWIPE in KaonPrefs.Keys.ALL)
        val c = InputLogic.Config()
        assertTrue(c.translitSpace && c.translitSwipe)
        // the Languages screen shows the two switches only while the layout is in use; search finds them either way
        assertFalse(io.github.namanwtf.kaon.ui.screens.showsTranslitSwitches(listOf("en_qwerty", "hi_latn_qwerty", "hi_inscript")))
        assertTrue(io.github.namanwtf.kaon.ui.screens.showsTranslitSwitches(listOf("en_qwerty", id)))
        val searchable = io.github.namanwtf.kaon.ui.state.SettingsRegistry.entries.mapNotNull { it.prefKey }
        assertTrue(KaonPrefs.Keys.TRANSLIT_SPACE in searchable && KaonPrefs.Keys.TRANSLIT_SWIPE in searchable)
    }
}
