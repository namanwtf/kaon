package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.LayerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InputProfileTest {
    private fun text(variation: Int = 0, flags: Int = 0, ime: Int = 0, label: String? = null, actionId: Int = 0) =
        InputProfile.from(InputType.TYPE_CLASS_TEXT or variation or flags, ime, label, actionId)

    @Test
    fun plainTextUsesLettersWithSuggestions() {
        val p = text()
        assertEquals(LayerKind.LETTERS, p.layer)
        assertEquals(FieldVariant.TEXT, p.variant)
        assertTrue(p.composing)
        assertTrue(p.autoCorrect)
        assertFalse(p.incognito)
    }

    @Test
    fun emailFieldsGetTheEmailLayoutAndNoComposing() {
        for (v in listOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) {
            val p = text(v)
            assertEquals(FieldVariant.EMAIL, p.variant)
            assertFalse(p.composing)
            assertFalse(p.autoCorrect)
            assertFalse(p.incognito)
        }
    }

    @Test
    fun urlFieldsGetTheUrlLayout() {
        val p = text(InputType.TYPE_TEXT_VARIATION_URI)
        assertEquals(FieldVariant.URL, p.variant)
        assertFalse(p.composing)
    }

    @Test
    fun passwordFieldsAreIncognitoWithoutComposing() {
        for (v in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            val p = text(v)
            assertEquals(FieldVariant.PASSWORD, p.variant)
            assertTrue(p.incognito)
            assertFalse(p.composing)
        }
    }

    @Test
    fun numberPasswordsAreIncognitoToo() {
        val p = InputProfile.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, null, 0)
        assertEquals(LayerKind.NUMERIC, p.layer)
        assertTrue(p.incognito)
    }

    @Test
    fun noPersonalisedLearningFlagMakesAnyFieldIncognito() {
        assertTrue(text(ime = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).incognito)
        assertTrue(InputProfile.from(InputType.TYPE_CLASS_PHONE, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0).incognito)
    }

    @Test
    fun noSuggestionsFlagTurnsComposingOff() {
        assertFalse(text(flags = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).composing)
    }

    @Test
    fun noSuggestionsFlagIsReportedOnlyForTextFields() {
        assertTrue(text(flags = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).noSuggestions)
        assertFalse(text().noSuggestions)
        assertFalse(InputProfile.from(InputType.TYPE_CLASS_NUMBER, 0, null, 0).noSuggestions)
        assertFalse(InputProfile.NONE.noSuggestions)
    }

    @Test
    fun personNamesAreNotAutoCorrected() {
        val p = text(InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
        assertTrue(p.composing)
        assertFalse(p.autoCorrect)
    }

    @Test
    fun numberPhoneAndDatetimeFieldsGetPads() {
        assertEquals(LayerKind.NUMERIC, InputProfile.from(InputType.TYPE_CLASS_NUMBER, 0, null, 0).layer)
        assertEquals(LayerKind.PHONE, InputProfile.from(InputType.TYPE_CLASS_PHONE, 0, null, 0).layer)
        assertEquals(LayerKind.NUMERIC, InputProfile.from(InputType.TYPE_CLASS_DATETIME, 0, null, 0).layer)
        assertFalse(InputProfile.from(InputType.TYPE_CLASS_NUMBER, 0, null, 0).composing)
    }

    @Test
    fun noEditorGivesTheInertProfile() {
        val p = InputProfile.from(null)
        assertFalse(p.composing)
        assertEquals(LayerKind.LETTERS, p.layer)
    }

    @Test
    fun enterKeyFollowsTheImeAction() {
        val cases = mapOf(
            EditorInfo.IME_ACTION_GO to EnterKind.GO,
            EditorInfo.IME_ACTION_SEARCH to EnterKind.SEARCH,
            EditorInfo.IME_ACTION_SEND to EnterKind.SEND,
            EditorInfo.IME_ACTION_NEXT to EnterKind.NEXT,
            EditorInfo.IME_ACTION_PREVIOUS to EnterKind.PREVIOUS,
            EditorInfo.IME_ACTION_DONE to EnterKind.DONE,
            EditorInfo.IME_ACTION_NONE to EnterKind.NEWLINE,
            EditorInfo.IME_ACTION_UNSPECIFIED to EnterKind.NEWLINE,
        )
        for ((action, kind) in cases) assertEquals(kind, text(ime = action).enter.kind, "action $action")
        assertEquals(EditorInfo.IME_ACTION_SEARCH, text(ime = EditorInfo.IME_ACTION_SEARCH).enter.actionId)
    }

    @Test
    fun noEnterActionFlagForcesANewline() {
        val p = text(ime = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        assertEquals(EnterKind.NEWLINE, p.enter.kind)
    }

    @Test
    fun multiLineFieldsKeepTheirNewlineEvenWithDone() {
        val p = text(flags = InputType.TYPE_TEXT_FLAG_MULTI_LINE, ime = EditorInfo.IME_ACTION_DONE)
        assertEquals(EnterKind.NEWLINE, p.enter.kind)
        assertTrue(p.multiLine)
    }

    @Test
    fun anAppsOwnActionLabelWinsAndKeepsItsId() {
        val p = text(ime = EditorInfo.IME_ACTION_GO, label = "Post", actionId = 42)
        assertEquals(EnterKind.CUSTOM, p.enter.kind)
        assertEquals("Post", p.enter.label)
        assertEquals(42, p.enter.actionId)
    }
}

class TextUtilTest {
    @Test
    fun aJoinerBetweenTwoLettersIsInTheWordOnlyWhenAsked() {
        // as in 0.1.30: the joiner ends the word (and an emoji sequence or Hindi text is no different)
        assertEquals("ষ", TextUtil.trailingWord("ক্\u200Cষ"))
        assertEquals("ष", TextUtil.trailingWord("क्\u200Dष"))
        // on the layouts added after 0.1.30
        assertEquals("ক্\u200Cষ", TextUtil.trailingWord("ক্\u200Cষ", joiners = true))
        assertEquals("ক্\u200Dষ", TextUtil.trailingWord("আমি ক্\u200Dষ", joiners = true))
        assertEquals("", TextUtil.trailingWord("ক্\u200C", joiners = true))
        assertEquals("ক", TextUtil.trailingWord("\uD83D\uDC69\u200Dক", joiners = true))
        assertEquals("ক", TextUtil.trailingWord(" \u200Cক", joiners = true))
        assertTrue(TextUtil.hasJoiner("ক্\u200Cষ") && !TextUtil.hasJoiner("ক্ষ"))
    }

    @Test
    fun trailingWordFindsTheWordAtTheCursor() {
        assertEquals("world", TextUtil.trailingWord("hello world"))
        assertEquals("", TextUtil.trailingWord("hello "))
        assertEquals("don't", TextUtil.trailingWord("say don't"))
        assertEquals("abc", TextUtil.trailingWord("12abc"))
        assertEquals("ab1", TextUtil.trailingWord("x ab1"))
        assertEquals("", TextUtil.trailingWord("123"))
        assertEquals("हिन्दी", TextUtil.trailingWord("यह हिन्दी"))
    }

    @Test
    fun trailingWordIsCapped() {
        assertEquals(10, TextUtil.trailingWord("a".repeat(100), 10).length)
    }

    @Test
    fun previousWordsAreOldestFirst() {
        assertEquals(listOf("see", "you"), TextUtil.previousWords("see you ", 0))
        assertEquals(listOf("you"), TextUtil.previousWords("see you soon", 4, 1))
        assertEquals(listOf("see", "you"), TextUtil.previousWords("see you soon", 5))
    }

    @Test
    fun previousWordsStopAtTheEndOfASentence() {
        assertEquals(listOf("ok"), TextUtil.previousWords("Hi there. ok ", 0))
        assertEquals(emptyList<String>(), TextUtil.previousWords("Hi there. ", 0))
        assertEquals(emptyList<String>(), TextUtil.previousWords("line one\n", 0))
    }

    @Test
    fun previousWordsKeepApostrophesAndHandleEmptyText() {
        assertEquals(listOf("don't"), TextUtil.previousWords("don't ", 0, 1))
        assertEquals(emptyList<String>(), TextUtil.previousWords("", 0))
    }

    @Test
    fun wordCharactersDependOnWhetherAWordIsAlreadyStarted() {
        assertTrue(TextUtil.isWordText("a", false))
        assertTrue(TextUtil.isWordText("ä", false))
        assertFalse(TextUtil.isWordText("1", false))
        assertTrue(TextUtil.isWordText("1", true))
        assertFalse(TextUtil.isWordText("'", false))
        assertTrue(TextUtil.isWordText("'", true))
        assertFalse(TextUtil.isWordText(".", true))
        assertFalse(TextUtil.isWordText(".com", true))
        assertFalse(TextUtil.isWordText("", true))
        assertTrue(TextUtil.isWordText("ा", false)) // Devanagari vowel sign
    }
}
