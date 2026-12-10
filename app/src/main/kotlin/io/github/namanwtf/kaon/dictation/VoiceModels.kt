package io.github.namanwtf.kaon.dictation

import android.content.Context
import io.github.namanwtf.kaon.BuildConfig
import java.io.File
import java.io.IOException

/**
 * Where voice typing's two model files live on the phone, and whether they are there.
 *
 * They are downloaded once, on the user's tap (the setup screen, or Settings, Voice typing), into the app's private
 * no-backup folder: other apps cannot read it and Android's backup leaves it out. A file only appears under its final name
 * after its SHA-256 matched the pin compiled into the app ([BuildConfig.VOICE_SPEECH_SHA256]); until then it is a `.part`
 * file. Next to it the downloader writes a pin note (`<name>.sha256`, [NOTE_SUFFIX]) with the pin it was verified against.
 *
 * A file is trusted only when its note equals the pin of this build: a file without a note, or verified for another pin
 * (an older or newer Kaon), counts as missing and is downloaded again. Checking is a file lookup and a 64-byte read, never a
 * hash of the whole file and never a load. The keyboard checks off its main thread ([VoiceReadiness]).
 *
 * Nothing here touches the network: the download is the settings side's job (see `updates/SpeechModelController`).
 */
class VoiceModels(
    val dir: File,
    private val speechPin: String = SPEECH_SHA256,
    private val vadPin: String = VAD_SHA256,
) {
    constructor(context: Context) : this(folder(context))

    val speech: File get() = File(dir, SPEECH_FILE)
    val vad: File get() = File(dir, VAD_FILE)

    /** The speech model is in place and verified for this build (the voice detector is optional: see [vadReady]). */
    val speechReady: Boolean get() = verified(SPEECH_FILE, speechPin)

    /** The voice detector is in place and verified; without it the session uses a simpler energy detector. */
    val vadReady: Boolean get() = verified(VAD_FILE, vadPin)

    /** Both files are in place. */
    val complete: Boolean get() = speechReady && vadReady

    /** Bytes the downloaded files take (final and partial ones, and their notes). */
    fun bytesOnDisk(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** Deletes the models and any partial download: frees the space. Voice typing then asks to download them again. */
    fun remove(): Boolean {
        var ok = true
        dir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
        return ok
    }

    private fun verified(name: String, pin: String): Boolean {
        if (!PIN.matches(pin)) return false
        val file = File(dir, name)
        if (!file.isFile || file.length() == 0L) return false
        val note = File(dir, name + NOTE_SUFFIX)
        return try {
            note.isFile && note.length() <= 256 && note.readText().trim().lowercase() == pin
        } catch (_: IOException) {
            false
        }
    }

    companion object {
        const val SPEECH_FILE = "ggml-base-q5_1.bin"
        const val VAD_FILE = "ggml-silero-v6.2.0.bin"

        /** The pin note's suffix: the same as the downloader's `ModelDownloader.PIN_SUFFIX` (a test compares the two). */
        const val NOTE_SUFFIX = ".sha256"

        /** The pins compiled into this build, from tools/voice/models.sha256 ("" when a file is not pinned: no download then). */
        val SPEECH_SHA256: String = BuildConfig.VOICE_SPEECH_SHA256
        val VAD_SHA256: String = BuildConfig.VOICE_VAD_SHA256

        /** About what the download costs, for the texts (the speech model is about 57 MB, the voice detector adds under 1 MB). */
        const val APPROX_MEGABYTES = 57

        private val PIN = Regex("[0-9a-f]{64}")

        /** The private folder: no backup, not readable by other apps. */
        fun folder(context: Context): File = File(io.github.namanwtf.kaon.directboot.AppStorage.noBackupFilesDir(context), "voice")
    }
}
