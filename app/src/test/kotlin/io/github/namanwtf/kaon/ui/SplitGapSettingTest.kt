package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.KeyboardSplitStatus
import io.github.namanwtf.kaon.keyboard.ScreenShapes
import io.github.namanwtf.kaon.keyboard.SplitMode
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

/**
 * Appearance > Split keyboard > "Space between the halves": Narrow, Medium (the default) and Wide, stored by id, with a
 * description; dimmed and doing nothing while Split keyboard is Off, when the keyboard is always whole.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
class SplitGapSettingTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
        ScreenShapes.defaultDensityDpi = context.resources.configuration.densityDpi
        KeyboardSplitStatus.last = null
    }

    @After
    fun tearDown() {
        ScreenShapes.defaultDensityDpi = 0
        KeyboardSplitStatus.last = null
    }

    private fun show() =
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }

    private fun choice(label: Int) = rule.onNode(isSelectable() and hasText(context.getString(label))).performScrollTo()

    @Test
    fun mediumIsChosenAndEachChoiceIsStored() {
        show()
        rule.onNode(hasText(context.getString(R.string.ui_ap_split_gap))).performScrollTo().assertExists()
        rule.onNode(hasText(context.getString(R.string.ui_ap_split_gap_summary))).performScrollTo().assertExists()
        choice(R.string.ui_split_gap_medium).assertIsSelected()
        choice(R.string.ui_split_gap_narrow).assertIsEnabled().performClick()
        assertEquals("narrow", prefs.splitGap)
        choice(R.string.ui_split_gap_wide).performClick()
        assertEquals("wide", prefs.splitGap)
        choice(R.string.ui_split_gap_wide).assertIsSelected()
    }

    @Test
    fun alwaysOnBigScreensKeepsItUsable() {
        prefs.splitKeyboard = SplitMode.BIG_SCREENS.id
        show()
        choice(R.string.ui_split_gap_narrow).assertIsEnabled().performClick()
        assertEquals("narrow", prefs.splitGap)
    }

    @Test
    fun offDimsItAndAClickChangesNothing() {
        prefs.splitKeyboard = SplitMode.OFF.id
        show()
        choice(R.string.ui_split_gap_narrow).assertIsNotEnabled()
        choice(R.string.ui_split_gap_narrow).performClick()
        assertEquals("medium", prefs.splitGap)
    }
}
