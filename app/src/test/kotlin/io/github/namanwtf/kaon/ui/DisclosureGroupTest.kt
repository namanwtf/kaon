package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.DisclosureGroup
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.state.DisclosureState
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Collapsible groups: never hide an existing setting by default, open or closed as the user left them, also after a restart or a fold. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DisclosureGroupTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(UiPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun theStateIsClosedUntilTheUserOpensItAndThenKeptInThePrefs() {
        val ui = UiPrefs.from(context)
        val state = DisclosureState.of(ui)
        assertFalse(state.isOpen("g"))
        assertTrue(state.isOpen("g", default = true), "a group that says it starts open is open until the user chooses")
        assertNull(ui.groupOpen("g"), "nothing is stored until the user chooses")
        state.toggle("g")
        assertTrue(state.isOpen("g"))
        assertEquals(true, UiPrefs.from(context).groupOpen("g"))
        // a new process: a new state object reads what was kept
        assertTrue(DisclosureState.of(UiPrefs.from(context)).isOpen("g"))
        state.toggle("g")
        assertFalse(DisclosureState.of(UiPrefs.from(context)).isOpen("g"))
    }

    @Test
    fun aGroupThatStartsClosedHidesItsRowsUntilItsHeaderIsTapped() {
        val state = DisclosureState()
        rule.setContent {
            KaonTheme(theme) {
                CompositionLocalProvider(LocalDisclosure provides state) {
                    DisclosureGroup("x", "Fine group", "A summary") { Text("inside") }
                }
            }
        }
        rule.onNodeWithText("Fine group").assertExists()
        rule.onNodeWithText("inside").assertDoesNotExist()
        rule.onNodeWithText("Fine group").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("inside").assertExists()
        rule.onNodeWithText("Fine group").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("inside").assertDoesNotExist()
    }

    @Test
    fun noGroupHidesAnythingUntilTheUserFoldsIt() {
        val prefs = KaonPrefs.from(context)
        rule.setContent {
            KaonTheme(theme) {
                CompositionLocalProvider(LocalDisclosure provides remember { DisclosureState.of(UiPrefs.from(context)) }) {
                    GesturesScreen(rememberPrefsModel(prefs)) {}
                }
            }
        }
        // every gesture that existed before the groups did is on the screen from the start
        for (t in listOf("Swipe typing", "Flick up for a prediction", "Swipe left to delete words", "Swipe right to bring the word back", "Swipe down for symbols", "Space-bar trackpad", "Hold a key to move the cursor")) {
            assertTrue(rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty(), "'$t' is hidden by default")
        }
        rule.onNodeWithText("Delete and undo swipes").assertExists()
        val summary = { n: Int -> "Swipe left to delete a word, swipe right to bring it back. $n of 2 switched on." }
        rule.onNodeWithText(summary(0)).assertExists() // undo is on by default but cannot act while deleting is off: it does not count
        prefs.gestureSwipeLeftDelete = true
        rule.waitForIdle()
        rule.onNodeWithText(summary(2)).assertExists()
        prefs.gestureSwipeRightUndo = false
        rule.waitForIdle()
        rule.onNodeWithText(summary(1)).assertExists()
        prefs.gestureSwipeRightUndo = true
        // the user can fold the group; it stays folded
        rule.onNodeWithText("Delete and undo swipes").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Swipe left to delete words").assertDoesNotExist()
        assertEquals(false, UiPrefs.from(context).groupOpen(io.github.namanwtf.kaon.ui.state.SettingGroups.GESTURES_ADVANCED))
    }

    @Test
    fun theLongPressTimingIsStillOnTheTypingScreen() {
        val prefs = KaonPrefs.from(context)
        rule.setContent {
            KaonTheme(theme) {
                CompositionLocalProvider(LocalDisclosure provides remember { DisclosureState.of(UiPrefs.from(context)) }) {
                    TypingScreen(rememberPrefsModel(prefs)) {}
                }
            }
        }
        rule.onNodeWithText("Fine tuning").assertExists()
        rule.onNodeWithText("Long-press delay").assertExists()
        rule.onNodeWithText("Auto-correct").assertExists()
    }

    @Test
    fun aFoldedGroupStaysFoldedAcrossAFoldOrUnfoldOfThePhone() {
        val prefs = KaonPrefs.from(context)
        val tester = StateRestorationTester(rule)
        tester.setContent {
            KaonTheme(theme) {
                CompositionLocalProvider(LocalDisclosure provides remember { DisclosureState.of(UiPrefs.from(context)) }) {
                    GesturesScreen(rememberPrefsModel(prefs)) {}
                }
            }
        }
        rule.onNodeWithText("Delete and undo swipes").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Swipe left to delete words").assertDoesNotExist()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.onNodeWithText("Swipe left to delete words").assertDoesNotExist()
        rule.onNodeWithText("Delete and undo swipes").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Swipe left to delete words").assertExists()
    }

    @Test
    fun theGestureCardsAreInTheOrderTheyAlwaysHadAndTheCursorHoldStaysWithTheTrackpad() {
        val prefs = KaonPrefs.from(context)
        rule.setContent {
            KaonTheme(theme) {
                CompositionLocalProvider(LocalDisclosure provides remember { DisclosureState.of(UiPrefs.from(context)) }) {
                    GesturesScreen(rememberPrefsModel(prefs)) {}
                }
            }
        }
        val order = listOf(
            "Swipe typing", "Flick up for a prediction", "Swipe left to delete words", "Swipe right to bring the word back",
            "Swipe down for symbols", "Space-bar trackpad", "Hold a key to move the cursor",
        )
        val tops = order.map { t -> rule.onAllNodesWithText(t).fetchSemanticsNodes().first().positionInRoot.y }
        assertEquals(tops.sorted(), tops, "the gesture cards moved: $order at $tops")
        // the hold row is in the trackpad card: no other title between the trackpad's and the hold row's
        val between = rule.onAllNodesWithText("Swipe down for symbols").fetchSemanticsNodes().first().positionInRoot.y
        assertTrue(tops[6] > tops[5] && tops[5] > between)
    }
}
