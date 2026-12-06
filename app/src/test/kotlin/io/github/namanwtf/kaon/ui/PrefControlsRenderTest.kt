package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.DisclosureState
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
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

    @androidx.compose.runtime.Composable
    private fun ScreenOf(route: Route, model: io.github.namanwtf.kaon.ui.components.PrefsModel) {
        // every collapsible group open, so that every row is there to be found
        CompositionLocalProvider(LocalDisclosure provides DisclosureState.allOpen()) {
            when (route) {
                Route.TYPING -> TypingScreen(model) {}
                Route.GESTURES -> GesturesScreen(model) {}
                Route.APPEARANCE -> AppearanceScreen(model) {}
                Route.LANGUAGES -> LanguagesScreen(model) {}
                Route.PRIVACY -> PrivacyScreen(model, NoLearnedData) {}
                Route.VOICE -> VoiceScreen(model, VoiceAddonState.NOT_INSTALLED, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {})
                Route.UPDATES -> UpdatesScreen(NoUpdates, "1", {}) {}
                Route.ABOUT -> AboutScreen("1", {}, {}, {}) {}
                else -> error("$route holds no preference controls")
            }
        }
    }

    /**
     * The other direction: every switch and slider a screen really shows is in the registry, so that a setting added to a
     * screen without a registry line (and so missing from search) fails here. Layout names are not settings of their own.
     */
    @Test
    fun everySwitchAndSliderOnAScreenIsInTheRegistry() {
        val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)
        var current by mutableStateOf(Route.TYPING)
        rule.setContent { KaonTheme(theme) { ScreenOf(current, rememberPrefsModel(prefs)) } }
        val unregistered = ArrayList<String>()
        for (route in listOf(Route.TYPING, Route.GESTURES, Route.APPEARANCE, Route.VOICE, Route.PRIVACY, Route.UPDATES, Route.ABOUT)) {
            prefs.resetAll()
            // switch on every switch that reveals more rows, so that all rows are shown
            for (e in SettingsRegistry.entries) if (e.route == route) e.revealedBy?.let { it.prop.set(prefs, true) }
            current = route
            rule.waitForIdle()
            val known = SettingsRegistry.entries.filter { it.route == route }.mapNotNull { e -> e.anchorRes?.let { context.getString(it) } }.toSet()
            val switches = rule.onAllNodes(androidx.compose.ui.test.isToggleable()).fetchSemanticsNodes()
                .mapNotNull { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text }
            val sliders = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes()
                .mapNotNull { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull() }
            for (name in switches + sliders) if (name !in known) unregistered += "$route: '$name'"
            assertTrue(switches.size + sliders.size > 0 || route == Route.ABOUT || route == Route.PRIVACY, "$route: found no switch or slider, so the check proves nothing")
        }
        assertTrue(unregistered.isEmpty(), "rows on a screen with no line in SettingsRegistry (they cannot be found by search): $unregistered")
    }

    @Test
    fun everyKeyHasAControlOnItsScreen() {
        val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)
        var current by mutableStateOf(PREF_CONTROLS.first())
        rule.setContent {
            KaonTheme(theme) { ScreenOf(current.route, rememberPrefsModel(prefs)) }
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
