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
 * On a screen where the keyboard is split, one-handed mode is set aside: its switch and its side picker are both greyed out
 * and do nothing. On a phone (or with the split keyboard off) both work as before.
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

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h700dp-xhdpi")
    fun onTheUnfoldedScreenTheSwitchAndTheSideAreBothSetAside() {
        show()
        switch().assertIsNotEnabled()
        right().assertIsNotEnabled()
        right().performClick()
        assertFalse(prefs.oneHandedRight, "a greyed-out side picker changes nothing")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun onAPhoneBothWork() {
        show()
        switch().assertIsEnabled()
        right().assertIsEnabled()
        right().performClick()
        assertTrue(prefs.oneHandedRight)
    }
}
