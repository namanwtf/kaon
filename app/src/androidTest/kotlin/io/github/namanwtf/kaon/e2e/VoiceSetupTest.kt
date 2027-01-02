package io.github.namanwtf.kaon.e2e

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.dictation.VoiceSetupLauncher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Voice typing's setup screen, as the keyboard opens it (by component name, the way the mic key does): the microphone step when
 * Kaon may not use the microphone yet, and then the one-time model download offer. The Download button is never tapped: no
 * test downloads the 57 MB model or calls GitHub.
 */
@RunWith(AndroidJUnit4::class)
class VoiceSetupTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = createEmptyComposeRule()

    private fun launch(): ActivityScenario<*> {
        val intent = VoiceSetupLauncher.intent(context, null).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return ActivityScenario.launch<android.app.Activity>(intent)
    }

    private fun waitFor(text: String) {
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theSetupAsksForTheMicrophoneThenOffersTheModelDownloadAndCancelCloses() {
        assertFalse("the test device has no speech model", VoiceModels(context).speechReady)
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            val scenario = launch()
            waitFor(string("ui_vsetup_mic_body"))
            compose.onNodeWithText(string("ui_vsetup_allow")).assertExists()
            compose.onNodeWithText(string("ui_vsetup_not_now")).performClick()
            compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { scenario.state == Lifecycle.State.DESTROYED }
            // allowed here the way the user's Allow would, without the system dialog
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        }
        val scenario = launch()
        // "Voice packs" on (the default) and English has a pack: one download for the languages (the pack where there is one),
        // the speech model alone offered second ("Speech model instead (57 MB)"); with the switch off, the step of 0.1.38
        val packsTitle = string("ui_vsetup_packs_title")
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) {
            listOf(string("ui_vsetup_model_title"), packsTitle).any { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
        }
        val packs = compose.onAllNodesWithText(packsTitle).fetchSemanticsNodes().isNotEmpty()
        assertEquals("the step follows Voice packs", io.github.namanwtf.kaon.settings.KaonPrefs.from(context).voicePacks, packs)
        if (packs) {
            // one sentence and one button for what the languages need (changed on purpose after 0.1.39); the speech model alone
            // stays a quiet second choice
            compose.onNodeWithText("MB of files, added once", substring = true).assertExists()
            compose.onNodeWithText(string("ui_vsetup_download") + " (", substring = true).assertExists()
        } else {
            compose.onNodeWithText(string("ui_vsetup_download")).assertExists()
            compose.onNodeWithText("57 MB", substring = true).assertExists()
        }
        compose.onNodeWithText(string("ui_vsetup_cancel")).performClick()
        compose.waitUntil(Waits.DEFAULT_TIMEOUT_MS) { scenario.state == Lifecycle.State.DESTROYED }
        assertFalse("Cancel downloaded nothing", VoiceModels(context).speechReady)
        assertTrue(VoiceModels(context).bytesOnDisk() == 0L)
        assertTrue("Cancel added no voice pack", io.github.namanwtf.kaon.dictation.SpeechPacks(context).onPhone().isEmpty())
    }

    private fun string(name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        assertTrue("the app has no string resource '$name'", id != 0)
        return context.getString(id)
    }
}
