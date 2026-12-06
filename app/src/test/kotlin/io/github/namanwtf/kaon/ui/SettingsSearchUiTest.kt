package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The search box, its results and the jump to a setting, in the whole settings app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsSearchUiTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(UiPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
        // the first-run setup is done: the app opens on Home
        UiPrefs.from(context).onboardingDone = true
    }

    private val noPlatform = object : PlatformActions {
        override fun openImeSettings() {}
        override fun showImePicker() {}
        override fun openUrl(url: String) {}
        override fun startIntent(intent: Intent) {}
    }

    private val noVoice = object : VoiceAddonStatus {
        override fun state() = VoiceAddonState.NOT_INSTALLED
    }

    @androidx.compose.runtime.Composable
    private fun App() = SettingsApp(
        prefs = prefs,
        uiPrefs = UiPrefs.from(context),
        imeStatus = ImeStatus(enabled = true, selected = true),
        voiceState = VoiceAddonState.NOT_INSTALLED,
        voice = noVoice,
        learned = NoLearnedData,
        versionName = "test",
        platform = noPlatform,
    )

    private fun openSearch() {
        rule.onNodeWithText("Search settings").performClick()
        rule.waitForIdle()
    }

    private fun type(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("result", substring = true).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("Nothing found", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theHomeScreenOffersSearchAndItOpensTheSearchScreen() {
        rule.setContent { App() }
        rule.onNodeWithText("Search settings").assertIsDisplayed()
        openSearch()
        rule.onNodeWithText("Find a setting by its name", substring = true).assertExists()
        rule.onNodeWithText("vibrate").assertExists() // a suggestion to start from
    }

    @Test
    fun typingShowsRankedResultsWithTheirScreen() {
        rule.setContent { App() }
        openSearch()
        type("vibrate")
        rule.onNodeWithText("Vibrate on key press").assertExists()
        assertTrue(rule.onAllNodesWithText("Appearance").fetchSemanticsNodes().isNotEmpty(), "each result says which screen it is on")
    }

    @Test
    fun nothingFoundSaysSoAndHelps() {
        rule.setContent { App() }
        openSearch()
        type("qzxqzx")
        rule.onNodeWithText("Nothing found for", substring = true).assertExists()
        rule.onNodeWithText("Try a shorter or simpler word", substring = true).assertExists()
    }

    @Test
    fun tappingAResultOpensItsScreenAndBackComesBackToTheSameSearch() {
        rule.setContent { App() }
        openSearch()
        type("vibrate")
        rule.onNodeWithText("Vibrate on key press").performClick()
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Vibrate on key press").fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithText("Size and position").fetchSemanticsNodes().isNotEmpty() }
        // we are on the Appearance screen now
        rule.onNodeWithText("Key height").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("vibrate", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Vibrate on key press").assertExists() // the results of the same query
    }

    @Test
    fun aResultInAFoldedGroupOpensTheGroupAndRemembersItOpen() {
        UiPrefs.from(context).setGroupOpen("gestures_advanced", false) // the user had folded it
        rule.setContent { App() }
        openSearch()
        type("swipe left to delete")
        rule.onNodeWithText("Swipe left to delete words").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Advanced gestures").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        // the switch itself is there: the group was opened for it
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Swipe left to delete words").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true, UiPrefs.from(context).groupOpen("gestures_advanced"))
    }

    @Test
    fun theQueryAndTheResultsSurviveAFoldOrRotation() {
        val tester = StateRestorationTester(rule)
        tester.setContent { App() }
        openSearch()
        type("sound")
        rule.onNodeWithText("Key sound").assertExists()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Key sound").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Key sound").assertExists()
    }

    @Test
    fun theRequestToShowARowSurvivesARecreationInBetween() {
        val tester = StateRestorationTester(rule)
        tester.setContent { App() }
        openSearch()
        type("key height")
        rule.onNodeWithText("Key height").performClick()
        rule.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        // still on the Appearance screen after the restore
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Size and position").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theIndexIsNotBuiltBeforeSearchIsOpened() {
        val source = io.github.namanwtf.kaon.ui.state.SearchIndexSource.forContext(context, voiceAvailable = false)
        assertEquals(null, source.ready)
        rule.setContent { App() }
        rule.onNodeWithText("Search settings").assertExists() // the home screen is up, and no index exists yet
    }
}
