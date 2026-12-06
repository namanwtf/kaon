package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.ui.components.GlowPlan
import io.github.namanwtf.kaon.ui.components.animationsEnabled
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.state.LocalSettingFocus
import io.github.namanwtf.kaon.ui.state.SettingFocus
import io.github.namanwtf.kaon.ui.state.SettingTarget
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Show me this setting": the request, how it is saved, and the row scrolling into view. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingFocusTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    @Test
    fun aRequestIsReplacedByTheNextOneAndOnlyClearedByItsOwnNumber() {
        val f = SettingFocus()
        f.show("A")
        val first = f.target!!
        f.show("B")
        f.clear(first.nonce) // the old request's timer fires late: it must not remove the new request
        assertEquals("B", f.target?.anchor)
        f.clear(f.target!!.nonce)
        assertNull(f.target)
    }

    @Test
    fun theRequestIsSavedAndRestoredWithTheNavigation() {
        val f = SettingFocus()
        f.show("Key height", "Turn this on to see Key height")
        val saved = with(SettingFocus.Saver) { SaverScope { true }.save(f) }!!
        val back = SettingFocus.Saver.restore(saved)!!
        assertEquals(f.target, back.target)
        // a request after a restore is newer than the restored one
        back.show("X")
        assertEquals(true, back.target!!.nonce > f.target!!.nonce)
        // nothing asked for: nothing is saved (an empty save is not kept, and the restored state starts empty too)
        val none = with(SettingFocus.Saver) { SaverScope { true }.save(SettingFocus()) }
        if (none != null) assertNull(SettingFocus.Saver.restore(none)!!.target)
    }

    @Test
    fun aRowFarDownTheScreenScrollsIntoViewWhenItIsAskedFor() {
        prefs.sound = true // reveals "Click volume", the last row of the Appearance screen
        val focus = SettingFocus(SettingTarget("Click volume", 1))
        rule.setContent {
            KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) {
                CompositionLocalProvider(LocalSettingFocus provides focus) { AppearanceScreen(rememberPrefsModel(prefs)) {} }
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        rule.onNodeWithText("Click volume").assertIsDisplayed()
    }

    @Test
    fun withoutARequestNothingScrolls() {
        prefs.sound = true
        rule.setContent {
            KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} }
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        rule.onNodeWithText("Preview").assertIsDisplayed()
        rule.onNodeWithText("Click volume").assertIsNotDisplayed() // so the test above does prove the scroll
    }

    @Test
    fun theRequestSurvivesTheActivityBeingRecreatedInBetween() {
        // the same saver and the same rememberSaveable that SettingsApp uses
        val tester = androidx.compose.ui.test.junit4.StateRestorationTester(rule)
        lateinit var seen: SettingFocus
        tester.setContent {
            val focus = androidx.compose.runtime.saveable.rememberSaveable(saver = SettingFocus.Saver) { SettingFocus() }
            seen = focus
        }
        rule.runOnIdle { seen.show("Key height", "Turn this on to see Key height") }
        rule.waitForIdle()
        val before = seen.target
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(before, seen.target)
        assertEquals("Turn this on to see Key height", seen.target?.hint)
    }

    @Test
    fun theHighlightLastsAboutThreeSecondsAndHasNoFadeWhenAnimationsAreOff() {
        val on = GlowPlan.of(animationsOn = true)
        val off = GlowPlan.of(animationsOn = false)
        assertEquals(3_000L, on.totalMs)
        assertEquals(3_000L, off.totalMs)
        assertEquals(0L, off.fadeMs)
        assertTrue(on.fadeMs > 0 && on.holdMs > on.fadeMs)
    }

    @Test
    fun animationsAreOffWhenTheSystemScaleIsZero() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertEquals(false, animationsEnabled(context))
        android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertEquals(true, animationsEnabled(context))
    }

    // ---- where the row ends up: clear of the navigation bar ----

    @Test
    fun aRowIsBroughtIntoViewWithRoomBelowItSoThatTheNavigationBarDoesNotCoverIt() {
        val barDp = 80
        val focus = SettingFocus(SettingTarget("Row 40", 1))
        rule.setContent {
            KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) {
                CompositionLocalProvider(LocalSettingFocus provides focus) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            repeat(60) { i -> androidx.compose.material3.Text("Row $i", Modifier.fillMaxWidth().height(56.dp).settingAnchor("Row $i")) }
                        }
                        // the bar the app draws under (edge to edge): the list scrolls beneath it
                        androidx.compose.foundation.layout.Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth().height(barDp.dp))
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        val root = rule.onRoot().getBoundsInRoot()
        val row = rule.onNodeWithText("Row 40").getBoundsInRoot()
        assertTrue(row.bottom <= root.bottom - barDp.dp, "the row ends at ${row.bottom}, under the bar that starts at ${root.bottom - barDp.dp}")
        assertTrue(row.top >= root.top, "the row is above the top of the screen")
    }

    /** Shows [content] in a window that is [heightDp] tall, as a small phone or a window cut by the keyboard would. */
    private fun inShortWindow(heightDp: Int, focus: SettingFocus, content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) {
                CompositionLocalProvider(LocalSettingFocus provides focus) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(heightDp.dp)) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    @Test
    fun theControlsUnderAHeadingComeIntoViewWithTheHeading() {
        val window = 420
        inShortWindow(window, SettingFocus(SettingTarget("Theme", 1))) { AppearanceScreen(rememberPrefsModel(prefs)) {} }
        // the heading says Theme; what the person came for is the choice under it
        val dark = rule.onNodeWithText("Dark").getBoundsInRoot()
        assertTrue(dark.bottom <= window.dp - 48.dp, "the choices under the Theme heading end at ${dark.bottom}, inside the bar area of a $window dp window")
        assertTrue(dark.top >= 0.dp)
        rule.onNodeWithText("Dark").assertIsDisplayed()
    }

    @Test
    fun theLabelOfASettingWithTwoChoicesComesIntoViewWithItsChoices() {
        prefs.oneHanded = true
        val window = 420
        inShortWindow(window, SettingFocus(SettingTarget("Side", 1))) { AppearanceScreen(rememberPrefsModel(prefs)) {} }
        // "Right" is also a choice of the keyboard width on big screens, further down: the one under the Side label is the first
        val rightChoice = rule.onAllNodesWithText("Right")[0]
        val right = rightChoice.getBoundsInRoot()
        assertTrue(right.bottom <= window.dp - 48.dp, "the choices under the Side label end at ${right.bottom}")
        rightChoice.assertIsDisplayed()
    }

    @Test
    fun theLanguagesInUseComeIntoViewWithTheirHeading() {
        val window = 420
        inShortWindow(window, SettingFocus(SettingTarget("In use", 1))) { io.github.namanwtf.kaon.ui.screens.LanguagesScreen(rememberPrefsModel(prefs)) {} }
        rule.onNodeWithText("English (QWERTY)").assertIsDisplayed()
        val row = rule.onNodeWithText("English (QWERTY)").getBoundsInRoot()
        assertTrue(row.bottom <= window.dp - 48.dp, "the first language ends at ${row.bottom}")
    }
}
