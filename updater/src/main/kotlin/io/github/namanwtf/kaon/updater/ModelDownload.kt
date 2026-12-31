package io.github.namanwtf.kaon.updater

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * One model file, as this build of the app knows it: its name in the release, the SHA-256 compiled into the app (voice typing's
 * from tools/voice/models.sha256, translation's from its catalog), about how big it is (for the progress bar) and the most it
 * may be.
 *
 * [unpackTo]: the file is gzip compressed; once its SHA-256 matched it is unpacked into this name (at most [maxUnpackedBytes])
 * and the compressed download is deleted. The pin note then belongs to the unpacked file and records the compressed file's pin
 * (the bytes that were verified). Null (voice typing's files): the file is kept as downloaded.
 */
data class ModelFile(
    val name: String,
    val sha256: String,
    val approxBytes: Long,
    val maxBytes: Long,
    val unpackTo: String? = null,
    val maxUnpackedBytes: Long = 0,
    /**
     * The finished file's exact size, when the catalog knows it (translation's models): a file of another size is not in place,
     * even with its pin note (cut short or changed on the phone), so the next download fetches it again. 0: not checked.
     */
    val exactBytes: Long = 0,
) {
    val pinned: Boolean get() = PIN.matches(sha256)

    /** The name the finished file has in the folder. */
    val localName: String get() = unpackTo ?: name

    /** About the room the finished file takes. */
    val approxLocalBytes: Long get() = if (unpackTo != null) maxOf(approxBytes, maxUnpackedBytes) else approxBytes

    private companion object {
        val PIN = Regex("[0-9a-f]{64}")
    }
}

/**
 * Where the model files come from: the assets of one fixed GitHub release of Kaon's own repository, tagged [TAG]. It is a
 * pre-release that is never marked "latest", so the update check (which asks for `/releases/latest`) never sees it. The links
 * are fixed: no request to GitHub's API is needed, and what is accepted is decided by the SHA-256 pins in the app, not by
 * anything the release says. github.com redirects them to its download hosts, all inside [HostPolicy.GITHUB].
 */
object VoiceModelSource {
    const val TAG = "voice-models-1"

    fun url(name: String): String = "${UpdateSource.DOWNLOAD_PREFIX}$TAG/$name"

    const val SPEECH = "ggml-base-q5_1.bin"
    const val VAD = "ggml-silero-v6.2.0.bin"

    /** The two files with these pins (an empty or malformed pin: that file is refused, nothing is downloaded unverified). */
    fun files(speechSha256: String, vadSha256: String): List<ModelFile> = listOf(
        ModelFile(SPEECH, speechSha256, approxBytes = 59_707_625L, maxBytes = 80L shl 20),
        ModelFile(VAD, vadSha256, approxBytes = 885_098L, maxBytes = 4L shl 20),
    )

    /**
     * The releases of the optional, more accurate speech model ("More accurate voice"): `voice-models-N` from 2 on, named by
     * the app's catalog (app/voicemodels.tsv). Release 1 is the base model's, above.
     */
    val ACCURATE_TAG = Regex("voice-models-([2-9]|[1-9][0-9]{1,3})")

    /** The file [name] of the more accurate model's release [tag] (one of [ACCURATE_TAG]; anything else is refused). */
    fun accurateUrl(tag: String, name: String): String {
        require(ACCURATE_TAG.matches(tag)) { "not a release of the more accurate voice: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }

    /** The more accurate model's file with its pin and exact size from the catalog (an empty pin: refused, see [ModelFile]). */
    fun accurate(name: String, sha256: String, bytes: Long): List<ModelFile> =
        listOf(ModelFile(name, sha256, approxBytes = bytes, maxBytes = bytes, exactBytes = bytes))
}

/**
 * Where translation's models come from (docs/TRANSLATE.md): the assets of a fixed pre-release of Kaon's own repository ([TAG]),
 * the same way as [VoiceModelSource]. The files are Mozilla's Firefox Translations models (MPL-2.0), gzip compressed as Mozilla
 * publishes them; the app's catalog pins each one.
 */
object TranslationModelSource {
    /** The tags this source's releases have (`translate-models-N`): the app's catalog (models.tsv) names the one its pins are on. */
    val TAG = Regex("translate-models-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/**
 * Where the translation engine comes from (docs/TRANSLATE.md, "The engine is a download"): `libkaontranslate-<abi>.so`, built
 * reproducibly from Kaon's sources by tools/translate/build_engine.sh, on a fixed pre-release ([TAG]), downloaded with the
 * first translation language and kept only if its SHA-256 is the pin compiled into the app.
 */
object TranslationEngineSource {
    /** The tags this source's releases have (`translate-engine-N`): the app's catalog (engine.tsv) names the one its pins are on. */
    val TAG = Regex("translate-engine-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/**
 * Where writing help's download comes from (docs/WRITING_HELP.md): the model and the engine of each ABI, on their own
 * pre-release ([TAG]), each file pinned in the app's catalog (writing.tsv in the :writing module).
 */
object WritingHelpSource {
    /** The tags this source's releases have (`writing-help-N`): the app's catalog names the one its pins are on. */
    val TAG = Regex("writing-help-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/**
 * Where the sticker pack comes from (docs/STICKERS.md): one archive of WebP pictures on its own pre-release ([TAG]), pinned in
 * the app's catalog (assets/stickers.tsv).
 */
object StickersSource {
    /** The tags this source's releases have (`stickers-N`): the app's catalog names the one its pin is on. */
    val TAG = Regex("stickers-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/**
 * Where the language packs come from (docs/MULTILANGUAGE.md, "Language packs"): the dictionaries, Latin-letters tables and
 * emoji names of the languages added after 0.1.30, gzip compressed, on a fixed pre-release ([TAG]); each file pinned in the
 * app's catalog (assets/langpacks.tsv).
 */
object LanguagePackSource {
    /** The tags this source's releases have (`language-packs-N`): the app's catalog (assets/langpacks.tsv) names the one its pins are on. */
    val TAG = Regex("language-packs-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/** Where the "Better suggestions" downloads come from (docs/PREDICTION_PACKS.md): their own releases, never the language packs'. */
object PredictionPackSource {
    /** The tags this source's releases have (`prediction-packs-N`): the app's catalog (assets/predictionpacks.tsv) names one. */
    val TAG = Regex("prediction-packs-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/** Where the "Emoji in your languages" downloads come from (docs/EMOJI.md): their own releases, `emoji-packs-N`. */
object EmojiPackSource {
    val TAG = Regex("emoji-packs-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/** Where "Kaon in <language>" comes from (docs/TRANSLATIONS.md): its own releases, the tables of Kaon's texts per language. */
object UiPackSource {
    /** The tags this source's releases have (`ui-translations-N`): the app's catalog (assets/uipacks.tsv) names one. */
    val TAG = Regex("ui-translations-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}

/**
 * Downloads model files (voice typing's, translation's) into [dir], on a tap, on the caller's (background) thread.
 *
 *  - Each file is written as `<name>.part`; only after its SHA-256 matched the pin is it renamed to its final name (an atomic
 *    rename in the same folder). So a file under its final name is always a verified one.
 *  - A failed connection keeps the `.part`: the next try asks only for the rest (an HTTP range request), or starts over if the
 *    server sends the whole file. A wrong hash, a file too big, or a cancel deletes it: the next try starts clean.
 *  - Nothing unpinned is ever downloaded; no other host than [HostPolicy.GITHUB]'s ([Fetcher] checks every redirect).
 *  - Before it starts it checks that the phone has room for what is left, plus a margin.
 */
class ModelDownloader(
    private val fetcher: Fetcher,
    private val dir: File,
    private val files: List<ModelFile>,
    private val url: (String) -> String = VoiceModelSource::url,
    private val freeBytes: (File) -> Long = { it.usableSpace },
    /**
     * Where else a file may be fetched when [url] answers HTTP 404 (not found), or null: the language packs name the first
     * release for a file it carries byte for byte, while the newer release is not published. The bytes are checked against the
     * same pin; nothing else changes.
     */
    private val fallbackUrl: (String) -> String? = { null },
) {
    /**
     * The files not in place under their final name with a pin note ([PIN_SUFFIX]) that matches this build's pin. A file
     * downloaded for another pin (an older or newer build of Kaon), or whose note is missing, counts as missing: it is
     * downloaded again and replaced.
     */
    fun missing(): List<ModelFile> = files.filter { !isInPlace(dir, it.localName, it.sha256, it.exactBytes) }

    /** Bytes still to fetch, about (what partial files hold already is counted as done). */
    fun remainingBytes(): Long = missing().sumOf { (it.approxBytes - partOf(it).length().coerceAtMost(it.approxBytes)).coerceAtLeast(0) }

    /** About the room still needed: what is left to download, and the unpacked files next to their downloads. */
    private fun roomNeeded(): Long = remainingBytes() + missing().sumOf { if (it.unpackTo != null) it.maxUnpackedBytes else 0L }

    /**
     * Asks for the first byte of the first missing file only, to learn whether its release is there before anything else is
     * downloaded (nothing is written). Nothing missing: nothing is asked.
     *
     * @throws UpdateException as [download] would for that file (HTTP 404 when it is not published).
     */
    fun probe(cancel: CancelToken) {
        val first = missing().firstOrNull() ?: return
        fetcher.probe(url(first.name), cancel)
    }

    /**
     * Fetches every missing file. [onFile] is told which file starts (to name it on the screen); [progress] gets (bytes done,
     * bytes in all, about) across all files.
     *
     * @throws UpdateException CANCELLED, NETWORK, HTTP, RATE_LIMITED, REDIRECT_REFUSED, TOO_LARGE, NO_CHECKSUM (a file is not
     *   pinned in this build), CHECKSUM_MISMATCH (the bytes are not the pinned file), STORAGE (no room, or a write failed).
     */
    fun download(cancel: CancelToken, onFile: (ModelFile) -> Unit = {}, progress: (Long, Long) -> Unit = { _, _ -> }) {
        val todo = missing()
        if (todo.isEmpty()) return
        todo.firstOrNull { !it.pinned }?.let { throw UpdateException(ErrorKind.NO_CHECKSUM, it.name) }
        if (!dir.isDirectory && !dir.mkdirs()) throw UpdateException(ErrorKind.STORAGE, "folder")
        val need = roomNeeded()
        if (freeBytes(dir) < need + MARGIN) throw UpdateException(ErrorKind.STORAGE, "space")
        val all = todo.sumOf { it.approxBytes }
        var before = 0L
        for (file in todo) {
            val part = partOf(file)
            onFile(file)
            try {
                val onBytes: (Long, Long) -> Unit = { done, _ -> progress((before + done).coerceAtMost(all), all) }
                try {
                    fetcher.downloadResumable(url(file.name), part, file.maxBytes, cancel, expectedBytes = file.approxBytes, progress = onBytes)
                } catch (e: UpdateException) {
                    // not found there: the same pinned file from where else it is published, if anywhere
                    val other = if (e.error.kind == ErrorKind.HTTP && e.error.detail == "404") fallbackUrl(file.name) else null
                    if (other == null) throw e
                    fetcher.downloadResumable(other, part, file.maxBytes, cancel, expectedBytes = file.approxBytes, progress = onBytes)
                }
                cancel.throwIfCancelled()
                if (!sha256(part, cancel).equals(file.sha256, ignoreCase = true)) {
                    part.delete()
                    throw UpdateException(ErrorKind.CHECKSUM_MISMATCH, file.name)
                }
                val dest = File(dir, file.localName)
                // the note goes first, so that no moment exists where an old note vouches for a file it was not written for
                val note = File(dir, file.localName + PIN_SUFFIX)
                if (note.exists() && !note.delete()) throw UpdateException(ErrorKind.STORAGE, "note")
                if (file.unpackTo != null) {
                    unpack(part, dest, file.maxUnpackedBytes, cancel)
                    part.delete()
                } else if (!part.renameTo(dest)) {
                    part.delete()
                    throw UpdateException(ErrorKind.STORAGE, "rename")
                }
                if (file.exactBytes > 0 && dest.length() != file.exactBytes) {
                    // verified bytes that do not unpack to the catalog's size: not the file the app expects
                    dest.delete()
                    throw UpdateException(ErrorKind.CHECKSUM_MISMATCH, file.localName)
                }
                writeNote(note, file.sha256)
            } catch (e: UpdateException) {
                if (e.error.kind == ErrorKind.CANCELLED) part.delete() // the user said no: no half file stays on the phone
                throw e
            }
            before += file.approxBytes
            progress(before.coerceAtMost(all), all)
        }
    }

    /**
     * Unpacks the verified gzip file [from] into [to] through a temporary file and a rename, so that [to] is whole or absent. More
     * than [max] bytes (a file that is not what the catalog says), or a damaged stream, deletes both and fails.
     */
    private fun unpack(from: File, to: File, max: Long, cancel: CancelToken) {
        val tmp = File(dir, to.name + TMP)
        try {
            GZIPInputStream(from.inputStream().buffered(), 64 * 1024).use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        cancel.throwIfCancelled()
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) throw UpdateException(ErrorKind.TOO_LARGE, to.name)
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: UpdateException) {
            tmp.delete()
            from.delete()
            throw e
        } catch (e: IOException) {
            tmp.delete()
            from.delete()
            throw UpdateException(ErrorKind.STORAGE, "unpack", e)
        }
        if (!tmp.renameTo(to)) {
            tmp.delete()
            throw UpdateException(ErrorKind.STORAGE, "rename")
        }
    }

    /** Deletes the partial downloads (a cancelled or abandoned download); the finished files stay. */
    fun cleanPartials() {
        dir.listFiles()?.forEach { if (it.isFile && (it.name.endsWith(PART) || it.name.endsWith(TMP))) it.delete() }
    }

    /** Writes [pin] next to the verified file (through a temporary file and a rename, so a note is whole or absent). */
    private fun writeNote(note: File, pin: String) {
        val tmp = File(note.parentFile, note.name + TMP)
        try {
            tmp.writeText(pin.lowercase())
        } catch (e: IOException) {
            tmp.delete()
            throw UpdateException(ErrorKind.STORAGE, "note", e)
        }
        if (!tmp.renameTo(note)) {
            tmp.delete()
            throw UpdateException(ErrorKind.STORAGE, "note")
        }
    }

    private fun partOf(file: ModelFile) = File(dir, file.name + PART)

    companion object {
        const val PART = ".part"

        /**
         * The pin note: `<name>.sha256` holds the SHA-256 the file was verified against when it was downloaded. Whoever uses
         * the file reads this short note instead of hashing tens of megabytes again: a file is trusted only when its note
         * equals the pin of the build that reads it.
         */
        const val PIN_SUFFIX = ".sha256"
        private const val TMP = ".tmp"

        /** The pin recorded for [name] in [dir], or null (no note, unreadable, or not a pin). Reads at most a few bytes. */
        fun recordedPin(dir: File, name: String): String? = try {
            val f = File(dir, name + PIN_SUFFIX)
            if (!f.isFile || f.length() > 256) null else f.readText().trim().lowercase().takeIf { PIN.matches(it) }
        } catch (_: IOException) {
            null
        }

        /**
         * [name] is in [dir] and was verified against [pin] (a malformed or empty pin is never in place), and is [exactBytes]
         * long when that is known (more than 0).
         */
        fun isInPlace(dir: File, name: String, pin: String, exactBytes: Long = 0): Boolean {
            if (!PIN.matches(pin)) return false
            val f = File(dir, name)
            return f.isFile && (exactBytes <= 0 || f.length() == exactBytes) && recordedPin(dir, name) == pin
        }

        private val PIN = Regex("[0-9a-f]{64}")

        /** Room left free besides the files: the phone must not be filled to the last byte by a download. */
        const val MARGIN = 50L shl 20

        /** SHA-256 of [file] in lower-case hex. Stops when [cancel] is cancelled. */
        fun sha256(file: File, cancel: CancelToken = CancelToken()): String {
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                file.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        cancel.throwIfCancelled()
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                    }
                }
            } catch (e: IOException) {
                throw UpdateException(ErrorKind.STORAGE, e.javaClass.simpleName, e)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Where the voice packs come from (docs/VOICE.md, "Voice packs"): the speech engine of each ABI (`libkaontinyasr-<abi>.so`, built
 * reproducibly by tools/voice/build_tinyasr.sh), TinyASR's voice detector and its language packs (Apache-2.0, gzip compressed as
 * TinyASR publishes them), on their own pre-release ([TAG]), each file pinned in the app's catalog (assets/voice/speechpacks.tsv).
 */
object SpeechPackSource {
    /** The tags this source's releases have (`speech-packs-N`): the app's catalog names the one its pins are on. */
    val TAG = Regex("speech-packs-[1-9][0-9]{0,3}")

    /** The file [name] of the release [tag] (one of [TAG]; anything else is refused, never put into a link). */
    fun url(tag: String, name: String): String {
        require(TAG.matches(tag)) { "not a release of this source: $tag" }
        return "${UpdateSource.DOWNLOAD_PREFIX}$tag/$name"
    }
}
