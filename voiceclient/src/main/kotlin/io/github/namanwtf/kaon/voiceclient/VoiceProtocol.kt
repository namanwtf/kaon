package io.github.namanwtf.kaon.voiceclient

import android.os.Bundle

/**
 * Wire protocol between the keyboard ([VoiceClient]) and the Kaon Voice add-on (its `VoiceService`).
 *
 * Transport: a bound service exposing a [android.os.Messenger]. Every message carries its payload in a
 * [Bundle] of plain types, so the two apps need no shared classes at run time. The service accepts messages
 * only from an app signed with the add-on's own certificate (see docs/VOICE.md).
 *
 * Conversation (client -> service, then service -> client):
 * ```
 * MSG_START (replyTo = client messenger, options)
 *   EVT_READY            microphone is recording (the model may still be loading; audio is buffered)
 *   EVT_SPEECH_START     first speech detected
 *   EVT_PARTIAL*         running transcript of the utterance so far (replaces the previous partial)
 *   EVT_FINAL            cleaned transcript of one utterance
 *   EVT_ERROR*           optional, [VoiceError]
 *   EVT_ENDED            always the last event of a dictation; the service has freed the model
 * MSG_STOP    "I am done talking": finish the current utterance now (a final follows)
 * MSG_CANCEL  discard everything; only EVT_ENDED follows
 * ```
 */
object VoiceProtocol {
    const val VERSION = 1

    const val ADDON_PACKAGE = "io.github.namanwtf.kaon.voice"
    /** Debug builds of the add-on carry this suffix, like the debug keyboard. */
    const val ADDON_DEBUG_PACKAGE = "$ADDON_PACKAGE.debug"

    /** The keyboard: the only app the add-on serves (besides being signed with the same key). */
    const val KEYBOARD_PACKAGE = "io.github.namanwtf.kaon"
    const val KEYBOARD_DEBUG_PACKAGE = "$KEYBOARD_PACKAGE.debug"

    const val SERVICE_CLASS = "io.github.namanwtf.kaon.voice.service.VoiceService"
    const val ONBOARDING_CLASS = "io.github.namanwtf.kaon.voice.ui.OnboardingActivity"

    // client -> service
    const val MSG_START = 1
    const val MSG_STOP = 2
    const val MSG_CANCEL = 3
    const val MSG_QUERY_STATUS = 4

    // service -> client
    const val EVT_READY = 101
    const val EVT_SPEECH_START = 102
    const val EVT_PARTIAL = 103
    const val EVT_FINAL = 104
    const val EVT_ERROR = 105
    const val EVT_ENDED = 106
    const val EVT_STATUS = 107
    const val EVT_LEVEL = 108

    // Bundle keys
    const val KEY_VERSION = "v"
    const val KEY_LANGUAGE = "language"
    const val KEY_PARTIALS = "partials"
    const val KEY_CONTINUOUS = "continuous"
    const val KEY_MAX_SECONDS = "maxSeconds"
    const val KEY_THREADS = "threads"
    const val KEY_PROMPT = "prompt"
    /** Since 0.1.8, optional: an add-on that does not know it ignores it, and a missing value means true. */
    const val KEY_QUIET_SPEECH = "quietSpeech"
    /**
     * Optional (voice typing on the Hinglish layout): the language the clean-up treats the text as. An add-on that does not
     * know it ignores it, so the keyboard sends it only to an add-on whose service declares [META_TEXT_LANGUAGE].
     */
    const val KEY_TEXT_LANGUAGE = "textLanguage"

    /**
     * A `<meta-data>` of the add-on's service, `true` when it reads [KEY_TEXT_LANGUAGE]. Read by the keyboard from the
     * package manager before a dictation (no round trip to the add-on); the add-on of 0.1.13 and older does not have it.
     */
    const val META_TEXT_LANGUAGE = "io.github.namanwtf.kaon.voice.TEXT_LANGUAGE"
    const val KEY_TEXT = "text"
    const val KEY_DETECTED_LANGUAGE = "detectedLanguage"
    const val KEY_UTTERANCE = "utterance"
    const val KEY_ERROR = "error"
    const val KEY_MESSAGE = "message"
    const val KEY_REASON = "reason"
    const val KEY_LEVEL = "level"
    const val KEY_MODEL_READY = "modelReady"
    const val KEY_MODEL_NAME = "modelName"
    const val KEY_MIC_GRANTED = "micGranted"

    /** Language hint meaning "let the model detect it". */
    const val LANGUAGE_AUTO = "auto"
}

/** Options for one dictation. Defaults suit a keyboard mic button. */
data class DictationOptions(
    /** ISO 639-1 code such as "en" or "hi", or "auto" (default) to let the model detect the language. */
    val language: String = VoiceProtocol.LANGUAGE_AUTO,
    /** Deliver running partial transcripts (costs extra CPU while speaking). */
    val partials: Boolean = true,
    /** Keep listening for the next utterance after a final; the session ends on stop/cancel or a long silence. */
    val continuous: Boolean = false,
    /** Hard cap on the whole dictation in seconds (the add-on clamps it to 5..300). */
    val maxSeconds: Int = 60,
    /** CPU threads for the model, 0 = let the add-on choose from the device. */
    val threads: Int = 0,
    /** Optional text that biases style/vocabulary (for example names). Keep it short. */
    val prompt: String? = null,
    /**
     * "Hear quieter speech": lift quiet speech (a phone that is not close to the mouth) before it is detected and recognised.
     * On unless the user switched it off in Settings, Voice typing.
     */
    val quietSpeech: Boolean = true,
    /**
     * The language the clean-up treats the text as when it is not [language] ("hinglish" while the model is asked for "en" with
     * a Hinglish [prompt]); null: the language the model reports.
     */
    val textLanguage: String? = null,
    /**
     * "Show words as I speak" (after 0.1.36): with [partials], the running text comes from new speech (about every second of
     * it, never during silence) and hears only the current stretch of the utterance; see the voice engine's SessionConfig.live.
     * Only the engine built into the keyboard reads it: it is never put into the add-on's [toBundle], which stays 0.1.36's.
     */
    val live: Boolean = false,
    /**
     * The keyboard layout's locale ("zh-TW", "sr-Latn-RS"; after 0.1.38). Only the engine built into the keyboard reads it, to
     * pick a voice pack's script, and with "Detect the language" on a phone that has only voice packs, the pack of the layout's
     * language (docs/VOICE.md, "Voice packs"); never in [toBundle].
     */
    val locale: String? = null,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putInt(VoiceProtocol.KEY_VERSION, VoiceProtocol.VERSION)
        putString(VoiceProtocol.KEY_LANGUAGE, language)
        putBoolean(VoiceProtocol.KEY_PARTIALS, partials)
        putBoolean(VoiceProtocol.KEY_CONTINUOUS, continuous)
        putInt(VoiceProtocol.KEY_MAX_SECONDS, maxSeconds)
        putInt(VoiceProtocol.KEY_THREADS, threads)
        if (prompt != null) putString(VoiceProtocol.KEY_PROMPT, prompt)
        putBoolean(VoiceProtocol.KEY_QUIET_SPEECH, quietSpeech)
        if (textLanguage != null) putString(VoiceProtocol.KEY_TEXT_LANGUAGE, textLanguage)
    }

    companion object {
        fun fromBundle(b: Bundle?): DictationOptions {
            if (b == null) return DictationOptions()
            val d = DictationOptions()
            return DictationOptions(
                language = b.getString(VoiceProtocol.KEY_LANGUAGE) ?: d.language,
                partials = b.getBoolean(VoiceProtocol.KEY_PARTIALS, d.partials),
                continuous = b.getBoolean(VoiceProtocol.KEY_CONTINUOUS, d.continuous),
                maxSeconds = b.getInt(VoiceProtocol.KEY_MAX_SECONDS, d.maxSeconds),
                threads = b.getInt(VoiceProtocol.KEY_THREADS, d.threads),
                prompt = b.getString(VoiceProtocol.KEY_PROMPT),
                quietSpeech = b.getBoolean(VoiceProtocol.KEY_QUIET_SPEECH, d.quietSpeech),
                textLanguage = b.getString(VoiceProtocol.KEY_TEXT_LANGUAGE),
            )
        }
    }
}

/** Why a dictation failed. [code] is the stable wire value. */
enum class VoiceError(val code: Int) {
    /** The add-on is not installed (client side). */
    ADDON_MISSING(1),
    /** The installed add-on is signed with a different certificate than this keyboard (client side). */
    ADDON_UNTRUSTED(2),
    /** The system refused to bind the add-on service (client side). */
    BIND_FAILED(3),
    /** The add-on process died during the dictation (client side). */
    SERVICE_DIED(4),
    /** The add-on does not trust the caller (service side). */
    CALLER_REJECTED(10),
    /** RECORD_AUDIO has not been granted to the add-on: open its onboarding screen. */
    MIC_PERMISSION(11),
    /** No speech model is installed in the add-on. */
    NO_MODEL(12),
    /** Another dictation is already running. */
    BUSY(13),
    /** The microphone could not be opened. */
    MIC_FAILED(14),
    /** The system delivered only silence (microphone blocked for background use). */
    MIC_SILENCED(15),
    /** The speech model failed to load. */
    MODEL_FAILED(16),
    /** The add-on speaks a different protocol version. */
    VERSION_MISMATCH(17),
    INTERNAL(99);

    companion object {
        fun fromCode(code: Int): VoiceError = entries.firstOrNull { it.code == code } ?: INTERNAL
    }
}

/** Why a dictation ended. */
enum class EndReason(val code: Int) {
    /** Finished normally (end of speech detected, or stop requested, and the final was delivered). */
    DONE(0),
    CANCELLED(1),
    /** Nothing was said before the timeout. */
    NO_SPEECH(2),
    /** The hard time cap was reached. */
    MAX_DURATION(3),
    ERROR(4),
    /** The client went away. */
    CLIENT_GONE(5);

    companion object {
        fun fromCode(code: Int): EndReason = entries.firstOrNull { it.code == code } ?: ERROR
    }
}

/** What the add-on reports about itself (see [VoiceClient.queryStatus]). */
data class AddonStatus(val modelReady: Boolean, val modelName: String?, val micGranted: Boolean)
