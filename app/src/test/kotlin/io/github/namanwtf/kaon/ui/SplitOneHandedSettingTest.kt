package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.BigScreenWidth
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * On a screen where "Always on big screens" splits the keyboard, one-handed mode and the big-screen width are set aside: the
 * switch, the side picker and the width are greyed out, do nothing, and say why. Under Automatic they stay usable on a screen
 * that splits, and say that choosing one keeps the keyboard whole. On a phone (or with the split keyboard off) all work as
 * before.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitOneHandedSettingTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
        prefs.oneHanded = true // the side picker is shown
        prefs.oneHandedRight = false
    }

    private fun show() =
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }

    private fun switch() = rule.onNode(isToggleable() and hasText(context.getString(R.string.ui_ap_one_handed))).performScrollTo()
    // "Right" is also a big-screen width; the one-handed side comes first on the screen
    private fun right() = rule.onAllNodes(isSelectable() and hasText(context.getString(R.string.ui_side_right)))[0].performScrollTo()

    /** A choice of "Keyboard width on big screens" (the last of the selectable nodes with that text). */
    private fun width(label: Int) = rule.onAllNodes(isSelectable() and hasText(context.getString(label))).let { all ->
        all[all.fetchSemanticsNodes().size - 1].performScrollTo()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenTheSwitchAndTheSideAreBothSetAsideWhereItReallySplits() {
        prefs.splitKeyboard = SplitMode.BIG_SCREENS.id // splits whatever one-handed mode is
        show()
        switch().assertIsNotEnabled()
        right().assertIsNotEnabled()
        right().performClick()
        assertFalse(prefs.oneHandedRight, "a greyed-out side picker changes nothing")
        rule.onNode(hasText(context.getString(R.string.ui_ap_one_handed_split), substring = true)).performScrollTo().assertExists()
        rule.onNode(hasText(context.getString(R.string.ui_ap_big_width_split))).performScrollTo().assertExists()
        width(R.string.ui_bs_left).assertIsNotEnabled()
        width(R.string.ui_bs_left).performClick()
        assertEquals(BigScreenWidth.COMFORTABLE.id, prefs.bigScreenWidth, "a greyed-out width changes nothing")
    }

    /** "Always on big screens" with nothing chosen: the same, set aside with the reason. */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun alwaysOnBigScreensWithNothingChosenSetsBothAside() {
        prefs.splitKeyboard = SplitMode.BIG_SCREENS.id
        prefs.oneHanded = false
        show()
        switch().assertIsNotEnabled()
        width(R.string.ui_bs_right).assertIsNotEnabled()
    }

    /**
     * Deliberately changed: Automatic now splits the unfolded screen whatever one-handed mode is (it used to stay whole while
     * it was on), so there, as with "Always on big screens", the switch and the side are set aside and say why.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenAutomaticSetsOneHandedModeAsideToo() {
        show()
        switch().assertIsNotEnabled()
        right().assertIsNotEnabled()
        right().performClick()
        assertFalse(prefs.oneHandedRight, "a greyed-out side picker changes nothing")
        rule.onNode(hasText(context.getString(R.string.ui_ap_one_handed_split), substring = true)).performScrollTo().assertExists()
        status(R.string.ui_split_here_split, 840, 700)
    }

    /** Deliberately changed: the same for the width under Automatic. */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenAutomaticSetsTheWidthAside() {
        prefs.oneHanded = false
        show()
        switch().assertIsNotEnabled()
        width(R.string.ui_bs_left).assertIsNotEnabled()
        width(R.string.ui_bs_left).performClick()
        assertEquals(BigScreenWidth.COMFORTABLE.id, prefs.bigScreenWidth, "a greyed-out width changes nothing")
        rule.onNode(hasText(context.getString(R.string.ui_ap_big_width_split))).performScrollTo().assertExists()
    }

    /** With Split keyboard Off, both work on the unfolded screen as in 0.1.8, and the line says why it is whole. */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun offLetsBothWorkOnTheUnfoldedScreen() {
        prefs.splitKeyboard = SplitMode.OFF.id
        show()
        switch().assertIsEnabled()
        right().assertIsEnabled()
        right().performClick()
        assertTrue(prefs.oneHandedRight)
        width(R.string.ui_bs_left).assertIsEnabled()
        rule.onNode(hasText(context.getString(R.string.ui_ap_one_handed_summary), substring = true)).performScrollTo().assertExists()
        status(R.string.ui_split_here_off, 840, 700)
    }

    /** A tablet held upright stays whole under Automatic: both work, and the line says why. */
    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
    fun aTabletHeldUprightKeepsBothAndSaysWhy() {
        show()
        switch().assertIsEnabled()
        width(R.string.ui_bs_left).assertIsEnabled()
        status(R.string.ui_split_here_tablet_upright, 800, 1280)
    }

    /**
     * The settings in a window half as wide as the display (split screen): what is dimmed follows the keyboard, which spans the
     * whole display, not the settings' own window.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun inSplitScreenTheDecisionFollowsTheWholeDisplay() {
        prefs.splitKeyboard = SplitMode.BIG_SCREENS.id
        prefs.oneHanded = false
        rule.setContent {
            val half = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply { screenWidthDp = 420 }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides half) {
                KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} }
            }
        }
        switch().assertIsNotEnabled()
        width(R.string.ui_bs_right).assertIsNotEnabled()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun onAPhoneBothWork() {
        show()
        switch().assertIsEnabled()
        right().assertIsEnabled()
        right().performClick()
        assertTrue(prefs.oneHandedRight)
        status(R.string.ui_split_here_phone, 411, 891)
    }

    /** "On this screen (...): ..." under the Split keyboard choice. */
    private fun status(what: Int, widthDp: Int, heightDp: Int) {
        val line = context.getString(R.string.ui_split_here, context.getString(R.string.ui_split_here_size, widthDp, heightDp), context.getString(what))
        rule.onNode(hasText(line)).performScrollTo().assertExists()
    }
}
