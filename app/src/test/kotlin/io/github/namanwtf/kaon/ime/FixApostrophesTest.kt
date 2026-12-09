package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Fix missing apostrophes (dont → don't)", typed for real through [InputLogic]: on the Hinglish layout (whose dictionary,
 * built from chat text, holds "dont", "im", "cant" as words of their own) 0.1.24 left them as typed; with the setting on they
 * become the contraction on space, alone or with English mixed in, Careful auto-correct on or off. Off is 0.1.24 to the letter.
 */
class FixApostrophesTest {

    private class Setup(val layout: String, val enabled: List<String>, val mix: Boolean) {
        override fun toString() = "$layout $enabled mix=$mix"
    }

    private val hinglish = listOf(
        Setup("hi_latn_qwerty", listOf("hi_latn_qwerty"), false),
        Setup("hi_latn_qwerty", listOf("hi_latn_qwerty", "en_qwerty"), true),
        Setup("hi_latn_qwerty", listOf("hi_latn_qwerty", "en_qwerty"), false),
    )
    private val english = listOf(
        Setup("en_qwerty", listOf("en_qwerty"), false),
        Setup("en_qwerty", listOf("en_qwerty", "hi_latn_qwerty"), true),
    )

    private fun keyboard(s: Setup, careful: Boolean, fix: Boolean = true, store: UserDictionaryStore = PredictionTestSupport.store()): HabitsKeyboard {
        val k = HabitsKeyboard(store = store, careful = careful, language = s.layout)
        k.logic.enabledLanguages = s.enabled
        k.logic.config.mixLanguages = s.mix
        k.logic.config.fixApostrophes = fix
        return k.field()
    }

    private fun typed(s: Setup, careful: Boolean, text: String, fix: Boolean = true): String =
        keyboard(s, careful, fix).type(text).text

    private fun forEachSetup(setups: List<Setup>, block: (Setup, Boolean) -> Unit) {
        for (s in setups) for (careful in listOf(false, true)) block(s, careful)
    }

    @Test
    fun theSettingIsOnByDefaultAndTheLogicStartsOff() {
        assertTrue(KaonPrefs.Defaults.FIX_APOSTROPHES)
        // the logic's own default is 0.1.24's behaviour; the service sets it from the preference
        assertFalse(InputLogic.Config().fixApostrophes)
    }

    @Test
    fun onTheHinglishLayoutTheMissingApostrophesAreFixedOnSpace() {
        val cases = listOf(
            "i dont know " to "I don't know ",
            "im going home " to "I'm going home ",
            "i cant do it " to "I can't do it ",
            "ok youre right " to "ok you're right ",
            "thats fine " to "that's fine ",
            "whats up " to "what's up ",
            "i didnt see " to "I didn't see ",
            "it doesnt work " to "it doesn't work ",
            "they arent here " to "they aren't here ",
            "i havent seen " to "I haven't seen ",
            "theyre here " to "they're here ",
            "ive seen it " to "I've seen it ",
            "youll see " to "you'll see ",
            "i shouldve gone " to "I should've gone ",
            "so i wont go " to "so I won't go ",
            "mujhe nahi pata but i dont know " to "mujhe nahi pata but I don't know ",
            "kya hai yaar i cant " to "kya hai yaar I can't ",
        )
        forEachSetup(hinglish) { s, careful ->
            for ((input, out) in cases) assertEquals(out, typed(s, careful, input), "$s careful=$careful: \"$input\"")
        }
    }

    @Test
    fun withTheSettingOffItIsAsIn0124() {
        // what 0.1.24 typed on the Hinglish layout alone (and the English layout already fixed these)
        val old = listOf(
            "i dont know " to "I dont know ",
            "im going home " to "im going home ",
            "i cant do it " to "I cant do it ",
            "thats fine " to "thats fine ",
            "lets go " to "lets go ",
            "its fine " to "its fine ",
        )
        for (careful in listOf(false, true)) for ((input, out) in old) {
            assertEquals(out, typed(hinglish[0], careful, input, fix = false), "careful=$careful: \"$input\"")
        }
        assertEquals("lets go ", typed(english[0], false, "lets go ", fix = false))
        // and the bar is the same as without the feature for a word it does not touch
        val on = keyboard(hinglish[1], false).type("kya").bar.map { it.text }
        val off = keyboard(hinglish[1], false, fix = false).type("kya").bar.map { it.text }
        assertEquals(off, on)
    }

    @Test
    fun theEnglishLayoutStillFixesThemAndNowLetsAtTheStart() {
        forEachSetup(english) { s, careful ->
            assertEquals("I don't know ", typed(s, careful, "i dont know "), "$s")
            assertEquals("I'm going home ", typed(s, careful, "im going home "), "$s")
            assertEquals("I can't ", typed(s, careful, "i cant "), "$s")
            assertEquals("let's go ", typed(s, careful, "lets go "), "$s")
        }
    }

    @Test
    fun letsBecomesLetsOnlyWhereTheSentenceSaysSo() {
        forEachSetup(hinglish + english) { s, careful ->
            // (this rig types the letters as given: on the phone the shift after a full stop makes it "Lets", as below)
            assertEquals("let's go ", typed(s, careful, "lets go "), "$s careful=$careful")
            assertEquals("Let's go ", typed(s, careful, "Lets go "), "$s careful=$careful")
            assertEquals("ok let's go ", typed(s, careful, "ok lets go "), "$s careful=$careful")
            assertEquals("chalo let's go ", typed(s, careful, "chalo lets go "), "$s careful=$careful")
            assertEquals("done. let's go ", typed(s, careful, "done. lets go "), "$s careful=$careful")
            assertEquals("Done. Let's go ", typed(s, careful, "Done. Lets go "), "$s careful=$careful")
            // a verb after its subject: left alone, with "let's" first on the bar
            val k = keyboard(s, careful).type("he lets")
            assertEquals("let's", k.bar.getOrNull(1)?.text, "$s careful=$careful: ${k.bar}")
            assertEquals("he lets him ", k.type(" him ").text, "$s careful=$careful")
        }
    }

    @Test
    fun wordsThatAreWordsStayAsTypedWithTheContractionFirstOnTheBar() {
        val ambiguous = listOf("its" to "it's", "were" to "we're", "well" to "we'll", "ill" to "I'll", "hell" to "he'll", "shell" to "she'll")
        forEachSetup(hinglish + english) { s, careful ->
            for ((w, contraction) in ambiguous) {
                val k = keyboard(s, careful).type("so $w")
                assertEquals(contraction, k.bar.getOrNull(1)?.text, "$s careful=$careful \"$w\": ${k.bar.map { it.text }}")
                assertTrue(k.bar.none { it.autoCorrect }, "$s careful=$careful \"$w\" is not replaced: ${k.bar}")
                assertEquals("so $w ", k.type(" ").text, "$s careful=$careful")
            }
            // the noun after a possessive
            assertEquals("his wont ", typed(s, careful, "his wont "), "$s careful=$careful")
        }
    }

    @Test
    fun hinglishWordsAndChatShorthandAreLeftAlone() {
        forEachSetup(hinglish) { s, careful ->
            assertEquals("kya hai nahi ", typed(s, careful, "kya hai nahi "), "$s careful=$careful")
            assertEquals("u r ok pls ", typed(s, careful, "u r ok pls "), "$s careful=$careful")
            assertEquals("ur ok ", typed(s, careful, "ur ok "), "$s careful=$careful")
        }
        forEachSetup(english) { s, careful ->
            assertEquals("u r ok pls ", typed(s, careful, "u r ok pls "), "$s careful=$careful")
        }
    }

    @Test
    fun otherLanguagesKeepTheirWords() {
        // French "dont" and German "im", with English mixed in: the rule follows the layout's language
        val fr = Setup("fr_azerty", listOf("fr_azerty", "en_qwerty"), true)
        assertEquals("la femme dont ", typed(fr, false, "la femme dont "))
        val de = Setup("de_qwertz", listOf("de_qwertz", "en_qwerty"), true)
        assertEquals("ich bin im ", typed(de, false, "ich bin im "))
        val deAlone = Setup("de_qwertz", listOf("de_qwertz"), false)
        assertEquals("ich bin im ", typed(deAlone, false, "ich bin im "))
    }

    @Test
    fun anUndoneFixStaysUndoneAndIsRemembered() {
        forEachSetup(hinglish + english) { s, careful ->
            val k = keyboard(s, careful).type("i dont ")
            assertEquals("I don't ", k.text, "$s careful=$careful")
            k.logic.onDelete(0)
            k.type(" ")
            assertEquals("I dont ", k.text, "$s careful=$careful: the backspace undid it")
            k.type("and dont ")
            assertEquals("I dont and dont ", k.text, "$s careful=$careful: the undone fix is not made again")
            // and in a new field too
            assertEquals("dont ", k.field().type("dont ").text, "$s careful=$careful")
        }
    }

    @Test
    fun aPrivateFieldLearnsNothing() {
        val incognito = keyboard(hinglish[0], false)
        incognito.field(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).type("i dont ")
        assertEquals("I don't ", incognito.text)
        incognito.logic.onDelete(0)
        incognito.type(" ")
        assertEquals("I dont ", incognito.text)
        assertFalse(incognito.store.dictionaryNow("hi-latn").isReverted("dont", "don't"), "incognito: the undo is not remembered")
        assertFalse(incognito.store.dictionaryNow("hi-latn").isLearnedWord("dont"))
        assertEquals("I don't ", incognito.field().type("i dont ").text, "a normal field still fixes it")

        val password = keyboard(hinglish[0], false)
        password.field(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).type("i dont ")
        assertEquals("i dont ", password.text, "a password is never corrected")
        assertFalse(password.store.dictionaryNow("hi-latn").isReverted("dont", "don't"))
        assertTrue(password.store.dictionaryNow("hi-latn").learnedWords().isEmpty())
    }
}
