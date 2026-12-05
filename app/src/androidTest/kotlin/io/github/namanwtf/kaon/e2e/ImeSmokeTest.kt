package io.github.namanwtf.kaon.e2e

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The most basic promise: Kaon can be switched on and selected, and when a text field asks for a keyboard, Kaon's keys
 * appear. If this fails the other emulator tests are meaningless, so it also prints the system's input method state.
 */
@RunWith(AndroidJUnit4::class)
class ImeSmokeTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule()

    @Test
    fun kaonIsEnabledAndSelected() {
        val id = ImeRule.imeId(context)
        assertTrue("Kaon ($id) is not enabled; enabled: ${ImeRule.enabledList()}", ImeRule.isEnabled(context, id))
        assertEquals("the selected keyboard", id, ImeRule.defaultIme(context))
        val manager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue(
            "the input method manager does not list Kaon: ${manager.enabledInputMethodList.map { it.id }}",
            manager.enabledInputMethodList.any { it.id == id },
        )
    }

    @Test
    fun keyboardAppearsForATextField() {
        val robot = openEditor()
        val bounds = robot.awaitKeyboard()
        val screen = context.resources.displayMetrics
        assertTrue(
            "the keyboard spans the screen width: $bounds",
            bounds.width() >= screen.widthPixels * 9 / 10 && bounds.width() <= screen.widthPixels,
        )
        // the app's own metrics may leave out the navigation bar; the device's display size is the whole screen
        val screenHeight = androidx.test.uiautomator.UiDevice.getInstance(instrumentation).displayHeight
        assertTrue("the keyboard is inside the screen (height $screenHeight): $bounds", bounds.top > 0 && bounds.bottom <= screenHeight)
        val rows = robot.layout().rows.size
        val expected = robot.expectedHeightPx(rows)
        assertTrue(
            "the keyboard is ${bounds.height()} px tall, the layout's $rows rows should make it about $expected px",
            kotlin.math.abs(bounds.height() - expected) <= 2f,
        )
    }

    /**
     * The robot computes key positions from the layout; the keyboard also reports every key to accessibility. If the two
     * disagree, every other test would tap the wrong places, and this one says so first.
     */
    @Test
    fun computedKeyPositionsMatchTheAccessibilityTree() {
        val keyboard = openEditor()
        for (letter in listOf("q", "p", "a", "l", "z", "m", "g")) {
            val node = keyboard.accessibilityBounds(letter)
            assertTrue("no accessibility node for the key '$letter'", node != null)
            val centre = keyboard.center(keyboard.indexOfText(letter))
            val slack = 3
            assertTrue(
                "key '$letter': the robot expects its centre at $centre but the keyboard reports it at $node",
                centre.x >= node!!.left - slack && centre.x <= node.right + slack &&
                    centre.y >= node.top - slack && centre.y <= node.bottom + slack,
            )
        }
    }
}
