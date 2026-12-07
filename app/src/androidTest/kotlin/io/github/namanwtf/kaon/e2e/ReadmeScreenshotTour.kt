package io.github.namanwtf.kaon.e2e

import android.Manifest
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.e2e.Screenshots.settle
import io.github.namanwtf.kaon.e2e.Screenshots.step
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.testing.EditorTestActivity
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import io.github.namanwtf.kaon.updater.VoiceModelSource
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The pictures in the README: the keyboard as a new install has it (every setting at its default, in the Kaon palette so the
 * pictures do not depend on the emulator's wallpaper), under a made-up chat, so that it looks like it does in use. The
 * letters page with words and the mic on the bar, a long flick up with its word rising, emoji on the bar for "happy
 * birthday", the emoji panel, the symbols page and voice typing listening; in light and dark mode. The same test runs on a
 * phone and on a tablet-sized emulator (the unfolded inner screen of a foldable).
 *
 * Like the other tours these are pictures, not assertions (see [ScreenshotTour]). This one has its own switch,
 * `-e kaonReadmeShots true` ([Screenshots.README_ARG]): only the manual screenshots workflow (.github/workflows/screenshots.yml)
 * passes it, so the E2E workflow and CI never run it. With the switch the voice step downloads the speech model (about
 * 60 MB, from Kaon's `voice-models-1` release, checked against the app's pins) and allows the microphone; the emulator's
 * microphone hears nothing (and Android soon reports it as blocked), so the picture is taken while the keyboard listens and
 * shows no words.
 *
 * Every word in the chat is made up; nothing comes from a person.
 */
@RunWith(AndroidJUnit4::class)
class ReadmeScreenshotTour {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val automation: UiAutomation get() = instrumentation.uiAutomation

    private val ime = ImeRule {
        // ImeRule's baseline keeps the 0.1.6 bottom row for the other tests; the README shows the defaults
        resetAll()
        haptics = false
        sound = false
        dynamicColor = false
        clipboardSuggest = false
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Screenshots.readmeGate).around(ime)

    private val prefs get() = KaonPrefs.from(context)

    private var scenario: ActivityScenario<EditorTestActivity>? = null
    private var spaceAt: PointF? = null

    @After
    fun closeChat() {
        step("close the chat") { scenario?.close() }
        scenario = null
    }

    @Test
    fun readmeLight() = tour(mode = "light", dark = false, first = 1)

    @Test
    fun readmeDark() = tour(mode = "dark", dark = true, first = 31)

    private fun tour(mode: String, dark: Boolean, first: Int) {
        val nightBefore = NightModeRule.current(device)
        try {
            pass(mode, dark, Screenshots.Shots(first))
        } finally {
            step("restore night mode") { device.executeShellCommand("cmd uimode night $nightBefore") }
        }
    }

    private fun pass(mode: String, dark: Boolean, shots: Screenshots.Shots) {
        val full = !dark
        NightModeRule.set(device, dark)
        step("letters, words and the mic") {
            val robot = chat(PICNIC, dark) ?: return@step
            type(robot, "see you at the pa")
            settle(1200)
            shots.take("letters-$mode")
        }
        if (full) step("long flick up") { longFlick(shots, mode, dark) }
        step("emoji on the bar") {
            val robot = chat(BIRTHDAY, dark) ?: return@step
            type(robot, "happy birthday")
            settle(1200)
            shots.take("emoji-bar-$mode")
            step("emoji panel") {
                clickDesc(R.string.key_emoji) ?: return@step
                settle(1200)
                shots.take("emoji-panel-$mode")
                clickDesc(R.string.emoji_back_to_letters)
                settle(400)
            }
        }
        if (full) step("symbols") {
            chat(PICNIC, dark) ?: return@step
            clickDesc(R.string.key_symbols) ?: return@step
            settle(700)
            shots.take("symbols-$mode")
            clickDesc(R.string.key_letters)
            settle(300)
        }
        if (full) step("voice typing") { voice(shots, mode, dark) }
    }

    // ---- the long flick up ----

    /**
     * After "See you at " the keys show the words that fit next. A finger goes down on a key and runs straight up toward the
     * bar, about two keys, and stays down: the key's word rises above it. Which keys have a word depends on the dictionary,
     * so the keys are tried in turn; a key has one when the screen above it changed while the finger is held (the key preview
     * is off for this, so that only the word can change it). Taking that picture can outlast the time a flick may take, so
     * that finger is cancelled, and a second, quick flick on the same key types the word for the next picture.
     */
    private fun longFlick(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        val robot = chat(PICNIC, dark) ?: return
        val start = "See you at "
        prefs.keyPreview = false
        try {
            type(robot, start.lowercase())
            settle(1500)
            shots.take("flick-words-$mode")
            val h = robot.keyHeightPx()
            for (letter in FLICK_KEYS) {
                val before = automation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return
                val c = robot.center(robot.indexOfText(letter))
                val finger = Finger(automation)
                var held: Bitmap? = null
                try {
                    flickUp(finger, c, h)
                    SystemClock.sleep(CUE_WAIT_MS)
                    held = automation.takeScreenshot()
                } finally {
                    // nothing is typed by a cancelled touch
                    step("cancel the finger") { finger.cancel(c.x, c.y - h * FLICK_KEY_HEIGHTS) }
                }
                val shown = held?.let { cueShown(before, it.copy(Bitmap.Config.ARGB_8888, false), c, h) } ?: false
                settle(600)
                if (shown) {
                    shots.take("long-flick-$mode", held)
                    if (robot.text() != start) {
                        scenario?.onActivity { it.editor.setText(start); it.editor.setSelection(start.length) }
                        settle(800)
                    }
                    val quick = Finger(automation)
                    flickUp(quick, c, h)
                    quick.up(c.x, c.y - h * FLICK_KEY_HEIGHTS)
                    settle(1200)
                    shots.take("long-flick-typed-$mode")
                    return
                }
                // no word on that key: whatever the stroke did is undone before the next key
                if (robot.text() != start) {
                    scenario?.onActivity { it.editor.setText(start); it.editor.setSelection(start.length) }
                    settle(600)
                }
            }
        } finally {
            prefs.keyPreview = KaonPrefs.Defaults.KEY_PREVIEW
        }
    }

    /** Puts [finger] down at [key] and runs it straight up by [FLICK_KEY_HEIGHTS] key heights in about 100 ms; it stays down. */
    private fun flickUp(finger: Finger, key: PointF, keyHeight: Float) {
        finger.down(key.x, key.y)
        for (i in 1..FLICK_MOVES) {
            SystemClock.sleep(FLICK_STEP_MS)
            finger.move(key.x, key.y - keyHeight * FLICK_KEY_HEIGHTS * i / FLICK_MOVES)
        }
    }

    /** Did the band above the key (where the word rises) change between [before] and [held]? */
    private fun cueShown(before: Bitmap, held: Bitmap, key: PointF, keyHeight: Float): Boolean {
        val left = max(0, (key.x - keyHeight).toInt())
        val right = min(min(before.width, held.width) - 1, (key.x + keyHeight).toInt())
        val bottom = min(min(before.height, held.height) - 1, (key.y - keyHeight * 0.6f).toInt())
        val top = max(0, (key.y - keyHeight * 1.6f).toInt())
        if (right <= left || bottom <= top) return false
        var changed = 0
        var all = 0
        for (y in top..bottom step 2) for (x in left..right step 2) {
            all++
            val a = before.getPixel(x, y)
            val b = held.getPixel(x, y)
            val d = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
            if (d > 60) changed++
        }
        return all > 0 && changed * 100 >= all * 5
    }

    // ---- voice typing ----

    private fun voice(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        val models = VoiceModels(context)
        if (!models.complete) {
            ModelDownloader(
                Fetcher(UrlConnectionClient()),
                models.dir,
                VoiceModelSource.files(VoiceModels.SPEECH_SHA256, VoiceModels.VAD_SHA256),
            ).download(CancelToken())
        }
        if (!models.complete) return
        automation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val robot = chat(VOICE, dark) ?: return
        type(robot, "running a bit late ")
        settle(800)
        clickDesc(R.string.strip_mic) ?: return
        SystemClock.sleep(1500)
        shots.take("voice-listening-$mode")
        clickDesc(R.string.key_mic_stop)
        settle(800)
    }

    // ---- the chat ----

    private class Chat(val title: String, val subtitle: String, val messages: List<Pair<Boolean, String>>)

    /** Opens the editor, dresses it as a chat and waits for the keyboard; null (logged) when it did not come up. */
    private fun chat(chat: Chat, dark: Boolean): KeyboardRobot? {
        step("close the previous chat") { scenario?.close() }
        scenario = null
        spaceAt = null
        return step("open the chat") {
            val intent = Intent(ApplicationProvider.getApplicationContext(), EditorTestActivity::class.java)
                .putExtra(EditorTestActivity.EXTRA_INPUT_TYPE, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            val opened = ActivityScenario.launch<EditorTestActivity>(intent)
            scenario = opened
            opened.onActivity { dress(it, chat, dark) }
            val robot = KeyboardRobot(instrumentation, opened)
            robot.awaitKeyboard()
            settle(600)
            robot.awaitKeyboard()
            robot
        }
    }

    /**
     * Turns the test activity's bare field into a chat: a header, a few bubbles and the field as the message box at the
     * bottom, above the keyboard. The field stays where it is in the view tree (so it keeps the focus and the keyboard);
     * the rest is added around it. Colours are fixed per mode, so that the pictures do not depend on the emulator.
     */
    private fun dress(activity: EditorTestActivity, chat: Chat, dark: Boolean) {
        val c = if (dark) DARK else LIGHT
        val editor = activity.editor
        val root = editor.parent as LinearLayout
        val dm = activity.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)
        fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

        root.setBackgroundColor(c.background)
        // edge to edge, with the bars and the keyboard as padding: the same on Android 14 and on 16 (where it is enforced)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val window = activity.window
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val keyboard = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, max(bars.bottom, keyboard.bottom))
                WindowInsets.CONSUMED
            }
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f).toInt(), dp(12f).toInt(), dp(16f).toInt(), dp(12f).toInt())
            val avatar = TextView(activity).apply {
                text = chat.title.take(1)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.avatar) }
            }
            addView(avatar, LinearLayout.LayoutParams(dp(40f).toInt(), dp(40f).toInt()))
            val names = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f).toInt(), 0, 0, 0)
                addView(TextView(activity).apply {
                    text = chat.title
                    setTextColor(c.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                })
                addView(TextView(activity).apply {
                    text = chat.subtitle
                    setTextColor(c.hint)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                })
            }
            addView(names)
        }
        val divider = View(activity).apply { setBackgroundColor(c.divider) }

        val maxBubble = min(dm.widthPixels * 0.72f, dp(380f)).toInt()
        val thread = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(12f).toInt(), dp(8f).toInt())
            for ((mine, words) in chat.messages) {
                val bubble = TextView(activity).apply {
                    text = words
                    maxWidth = maxBubble
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(if (mine) c.mineText else c.text)
                    background = rounded(if (mine) c.mine else c.theirs, dp(18f))
                    setPadding(dp(14f).toInt(), dp(9f).toInt(), dp(14f).toInt(), dp(9f).toInt())
                }
                addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = if (mine) Gravity.END else Gravity.START
                    topMargin = dp(6f).toInt()
                })
            }
        }

        root.addView(header, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(divider, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, max(1, dp(1f).toInt())))
        root.addView(thread, 2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        editor.hint = "Message"
        editor.setTextColor(c.text)
        editor.setHintTextColor(c.hint)
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        editor.background = rounded(c.field, dp(24f))
        editor.setPadding(dp(18f).toInt(), dp(12f).toInt(), dp(18f).toInt(), dp(12f).toInt())
        editor.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(10f).toInt(), dp(4f).toInt(), dp(10f).toInt(), dp(8f).toInt())
        }
        root.requestApplyInsets()
    }

    private class Colours(
        val background: Int, val text: Int, val hint: Int, val divider: Int, val theirs: Int, val mine: Int, val mineText: Int,
        val field: Int, val avatar: Int,
    )

    // ---- typing ----

    /**
     * Types [text] with real taps: letters where the robot computes them (the letter rows are the same with the defaults), the
     * space bar and the comma where the accessibility tree puts them, because the default bottom row (emoji key, no globe)
     * is not the one the robot computes.
     */
    private fun type(robot: KeyboardRobot, text: String) {
        val touch = TouchInjector(automation)
        for (ch in text) {
            when (ch) {
                ' ' -> {
                    val p = spaceAt ?: device.wait(Until.findObject(By.desc(Pattern.compile("^${Pattern.quote(context.getString(R.string.key_space))}.*"))), 3000)
                        ?.visibleBounds?.let { PointF(it.exactCenterX(), it.exactCenterY()) }
                        ?.also { spaceAt = it }
                    checkNotNull(p) { "no space bar in the accessibility tree" }
                    touch.tap(p.x, p.y)
                }
                ',' -> clickDesc(R.string.key_comma)
                else -> robot.tapText(ch.toString())
            }
            SystemClock.sleep(40)
        }
    }

    private fun clickDesc(id: Int): Unit? =
        device.wait(Until.findObject(By.desc(context.getString(id))), 5000)?.click()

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
        /** Keys tried for the long flick, most likely to hold a word after "See you at " first. */
        private val FLICK_KEYS = listOf("t", "h", "w", "n", "f", "s", "m", "o", "l", "a", "e", "b", "c", "d", "g", "p", "r", "y")
        private const val FLICK_KEY_HEIGHTS = 2.2f
        private const val FLICK_MOVES = 6
        private const val FLICK_STEP_MS = 16L
        private const val CUE_WAIT_MS = 220L

        private val PICNIC = Chat(
            "Picnic crew", "Ana, Leo, you",
            listOf(
                false to "Picnic is on for Saturday ☀️",
                false to "Who is bringing snacks?",
                true to "I'll bring lemonade 🍋",
                false to "Perfect! Where shall we meet?",
            ),
        )
        private val BIRTHDAY = Chat(
            "Leo", "online",
            listOf(
                false to "Guess whose birthday it is today 🎈",
                true to "No way, is it yours?",
                false to "Yep! Cake at mine later",
            ),
        )
        private val VOICE = Chat(
            "Picnic crew", "Ana, Leo, you",
            listOf(
                false to "Leaving now, see you all soon",
                true to "Same here!",
            ),
        )

        private val LIGHT = Colours(
            background = 0xFFF7F7FA.toInt(), text = 0xFF1B1B1F.toInt(), hint = 0xFF74747C.toInt(), divider = 0xFFE3E3E8.toInt(),
            theirs = 0xFFE8E8EE.toInt(), mine = 0xFF3557C8.toInt(), mineText = Color.WHITE, field = 0xFFEBEBF0.toInt(),
            avatar = 0xFF2E8B6E.toInt(),
        )
        private val DARK = Colours(
            background = 0xFF121316.toInt(), text = 0xFFE4E4E8.toInt(), hint = 0xFF8E8E96.toInt(), divider = 0xFF2A2B30.toInt(),
            theirs = 0xFF26272C.toInt(), mine = 0xFF3B5BCC.toInt(), mineText = Color.WHITE, field = 0xFF222328.toInt(),
            avatar = 0xFF2E8B6E.toInt(),
        )
    }
}
