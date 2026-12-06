package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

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
    }

    @Test
    fun nothingVibratesWithHapticsOff() {
        val view = View(context)
        KeyFeedback(context).also { it.haptics = false }.keyDown(view, KeyType.LETTER)
        assertEquals(-1, shadowOf(view).lastHapticFeedbackPerformed())
    }
}
