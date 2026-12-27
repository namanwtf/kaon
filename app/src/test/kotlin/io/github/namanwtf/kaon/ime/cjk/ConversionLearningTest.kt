package io.github.namanwtf.kaon.ime.cjk

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.KaonLearnedDataActions
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SettingsLearnedDataActions
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The conversions the user picks on the Japanese and Chinese layouts are learned (docs/CJK.md, "Learning"): kept with the other
 * learned words, first for their reading next time, cheaper in a sentence, shown and forgotten in Settings, Learned words, and
 * never learned where the keyboard learns nothing.
 */
class ConversionLearningTest {

    private class Now : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() {}
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private val noWords = object : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
    }
    private val files = mapOf("ja" to File("src/main/assets/dicts/ja.kconv"), "zh" to File("src/main/assets/dicts/zh.kconv"))
    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
    private val provider = CjkSuggestionProvider(noWords, conversions = { files[it] }, learned = store, executorFactory = { Now() })

    @AfterTest
    fun tearDown() = provider.release()

    private var strip: List<Candidate> = emptyList()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {
            strip = candidates
        }
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private var ed = FakeTextEditor()

    private fun start(layout: String, type: Int = InputType.TYPE_CLASS_TEXT, options: Int = EditorInfo.IME_ACTION_UNSPECIFIED) {
        ed = FakeTextEditor()
        logic.languageId = layout
        val profile = InputProfile.from(type, options, null, 0)
        provider.onInputStarted(layout, profile.incognito)
        store.learningEnabled = !profile.incognito // the keyboard's own provider does this for every layout
        logic.startInput(ed, profile)
    }

    private fun type(keys: String) {
        for (c in keys) when (c) {
            ' ' -> logic.onSpace()
            '<' -> logic.onDelete(0)
            '\n' -> logic.onEnter()
            else -> logic.onText(c.toString())
        }
    }

    private fun tap(text: String) {
        val i = strip.indexOfFirst { it.text == text }
        assertTrue(i >= 0, "$text not in $strip")
        logic.onCandidate(i)
    }

    private fun learned(language: String) = store.dictionaryNow(language).learnedWords()

    @Test
    fun aPickedKanjiComesFirstNextTime() {
        start(Cjk.JAPANESE)
        type("kanji")
        assertEquals("感じ", strip.first().text, "Mozc's own first")
        tap("漢字")
        assertEquals("漢字|", ed.dump())
        assertEquals(listOf("かんじ·漢字"), learned("ja"))
        type("kanji")
        assertEquals("漢字", strip.first().text)
        type(" ")
        assertEquals("漢字漢字|", ed.dump(), "space takes it")
        // in a longer reading too
        type("kanjiwokaku")
        assertTrue(strip.first().text.startsWith("漢字を"), "${strip.first()}")
    }

    @Test
    fun withLearningOffNothingIsLearnedAndTheStripIsTheDictionarysAsIn0137() {
        // the strip of a keyboard that never learns (0.1.37's): no store at all
        val plain = CjkSuggestionProvider(noWords, conversions = { files[it] }, executorFactory = { Now() })
        fun strip0137(layout: String, reading: String): List<Candidate> {
            plain.onInputStarted(layout, false)
            return plain.suggest(SuggestionRequest(reading, emptyList(), layout, "ja-JP", 40, false, false))
        }
        try {
            logic.config.cjkLearn = false
            start(Cjk.JAPANESE)
            type("kanji")
            assertEquals(strip0137(Cjk.JAPANESE, "かんじ"), strip)
            tap("漢字")
            assertEquals(emptyList(), learned("ja"))
            type("kanji")
            assertEquals("感じ", strip.first().text)
            // something learned while it was on is kept, but not used while it is off
            logic.config.cjkLearn = true
            logic.onEnter()
            start(Cjk.JAPANESE)
            type("kanji")
            tap("漢字")
            assertEquals(listOf("かんじ·漢字"), learned("ja"))
            logic.config.cjkLearn = false
            start(Cjk.JAPANESE)
            type("kanji")
            assertEquals(strip0137(Cjk.JAPANESE, "かんじ"), strip)
            assertEquals(listOf("かんじ·漢字"), learned("ja"))
        } finally {
            plain.release()
        }
    }

    @Test
    fun theLastWordPickedForAReadingIsTheOneKept() {
        start(Cjk.JAPANESE)
        type("kanji")
        tap("漢字")
        type("kanji")
        tap("感じ")
        assertEquals(listOf("かんじ·感じ"), learned("ja"))
        type("kanji")
        assertEquals("感じ", strip.first().text)
    }

    @Test
    fun spaceAloneLearnsNothing() {
        start(Cjk.JAPANESE)
        type("kanji ")
        type("nihongo ")
        // and the first of the strip tapped is what a space takes: nothing either
        type("toukyou")
        logic.onCandidate(0)
        assertEquals(emptyList(), learned("ja"))
    }

    @Test
    fun aBeginningPickedIsLearnedForItsOwnReading() {
        start(Cjk.JAPANESE)
        type("toukyounikimasu")
        tap("東京")
        assertEquals("東京[にきます|]", ed.dump())
        assertEquals(listOf("とうきょう·東京"), learned("ja"))
    }

    @Test
    fun nothingIsLearnedWhereTheKeyboardLearnsNothing() {
        // an app that asks for no personalised learning (and Kaon's incognito), and a field without suggestions
        for ((type, options) in listOf(
            InputType.TYPE_CLASS_TEXT to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) to 0,
        )) {
            start(Cjk.JAPANESE, type, options)
            type("kanji")
            if (strip.any { it.text == "漢字" }) tap("漢字") else type("\n")
            start(Cjk.CHINESE, type, options)
            type("shi")
            if (strip.size > 1) logic.onCandidate(1) else type("\n")
        }
        assertEquals(emptyList(), learned("ja"))
        assertEquals(emptyList(), learned("zh"))
    }

    @Test
    fun chineseLearnsTheCharacterPicked() {
        start(Cjk.CHINESE)
        type("shi")
        val first = strip.first().text
        val other = strip[1].text
        assertEquals("是", first)
        logic.onCandidate(1)
        assertEquals(listOf("shi·$other"), learned("zh"))
        type("shi")
        assertEquals(other, strip.first().text)
        // the Japanese ones are apart
        assertEquals(emptyList(), learned("ja"))
    }

    @Test
    fun learnedWordsShowsTheWordAndItsReadingAndForgetsIt() {
        start(Cjk.JAPANESE)
        type("kanji")
        tap("漢字")
        start(Cjk.CHINESE)
        type("shi")
        val other = strip[1].text
        logic.onCandidate(1)
        val settings = SettingsLearnedDataActions(KaonLearnedDataActions(store))
        val items = settings.learnedWords()!!
        val ja = items.single { it.language == "ja" }
        assertEquals("漢字 (かんじ)", ja.word)
        assertEquals("$other (shi)", items.single { it.language == "zh" }.word)
        settings.forget(ja)
        assertEquals(emptyList(), learned("ja"))
        start(Cjk.JAPANESE)
        type("kanji")
        assertEquals("感じ", strip.first().text, "forgotten: Mozc's first again")
        // clear everything learned: the Chinese one too
        settings.clear()
        assertEquals(emptyList(), learned("zh"))
    }

    @Test
    fun learnedKeysAreLettersOnly() {
        assertEquals("かんじ·漢字", Cjk.learnedKey("かんじ", "漢字"))
        assertEquals("xi'an·西安", Cjk.learnedKey("xi'an", "西安"))
        assertNull(Cjk.learnedKey("かんじ", "漢字!"))
        assertNull(Cjk.learnedKey("", "漢字"))
        assertNull(Cjk.learnedKey("あ".repeat(20), "亜".repeat(20)), "too long for a learned word")
        assertEquals("かんじ" to "漢字", Cjk.learnedParts("かんじ·漢字"))
        assertNull(Cjk.learnedParts("plain"))
        assertEquals("かんじ·漢字", Cjk.learnedStored(Cjk.learnedShown("かんじ·漢字")))
        assertEquals("plain", Cjk.learnedStored("plain"))
        assertFalse(Cjk.isPinyinReading("'xian"))
        assertTrue(Cjk.isPinyinReading("xi'an"))
        assertFalse(Cjk.isPinyinReading("xi''an"))
    }
}
