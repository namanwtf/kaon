package io.github.namanwtf.kaon.e2e

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.BigScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The split keyboard on a real screen (docs/BIG_SCREENS.md). On a big screen (the tablet leg of the minified job in
 * e2e.yml): the letters are in two halves at the edges with an empty middle, typing on both halves works, Automatic splits
 * a tablet held sideways, and Off brings back the whole 0.1.8 keyboard exactly where the robot computes it. On a phone (the
 * debug job): Automatic never splits. Keys are found through the accessibility tree, which reports the keys where they are
 * drawn; with `-e kaonScreenshots true` a picture of the split keyboard is saved too. On the tablet leg `wm size` and
 * `wm density` also emulate an unfolded foldable with a raised display size (it splits) and a phone held sideways (whole).
 */
@RunWith(AndroidJUnit4::class)
class SplitKeyboardTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule() // the baseline pins Off; each test chooses

    private val device get() = UiDevice.getInstance(instrumentation)
    private val touch get() = TouchInjector(instrumentation.uiAutomation)
    private val density get() = context.resources.displayMetrics.density

    private fun bigScreen(): Boolean {
        val c = context.resources.configuration
        return BigScreen.isBig(c.screenWidthDp.toFloat(), c.smallestScreenWidthDp)
    }

    private fun nodes(desc: String): List<Rect> = device.findObjects(By.desc(desc)).map { it.visibleBounds }

    private fun node(desc: String): Rect = Waits.poll("the key '$desc' in the accessibility tree") { nodes(desc).firstOrNull() }

    /** True once T's right edge and Y's left edge are a split keyboard's gap apart (at least 48 dp). */
    private fun looksSplit(): Boolean {
        val t = nodes("t").firstOrNull() ?: return false
        val y = nodes("y").firstOrNull() ?: return false
        return y.left - t.right >= 48 * density
    }

    private fun tapNode(r: Rect) = touch.tap(r.exactCenterX(), r.exactCenterY())

    private fun spaceNodes(): List<Rect> =
        device.findObjects(By.descStartsWith(context.getString(R.string.key_space))).map { it.visibleBounds }

    @Test
    fun onABigScreenTheLettersSplitInTwoHalvesAndTypingWorksOnBoth() {
        assumeTrue("not a big screen", bigScreen())
        prefs.splitKeyboard = "big_screens"
        val keyboard = openEditor()
        Waits.until("the keyboard to show two halves") { looksSplit() }
        val q = node("q"); val p = node("p")
        val bounds = keyboard.awaitKeyboard()
        assertTrue("q under the left thumb: $q in $bounds", q.left - bounds.left < bounds.width() / 4)
        assertTrue("p under the right thumb: $p in $bounds", bounds.right - p.right < bounds.width() / 4)
        assertEquals("G is on the left half", 1, nodes("g").size)
        val rightG = nodes(context.getString(R.string.key_right_half, "g"))
        assertEquals("and on the right half, read as such (Repeat the middle keys)", 1, rightG.size)
        assertTrue("the right-hand G is on the right half: ${rightG[0]}", rightG[0].left > node("g").right)
        assertEquals("the space bar is cut in two", 2, spaceNodes().size)

        // h, e, l, o, w, r, d: both halves; the space pieces: both
        for (ch in "hello") tapNode(node(ch.toString()))
        tapNode(spaceNodes()[0])
        for (ch in "world") tapNode(node(ch.toString()))
        tapNode(spaceNodes()[1])
        tapNode(node("g")); tapNode(rightG[0]) // both copies of G type g
        keyboard.assertText("hello world gg")

        if (InstrumentationRegistry.getArguments().getString(Screenshots.ARG) == "true") {
            Screenshots.settle()
            Screenshots.Shots(first = 90).take("split-keyboard")
        }
    }

    @Test
    fun automaticSplitsABigScreenHeldSideways() {
        val c = context.resources.configuration
        assumeTrue("not a big screen held sideways", bigScreen() && c.screenWidthDp >= c.screenHeightDp)
        prefs.splitKeyboard = "auto"
        openEditor()
        Waits.until("the keyboard to show two halves") { looksSplit() }
    }

    /**
     * Runs [block] on an emulated screen of [size] pixels at [dpi] (`wm size`, `wm density`), and always gives the emulator
     * its own screen back afterwards. The default density stays the emulator's, so the decision sees a raised display size.
     */
    private fun onScreen(size: String, dpi: Int, block: () -> Unit) {
        device.executeShellCommand("wm size $size")
        device.executeShellCommand("wm density $dpi")
        try {
            device.waitForIdle()
            block()
        } finally {
            closeEditors()
            device.executeShellCommand("wm density reset")
            device.executeShellCommand("wm size reset")
            device.waitForIdle()
        }
    }

    /**
     * A near-square screen like an unfolded inner screen with Display size raised, emulated on the tablet (whose default
     * density is 320 and whose panel has 320 dots per inch): 1180 x 1300 px at 340 dpi is 555 x 612 dp, a smallest width
     * under 600 dp, which 0.1.10 kept whole. At the default display size (x 340 / 320) it is 590 x 650 dp: under the tablet
     * limit (600 dp), so it is the unfolded-screen rule (both sides 520 dp or more, at most 1.6 times longer than wide) that
     * splits it; the panel is 3.7 in across, between the physical limits, so the dp decide. Automatic splits it, with
     * one-handed mode on (it applies on the cover screen only).
     */
    @Test
    fun automaticSplitsAnUnfoldedScreenWithARaisedDisplaySize() {
        assumeTrue("needs the tablet leg's big screen to emulate a foldable", bigScreen())
        prefs.splitKeyboard = "auto"
        prefs.oneHanded = true
        onScreen("1180x1300", 340) {
            openEditor()
            Waits.until("the keyboard to show two halves on the emulated unfolded screen") { looksSplit() }
            assertEquals("the space bar is cut in two", 2, spaceNodes().size)
        }
    }

    /** A phone held sideways (2400 x 1080 px) is wide but short: Automatic keeps it whole. */
    @Test
    fun automaticKeepsAPhoneHeldSidewaysWhole() {
        assumeTrue("needs the tablet leg's big screen to emulate a phone", bigScreen())
        prefs.splitKeyboard = "auto"
        onScreen("2400x1080", 420) {
            openEditor()
            Waits.frames(4)
            val t = node("t")
            val y = node("y")
            assertTrue("whole: T ($t) and Y ($y) side by side", y.left - t.right < 48 * density)
            assertEquals("one G", 1, nodes("g").size)
        }
    }

    @Test
    fun offIsTheWholeKeyboardOf018() {
        prefs.splitKeyboard = "off"
        val keyboard = openEditor()
        assertWholeWhereTheRobotComputesIt(keyboard)
        keyboard.type("hello world")
        keyboard.assertText("hello world")
    }

    @Test
    fun automaticNeverSplitsAPhone() {
        assumeTrue("a big screen", !bigScreen())
        prefs.splitKeyboard = "auto"
        val keyboard = openEditor()
        assertWholeWhereTheRobotComputesIt(keyboard)
    }

    /** The 0.1.8 geometry: every key where the robot computes it for the whole keyboard (as in ImeSmokeTest). */
    private fun assertWholeWhereTheRobotComputesIt(keyboard: KeyboardRobot) {
        for (letter in listOf("q", "t", "y", "p", "a", "g", "h", "l", "z", "v", "b", "m")) {
            val n = node(letter)
            val centre = keyboard.center(keyboard.indexOfText(letter))
            val slack = 3
            assertTrue(
                "key '$letter': the whole keyboard has its centre at $centre but the keyboard reports $n",
                centre.x >= n.left - slack && centre.x <= n.right + slack && centre.y >= n.top - slack && centre.y <= n.bottom + slack,
            )
        }
        assertEquals("one G", 1, nodes("g").size)
    }
}
