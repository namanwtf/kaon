package io.github.namanwtf.kaon.ime.cjk

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Korean on the 2-set layout (docs/CJK.md, "Korean"): Hangul composition, the layout, typing it, and its suggestions. */
class KoreanTest {

    private fun typed(keys: String): String = Hangul.compose(keys)

    @Test
    fun keysMakeSyllables() {
        for ((keys, want) in listOf(
            "ㅎㅏㄴㄱㅡㄹ" to "한글", "ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ" to "안녕하세요", "ㄱㅏㅁㅅㅏㅎㅏㅂㄴㅣㄷㅏ" to "감사합니다",
            "ㅅㅏㄹㅏㅇ" to "사랑", "ㄷㅏㄹㄱ" to "닭", "ㄱㅏㅂㅅ" to "값", "ㅇㅏㄴㅈㄷㅏ" to "앉다", "ㅇㅣㄹㄱㄷㅏ" to "읽다",
            "ㄱㅗㅏ" to "과", "ㅇㅗㅐ" to "왜", "ㄷㅗㅣ" to "되", "ㅁㅜㅓ" to "뭐", "ㄱㅜㅔ" to "궤", "ㅇㅜㅣ" to "위",
            "ㅇㅡㅣ" to "의", "ㅂㅏㄲ" to "밖", "ㅇㅣㅆㄷㅏ" to "있다", "ㄸㅏㄹㄱㅣ" to "딸기", "ㅃㅏㅇ" to "빵", "ㅉㅏㅁㅃㅗㅇ" to "짬뽕",
            "ㅋㅋㅋ" to "ㅋㅋㅋ", "ㅏ" to "ㅏ", "ㅗㅏ" to "ㅘ", "ㅂㅜㄹㄹㅗㄱㅗㄱㅣ" to "불로고기",
        )) assertEquals(want, typed(keys), keys)
    }

    @Test
    fun aVowelTakesTheFinalBeforeIt() {
        // the last consonant moves on to start the next syllable; a double final leaves its first part
        assertEquals("가나", typed("ㄱㅏㄴㅏ"))
        assertEquals("갑사", typed("ㄱㅏㅂㅅㅏ"))
        assertEquals("달가", typed("ㄷㅏㄹㄱㅏ"))
        assertEquals("까치", typed("ㄲㅏㅊㅣ"))
        assertEquals("바까", typed("ㅂㅏㄲㅏ"))
        assertEquals("아이", typed("ㅇㅏㅇㅣ"))
    }

    @Test
    fun doubledConsonantsComeOnlyFromTheirOwnKeys() {
        assertEquals("각기", typed("ㄱㅏㄱㄱㅣ")) // ㄱ then ㄱ is two letters, never ㄲ
        assertEquals("ㄱㄱ", typed("ㄱㄱ"))
        // ㄸ ㅃ ㅉ are never finals: they start the next syllable
        assertEquals("가ㄸ", typed("ㄱㅏㄸ"))
        assertEquals("가따", typed("ㄱㅏㄸㅏ"))
        // a consonant that cannot join the final starts a new letter
        assertEquals("값ㅇ", typed("ㄱㅏㅂㅅㅇ"))
        // vowels that do not join stay apart
        assertEquals("아ㅏ", typed("ㅇㅏㅏ"))
    }

    @Test
    fun backspaceTakesBackOneKey() {
        fun steps(word: String): List<String> {
            val out = ArrayList<String>()
            var s = word
            while (s.isNotEmpty()) {
                s = Hangul.backspace(s)
                out += s
            }
            return out
        }
        assertEquals(listOf("갑", "가", "ㄱ", ""), steps("값"))
        assertEquals(listOf("고", "ㄱ", ""), steps("과"))
        assertEquals(listOf("한그", "한ㄱ", "한", "하", "ㅎ", ""), steps("한글"))
        assertEquals(listOf("오", "ㅇ", ""), steps("왜"))
        assertEquals(listOf("ㅗ", ""), steps("ㅘ"))
        assertEquals(listOf("ab"), steps("abc").take(1))
        // after a backspace the syllable goes on: ㅎㅏㄴ, back, ㅁ is 함
        assertEquals("함", Hangul.type(Hangul.backspace("한"), "ㅁ"))
        // surrogate pairs go whole
        assertEquals("가", Hangul.backspace("가\uD83D\uDE00"))
    }

    @Test
    fun keysAndComposeAreInverse() {
        for (w in listOf("한글", "값이", "갑사", "닭고기", "앉아요", "읽었어", "괜찮아", "뭐해", "의사", "없어요", "많이", "삶")) {
            assertEquals(w, Hangul.compose(Hangul.keys(w)), w)
        }
        assertEquals("ㄱㅏㅂㅅ", Hangul.keys("값"))
        assertEquals("ㄱㅗㅏ", Hangul.keys("과"))
        assertEquals("ok", Hangul.keys("ok"))
    }

    @Test
    fun everyWordOfTheDictionaryIsItsOwnKeys() {
        val d = KdicDictionary.read(File("src/main/assets/dicts/ko.kdic").readBytes())
        assertTrue(d.wordCount > 40_000, "${d.wordCount}")
        var n = 0
        d.forEachEntry { word, _, _, _ ->
            val shown = Hangul.compose(word)
            assertTrue(shown.all { Hangul.isSyllable(it) }, "$word -> $shown")
            assertEquals(word, Hangul.keys(shown), shown)
            n++
        }
        assertEquals(d.wordCount, n)
        for (w in listOf("안녕하세요", "감사합니다", "사랑해", "괜찮아", "있어요", "뭐해")) assertTrue(d.contains(Hangul.keys(w)), w)
        // strong profanity is flagged: never suggested unprompted
        assertTrue(d.flags(Hangul.keys("병신")) and WordFlags.OFFENSIVE != 0)
        assertEquals(0, d.flags(Hangul.keys("사랑")) and WordFlags.OFFENSIVE)
    }

    // ---- the layout ----

    @Test
    fun theLayoutIsDubeolsikWithTheDoubledConsonantsOnShift() {
        val l = SwipeTestSupport.repo.get(Cjk.KOREAN)
        assertEquals("ko-KR", l.locale)
        val rows = l.rows.map { r -> r.keys.filter { it.type == KeyType.LETTER } }.filter { it.isNotEmpty() }
        assertEquals(listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"), rows.map { r -> r.joinToString("") { it.text } })
        assertEquals("ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", rows[0].joinToString("") { it.shiftedText })
        // every jamo of the dictionary's words is on a key
        val keys = rows.flatten().flatMap { listOf(it.text, it.shiftedText) }.toSet()
        val d = KdicDictionary.read(File("src/main/assets/dicts/ko.kdic").readBytes())
        d.forEachEntry { word, _, _, _ -> for (c in word) assertTrue(c.toString() in keys, "$c of $word") }
        // no capital at a sentence start (a shifted key is another letter), and a language the user adds
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift(Cjk.KOREAN, AutoShift.ONCE))
        assertTrue(AddedLayouts.isAdded(Cjk.KOREAN))
        assertFalse(AddedLayouts.followsSubtype(Cjk.KOREAN, listOf("en_qwerty")))
        assertEquals("kore", KdicDictionaries.scriptOf("ko"))
        val method = File("src/main/res/xml/method.xml").readText()
        assertTrue("KeyboardLayoutSet=ko_dubeolsik" in method)
    }

    // ---- typing ----

    private val asked = ArrayList<SuggestionRequest>()
    private val stub = object : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            asked += request
            return emptyList()
        }
    }
    private var strip: List<Candidate> = emptyList()
    private fun logic(provider: SuggestionProvider) = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {
            strip = candidates
        }
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }

    private fun type(logic: InputLogic, ed: FakeTextEditor, keys: String) {
        for (c in keys) {
            when (c) {
                ' ' -> logic.onSpace()
                '<' -> logic.onDelete(0)
                else -> logic.onText(c.toString())
            }
        }
    }

    private fun start(logic: InputLogic, ed: FakeTextEditor, layout: String, type: Int = InputType.TYPE_CLASS_TEXT) {
        logic.languageId = layout
        logic.startInput(ed, InputProfile.from(type, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    @Test
    fun typingComposesSyllablesAndBackspaceTakesBackAKey() {
        val logic = logic(stub)
        val ed = FakeTextEditor()
        start(logic, ed, Cjk.KOREAN)
        type(logic, ed, "ㅎㅏㄴㄱㅡㄹ")
        assertEquals("[한글|]", ed.dump())
        type(logic, ed, "<")
        assertEquals("[한그|]", ed.dump())
        type(logic, ed, "<<")
        assertEquals("[한|]", ed.dump())
        type(logic, ed, "ㅏ")
        assertEquals("[하나|]", ed.dump())
        type(logic, ed, " ㄱㅏㅂㅅㅏ ")
        assertEquals("하나 갑사 |", ed.dump())
        // the provider is asked with the word as typed; the Korean wrapper turns it into keys
        assertTrue(asked.any { it.composing == "갑사" })
    }

    @Test
    fun hangulComposesInFieldsWithoutSuggestionsToo() {
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )) {
            val logic = logic(stub)
            val ed = FakeTextEditor()
            start(logic, ed, Cjk.KOREAN, type)
            type(logic, ed, "ㄷㅏㄹㄱ<ㅁ ")
            assertEquals("닮 |", ed.dump(), "type $type")
        }
    }

    @Test
    fun otherLayoutsTypeJamoAsTheyAre() {
        // the same keys on another layout (a jamo from a custom key) are letters as typed: nothing composes
        val logic = logic(stub)
        val ed = FakeTextEditor()
        start(logic, ed, "en_qwerty")
        type(logic, ed, "ㅎㅏㄴ<")
        assertEquals("[ㅎㅏ|]", ed.dump())
    }

    // ---- suggestions ----

    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
    private val provider = CjkSuggestionProvider(KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), store))

    @AfterTest
    fun tearDown() = provider.release()

    private fun suggest(composing: String, previous: List<String> = emptyList()): List<Candidate> {
        provider.onInputStarted(Cjk.KOREAN, false)
        return provider.suggest(SuggestionRequest(composing, previous, Cjk.KOREAN, "ko-KR", 3, false, true))
    }

    @Test
    fun aHalfTypedSyllableFindsItsWords() {
        // 안녕ㅎ: the ㅎ is not a syllable yet, and 안녕하 neither the start of 안녕하세요 as text; as keys both are
        assertTrue(suggest("안녕ㅎ").any { it.text == "안녕하세요" }, "${suggest("안녕ㅎ")}")
        assertTrue(suggest("안녕하").any { it.text == "안녕하세요" })
        // 감: the ㅁ may be the start of the next syllable (감사합니다), or the final
        assertTrue(suggest("감사합").any { it.text == "감사합니다" })
        val s = suggest("고마")
        assertEquals(CandidateKind.TYPED, s.first().kind)
        assertEquals("고마", s.first().text)
        assertTrue(s.all { Hangul.isHangulWord(it.text) && it.text.all { c -> Hangul.isSyllable(c) || Hangul.isJamo(c) } }, "$s")
        // nothing is ever corrected on space
        assertTrue(suggest("안녕하세오").none { it.autoCorrect })
    }

    @Test
    fun learnedWordsAreKeptAsTheirKeysAndShownAsSyllables() {
        val word = "케이온키보드"
        assertFalse(provider.knowsWord(word, Cjk.KOREAN))
        repeat(2) {
            suggest(word)
            provider.onWordCommitted(word, null, Cjk.KOREAN)
        }
        assertTrue(store.dictionaryNow("ko").isLearnedWord(Hangul.keys(word)))
        assertTrue(suggest("케이온").any { it.text == word }, "${suggest("케이온")}")
        // a Latin word typed on the Korean layout is not learned as Korean
        repeat(2) {
            suggest("hello")
            provider.onWordCommitted("hello", null, Cjk.KOREAN)
        }
        assertFalse(store.dictionaryNow("ko").isLearnedWord("hello"))
        // Settings, Learned words: shown as syllables, and forgotten from there
        val settings = io.github.namanwtf.kaon.ime.SettingsLearnedDataActions(io.github.namanwtf.kaon.ime.KaonLearnedDataActions(store))
        val item = settings.learnedWords()!!.single { it.language == "ko" }
        assertEquals(word, item.word)
        settings.forget(item)
        assertFalse(store.dictionaryNow("ko").isLearnedWord(Hangul.keys(word)))
    }

    @Test
    fun otherLayoutsAreUntouched() {
        val plain = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.store())
        try {
            for (w in listOf("hel", "thnk", "")) {
                val r = SuggestionRequest(w, listOf("i"), "en_qwerty", "en-US", 3, false, true)
                assertEquals(plain.suggest(r), provider.suggest(r), w)
            }
        } finally {
            plain.release()
        }
    }
}
