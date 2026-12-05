package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Swipe typing: a finger slid through the centres of a word's letters types exactly that word, followed by a space.
 * The answer must be exact. The first swipe may be slow (the model loads), so the wait is long.
 *
 * The strokes are perfect polylines through the key centres. The neural decoder is known to rank two common words
 * second on such strokes (see the ignored tests at the end); the words below are decoded correctly.
 */
@RunWith(AndroidJUnit4::class)
class SwipeTypingTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { swipeTyping = true }

    @Test
    fun swipingWorldTypesWorld() {
        val keyboard = openEditor()
        keyboard.swipe("world")
        keyboard.assertText("world ", Waits.SLOW_TIMEOUT_MS)
    }

    @Test
    fun swipingQuickTypesQuick() {
        val keyboard = openEditor()
        keyboard.swipe("quick")
        keyboard.assertText("quick ", Waits.SLOW_TIMEOUT_MS)
    }

    @Test
    fun swipingThisTypesThis() {
        val keyboard = openEditor()
        keyboard.swipe("this")
        keyboard.assertText("this ", Waits.SLOW_TIMEOUT_MS)
    }

    @Test
    fun twoSwipesTypeTwoWordsSeparatedBySpaces() {
        val keyboard = openEditor()
        keyboard.swipe("world")
        keyboard.assertText("world ", Waits.SLOW_TIMEOUT_MS)
        keyboard.swipe("quick")
        keyboard.assertText("world quick ", Waits.SLOW_TIMEOUT_MS)
    }

    @Test
    fun backspaceRightAfterASwipeRemovesTheWholeWord() {
        val keyboard = openEditor()
        keyboard.swipe("world")
        keyboard.assertText("world ", Waits.SLOW_TIMEOUT_MS)
        keyboard.backspace()
        keyboard.assertText("")
    }

    @Test
    fun tappingStillWorksWithSwipeTypingOn() {
        val keyboard = openEditor()
        keyboard.type("hello")
        keyboard.assertText("hello")
    }

    @Test
    fun swipeThenTapContinuesTheSentence() {
        val keyboard = openEditor()
        keyboard.swipe("world")
        keyboard.assertText("world ", Waits.SLOW_TIMEOUT_MS)
        keyboard.type("hi")
        keyboard.assertText("world hi")
    }

    // Found by the first emulator run: before the ranking fix (doubled letters and stroke-shape rescoring in :swipe) the neural
    // encoder ranked "help" above "hello" and "the" above "there" on a perfect path. These keep that from coming back.

    @Test
    fun swipingHelloTypesHello() {
        val keyboard = openEditor()
        keyboard.swipe("hello")
        keyboard.assertText("hello ", Waits.SLOW_TIMEOUT_MS)
    }

    @Test
    fun swipingThereTypesThere() {
        val keyboard = openEditor()
        keyboard.swipe("there")
        keyboard.assertText("there ", Waits.SLOW_TIMEOUT_MS)
    }
}
