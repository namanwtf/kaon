package io.github.namanwtf.kaon.ime.cjk

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.KeyType
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Japanese on the romaji layout (docs/CJK.md, "Japanese"): romaji to kana, kana to kanji, and typing it. */
class JapaneseTest {

    private fun kana(keys: String): String {
        var s = ""
        for (c in keys) s = Romaji.type(s, c.toString())
        return Romaji.finish(s)
    }

    @Test
    fun romajiBecomesKana() {
        for ((keys, want) in listOf(
            "aiueo" to "あいうえお", "ka" to "か", "kya" to "きゃ", "shi" to "し", "si" to "し", "chi" to "ち", "ti" to "ち",
            "tsu" to "つ", "tu" to "つ", "fu" to "ふ", "hu" to "ふ", "ja" to "じゃ", "zya" to "じゃ", "jya" to "じゃ",
            "kka" to "っか", "matte" to "まって", "nihon" to "にほん", "nihongo" to "にほんご", "kanji" to "かんじ",
            "konnnichiha" to "こんにちは", "nn" to "ん", "honn" to "ほん", "kan'i" to "かんい", "xa" to "ぁ", "xtsu" to "っ",
            "ltu" to "っ", "sha" to "しゃ", "cha" to "ちゃ", "wo" to "を", "vu" to "ゔ", "fa" to "ふぁ", "thi" to "てぃ",
            "gakkou" to "がっこう", "toukyou" to "とうきょう", "arigatou" to "ありがとう", "shinbun" to "しんぶん",
            "kyouha" to "きょうは", "onnna" to "おんな", "tenki" to "てんき", "denwa" to "でんわ", "sanpo" to "さんぽ",
        )) assertEquals(want, kana(keys), keys)
    }

    @Test
    fun lettersWaitForTheirSyllable() {
        assertEquals("か", Romaji.type("", "k").let { Romaji.type(it, "a") })
        assertEquals("かk", Romaji.type("か", "k"))
        assertEquals("かky", Romaji.type("かk", "y"))
        assertEquals("かn", Romaji.type("か", "n"))
        assertEquals("かんk", Romaji.type("かn", "k"))
        assertEquals("かな", Romaji.type("かn", "a"))
        assertEquals("かっt", Romaji.type("かt", "t"))
        // shift does not make a capital: the kana are the same
        assertEquals("か", Romaji.type("k", "A"))
        assertEquals("カタカナ", Romaji.katakana("かたかな"))
        assertTrue(Romaji.isKana("ありがとう"))
        assertFalse(Romaji.isKana("ありがとu"))
    }

    // ---- the dictionary and the converter ----

    private val file = File("src/main/assets/dicts/ja.kconv")
    private val dict = assertNotNull(ConversionDictionary.open(file))
    private val converter = Converter(dict, japanese = true)

    @Test
    fun theDictionaryIsMozcsWithItsConnectionCosts() {
        assertTrue(dict.hasPos)
        assertTrue(dict.size > 150_000, "${dict.size}")
        // sorted, so a reading is found by halving
        for (i in listOf(0, 1, dict.size / 2, dict.size - 2)) assertTrue(dict.readingAt(i) < dict.readingAt(i + 1))
        val r = dict.find("にほん")
        assertTrue(r >= 0)
        assertTrue(dict.words(r).any { it.text == "日本" })
        assertEquals(-1, dict.find("ぬぬぬぬぬ"))
        assertTrue(dict.connection(0, 0) >= 0)
        // a damaged file is no dictionary
        assertEquals(null, ConversionDictionary.of(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun sentencesConvertAsAJapaneseKeyboardWould() {
        for ((reading, want) in listOf(
            "わたしはがくせいです" to "私は学生です",
            "きょうはいいてんきですね" to "今日はいい天気ですね",
            "にほんごをべんきょうしています" to "日本語を勉強しています",
            "とうきょうにいきたい" to "東京に行きたい",
            "でんしゃがおくれています" to "電車が遅れています",
            "くるまをうんてんする" to "車を運転する",
            "ありがとうございます" to "ありがとうございます",
        )) assertEquals(want, converter.best(reading)?.text, reading)
    }

    @Test
    fun theStripOffersTheWordTheKanaAndTheBeginnings() {
        val c = converter.candidates("かんじ", 40)
        assertTrue(c.take(3).any { it.text == "漢字" }, "$c")
        assertTrue(c.all { it.covers in 1..3 })
        assertTrue(c.any { it.text == "かんじ" && it.covers == 3 }) // as typed
        assertTrue(c.any { it.text == "カンジ" && it.covers == 3 })
        assertTrue(c.any { it.text == "感じ" })
        assertTrue(c.any { it.covers < 3 }, "the words of its beginning (かん: 缶, 間 ...)")
        // a longer word that starts with what is typed
        assertTrue(converter.candidates("ありがと", 40).any { it.text.startsWith("ありがとう") || it.text.startsWith("有難う") })
        assertEquals(c.map { it.text }.distinct(), c.map { it.text })
    }

    @Test
    fun aLongSentenceConvertsInFewMilliseconds() {
        val reading = "きのうともだちとえいがをみましたがとてもおもしろかったです"
        repeat(20) { converter.candidates(reading, 40) } // warm
        val runs = 50
        val t0 = System.nanoTime()
        repeat(runs) { converter.candidates(reading, 40) }
        val ms = (System.nanoTime() - t0) / 1e6 / runs
        println("ja conversion of ${reading.length} kana: %.2f ms".format(ms))
        assertTrue(ms < 50, "$ms ms")
    }

    // ---- typing ----

    /** Runs the background load at once. */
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
    private val provider = CjkSuggestionProvider(noWords, conversions = { if (it == "ja") file else null }, executorFactory = { Now() })

    @AfterTest
    fun tearDown() = provider.release()

    private var strip: List<Candidate> = emptyList()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {
            strip = candidates
        }
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private val ed = FakeTextEditor()

    private fun start(type: Int = InputType.TYPE_CLASS_TEXT, layout: String = Cjk.JAPANESE) {
        logic.languageId = layout
        provider.onInputStarted(layout, false)
        logic.startInput(ed, InputProfile.from(type, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(keys: String) {
        for (c in keys) when (c) {
            ' ' -> logic.onSpace()
            '<' -> logic.onDelete(0)
            '\n' -> logic.onEnter()
            else -> logic.onText(c.toString())
        }
    }

    @Test
    fun romajiTypesKanaAndSpaceConverts() {
        start()
        type("nihongo")
        assertEquals("[にほんご|]", ed.dump())
        assertEquals("日本語", strip.first().text)
        type(" ")
        assertEquals("日本語|", ed.dump(), "no space after it")
        type("wo")
        assertEquals("日本語[を|]", ed.dump())
        type("\n")
        assertEquals("日本語を|", ed.dump(), "enter commits the kana as typed")
        type(" ")
        assertEquals("日本語を |", ed.dump(), "with nothing typed, space is a space")
    }

    @Test
    fun aCandidateOfTheBeginningLeavesTheRestToConvert() {
        start()
        type("toukyounikimasu")
        val i = strip.indexOfFirst { it.text == "東京" && it.covers == 5 }
        assertTrue(i >= 0, "$strip")
        logic.onCandidate(i)
        assertEquals("東京[にきます|]", ed.dump())
        assertTrue(strip.first().text.startsWith("に"), "${strip.first()}")
        type(" ")
        assertFalse(ed.dump().contains('['))
    }

    @Test
    fun backspaceTakesOneKanaAndMarksCommitTheReading() {
        start()
        type("kanji<")
        assertEquals("[かん|]", ed.dump())
        type("<<<")
        assertEquals("|", ed.dump())
        type("hon。")
        assertEquals("ほん。|", ed.dump(), "a trailing n is ん when the word ends")
    }

    @Test
    fun thePunctuationKeysAreJapanese() {
        val l = SwipeTestSupport.repo.get(Cjk.JAPANESE)
        assertEquals("ja-JP", l.locale)
        assertEquals("、", l.keys.single { it.type == KeyType.COMMA }.text)
        assertEquals("。", l.keys.single { it.type == KeyType.PERIOD }.text)
        assertTrue(l.keys.any { it.text == "ー" })
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift(Cjk.JAPANESE, AutoShift.ONCE))
        assertTrue(AddedLayouts.isAdded(Cjk.JAPANESE))
    }

    @Test
    fun withoutThePackKanaAreTypedAsTheyAre() {
        val bare = CjkSuggestionProvider(noWords, executorFactory = { Now() })
        try {
            bare.onInputStarted(Cjk.JAPANESE, false)
            val r = bare.suggest(SuggestionRequest("かんじ", emptyList(), Cjk.JAPANESE, "ja-JP", 40, false, false))
            assertEquals(listOf("かんじ", "カンジ"), r.map { it.text })
        } finally {
            bare.release()
        }
    }

    @Test
    fun passwordFieldsTypeLatinLetters() {
        start(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        type("ka")
        assertEquals("ka|", ed.dump())
    }
}
