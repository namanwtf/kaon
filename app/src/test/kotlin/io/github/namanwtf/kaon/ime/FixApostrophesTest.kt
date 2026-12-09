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
            assertEquals("come on let's go ", typed(s, careful, "come on lets go "), "$s careful=$careful")
            assertEquals("ok so let's go ", typed(s, careful, "ok so lets go "), "$s careful=$careful")
            assertEquals("hey guys let's go ", typed(s, careful, "hey guys lets go "), "$s careful=$careful")
            // "on", "so", "ok" or "please" further on in a sentence: the verb, left alone
            for (t in listOf("Turning it on lets you choose ", "Leaving the light on lets him sleep ", "Doing so lets you skip the queue ",
                "he said ok lets see ", "the app now lets you ")) {
                val out = typed(s, careful, t)
                assertTrue(" lets " in out && "let's" !in out, "$s careful=$careful: \"$t\" gave \"$out\"")
            }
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

    /** What the keyboard has learned for [language], all of it: words and their boosts, pairs, corrections, undone ones. */
    private fun learnt(k: HabitsKeyboard, language: String): List<Int> {
        val d = k.store.dictionary(language)
        return listOf(d.wordCount, d.bigramTotal, d.correctionCount, d.revertedCount, d.learnedWords().size)
    }

    @Test
    fun aPrivateFieldLearnsNothing() {
        // the same typing in a normal field learns: the words, their pair, the undone fix
        val normal = keyboard(hinglish[1], false)
        normal.type("i dont ")
        normal.logic.onDelete(0)
        normal.type(" know ")
        normal.field()
        assertTrue(learnt(normal, "hi-latn").sum() > 0, "a normal field learns: ${learnt(normal, "hi-latn")}")

        val incognito = keyboard(hinglish[1], false)
        incognito.field(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).type("i dont ")
        assertEquals("I don't ", incognito.text)
        incognito.logic.onDelete(0)
        incognito.type(" know ")
        assertEquals("I dont know ", incognito.text)
        incognito.field()
        for (language in listOf("hi-latn", "en")) {
            assertEquals(listOf(0, 0, 0, 0, 0), learnt(incognito, language), "incognito: nothing learned or boosted in $language")
            assertEquals(0f, incognito.store.dictionary(language).boostFor("dont"), language)
        }
        assertEquals(emptyList(), incognito.store.learnedWordList())
        assertEquals("I don't ", incognito.field().type("i dont ").text, "a normal field still fixes it")

        val password = keyboard(hinglish[1], false)
        password.field(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).type("i dont ")
        assertEquals("i dont ", password.text, "a password is never corrected")
        password.field()
        for (language in listOf("hi-latn", "en")) assertEquals(listOf(0, 0, 0, 0, 0), learnt(password, language), language)
    }

    // ---- the mix: the likeliest language decides, and another language's word stays its word ----

    @Test
    fun anotherLanguagesWordStaysAsIn0124InAMix() {
        val cases = listOf(
            Setup("en_qwerty", listOf("en_qwerty", "de_qwertz"), true) to listOf("ich bin im ", "Im Sommer ", "wir sind im Garten "),
            Setup("en_qwerty", listOf("en_qwerty", "fr_azerty"), true) to listOf("la femme dont ", "Dont il parle "),
            Setup("hi_latn_qwerty", listOf("hi_latn_qwerty", "en_qwerty", "fr_azerty"), true) to listOf("la femme dont ", "le livre dont "),
            Setup("en_qwerty", listOf("en_qwerty", "hi_latn_qwerty", "de_qwertz"), true) to listOf("ich bin im ", "Im Sommer "),
        )
        for ((s, texts) in cases) for (careful in listOf(false, true)) for (t in texts) {
            assertEquals(typed(s, careful, t, fix = false), typed(s, careful, t), "$s careful=$careful: \"$t\" as with the setting off")
        }
        // on the Hinglish layout the French word itself is kept, as in 0.1.24 (on the English layout 0.1.24 already made "im"
        // after "ich bin" and "dont" after "la femme" the English contractions, by the layout's own rule; that stays as it was)
        assertEquals("la femme dont ", typed(cases[2].first, false, "la femme dont "))
    }

    @Test
    fun englishAndHinglishMixesStillFixAndOffIsAsIn0124() {
        val hiEn = hinglish[1]
        val enHi = english[1]
        for (careful in listOf(false, true)) {
            for (s in listOf(hiEn, enHi)) {
                assertEquals("I don't know ", typed(s, careful, "i dont know "), "$s careful=$careful")
                assertEquals("mujhe nahi pata but I don't know ", typed(s, careful, "mujhe nahi pata but i dont know "), "$s careful=$careful")
            }
            // off: what 0.1.24 typed with each mix
            val old = mapOf(
                hiEn to listOf("i dont know " to "I dont know ", "im going home " to "im going home ", "i cant do it " to "I cant do it ",
                    "lets go " to "lets go ", "its fine " to "its fine ", "mujhe nahi pata but i dont know " to "mujhe nahi pata but I dont know "),
                enHi to listOf("i dont know " to "I don't know ", "im going home " to "I'm going home ", "i cant do it " to "I can't do it ",
                    "lets go " to "lets go ", "its fine " to "its fine ", "mujhe nahi pata but i dont know " to "mujhe nahi pata but I don't know "),
            )
            for ((s, pairs) in old) for ((input, out) in pairs) {
                assertEquals(out, typed(s, careful, input, fix = false), "$s careful=$careful off: \"$input\"")
            }
        }
    }

    @Test
    fun aWordTheUserAddedToAnyLanguageOfTheMixIsNotForced() {
        for (s in listOf(hinglish[1], english[1])) {
            val k = keyboard(s, false)
            // added in Settings for English only ("Your words and shortcuts")
            k.store.ownWords = { language -> if (language == "en") listOf("dont") else emptyList() }
            k.store.dictionary("en")
            k.store.ownWordsChanged()
            assertTrue(k.store.dictionary("en").isOwnWord("dont"))
            k.type("i dont")
            assertEquals("don't", k.bar.getOrNull(1)?.text, "$s: offered first: ${k.bar.map { it.text }}")
            assertTrue(k.bar.none { it.autoCorrect }, "$s: ${k.bar}")
            assertEquals("I dont ", k.type(" ").text, "$s")
        }
    }

    @Test
    fun idIsNotPutFirstOnHinglish() {
        // "email id", "fb id": with Hinglish the setting leaves the bar of "id" as it was (no "I'd" moved first)
        for (s in hinglish + english[1]) for (t in listOf("my email id", "fb id", "so id")) {
            val on = keyboard(s, false).type(t)
            val off = keyboard(s, false, fix = false).type(t)
            assertEquals(off.bar.map { it.text }, on.bar.map { it.text }, "$s \"$t\"")
            assertEquals("$t ", on.type(" ").text, "$s")
        }
        // English alone offers it first
        assertEquals("I'd", keyboard(english[0], false).type("so id").bar.getOrNull(1)?.text)
    }
}
