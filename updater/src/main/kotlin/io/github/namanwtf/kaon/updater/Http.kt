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

    /** Opens [url], follows allowed redirects, checks the status, and runs [use] on the 200 response. */
    private fun <T> open(url: String, accept: String, cancel: CancelToken, use: (HttpResponse) -> T): T {
        var current = url
        val headers = mapOf("User-Agent" to UpdateSource.USER_AGENT, "Accept" to accept, "Accept-Encoding" to "identity")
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
                    status == 200 -> return use(response)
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
    }
}
