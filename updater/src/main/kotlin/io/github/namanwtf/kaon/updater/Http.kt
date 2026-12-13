package io.github.namanwtf.kaon.updater

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.CopyOnWriteArrayList

/** One HTTP response. The client does not follow redirects; [Fetcher] does, with checks. */
interface HttpResponse : Closeable {
    val status: Int

    /** Content-Length, or -1 when the server did not say. */
    val contentLength: Long
    fun header(name: String): String?
    val body: InputStream
}

/** The transport, injectable so tests need no network. The real one is [UrlConnectionClient]. */
interface HttpClient {
    /** GET [url] with these request [headers]; must not follow redirects. */
    fun get(url: String, headers: Map<String, String>): HttpResponse
}

/** What the updater may talk to: https only, these exact hosts, the default port, no user info. */
class HostPolicy(private val hosts: Set<String>) {
    fun allows(url: String): Boolean {
        val uri = try { URI(url) } catch (_: URISyntaxException) { return false }
        return uri.scheme == "https" && uri.host != null && uri.host.lowercase() in hosts &&
            (uri.port == -1 || uri.port == 443) && uri.userInfo == null
    }

    companion object {
        /** api.github.com for the release document; github.com and the hosts it redirects release downloads to. */
        val GITHUB = HostPolicy(
            setOf(
                "api.github.com",
                "github.com",
                "objects.githubusercontent.com",
                "release-assets.githubusercontent.com",
            ),
        )
    }
}

/** Lets the user stop a running check or download: [cancel] closes whatever is open so a blocked read ends at once. */
class CancelToken {
    @Volatile
    var isCancelled: Boolean = false
        private set
    private val open = CopyOnWriteArrayList<Closeable>()

    fun cancel() {
        isCancelled = true
        for (c in open) runCatching { c.close() }
    }

    internal fun register(c: Closeable) {
        open += c
        if (isCancelled) runCatching { c.close() }
    }

    internal fun unregister(c: Closeable) {
        open -= c
    }

    fun throwIfCancelled() {
        if (isCancelled) throw UpdateException(ErrorKind.CANCELLED)
    }
}

/** GET with a redirect policy, size limits and cancellation, on top of any [HttpClient]. */
class Fetcher(
    private val client: HttpClient,
    private val policy: HostPolicy = HostPolicy.GITHUB,
    private val maxRedirects: Int = 5,
) {
    /** The body of [url] as UTF-8 text, at most [maxBytes] long. */
    fun getText(url: String, maxBytes: Long, accept: String, cancel: CancelToken = CancelToken()): String {
        val bytes = java.io.ByteArrayOutputStream()
        open(url, accept, cancel) { response ->
            if (response.contentLength > maxBytes) throw UpdateException(ErrorKind.TOO_LARGE)
            copyLimited(response.body, bytes, maxBytes, cancel) { }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    /**
     * Whether [url] is there, without downloading it: a request for its first byte only (`Range: bytes=0-0`, through the same
     * allowed redirects), whose answer is closed unread. Throws as a download would (HTTP 404 for a file that is not there).
     */
    fun probe(url: String, cancel: CancelToken = CancelToken()) {
        open(url, "application/octet-stream", cancel, extra = mapOf("Range" to "bytes=0-0"), ok = OK_PARTIAL) { }
    }

    /**
     * Writes [url] to [dest] (through a `.part` file, renamed only when complete) and returns its length. Refuses more than
     * [maxBytes], and a size that disagrees with [expectedSize] (when that is known, >= 0). [progress] gets (bytes so far,
     * total or -1). On any failure nothing is left behind.
     */
    fun download(
        url: String,
        dest: File,
        maxBytes: Long,
        expectedSize: Long,
        cancel: CancelToken,
        progress: (Long, Long) -> Unit,
    ): Long {
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            var written = 0L
            open(url, "application/octet-stream", cancel) { response ->
                val total = response.contentLength
                if (total > maxBytes || expectedSize > maxBytes) throw UpdateException(ErrorKind.TOO_LARGE)
                if (expectedSize >= 0 && total >= 0 && total != expectedSize) throw UpdateException(ErrorKind.BAD_RESPONSE, "size differs from the release")
                val shown = if (total >= 0) total else expectedSize
                try {
                    part.outputStream().use { out -> written = copyLimited(response.body, out, maxBytes, cancel) { progress(it, shown) } }
                } catch (e: IOException) {
                    if (cancel.isCancelled) throw UpdateException(ErrorKind.CANCELLED, cause = e)
                    throw UpdateException(ErrorKind.STORAGE, e.javaClass.simpleName, e)
                }
                if (total >= 0 && written != total) throw UpdateException(ErrorKind.NETWORK, "cut off")
            }
            if (expectedSize >= 0 && written != expectedSize) throw UpdateException(ErrorKind.BAD_RESPONSE, "size differs from the release")
            dest.delete()
            if (!part.renameTo(dest)) throw UpdateException(ErrorKind.STORAGE, "rename")
            return written
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }

    /**
     * Downloads [url] into [part], continuing a [part] an earlier attempt left behind (an HTTP range request for the rest; a
     * server that answers with the whole file instead starts it over). The file is never renamed or verified here: the caller
     * checks it ([ModelDownloader] verifies a SHA-256 and renames it). [part] is kept when the connection fails, so the next
     * try continues; it is deleted when the server's answer cannot be appended to it. Refuses a file longer than [maxBytes].
     * [progress] gets (bytes of the whole file so far, its total or -1). Returns the length of [part].
     *
     * The end of the file is known from the answer's `Content-Length` (or the total of its `Content-Range`); a body that ends
     * before it is a broken connection (NETWORK, the part is kept). An answer that gives neither can only end by the connection
     * closing, which looks the same as a cut: then [expectedBytes] (the size the caller expects, -1 when unknown) decides, and a
     * shorter body is treated as cut off too, so the next try continues it instead of throwing it away after a failed hash.
     */
    fun downloadResumable(
        url: String,
        part: File,
        maxBytes: Long,
        cancel: CancelToken,
        expectedBytes: Long = -1,
        progress: (Long, Long) -> Unit,
    ): Long {
        val have = if (part.isFile) part.length() else 0L
        if (have > maxBytes) {
            part.delete()
            throw UpdateException(ErrorKind.TOO_LARGE)
        }
        val range = if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap()
        return open(url, "application/octet-stream", cancel, range, if (have > 0) OK_RESUME else OK_PARTIAL) { response ->
            // nothing left to send: the part already holds the whole file (the caller's hash check decides)
            if (response.status == 416) return@open have
            val continuing = response.status == 206
            val start = if (continuing) have else 0L
            if (continuing && rangeStart(response.header("Content-Range")) != have) {
                part.delete()
                throw UpdateException(ErrorKind.BAD_RESPONSE, "range")
            }
            val total = when {
                response.contentLength >= 0 -> start + response.contentLength
                continuing -> rangeTotal(response.header("Content-Range"))
                else -> -1L
            }
            if (total > maxBytes) {
                part.delete()
                throw UpdateException(ErrorKind.TOO_LARGE)
            }
            var written: Long
            try {
                java.io.FileOutputStream(part, continuing).use { out ->
                    written = copyLimited(response.body, out, maxBytes - start, cancel) { progress(start + it, total) }
                }
            } catch (e: UpdateException) {
                if (e.error.kind == ErrorKind.TOO_LARGE) part.delete()
                throw e
            } catch (e: IOException) {
                if (cancel.isCancelled) throw UpdateException(ErrorKind.CANCELLED, cause = e)
                throw UpdateException(ErrorKind.STORAGE, e.javaClass.simpleName, e)
            }
            if (total >= 0 && start + written != total) throw UpdateException(ErrorKind.NETWORK, "cut off")
            if (total < 0 && expectedBytes > 0 && start + written < expectedBytes) throw UpdateException(ErrorKind.NETWORK, "cut off")
            start + written
        }
    }

    /** The total of a `Content-Range: bytes 100-199/200` header, or -1 (missing, or `*`). */
    private fun rangeTotal(header: String?): Long =
        header?.substringAfterLast('/', "")?.trim()?.toLongOrNull() ?: -1L

    /** The first byte of a `Content-Range: bytes 100-199/200` header, or -1. */
    private fun rangeStart(header: String?): Long {
        val h = header?.trim() ?: return -1
        if (!h.startsWith("bytes ")) return -1
        return h.substring(6).substringBefore('-').trim().toLongOrNull() ?: -1
    }

    private fun copyLimited(input: InputStream, out: java.io.OutputStream, maxBytes: Long, cancel: CancelToken, progress: (Long) -> Unit): Long {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            cancel.throwIfCancelled()
            val n = try {
                input.read(buf)
            } catch (e: IOException) {
                if (cancel.isCancelled) throw UpdateException(ErrorKind.CANCELLED, cause = e)
                throw UpdateException(ErrorKind.NETWORK, e.javaClass.simpleName, e)
            }
            if (n < 0) return total
            total += n
            if (total > maxBytes) throw UpdateException(ErrorKind.TOO_LARGE)
            out.write(buf, 0, n)
            progress(total)
        }
    }

    /** Opens [url], follows allowed redirects, checks the status, and runs [use] on the 200 (or another [ok]) response. */
    private fun <T> open(
        url: String,
        accept: String,
        cancel: CancelToken,
        extra: Map<String, String> = emptyMap(),
        ok: Set<Int> = OK,
        use: (HttpResponse) -> T,
    ): T {
        var current = url
        val headers = mapOf("User-Agent" to UpdateSource.USER_AGENT, "Accept" to accept, "Accept-Encoding" to "identity") + extra
        var hops = 0
        while (true) {
            cancel.throwIfCancelled()
            if (!policy.allows(current)) throw UpdateException(ErrorKind.REDIRECT_REFUSED, hostOf(current))
            val response = try {
                client.get(current, headers)
            } catch (e: IOException) {
                if (cancel.isCancelled) throw UpdateException(ErrorKind.CANCELLED, cause = e)
                throw UpdateException(ErrorKind.NETWORK, e.javaClass.simpleName, e)
            }
            cancel.register(response)
            try {
                val status = response.status
                when {
                    status in ok -> return use(response)
                    status in REDIRECTS -> {
                        if (++hops > maxRedirects) throw UpdateException(ErrorKind.REDIRECT_REFUSED, "too many redirects")
                        val location = response.header("Location") ?: throw UpdateException(ErrorKind.BAD_RESPONSE, "redirect without a location")
                        current = try {
                            URI(current).resolve(location).toString()
                        } catch (e: Exception) {
                            throw UpdateException(ErrorKind.BAD_RESPONSE, "bad redirect", e)
                        }
                    }
                    status == 429 || (status == 403 && response.header("X-RateLimit-Remaining") == "0") ->
                        throw UpdateException(ErrorKind.RATE_LIMITED)
                    else -> throw UpdateException(ErrorKind.HTTP, status.toString())
                }
            } finally {
                cancel.unregister(response)
                runCatching { response.close() }
            }
        }
    }

    private fun hostOf(url: String): String = try { URI(url).host ?: "?" } catch (_: URISyntaxException) { "?" }

    private companion object {
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        val OK = setOf(200)
        val OK_PARTIAL = setOf(200, 206)
        val OK_RESUME = setOf(200, 206, 416)
    }
}
