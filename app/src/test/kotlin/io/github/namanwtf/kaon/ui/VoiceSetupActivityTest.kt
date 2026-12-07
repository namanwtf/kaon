package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.KaonUiHooks
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertFalse

/**
 * The real setup screen the mic key opens, on the outer screen of the foldable: what someone who still has the 0.1.6 add-on
 * sees first, and a final "no" for the microphone remembered from an earlier visit.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class VoiceSetupActivityTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val original = KaonUiHooks.voiceAddon

    @Before
    fun setUp() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(MicPermissionAsk.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        KaonUiHooks.voiceAddon = original
    }

    private fun addon(state: VoiceAddonState) {
        KaonUiHooks.voiceAddon = { object : VoiceAddonStatus { override fun state() = state } }
    }

    @Test
    fun aUserOfThe016AddonSeesUseTheAppForNowOnTheFirstScreen() {
        addon(VoiceAddonState.READY)
        ActivityScenario.launch(VoiceSetupActivity::class.java).use {
            rule.onNodeWithText("Allow").assertIsDisplayed()
            rule.onNodeWithText("Use the Kaon Voice app for now").assertIsDisplayed()
            // nothing is switched for them: the built-in voice typing stays the choice until they tap it
            assertFalse(KaonPrefs.from(context).voiceUseAddon)
        }
    }

    @Test
    fun aFinalNoRememberedFromAnEarlierVisitOpensOnTheSettingsStep() {
        addon(VoiceAddonState.NOT_INSTALLED)
        MicPermissionAsk.PrefsStore.of(context).blocked = true
        ActivityScenario.launch(VoiceSetupActivity::class.java).use {
            rule.onNodeWithText("Android will not ask again", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Open settings").assertIsDisplayed()
        }
    }

    @Test
    fun aFirstVisitOffersAllow() {
        addon(VoiceAddonState.NOT_INSTALLED)
        ActivityScenario.launch(VoiceSetupActivity::class.java).use {
            rule.onNodeWithText("Allow").assertIsDisplayed()
        }
    }
}
