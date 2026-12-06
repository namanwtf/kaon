package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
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
import kotlin.test.assertTrue

/** What the settings do with the emoji memory: clearing it asks first, and "Forget everything" includes it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class EmojiSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var prefs: KaonPrefs
    private lateinit var store: EmojiStore
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
        store = EmojiStore.from(context)
        store.addRecent("🍕")
        store.setTone("👋", 2)
    }

    @Test
    fun clearingRecentEmojiAsksFirstAndCancelKeepsEverything() {
        rule.setContent { KaonTheme(dark) { TypingScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Clear recent emoji").performScrollTo().performClick()
        rule.onNodeWithText("Clear recent emoji?").assertExists()
        assertEquals(listOf("🍕"), store.recents(), "nothing is cleared before the answer")
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(listOf("🍕"), store.recents())
        assertEquals(2, store.tone("👋"))
    }

    @Test
    fun confirmingForgetsTheRecentEmojiAndTheTones() {
        rule.setContent { KaonTheme(dark) { TypingScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Clear recent emoji").performScrollTo().performClick()
        rule.onNodeWithText("Clear", substring = false).performClick()
        rule.waitForIdle()
        assertTrue(store.recents().isEmpty())
        assertEquals(-1, store.tone("👋"))
    }

    @Test
    fun forgetEverythingKaonHasLearnedAlsoForgetsTheEmojiAndSaysSo() {
        val actions = object : LearnedDataActions {
            override val isAvailable = true
            override fun clear(): DataActionResult = DataActionResult.Done()
        }
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(prefs), actions, onOpenBackground = {}) {} } }
        rule.onNodeWithText("Forget everything Kaon has learned, including your recent emoji and skin tones.", substring = true).assertExists()
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNodeWithText("recent emoji and chosen skin tones", substring = true).assertExists()
        assertEquals(listOf("🍕"), store.recents(), "the dialog alone clears nothing")
        rule.onNodeWithText("Clear", substring = false).performClick()
        rule.waitUntil(5_000) { store.recents().isEmpty() }
        // the clear came from a background thread: the change notice of the file reaches the other store through the main looper
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.waitForIdle()
        assertEquals(-1, store.tone("👋"))
    }

    @Test
    fun resetAllSettingsStillLeavesTheEmojiAloneAndTheTextSaysSo() {
        prefs.resetAll()
        assertEquals(listOf("🍕"), store.recents())
        assertEquals(2, store.tone("👋"))
        rule.setContent { KaonTheme(dark) { AboutScreen("1.0", {}, {}, {}, {}) } }
        rule.onNodeWithText("Reset all settings").performScrollTo().performClick()
        assertTrue(rule.onAllNodesWithText("recent emoji and chosen skin tones are not touched", substring = true).fetchSemanticsNodes().isNotEmpty())
    }
}
