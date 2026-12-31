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
    private val accuratePin: String = ACCURATE_SHA256,
    private val accurateName: String = ACCURATE_FILE,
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

    /**
     * Where the optional, more accurate speech model lives ("More accurate voice", docs/VOICE.md): a folder of its own inside
     * [dir], so that its download and removal never touch the base model's files, the same pin notes inside it.
     */
    val accurateDir: File get() = File(dir, ACCURATE_FOLDER)

    /** The more accurate model's file (its name from the catalog; "" when this build pins none). */
    val accurate: File? get() = accurateName.takeIf { it.isNotEmpty() }?.let { File(accurateDir, it) }

    /** The more accurate model is in place and verified for this build. */
    val accurateReady: Boolean get() = accurateName.isNotEmpty() && verified(accurateDir, accurateName, accuratePin)

    /** Bytes the more accurate model's folder takes (finished and partial files, and their notes). */
    fun accurateBytesOnDisk(): Long = accurateDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** Deletes the more accurate model and any partial download of it; voice typing goes back to the base model. */
    fun removeAccurate(): Boolean {
        var ok = true
        accurateDir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
        if (accurateDir.isDirectory && !accurateDir.delete()) ok = false
        return ok
    }

    /** The voice packs' folder inside [dir] ([SpeechPacks]): used only next to the base model, removed with it. */
    val packsDir: File get() = File(dir, SpeechPacks.FOLDER)

    /** Bytes the downloaded files take (final and partial ones, and their notes; the more accurate model's and the packs' too). */
    fun bytesOnDisk(): Long = (dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L) + accurateBytesOnDisk() +
        (packsDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)

    /**
     * Deletes the models and any partial download: frees the space. Voice typing then asks to download them again. The more
     * accurate model and the voice packs go with them: they are used only next to the base model, so they would only take room.
     */
    fun remove(): Boolean {
        var ok = removeAccurate()
        packsDir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
        if (packsDir.isDirectory && !packsDir.delete()) ok = false
        dir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
        return ok
    }

    private fun verified(name: String, pin: String): Boolean = verified(dir, name, pin)

    private fun verified(folder: File, name: String, pin: String): Boolean {
        if (!PIN.matches(pin)) return false
        val file = File(folder, name)
        if (!file.isFile || file.length() == 0L) return false
        val note = File(folder, name + NOTE_SUFFIX)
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

        /** The more accurate model's folder inside [dir]. */
        const val ACCURATE_FOLDER = "accurate"

        /** The more accurate model's release, file, pin and size, from app/voicemodels.tsv ("" and 0: none in this build). */
        val ACCURATE_TAG: String = BuildConfig.VOICE_ACCURATE_TAG
        val ACCURATE_FILE: String = BuildConfig.VOICE_ACCURATE_FILE
        val ACCURATE_SHA256: String = BuildConfig.VOICE_ACCURATE_SHA256
        val ACCURATE_BYTES: Long = BuildConfig.VOICE_ACCURATE_BYTES

        /** The more accurate model's size in whole megabytes (MiB, as the other texts count them), for "larger download". */
        val ACCURATE_MEGABYTES: Int get() = ((ACCURATE_BYTES + (1 shl 19)) shr 20).toInt()

        /** This build can offer the more accurate model: its catalog has a release and a well-formed pin. */
        val ACCURATE_OFFERED: Boolean get() = ACCURATE_TAG.isNotEmpty() && ACCURATE_FILE.isNotEmpty() && PIN.matches(ACCURATE_SHA256)

        /**
         * May this phone load the more accurate model now? It needs about 300 MB more than the base model while dictating (its
         * weights and working memory). Below [ACCURATE_MIN_TOTAL] of memory, on a low-RAM phone, or when Android reports that
         * memory is short, dictation quietly uses the base model: being stopped by Android mid-dictation is worse than a few
         * more misheard words. Read on the session's decode thread, right before the model loads.
         */
        fun roomForAccurate(totalMem: Long, availMem: Long, lowMemory: Boolean, lowRamDevice: Boolean): Boolean =
            !lowRamDevice && !lowMemory && totalMem >= ACCURATE_MIN_TOTAL && availMem >= ACCURATE_MIN_FREE

        const val ACCURATE_MIN_TOTAL: Long = 3_500L shl 20
        const val ACCURATE_MIN_FREE: Long = 700L shl 20

        private val PIN = Regex("[0-9a-f]{64}")

        /** The private folder: no backup, not readable by other apps. */
        fun folder(context: Context): File = File(io.github.namanwtf.kaon.directboot.AppStorage.noBackupFilesDir(context), "voice")
    }
}
