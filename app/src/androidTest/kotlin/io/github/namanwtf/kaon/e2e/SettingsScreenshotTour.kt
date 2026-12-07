package io.github.namanwtf.kaon.e2e

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.e2e.Screenshots.settle
import io.github.namanwtf.kaon.e2e.Screenshots.step
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.SettingsActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * Pictures of the settings app: the home screen, every screen reachable from it, the licences, and the first-run setup, in
 * light and in dark mode. Pictures, not assertions: see [ScreenshotTour] (same switch, same directory, nothing here fails the
 * test; a screen that cannot be reached is logged and skipped).
 *
 * Files: 40 to 59 light, 60 to 79 dark, 90 and up the first-run setup.
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenshotTour {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    // Kaon is switched on and selected (as in SettingsSmokeTest), and the Kaon palette is used so that the pictures do not
    // depend on the emulator's wallpaper colours
    private val ime = ImeRule { dynamicColor = false }

    private val dayOrNight = NightModeRule { it.methodName.endsWith("Dark") }

    /** The first-run setup only runs while it has not been done: every test but the onboarding one starts on the home screen. */
    private val uiState = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                val state = context.getSharedPreferences(UI_STATE_FILE, Context.MODE_PRIVATE)
                state.edit().putBoolean(KEY_ONBOARDING_DONE, !description.methodName.startsWith("onboarding")).commit()
                try {
                    base.evaluate()
                } finally {
                    state.edit().clear().commit()
                }
            }
        }
    }

    private val compose = createAndroidComposeRule<SettingsActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Screenshots.gate).around(ime).around(dayOrNight).around(uiState).around(compose)

    @Test
    fun settingsTourLight() = tour(Screenshots.Shots(first = 40), "light", full = true)

    @Test
    fun settingsTourDark() = tour(Screenshots.Shots(first = 60), "dark", full = false)

    /** Search: the empty box, a query with results, the screen a result opens, and the Background page. Files 80 to 89. */
    @Test
    fun searchTourLight() = searchTour(Screenshots.Shots(first = 80), "light")

    @Test
    fun searchTourDark() = searchTour(Screenshots.Shots(first = 85), "dark")

    private fun searchTour(shots: Screenshots.Shots, mode: String) {
        val tagline = string("ui_home_tagline")
        step("search") {
            waitForText(tagline)
            clickText(string("ui_search_entry"))
            compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            settle(500)
            shots.take("search-empty-$mode")
            compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("dark")
            settle(500)
            shots.take("search-results-$mode")
            device.pressBack() // hides the keyboard
            settle(300)
            clickText(string("ui_ap_section_theme"))
            settle(900)
            shots.take("search-result-opened-$mode")
        }
        step("background page") {
            device.pressBack(); device.pressBack()
            waitForText(tagline)
            openFromHome(string("ui_nav_privacy"), tagline)
            clickText(string("ui_bg_title"))
            settle(500)
            shots.take("background-$mode")
            compose.onRoot().performTouchInput { swipeUp() }
            settle()
            shots.take("background-more-$mode")
        }
    }

    /**
     * For the README (only with `-e kaonReadmeShots true`, see [ReadmeScreenshotTour]): search with the keyboard as a new
     * install has it, the query typed with real taps on its keys (found by what a screen reader calls them). File 96.
     */
    @Test
    fun readmeSearchLight() {
        assumeTrue("README pictures are off", InstrumentationRegistry.getArguments().getString(Screenshots.README_ARG) == "true")
        val shots = Screenshots.Shots(first = 96)
        val prefs = KaonPrefs.from(context)
        prefs.stripMic = KaonPrefs.Defaults.STRIP_MIC
        prefs.emojiKey = KaonPrefs.Defaults.EMOJI_KEY
        prefs.oneLanguageGlobe = KaonPrefs.Defaults.ONE_LANGUAGE_GLOBE
        prefs.commaSettings = KaonPrefs.Defaults.COMMA_SETTINGS
        prefs.toolbarButton = KaonPrefs.Defaults.TOOLBAR_BUTTON
        prefs.suggestions = KaonPrefs.Defaults.SUGGESTIONS
        step("search, typed on the keyboard") {
            waitForText(string("ui_home_tagline"))
            clickText(string("ui_search_entry"))
            compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            Waits.poll("the keyboard under the search box", Waits.SLOW_TIMEOUT_MS) {
                device.findObject(androidx.test.uiautomator.By.desc(context.getString(io.github.namanwtf.kaon.R.string.keyboard_description)))
            }
            settle(800)
            for (letter in "dark") {
                device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.desc(java.util.regex.Pattern.compile("(?i)$letter"))), 3000)?.click()
                settle(150)
            }
            // the results come from an index built the first time search opens: wait for the query to be in the box and for a
            // result, then take the picture (what the box holds is logged, so a picture without them can be explained)
            val box = androidx.compose.ui.test.hasSetTextAction()
            step("wait for the results") {
                compose.waitUntil(Waits.SLOW_TIMEOUT_MS) {
                    compose.onAllNodes(box).fetchSemanticsNodes().any { node ->
                        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text == "dark"
                    } && compose.onAllNodesWithText(string("ui_ap_section_theme")).fetchSemanticsNodes().isNotEmpty()
                }
            }
            step("log the box") {
                val text = compose.onAllNodes(box).fetchSemanticsNodes()
                    .map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text }
                android.util.Log.i(Screenshots.TAG, "search box holds $text")
            }
            settle(1200)
            shots.take("search-typed-light")
        }
    }

    /** The first-run setup (the emulator has Kaon switched on and selected, so it opens on "Try it"), then Back to the first step. */
    @Test
    fun onboardingTour() {
        val shots = Screenshots.Shots(first = 90)
        val next = string("ui_ob_next")
        val back = string("ui_ob_back")
        step("first-run setup") {
            waitForText(string("ui_ob_skip"))
            settle(600)
            shots.take("onboarding-1-opens-on")
            // the "Try it" step: tap the field so the keyboard comes up under it
            step("onboarding with the keyboard") {
                clickText(string("ui_ob_try_label"))
                Waits.poll("the keyboard under the setup", Waits.DEFAULT_TIMEOUT_MS) {
                    device.findObject(androidx.test.uiautomator.By.desc(context.getString(io.github.namanwtf.kaon.R.string.keyboard_description)))
                }
                settle(600)
                shots.take("onboarding-2-try-it-with-keyboard")
                device.pressBack() // hides the keyboard (the back press that closes it is not seen by the app)
                settle(400)
            }
            step("customise step") {
                clickText(next)
                settle(700)
                shots.take("onboarding-3-make-it-yours")
            }
            for (n in 4..6) {
                step("back to step ${n - 3}") {
                    clickText(back)
                    settle(700)
                    shots.take("onboarding-$n-back")
                }
            }
        }
    }

    // ---- the tour ----

    private fun tour(shots: Screenshots.Shots, mode: String, full: Boolean) {
        val tagline = string("ui_home_tagline")
        step("home") {
            waitForText(tagline)
            settle(600)
            shots.take("home-$mode")
            if (full) {
                step("home scrolled") {
                    compose.onRoot().performTouchInput { swipeUp() }
                    settle()
                    shots.take("home-scrolled-$mode")
                    compose.onRoot().performTouchInput { swipeDown() }
                    settle(200)
                }
                step("home with Material You") {
                    KaonPrefs.from(context).dynamicColor = true
                    settle(600)
                    shots.take("home-material-you-$mode")
                    KaonPrefs.from(context).dynamicColor = false
                    settle(300)
                }
            }
        }
        for ((name, label) in SCREENS) {
            // the dark tour shows the screens with the most going on; the light one shows all of them
            if (!full && name !in DARK_SCREENS) continue
            step("screen $name") {
                openFromHome(string(label), tagline)
                settle(500)
                shots.take("$name-$mode")
                if (full || name in LONG_SCREENS) step("$name scrolled") {
                    compose.onRoot().performTouchInput { swipeUp() }
                    settle()
                    shots.take("$name-more-$mode")
                }
                if (name == "privacy" && full) step("learned words") {
                    clickText(string("ui_learned_open"))
                    waitForText(string("ui_learned_title"))
                    settle(500)
                    shots.take("learned-words-$mode")
                    device.pressBack()
                    settle(400)
                }
                if (name == "about" && full) step("licences") {
                    clickText(string("ui_about_oss"))
                    settle(500)
                    shots.take("licences-$mode")
                    device.pressBack()
                    settle(400)
                }
                backToHome(tagline)
            }
        }
    }

    private fun openFromHome(label: String, tagline: String) {
        waitForText(tagline)
        scrollAndClick(compose.onAllNodesWithText(label).onFirst())
        // the home screen leaves the composition when the transition to the next one has finished
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(tagline).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
    }

    private fun backToHome(tagline: String) {
        device.pressBack()
        waitForText(tagline)
        compose.waitForIdle()
    }

    private fun clickText(text: String) {
        waitForText(text)
        scrollAndClick(compose.onAllNodesWithText(text).onFirst())
    }

    private fun scrollAndClick(node: SemanticsNodeInteraction) {
        try {
            node.performScrollTo()
        } catch (_: AssertionError) {
            // not inside a scrollable container: it is on screen already
        }
        node.performClick()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    /** The app's string named [name]. */
    private fun string(name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        check(id != 0) { "the app has no string resource '$name'" }
        return context.getString(id)
    }

    companion object {
        private const val UI_STATE_FILE = "kaon_ui_state"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"

        /** Picture name to the string resource of the label on the home screen. */
        private val SCREENS = listOf(
            "typing" to "ui_nav_typing",
            "gestures" to "ui_nav_gestures",
            "appearance" to "ui_nav_appearance",
            "languages" to "ui_nav_languages",
            "voice" to "ui_nav_voice",
            "privacy" to "ui_nav_privacy",
            "stats" to "ui_nav_stats",
            "updates" to "ui_nav_updates",
            "about" to "ui_nav_about",
        )
        private val DARK_SCREENS = setOf("gestures", "appearance", "languages", "stats")
        private val LONG_SCREENS = setOf("gestures", "appearance", "stats")
    }
}
