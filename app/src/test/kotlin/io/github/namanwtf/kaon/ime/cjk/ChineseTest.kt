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

    @Test
    fun initialsAloneFindTheirWords() {
        // zg: 中国 among the likeliest words of those initials, nh: 你好, and three syllables (zgr: 中国人)
        for ((letters, word) in listOf("zg" to "中国", "nh" to "你好", "bj" to "北京", "xx" to "学习", "zgr" to "中国人")) {
            val c = converter.candidates(letters, 40)
            assertTrue(c.take(12).any { it.text == word && it.covers == letters.length }, "$letters: $c")
        }
        // two initials words in a row
        assertEquals(4, converter.best("nhzg")?.covers)
        // initials are only read where everything typed is consonants: a syllable being typed is never taken for them
        assertEquals(5, converter.best("zhongg")?.covers)
        assertEquals(1, converter.best("zhang")?.text?.length)
        assertTrue(Converter.consonants("zg", 0, 2, 2))
        assertFalse(Converter.consonants("zga", 0, 3, 2))
        assertFalse(Converter.consonants("z", 0, 1, 2))
    }

    @Test
    fun anApostropheSplitsTwoSyllables() {
        assertEquals("西安", converter.best("xi'an")?.text)
        assertEquals("方案", converter.best("fang'an")?.text)
        // without it, xian is one syllable as well (先, 现 ...)
        assertTrue(converter.candidates("xian", 40).any { it.text == "先" })
        assertTrue(converter.candidates("xi'an", 40).none { it.text == "先" }, "${converter.candidates("xi'an", 40)}")
        // an apostrophe where none is needed is a break between two words: 中 and a word of guo
        assertEquals(9, converter.best("zhong'guo")?.covers)
        assertTrue(converter.best("zhong'guo")!!.text.startsWith("中"))
        // a trailing one waits for the next syllable
        val c = converter.candidates("xi'", 40)
        assertTrue(c.any { it.text == "西安" }, "$c")
    }

    @Test
    fun withTheShortcutsOffTheLettersConvertAsIn0137() {
        // a reading of consonants is only letters: nothing for zg (0.1.37 had no word for it)
        assertEquals(emptyList(), converter.candidates("zg", 40, shortcuts = false))
        assertEquals(null, converter.best("nhzg", shortcuts = false))
        // every reading with a vowel converts the same either way: the dictionary's records of 0.1.37 are unchanged, and the
        // readings it added (in capitals, or with an apostrophe) are read only for initials or an apostrophe typed
        for (letters in listOf("zhongguo", "zhongg", "xian", "xi", "x", "fangan", "nihao", "woaini", "jintiantianqihenhao", "shi", "e", "an")) {
            assertEquals(converter.candidates(letters, 40, shortcuts = false), converter.candidates(letters, 40), letters)
        }
    }

    // ---- Traditional characters ----

    private val tableFile = File("src/main/assets/dicts/zh-hant.kconv")
    private val table = assertNotNull(ConversionDictionary.open(tableFile))

    @Test
    fun openccWritesTraditionalCharactersPhraseFirst() {
        for ((simplified, traditional) in listOf(
            "中国" to "中國", "你好" to "你好", "头发" to "頭髮", "发展" to "發展", "学习汉语" to "學習漢語", "电脑" to "電腦",
            "台湾" to "臺灣", "后来" to "後來", "皇后" to "皇后", "abc中国" to "abc中國", "" to "",
        )) assertEquals(traditional, Variant.convert(table, simplified), simplified)
    }

    @Test
    fun theTraditionalLayoutConvertsTheSameReadings() {
        val hant = Converter(dict, japanese = false, variant = table)
        assertEquals("中國", hant.best("zhongguo")?.text)
        assertEquals("我是學生", hant.best("woshixuesheng")?.text)
        assertEquals("今天天氣很好", hant.best("jintiantianqihenhao")?.text)
        val c = hant.candidates("toufa", 40)
        assertEquals("頭髮", c.first().text, "$c")
        assertTrue(c.none { it.text == "头发" })
        // a learned word is written as it was picked
        assertEquals("中國", hant.candidates("zhongguo", 40, mapOf("zhongguo" to "中國")).first().text)
        val letters = "womenmingtianyiqiqubeijingkankantiananmenguangchang"
        repeat(20) { hant.candidates(letters, 40) }
        val t0 = System.nanoTime()
        repeat(50) { hant.candidates(letters, 40) }
        val ms = (System.nanoTime() - t0) / 1e6 / 50
        println("zh-Hant conversion of ${letters.length} letters: %.2f ms".format(ms))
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
    private val provider = CjkSuggestionProvider(
        noWords, conversions = { when (it) { "zh" -> file; "zh-hant" -> tableFile; else -> null } }, executorFactory = { Now() },
    )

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

    private fun start(layout: String = Cjk.CHINESE, p: CjkSuggestionProvider = provider) {
        ed = FakeTextEditor()
        logic.languageId = layout
        p.onInputStarted(layout, false)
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
    fun anApostropheTypedGoesIntoTheReading() {
        start()
        type("xi'an")
        assertEquals("[xi'an|]", ed.dump())
        assertEquals("西安", strip.first().text)
        type(" ")
        assertEquals("西安|", ed.dump())
        // with nothing typed it is an apostrophe; a second one in a row ends the reading
        type("'")
        assertEquals("西安'|", ed.dump())
        type("xi''")
        assertEquals("西安'xi''|", ed.dump())
    }

    @Test
    fun withTheShortcutsOffAnApostropheIsTypedAsIn0137() {
        val off = CjkSuggestionProvider(noWords, conversions = { if (it == "zh") file else null }, executorFactory = { Now() })
        try {
            ed = FakeTextEditor()
            off.onInputStarted(Cjk.CHINESE, false)
            val offLogic = InputLogic(off, object : InputLogic.Listener {
                override fun onSuggestions(candidates: List<Candidate>) {
                    strip = candidates
                }
                override fun onAutoShift(shift: AutoShift) {}
            }) { 10_000L }
            offLogic.config.zhShortcuts = false
            offLogic.languageId = Cjk.CHINESE
            offLogic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
            for (c in "xi'an") offLogic.onText(c.toString())
            assertEquals("xi'[an|]", ed.dump(), "the apostrophe commits the letters before it and is typed")
            offLogic.onEnter()
            for (c in "zg") offLogic.onText(c.toString())
            assertEquals(emptyList(), strip, "consonants are only letters")
        } finally {
            off.release()
        }
    }

    @Test
    fun initialsTypedConvert() {
        start()
        type("zg")
        val i = strip.indexOfFirst { it.text == "中国" }
        assertTrue(i >= 0, "$strip")
        logic.onCandidate(i)
        assertEquals("中国|", ed.dump())
    }

    @Test
    fun theTraditionalLayoutTypesTraditionalCharacters() {
        start(Cjk.CHINESE_TRADITIONAL)
        type("zhongguo")
        assertEquals("中國", strip.first().text)
        type(" toufa ")
        assertEquals("中國頭髮|", ed.dump())
        // without OpenCC's table (a pack not complete) nothing is converted: the letters are typed as they are
        val bare = CjkSuggestionProvider(noWords, conversions = { if (it == "zh") file else null }, executorFactory = { Now() })
        try {
            bare.onInputStarted(Cjk.CHINESE_TRADITIONAL, false)
            assertEquals(emptyList(), bare.suggest(SuggestionRequest("zhongguo", emptyList(), Cjk.CHINESE_TRADITIONAL, "zh-TW", 40, false, false)))
        } finally {
            bare.release()
        }
        val l = SwipeTestSupport.repo.get(Cjk.CHINESE_TRADITIONAL)
        assertEquals("zh-TW", l.locale)
        assertTrue(AddedLayouts.isAdded(Cjk.CHINESE_TRADITIONAL), "added")
        assertTrue(Cjk.converts(Cjk.CHINESE_TRADITIONAL), "converts")
        assertTrue(Cjk.traditional(Cjk.CHINESE_TRADITIONAL) && !Cjk.traditional(Cjk.CHINESE), "traditional")
        assertEquals("zh-hant", Cjk.learnedLanguage(Cjk.CHINESE_TRADITIONAL))
    }

    @Test
    fun theLayoutHasChinesePunctuation() {
        val l = SwipeTestSupport.repo.get(Cjk.CHINESE)
        assertEquals("zh-CN", l.locale)
        assertEquals("，", l.keys.single { it.type == KeyType.COMMA }.text)
        assertEquals("。", l.keys.single { it.type == KeyType.PERIOD }.text)
        assertEquals("'", l.keys.single { it.type == KeyType.COMMA }.popups.firstOrNull(), "the apostrophe that splits syllables")
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift(Cjk.CHINESE, AutoShift.ONCE))
        assertTrue(AddedLayouts.isAdded(Cjk.CHINESE))
    }
}
