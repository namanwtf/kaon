package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Table driven: for every preference key, its screen really shows the control the table names. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PrefControlsRenderTest {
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

    @Test
    fun everyKeyHasAControlOnItsScreen() {
        val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)
        var current by mutableStateOf(PREF_CONTROLS.first())
        rule.setContent {
            KaonTheme(theme) {
                val model = rememberPrefsModel(prefs)
                when (current.route) {
                    Route.TYPING -> TypingScreen(model) {}
                    Route.GESTURES -> GesturesScreen(model) {}
                    Route.APPEARANCE -> AppearanceScreen(model) {}
                    Route.LANGUAGES -> LanguagesScreen(model) {}
                    Route.PRIVACY -> PrivacyScreen(model, NoLearnedData) {}
                    Route.VOICE -> VoiceScreen(model, VoiceAddonState.NOT_INSTALLED, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {})
                    else -> error("${current.route} holds no preference controls")
                }
            }
        }
        val missing = ArrayList<String>()
        for (c in PREF_CONTROLS) {
            prefs.resetAll()
            c.setUp(prefs)
            current = c
            rule.waitForIdle()
            val label = context.getString(c.label)
            if (rule.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty()) missing += "${c.key}: '$label' on ${c.route}"
        }
        assertTrue(missing.isEmpty(), "controls missing: $missing")
    }
}
