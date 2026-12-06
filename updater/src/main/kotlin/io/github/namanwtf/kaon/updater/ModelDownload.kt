package io.github.namanwtf.kaon.updater

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * One file of voice typing's speech model, as this build of the app knows it: its name, the SHA-256 compiled into the app
 * (from tools/voice/models.sha256), about how big it is (for the progress bar) and the most it may be.
 */
data class ModelFile(val name: String, val sha256: String, val approxBytes: Long, val maxBytes: Long) {
    val pinned: Boolean get() = PIN.matches(sha256)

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
}

/**
 * Downloads voice typing's model files into [dir], on a tap, on the caller's (background) thread.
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
) {
    /** The files not yet in place under their final name. */
    fun missing(): List<ModelFile> = files.filter { !File(dir, it.name).isFile }

    /** Bytes still to fetch, about (what partial files hold already is counted as done). */
    fun remainingBytes(): Long = missing().sumOf { (it.approxBytes - partOf(it).length().coerceAtMost(it.approxBytes)).coerceAtLeast(0) }

    /**
     * Fetches every missing file. [progress] gets (bytes done, bytes in all, about) across both files.
     *
     * @throws UpdateException CANCELLED, NETWORK, HTTP, RATE_LIMITED, REDIRECT_REFUSED, TOO_LARGE, NO_CHECKSUM (a file is not
     *   pinned in this build), CHECKSUM_MISMATCH (the bytes are not the pinned file), STORAGE (no room, or a write failed).
     */
    fun download(cancel: CancelToken, progress: (Long, Long) -> Unit = { _, _ -> }) {
        val todo = missing()
        if (todo.isEmpty()) return
        todo.firstOrNull { !it.pinned }?.let { throw UpdateException(ErrorKind.NO_CHECKSUM, it.name) }
        if (!dir.isDirectory && !dir.mkdirs()) throw UpdateException(ErrorKind.STORAGE, "folder")
        val need = remainingBytes()
        if (freeBytes(dir) < need + MARGIN) throw UpdateException(ErrorKind.STORAGE, "space")
        val all = todo.sumOf { it.approxBytes }
        var before = 0L
        for (file in todo) {
            val part = partOf(file)
            try {
                fetcher.downloadResumable(url(file.name), part, file.maxBytes, cancel) { done, _ ->
                    progress((before + done).coerceAtMost(all), all)
                }
                cancel.throwIfCancelled()
                if (!sha256(part, cancel).equals(file.sha256, ignoreCase = true)) {
                    part.delete()
                    throw UpdateException(ErrorKind.CHECKSUM_MISMATCH, file.name)
                }
                val dest = File(dir, file.name)
                if (!part.renameTo(dest)) {
                    part.delete()
                    throw UpdateException(ErrorKind.STORAGE, "rename")
                }
            } catch (e: UpdateException) {
                if (e.error.kind == ErrorKind.CANCELLED) part.delete() // the user said no: no half file stays on the phone
                throw e
            }
            before += file.approxBytes
            progress(before.coerceAtMost(all), all)
        }
    }

    /** Deletes the partial downloads (a cancelled or abandoned download); the finished files stay. */
    fun cleanPartials() {
        dir.listFiles()?.forEach { if (it.isFile && it.name.endsWith(PART)) it.delete() }
    }

    private fun partOf(file: ModelFile) = File(dir, file.name + PART)

    companion object {
        const val PART = ".part"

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
