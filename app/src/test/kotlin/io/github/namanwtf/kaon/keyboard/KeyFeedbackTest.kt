package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import android.os.VibratorManager
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyFeedbackTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theDefaultIsThePlatformsKeyboardTapNotACustomBuzz() {
        val view = View(context)
        KeyFeedback(context).keyDown(view, KeyType.LETTER)
        assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, shadowOf(view).lastHapticFeedbackPerformed())
    }

    @Test
    fun aChosenStrengthPlaysOurOwnVibrationInstead() {
        val view = View(context)
        val feedback = KeyFeedback(context).also { it.strength = 60 }
        feedback.keyDown(view, KeyType.LETTER)
        assertNotEquals(HapticFeedbackConstants.KEYBOARD_TAP, shadowOf(view).lastHapticFeedbackPerformed())
        // and the vibrator really ran, for the length that strength maps to
        val vibrator = shadowOf(context.getSystemService(VibratorManager::class.java).defaultVibrator)
        assertTrue(vibrator.isVibrating, "the vibrator was never started")
        assertEquals(KeyFeedback.durationMs(60).toLong(), vibrator.milliseconds)
    }

    @Test
    fun nothingVibratesWithHapticsOff() {
        val view = View(context)
        KeyFeedback(context).also { it.haptics = false }.keyDown(view, KeyType.LETTER)
        assertEquals(-1, shadowOf(view).lastHapticFeedbackPerformed())
    }
}
