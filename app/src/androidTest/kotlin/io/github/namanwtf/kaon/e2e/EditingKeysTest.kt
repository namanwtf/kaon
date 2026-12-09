package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.ToolbarChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The toolbar's Edit, Undo and Redo on a real keyboard window and a real text field: the editing keys take the keys' place,
 * move the caret and select in the field, delete the selection, and undo puts the text back; the way back brings the letters.
 * Found through the accessibility tree, as TalkBack finds them.
 */
@RunWith(AndroidJUnit4::class)
class EditingKeysTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { toolbarItems = ToolbarChoice.DEFAULT } // Edit, Undo, Redo first, whatever the baseline holds

    private val device get() = UiDevice.getInstance(instrumentation)

    private fun find(description: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(By.desc(description)), timeoutMs) ?: throw AssertionError("no '$description' on screen after $timeoutMs ms")

    @Test
    fun theEditingKeysSelectAndDeleteAndUndoPutsItBack() {
        val robot = openEditor()
        val keys = robot.awaitKeyboard()
        robot.type("hello world")
        robot.assertText("hello world")
        find(context.getString(R.string.toolbar_edit)).click()
        val left = find(context.getString(R.string.edit_key_left))
        val b = left.visibleBounds
        assertTrue("the editing keys ($b) lie in the keys' place ($keys)", b.top >= keys.top - 4 && b.bottom <= keys.bottom + 4)
        left.click()
        Waits.untilEquals("the caret after Left", 10) { robot.cursor() }
        find(context.getString(R.string.edit_key_select)).click()
        find(context.getString(R.string.edit_key_home)).click()
        find(context.getString(R.string.edit_key_delete)).click()
        robot.assertText("d")
        find(context.getString(R.string.edit_key_undo)).click()
        robot.assertText("hello world")
        find(context.getString(R.string.emoji_back_to_letters)).click()
        val after = robot.awaitKeyboard()
        assertEquals("the keys come back at the same place and size", keys, after)
    }

    @Test
    fun undoAndRedoOnTheToolbarTakeBackAWordAtATime() {
        val robot = openEditor()
        robot.awaitKeyboard()
        robot.type("one two ")
        robot.assertText("one two ")
        find(context.getString(R.string.toolbar_undo)).click()
        robot.assertText("one ")
        find(context.getString(R.string.toolbar_redo)).click()
        robot.assertText("one two ")
    }
}
