package io.github.namanwtf.kaon.updater

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A scripted [HttpClient]: URL to response, no network. Records every request. */
class FakeHttp : HttpClient {
    class Reply(
        val status: Int = 200,
        val body: ByteArray = ByteArray(0),
        val headers: Map<String, String> = emptyMap(),
        /** What Content-Length says; defaults to the body size, -1 for "unknown". */
        val contentLength: Long = body.size.toLong(),
        val failWith: IOException? = null,
        val bodyFactory: (() -> InputStream)? = null,
    )

    val routes = HashMap<String, Reply>()
    val requests = ArrayList<Pair<String, Map<String, String>>>()
    var closed = 0

    fun text(url: String, text: String, status: Int = 200) {
        routes[url] = Reply(status, text.toByteArray())
    }

    fun redirect(from: String, to: String, status: Int = 302) {
        routes[from] = Reply(status, headers = mapOf("Location" to to))
    }

    override fun get(url: String, headers: Map<String, String>): HttpResponse {
        requests += url to headers
        val r = routes[url] ?: Reply(404)
        r.failWith?.let { throw it }
        return object : HttpResponse {
            override val status = r.status
            override val contentLength = r.contentLength
            override fun header(name: String) = r.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            override val body: InputStream get() = r.bodyFactory?.invoke() ?: ByteArrayInputStream(r.body)
            override fun close() { closed++ }
        }
    }
}

fun tempDir(name: String): File = java.nio.file.Files.createTempDirectory(name).toFile().also { it.deleteOnExit() }

const val SUMS_URL = "https://github.com/namanwtf/kaon/releases/download/v0.1.3/SHA256SUMS.txt"
const val APK_URL = "https://github.com/namanwtf/kaon/releases/download/v0.1.3/kaon-0.1.3-arm64-v8a.apk"

/** The release document of a published 0.1.3, as GitHub returns it (only the fields that matter, plus noise). */
fun releaseJson(
    tag: String = "v0.1.3",
    draft: Boolean = false,
    prerelease: Boolean = false,
    body: String = "Notes",
    apkSize: Long = 11,
    extraAssets: String = "",
): String {
    fun asset(name: String, size: Long = 5) =
        """{"id":1,"name":"$name","state":"uploaded","size":$size,"download_count":3,"browser_download_url":"https://github.com/namanwtf/kaon/releases/download/$tag/$name"}"""
    val assets = listOf(
        asset("kaon-0.1.3-arm64-v8a.apk", apkSize),
        asset("kaon-0.1.3-armeabi-v7a.apk"),
        asset("kaon-0.1.3-x86_64.apk"),
        asset("kaon-0.1.3-universal.apk"),
        asset("kaon-voice-0.1.3-arm64-v8a.apk"),
        asset("SHA256SUMS.txt", 300),
    ).joinToString(",") + extraAssets
    return """{"url":"https://api.github.com/repos/namanwtf/kaon/releases/1","html_url":"https://github.com/namanwtf/kaon/releases/tag/$tag",
        "tag_name":"$tag","name":"Kaon 0.1.3","draft":$draft,"prerelease":$prerelease,"body":${jsonString(body)},"author":{"login":"x"},"assets":[$assets]}"""
}

fun jsonString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
