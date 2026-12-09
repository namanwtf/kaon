package io.github.namanwtf.kaon.ui.state

import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import java.io.InputStream
import java.io.OutputStream

/** Where the Kaon Voice add-on is, from the keyboard's point of view. */
enum class VoiceAddonState {
    /** The add-on app is not on the phone. */
    NOT_INSTALLED,

    /** Installed, but it still needs its one-time setup (microphone permission and/or the speech model). */
    NEEDS_SETUP,

    /** Installed and ready: the mic key on the keyboard works. */
    READY,

    /** An add-on is installed but signed with another key than this keyboard, so the keyboard will not talk to it. */
    UNTRUSTED,
}

/**
 * What the settings screens need to know about the Kaon Voice add-on. The voice integration implements this (it knows
 * the add-on's package names and protocol) and registers it through [KaonUiHooks.voiceAddon]. Reading [state] must be
 * cheap (a package lookup): the screens call it on every resume, never in a loop.
 */
interface VoiceAddonStatus {
    fun state(): VoiceAddonState

    /** Opens the add-on's own setup screen (permission, model), or null when there is none to open. */
    fun onboardingIntent(): Intent? = null

    /**
     * Where the add-on can be downloaded, or null when there is nowhere to get it from in this build. The settings only
     * show the "Download add-on" screen and its "Open the download page instead" link when this is not null (the real implementation returns [VoiceAddon.RELEASES_URL]).
     */
    fun installUrl(): String? = null

    /**
     * Asks the add-on for its own state (microphone permission, speech model), which a package lookup cannot tell, and calls
     * [onChanged] on the main thread if [state] now answers differently. Called when the settings come to the front.
     */
    fun refresh(onChanged: () -> Unit) {}

    /** Frees anything [refresh] holds. Called when the settings close. */
    fun release() {}

    /** Android's page of the installed add-on (where it can be uninstalled), or null when none is installed. */
    fun appInfoIntent(): Intent? = null
}

/**
 * A stand-in for builds and tests without the voice integration: the add-on is never reported as installed and there is
 * no download target, so the settings say that voice typing is not available in this build. The keyboard registers the
 * real one ([io.github.namanwtf.kaon.dictation.KaonVoiceAddonStatus]) by default.
 */
object NotInstalledVoiceAddon : VoiceAddonStatus {
    override fun state(): VoiceAddonState = VoiceAddonState.NOT_INSTALLED
}

/** Where the add-on is downloaded from; for [VoiceAddonStatus.installUrl] implementations. */
object VoiceAddon {
    const val RELEASES_URL = "https://github.com/namanwtf/kaon/releases/latest"
}

/** Outcome of a learned-data action, shown to the user as a short message. */
sealed interface DataActionResult {
    /**
     * Done; [detail] is an optional extra such as "132 words", and [notice] an optional string resource said after it (0: none),
     * such as that the user's own words and shortcuts were left out.
     */
    data class Done(val detail: String? = null, @StringRes val notice: Int = 0) : DataActionResult

    /** This build cannot do it (the prediction engine is not connected). */
    data object NotAvailable : DataActionResult

    /** It did not work; the settings show one plain sentence and never an exception message. */
    data object Failed : DataActionResult

    /** Some learned data cannot be read right now (the Keystore failed): nothing was changed; try again later. */
    data object Unavailable : DataActionResult
}

/**
 * Clear, export and import what the keyboard has learned (words and their frequencies). The prediction integration
 * implements this and registers it through [KaonUiHooks.learnedData]. All calls come on a background thread.
 */
interface LearnedDataActions {
    /** False for the no-op default: the screen then says the feature is not available yet. */
    val isAvailable: Boolean get() = false

    /** Number of learned words, or null if unknown. */
    fun learnedWordCount(): Int? = null

    /** The learned words (sorted), or null if they cannot be listed. May read files: call it on a background thread. */
    fun learnedWords(): List<LearnedWordItem>? = null

    /** Forgets one learned word (and the pairs it is part of). */
    fun forget(item: LearnedWordItem): DataActionResult = DataActionResult.NotAvailable

    fun clear(): DataActionResult = DataActionResult.NotAvailable

    /** Forgets every one of the user's own corrections ("Your corrections"), in every language, and nothing else. */
    fun clearCorrections(): DataActionResult = DataActionResult.NotAvailable

    /** Writes the learned data (a documented plain-text format) to [out]; the caller closes the stream. */
    fun export(out: OutputStream): DataActionResult = DataActionResult.NotAvailable

    /** Merges data written by [export] from [input]; the caller closes the stream. */
    fun import(input: InputStream): DataActionResult = DataActionResult.NotAvailable

    /**
     * The learned email addresses, phone numbers and postal addresses (none where this is not supported), or null if they cannot
     * be read now. Off the main thread.
     */
    fun personalDetails(): List<PersonalItem>? = emptyList()

    /** Forgets one learned email address, phone number or address. */
    fun forgetPersonal(item: PersonalItem): DataActionResult = DataActionResult.NotAvailable

    /** Forgets every learned email address, phone number and address (and nothing else). */
    fun clearPersonal(): DataActionResult = DataActionResult.NotAvailable

    /**
     * The words and text shortcuts the user added themselves ("Your words and shortcuts"), or null if they cannot be read now.
     * Off the main thread. The default (a build without them) has none.
     */
    fun ownWords(): io.github.namanwtf.kaon.shortcuts.OwnWords? = io.github.namanwtf.kaon.shortcuts.OwnWords.EMPTY

    /** Changes them with [change] (given what is kept now) and writes them at once. Off the main thread. */
    fun changeOwnWords(change: (io.github.namanwtf.kaon.shortcuts.OwnWords) -> io.github.namanwtf.kaon.shortcuts.OwnWords): DataActionResult =
        DataActionResult.NotAvailable

    /** Deletes every one of them (and nothing else), also a file of them that cannot be read. */
    fun clearOwnWords(): DataActionResult = DataActionResult.NotAvailable

    /** After [ownWords] gave null: their file is there but can never be read, and only deleting it ([clearOwnWords]) helps. */
    fun ownWordsUnreadable(): Boolean = false
}

/** One learned email address, phone number or postal address, as the user wrote it. */
data class PersonalItem(val kind: io.github.namanwtf.kaon.personal.PersonalKind, val value: String)

/**
 * One entry of the learned-words list: the word as the user spells it and the language code it was learned in, or, when
 * [undoneTo] is set, a correction the user undid (they typed [word], Kaon changed it to [undoneTo], they changed it back), or,
 * when [fixedTo] is set, one of the user's own corrections (they fixed [word] into [fixedTo] by hand, and Kaon now does it).
 */
data class LearnedWordItem(val word: String, val language: String, val undoneTo: String? = null, val fixedTo: String? = null)

object NoLearnedData : LearnedDataActions

/**
 * Plug-in points for the other parts of the keyboard, in the style of the suggestion provider factory: replace the
 * factory before the settings open (for example from an `Application.onCreate`).
 */
object KaonUiHooks {
    @Volatile
    var voiceAddon: (Context) -> VoiceAddonStatus = { io.github.namanwtf.kaon.dictation.KaonVoiceAddonStatus(it) }

    @Volatile
    var learnedData: (Context) -> LearnedDataActions = { io.github.namanwtf.kaon.ime.KaonPrediction.settingsLearnedData(it) }
}
