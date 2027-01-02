package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.SettingAnchored
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.LearnedWordsScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.screens.StatsScreen
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.DisclosureState
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingFocus
import io.github.namanwtf.kaon.ui.state.SettingTarget
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.LocalSettingFocus
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.Test
import kotlin.test.assertEquals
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
    // the v2 rule: what a screen's coroutines do is queued for the test's own thread. The screens' reads when they open (the
    // typing, privacy, learned-words, own-words and stats screens) run in place ([LocalLoadContext], StatsScreen's countIn), so
    // a screen is complete, its reads done, once the test is idle: nothing comes back later from a worker thread, and nothing is
    // checked before it is there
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

    private val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    @androidx.compose.runtime.Composable
    private fun ScreenOf(
        route: Route,
        model: io.github.namanwtf.kaon.ui.components.PrefsModel,
        disclosure: DisclosureState = DisclosureState.allOpen(), // every collapsible group open, so that every row is there to be found
        focus: SettingFocus = SettingFocus(),
    ) {
        CompositionLocalProvider(
            LocalDisclosure provides disclosure,
            LocalSettingFocus provides focus,
            io.github.namanwtf.kaon.ui.state.LocalLoadContext provides kotlin.coroutines.EmptyCoroutineContext,
        ) {
            when (route) {
                Route.HOME -> HomeScreen(model, ImeStatus(enabled = true, selected = true), VoiceAddonState.NOT_INSTALLED, voiceInstallable = true, versionName = "1") {}
                Route.TYPING -> TypingScreen(model) {}
                Route.GESTURES -> GesturesScreen(model) {}
                Route.APPEARANCE -> AppearanceScreen(model) {}
                // the gallery, key shapes and photo moved from Appearance to their own page (changed on purpose, 0.1.9 review)
                Route.THEMES -> io.github.namanwtf.kaon.ui.screens.ThemesScreen(model) {}
                Route.LANGUAGES -> LanguagesScreen(model) {}
                Route.PRIVACY -> PrivacyScreen(model, NoLearnedData, onOpenBackground = {}) {}
                // the screen the app shows (voice typing built in), with an add-on installed and the model missing, so that the
                // add-on's "Use Kaon Voice for now" row is there too (changed on purpose: it used to render the 0.1.6 add-on screen)
                Route.VOICE -> VoiceScreen(
                    model, VoiceAddonState.READY, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {},
                    builtIn = io.github.namanwtf.kaon.ui.state.BuiltInVoice(io.github.namanwtf.kaon.ui.state.NoSpeechModel, micGranted = true, onAllowMic = {}, onUninstallAddon = {}),
                )
                Route.STATS -> StatsScreen(TypingStats.UNATTACHED, NoLearnedData, countIn = kotlin.coroutines.EmptyCoroutineContext) {}
                Route.LEARNED_WORDS -> LearnedWordsScreen(NoLearnedData) {}
                Route.OWN_WORDS -> io.github.namanwtf.kaon.ui.screens.OwnWordsScreen(model, NoLearnedData) {}
                Route.UPDATES -> UpdatesScreen(NoUpdates, "1", {}, {})
                Route.ABOUT -> AboutScreen("1", {}, {}, {}) {}
                Route.TRANSLATION -> io.github.namanwtf.kaon.ui.screens.TranslationScreen(model, io.github.namanwtf.kaon.ui.state.NoTranslation) {}
                Route.CUSTOM_LAYOUTS -> io.github.namanwtf.kaon.ui.screens.CustomLayoutsScreen(model) {}
                Route.WRITING_HELP -> io.github.namanwtf.kaon.ui.screens.WritingHelpScreen(model, io.github.namanwtf.kaon.ui.state.NoWritingHelp) {}
                Route.STICKERS -> io.github.namanwtf.kaon.ui.screens.StickersScreen(model, io.github.namanwtf.kaon.ui.state.NoStickers) {}
                else -> error("$route holds no preference controls: add it to ScreenOf in PrefControlsRenderTest")
            }
        }
    }

    /** The screens that hold controls: every route that has a setting or button in the registry (layout names are not settings of their own). */
    private val controlRoutes: List<Route> = Route.entries.filter { r ->
        r != Route.LANGUAGES && SettingsRegistry.entries.any { it.route == r && it.kind != SettingEntry.Kind.PAGE }
    }

    /**
     * The other direction: every switch and slider a screen really shows is in the registry, so that a setting added to a
     * screen without a registry line (and so missing from search) fails here. Layout names are not settings of their own.
     */
    @Test
    fun everySwitchAndSliderOnAScreenIsInTheRegistry() {
        var current by mutableStateOf<Route?>(null)
        // each screen in a composition of its own (nothing of the screen before, its state or its loads, is carried over)
        rule.setContent { KaonTheme(theme) { current?.let { r -> key(r) { ScreenOf(r, rememberPrefsModel(prefs)) } } } }
        val unregistered = ArrayList<String>()
        assertTrue(controlRoutes.size >= 7, "the routes with controls were not found: $controlRoutes")
        for (route in controlRoutes) {
            // the settings first, with no screen on: the screen is then drawn once, from them, instead of the screen before
            // changing under the new settings while it is being replaced
            current = null
            rule.waitForIdle()
            prefs.resetAll()
            // switch on every switch that reveals more rows, so that all rows are shown
            for (e in SettingsRegistry.entries) if (e.route == route) prefs.revealFor(e)
            rule.waitForIdle()
            current = route
            rule.waitForIdle()
            val known = SettingsRegistry.entries.filter { it.route == route }.mapNotNull { e -> e.anchorRes?.let { context.getString(it) } }.toSet()
            val switches = rule.onAllNodes(androidx.compose.ui.test.isToggleable()).fetchSemanticsNodes()
                .mapNotNull { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text }
            val sliders = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes()
                .mapNotNull { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull() }
            for (name in switches + sliders) if (name !in known) unregistered += "$route: '$name'"
            assertTrue(switches.size + sliders.size > 0 || route == Route.ABOUT || route == Route.PRIVACY || route == Route.CUSTOM_LAYOUTS, "$route: found no switch or slider, so the check proves nothing")
        }
        assertTrue(unregistered.isEmpty(), "rows on a screen with no line in SettingsRegistry (they cannot be found by search): $unregistered")
    }

    @Test
    fun outsideTestsTheScreensReadOffTheMainThread() {
        var seen: kotlin.coroutines.CoroutineContext? = null
        rule.setContent { seen = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current }
        rule.waitForIdle()
        assertEquals(kotlinx.coroutines.Dispatchers.IO, seen)
    }

    @Test
    fun everyKeyHasAControlOnItsScreen() {
        var current by mutableStateOf(PREF_CONTROLS.first())
        rule.setContent {
            KaonTheme(theme) { ScreenOf(current.route, rememberPrefsModel(prefs)) }
        }
        val missing = ArrayList<String>()
        for (c in offeredControls(context)) {
            prefs.resetAll()
            c.setUp(prefs)
            current = c
            rule.waitForIdle()
            val label = context.getString(c.label)
            if (rule.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty()) missing += "${c.key}: '$label' on ${c.route}"
        }
        assertTrue(missing.isEmpty(), "controls missing: $missing")
    }

    @Test
    fun theControlOfTheThemeAndOfTheSideIsStillCheckedItselfAndNotOnlyItsHeading() {
        // what the table always checked: the choice "Dark" and the choice "Right", not the heading above them
        assertEquals(io.github.namanwtf.kaon.R.string.ui_theme_dark, PREF_CONTROLS.single { it.key == KaonPrefs.Keys.THEME_MODE }.label)
        assertEquals(io.github.namanwtf.kaon.R.string.ui_side_right, PREF_CONTROLS.single { it.key == KaonPrefs.Keys.ONE_HANDED_SIDE }.label)
    }

    /** Every text the registry says search scrolls to is really on its screen, for settings, buttons and the headings of sections. */
    @Test
    fun everyAnchorTextOfTheRegistryIsOnItsScreen() {
        var current by mutableStateOf(SettingsRegistry.entries.first { it.kind != SettingEntry.Kind.PAGE })
        rule.setContent { KaonTheme(theme) { ScreenOf(current.route, rememberPrefsModel(prefs)) } }
        val missing = ArrayList<String>()
        for (e in SettingsRegistry.entries) {
            val res = e.anchorRes ?: continue
            if (!offeredByThisBuild(e, context)) continue
            if (e.route == Route.LANGUAGES && e.kind == SettingEntry.Kind.SETTING && e.id != "languages.in_use") continue
            prefs.resetAll()
            prefs.revealFor(e)
            current = e
            rule.waitForIdle()
            val text = context.getString(res)
            if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()) missing += "${e.id}: '$text' on ${e.route}"
        }
        assertTrue(missing.isEmpty(), "the jump to these rows would find nothing: $missing")
    }

    /** "Work before first unlock after a restart": on at first on the Privacy screen, and a click stores it. */
    @Test
    fun theBeforeUnlockSwitchIsOnAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.PRIVACY, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_before_unlock)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.workBeforeUnlock, "the click is stored")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.workBeforeUnlock)
        // the help under it says what is kept before the unlock
        rule.onAllNodesWithText(context.getString(io.github.namanwtf.kaon.R.string.ui_before_unlock_summary), substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "the help text is shown")
        }
    }

    /** "Spell checker: accept my learned words": off at first on the Privacy screen, and a click stores it. */
    @Test
    fun theSpellCheckerLearnedWordsSwitchIsOffAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SPELL_ACCEPT_LEARNED && it.route == Route.PRIVACY })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.PRIVACY, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_spell_accept_learned)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOff().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.spellAcceptLearned, "the click is stored")
        rule.onNode(row).assertIsOn()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.spellAcceptLearned)
        rule.onAllNodesWithText(context.getString(io.github.namanwtf.kaon.R.string.ui_spell_accept_learned_summary), substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty(), "the help text is shown")
        }
    }

    /** "Show numbers on the top row": off at first, a click stores it, and dimmed (not hidden) while the number row is on. */
    @Test
    fun theTopRowNumbersSwitchIsOffAtFirstAndDimmedWhileTheNumberRowIsOn() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_top_row_numbers)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOff().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.topRowNumberHints, "the click is stored")
        rule.onNode(row).assertIsOn()
        // the number row has the digits: there are none in the corners to show, so the switch is dimmed and keeps its value
        prefs.numberRow = true
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.numberRow = false
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
        // the row comes right under the number row
        val numberRow = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_number_row)))
            .fetchSemanticsNode().boundsInRoot
        val topRow = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(topRow.top >= numberRow.bottom - 1f && topRow.top - numberRow.bottom < numberRow.height, "under the number row: $numberRow, $topRow")
    }

    /**
     * "Floating keyboard": off at first, a click stores it, and only then is "Reset position and size" shown; the reset empties
     * the stored place (dimmed while there is nothing to reset). The row comes after one-handed mode.
     */
    @Test
    fun theFloatingKeyboardSwitchIsOffAtFirstAndRevealsItsReset() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.APPEARANCE, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_ap_floating)
        val resetLabel = context.getString(io.github.namanwtf.kaon.R.string.ui_ap_floating_reset)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOff().assertIsEnabled()
        assertTrue(rule.onAllNodesWithText(resetLabel).fetchSemanticsNodes().isEmpty(), "no reset while it is docked")
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.floatingKeyboard, "the click is stored")
        rule.onNode(row).assertIsOn()
        val reset = androidx.compose.ui.test.hasText(resetLabel) and androidx.compose.ui.test.hasClickAction()
        rule.onNode(reset).performScrollTo().assertIsNotEnabled() // never moved: nothing to reset
        prefs.floatingPlace = "portrait=0.0000,0.0000,300.0,90"
        rule.waitForIdle()
        rule.onNode(reset).assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals("", prefs.floatingPlace, "the reset is stored")
        assertEquals(true, prefs.floatingKeyboard, "and the keyboard still floats")
        // after one-handed mode
        val oneHanded = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_ap_one_handed)))
            .fetchSemanticsNode().boundsInRoot
        assertTrue(rule.onNode(row).fetchSemanticsNode().boundsInRoot.top >= oneHanded.bottom - 1f, "under one-handed mode")
    }

    /** A page is a row somewhere: on Home, or a link inside another screen. */
    @Test
    fun everyPageEntryIsARowOnSomeScreen() {
        var current by mutableStateOf(Route.HOME)
        rule.setContent { KaonTheme(theme) { ScreenOf(current, rememberPrefsModel(prefs)) } }
        val found = HashSet<String>()
        for (route in listOf(Route.HOME) + controlRoutes) {
            current = route
            rule.waitForIdle()
            for (e in SettingsRegistry.entries) {
                if (e.kind != SettingEntry.Kind.PAGE) continue
                if (rule.onAllNodesWithText(context.getString(e.title)).fetchSemanticsNodes().isNotEmpty()) found += e.id
            }
        }
        val missing = SettingsRegistry.entries.filter { it.kind == SettingEntry.Kind.PAGE && it.id !in found }.map { it.id }
        assertTrue(missing.isEmpty(), "pages that no screen links to by their title: $missing")
    }

    /** Collapsed groups hide exactly the rows the registry says are in them, and no others. */
    @Test
    fun theGroupOfAnEntryIsTheGroupItsScreenPutsItIn() {
        val closed = DisclosureState(object : DisclosureState.Store {
            override fun read(id: String) = false
            override fun write(id: String, open: Boolean) {}
        })
        var current by mutableStateOf(SettingsRegistry.entries.first { it.kind != SettingEntry.Kind.PAGE })
        rule.setContent { KaonTheme(theme) { ScreenOf(current.route, rememberPrefsModel(prefs), closed) } }
        val wrong = ArrayList<String>()
        for (e in SettingsRegistry.entries) {
            if (e.kind == SettingEntry.Kind.PAGE || e.route == Route.LANGUAGES || !offeredByThisBuild(e, context)) continue
            prefs.resetAll()
            prefs.revealFor(e)
            current = e
            rule.waitForIdle()
            val present = rule.onAllNodesWithText(context.getString(e.anchorRes ?: e.title)).fetchSemanticsNodes().isNotEmpty()
            if (e.group == null && !present) wrong += "${e.id} has no group in the registry but is not shown while every group is folded"
            if (e.group != null && present) wrong += "${e.id} says it is in group '${e.group}' but is shown while that group is folded"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /** The row gets the "show me" behaviour: asked for by its anchor text, it marks itself (and so would scroll and glow). */
    @Test
    fun everyRowReactsToARequestToShowIt() {
        var current by mutableStateOf(SettingsRegistry.entries.first { it.kind != SettingEntry.Kind.PAGE })
        var nonce = 0
        rule.setContent {
            val e = current
            val focus = remember(e) { SettingFocus(SettingTarget(context.getString(e.anchorRes ?: e.title), ++nonce)) }
            KaonTheme(theme) { ScreenOf(e.route, rememberPrefsModel(prefs), focus = focus) }
        }
        val deaf = ArrayList<String>()
        for (e in SettingsRegistry.entries) {
            if (e.kind == SettingEntry.Kind.PAGE || !offeredByThisBuild(e, context)) continue
            if (e.route == Route.LANGUAGES && e.id != "languages.in_use") continue
            prefs.resetAll()
            prefs.revealFor(e)
            current = e
            rule.waitForIdle()
            val marked = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SettingAnchored)).fetchSemanticsNodes().size
            if (marked == 0) deaf += "${e.id} ('${context.getString(e.anchorRes ?: e.title)}' on ${e.route})"
        }
        assertTrue(deaf.isEmpty(), "rows without Modifier.settingAnchor (a search result could not show them): $deaf")
    }

    @Test
    fun theFixApostrophesSwitchIsOnTheTypingScreenOnAndTurnsTheSettingOff() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.FIX_APOSTROPHES && it.route == Route.TYPING })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val title = context.getString(io.github.namanwtf.kaon.R.string.ui_fix_apostrophes)
        val row = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(title, substring = true))
        row.performScrollTo()
        row.assertIsOn()
        row.performClick()
        rule.waitForIdle()
        row.assertIsOff()
        assertEquals(false, KaonPrefs.from(context).fixApostrophes)
    }

    /** "Also for swiped words": right under "Fix missing apostrophes", on at first, and dimmed while that switch or swipe typing is off. */
    @Test
    fun theSwipedWordsApostropheSwitchIsUnderTheFixAndDimmedWithoutItOrSwipeTyping() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE && it.route == Route.TYPING })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_fix_apostrophes_swipe)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.fixApostrophesSwipe, "the click is stored")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.fixApostrophesSwipe)
        // dimmed (and keeps its value) while the fix itself is off, and while swipe typing is off
        prefs.fixApostrophes = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.fixApostrophes = true
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.swipeTyping = true
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
        // right under "Fix missing apostrophes"
        val fix = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_fix_apostrophes), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val swiped = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(swiped.top >= fix.bottom - 1f && swiped.top - fix.bottom < fix.height, "under the fix: $fix, $swiped")
    }

    /** "Better short words": right under "Sharper swipe matching" on the gestures screen, on at first, dimmed while swipe typing is off. */
    @Test
    fun theShortWordsSwitchIsUnderSharperMatchingAndDimmedWithoutSwipeTyping() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_SHORT_WORDS && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_short_words)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeShortWords, "the click is stored")
        assertEquals(true, prefs.swipeSharper, "and only this switch changed")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeShortWords)
        // dimmed (and keeps its value) while swipe typing is off
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.swipeTyping = true
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
        // right under "Sharper swipe matching"
        val sharper = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_sharper), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val short = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(short.top >= sharper.bottom - 1f && short.top - sharper.bottom < sharper.height, "under sharper matching: $sharper, $short")
    }

    /**
     * "Read the words before with Better suggestions": right under "Pick swiped words by the sentence" on the gestures screen, on at
     * first, dimmed while swipe typing or the sentence context is off.
     */
    @Test
    fun theModelContextSwitchIsUnderTheSentenceContextAndDimmedWithoutIt() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_MODEL_CONTEXT && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_model_context)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        val ctx = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_context), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val mine = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(mine.top >= ctx.bottom - 1f && mine.top - ctx.bottom < ctx.height, "under the sentence context: $ctx, $mine")
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeModelContext, "the click is stored")
        assertEquals(true, prefs.swipeContext, "and only this switch changed")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeModelContext)
        // dimmed (and keeps its value) while the sentence context is off, and while swipe typing is off
        prefs.swipeContext = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.swipeContext = true
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.resetAll()
    }

    /**
     * "Sharper word choice" and "Learn where you swipe": right under "Better long words" on the gestures screen, in this order,
     * on at first, each stored on its own, dimmed (keeping their values) while swipe typing is off.
     */
    @Test
    fun theWordChoiceAndSwipeOffsetSwitchesAreUnderLongWordsAndDimmedWithoutSwipeTyping() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_WORD_CHOICE && it.route == Route.GESTURES })
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_LEARN_OFFSET && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val choice = row(io.github.namanwtf.kaon.R.string.ui_swipe_word_choice)
        val learn = row(io.github.namanwtf.kaon.R.string.ui_swipe_learn_offset)
        rule.onNode(choice).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(learn).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(choice).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeWordChoice, "the click is stored")
        assertEquals(true, prefs.swipeLearnOffset, "and only this switch changed")
        assertEquals(true, prefs.swipeLongWords, "and only this switch changed")
        rule.onNode(choice).assertIsOff()
        rule.onNode(learn).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeLearnOffset, "the click is stored")
        assertEquals(false, prefs.swipeWordChoice)
        rule.onNode(choice).performClick()
        rule.onNode(learn).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeWordChoice)
        assertEquals(true, prefs.swipeLearnOffset)
        // dimmed (and keeping their values) while swipe typing is off
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(choice).assertIsNotEnabled().assertIsOn()
        rule.onNode(learn).assertIsNotEnabled().assertIsOn()
        prefs.swipeTyping = true
        rule.waitForIdle()
        // right under "Better long words", in this order
        val long = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_swipe_long_words)).fetchSemanticsNode().boundsInRoot
        val a = rule.onNode(choice).fetchSemanticsNode().boundsInRoot
        val b = rule.onNode(learn).fetchSemanticsNode().boundsInRoot
        assertTrue(a.top >= long.bottom - 1f && a.top - long.bottom < long.height, "under better long words: $long, $a")
        assertTrue(b.top >= a.bottom - 1f && b.top - a.bottom < a.height, "under sharper word choice: $a, $b")
        prefs.resetAll()
    }

    /** "Swipe through every key (Indian scripts)" (after 0.1.39): under "Learn where you swipe", on at first, dimmed without swipe typing. */
    @Test
    fun theSwipeIndicKeysSwitchIsUnderLearnWhereYouSwipeOnAtFirst() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_INDIC_KEYS && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val indic = row(io.github.namanwtf.kaon.R.string.ui_swipe_indic_keys)
        val learn = row(io.github.namanwtf.kaon.R.string.ui_swipe_learn_offset)
        rule.onNode(indic).performScrollTo().assertIsOn().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeIndicKeys, "the click is stored")
        assertEquals(true, prefs.swipeLearnOffset, "and only this switch changed")
        assertEquals(true, prefs.swipeWordChoice, "and only this switch changed")
        rule.onNode(indic).assertIsOff()
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(indic).assertIsNotEnabled().assertIsOff()
        prefs.swipeTyping = true
        rule.waitForIdle()
        // the next switch after "Learn where you swipe", top to bottom
        rule.onNode(learn).performScrollTo()
        rule.waitForIdle()
        val a = rule.onNode(learn).fetchSemanticsNode()
        val b = rule.onNode(indic).fetchSemanticsNode()
        val order = rule.onAllNodes(androidx.compose.ui.test.isToggleable()).fetchSemanticsNodes().sortedBy { it.boundsInRoot.top }.map { it.id }
        assertEquals(order.indexOf(a.id) + 1, order.indexOf(b.id), "under learn where you swipe: ${a.boundsInRoot}, ${b.boundsInRoot}")
        assertTrue(b.boundsInRoot.top >= a.boundsInRoot.bottom - 1f, "under learn where you swipe: ${a.boundsInRoot}, ${b.boundsInRoot}")
        prefs.resetAll()
    }

    /** "Better long words": right under "Better short words" on the gestures screen, on at first, dimmed while swipe typing is off. */
    @Test
    fun theLongWordsSwitchIsUnderShortWordsAndDimmedWithoutSwipeTyping() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_LONG_WORDS && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_long_words)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeLongWords, "the click is stored")
        assertEquals(true, prefs.swipeShortWords, "and only this switch changed")
        assertEquals(true, prefs.swipeSharper, "and only this switch changed")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeLongWords)
        // dimmed (and keeps its value) while swipe typing is off
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.swipeTyping = true
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
        // right under "Better short words"
        val short = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_short_words), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val long = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(long.top >= short.bottom - 1f && long.top - short.bottom < short.height, "under better short words: $short, $long")
    }

    /** "Pick its or it's by the sentence": right under "Also for swiped words", on at first, never dimmed (it is for typed words too). */
    @Test
    fun theItsBySentenceSwitchIsUnderTheSwipedWordsApostrophes() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.ITS_BY_SENTENCE && it.route == Route.TYPING })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_its_by_sentence)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.itsBySentence, "the click is stored")
        assertEquals(true, prefs.fixApostrophes, "and only this switch changed")
        assertEquals(true, prefs.fixApostrophesSwipe, "and only this switch changed")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.itsBySentence)
        // not dimmed by the other switches: it acts on typed words without them
        prefs.fixApostrophes = false
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled().assertIsOn()
        prefs.fixApostrophes = true
        prefs.swipeTyping = true
        rule.waitForIdle()
        // right under "Also for swiped words"
        val swiped = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_fix_apostrophes_swipe), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val its = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(its.top >= swiped.bottom - 1f && its.top - swiped.bottom < swiped.height, "under the swiped words' switch: $swiped, $its")
    }

    /** "More slips caught when typing in a hurry": under "Catch slips", on at first, dimmed while auto-correct or "Use where you tap" is off. */
    @Test
    fun theHurriedCorrectionSwitchIsUnderCatchSlips() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.HURRIED_CORRECTION && it.route == Route.TYPING })
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val hurried = row(io.github.namanwtf.kaon.R.string.ui_hurried_correct)
        val strongRow = row(io.github.namanwtf.kaon.R.string.ui_strong_correct)
        rule.onNode(hurried).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(hurried).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.hurriedCorrection, "the click is stored")
        assertEquals(true, prefs.strongCorrection, "and only this switch changed")
        assertEquals(true, prefs.spatialCorrection, "and only this switch changed")
        assertEquals(true, prefs.autoCorrect, "and only this switch changed")
        rule.onNode(hurried).assertIsOff()
        rule.onNode(hurried).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.hurriedCorrection)
        val above = rule.onNode(strongRow).fetchSemanticsNode().boundsInRoot
        val here = rule.onNode(hurried).fetchSemanticsNode().boundsInRoot
        assertTrue(here.top >= above.bottom - 1f && here.top - above.bottom < above.height, "under the catch-slips switch: $above, $here")
        // dimmed while auto-correct is off: it then does nothing
        prefs.autoCorrect = false
        rule.waitForIdle()
        rule.onNode(hurried).assertIsNotEnabled()
        prefs.autoCorrect = true
        rule.waitForIdle()
        rule.onNode(hurried).assertIsEnabled().assertIsOn()
        // and while "Use where you tap" is off: it works from where the letters were tapped
        prefs.spatialCorrection = false
        rule.waitForIdle()
        rule.onNode(hurried).assertIsNotEnabled()
        assertEquals(true, prefs.hurriedCorrection, "the choice itself is kept")
        prefs.spatialCorrection = true
        rule.waitForIdle()
        rule.onNode(hurried).assertIsEnabled().assertIsOn()
        // "Catch slips" off leaves it as it is: each switch adds its own corrections
        prefs.strongCorrection = false
        rule.waitForIdle()
        rule.onNode(hurried).assertIsEnabled().assertIsOn()
        prefs.strongCorrection = true
    }

    /** "Catch slips when typing quickly": under "Use where you tap", on at first, dimmed while auto-correct or "Use where you tap" is off. */
    @Test
    fun theStrongCorrectionSwitchIsUnderWhereYouTap() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.STRONG_CORRECTION && it.route == Route.TYPING })
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val strong = row(io.github.namanwtf.kaon.R.string.ui_strong_correct)
        val spatialRow = row(io.github.namanwtf.kaon.R.string.ui_spatial_correct)
        rule.onNode(strong).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(strong).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.strongCorrection, "the click is stored")
        assertEquals(true, prefs.spatialCorrection, "and only this switch changed")
        assertEquals(true, prefs.autoCorrect, "and only this switch changed")
        rule.onNode(strong).assertIsOff()
        rule.onNode(strong).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.strongCorrection)
        val above = rule.onNode(spatialRow).fetchSemanticsNode().boundsInRoot
        val here = rule.onNode(strong).fetchSemanticsNode().boundsInRoot
        assertTrue(here.top >= above.bottom - 1f && here.top - above.bottom < above.height, "under the where-you-tap switch: $above, $here")
        // dimmed while auto-correct is off: it then does nothing
        prefs.autoCorrect = false
        rule.waitForIdle()
        rule.onNode(strong).assertIsNotEnabled()
        prefs.autoCorrect = true
        rule.waitForIdle()
        rule.onNode(strong).assertIsEnabled().assertIsOn()
        // and while "Use where you tap" is off: it works from where the letters were tapped
        prefs.spatialCorrection = false
        rule.waitForIdle()
        rule.onNode(strong).assertIsNotEnabled()
        assertEquals(true, prefs.strongCorrection, "the choice itself is kept")
        prefs.spatialCorrection = true
        rule.waitForIdle()
        rule.onNode(strong).assertIsEnabled().assertIsOn()
    }

    /** "Fix it's/its-like pairs by the sentence" and "Light grammar fixes": right under "Pick its or it's", on at first, never dimmed. */
    @Test
    fun thePairsAndGrammarSwitchesAreUnderItsOrIts() {
        for (key in listOf(KaonPrefs.Keys.PAIRS_BY_SENTENCE, KaonPrefs.Keys.LIGHT_GRAMMAR)) {
            assertTrue(PREF_CONTROLS.any { it.key == key && it.route == Route.TYPING }, key)
        }
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val pairs = row(io.github.namanwtf.kaon.R.string.ui_pairs_by_sentence)
        val grammar = row(io.github.namanwtf.kaon.R.string.ui_light_grammar)
        rule.onNode(pairs).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(pairs).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.pairsBySentence, "the click is stored")
        assertEquals(true, prefs.lightGrammar, "and only this switch changed")
        assertEquals(true, prefs.itsBySentence, "and only this switch changed")
        rule.onNode(pairs).assertIsOff()
        rule.onNode(grammar).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(grammar).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.lightGrammar, "the click is stored")
        rule.onNode(grammar).assertIsOff()
        rule.onNode(pairs).performScrollTo().performClick()
        rule.onNode(grammar).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.pairsBySentence)
        assertEquals(true, prefs.lightGrammar)
        // not dimmed by the other switches
        prefs.fixApostrophes = false
        prefs.itsBySentence = false
        rule.waitForIdle()
        rule.onNode(pairs).assertIsEnabled().assertIsOn()
        rule.onNode(grammar).assertIsEnabled().assertIsOn()
        prefs.fixApostrophes = true
        prefs.itsBySentence = true
        rule.waitForIdle()
        // right under "Pick its or it's by the sentence", in this order
        val its = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_its_by_sentence)).performScrollTo().fetchSemanticsNode().boundsInRoot
        val p = rule.onNode(pairs).fetchSemanticsNode().boundsInRoot
        val g = rule.onNode(grammar).performScrollTo().fetchSemanticsNode().boundsInRoot
        val d = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_pairs_de_fr)).fetchSemanticsNode().boundsInRoot
        val p2 = rule.onNode(pairs).fetchSemanticsNode().boundsInRoot
        assertTrue(p.top >= its.bottom - 1f && p.top - its.bottom < its.height, "under its or it's: $its, $p")
        assertTrue(d.top >= p2.bottom - 1f && d.top - p2.bottom < p2.height, "German and French under the pairs: $p2, $d")
        // with "Let the next word fix a swiped pair" (after 0.1.33) between German and French and the grammar
        val w = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_pairs_word_after)).fetchSemanticsNode().boundsInRoot
        assertTrue(w.top >= d.bottom - 1f && w.top - d.bottom < d.height, "the swiped pair under German and French: $d, $w")
        assertTrue(g.top >= w.bottom - 1f && g.top - w.bottom < w.height, "the grammar under the swiped pair: $w, $g")
    }

    /** "Also das/dass, a/à and the like": right under the pairs, on at first, a click stores it, dimmed while the pairs are off. */
    @Test
    fun theGermanAndFrenchPairsSwitchIsOnAtFirstAndDimmedWhileThePairsAreOff() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.PAIRS_DE_FR && it.route == Route.TYPING })
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val deFr = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_pairs_de_fr), substring = true)
        rule.onNode(deFr).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(deFr).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.pairsDeFr, "the click is stored")
        assertEquals(true, prefs.pairsBySentence, "and only this switch changed")
        assertEquals(true, prefs.lightGrammar, "and only this switch changed")
        rule.onNode(deFr).assertIsOff()
        rule.onNode(deFr).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.pairsDeFr)
        // dimmed while the pairs are off (it then does nothing), and keeps its own value
        prefs.pairsBySentence = false
        rule.waitForIdle()
        rule.onNode(deFr).assertIsNotEnabled().assertIsOn()
        prefs.pairsBySentence = true
        rule.waitForIdle()
        rule.onNode(deFr).assertIsEnabled().assertIsOn()
    }

    /** "Translate button" on Settings, Translation: on at first, a click stores it; the languages are listed with their sizes. */
    @Test
    fun theTranslateButtonSwitchIsOnAtFirstAndAClickStoresItAndTheLanguagesShowTheirSizes() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.TRANSLATE_BUTTON && it.route == Route.TRANSLATION })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TRANSLATION, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_translate_button)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.translateButton, "the click is stored")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.translateButton)
        // Hindi first, with what it costs; nothing is downloaded before a tap and a prompt
        val hi = io.github.namanwtf.kaon.translate.ModelCatalog.BUILT_IN.language("hi")!!
        val text = context.getString(
            io.github.namanwtf.kaon.R.string.ui_translate_language_missing, "Hindi",
            io.github.namanwtf.kaon.ui.screens.mb(hi.downloadBytes), io.github.namanwtf.kaon.ui.screens.mb(hi.diskBytes),
        )
        assertTrue(rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty(), "'$text' is shown")
    }

    /** "Stickers tab" on Settings, Stickers: on at first, a click stores it; the pack and the user's own stickers are offered. */
    @Test
    fun theStickersSwitchIsOnAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.STICKERS && it.route == Route.STICKERS })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.STICKERS, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_stickers_switch)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.stickers, "the click is stored")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.stickers)
        rule.onNode(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_stickers_add))).performScrollTo().assertIsEnabled()
    }

    /** "Writing help button" on Settings, Writing help: on at first, a click stores it; the download shows its sizes. */
    @Test
    fun theWritingHelpButtonSwitchIsOnAtFirstAndAClickStoresItAndTheDownloadShowsItsSize() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.WRITING_HELP_BUTTON && it.route == Route.WRITING_HELP })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.WRITING_HELP, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_writing_button)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.writingHelpButton, "the click is stored")
        rule.onNode(row).assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.writingHelpButton)
        // what it costs, before any tap; nothing is downloaded before a tap and a prompt
        val h = io.github.namanwtf.kaon.ui.state.NoWritingHelp
        val text = context.getString(
            io.github.namanwtf.kaon.R.string.ui_writing_missing,
            io.github.namanwtf.kaon.ui.screens.mbText(h.downloadBytes), io.github.namanwtf.kaon.ui.screens.mbText(h.diskBytes),
        )
        assertTrue(rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty(), "'$text' is shown")
    }

    /** Writing help's panel switches (after 0.1.37): on at first, a click stores each, and they rest while the button is off. */
    @Test
    fun theWritingPanelSwitchesAreOnAtFirstAClickStoresThemAndTheyRestWithoutTheButton() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.WRITING_HELP, rememberPrefsModel(prefs)) } }
        val rows = listOf(
            io.github.namanwtf.kaon.R.string.ui_writing_show_changes to KaonPrefs::writingShowChanges,
            io.github.namanwtf.kaon.R.string.ui_writing_try_again to KaonPrefs::writingTryAgain,
            io.github.namanwtf.kaon.R.string.ui_writing_selection_first to KaonPrefs::writingSelectionFirst,
            io.github.namanwtf.kaon.R.string.ui_writing_check_suggestions to KaonPrefs::writingCheckSuggestions,
            io.github.namanwtf.kaon.R.string.ui_writing_before_download to KaonPrefs::writingButtonBeforeDownload,
        )
        for ((label, prop) in rows) {
            val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(label))
            rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
            rule.onNode(row).performClick()
            rule.waitForIdle()
            assertEquals(false, prop.get(prefs), "the click is stored: ${context.getString(label)}")
            rule.onNode(row).performClick()
            rule.waitForIdle()
            assertEquals(true, prop.get(prefs))
        }
        prefs.writingHelpButton = false
        rule.waitForIdle()
        for ((label, prop) in rows) {
            val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(label))
            rule.onNode(row).performScrollTo().assertIsNotEnabled()
            assertEquals(true, prop.get(prefs), "kept as it was")
        }
    }

    /** Telex (after 0.1.33): on the Languages screen only while the Vietnamese layout is in use, off at first; a click stores it. */
    @Test
    fun telexIsShownWithTheVietnameseLayoutOffAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.LANGUAGES, rememberPrefsModel(prefs)) } }
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_vietnamese_telex))
        assertTrue(rule.onAllNodes(row).fetchSemanticsNodes().isEmpty(), "not shown without the Vietnamese layout")
        prefs.enabledLayouts = prefs.enabledLayouts + io.github.namanwtf.kaon.ime.VietnameseTelex.LAYOUT
        rule.waitForIdle()
        rule.onNode(row).performScrollTo().assertIsOff()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.vietnameseTelex, "the click is stored")
    }

    /**
     * The Japanese and Chinese switches (after 0.1.37): on the Languages screen only while such a layout is in use ("Chinese
     * initials and apostrophe" with a Chinese one only), on at first; a click stores it.
     */
    @Test
    fun theJapaneseAndChineseSwitchesAreShownWithTheirLayoutsOnAtFirstAndAClickStoresThem() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.LANGUAGES, rememberPrefsModel(prefs)) } }
        fun row(title: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(title))
        val learn = row(io.github.namanwtf.kaon.R.string.ui_cjk_learn)
        val zh = row(io.github.namanwtf.kaon.R.string.ui_zh_shortcuts)
        assertTrue(rule.onAllNodes(learn).fetchSemanticsNodes().isEmpty(), "not shown without a Japanese or Chinese layout")
        prefs.enabledLayouts = prefs.enabledLayouts + io.github.namanwtf.kaon.ime.cjk.Cjk.JAPANESE_12KEY
        rule.waitForIdle()
        rule.onNode(learn).performScrollTo().assertIsOn()
        assertTrue(rule.onAllNodes(zh).fetchSemanticsNodes().isEmpty(), "the Chinese switch only with a Chinese layout")
        rule.onNode(learn).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.cjkLearn, "the click is stored")
        prefs.enabledLayouts = prefs.enabledLayouts + io.github.namanwtf.kaon.ime.cjk.Cjk.CHINESE_TRADITIONAL
        rule.waitForIdle()
        rule.onNode(zh).performScrollTo().assertIsOn()
        rule.onNode(zh).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.zhShortcuts, "the click is stored")
        prefs.resetAll()
    }

    /**
     * "Type in several languages at once" (after 0.1.36): on the Languages screen only while two languages of the same letters
     * are in use (with one it changes nothing), on at first; a click stores it, and a choice made is kept while it is hidden.
     */
    @Test
    fun theLanguageMixIsShownWithTwoLanguagesOfTheSameLettersOnAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        prefs.enabledLayouts = listOf("en_qwerty")
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.LANGUAGES, rememberPrefsModel(prefs)) } }
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_lang_mix))
        assertTrue(rule.onAllNodes(row).fetchSemanticsNodes().isEmpty(), "not shown with one language")
        prefs.enabledLayouts = listOf("en_qwerty", "ru_jcuken")
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(row).fetchSemanticsNodes().isEmpty(), "not shown with languages of different letters")
        prefs.enabledLayouts = listOf("en_qwerty", "ru_jcuken", "es_qwerty")
        rule.waitForIdle()
        rule.onNode(row).performScrollTo().assertIsOn()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.mixLanguages, "the click is stored")
        prefs.enabledLayouts = listOf("en_qwerty")
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(row).fetchSemanticsNodes().isEmpty(), "hidden again with one language")
        assertEquals(false, prefs.mixLanguages, "the choice is kept while hidden")
    }

    /** The packs' next-word switch (after 0.1.33): on the typing screen right under "from the new language data", on at first. */
    @Test
    fun thePacksNextWordSwitchIsUnderTheNextWordDataSwitchOnAtFirst() {
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val node = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_next_word_pack_languages)).performScrollTo().assertIsOn().assertIsEnabled()
        val b = node.fetchSemanticsNode().boundsInRoot
        val above = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_next_word_data)).fetchSemanticsNode().boundsInRoot
        assertTrue(b.top >= above.bottom - 1f && b.top - above.bottom < above.height, "right under the row before: $above, $b")
        node.performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.nextWordPackLanguages, "the click is stored")
    }

    /** The three switches for while dictating (after 0.1.32): on the voice screen after "Detect the language", on at first. */
    @Test
    fun theWhileDictatingSwitchesAreOnTheVoiceScreenOnAtFirstAndAClickStoresThem() {
        prefs.resetAll()
        val rows = listOf(
            io.github.namanwtf.kaon.R.string.ui_voice_stop_button to KaonPrefs::voiceStopButton,
            io.github.namanwtf.kaon.R.string.ui_voice_keep_screen_on to KaonPrefs::voiceKeepScreenOn,
            io.github.namanwtf.kaon.R.string.ui_voice_keep_interrupted to KaonPrefs::voiceKeepInterrupted,
        )
        for (key in listOf(KaonPrefs.Keys.VOICE_STOP_BUTTON, KaonPrefs.Keys.VOICE_KEEP_SCREEN_ON, KaonPrefs.Keys.VOICE_KEEP_INTERRUPTED)) {
            assertTrue(PREF_CONTROLS.any { it.key == key && it.route == Route.VOICE }, key)
        }
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.VOICE, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        var previous = io.github.namanwtf.kaon.R.string.ui_voice_auto_language
        for ((label, prop) in rows) {
            val node = rule.onNode(row(label)).performScrollTo().assertIsOn().assertIsEnabled()
            val b = node.fetchSemanticsNode().boundsInRoot
            val above = rule.onNode(row(previous)).fetchSemanticsNode().boundsInRoot
            previous = label
            assertTrue(b.top >= above.bottom - 1f && b.top - above.bottom < above.height, "${context.getString(label)} right under the row before: $above, $b")
            node.performClick()
            rule.waitForIdle()
            assertEquals(false, prop.get(prefs), "the click is stored")
            rule.onNode(row(label)).assertIsOff()
            rule.onNode(row(label)).performClick()
            rule.waitForIdle()
            assertEquals(true, prop.get(prefs))
        }
        assertEquals(KaonPrefs.Defaults.VOICE_QUIET_SPEECH, prefs.voiceQuietSpeech, "only these switches changed")
    }

    /** "Use voice packs" (after 0.1.38): on the voice screen with the built-in engine, on at first, and a click stores it. */
    @Test
    fun theVoicePacksSwitchIsOnTheVoiceScreenOnAtFirstAndAClickStoresIt() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.VOICE_PACKS && it.route == Route.VOICE })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.VOICE, rememberPrefsModel(prefs)) } }
        val row = androidx.compose.ui.test.isToggleable() and
            androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_voice_packs), substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.voicePacks, "the click is stored")
        rule.onNode(row).assertIsOff()
        assertEquals(KaonPrefs.Defaults.VOICE_QUIET_SPEECH, prefs.voiceQuietSpeech, "only this switch changed")
    }

    /** "Record my swipes": right under "Better long words", off at first, dimmed while swipe typing is off, with Share and Delete. */
    @Test
    fun theRecordSwipesSwitchIsUnderLongWordsOffAtFirst() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_RECORD && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_record)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOff().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeRecord, "the click is stored")
        assertEquals(true, prefs.swipeLongWords, "and only this switch changed")
        rule.onNode(row).assertIsOn()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeRecord)
        // Share and Delete are there (nothing to share yet)
        rule.onNode(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_record_share))).performScrollTo().assertIsNotEnabled()
        rule.onNode(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_record_delete))).assertExists()
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOff()
        prefs.swipeTyping = true
        rule.waitForIdle()
        // under "Learn where you swipe" up to 0.1.39; after it, under "Elided words in one swipe", which is under
        // "Swipe through every key (Indian scripts)", which is under "Learn where you swipe"
        val elisions = rule.onNode(androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_swipe_elisions), substring = true))
            .fetchSemanticsNode().boundsInRoot
        val rec = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue(rec.top >= elisions.bottom - 1f && rec.top - elisions.bottom < elisions.height, "under elided words in one swipe: $elisions, $rec")
    }

    /** "Elided words in one swipe": right under "Swipe through every key (Indian scripts)", on at first, stored on its own, dimmed without swipe typing. */
    @Test
    fun theElidedWordsSwitchIsUnderSwipeThroughEveryKeyAndDimmedWithoutSwipeTyping() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.SWIPE_ELISIONS && it.route == Route.GESTURES })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.GESTURES, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val elisions = row(io.github.namanwtf.kaon.R.string.ui_swipe_elisions)
        val indic = row(io.github.namanwtf.kaon.R.string.ui_swipe_indic_keys)
        rule.onNode(elisions).performScrollTo().assertIsOn().assertIsEnabled()
        val under = rule.onNode(indic).fetchSemanticsNode().boundsInRoot
        val it = rule.onNode(elisions).fetchSemanticsNode().boundsInRoot
        assertTrue(it.top >= under.bottom - 1f && it.top - under.bottom < under.height, "under swipe through every key: $under, $it")
        rule.onNode(elisions).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.swipeElisions, "the click is stored")
        assertEquals(true, prefs.swipeIndicKeys, "and only this switch changed")
        assertEquals(true, prefs.swipeLearnOffset, "and only this switch changed")
        assertEquals(true, prefs.swipeWordChoice, "and only this switch changed")
        rule.onNode(elisions).assertIsOff()
        rule.onNode(elisions).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.swipeElisions)
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(elisions).assertIsNotEnabled().assertIsOn()
        prefs.resetAll()
    }

    /** "Let the next word fix a swiped pair": right under the pairs switch, on at first, dimmed while it or swipe typing is off. */
    @Test
    fun theNextWordSwitchIsUnderThePairsAndDimmedWithoutThem() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.PAIRS_WORD_AFTER && it.route == Route.TYPING })
        prefs.resetAll()
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.TYPING, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_pairs_word_after)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label, substring = true)
        rule.onNode(row).performScrollTo().assertIsOn().assertIsEnabled()
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.pairsWordAfter, "the click is stored")
        assertEquals(true, prefs.pairsBySentence, "and only this switch changed")
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.pairsWordAfter)
        prefs.pairsBySentence = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled().assertIsOn()
        prefs.pairsBySentence = true
        prefs.swipeTyping = false
        rule.waitForIdle()
        rule.onNode(row).assertIsNotEnabled()
        prefs.swipeTyping = true
        rule.waitForIdle()
        rule.onNode(row).assertIsEnabled()
    }

    /** "Keep a clipboard history" (after 0.1.33): off at first; on, its time shows (an hour), and a click stores either. */
    @Test
    fun theClipboardHistoryIsOffAtFirstAndItsTimeShowsWhenItIsOn() {
        prefs.resetAll()
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.CLIPBOARD_HISTORY && it.route == Route.PRIVACY })
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.PRIVACY, rememberPrefsModel(prefs)) } }
        val label = context.getString(io.github.namanwtf.kaon.R.string.ui_clipboard_history)
        val keep = context.getString(io.github.namanwtf.kaon.R.string.ui_clipboard_history_keep)
        val row = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(label)
        rule.onNode(row).performScrollTo().assertIsOff().assertIsEnabled()
        assertTrue(rule.onAllNodesWithText(keep).fetchSemanticsNodes().isEmpty(), "the time shows only when it is on")
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.clipboardHistory, "the click is stored")
        rule.onNode(row).assertIsOn()
        assertTrue(rule.onAllNodesWithText(keep).fetchSemanticsNodes().isNotEmpty())
        val day = context.getString(io.github.namanwtf.kaon.R.string.ui_clip_keep_1d)
        rule.onNode(androidx.compose.ui.test.hasText(day)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("1d", prefs.clipboardHistoryKeep)
        rule.onNode(row).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.clipboardHistory)
    }

    /** "Show words as I speak": right under "Show words while you speak", as its default says, dimmed while that one is off. */
    @Test
    fun theWordsAsISpeakSwitchIsUnderLiveTextAndFollowsIt() {
        assertTrue(PREF_CONTROLS.any { it.key == KaonPrefs.Keys.VOICE_LIVE_IN_TEXT && it.route == Route.VOICE })
        prefs.resetAll()
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.VOICE, rememberPrefsModel(prefs)) } }
        fun row(id: Int) = androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasText(context.getString(id), substring = true)
        val node = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_voice_live_in_text)).performScrollTo().assertIsEnabled()
        if (KaonPrefs.Defaults.VOICE_LIVE_IN_TEXT) node.assertIsOn() else node.assertIsOff()
        val b = node.fetchSemanticsNode().boundsInRoot
        val above = rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_voice_live)).fetchSemanticsNode().boundsInRoot
        assertTrue(b.top >= above.bottom - 1f && b.top - above.bottom < above.height, "right under live text: $above, $b")
        node.performClick()
        rule.waitForIdle()
        assertEquals(!KaonPrefs.Defaults.VOICE_LIVE_IN_TEXT, prefs.voiceLiveInText, "the click is stored")
        // with live text off there are no words to show: the row is dimmed, its choice kept
        rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_voice_live)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.voiceLiveText)
        rule.onNode(row(io.github.namanwtf.kaon.R.string.ui_voice_live_in_text)).assertIsNotEnabled()
        assertEquals(!KaonPrefs.Defaults.VOICE_LIVE_IN_TEXT, prefs.voiceLiveInText)
    }

    /** "More accurate voice": its row is on the voice screen ("More voice options"), and with no speech model yet it says the model comes first. */
    @Test
    fun theAccurateVoiceIsOfferedUnderTheSpeechModel() {
        rule.setContent { KaonTheme(theme) { ScreenOf(Route.VOICE, rememberPrefsModel(prefs)) } }
        rule.onNode(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_voice_accurate_title))).performScrollTo().assertExists()
        val needs = context.getString(io.github.namanwtf.kaon.R.string.ui_voice_row_accurate_needs, io.github.namanwtf.kaon.dictation.VoiceModels.ACCURATE_MEGABYTES)
        assertTrue(rule.onAllNodesWithText(needs).fetchSemanticsNodes().isNotEmpty(), "the row says the speech model comes first")
        val download = context.getString(io.github.namanwtf.kaon.R.string.ui_voice_accurate_download)
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(download)).fetchSemanticsNodes().isEmpty(), "and offers no download")
    }
}
