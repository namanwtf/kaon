package io.github.namanwtf.kaon.e2e

import android.content.Context
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * The settings app opens and works: it renders (the home screen, not the first-run onboarding), the gestures screen can be
 * reached, and a switch there changes the preference the keyboard reads.
 *
 * Texts are looked up by their string resource names, so a change of wording does not break the test; a renamed or
 * removed string fails it.
 */
@RunWith(AndroidJUnit4::class)
class SettingsSmokeTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val ime = ImeRule()

    /** Opens the app on its home screen: the onboarding only runs the first time. */
    private val onboardingDone = object : ExternalResource() {
        override fun before() {
            context.getSharedPreferences(UI_STATE_FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_ONBOARDING_DONE, true).commit()
        }

        override fun after() {
            context.getSharedPreferences(UI_STATE_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private val compose = createAndroidComposeRule<SettingsActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ime).around(onboardingDone).around(compose)

    @Test
    fun theSettingsAppRenders() {
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) {
            compose.onAllNodesWithText("Kaon", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val tagline = string("ui_home_tagline")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(tagline).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun gesturesScreenOpensAndASwitchChangesThePreference() {
        val navLabel = string("ui_nav_gestures")
        val screenTitle = string("ui_gestures_title")
        val flickTitle = string("ui_g_flick")

        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(navLabel).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onNodeWithText(navLabel))
        // the title is in the app bar, possibly twice while the bar collapses
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(screenTitle).fetchSemanticsNodes().isNotEmpty() }

        val prefs = KaonPrefs.from(context)
        val before = prefs.gestureFlickUp
        // a switch row is one toggleable node whose merged text holds the title and the summary
        val row = compose.onNode(hasText(flickTitle) and isToggleable())
        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { prefs.gestureFlickUp != before }
        assertEquals("the flick-up preference after one tap on its switch", !before, prefs.gestureFlickUp)

        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { prefs.gestureFlickUp == before }
        assertTrue("a second tap switches it back", prefs.gestureFlickUp == before)
    }

    /**
     * Voice typing, built in, on a device without the speech model and without the add-on: the settings offer the one-time
     * download for the user's languages (a button this test never taps: nothing in CI calls GitHub), no longer the add-on's download (changed on
     * purpose with the built-in voice typing), and the key switch writes the preference the keyboard reads.
     */
    @Test
    fun voiceScreenOffersTheSpeechModelAndItsKeySwitchWorks() {
        val navLabel = string("ui_nav_voice")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(navLabel).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onNodeWithText(navLabel))

        // one card for the user's languages with one recommended download, "Download (57 MB)" or the voice pack's size (changed
        // on purpose after 0.1.39: the speech model had a card of its own)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(string("ui_vsetup_packs_title")).fetchSemanticsNodes().isNotEmpty() }
        val download = string("ui_vsetup_download") + " ("
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(download, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string("ui_voice_intro_builtin")).assertExists()
        assertTrue(
            "the add-on is no longer offered for download",
            compose.onAllNodesWithText(string("ui_voice_download").substringBefore("("), substring = true).fetchSemanticsNodes().isEmpty(),
        )

        val prefs = KaonPrefs.from(context)
        val before = prefs.voiceKey
        val row = compose.onNode(hasText(string("ui_voice_key")) and isToggleable())
        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { prefs.voiceKey != before }
        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { prefs.voiceKey == before }
    }

    /**
     * The Updates screen opens and says what it is, offers the check (which this test never taps: no request goes to GitHub from a
     * test), and its "check when settings open" switch is off and writes the flag the settings read at start.
     */
    @Test
    fun updatesScreenOpensOffersTheCheckAndItsAutomaticSwitchIsOffByDefault() {
        val navLabel = string("ui_nav_updates")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(navLabel).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onNodeWithText(navLabel))
        val check = string("ui_upd_check")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(check).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string("ui_upd_intro")).assertExists()

        val ui = context.getSharedPreferences(UI_STATE_FILE, Context.MODE_PRIVATE)
        assertTrue("the automatic check is off by default", !ui.getBoolean("check_updates_on_open", false))
        val row = compose.onNode(hasText(string("ui_upd_auto")) and isToggleable())
        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { ui.getBoolean("check_updates_on_open", false) }
        scrollAndClick(row)
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { !ui.getBoolean("check_updates_on_open", false) }
    }

    /** Search finds a setting by a synonym ("buzz"), opens its screen, and the Background page opens from Privacy. */
    @Test
    fun searchFindsASettingBySynonymAndOpensItsScreen() {
        val entry = string("ui_search_entry")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(entry).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onNodeWithText(entry))
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput("buzz")
        val target = string("ui_ap_haptics")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(target).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onAllNodesWithText(target).onFirst())
        // the Appearance screen: its own title is in the app bar
        val title = string("ui_appearance_title")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(string("ui_ap_section_feedback")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theBackgroundPageOpensFromPrivacy() {
        val navLabel = string("ui_nav_privacy")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(navLabel).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onNodeWithText(navLabel))
        val link = string("ui_bg_title")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(link).fetchSemanticsNodes().isNotEmpty() }
        scrollAndClick(compose.onAllNodesWithText(link).onFirst())
        val headline = string("ui_bg_headline")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(headline).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun scrollAndClick(node: SemanticsNodeInteraction) {
        try {
            node.performScrollTo()
        } catch (_: AssertionError) {
            // not inside a scrollable container: it is on screen already
        }
        node.performClick()
    }

    /** The app's string named [name]; a missing string fails the test (the settings UI is part of the build). */
    private fun string(name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        assertTrue("the app has no string resource '$name'", id != 0)
        return context.getString(id)
    }

    companion object {
        private const val UI_STATE_FILE = "kaon_ui_state"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
    }
}
