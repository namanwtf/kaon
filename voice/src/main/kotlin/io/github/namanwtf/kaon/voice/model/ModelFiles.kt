package io.github.namanwtf.kaon.voice.model

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Pure helpers for model files: hashing, the pin list format, and a header sanity check. */
object ModelFiles {
    /** Magic of ggml model files: the four bytes "lmgg" (0x67676d6c stored little-endian). */
    private val GGML_MAGIC = byteArrayOf(0x6c, 0x6d, 0x67, 0x67)

    class Hashed(val sha256: String, val size: Long, val header: ByteArray)

    /**
     * Reads [input] to the end, writing a copy to [sink] if given, and returns its SHA-256 (lower-case hex).
     * Throws [IOException] if the input is longer than [maxBytes]. [onProgress] may throw to abort.
     */
    fun sha256(
        input: InputStream,
        sink: OutputStream? = null,
        maxBytes: Long = Long.MAX_VALUE,
        onProgress: ((Long) -> Unit)? = null,
    ): Hashed {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        var total = 0L
        var header = ByteArray(0)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (total + n > maxBytes) throw IOException("the file is larger than the allowed $maxBytes bytes")
            if (total == 0L && n > 0) header = buf.copyOf(minOf(n, 16))
            md.update(buf, 0, n)
            sink?.write(buf, 0, n)
            total += n
            onProgress?.invoke(total)
        }
        return Hashed(md.digest().joinToString("") { "%02x".format(it) }, total, header)
    }

    fun looksLikeGgml(header: ByteArray): Boolean =
        header.size >= 4 && (0 until 4).all { header[it] == GGML_MAGIC[it] }

    /**
     * Parses `tools/voice/models.sha256`: lines of `<sha256>  <file name>`; `#` starts a comment; a pin
     * that is still the literal `UNPINNED` is skipped. Returns file name -> hash.
     */
    fun parsePins(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue
            val hash = parts[0].lowercase()
            if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }) {
                out[parts[1].trim().removePrefix("*")] = hash
            }
        }
        return out
    }

    /** Short form for showing a hash to a person: first and last 8 hex digits. */
    fun abbreviate(sha: String): String = if (sha.length <= 20) sha else sha.take(8) + "…" + sha.takeLast(8)
}
