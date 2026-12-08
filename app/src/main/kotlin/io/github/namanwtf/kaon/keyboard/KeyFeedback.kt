package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Key press haptics and click sounds. Haptics are the system's own keyboard-tap feedback unless the user chose a strength
 * (then the vibrator plays a short buzz of that strength); sounds are off unless switched on. Haptics also follow the system's "touch feedback" switch:
 * with it off nothing vibrates, whatever the strength setting says. Nothing here allocates per key press except what the
 * platform does inside `vibrate`.
 */
class KeyFeedback(context: Context) {
    private val resolver = context.contentResolver

    /** The system touch feedback setting; re-read by [refreshSystemSettings], not on every key press. */
    private var systemHaptics = true

    var haptics = true
    /** 0 = the platform's keyboard-tap haptic (the default: tuned by the maker for the phone's motor); 1..100 = our own buzz. */
    var strength = 0
    var sound = false

    /** 0..100 */
    var volume = 50

    /**
     * Battery Saver as the keyboard sees it ([PowerSaveState]): read when the keyboard is shown, and again on a key press at
     * most once a minute while [watchPowerSave] is on (the lighter keyboard follows Battery Saver). A change is reported to
     * [onPowerSaveChanged] after the key's own feedback. Nothing is read while the keyboard is hidden.
     */
    val powerSave: PowerSaveState = PowerSaveState.of(context)
    var watchPowerSave = false
    var onPowerSaveChanged: (() -> Unit)? = null

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Exception) {
        null
    }
    private val audio = try {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (_: Exception) {
        null
    }

    // One effect per strength, rebuilt only when the strength changes.
    private var effect: VibrationEffect? = null
    private var effectStrength = -1

    /** Re-reads the system's touch feedback switch. Call when settings change or the keyboard is shown. */
    fun refreshSystemSettings() {
        systemHaptics = try {
            Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
        } catch (_: Exception) {
            true
        }
    }

    /** A key went down. */
    fun keyDown(view: View, type: KeyType) {
        // feedback is a nicety: a vibrator or audio service that throws (a vendor ROM, a revoked permission) must not end a key press
        try {
            if (haptics && systemHaptics) vibrate(view)
            if (sound) playClick(type)
        } catch (_: Exception) {
        }
        if (watchPowerSave && powerSave.refreshIfStale()) onPowerSaveChanged?.invoke()
    }

    /** A long press opened a popup (or the language picker). */
    fun longPress(view: View) {
        if (haptics && systemHaptics) {
            try {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * One step of a continuous gesture (the cursor moving over a character): the system's lightest tick. Follows the same
     * switches as key presses: nothing when haptics are off in Kaon or in the system, whatever the strength setting says.
     */
    fun tick(view: View) {
        if (haptics && systemHaptics) {
            try {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } catch (_: Exception) {
            }
        }
    }

    private fun vibrate(view: View) {
        val v = vibrator
        if (strength <= 0 || v == null || !v.hasVibrator()) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        if (effectStrength != strength) {
            effect = VibrationEffect.createOneShot(durationMs(strength).toLong(), amplitude(strength, v.hasAmplitudeControl()))
            effectStrength = strength
        }
        vibrateAsTouch(v, effect!!)
    }

    /** The vibration is declared as touch feedback, so the system treats it like any other (its own touch feedback rules apply). */
    @Suppress("DEPRECATION")
    private fun vibrateAsTouch(v: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    }

    private fun playClick(type: KeyType) {
        val fx = when (type) {
            KeyType.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeyType.DELETE -> AudioManager.FX_KEYPRESS_DELETE
            KeyType.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        audio?.playSoundEffect(fx, volume / 100f)
    }

    companion object {
        /** Vibration length in ms for a strength of 1..100: 8 ms (light) to 22 ms (firm). */
        fun durationMs(strength: Int): Int = 8 + (strength.coerceIn(1, 100) * 14 / 100)

        /** Vibration amplitude 1..255, or the device default when it cannot vary amplitude. */
        fun amplitude(strength: Int, hasAmplitudeControl: Boolean): Int =
            if (hasAmplitudeControl) (strength.coerceIn(1, 100) * 255 / 100).coerceAtLeast(1) else VibrationEffect.DEFAULT_AMPLITUDE
    }
}
