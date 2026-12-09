package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.shortcuts.OwnWord
import io.github.namanwtf.kaon.shortcuts.OwnWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Words the user added by hand, through the real typing logic: never corrected away, offered, and per language. */
class OwnWordsTypingTest {

    private fun keyboard(own: OwnWords): HabitsKeyboard {
        val kb = HabitsKeyboard()
        kb.store.ownWords = { language -> own.wordsFor(language) }
        kb.store.ownWordsChanged()
        return kb.field()
    }

    @Test
    fun anOwnWordIsNeverCorrectedAway() {
        // "teh" is auto-corrected to "the" ...
        val plain = HabitsKeyboard().field().type("the teh ")
        assertEquals("the the ", plain.text)
        // ... unless the user added it as a word of their own (a name, a place, a word of their language)
        val kb = keyboard(OwnWords.of(emptyList(), listOf(OwnWord("teh"))))
        kb.type("the teh ")
        assertEquals("the teh ", kb.text)
    }

    @Test
    fun anOwnWordIsOfferedWhileTypingInTheSpellingGiven() {
        val kb = keyboard(OwnWords.of(emptyList(), listOf(OwnWord("Zorblax"))))
        kb.type("hello zorbl")
        assertTrue(kb.bar.any { it.text == "Zorblax" }, "${kb.bar.map { it.text }}")
        kb.pick("Zorblax")
        assertEquals("hello Zorblax ", kb.text)
    }

    @Test
    fun aWordForAnotherLanguageIsNotKnownHere() {
        val kb = keyboard(OwnWords.of(emptyList(), listOf(OwnWord("zorblax", language = "de"))))
        kb.type("hello zorbl")
        assertFalse(kb.bar.any { it.text.equals("zorblax", ignoreCase = true) }, "${kb.bar.map { it.text }}")
    }

    @Test
    fun aChangeInTheSettingsReachesTheKeyboardAtOnce() {
        var own = OwnWords.EMPTY
        val kb = HabitsKeyboard()
        kb.store.ownWords = { language -> own.wordsFor(language) }
        kb.field().type("hello zorbl")
        assertFalse(kb.bar.any { it.text == "Zorblax" })
        own = own.withWord(OwnWord("Zorblax"))
        kb.store.ownWordsChanged()
        kb.field().type("hello zorbl")
        assertTrue(kb.bar.any { it.text == "Zorblax" }, "${kb.bar.map { it.text }}")
        own = OwnWords.EMPTY
        kb.store.ownWordsChanged()
        kb.field().type("hello zorbl")
        assertFalse(kb.bar.any { it.text == "Zorblax" })
    }
}
