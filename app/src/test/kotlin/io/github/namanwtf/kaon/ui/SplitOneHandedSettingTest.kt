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
import io.github.namanwtf.kaon.keyboard.KeyboardSplitStatus
import io.github.namanwtf.kaon.keyboard.ScreenShape
import io.github.namanwtf.kaon.keyboard.ScreenShapes
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.keyboard.SplitVerdict
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.After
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
 * switch, the side picker and the width are greyed out, do nothing, and say why. Under Automatic the width is set aside the
 * same way, and one-handed mode stays usable (it applies where the keyboard is whole, on the cover screen) and says so. On a
 * phone (or with the split keyboard off) all work as before. Under the choice, one line says what the keyboard last decided,
 * or, until it has been shown, an estimate for this screen.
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
        // the phone's default density: the density of each test's screen (the default display size)
        ScreenShapes.defaultDensityDpi = context.resources.configuration.densityDpi
        ScreenShapes.physicalDpi = 0f
        KeyboardSplitStatus.last = null // the keyboard has not been shown since the app started
    }

    @After
    fun tearDown() {
        ScreenShapes.defaultDensityDpi = 0
        KeyboardSplitStatus.last = null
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
     * Deliberately changed (review): Automatic splits the unfolded screen whatever one-handed mode is, and one-handed mode
     * stays usable there (it was dimmed), because it is set for the cover screen, where the keyboard is whole; it says so.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenAutomaticKeepsOneHandedModeUsableAndSaysWhereItApplies() {
        show()
        switch().assertIsEnabled()
        right().assertIsEnabled()
        right().performClick()
        assertTrue(prefs.oneHandedRight, "the side can be chosen for the cover screen")
        rule.onNode(hasText(context.getString(R.string.ui_ap_one_handed_auto_split))).performScrollTo().assertExists()
        width(R.string.ui_bs_left).assertIsNotEnabled()
        estimate(R.string.ui_split_here_split, 840, 700)
    }

    /** Deliberately changed: the width is set aside under Automatic where it splits, with the reason. */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenAutomaticSetsTheWidthAside() {
        prefs.oneHanded = false
        show()
        switch().assertIsEnabled()
        width(R.string.ui_bs_left).assertIsNotEnabled()
        width(R.string.ui_bs_left).performClick()
        assertEquals(BigScreenWidth.COMFORTABLE.id, prefs.bigScreenWidth, "a greyed-out width changes nothing")
        rule.onNode(hasText(context.getString(R.string.ui_ap_big_width_split))).performScrollTo().assertExists()
    }

    /**
     * The line says what the keyboard really decided the last time it was shown, for the screen it was on (here the cover
     * screen, while Settings is open on the unfolded one), and follows a new decision at once.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun theLineSaysWhatTheKeyboardLastDecided() {
        KeyboardSplitStatus.last = KeyboardSplitStatus.Decision(SplitMode.AUTO, SplitVerdict.PHONE_SIZED, ScreenShape(411f, 891f))
        show()
        last(R.string.ui_split_here_phone, 411, 891)
        rule.runOnIdle {
            KeyboardSplitStatus.last = KeyboardSplitStatus.Decision(SplitMode.AUTO, SplitVerdict.SPLIT, ScreenShape(690f, 829f, 1.25f))
        }
        val size = context.getString(R.string.ui_split_here_size_scaled, 690, 829, 863, 1036)
        rule.onNode(hasText(context.getString(R.string.ui_split_last, context.getString(R.string.ui_split_here_split), size)))
            .performScrollTo().assertExists()
    }

    /** A decision made under another setting is no answer for this one: the line is an estimate until the keyboard is shown. */
    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun aDecisionUnderAnotherSettingGivesAnEstimate() {
        KeyboardSplitStatus.last = KeyboardSplitStatus.Decision(SplitMode.OFF, SplitVerdict.OFF, null)
        show()
        estimate(R.string.ui_split_here_split, 840, 700)
        prefs.splitKeyboard = SplitMode.OFF.id
        rule.onNode(hasText(context.getString(R.string.ui_split_last_no_size, context.getString(R.string.ui_split_here_off))))
            .performScrollTo().assertExists()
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
        estimate(R.string.ui_split_here_off, 840, 700)
    }

    /** A tablet held upright stays whole under Automatic: both work, and the line says why. */
    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
    fun aTabletHeldUprightKeepsBothAndSaysWhy() {
        show()
        switch().assertIsEnabled()
        width(R.string.ui_bs_left).assertIsEnabled()
        estimate(R.string.ui_split_here_tablet_upright, 800, 1280)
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
        estimate(R.string.ui_split_here_phone, 411, 891)
    }

    /** "Estimate for this screen, ...: <what> (<w> × <h> dp)." under the Split keyboard choice. */
    private fun estimate(what: Int, widthDp: Int, heightDp: Int) {
        val line = context.getString(R.string.ui_split_estimate, context.getString(what), context.getString(R.string.ui_split_here_size, widthDp, heightDp))
        rule.onNode(hasText(line)).performScrollTo().assertExists()
    }

    /** "The keyboard last decided: <what> (<w> × <h> dp)." */
    private fun last(what: Int, widthDp: Int, heightDp: Int) {
        val line = context.getString(R.string.ui_split_last, context.getString(what), context.getString(R.string.ui_split_here_size, widthDp, heightDp))
        rule.onNode(hasText(line)).performScrollTo().assertExists()
    }
}
