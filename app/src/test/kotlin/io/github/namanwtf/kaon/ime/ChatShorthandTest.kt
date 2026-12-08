package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.Shorthand
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Leave chat shorthand as you type it": shorthand is never auto-corrected into another word, its full form is offered on the
 * bar (never applied by itself), Hinglish shorthand with Hinglish, and the list is checked against the dictionaries.
 */
class ChatShorthandTest {
    private val shorthand = Shorthand.parse(File("src/main/assets/shorthand/shorthand.txt").readText())

    private val chat = listOf(
        "gng", "rn", "ngl", "idk", "tbh", "imo", "ofc", "pls", "plz", "ur", "u", "r", "tmrw", "tmr", "bc", "cuz", "abt", "wyd",
        "hbu", "lmk", "ty", "thx", "np", "nvm", "omw", "brb", "nite", "bday", "btw", "gtg", "rly", "srsly", "ppl", "tho",
    )

    @Test
    fun shorthandIsNeverAutoCorrected() {
        val kb = HabitsKeyboard()
        val changed = ArrayList<String>()
        for (w in chat) {
            kb.field().type("ok $w now ")
            if (kb.text != "ok $w now ") changed += "$w -> ${kb.text}"
        }
        kb.field().type("ok w/ you ")
        if (kb.text != "ok w/ you ") changed += "w/ -> ${kb.text}"
        assertEquals(emptyList(), changed, "shorthand left as typed")
    }

    @Test
    fun withTheSettingOffShorthandIsCorrectedAsIn0110() {
        val kb = HabitsKeyboard(shorthand = false, corrections = false)
        kb.field().type("good nite ")
        assertEquals("good note ", kb.text, "0.1.10 turned nite into note")
        kb.field().type("happy bday ")
        assertEquals("happy day ", kb.text, "0.1.10 turned bday into day")
    }

    @Test
    fun theFullFormIsOfferedOnTheBarAndNeverApplied() {
        val kb = HabitsKeyboard()
        val expected = mapOf(
            "gng" to "going", "rn" to "right now", "idk" to "I don't know", "ofc" to "of course", "tmrw" to "tomorrow",
            "thx" to "thanks", "nvm" to "never mind", "omw" to "on my way", "abt" to "about", "bc" to "because",
        )
        for ((w, full) in expected) {
            kb.field().type("ok $w")
            assertTrue(kb.bar.any { it.text == full }, "$full offered for $w: ${kb.bar.map { it.text }}")
            assertFalse(kb.bar.any { it.autoCorrect }, "nothing applied by itself for $w: ${kb.bar}")
        }
        kb.field().type("ok gng").pick("going")
        assertEquals("ok going ", kb.text, "a tap on the full form writes it")
        kb.field().type("ok idk").pick("I don't know")
        assertEquals("ok I don't know ", kb.text)
    }

    @Test
    fun theStartOfLongerWordsKeepsItsCompletions() {
        val on = HabitsKeyboard()
        val off = HabitsKeyboard(shorthand = false, corrections = false)
        for (w in listOf("u", "r", "ur", "w", "tho", "def", "wat")) {
            on.field().type("ok $w")
            off.field().type("ok $w")
            val kept = off.bar.filter { it.kind == CandidateKind.COMPLETION }.map { it.text }
            assertTrue(on.bar.map { it.text }.containsAll(kept), "$w keeps the completions of 0.1.10 $kept: ${on.bar.map { it.text }}")
        }
    }

    @Test
    fun hinglishShorthandWithHinglish() {
        val kb = HabitsKeyboard(language = "hi_latn_qwerty")
        val expected = mapOf("nhi" to "nahi", "kr" to "kar", "thk" to "theek", "h" to "hai", "acha" to "accha", "bht" to "bahut", "ky" to "kya")
        for ((w, full) in expected) {
            kb.field().type("main $w")
            assertTrue(kb.bar.any { it.text == full }, "$full offered for $w: ${kb.bar.map { it.text }}")
            kb.type(" ")
            assertEquals("main $w ", kb.text, "$w left as typed")
        }
        kb.field().type("yaar gng ")
        assertEquals("yaar gng ", kb.text, "the English shorthand also in Hinglish")
    }

    @Test
    fun frenchWordsWithoutTheirApostropheAreOfferedWithIt() {
        val kb = HabitsKeyboard(language = "fr_azerty")
        kb.field().type("oui cest")
        assertTrue(kb.bar.any { it.text == "c'est" }, "${kb.bar.map { it.text }}")
        kb.type(" ")
        assertEquals("oui cest ", kb.text)
        kb.field().type("comme dhabitude ")
        assertEquals("comme dhabitude ", kb.text, "not turned into another word (0.1.10: habitude)")
        val off = HabitsKeyboard(language = "fr_azerty", shorthand = false, corrections = false)
        off.field().type("comme dhabitude ")
        assertEquals("comme habitude ", off.text, "0.1.10")
    }

    @Test
    fun everyFullFormIsMadeOfWordsOfItsDictionary() {
        val missing = ArrayList<String>()
        fun dict(lang: String) = File("src/main/assets/dicts/$lang.kdic").inputStream().use { KdicDictionary.read(it) }
        // Hinglish takes the English entries (written in English: Hinglish chat mixes both); an elided form ("c'est") is the
        // article and a word of the dictionary
        val inherits = mapOf("hi-latn" to listOf("en"))
        for (lang in shorthand.languages) {
            val dicts = (listOf(lang) + inherits[lang].orEmpty()).map(::dict)
            for ((key, forms) in shorthand.entries(lang)) {
                for (f in forms) {
                    for (w in f.split(' ')) {
                        val lower = w.replace('’', '\'').lowercase(Locale.forLanguageTag(lang))
                        val word = if (lang == "fr" || lang == "it") lower.substringAfter('\'') else lower
                        if (dicts.none { it.contains(word) }) missing += "[$lang] $key = $f ($w)"
                    }
                }
            }
        }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun theListIsSmallAndStatesItsSource() {
        val text = File("src/main/assets/shorthand/shorthand.txt").readText()
        assertTrue(text.contains("Source:"), "the file says where it comes from")
        assertTrue(shorthand.languages.containsAll(listOf("en", "hi-latn", "fr", "it")))
        for (lang in shorthand.languages) assertTrue(shorthand.entries(lang).size in 1..300, "$lang: ${shorthand.entries(lang).size}")
    }
}
