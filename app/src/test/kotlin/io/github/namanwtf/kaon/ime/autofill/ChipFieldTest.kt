package io.github.namanwtf.kaon.ime.autofill

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.InputProfile
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Where the autofill chips may show, by the field's input type (the one thing Android tells a keyboard about a field). */
class ChipFieldTest {
    private val text = InputType.TYPE_CLASS_TEXT
    private val multi = InputType.TYPE_TEXT_FLAG_MULTI_LINE

    private val passwords = listOf(
        text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        text or InputType.TYPE_TEXT_VARIATION_PASSWORD or multi,
        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
    )

    @Test
    fun onlyAFieldWithoutAnEditorGetsNoChips() {
        assertEquals(ChipField.NONE, ChipField.of(InputType.TYPE_NULL))
        assertEquals(ChipField.NONE, ChipField.of(InputType.TYPE_NULL, EditorInfo.IME_ACTION_SEARCH))
    }

    @Test
    fun passwordFieldsShowChipsAtOnceLikeTheRestOfTheirLoginForm() {
        for (t in passwords) {
            assertEquals(ChipField.AT_ONCE, ChipField.of(t), "input type $t")
            assertTrue(InputProfile.isPasswordType(t), "the one password test: $t")
            assertTrue(InputProfile.from(t, 0, null, 0).isPassword, "the keyboard's password check is the same test: $t")
        }
        for (t in listOf(text, text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE)) {
            assertFalse(InputProfile.isPasswordType(t), "input type $t")
            assertFalse(InputProfile.from(t, 0, null, 0).isPassword, "input type $t")
        }
    }

    @Test
    fun searchBoxesShowChipsOnlyOnceSomethingIsTyped() {
        assertEquals(ChipField.ONCE_TYPED, ChipField.of(text, EditorInfo.IME_ACTION_SEARCH))
        assertEquals(ChipField.ONCE_TYPED, ChipField.of(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI))
        assertEquals(ChipField.ONCE_TYPED, ChipField.of(text or InputType.TYPE_TEXT_VARIATION_FILTER))
        assertEquals(ChipField.ONCE_TYPED, ChipField.of(text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, EditorInfo.IME_ACTION_SEARCH))
        // other actions on a plain single line (a username's Next, a login's Go or Done) stay at once
        for (a in listOf(EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_SEND, 0)) {
            assertEquals(ChipField.AT_ONCE, ChipField.of(text, a), "action $a")
        }
        // a personal kind or a number with the action Search is still that kind
        assertEquals(ChipField.AT_ONCE, ChipField.of(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_SEARCH))
        assertEquals(ChipField.AT_ONCE, ChipField.of(InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_SEARCH))
        assertFalse(ChipField.isProse(text or InputType.TYPE_TEXT_VARIATION_FILTER), "a search box is a single line: a correction does not hide its chips")
    }

    @Test
    fun personalDetailAndLoginFieldsShowChipsAtOnce() {
        for (t in listOf(
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or multi, // a multi-line address is still an address
            text or InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
            text or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_NUMBER, // a one-time code, a card number
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED,
            InputType.TYPE_CLASS_DATETIME, // a card's expiry
            // a single line that says nothing about itself: a username, an address line; the service answering says what it is
            text,
            text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
            text or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
        )) assertEquals(ChipField.AT_ONCE, ChipField.of(t, EditorInfo.IME_ACTION_NEXT), "input type $t")
    }

    @Test
    fun proseShowsChipsOnlyOnceSomethingIsTyped() {
        for (t in listOf(
            text or multi,
            text or multi or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT,
            text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            text or InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT or multi, // a web page's text area
        )) {
            assertEquals(ChipField.ONCE_TYPED, ChipField.of(t), "input type $t")
            assertTrue(ChipField.isProse(t), "input type $t")
        }
    }

    @Test
    fun proseIsWhereTheChipsStepAsideForACorrection() {
        assertTrue(ChipField.isProse(text or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or multi), "a multi-line address shows its corrections")
        assertFalse(ChipField.isProse(text))
        assertFalse(ChipField.isProse(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(ChipField.isProse(InputType.TYPE_CLASS_NUMBER))
        assertFalse(ChipField.isProse(InputType.TYPE_CLASS_PHONE))
    }
}
