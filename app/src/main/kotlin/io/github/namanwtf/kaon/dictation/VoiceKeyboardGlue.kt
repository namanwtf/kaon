package io.github.namanwtf.kaon.dictation

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R

/** The words the strip shows for each problem, and the label of its button (null: no button). */
object DictationTexts {
    @StringRes
    fun problem(problem: DictationProblem): Int = when (problem) {
        DictationProblem.ADDON_MISSING -> R.string.voice_problem_addon_missing
        DictationProblem.ADDON_UNTRUSTED -> R.string.voice_problem_addon_untrusted
        DictationProblem.ADDON_VERSION -> R.string.voice_problem_addon_version
        DictationProblem.MIC_PERMISSION -> R.string.voice_problem_mic_permission
        DictationProblem.NO_MODEL -> R.string.voice_problem_no_model
        DictationProblem.MIC_BLOCKED -> R.string.voice_problem_mic_blocked
        DictationProblem.MIC_UNAVAILABLE -> R.string.voice_problem_mic_unavailable
        DictationProblem.NO_SPEECH -> R.string.voice_problem_no_speech
        DictationProblem.FAILED -> R.string.voice_problem_failed
        DictationProblem.NEED_MIC -> R.string.voice_problem_need_mic
        DictationProblem.NEED_MODEL -> R.string.voice_problem_need_model
        DictationProblem.MODEL_DAMAGED -> R.string.voice_problem_model_damaged
        DictationProblem.ADDON_NO_ANSWER -> R.string.voice_problem_addon_no_answer
        DictationProblem.MIC_SILENCED -> R.string.voice_problem_mic_silenced
        DictationProblem.ENGINE_OFF -> R.string.voice_problem_engine_off
        DictationProblem.NOT_HERE -> R.string.voice_problem_not_here
        DictationProblem.ADDON_FAILED -> R.string.voice_problem_addon_failed
        DictationProblem.ADDON_MIC_SILENCED -> R.string.voice_problem_addon_mic_silenced
        DictationProblem.STILL_FINISHING -> R.string.voice_problem_still_finishing
    }

    @StringRes
    fun action(action: DictationAction): Int? = when (action) {
        DictationAction.GET_ADDON -> R.string.voice_action_get
        DictationAction.OPEN_SETUP -> R.string.voice_action_setup
        DictationAction.KAON_SETUP -> R.string.voice_action_kaon_setup
        DictationAction.NONE -> null
    }
}

/**
 * Kaon's voice setup screen (microphone permission, then the one-time model download), started from the keyboard.
 *
 * By component name, never by naming the activity class: the keyboard's code must not refer to the settings side, which
 * reaches the download code (see docs/UPDATES.md, "What the closure check cannot see", and tools/privacy_check.py). The
 * name is kept in a resource ([R.string.voice_setup_component]), so that the keyboard's sources hold no token of the
 * settings side at all; a unit test pins it to the real class.
 */
object VoiceSetupLauncher {

    /** Why the screen is opened; it shows the step that is missing, whatever this says. */
    const val EXTRA_REASON = "io.github.namanwtf.kaon.voice.REASON"

    fun intent(context: Context, problem: DictationProblem?): Intent =
        Intent().setClassName(context.packageName, context.getString(R.string.voice_setup_component))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_REASON, problem?.name ?: "")

    /** Starts it; false when Android refused (the problem then stays on the strip with its button). */
    fun open(context: Context, problem: DictationProblem?): Boolean = try {
        context.startActivity(intent(context, problem))
        true
    } catch (_: RuntimeException) { // ActivityNotFoundException, SecurityException, a background-start refusal
        false
    }
}

/** The ABIs Kaon ships voice typing's native library for (app/build.gradle.kts, voiceengine/build.gradle.kts). */
val VOICE_ABIS: Set<String> = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

/**
 * Whether voice typing is offered (the mic key, and any other place that offers dictation): the user's switch is on, the field
 * takes dictated text, and the phone can run the built-in engine (one of [VOICE_ABIS]). Nothing has to be set up first: on a
 * fresh install the key is there, and its first tap opens the setup (the microphone, then the one-time download). This is the
 * one rule for every place that offers voice.
 */
fun voiceOffered(switchOn: Boolean, fieldAllowsDictation: Boolean, abis: Array<String> = Build.SUPPORTED_ABIS): Boolean =
    switchOn && fieldAllowsDictation && abis.any { it in VOICE_ABIS }
