package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Vietnamese Telex ([VietnameseTelex]) and its switch on the Vietnamese layout (docs/MULTILANGUAGE.md, "Vietnamese Telex"). */
class VietnameseTelexTest {

    private fun telex(keys: String): String {
        val t = VietnameseTelex()
        var word = ""
        for (c in keys) word = t.type(word, c.toString())
        return word
    }

    @Test
    fun marks() {
        for ((keys, want) in listOf(
            "aa" to "â", "aw" to "ă", "ee" to "ê", "oo" to "ô", "ow" to "ơ", "uw" to "ư", "dd" to "đ", "w" to "ư", "tw" to "tư",
            "nguowi" to "ngươi", "muaw" to "mưa", "quaw" to "quă", "did" to "đi",
        )) assertEquals(want, telex(keys), keys)
    }

    @Test
    fun tones() {
        for ((keys, want) in listOf(
            "as" to "á", "af" to "à", "ar" to "ả", "ax" to "ã", "aj" to "ạ", "asz" to "a",
            "tieengs" to "tiếng", "vieetj" to "việt", "nguowif" to "người", "dduwowcj" to "được", "hoaf" to "hòa",
            "hoafn" to "hoàn", "tosan" to "toán", "thuyr" to "thủy", "quys" to "quý", "gif" to "gì", "giaf" to "già",
            "hoawjc" to "hoặc", "khoer" to "khỏe", "Vieetj" to "Việt", "VIEETJ" to "VIỆT", "Ddaay" to "Đây",
            "tooi" to "tôi", "laf" to "là", "cuar" to "của", "nhuwngx" to "những", "trowif" to "trời",
        )) assertEquals(want, telex(keys), keys)
    }

    @Test
    fun theSameKeyAgainTakesTheChangeBack() {
        for ((keys, want) in listOf(
            "aaa" to "aa", "ass" to "as", "ddd" to "dd", "ww" to "w", "uww" to "uw", "aww" to "aw", "ooo" to "oo",
            // after an undo the rest of the word is typed as it is
            "asss" to "ass", "aaaa" to "aaa",
            // a tone already there, typed again later in the word: taken back too
            "hoasns" to "hoans",
        )) assertEquals(want, telex(keys), keys)
    }

    @Test
    fun wordsThatCannotBeVietnameseStayAsTyped() {
        for (w in listOf("string", "facebook", "street", "ok", "chrome", "xyz", "bcd")) assertEquals(w, telex(w), w)
    }

    // the switch, on the layout

    /** Keeps the keys when they are a word of the fake other language, more frequent than Telex's word in the fake Vietnamese. */
    private val english = mapOf("this" to 218, "is" to 226, "was" to 218, "best" to 187, "boss" to 152, "yes" to 176, "with" to 219, "sex" to 167)
    private val vietnamese = mapOf("thí" to 167, "í" to 117, "bét" to 111, "sẽ" to 211)
    private val asked = ArrayList<Pair<String, String>>()
    private val previousAsked = ArrayList<String?>()
    private val provider = object : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
        override fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String?): Boolean {
            asked += keys to word
            previousAsked += previous
            return (english[keys] ?: -1) > (vietnamese[word] ?: 0)
        }
    }
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private var ed = FakeTextEditor()

    private fun typeOn(layout: String, keys: String, on: Boolean, type: Int = InputType.TYPE_CLASS_TEXT): String {
        logic.config.vietnameseTelex = on
        logic.languageId = layout
        logic.startInput(ed, InputProfile.from(type, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
        for (c in keys) if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        return ed.dump()
    }

    @Test
    fun telexOnTheVietnameseLayout() {
        assertEquals("tiếng việt [người|]", typeOn("vi_qwerty", "tieengs vieetj nguowif", on = true))
    }

    @Test
    fun offTypesEveryLetterAsItselfAsIn0133() {
        assertEquals("tieengs vieetj [nguowif|]", typeOn("vi_qwerty", "tieengs vieetj nguowif", on = false))
    }

    @Test
    fun noOtherLayoutHasTelex() {
        assertEquals("[aas|]", typeOn("en_qwerty", "aas", on = true))
    }

    @Test
    fun theCroatianLayoutKeepsItsLetters() {
        assertEquals("[dd|]", typeOn("hr_qwertz", "dd", on = true))
    }

    @Test
    fun theKeysOfTheWordAreKnownOnlyForTheWordTypedFromItsStart() {
        val t = VietnameseTelex()
        var w = ""
        for (c in "thiss") w = t.type(w, c.toString())
        assertEquals("this", w, "an undo")
        assertEquals("thiss", t.keysOf(w))
        assertEquals(null, t.keysOf("thi"), "another word")
        val u = VietnameseTelex()
        assertEquals("tiê", u.type("tie", "e"))
        assertEquals(null, u.keysOf("tiê"), "not typed from its first letter here")
    }

    @Test
    fun aWordOfAnotherLanguageInUseEndsAsTyped() {
        // the probes: English words Telex would change, more frequent in English than what Telex makes of them in Vietnamese
        for ((keys, telexWord) in listOf("this" to "thí", "is" to "í", "was" to "ứa", "best" to "bét", "yes" to "ýe", "with" to "ưith")) {
            assertEquals("[$telexWord|]", typeOn("vi_qwerty", keys, on = true), keys)
            logic.onSpace()
            assertEquals("$keys |", ed.dump(), keys)
            ed = FakeTextEditor()
        }
        // a more frequent Vietnamese word stays: sex gives sẽ
        assertEquals("[sẽ|]", typeOn("vi_qwerty", "sex", on = true))
        logic.onSpace()
        assertEquals("sẽ |", ed.dump())
    }

    @Test
    fun withAutoCorrectOffOrOnEnterTheWordShownIsTheWordThatGoesIn() {
        logic.config.autoCorrect = false
        assertEquals("[thí|]", typeOn("vi_qwerty", "this", on = true))
        logic.onSpace()
        assertEquals("thí |", ed.dump(), "auto-correct off: no word is put in place of the one shown")
        assertEquals(emptyList(), asked)
        logic.config.autoCorrect = true
        ed = FakeTextEditor()
        typeOn("vi_qwerty", "this", on = true)
        logic.onEnter()
        assertTrue(ed.dump().startsWith("thí"), ed.dump())
        assertEquals(emptyList(), asked, "Enter changes no word")
    }

    @Test
    fun theWordBeforeIsGivenAcrossASentenceEndButNotALineBreak() {
        typeOn("vi_qwerty", "i did", on = true)
        logic.onSpace()
        assertEquals("i", previousAsked.last()?.lowercase())
        ed = FakeTextEditor()
        typeOn("vi_qwerty", "ok. did", on = true)
        logic.onSpace()
        assertEquals("ok", previousAsked.last()?.lowercase(), "the language of the sentence before")
        ed = FakeTextEditor()
        typeOn("vi_qwerty", "ok", on = true, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        logic.onEnter()
        assertTrue(ed.dump().contains("\n"), ed.dump())
        for (c in "did") logic.onText(c.toString())
        logic.onSpace()
        assertEquals(null, previousAsked.last(), "not across a line break")
    }

    @Test
    fun backspaceRightAfterBringsTheTelexWordBackAndItStays() {
        typeOn("vi_qwerty", "this", on = true)
        logic.onSpace()
        assertEquals("this |", ed.dump())
        logic.onDelete(0)
        assertEquals("[thí|]", ed.dump())
        logic.onSpace()
        assertEquals("thí |", ed.dump(), "the word the user brought back is not given back again")
    }

    @Test
    fun vietnameseWordsStayVietnamese() {
        for ((keys, want) in listOf(
            "vieetj" to "việt", "nguowif" to "người", "hoaf" to "hòa", "thuyr" to "thủy", "tosan" to "toán", "khuyeens" to "khuyến",
            "quys" to "quý", "gif" to "gì", "giaf" to "già", "ddoongf" to "đồng", "hoawjc" to "hoặc", "muwa" to "mưa",
        )) {
            typeOn("vi_qwerty", keys, on = true)
            logic.onSpace()
            assertEquals("$want |", ed.dump(), keys)
            ed = FakeTextEditor()
        }
    }

    @Test
    fun offTheProviderIsNeverAskedAndNothingIsGivenBack() {
        typeOn("vi_qwerty", "this", on = false)
        logic.onSpace()
        assertEquals("this |", ed.dump())
        assertEquals(emptyList(), asked)
    }

    @Test
    fun telexIsOffInFieldsWithoutAWordOnTheStrip() {
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )) {
            ed = FakeTextEditor()
            assertEquals("vieetj|", typeOn("vi_qwerty", "vieetj", on = true, type = type), "$type")
        }
    }
}
