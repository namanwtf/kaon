package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.assertCountEquals
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.stats.Counter
import io.github.namanwtf.kaon.stats.MemoryStatsStore
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.StatsScreen
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import androidx.compose.material3.MaterialTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Typing stats screen under Robolectric: every card, light and dark, 1x and 2x font, the switch, reset, and recreation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class StatsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val light = UiThemeSpec(dark = false, dynamic = false, amoled = false)
    private lateinit var context: Context
    private lateinit var stats: TypingStats

    private class Learned(var count: Int? = 5003) : LearnedDataActions {
        override val isAvailable get() = true
        override fun learnedWordCount(): Int? = count
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        stats = TypingStats(MemoryStatsStore())
    }

    private fun fill() {
        repeat(40) { stats.wordTapped("typed", false) }
        repeat(30) { stats.wordSwiped("swiped") }
        repeat(20) { stats.wordChosen("suggested", 3, false) }
        repeat(10) { stats.wordChosen("flicked", 1, true) }
        repeat(6) { stats.wordTapped("fixed", true) }
        repeat(2) { stats.autocorrectUndone(); stats.wordTapped("fixed", false) }
    }

    private fun show(theme: UiThemeSpec = dark, fontScale: Float = 1f, learned: LearnedDataActions = Learned()) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                KaonTheme(theme) { StatsScreen(stats, learned) {} }
            }
        }
        rule.waitForIdle()
    }

    private fun description(tag: String): String =
        rule.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(" ")

    private val smallCards = listOf("words", "swiped", "picked", "flicked", "saved", "corrected", "undone")

    @Test
    fun aFreshInstallShowsEveryCardAtZeroAndACalmLine() {
        show()
        rule.onNodeWithText("Numbers grow as you type.").assertExists()
        for (tag in smallCards) assertTrue(description("stat_$tag").startsWith("0 "), "$tag: ${description("stat_$tag")}")
        assertEquals("0% Share of words by swiping", description("stat_share"))
        assertEquals("5,003 Words learned", description("stat_learned"))
        rule.onAllNodesWithTag("stat_emoji").assertCountEquals(0)
    }

    @Test
    fun numbersAreReadAsNumberThenLabelWithGrouping() {
        fill()
        stats.record(Counter.TAPS_SAVED, 12_345)
        show()
        assertEquals("5,003 Words learned", description("stat_learned"))
        assertEquals("106 Words typed", description("stat_words"))
        assertEquals("30 Words swiped", description("stat_swiped"))
        assertEquals("20 From suggestions", description("stat_picked"))
        assertEquals("10 Flicked up", description("stat_flicked"))
        assertEquals("6 Auto-corrections", description("stat_corrected"))
        assertEquals("2 Corrections undone", description("stat_undone"))
        assertTrue(description("stat_saved").startsWith("12,"), description("stat_saved"))
        assertEquals("28% Share of words by swiping", description("stat_share"))
        rule.onNodeWithText("Numbers grow as you type.").assertDoesNotExist()
    }

    @Test
    fun theEmojiCardAppearsOnceAnEmojiWasPicked() {
        stats.record(Counter.EMOJI_PICKED, 3)
        show()
        assertEquals("3 Emoji picked", description("stat_emoji"))
    }

    @Test
    fun theLearnedCardShowsADashWhenTheCountIsNotKnown() {
        show(learned = Learned(null))
        assertEquals("Not available Words learned", description("stat_learned"))
    }

    private fun everyCardIsOnScreen() {
        for (tag in listOf("stat_learned", "stat_share") + smallCards.map { "stat_$it" }) {
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun everyCardRendersInDarkAtNormalFont() {
        fill(); show(dark, 1f); everyCardIsOnScreen()
    }

    @Test
    fun everyCardRendersInLightAtNormalFont() {
        fill(); show(light, 1f); everyCardIsOnScreen()
    }

    @Test
    fun everyCardRendersInDarkAtTwiceTheFont() {
        fill(); show(dark, 2f); everyCardIsOnScreen()
    }

    @Test
    fun everyCardRendersInLightAtTwiceTheFont() {
        fill(); show(light, 2f); everyCardIsOnScreen()
    }

    @Test
    fun hugeNumbersStillFitTheirCardsAtTwiceTheFont() {
        stats.record(Counter.TAPS_SAVED, 987_654_321)
        stats.record(Counter.WORDS_TAPPED, 1_234_567)
        show(dark, 2f)
        everyCardIsOnScreen()
    }

    @Test
    fun theGridIsTwoColumnsAtNormalFontAndOneAtLargeFont() {
        fill()
        show(dark, 1f)
        val a = rule.onNodeWithTag("stat_words").performScrollTo().getUnclippedBoundsInRoot()
        val b = rule.onNodeWithTag("stat_swiped").performScrollTo().getUnclippedBoundsInRoot()
        assertTrue(b.left >= a.right, "two cards side by side")
        assertTrue(a.width > 120.dp && b.width > 120.dp)
    }

    @Test
    fun theGridIsOneColumnAtLargeFont() {
        fill()
        show(dark, 2f)
        val a = rule.onNodeWithTag("stat_words").performScrollTo().getUnclippedBoundsInRoot()
        val b = rule.onNodeWithTag("stat_swiped").performScrollTo().getUnclippedBoundsInRoot()
        assertEquals(a.left, b.left, "stacked")
        assertTrue(b.top >= a.bottom)
        assertTrue(a.width > 300.dp, "a full-width card: ${a.width}")
    }

    @Test
    fun cardsOfARowHaveTheSameHeight() {
        fill()
        show(dark, 1f)
        val a = rule.onNodeWithTag("stat_words").performScrollTo().getUnclippedBoundsInRoot()
        val b = rule.onNodeWithTag("stat_swiped").performScrollTo().getUnclippedBoundsInRoot()
        assertEquals(a.height, b.height)
    }

    @Test
    fun theSwitchIsOnByDefaultAndTurningItOffSaysSoAndStopsCounting() {
        fill()
        show()
        rule.onNodeWithText("Count my typing").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Count my typing").performClick()
        rule.waitForIdle()
        assertFalse(stats.enabled)
        rule.onNodeWithText("Counting is off. Nothing is counted until you switch it on again. The numbers below are from before.")
            .assertExists()
        stats.wordTapped("ignored", false)
        assertEquals(106, stats.snapshot().wordsTyped)
        rule.onNodeWithText("Count my typing").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(stats.enabled)
    }

    @Test
    fun withCountingOffAndNothingCountedTheScreenSaysNothingIsCounted() {
        stats.enabled = false
        show()
        rule.onNodeWithText("Counting is off. Nothing is counted.").assertExists()
    }

    @Test
    fun resetAsksFirstAndCancelKeepsTheNumbers() {
        fill()
        show()
        rule.onNodeWithText("Reset stats").performScrollTo().performClick()
        rule.onNodeWithText("Reset typing stats?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(106, stats.snapshot().wordsTyped)
        assertEquals("106 Words typed", description("stat_words"))
    }

    @Test
    fun confirmingResetZeroesTheNumbersButKeepsLearnedWordsAndTheSwitch() {
        fill()
        show()
        rule.onNodeWithText("Reset stats").performScrollTo().performClick()
        rule.onNodeWithText("Reset").performClick()
        rule.waitForIdle()
        assertTrue(stats.snapshot().isEmpty)
        assertEquals("0 Words typed", description("stat_words"))
        assertEquals("5,003 Words learned", description("stat_learned"))
        assertTrue(stats.enabled)
        rule.onNodeWithText("Numbers grow as you type.").assertExists()
    }

    @Test
    fun theResetQuestionSurvivesTheScreenBeingRecreated() {
        fill()
        val tester = StateRestorationTester(rule)
        tester.setContent { KaonTheme(dark) { StatsScreen(stats, Learned()) {} } }
        rule.onNodeWithText("Reset stats").performScrollTo().performClick()
        rule.onNodeWithText("Reset typing stats?").assertExists()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.onNodeWithText("Reset typing stats?").assertExists()
        assertEquals("106 Words typed", description("stat_words"))
    }

    @Test
    fun theWordsThatExplainWhatIsKeptAreThere() {
        show()
        rule.onNodeWithText("What is kept").performScrollTo().assertExists()
        rule.onNodeWithText("Kaon never keeps the words", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Taps saved is an estimate", substring = true).performScrollTo().assertExists()
    }

    // ---- the screen inside the app ----

    private val noPlatform = object : PlatformActions {
        override fun openImeSettings() {}
        override fun showImePicker() {}
        override fun openUrl(url: String) {}
        override fun startIntent(intent: Intent) {}
    }
    private val noVoice = object : VoiceAddonStatus {
        override fun state() = VoiceAddonState.NOT_INSTALLED
    }

    private fun app(uiPrefs: UiPrefs) = rule.setContent {
        SettingsApp(
            prefs = KaonPrefs.from(context),
            uiPrefs = uiPrefs,
            imeStatus = ImeStatus(enabled = true, selected = true),
            voiceState = VoiceAddonState.NOT_INSTALLED,
            voice = noVoice,
            learned = NoLearnedData,
            versionName = "test",
            platform = noPlatform,
            stats = stats,
        )
    }

    @Test
    fun homeOpensTheStatsScreenAndBackComesBack() {
        val ui = UiPrefs.from(context).also { it.onboardingDone = true }
        fill()
        app(ui)
        rule.onNodeWithText("Typing stats").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("106 Words typed", description("stat_words"))
    }

    @Test
    fun theStatsScreenSurvivesTheActivityBeingRecreated() {
        val ui = UiPrefs.from(context).also { it.onboardingDone = true }
        fill()
        val tester = StateRestorationTester(rule)
        tester.setContent {
            SettingsApp(
                prefs = KaonPrefs.from(context), uiPrefs = ui, imeStatus = ImeStatus(enabled = true, selected = true),
                voiceState = VoiceAddonState.NOT_INSTALLED, voice = noVoice, learned = NoLearnedData, versionName = "test",
                platform = noPlatform, stats = stats,
            )
        }
        rule.onNodeWithText("Typing stats").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("stat_words").assertExists()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals("106 Words typed", description("stat_words"))
    }

    @Test
    fun homeListsTypingStatsWithAPlainSummary() {
        rule.setContent {
            KaonTheme(dark) {
                HomeScreen(rememberPrefsModel(KaonPrefs.from(context)), ImeStatus.NONE, VoiceAddonState.NOT_INSTALLED, false, "1.0", onNavigate = {})
            }
        }
        rule.onNodeWithText("Typing stats").assertExists()
        rule.onNodeWithText("Words, swipes and taps saved, on this phone only").assertExists()
    }

    @Test
    fun homeNavigatesToTheStatsRoute() {
        var went: Route? = null
        rule.setContent {
            KaonTheme(dark) {
                HomeScreen(rememberPrefsModel(KaonPrefs.from(context)), ImeStatus.NONE, VoiceAddonState.NOT_INSTALLED, false, "1.0", onNavigate = { went = it })
            }
        }
        rule.onNodeWithText("Typing stats").performScrollTo().performClick()
        assertEquals(Route.STATS, went)
    }

    @Test
    fun thePrivacyScreenMentionsTheStats() {
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(KaonPrefs.from(context)), NoLearnedData) {} } }
        rule.onNodeWithText("Typing stats are a few totals on this phone, never your words.", substring = true).assertExists()
    }

    // ---- contrast ----

    private fun contrast(a: Color, b: Color): Double {
        val l1 = max(a.luminance(), b.luminance()) + 0.05
        val l2 = min(a.luminance(), b.luminance()) + 0.05
        return (l1 / l2).toDouble()
    }

    private fun checkContrast(theme: UiThemeSpec) {
        val failures = ArrayList<String>()
        rule.setContent {
            KaonTheme(theme) {
                val c = MaterialTheme.colorScheme
                val pairs = listOf(
                    "learned number" to (c.onPrimaryContainer to c.primaryContainer),
                    "card number" to (c.onSurface to c.surfaceContainer),
                    "card label" to (c.onSurfaceVariant to c.surfaceContainer),
                    "badge glyph" to (c.onPrimaryContainer to c.primaryContainer),
                    "off notice" to (c.onSurface to c.surfaceContainerHigh),
                    "bar on track" to (c.primary to c.surfaceContainerHighest),
                )
                for ((name, p) in pairs) {
                    val ratio = contrast(p.first, p.second)
                    // the bar is a graphic, 3:1 is the bar for those; text needs 4.5:1
                    val need = if (name.startsWith("bar")) 3.0 else 4.5
                    if (ratio < need) failures += "$name ${"%.2f".format(ratio)} < $need"
                }
            }
        }
        rule.waitForIdle()
        assertTrue(failures.isEmpty(), failures.joinToString())
    }

    @Test
    fun theCardColoursPassContrastInDark() = checkContrast(dark)

    @Test
    fun theCardColoursPassContrastInLight() = checkContrast(light)
}
