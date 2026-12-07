package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/**
 * In the settings app itself: Privacy, See what Kaon has learned shows the row "How you type", and it opens Typing, where the
 * switches of how the keyboard learns the way you type and the reset are. Back comes back to the learned list.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LearnedHowYouTypeLinkTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private object Learned : LearnedDataActions {
        override val isAvailable = true
        override fun learnedWordCount(): Int = 1
        override fun learnedWords(): List<LearnedWordItem> = listOf(LearnedWordItem("zorblax", "en"))
    }

    private val noPlatform = object : PlatformActions {
        override fun openImeSettings() {}
        override fun showImePicker() {}
        override fun openUrl(url: String) {}
        override fun startIntent(intent: Intent) {}
    }
    private val noVoice = object : VoiceAddonStatus {
        override fun state() = VoiceAddonState.NOT_INSTALLED
    }

    private fun exists(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theLearnedScreenLinksToTyping() {
        val ui = UiPrefs.from(context).also { it.onboardingDone = true }
        rule.setContent {
            SettingsApp(
                prefs = KaonPrefs.from(context),
                uiPrefs = ui,
                imeStatus = ImeStatus(enabled = true, selected = true),
                voiceState = VoiceAddonState.NOT_INSTALLED,
                voice = noVoice,
                learned = Learned,
                versionName = "test",
                platform = noPlatform,
            )
        }
        rule.onNodeWithText("Privacy").performScrollTo().performClick()
        rule.onNodeWithText("See what Kaon has learned").performScrollTo().performClick()
        rule.waitUntil(5_000) { exists("zorblax") }
        assertTrue(exists("How you type"), "the row is there")
        rule.onNodeWithText("How you type").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Learn how you type").performScrollTo().assertExists()
        rule.onNodeWithText("Learn names and places").performScrollTo().assertExists()
        rule.onNodeWithText("Reset how you type").performScrollTo().assertExists()
        assertTrue(!exists("zorblax"), "Typing is on screen, not the list")
        // back: the learned list again
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(5_000) { exists("zorblax") }
    }
}
