package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals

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

    private val provider = object : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
    }
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private val ed = FakeTextEditor()

    private fun typeOn(layout: String, keys: String, on: Boolean): String {
        logic.config.vietnameseTelex = on
        logic.languageId = layout
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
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
}
