package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The toolbar and the emoji panel on a real keyboard window: the idle strip shows its buttons, the Emoji button swaps the keys for
 * the panel, an emoji lands in the field whole, and the way back brings the letters back. Found through the accessibility tree,
 * like the keys are, so no pixel positions are guessed.
 */
@RunWith(AndroidJUnit4::class)
class EmojiPanelTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule()

    private val device get() = UiDevice.getInstance(instrumentation)

    private fun find(description: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(By.desc(description)), timeoutMs) ?: throw AssertionError("no '$description' on screen after $timeoutMs ms")

    @Test
    fun theToolbarOpensThePanelAnEmojiIsTypedAndTheLettersComeBack() {
        val robot = openEditor()
        val keyboardBefore = robot.awaitKeyboard()
        // the empty strip is not blank: it shows the buttons
        val emojiButton = find(context.getString(R.string.toolbar_emoji))
        assertNotNull(find(context.getString(R.string.toolbar_settings)))
        emojiButton.click()
        // the panel: its first emoji is the grinning face
        val grin = find("grinning face", Waits.SLOW_TIMEOUT_MS)
        grin.click()
        Waits.untilEquals("the field after tapping the emoji", "😀") { robot.text() }
        // the way back
        find(context.getString(R.string.emoji_back_to_letters)).click()
        val keyboardAfter = robot.awaitKeyboard()
        assertEquals("the keys come back at the same place and size", keyboardBefore, keyboardAfter)
        robot.type("ab")
        Waits.untilEquals("the letters work again", "😀ab") { robot.text() }
    }

    @Test
    fun thePanelHasTheSameHeightAsTheKeysAndBackspaceDeletesWholeEmoji() {
        val robot = openEditor()
        val keys = robot.awaitKeyboard()
        find(context.getString(R.string.toolbar_emoji)).click()
        find("grinning face", Waits.SLOW_TIMEOUT_MS).click()
        Waits.untilEquals("the field", "😀") { robot.text() }
        // the panel's own buttons lie inside the place the keys had (the panel root is called "Emoji", like the toolbar button, so it is not looked up by name)
        val delete = find(context.getString(R.string.emoji_delete))
        val back = find(context.getString(R.string.emoji_back_to_letters))
        for ((name, button) in listOf("delete" to delete, "back" to back)) {
            val b = button.visibleBounds
            assertTrue("the $name button ($b) lies inside the keys' place ($keys)", b.top >= keys.top - 4 && b.bottom <= keys.bottom + 4 && b.left >= keys.left - 4 && b.right <= keys.right + 4)
        }
        delete.click()
        Waits.untilEquals("the field after backspace in the panel", "") { robot.text() }
    }
}
