package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * Touch gestures, with the outcomes the gesture policy (`ActionPolicy` in the :gestures module) defines:
 *
 *  * flick down on a letter key inserts the key's number (`e` gives `3`); on the symbols key it shows the symbols page
 *  * flick up on a letter key inserts the word the prediction engine ranks first for that letter
 *  * flick left on a letter key deletes the word before the cursor (any letter key, not only the delete key)
 *  * a slide along the space bar moves the cursor
 *
 * They are skipped, as an assumption before any setup, unless the instrumentation argument `kaonGestures=true` is given
 * (the e2e workflow passes it, taking it from the repository variable `KAON_E2E_GESTURES`, which defaults to true; see
 * docs/TESTING.md). There are no "gesture switched off" checks here.
 */
@RunWith(AndroidJUnit4::class)
class GestureTest : KeyboardTestBase() {

    /** Outermost rule, so the skip happens before the keyboard is switched or any setting touched. */
    private val onlyWhenGesturesAreWired = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val flag = InstrumentationRegistry.getArguments().getString(ARG_GESTURES)
                assumeTrue("gestures are not wired into the keyboard yet (instrumentation argument $ARG_GESTURES is '$flag')", flag == "true")
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(onlyWhenGesturesAreWired).around(ImeRule())

    @Test
    fun flickDownOnALetterInsertsItsNumber() {
        prefs.gestureSwipeDownSymbols = true
        val keyboard = openEditor()
        keyboard.dragFrom(keyboard.indexOfText("e"), 0f, 1.2f, durationMs = 100)
        keyboard.assertText("3")
    }

    @Test
    fun flickUpOnALetterInsertsAPredictedWord() {
        prefs.gestureFlickUp = true
        prefs.suggestions = true
        val keyboard = openEditor()
        val g = keyboard.indexOfText("g")
        keyboard.dragFrom(g, 0f, -1.2f, durationMs = 100)
        Waits.until("a predicted word starting with g to be inserted") {
            val text = keyboard.text().trim()
            if (text.equals("g", ignoreCase = true)) {
                // the words are read in the background after the keyboard appears; a flick before they are in types the key
                keyboard.clearText()
                keyboard.dragFrom(g, 0f, -1.2f, durationMs = 100)
                false
            } else {
                text.length > 1 && text.startsWith("g", ignoreCase = true)
            }
        }
    }

    @Test
    fun swipeLeftOnALetterDeletesTheWordBeforeTheCursor() {
        prefs.gestureSwipeLeftDelete = true
        val keyboard = openEditor()
        keyboard.type("hello world")
        keyboard.assertText("hello world")
        keyboard.dragFrom(keyboard.indexOfText("g"), -1.5f, 0f, durationMs = 120)
        keyboard.assertText("hello ")
    }

    @Test
    fun swipeDownOnThePageKeyShowsTheSymbolsPage() {
        prefs.gestureSwipeDownSymbols = true
        val keyboard = openEditor()
        keyboard.dragFrom(keyboard.indexOfType(KeyType.LAYER_SWITCH, LayerKind.SYMBOLS1), 0f, 1.2f, durationMs = 100)
        // nothing was typed, and the symbols page is showing: its first row has the digits
        keyboard.expectLayer(LayerKind.SYMBOLS1)
        keyboard.tapText("5")
        keyboard.assertText("5")
    }

    @Test
    fun spaceBarTrackpadMovesTheCursorLeftAndRight() {
        prefs.gestureTrackpad = true
        val keyboard = openEditor()
        keyboard.type("hello")
        keyboard.assertText("hello")
        val end = keyboard.cursor()
        val space = keyboard.indexOfType(KeyType.SPACE)
        keyboard.dragFrom(space, -3f, 0f, durationMs = 600)
        Waits.until("the cursor to move left of $end") { keyboard.cursor() < end }
        val left = keyboard.cursor()
        keyboard.dragFrom(space, 1.5f, 0f, durationMs = 600)
        Waits.until("the cursor to move right of $left") { keyboard.cursor() > left }
        assertTrue("moving the cursor must not type anything: '${keyboard.text()}'", keyboard.text() == "hello")
    }

    companion object {
        const val ARG_GESTURES = "kaonGestures"
    }
}
