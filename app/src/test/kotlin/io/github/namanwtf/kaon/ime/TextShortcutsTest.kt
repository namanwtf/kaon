package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.shortcuts.OwnWord
import io.github.namanwtf.kaon.shortcuts.OwnWords
import io.github.namanwtf.kaon.shortcuts.TextShortcut
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Text shortcuts through the real typing logic: offered in the middle of the bar, put in by a tap (or by space, when asked),
 * taken back by backspace, never in password, email or web address fields, never auto-corrected into another word, first
 * before the user's learned corrections and the chat shorthand list, and never learned from or counted, also in incognito.
 */
class TextShortcutsTest {

    private fun keyboard(
        vararg shortcuts: TextShortcut,
        onSpace: Boolean = false,
        enabled: Boolean = true,
        words: List<OwnWord> = emptyList(),
        language: String = "en_qwerty",
    ): HabitsKeyboard {
        val kb = HabitsKeyboard(language = language)
        val own = OwnWords.of(shortcuts.toList(), words)
        kb.logic.shortcuts = ShortcutOffers { own }.also {
            it.expandOnSpace = onSpace
            it.enabled = enabled
        }
        return kb.field()
    }

    private val omw = TextShortcut("omw", "On my way!")

    @Test
    fun theExpansionIsOfferedInTheMiddleSlotAndNothingIsAppliedByItself() {
        val kb = keyboard(omw)
        kb.type("ok omw")
        assertEquals("omw", kb.bar[0].text)
        assertEquals(CandidateKind.TYPED, kb.bar[0].kind)
        assertEquals("On my way!", kb.bar[1].text)
        assertEquals(CandidateKind.SHORTCUT, kb.bar[1].kind)
        assertFalse(kb.bar.any { it.autoCorrect }, "${kb.bar}")
        assertTrue(kb.bar.size <= 3)
        // any case of the shortcut
        kb.field().type("ok OMW")
        assertTrue(kb.bar.any { it.text == "On my way!" && it.kind == CandidateKind.SHORTCUT }, "${kb.bar}")
    }

    @Test
    fun aTapPutsTheExpansionInWithASpace() {
        val kb = keyboard(omw)
        kb.type("ok omw").pick("On my way!")
        assertEquals("ok On my way! ", kb.text)
        kb.type("see you")
        assertEquals("ok On my way! see you", kb.text)
    }

    @Test
    fun withoutExpandOnSpaceASpaceLeavesTheShortcutAsTyped() {
        // "teh" would be auto-corrected to "the": as the user's shortcut it is never corrected into another word
        val kb = keyboard(TextShortcut("teh", "Tehran office"))
        kb.type("the teh ")
        assertEquals("the teh ", kb.text)
        val plain = HabitsKeyboard().field().type("the teh ")
        assertEquals("the the ", plain.text, "without the shortcut it is corrected, as before")
    }

    @Test
    fun expandOnSpacePutsTheExpansionInAndBackspaceTakesItBack() {
        val kb = keyboard(omw, onSpace = true)
        kb.type("ok omw")
        assertTrue(kb.bar[1].autoCorrect, "drawn as the auto-correction: ${kb.bar}")
        kb.type(" ")
        assertEquals("ok On my way! ", kb.text)
        kb.type("<")
        assertEquals("ok omw", kb.text, "backspace right after brings the shortcut back")
        kb.type(" ")
        assertEquals("ok omw ", kb.text, "and it is then left as typed")
        kb.type("omw ")
        assertEquals("ok omw On my way! ", kb.text, "a new word is expanded again")
    }

    @Test
    fun theUndoChipTakesAnExpansionBack() {
        val kb = keyboard(omw, onSpace = true)
        kb.type("ok omw ")
        val offer = kb.logic.undoOffer()
        assertTrue(offer != null && offer.kind == UndoKind.AUTO_CORRECTION)
        assertTrue(kb.logic.performUndo(offer))
        assertEquals("ok omw", kb.text)
    }

    @Test
    fun onlyASpaceExpands() {
        val kb = keyboard(omw, onSpace = true)
        kb.type("ok omw.")
        assertEquals("ok omw.", kb.text, "punctuation leaves the shortcut as typed")
        kb.field().type("ok omw|")
        assertFalse(kb.text.contains("On my way"), kb.text)
    }

    @Test
    fun aCapitalOnTheShortcutGivesTheExpansionACapital() {
        val kb = keyboard(TextShortcut("brb", "be right back"), onSpace = true)
        kb.type("Brb ")
        assertEquals("Be right back ", kb.text)
        kb.field().type("ok brb ")
        assertEquals("ok be right back ", kb.text)
        assertEquals("On my way!", ShortcutOffers.textFor("omw", omw))
        assertEquals("On my way!", ShortcutOffers.textFor("OMW", omw))
    }

    @Test
    fun anExpansionWithLineBreaksGoesInWhole() {
        val kb = keyboard(TextShortcut("sig", "Best wishes,\nAsha"))
        kb.type("thanks sig").pick("Best wishes,\nAsha")
        assertEquals("thanks Best wishes,\nAsha ", kb.text)
    }

    @Test
    fun neverInPasswordEmailOrWebAddressFields() {
        val fields = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        val kb = keyboard(omw, onSpace = true)
        for (f in fields) {
            kb.field(f).type("omw")
            assertFalse(kb.bar.any { it.kind == CandidateKind.SHORTCUT }, "field $f: ${kb.bar}")
            kb.type(" ")
            assertEquals("omw ", kb.text, "field $f")
        }
    }

    @Test
    fun notInsideATokenOrALongerWord() {
        val kb = keyboard(omw, onSpace = true)
        kb.type("#omw ")
        assertEquals("#omw ", kb.text)
        kb.field().type("omwx ")
        assertFalse(kb.text.contains("On my way"), kb.text)
    }

    @Test
    fun inIncognitoShortcutsStillWorkAndNothingIsLearned() {
        val kb = keyboard(TextShortcut("zq", "Zorblaxian quokkas"), onSpace = true)
        kb.field(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).type("ok zq ")
        assertEquals("ok Zorblaxian quokkas ", kb.text)
        kb.field(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).type("ok zq").pick("Zorblaxian quokkas")
        assertEquals("ok Zorblaxian quokkas ", kb.text)
        assertNothingLearned(kb)
    }

    @Test
    fun usingAShortcutLearnsNothing() {
        val kb = keyboard(TextShortcut("zq", "Zorblaxian quokkas"), onSpace = true)
        repeat(4) {
            kb.field().type("ok zq ")
            kb.field().type("ok zq").pick("Zorblaxian quokkas")
            kb.type("again ")
        }
        assertNothingLearned(kb)
        assertEquals(emptyList(), kb.pairs(), "no correction learned from an expansion")
    }

    private fun assertNothingLearned(kb: HabitsKeyboard) {
        kb.store.saveNow()
        val saved = String(kb.store.dictionaryNow("en").serialize(), Charsets.UTF_8).lowercase()
        assertFalse("zorblaxian" in saved || "quokkas" in saved, "the expansion was learned")
        assertFalse(Regex("\\bzq\\b").containsMatchIn(saved), "the shortcut was learned")
    }

    @Test
    fun theSettingOffOffersAndExpandsNothing() {
        val kb = keyboard(omw, onSpace = true, enabled = false)
        kb.type("ok omw")
        assertFalse(kb.bar.any { it.kind == CandidateKind.SHORTCUT }, "${kb.bar}")
        kb.type(" ")
        assertEquals("ok omw ", kb.text)
    }

    @Test
    fun theUsersShortcutComesBeforeTheChatShorthandList() {
        // "omw" is also on the shorthand list (its full form "on my way" is offered there)
        val kb = keyboard(TextShortcut("omw", "on my way, 5 min"), onSpace = true)
        kb.type("ok omw")
        assertEquals("on my way, 5 min", kb.bar[1].text)
        kb.type(" ")
        assertEquals("ok on my way, 5 min ", kb.text)
    }

    @Test
    fun theUsersShortcutComesBeforeTheirLearnedCorrection() {
        val kb = keyboard(TextShortcut("seperate", "separate ways"))
        repeat(2) { kb.field().type("it is seperate ").type("<<<<<<arate ") }
        assertEquals(listOf("seperate" to "separate"), kb.pairs())
        kb.field().type("it is seperate")
        assertEquals("separate ways", kb.bar[1].text)
        kb.type(" ")
        assertEquals("it is seperate ", kb.text, "the learned correction does not replace the user's shortcut")
    }

    @Test
    fun aShortcutForOneLanguageIsOnlyOfferedThere() {
        val de = TextShortcut("mfg", "Mit freundlichen Grüßen", language = "de")
        val all = TextShortcut("mfg", "Many fine greetings")
        val kb = keyboard(de)
        kb.type("ok mfg")
        assertFalse(kb.bar.any { it.kind == CandidateKind.SHORTCUT }, "not in English: ${kb.bar}")
        val both = OwnWords.of(listOf(all, de), emptyList())
        assertEquals("Mit freundlichen Grüßen", both.shortcutFor("de", "mfg")?.expansion, "its own language first")
        assertEquals("Many fine greetings", both.shortcutFor("en", "mfg")?.expansion)
        assertNull(both.shortcutFor("en", "mf"))
    }

    @Test
    fun aLongPressOnTheExpansionForgetsNothing() {
        val kb = keyboard(omw)
        kb.type("ok omw")
        assertNull(kb.logic.onCandidateLongPress(1))
        assertTrue(kb.bar.any { it.kind == CandidateKind.SHORTCUT })
    }
}
