package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.keyboard.KeyType
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first tap on a fresh install, through the real path: the "Microphone key" setting on (its default), no speech model,
 * no add-on chosen. The key is on the keyboard, and tapping it (a real touch on the real input method) opens the voice setup
 * screen from the keyboard's own context: the microphone step, or the download step when the microphone is already allowed.
 * Nothing is recorded and nothing is downloaded.
 */
@RunWith(AndroidJUnit4::class)
class VoiceMicKeyTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { voiceKey = true }

    @Test
    fun aFreshInstallHasTheMicKeyAndItsFirstTapOpensTheSetup() {
        assumeFalse("this test needs a phone without the speech model", VoiceModels(context).speechReady)
        val robot = openEditor()
        val mic = robot.layout().keys.indexOfFirst { it.type == KeyType.MIC }
        assertTrue("the layout the keyboard shows has a microphone key", mic >= 0)
        // the key the robot computed is the key the keyboard reports to accessibility
        val node = robot.accessibilityBounds(context.getString(io.github.namanwtf.kaon.R.string.key_mic))
        assertNotNull("the keyboard shows a microphone key (accessibility node 'Dictate')", node)
        val centre = robot.center(mic)
        assertTrue("the mic key is where the robot expects it: $centre vs $node", node!!.contains(centre.x.toInt(), centre.y.toInt()))

        robot.tapIndex(mic)
        val device = UiDevice.getInstance(instrumentation)
        val micStep = context.getString(io.github.namanwtf.kaon.R.string.ui_vsetup_mic_title)
        val modelStep = context.getString(io.github.namanwtf.kaon.R.string.ui_vsetup_model_title)
        // "Voice packs" on (the default): the layout's language has a pack, offered in place of the speech model
        val packsStep = context.getString(io.github.namanwtf.kaon.R.string.ui_vsetup_packs_title)
        val q = { s: String -> java.util.regex.Pattern.quote(s) }
        val shown = device.wait(
            Until.findObject(By.text(java.util.regex.Pattern.compile("${q(micStep)}|${q(modelStep)}|${q(packsStep)}"))),
            Waits.SLOW_TIMEOUT_MS,
        )
        assertNotNull("the setup screen opened on the first tap (title '$micStep' or '$modelStep')", shown)
        val title = shown!!.text // read before Back: the node is gone (stale) once the screen closes
        device.pressBack()
        device.wait(Until.gone(By.text(title)), Waits.DEFAULT_TIMEOUT_MS)
        assertTrue("nothing was downloaded", VoiceModels(context).bytesOnDisk() == 0L)
        assertTrue("no voice pack was added", io.github.namanwtf.kaon.dictation.SpeechPacks(context).onPhone().isEmpty())
    }
}
