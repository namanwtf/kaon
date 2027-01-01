package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SearchItem
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingsIndex
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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

    private companion object {
        /**
         * How long a wait may take before the test fails. A wait ends as soon as its condition is met; the margin is for a
         * loaded CI machine, where the first search of a test has taken over 5 s.
         */
        const val WAIT_MS = 20_000L
    }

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
    private fun App(factory: (Context, Boolean) -> SearchIndexSource = SearchIndexSource::forContext) = SettingsApp(
        prefs = prefs,
        uiPrefs = UiPrefs.from(context),
        imeStatus = ImeStatus(enabled = true, selected = true),
        voiceState = VoiceAddonState.NOT_INSTALLED,
        voice = noVoice,
        learned = NoLearnedData,
        versionName = "test",
        platform = noPlatform,
        searchSourceFactory = factory,
    )

    private fun openSearch() {
        rule.onNodeWithText("Search settings").performClick()
        rule.waitForIdle()
    }

    private fun type(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("result", substring = true).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("Nothing found", substring = true).fetchSemanticsNodes().isNotEmpty() }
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
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Vibrate on key press").fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithText("Size and position").fetchSemanticsNodes().isNotEmpty() }
        // we are on the Appearance screen now
        rule.onNodeWithText("Key height").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("vibrate", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Vibrate on key press").assertExists() // the results of the same query
    }

    @Test
    fun aResultInAFoldedGroupOpensTheGroupAndRemembersItOpen() {
        UiPrefs.from(context).setGroupOpen("gestures_advanced", false) // the user had folded it
        rule.setContent { App() }
        openSearch()
        type("swipe left to delete")
        rule.onNodeWithText("Swipe left to delete words").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Delete and undo swipes").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        // the switch itself is there: the group was opened for it
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Swipe left to delete words").fetchSemanticsNodes().isNotEmpty() }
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
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Key sound").fetchSemanticsNodes().isNotEmpty() }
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
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Size and position").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun nothingIsBuiltBeforeSearchIsOpened() {
        var built = 0
        rule.setContent { App { _, _ -> SearchIndexSource { built++; SettingsIndex(emptyList()) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Search settings").assertExists() // the home screen is up
        assertEquals(0, built, "the index was built at start-up")
        // visiting other screens builds nothing either
        rule.onNodeWithText("Typing").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        assertEquals(0, built, "the index was built by visiting a screen")
        openSearch()
        rule.waitUntil(WAIT_MS) { built == 1 }
        rule.waitForIdle()
        assertEquals(1, built, "the index is built once, when search opens")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        openSearch()
        rule.waitForIdle()
        assertEquals(1, built, "and kept for the rest of the visit")
    }

    @Test
    fun theSourceBuildsNothingUntilItIsAskedToLoad() {
        var built = 0
        val source = SearchIndexSource { built++; SettingsIndex(emptyList()) }
        assertEquals(null, source.ready)
        assertEquals(0, built)
        kotlinx.coroutines.runBlocking { source.load(); source.load() }
        assertEquals(1, built)
    }

    @Test
    fun theQueryIsEmptyAgainAfterSearchIsLeftButNotWhileAResultIsLookedAt() {
        rule.setContent { App() }
        openSearch()
        type("vibrate")
        // leaving Search by Back: the next visit starts empty
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        openSearch()
        rule.onNodeWithText("Find a setting by its name", substring = true).assertExists()
        rule.onAllNodesWithText("Vibrate on key press").assertCountEquals(0)
        // a result pushed and Back from it: the same results
        type("vibrate")
        rule.onNodeWithText("Vibrate on key press").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Size and position").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Vibrate on key press").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theQueryOfAnOpenSearchSurvivesAFoldButAClosedOneIsNotBroughtBack() {
        val tester = StateRestorationTester(rule)
        tester.setContent { App() }
        openSearch()
        type("sound")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        openSearch()
        rule.onNodeWithText("Find a setting by its name", substring = true).assertExists()
    }

    @Test
    fun aResultThatIsHiddenBehindASwitchThatIsOffSaysWhatToDo() {
        prefs.haptics = false
        rule.setContent { App() }
        openSearch()
        type("vibration strength")
        rule.onNodeWithText("Vibration strength").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Turn this on to see Vibration strength").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theRowThatWasAskedForIsAnnouncedToTalkBackThroughALiveRegion() {
        rule.setContent { App() }
        openSearch()
        type("key height")
        rule.onNodeWithText("Key height").performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Showing Key height")).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNode(androidx.compose.ui.test.hasContentDescription("Showing Key height")).fetchSemanticsNode()
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, node.config[androidx.compose.ui.semantics.SemanticsProperties.LiveRegion])
        // the row itself is marked as the one that was asked for
        rule.waitUntil(WAIT_MS) { rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(io.github.namanwtf.kaon.ui.components.SettingAnchored)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aLongListSaysHowManyThereReallyAreAndCanShowAll() {
        val items = (1..45).map { SearchItem("l$it", Route.TYPING, "Layout $it", null, emptyList(), "Layout $it", SettingEntry.Kind.SETTING) }
        val source = SearchIndexSource { SettingsIndex(items) }
        var query by androidx.compose.runtime.mutableStateOf("layout")
        rule.setContent { io.github.namanwtf.kaon.ui.theme.KaonTheme(io.github.namanwtf.kaon.ui.state.UiThemeSpec(dark = true, dynamic = false, amoled = false)) { io.github.namanwtf.kaon.ui.screens.SearchScreen(query, { query = it }, source, {}, {}) } }
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("Showing 30 of 45 results").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Show all 45 results").performScrollTo().performClick()
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText("45 results").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("Show all 45 results").assertCountEquals(0)
    }

    @Test
    fun theQueryIsCutAtAHundredCharacters() {
        rule.setContent { App() }
        openSearch()
        rule.onNode(hasSetTextAction()).performTextInput("x".repeat(250))
        rule.waitForIdle()
        val text = rule.onNode(hasSetTextAction()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        assertEquals(SettingsIndex.MAX_QUERY, text.length)
    }
}
