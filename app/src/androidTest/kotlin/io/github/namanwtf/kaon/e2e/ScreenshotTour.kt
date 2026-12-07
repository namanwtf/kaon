package io.github.namanwtf.kaon.e2e

import android.app.UiAutomation
import android.content.Intent
import android.graphics.PointF
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.testing.EditorTestActivity
import io.github.namanwtf.kaon.e2e.Screenshots.settle
import io.github.namanwtf.kaon.e2e.Screenshots.step
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * Takes pictures of the real keyboard on the emulator so that somebody can look at it: the letters page, shifted, both
 * symbols pages, the number row, suggestions, the flick hints, a key preview, a long-press popup, a swipe in progress,
 * the toolbar in the empty strip, the emoji panel, its skin-tone popup and the Undo chip, one-handed mode, the palettes (Kaon, Material You, black), a few layouts and field types, and a theme of each gallery family, in light and dark mode.
 * The settings app has its own tour, [SettingsScreenshotTour].
 *
 * These are pictures, not assertions: nothing here checks what is on the screen, every step is allowed to fail (it is logged
 * under the tag `KaonShots` and the tour goes on), and the whole class is skipped unless the instrumentation argument
 * `kaonScreenshots=true` is given (the e2e workflow passes it). The files are `NN-name-mode.png` in [Screenshots.DIR]
 * (`/data/local/tmp/kaon-shots`), where the workflow pulls them from (see docs/TESTING.md).
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private val ime = ImeRule {
        // what the keyboard looks like with everything on, in the Kaon palette (Material You is a separate picture)
        suggestions = true
        autoCorrect = false
        doubleSpacePeriod = false
        swipeTyping = true
        gestureFlickUp = true
        gestureFlickUpHints = true
        gestureSwipeLeftDelete = true
        gestureSwipeDownSymbols = true
        gestureTrackpad = true
        keyPreview = true
        dynamicColor = false
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Screenshots.gate).around(ime)

    private val prefs get() = KaonPrefs.from(context)

    private var scenario: ActivityScenario<EditorTestActivity>? = null

    @After
    fun closeEditor() {
        step("close the editor") { scenario?.close() }
        scenario = null
    }

    /** Light mode takes pictures 01 to 32 (see [pass]); leave room before [DARK_FIRST] when adding some. */
    @Test
    fun keyboardTourLight() = tour(mode = "light", dark = false, first = 1)

    /** Dark mode takes 41 on; a separate test, so that each of the two has its own time limit. */
    @Test
    fun keyboardTourDark() = tour(mode = "dark", dark = true, first = DARK_FIRST)

    private fun tour(mode: String, dark: Boolean, first: Int) {
        // restores the day/night setting of the device even if a step throws
        val nightBefore = NightModeRule.current(device)
        try {
            pass(mode = mode, dark = dark, shots = Screenshots.Shots(first))
        } finally {
            step("restore night mode") { device.executeShellCommand("cmd uimode night $nightBefore") }
        }
    }

    // ---- one pass in one colour mode ----

    private fun pass(mode: String, dark: Boolean, shots: Screenshots.Shots) {
        val full = !dark
        closeEditor()
        NightModeRule.set(device, dark)
        val robot = open() ?: return

        shots.take("letters-$mode")
        if (full) {
            step("shifted") {
                robot.shift()
                settle()
                shots.take("shifted-$mode")
                robot.shift()
                settle(150)
            }
        }
        step("symbols") {
            robot.switchLayer(LayerKind.SYMBOLS1)
            settle()
            shots.take("symbols1-$mode")
            if (full) {
                robot.switchLayer(LayerKind.SYMBOLS2)
                settle()
                shots.take("symbols2-$mode")
            }
            robot.switchLayer(LayerKind.LETTERS)
            settle(150)
        }
        if (full) {
            step("number row") {
                robot.setNumberRow(true)
                settle()
                shots.take("number-row-$mode")
                robot.setNumberRow(false)
                settle(150)
            }
        }
        step("suggestions") {
            robot.type("i am typing hel")
            settle(600)
            shots.take("suggestions-$mode")
            if (full) {
                robot.space()
                settle(700)
                shots.take("flick-hints-$mode")
            }
        }
        if (full) {
            step("key preview") {
                robot.clearText()
                val p = robot.center(robot.indexOfText("g"))
                val finger = Finger(instrumentation.uiAutomation)
                try {
                    finger.down(p.x, p.y)
                    settle(120)
                    shots.take("key-preview-$mode")
                } finally {
                    finger.up(p.x, p.y)
                }
                settle(150)
            }
        }
        step("popup") {
            robot.clearText()
            settle(150)
            val p = robot.center(robot.indexOfText("e"))
            val finger = Finger(instrumentation.uiAutomation)
            try {
                finger.down(p.x, p.y)
                SystemClock.sleep(prefs.longPressDelayMs + 350L)
                settle(100)
                shots.take("popup-$mode")
            } finally {
                finger.cancel(p.x, p.y)
            }
            settle(200)
        }
        if (full) {
            step("toolbar, emoji panel and tone popup") { emojiPictures(shots, mode) }
            step("undo chip") { undoPicture(shots, mode) }
            step("suggestion bar as it comes") { barPictures(shots, mode) }
        }
        if (full) {
            step("swipe") {
                robot.clearText()
                heldSwipe(robot, "hello", stopAtFraction = 0.6f) { shots.take("swipe-mid-stroke-$mode") }
                settle(700)
                shots.take("swipe-result-$mode")
            }
            step("one-handed") {
                prefs.oneHanded = true
                settle(500)
                shots.take("one-handed-$mode")
                prefs.oneHanded = false
                robot.awaitKeyboard()
            }
        }
        step("black palette") {
            if (dark) {
                prefs.amoledBlack = true
                settle(500)
                shots.take("letters-black-$mode")
                prefs.amoledBlack = false
            }
        }
        step("material you palette") {
            prefs.dynamicColor = true
            settle(500)
            shots.take("letters-material-you-$mode")
            prefs.dynamicColor = false
            settle(200)
        }
        if (full) {
            step("layouts") { layouts(shots) }
            for ((name, type) in FIELD_TYPES) {
                step("field $name") {
                    open(type) ?: return@step
                    shots.take("field-$name-$mode")
                }
            }
        }
        // last, so the pictures before keep their numbers
        step("theme gallery") { themePictures(shots, mode, dark) }
    }

    // ---- the theme gallery: one picture per family (Kaon and Material You are above) ----

    private fun themePictures(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        val themes = if (dark) listOf("ocean", "aurora", "black_outline", "high_contrast_yellow", "starlight", "tide")
        else listOf("sage", "dawn", "high_contrast", "dunes", "linen")
        val robot = open() ?: return
        try {
            for (id in themes) step("theme $id") {
                prefs.keyboardTheme = id
                settle(600)
                robot.awaitKeyboard()
                shots.take("theme-$id-$mode")
            }
        } finally {
            prefs.keyboardTheme = ""
            settle(300)
        }
    }

    // ---- toolbar, emoji panel, undo chip ----

    private fun emojiPictures(shots: Screenshots.Shots, mode: String) {
        val robot = open() ?: return
        settle(500)
        shots.take("toolbar-idle-$mode")
        val toolbarEmoji = context.getString(io.github.namanwtf.kaon.R.string.toolbar_emoji)
        device.wait(Until.findObject(By.desc(toolbarEmoji)), 5000)?.click() ?: return
        settle(900)
        shots.take("emoji-panel-$mode")
        device.wait(Until.findObject(By.desc(context.getString(io.github.namanwtf.kaon.R.string.emoji_cat_people))), 3000)?.click()
        settle(600)
        val wave = device.wait(Until.findObject(By.desc("waving hand")), 3000)
        if (wave != null) {
            val p = wave.visibleCenter
            val finger = Finger(instrumentation.uiAutomation)
            try {
                finger.down(p.x.toFloat(), p.y.toFloat())
                SystemClock.sleep(prefs.longPressDelayMs + 400L)
                settle(150)
                shots.take("emoji-tone-popup-$mode")
            } finally {
                finger.cancel(p.x.toFloat(), p.y.toFloat())
            }
            settle(200)
        }
        device.wait(Until.findObject(By.desc(context.getString(io.github.namanwtf.kaon.R.string.emoji_back_to_letters))), 3000)?.click()
        robot.awaitKeyboard()
    }

    /**
     * The suggestion bar and the bottom row with this version's defaults (the tour's baseline keeps the 0.1.6 row the robot
     * computes its taps from): sentence starters, the mic at the right end when the add-on is installed, the emoji key, no globe
     * with one language; then the chip with text copied a moment ago, and the comma's long-press with the settings gear.
     * Keys are found by what a screen reader calls them, not by the robot's geometry.
     */
    private fun barPictures(shots: Screenshots.Shots, mode: String) {
        val prefs = this.prefs
        try {
            prefs.stripMic = true
            prefs.emojiKey = true
            prefs.oneLanguageGlobe = false
            prefs.commaSettings = true
            prefs.toolbarButton = false
            prefs.clipboardSuggest = true
            open() ?: return
            settle(700)
            shots.take("bar-start-$mode")
            step("copied-text chip") {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("tour", "See you at five"))
                open() ?: return@step
                settle(700)
                shots.take("bar-copied-text-$mode")
            }
            step("comma settings") {
                val comma = device.wait(Until.findObject(By.desc(context.getString(io.github.namanwtf.kaon.R.string.key_comma))), 3000) ?: return@step
                val p = comma.visibleCenter
                val finger = Finger(instrumentation.uiAutomation)
                try {
                    finger.down(p.x.toFloat(), p.y.toFloat())
                    SystemClock.sleep(prefs.longPressDelayMs + 350L)
                    settle(100)
                    shots.take("comma-popup-$mode")
                } finally {
                    finger.cancel(p.x.toFloat(), p.y.toFloat())
                }
                settle(200)
            }
        } finally {
            prefs.stripMic = false
            prefs.emojiKey = false
            prefs.oneLanguageGlobe = true
            prefs.commaSettings = false
            prefs.toolbarButton = true
            prefs.clipboardSuggest = false
            settle(300)
        }
    }

    /** A word typed and then taken away with the swipe-left gesture on the delete key shows the Undo chip for a few seconds. */
    private fun undoPicture(shots: Screenshots.Shots, mode: String) {
        val robot = open() ?: return
        robot.type("one two three")
        settle(300)
        robot.dragFrom(robot.indexOfType(KeyType.DELETE), -2.5f, 0f, 350)
        settle(250)
        shots.take("undo-chip-$mode")
    }

    // ---- layouts ----

    /** Switches through the layouts with the globe key (the keyboard changes language only that way) and types a few letters in each. */
    private fun layouts(shots: Screenshots.Shots) {
        val repo = LayoutRepository(AssetLayoutSource(context.assets))
        val usable = LAYOUTS.filter { repo.getOrNull(it)?.isLetterPage == true }
        val enabled = listOf(LayoutRepository.DEFAULT_LANGUAGE) + usable
        val prefs = this.prefs
        open() ?: return
        prefs.enabledLayouts = enabled
        var current = LayoutRepository.DEFAULT_LANGUAGE
        try {
            for (id in usable) {
                step("layout $id") {
                    val robot = robotFor(current)
                    robot.tapIndex(robot.indexOfType(KeyType.LANGUAGE_SWITCH))
                    current = id
                    settle(400)
                    val here = robotFor(id)
                    here.awaitKeyboard()
                    val letters = here.layout().keys.withIndex().filter { it.value.isTypingKey }.take(5)
                    for (k in letters) here.tapIndex(k.index)
                    settle(500)
                    shots.take("layout-$id")
                    here.clearText()
                }
            }
        } finally {
            // the keyboard service stays alive after this test: leave it on English for every test that follows
            step("back to English") {
                if (current != LayoutRepository.DEFAULT_LANGUAGE) {
                    prefs.enabledLayouts = listOf(current, LayoutRepository.DEFAULT_LANGUAGE)
                    val robot = robotFor(current)
                    robot.tapIndex(robot.indexOfType(KeyType.LANGUAGE_SWITCH))
                    settle(300)
                }
            }
        }
    }

    // ---- helpers ----

    /** Opens the editor with [inputType] and the keyboard up; null (logged) when it did not come up. */
    private fun open(inputType: Int = InputType.TYPE_CLASS_TEXT): KeyboardRobot? {
        step("close the previous editor") { scenario?.close() }
        scenario = null
        return step("open the editor") {
            val intent = Intent(ApplicationProvider.getApplicationContext(), EditorTestActivity::class.java)
                .putExtra(EditorTestActivity.EXTRA_INPUT_TYPE, inputType)
            val opened = ActivityScenario.launch<EditorTestActivity>(intent)
            scenario = opened
            val robot = KeyboardRobot(instrumentation, opened)
            robot.awaitKeyboard()
            settle(300)
            robot
        }
    }

    private fun robotFor(language: String): KeyboardRobot = KeyboardRobot(instrumentation, checkNotNull(scenario), language)

    /**
     * Slides one finger through the letters of [word] like swipe typing and calls [whileHeld] with the finger still down when
     * [stopAtFraction] of the way is covered; the stroke then goes on to the end and lifts.
     */
    private fun heldSwipe(robot: KeyboardRobot, word: String, stopAtFraction: Float, whileHeld: () -> Unit) {
        val points = ArrayList<PointF>()
        for (ch in word) {
            val p = robot.center(robot.indexOfText(ch.toString()))
            val last = points.lastOrNull()
            if (last == null || last.x != p.x || last.y != p.y) points.add(p)
        }
        val density = context.resources.displayMetrics.density
        val stepPx = KeyboardRobot.SWIPE_STEP_DP * density
        // the whole polyline as small steps
        val path = ArrayList<PointF>()
        for (i in 1 until points.size) {
            val from = points[i - 1]
            val to = points[i]
            val steps = max(1, ceil(hypot(to.x - from.x, to.y - from.y) / stepPx).toInt())
            for (s in 1..steps) {
                val f = s.toFloat() / steps
                path.add(PointF(from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f))
            }
        }
        val stopAt = (path.size * stopAtFraction).toInt().coerceIn(0, path.size - 1)
        val finger = Finger(instrumentation.uiAutomation)
        val first = points.first()
        var last = first
        var finished = false
        try {
            finger.down(first.x, first.y)
            for ((i, p) in path.withIndex()) {
                SystemClock.sleep(STEP_MS)
                finger.move(p.x, p.y)
                last = p
                if (i == stopAt) step("picture while the finger is down") { whileHeld() }
            }
            SystemClock.sleep(STEP_MS)
            finger.up(last.x, last.y)
            finished = true
        } finally {
            // never leave a finger down on the device
            if (!finished) step("cancel the stroke") { finger.cancel(last.x, last.y) }
        }
    }

    /** One finger, event by event, so that a picture can be taken while it is down. */
    private class Finger(private val automation: UiAutomation) {
        private var downTime = 0L

        fun down(x: Float, y: Float) {
            downTime = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, x, y)
        }

        fun move(x: Float, y: Float) = send(MotionEvent.ACTION_MOVE, x, y)
        fun up(x: Float, y: Float) = send(MotionEvent.ACTION_UP, x, y)
        fun cancel(x: Float, y: Float) = send(MotionEvent.ACTION_CANCEL, x, y)

        private fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                automation.injectInputEvent(event, true)
            } finally {
                event.recycle()
            }
        }
    }

    companion object {
        private const val STEP_MS = TouchInjector.STEP_MS

        /** The first picture number of the dark pass: the light pass takes 32 (01 to 32) when every step works. */
        private const val DARK_FIRST = 41

        /** The layouts shown (those missing from the build are skipped). */
        private val LAYOUTS = listOf("fr_azerty", "de_qwertz", "ru_jcuken", "hi_inscript", "ar_standard", "he_standard", "tr_q", "uk_jcuken", "hi_latn_qwerty")

        private val FIELD_TYPES = listOf(
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "url" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "number" to InputType.TYPE_CLASS_NUMBER,
            "phone" to InputType.TYPE_CLASS_PHONE,
        )
    }
}
