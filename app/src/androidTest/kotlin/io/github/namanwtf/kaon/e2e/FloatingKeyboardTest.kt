package io.github.namanwtf.kaon.e2e

import android.graphics.PointF
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.testing.EditorTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The floating keyboard on a real screen (docs/BIG_SCREENS.md, "Floating keyboard"): with the setting on, the keys float in
 * a narrower panel; typing works; a tap on the app beside the panel reaches the app; dragging the handle moves the panel and
 * dragging the corner makes it narrower, and typing still works where it is then; the dock button gives back the docked,
 * full-width keyboard, which types as before. The parts of the bar are found by their descriptions (what TalkBack reads).
 */
@RunWith(AndroidJUnit4::class)
class FloatingKeyboardTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { floatingKeyboard = true }

    private val device get() = UiDevice.getInstance(instrumentation)
    private val touch get() = TouchInjector(instrumentation.uiAutomation)

    private fun node(desc: String): Rect = Waits.poll("'$desc' on the screen") { device.findObject(By.desc(desc))?.visibleBounds }

    private fun node(res: Int): Rect = node(context.getString(res))

    private fun dragFrom(r: Rect, dx: Float, dy: Float) {
        val from = PointF(r.exactCenterX(), r.exactCenterY())
        touch.drag(from, PointF(from.x + dx, from.y + dy), DRAG_MS)
    }

    @Test
    fun floatTypeMoveResizeAndDock() {
        val keyboard = openEditor()
        val first = keyboard.awaitKeyboard()
        assertTrue("the floating panel is narrower than the screen: $first", first.width() < device.displayWidth)
        keyboard.type("hi")
        keyboard.assertText("hi")

        // the handle moves it up
        dragFrom(node(R.string.float_move), 0f, -MOVE_PX)
        Waits.until("the keyboard to move up") { keyboard.awaitKeyboard().top <= first.top - MOVE_PX / 2 }
        val moved = keyboard.awaitKeyboard()
        assertEquals("a move keeps the width", first.width(), moved.width())
        keyboard.type(" you")
        keyboard.assertText("hi you")

        // the corner makes it narrower
        dragFrom(node(R.string.float_resize), -NARROWER_PX, 0f)
        Waits.until("the keyboard to get narrower") { keyboard.awaitKeyboard().width() <= moved.width() - NARROWER_PX / 2 }
        keyboard.type(" ok")
        keyboard.assertText("hi you ok")

        // a tap on the app above the panel reaches the app: the cursor goes to the start of the field
        val field = node(EditorTestActivity.FIELD_DESCRIPTION)
        val panelTop = keyboard.awaitKeyboard().top
        assertTrue("the field is above the panel: $field, panel top $panelTop", field.bottom < panelTop)
        touch.tap(field.left + 2f, field.exactCenterY())
        Waits.untilEquals("the cursor at the start of the field (the tap reached the app)", 0) { keyboard.cursor() }

        // the dock button gives back the docked keyboard, full width, and it types
        val dock = node(R.string.float_dock)
        touch.tap(dock.exactCenterX(), dock.exactCenterY())
        Waits.until("the keyboard to dock") { !prefs.floatingKeyboard && keyboard.awaitKeyboard().width() == device.displayWidth }
        val docked = keyboard.awaitKeyboard()
        assertEquals(device.displayWidth, docked.width())
        assertFalse("no floating bar while docked", device.hasObject(By.desc(context.getString(R.string.float_move))))
        keyboard.type("x")
        keyboard.assertText("xhi you ok")
    }

    companion object {
        const val DRAG_MS = 400L
        const val MOVE_PX = 500f
        const val NARROWER_PX = 150f
    }
}
