package io.github.namanwtf.kaon.dictation

import android.content.Context
import io.github.namanwtf.kaon.BuildConfig
import java.io.File

/**
 * Where voice typing's two model files live on the phone, and whether they are there.
 *
 * They are downloaded once, on the user's tap (the setup screen, or Settings, Voice typing), into the app's private
 * no-backup folder: other apps cannot read it and Android's backup leaves it out. A file only appears under its final name
 * after its SHA-256 matched the pin compiled into the app ([BuildConfig.VOICE_SPEECH_SHA256]); until then it is a `.part`
 * file. Checking readiness is a file lookup, nothing is read or loaded.
 *
 * Nothing here touches the network: the download is the settings side's job (see `updates/SpeechModelController`).
 */
class VoiceModels(val dir: File) {
    constructor(context: Context) : this(folder(context))

    val speech: File get() = File(dir, SPEECH_FILE)
    val vad: File get() = File(dir, VAD_FILE)

    /** The speech model is in place (the voice detector is optional: without it a simpler detector is used). */
    val speechReady: Boolean get() = speech.isFile && speech.length() > 0

    /** Both files are in place. */
    val complete: Boolean get() = speechReady && vad.isFile && vad.length() > 0

    /** Bytes the downloaded files take (final and partial ones). */
    fun bytesOnDisk(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** Deletes the models and any partial download: frees the space. Voice typing then asks to download them again. */
    fun remove(): Boolean {
        var ok = true
        dir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
        return ok
    }

    companion object {
        const val SPEECH_FILE = "ggml-base-q5_1.bin"
        const val VAD_FILE = "ggml-silero-v6.2.0.bin"

        /** The pins compiled into this build, from tools/voice/models.sha256 ("" when a file is not pinned: no download then). */
        val SPEECH_SHA256: String = BuildConfig.VOICE_SPEECH_SHA256
        val VAD_SHA256: String = BuildConfig.VOICE_VAD_SHA256

        /** About what the download costs, for the texts (the speech model is about 57 MB, the voice detector adds under 1 MB). */
        const val APPROX_MEGABYTES = 57

        /** The private folder: no backup, not readable by other apps. */
        fun folder(context: Context): File = File(context.noBackupFilesDir, "voice")
    }
}
