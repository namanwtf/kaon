package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * English words typed without their apostrophe, with auto-correct on and off, careful or not: the unambiguous ones become the
 * contraction (auto-correct on) or have it first on the bar (off); the ambiguous ones ("its", "were", "well", "lets", "ill",
 * "hell", "shell", "id", "wont" as a noun) are never replaced, only offered. What 0.1.10 already did right is proved here and
 * left as it was; the one change is "wont" after a possessive or "the" (a noun: "his wont"), which 0.1.10 replaced.
 */
class MissingApostropheTest {
    private val unambiguous = mapOf(
        "dont" to "don't", "cant" to "can't", "im" to "I'm", "ive" to "I've", "youre" to "you're", "thats" to "that's",
        "didnt" to "didn't", "isnt" to "isn't", "doesnt" to "doesn't", "wouldnt" to "wouldn't", "theyre" to "they're",
    )

    private val ambiguous = mapOf(
        "its" to "it's", "were" to "we're", "well" to "we'll", "lets" to "let's", "ill" to "I'll", "hell" to "he'll",
        "shell" to "she'll", "id" to "I'd",
    )

    private fun provider() = PredictionTestSupport.provider().also { it.onLetterKeys(PredictionTestSupport.keys("en_qwerty")) }

    private fun ask(p: KdicSuggestionProvider, word: String, previous: String, auto: Boolean, careful: Boolean) =
        p.suggest(SuggestionRequest(word, listOf(previous), "en_qwerty", "en-US", 3, allowAutoCorrect = auto, careful = careful))

    @Test
    fun theUnambiguousFormsBecomeTheContractionWithAutoCorrectOnAndAreOfferedFirstWithItOff() {
        val p = provider()
        for (careful in listOf(false, true)) {
            for ((w, c) in unambiguous) {
                val on = ask(p, w, "so", auto = true, careful = careful)
                assertEquals(c, on.firstOrNull { it.autoCorrect }?.text, "$w with auto-correct on (careful $careful): $on")
                val off = ask(p, w, "so", auto = false, careful = careful)
                assertFalse(off.any { it.autoCorrect }, "$w with auto-correct off: nothing applied")
                assertEquals(c, off.getOrNull(1)?.text, "$w with auto-correct off: the contraction first on the bar: $off")
            }
        }
    }

    @Test
    fun theAmbiguousFormsAreNeverReplacedOnlyOffered() {
        val p = provider()
        for (careful in listOf(false, true)) {
            for (auto in listOf(true, false)) {
                for ((w, c) in ambiguous) {
                    val bar = ask(p, w, "and", auto = auto, careful = careful)
                    assertFalse(bar.any { it.autoCorrect }, "$w is never replaced (auto $auto, careful $careful): $bar")
                    assertTrue(bar.any { it.text == c }, "$c is offered for $w (auto $auto, careful $careful): $bar")
                }
            }
        }
    }

    @Test
    fun wontIsAContractionAfterIButANounAfterAPossessiveOrThe() {
        val p = provider()
        for (careful in listOf(false, true)) {
            assertEquals("won't", ask(p, "wont", "I", auto = true, careful = careful).firstOrNull { it.autoCorrect }?.text)
            for (prev in listOf("his", "her", "their", "the", "my")) {
                val bar = ask(p, "wont", prev, auto = true, careful = careful)
                assertFalse(bar.any { it.autoCorrect }, "after $prev wont is a noun (careful $careful): $bar")
                assertTrue(bar.any { it.text == "won't" }, "won't is still offered after $prev: $bar")
            }
        }
    }

    @Test
    fun throughTheTypingLogicTheTextIsAsExpected() {
        val kb = HabitsKeyboard()
        kb.field().type("i dont know if its true but were here and ill see ")
        assertEquals("I don't know if its true but were here and ill see ", kb.text)
        kb.field().type("as was his wont ")
        assertEquals("as was his wont ", kb.text)
        kb.field().type("i wont go ")
        assertEquals("I won't go ", kb.text)
    }
}
