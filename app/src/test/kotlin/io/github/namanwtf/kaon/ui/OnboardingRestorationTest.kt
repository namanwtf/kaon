package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Folding, unfolding or rotating recreates the settings activity: the first-run setup must stay on the step the user was on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class OnboardingRestorationTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(UiPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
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

    @Test
    fun theOnboardingStepSurvivesTheActivityBeingRecreated() {
        val tester = StateRestorationTester(rule)
        tester.setContent {
            SettingsApp(
                prefs = KaonPrefs.from(context),
                uiPrefs = UiPrefs.from(context),
                imeStatus = ImeStatus(enabled = true, selected = true),
                voiceState = VoiceAddonState.NOT_INSTALLED,
                voice = noVoice,
                learned = NoLearnedData,
                versionName = "test",
                platform = noPlatform,
            )
        }
        rule.onNodeWithText("Try it out").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("You can change all of this later in the settings.").assertExists()

        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.onNodeWithText("You can change all of this later in the settings.").assertExists()
    }

    private fun content(status: ImeStatus = ImeStatus(enabled = true, selected = true)) = rule.setContent {
        SettingsApp(
            prefs = KaonPrefs.from(context),
            uiPrefs = UiPrefs.from(context),
            imeStatus = status,
            voiceState = VoiceAddonState.NOT_INSTALLED,
            voice = noVoice,
            learned = NoLearnedData,
            versionName = "test",
            platform = noPlatform,
        )
    }

    @Test
    fun backOnAFinishedStepStaysThereAndNextGoesForwardAgain() {
        content()
        rule.onNodeWithText("Try it out").assertExists()
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Switch to Kaon").assertExists() // not bounced forward by the status that is already complete
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Turn Kaon on").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Switch to Kaon").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Try it out").assertExists()
    }

    @Test
    fun anEarlierStepIsKeptWhenTheActivityIsRecreated() {
        val tester = StateRestorationTester(rule)
        tester.setContent {
            SettingsApp(
                prefs = KaonPrefs.from(context),
                uiPrefs = UiPrefs.from(context),
                imeStatus = ImeStatus(enabled = true, selected = true),
                voiceState = VoiceAddonState.NOT_INSTALLED,
                voice = noVoice,
                learned = NoLearnedData,
                versionName = "test",
                platform = noPlatform,
            )
        }
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Switch to Kaon").assertExists()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.onNodeWithText("Switch to Kaon").assertExists()
    }
}
