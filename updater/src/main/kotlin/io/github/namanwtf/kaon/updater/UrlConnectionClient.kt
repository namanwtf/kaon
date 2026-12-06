package io.github.namanwtf.kaon.updater

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The real transport: one `HttpURLConnection` per request. No redirect following (the [Fetcher] checks every hop), no
 * caches, no cookie handling, no proxy credentials, and a fixed generic User-Agent. This is the only class of the app that
 * opens a connection; [HostPolicy] has already limited the URL to https and the GitHub hosts.
 */
class UrlConnectionClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
) : HttpClient {

    override fun get(url: String, headers: Map<String, String>): HttpResponse {
        val connection = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("not an HTTP connection")
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doInput = true
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            for ((k, v) in headers) connection.setRequestProperty(k, v)
            val status = connection.responseCode
            return Response(connection, status)
        } catch (e: Throwable) {
            connection.disconnect()
            throw e
        }
    }

    private class Response(private val connection: HttpURLConnection, override val status: Int) : HttpResponse {
        override val contentLength: Long = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
        override fun header(name: String): String? = connection.getHeaderField(name)
        override val body: InputStream
            get() = if (status in 200..299) connection.inputStream else connection.errorStream ?: InputStream.nullInputStream()
        override fun close() = connection.disconnect()
    }
}
