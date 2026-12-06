package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.state.LocalSettingFocus
import io.github.namanwtf.kaon.ui.state.SettingFocus
import io.github.namanwtf.kaon.ui.state.SettingTarget
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
        f.show("Key height")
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
}
