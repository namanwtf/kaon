package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * With one layout the space bar shows no name (as the owner asked), so the "Full name on the space bar" switch would do
 * nothing: it is greyed out and says where the name can be switched on. With the one-layout globe on, or two layouts, it works.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SpaceBarFullNameSettingTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    private fun row() = rule.onNode(isToggleable() and hasText(context.getString(R.string.ui_ap_space_full))).performScrollTo()

    private fun shows(res: Int) = rule.onAllNodesWithText(context.getString(res)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun withOneLayoutTheSwitchIsOffLimitsAndPointsToLanguages() {
        prefs.enabledLayouts = listOf("en_qwerty")
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }
        row().assertIsNotEnabled()
        assertTrue(shows(R.string.ui_ap_space_full_one_layout), "the summary says where the name is switched on")
        assertTrue(context.getString(R.string.ui_ap_space_full_one_layout).contains(context.getString(R.string.ui_lang_one_globe)))
        row().performClick()
        assertFalse(prefs.spaceBarFullName, "a greyed-out switch changes nothing")

        // the one-layout globe on: the name is on the space bar, and the switch works again
        prefs.oneLanguageGlobe = true
        rule.waitForIdle()
        row().assertIsEnabled()
        assertTrue(shows(R.string.ui_ap_space_full_summary))
        row().performClick()
        assertTrue(prefs.spaceBarFullName)
    }

    @Test
    fun withTwoLayoutsTheSwitchWorks() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }
        row().assertIsEnabled()
        assertFalse(shows(R.string.ui_ap_space_full_one_layout))
        // a layout id that no longer exists does not count as a second layout
        prefs.enabledLayouts = listOf("en_qwerty", "xx_missing")
        rule.waitForIdle()
        row().assertIsNotEnabled()
    }
}
