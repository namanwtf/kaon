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

/** Chinese (Simplified) on the Pinyin layout (docs/CJK.md, "Chinese"): Pinyin letters to characters and words, and typing it. */
class ChineseTest {
    private val file = File("src/main/assets/dicts/zh.kconv")
    private val dict = assertNotNull(ConversionDictionary.open(file))
    private val converter = Converter(dict, japanese = false)

    @Test
    fun theDictionaryHasWordsAndEveryCommonCharacter() {
        assertFalse(dict.hasPos)
        assertTrue(dict.size > 150_000, "${dict.size}")
        for ((letters, word) in listOf("zhongguo" to "中国", "nihao" to "你好", "de" to "的", "shi" to "是", "lv" to "绿", "nv" to "女")) {
            val r = dict.find(letters)
            assertTrue(r >= 0, letters)
            assertTrue(dict.words(r).any { it.text == word }, "$letters: ${dict.words(r).map { it.text }}")
        }
    }

    @Test
    fun pinyinConvertsToWordsAndSentences() {
        for ((letters, want) in listOf(
            "zhongguo" to "中国", "zhongguoren" to "中国人", "woshixuesheng" to "我是学生", "nihao" to "你好", "xiexie" to "谢谢",
            "jintiantianqihenhao" to "今天天气很好", "wohenxihuanzhege" to "我很喜欢这个", "beijingdaxue" to "北京大学", "diannao" to "电脑",
        )) {
            val b = converter.best(letters)
            assertEquals(want, b?.text, letters)
            assertEquals(letters.length, b?.covers, letters)
        }
    }

    @Test
    fun aHalfTypedSyllableIsOfferedTheWordsItStarts() {
        // zhongg: the words that start so (中国), and the characters of zhong (中) for the start only
        val c = converter.candidates("zhongg", 40)
        assertTrue(c.any { it.text == "中国" && it.covers == 6 }, "$c")
        assertTrue(c.any { it.text == "中" && it.covers == 5 }, "$c")
        // the best conversion stops where no word covers the letters: the rest stays to be typed on
        assertEquals(5, converter.best("zhongg")?.covers)
    }

    @Test
    fun aSentenceConvertsInFewMilliseconds() {
        val letters = "womenmingtianyiqiqubeijingkankantiananmenguangchang"
        repeat(20) { converter.candidates(letters, 40) }
        val runs = 50
        val t0 = System.nanoTime()
        repeat(runs) { converter.candidates(letters, 40) }
        val ms = (System.nanoTime() - t0) / 1e6 / runs
        println("zh conversion of ${letters.length} letters: %.2f ms".format(ms))
        assertTrue(ms < 50, "$ms ms")
    }

    // ---- typing ----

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
    private val provider = CjkSuggestionProvider(noWords, conversions = { if (it == "zh") file else null }, executorFactory = { Now() })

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

    private fun start() {
        logic.languageId = Cjk.CHINESE
        provider.onInputStarted(Cjk.CHINESE, false)
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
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
    fun lettersComposeAndSpaceTakesTheFirstWord() {
        start()
        type("nihao")
        assertEquals("[nihao|]", ed.dump())
        assertEquals("你好", strip.first().text)
        type(" ")
        assertEquals("你好|", ed.dump())
        type("zhongguo<")
        assertEquals("你好[zhonggu|]", ed.dump())
        type("o，")
        assertEquals("你好zhongguo，|", ed.dump(), "a mark commits the letters as typed")
    }

    /** The translation bar's Translate tap writes a reading still being typed as Space would, until all of it is text. */
    @Test
    fun aReadingIsWrittenBeforeItIsTranslated() {
        start()
        type("nihaozhongguo")
        assertTrue(logic.readingPending)
        logic.commitReadingForTranslation()
        assertFalse(logic.readingPending)
        assertEquals("你好中国|", ed.dump())
        // nothing pending: nothing changes
        logic.commitReadingForTranslation()
        assertEquals("你好中国|", ed.dump())
        // letters no word covers are written as typed rather than lost
        type("xq")
        logic.commitReadingForTranslation()
        assertFalse(logic.readingPending)
        assertFalse(ed.dump().contains('['), ed.dump())
    }

    @Test
    fun pickingAWordOfTheStartLeavesTheRest() {
        start()
        type("woaini")
        val i = strip.indexOfFirst { it.text == "我" && it.covers == 2 }
        assertTrue(i >= 0, "$strip")
        logic.onCandidate(i)
        assertEquals("我[aini|]", ed.dump())
        type("\n")
        assertEquals("我aini|", ed.dump(), "enter: the letters as typed")
    }

    @Test
    fun theLayoutHasChinesePunctuation() {
        val l = SwipeTestSupport.repo.get(Cjk.CHINESE)
        assertEquals("zh-CN", l.locale)
        assertEquals("，", l.keys.single { it.type == KeyType.COMMA }.text)
        assertEquals("。", l.keys.single { it.type == KeyType.PERIOD }.text)
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift(Cjk.CHINESE, AutoShift.ONCE))
        assertTrue(AddedLayouts.isAdded(Cjk.CHINESE))
    }
}
