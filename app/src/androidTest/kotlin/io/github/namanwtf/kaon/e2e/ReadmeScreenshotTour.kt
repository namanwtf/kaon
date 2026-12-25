package io.github.namanwtf.kaon.e2e

import android.Manifest
import android.app.UiAutomation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import io.github.namanwtf.kaon.ime.ClipboardHistoryStore
import io.github.namanwtf.kaon.ime.Transliteration
import io.github.namanwtf.kaon.keyboard.BigScreen
import io.github.namanwtf.kaon.keyboard.LayoutRepository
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
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The pictures in the README: the keyboard as a new install has it (every setting at its default, in the Kaon palette so the
 * pictures do not depend on the emulator's wallpaper), under a made-up chat, so that it looks like it does in use. The
 * letters page with words and the mic on the bar, a long flick up with its word rising, emoji on the bar for "happy
 * birthday", the emoji panel, the symbols page and voice typing listening; in light and dark mode. The same test runs on a
 * phone and on a tablet-sized emulator (the unfolded inner screen of a foldable).
 *
 * Then, in tests of their own and with numbers of their own (so that they keep their names whatever the steps before took):
 * Hindi typed in Latin letters and written in Devanagari, Hinglish, a gallery theme (in both modes), the clipboard history,
 * swipe typing with its trail under the finger and the word it typed, and on a big screen the split keyboard held sideways.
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

    /**
     * The newer pictures are tests of their own, each well within the runner's time for one test (`timeout_msec` in
     * app/build.gradle.kts): Hindi in Latin letters, Hinglish and a gallery theme ...
     */
    @Test
    fun readmeLanguagesAndTheme() = inMode(dark = false) {
        step("Hindi in Latin letters") {
            language(Screenshots.Shots(9), "hindi-translit-light", Transliteration.LAYOUT_ID, HINDI, capitals = false, "haan kal milte hain pakka")
        }
        step("Hinglish") {
            language(Screenshots.Shots(10), "hinglish-light", HINGLISH_LAYOUT, HINGLISH, capitals = true, "haan kal milte ha")
        }
        step("gallery theme") { theme(Screenshots.Shots(11), LIGHT_THEME, "light", dark = false) }
    }

    /** ... and the clipboard history, swipe typing and (on a big screen) the split keyboard. */
    @Test
    fun readmeClipboardSwipeSplit() = inMode(dark = false) {
        step("clipboard history") { clipboard(Screenshots.Shots(12), "light", dark = false) }
        step("swipe typing") { swipe(Screenshots.Shots(13), "light", dark = false) }
        step("split keyboard") { split(Screenshots.Shots(15), "light", dark = false) }
    }

    private fun tour(mode: String, dark: Boolean, first: Int) = inMode(dark) { pass(mode, dark, Screenshots.Shots(first)) }

    /** Runs [block] in dark or light mode ([dark]) and puts the system's night mode back afterwards. */
    private fun inMode(dark: Boolean, block: () -> Unit) {
        val nightBefore = NightModeRule.current(device)
        try {
            NightModeRule.set(device, dark)
            block()
        } finally {
            step("restore night mode") { device.executeShellCommand("cmd uimode night $nightBefore") }
        }
    }

    private fun pass(mode: String, dark: Boolean, shots: Screenshots.Shots) {
        val full = !dark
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
        // numbered on its own, so that it keeps its name whatever the steps above took (the light one is readmeLanguagesAndTheme's)
        if (dark) step("gallery theme") { theme(Screenshots.Shots(34), DARK_THEME, mode, dark) }
    }

    // ---- another language ----

    /**
     * The keyboard in the layout [layoutId] (added next to English and made the current language, as the languages screen does),
     * with [words] typed: on "Hindi (Latin → देवनागरी)" a space writes each word in Devanagari and the bar shows the last word's
     * Devanagari words. [capitals] off opens a field without the capital at the start of a sentence (a capital letter is another
     * sound in the Latin spelling of Hindi). The system's spell checker is off meanwhile (it would underline the words of a
     * language the phone is not set to). English comes back afterwards.
     */
    private fun language(shots: Screenshots.Shots, name: String, layoutId: String, chat: Chat, capitals: Boolean, words: String) {
        val spellBefore = device.executeShellCommand("settings get secure $SPELL_CHECKER").trim()
        device.executeShellCommand("settings put secure $SPELL_CHECKER 0")
        prefs.enabledLayouts = listOf(LayoutRepository.DEFAULT_LANGUAGE, layoutId)
        prefs.currentLayout = layoutId
        try {
            val robot = chat(chat, dark = false, language = layoutId, capitals = capitals) ?: return
            type(robot, words)
            settle(1500)
            shots.take(name)
        } finally {
            prefs.currentLayout = LayoutRepository.DEFAULT_LANGUAGE
            prefs.enabledLayouts = listOf(LayoutRepository.DEFAULT_LANGUAGE)
            step("spell checker back") {
                if (spellBefore == "0" || spellBefore == "1") device.executeShellCommand("settings put secure $SPELL_CHECKER $spellBefore")
                else device.executeShellCommand("settings delete secure $SPELL_CHECKER")
            }
            settle(400)
        }
    }

    // ---- a gallery theme ----

    /** The keyboard in the gallery theme [id] (Settings, Appearance), a few words typed; the default look comes back afterwards. */
    private fun theme(shots: Screenshots.Shots, id: String, mode: String, dark: Boolean) {
        prefs.keyboardTheme = id
        try {
            val robot = chat(PICNIC, dark) ?: return
            type(robot, "see you by the la")
            settle(1200)
            shots.take("theme-$id-$mode")
        } finally {
            prefs.keyboardTheme = KaonPrefs.Defaults.KEYBOARD_THEME
            settle(300)
        }
    }

    // ---- the clipboard history ----

    /**
     * "Keep a clipboard history" switched on as the settings do (its mark first, then the switch), with the toolbar so that its
     * Clipboard button shows. Each made-up clip is copied while the keyboard is hidden (the chat closed), as from another app,
     * and a chat opened after it: the keyboard keeps the clip of its last visit when a field starts and looks at the clipboard
     * then (a clip replaced while the keyboard was shown is not kept, see ClipCapture). Then the panel is opened from the
     * toolbar. The history is switched off (and so deleted) afterwards.
     */
    private fun clipboard(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        ClipboardHistoryStore.markOn(context)
        prefs.clipboardHistory = true
        prefs.toolbarButton = true
        try {
            var copiedAt = 0L
            for (clip in CLIPS) {
                step("close the chat") { scenario?.close() }
                scenario = null
                settle(1000)
                instrumentation.runOnMainSync {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("note", clip))
                }
                copiedAt = SystemClock.uptimeMillis()
                settle(300)
                chat(CLIP_CHAT, dark) ?: return
                settle(500)
            }
            // the system's own preview of a copied text goes after a few seconds
            val left = CLIP_PREVIEW_MS - (SystemClock.uptimeMillis() - copiedAt)
            if (left > 0) SystemClock.sleep(left)
            openClipboardPanel()
            settle(1200)
            shots.take("clipboard-$mode")
            clickDesc(R.string.clip_history_abc)
            settle(300)
        } finally {
            prefs.toolbarButton = KaonPrefs.Defaults.TOOLBAR_BUTTON
            prefs.clipboardHistory = false
            settle(300)
        }
    }

    /** Taps the toolbar's Clipboard button, opening the toolbar first when suggestions fill the bar. */
    private fun openClipboardPanel() {
        val desc = context.getString(R.string.toolbar_clipboard)
        val button = device.wait(Until.findObject(By.desc(desc)), 2500) ?: run {
            clickDesc(R.string.toolbar_open)
            device.wait(Until.findObject(By.desc(desc)), 5000)
        }
        checkNotNull(button) { "no Clipboard button on the toolbar" }.click()
    }

    // ---- swipe typing ----

    /**
     * Swipe typing switched on, and one finger slid slowly through the letters of [SWIPE_WORD]. A picture is taken while it
     * moves along the last stretch (the trail behind the finger lasts a quarter of a second, and the word it would type floats
     * above it), then it lifts and the typed word is taken. A first swipe in a chat of its own loads the swipe model, so that the
     * pictured one is read at once. Not on a split keyboard, whose halves a swipe does not cross.
     */
    private fun swipe(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        prefs.swipeTyping = true
        prefs.keyPreview = false
        try {
            chat(SWIPE_CHAT, dark)?.let { warm ->
                if (splitKeys() != null) {
                    android.util.Log.i(Screenshots.TAG, "swipe typing: the keyboard is split, no picture")
                    return
                }
                warm.swipe("this")
                step("the first swipe") { Waits.until("the first swipe to type its word", Waits.SLOW_TIMEOUT_MS) { warm.text().isNotEmpty() } }
            }
            val robot = chat(SWIPE_CHAT, dark) ?: return
            val path = ArrayList<PointF>()
            for (ch in SWIPE_WORD) {
                val p = robot.center(robot.indexOfText(ch.toString()))
                if (path.lastOrNull()?.let { it.x == p.x && it.y == p.y } != true) path.add(p)
            }
            val stepPx = KeyboardRobot.SWIPE_STEP_DP * context.resources.displayMetrics.density
            val finger = Finger(automation)
            var picture: FutureTask<Bitmap?>? = null
            var last = path.first()
            var lifted = false
            finger.down(last.x, last.y)
            try {
                for (i in 1 until path.size) {
                    val from = path[i - 1]
                    val to = path[i]
                    // the picture is taken on its own thread while the finger keeps moving, so the trail is fresh in it
                    if (i == path.size - 1) picture = FutureTask<Bitmap?> { automation.takeScreenshot() }.also { Thread(it, "kaon-swipe-shot").start() }
                    val steps = max(1, ceil(hypot(to.x - from.x, to.y - from.y) / stepPx).toInt())
                    for (s in 1..steps) {
                        SystemClock.sleep(SWIPE_STEP_MS)
                        val f = s.toFloat() / steps
                        finger.move(from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f)
                    }
                    last = to
                }
                val held = step("the picture under the finger") { picture?.get(10, TimeUnit.SECONDS) }
                finger.up(last.x, last.y)
                lifted = true
                if (held != null) shots.take("swipe-trail-$mode", held)
            } finally {
                if (!lifted) step("cancel the finger") { finger.cancel(last.x, last.y) }
            }
            step("the swiped word") { Waits.until("the swiped word", Waits.SLOW_TIMEOUT_MS) { robot.text().isNotEmpty() } }
            settle(1200)
            Screenshots.Shots(14).take("swipe-typed-$mode")
        } finally {
            prefs.swipeTyping = KaonPrefs.Defaults.SWIPE_TYPING
            prefs.keyPreview = KaonPrefs.Defaults.KEY_PREVIEW
        }
    }

    // ---- the split keyboard ----

    /**
     * On a big screen only: the keyboard held sideways, where "Split keyboard" (Automatic, the default) puts the letters in two
     * halves under the thumbs. A screen that is upright is turned for this picture and turned back afterwards.
     */
    private fun split(shots: Screenshots.Shots, mode: String, dark: Boolean) {
        val c = context.resources.configuration
        if (!BigScreen.isBig(c.screenWidthDp.toFloat(), c.smallestScreenWidthDp)) return
        val turned = device.displayWidth < device.displayHeight
        if (turned) {
            device.setOrientationLeft()
            settle(1500)
        }
        try {
            val robot = chat(PICNIC, dark) ?: return
            type(robot, "see you at the lake")
            settle(1200)
            shots.take("split-landscape-$mode")
        } finally {
            if (turned) step("turn the screen back") {
                step("close the chat") { scenario?.close() }
                scenario = null
                device.setOrientationNatural()
                device.unfreezeRotation()
                settle(1000)
            }
        }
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

    /**
     * Opens the editor, dresses it as a chat and waits for the keyboard; null (logged) when it did not come up. [language] is the
     * layout the robot computes the keys of; [capitals] off opens a field without the capital at the start of a sentence.
     */
    private fun chat(chat: Chat, dark: Boolean, language: String = LayoutRepository.DEFAULT_LANGUAGE, capitals: Boolean = true): KeyboardRobot? {
        step("close the previous chat") { scenario?.close() }
        scenario = null
        spaceAt = null
        return step("open the chat") {
            val intent = Intent(ApplicationProvider.getApplicationContext(), EditorTestActivity::class.java)
                .putExtra(
                    EditorTestActivity.EXTRA_INPUT_TYPE,
                    if (capitals) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else InputType.TYPE_CLASS_TEXT,
                )
            val opened = ActivityScenario.launch<EditorTestActivity>(intent)
            scenario = opened
            opened.onActivity { dress(it, chat, dark) }
            val robot = KeyboardRobot(instrumentation, opened, language)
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
     * is not the one the robot computes. On a split keyboard (a big screen, whose halves the robot does not compute) the letters
     * are tapped where the accessibility tree puts them, too.
     */
    private fun type(robot: KeyboardRobot, text: String) {
        val touch = TouchInjector(automation)
        val split = splitKeys()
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
                else -> split?.get(ch.toString())?.let { touch.tap(it.x, it.y) } ?: robot.tapText(ch.toString())
            }
            SystemClock.sleep(40)
        }
    }

    /**
     * The letter keys by the accessibility tree (a key's description is its letter; the left half's copy of a middle key comes
     * first) when the keyboard is split, that is when T and Y are a gap apart; null when it is whole.
     */
    private fun splitKeys(): Map<String, PointF>? {
        val keys = LinkedHashMap<String, PointF>()
        for (node in device.findObjects(By.desc(Pattern.compile("^[A-Za-z]$")))) {
            val b = node.visibleBounds
            keys.putIfAbsent(node.contentDescription.lowercase(), PointF(b.exactCenterX(), b.exactCenterY()))
        }
        val t = keys["t"] ?: return null
        val y = keys["y"] ?: return null
        val gap = y.x - t.x
        val pitch = keys["g"]?.let { g -> keys["f"]?.let { f -> g.x - f.x } } ?: return null
        return if (gap > pitch * 1.5f) keys else null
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

        /** Hinglish, Hindi left in Latin letters. */
        private const val HINGLISH_LAYOUT = "hi_latn_qwerty"

        /** Soft gradients of the theme gallery: the light one and the dark one. */
        private const val LIGHT_THEME = "dawn"
        private const val DARK_THEME = "aurora"

        /** Made-up clips for the clipboard history, oldest first (the panel shows the newest first). */
        private val CLIPS = listOf(
            "2 lemons, bread, strawberries, oat milk",
            "https://example.com/picnic",
            "Saturday 11am at the lake",
        )

        /** The secure setting of the system's spell checker. */
        private const val SPELL_CHECKER = "spell_checker_enabled"

        /** How long the system's preview of a copied text may stay on screen. */
        private const val CLIP_PREVIEW_MS = 7_000L

        /** The swiped word, and the time between two moves of the finger (slower than a test's swipe, so the trail shows). */
        private const val SWIPE_WORD = "thanks"
        private const val SWIPE_STEP_MS = 16L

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

        private val HINDI = Chat(
            "Picnic crew", "Ana, Leo, you",
            listOf(
                false to "कल पिकनिक पर चलें? ☀️",
                false to "सब आ रहे हैं 🎉",
            ),
        )
        private val HINGLISH = Chat(
            "Picnic crew", "Ana, Leo, you",
            listOf(
                false to "Kal picnic pe chalein? ☀️",
                false to "Sab aa rahe hain 🎉",
            ),
        )
        private val CLIP_CHAT = Chat(
            "Picnic crew", "Ana, Leo, you",
            listOf(
                false to "Can someone send the plan again?",
                true to "Sure, one sec",
            ),
        )
        private val SWIPE_CHAT = Chat(
            "Leo", "online",
            listOf(
                false to "I'll bring the big blanket 🧺",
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
