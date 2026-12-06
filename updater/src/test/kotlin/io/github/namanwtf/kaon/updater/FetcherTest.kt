package io.github.namanwtf.kaon.updater

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FetcherTest {
    private val http = FakeHttp()
    private val fetcher = Fetcher(http)
    private fun kind(block: () -> Unit) = assertFailsWith<UpdateException> { block() }.error.kind

    @Test
    fun sendsOnlyAGenericUserAgentAndWhatItAsksFor() {
        http.text(UpdateSource.LATEST_RELEASE_URL, "{}")
        fetcher.getText(UpdateSource.LATEST_RELEASE_URL, 100, "application/vnd.github+json")
        val (url, headers) = http.requests.single()
        assertEquals(UpdateSource.LATEST_RELEASE_URL, url)
        assertEquals(setOf("User-Agent", "Accept", "Accept-Encoding"), headers.keys, "no other header: no identifier, no cookie, no auth")
        assertEquals("Kaon-Updater", headers["User-Agent"])
    }

    @Test
    fun followsRedirectsToTheHostsGitHubUses() {
        http.redirect(APK_URL, "https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=abc")
        http.text("https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=abc", "hello")
        assertEquals("hello", fetcher.getText(APK_URL, 100, "*/*"))
        assertEquals(2, http.requests.size)
        assertEquals(2, http.closed, "every response is closed")
    }

    @Test
    fun followsRelativeRedirectsAndAllStatusCodes() {
        for (status in listOf(301, 302, 303, 307, 308)) {
            http.routes.clear()
            http.routes["https://github.com/a"] = FakeHttp.Reply(status, headers = mapOf("location" to "/b"))
            http.text("https://github.com/b", "ok")
            assertEquals("ok", fetcher.getText("https://github.com/a", 10, "*/*"), "status $status")
        }
    }

    @Test
    fun refusesARedirectToAnotherHostOrToPlainHttp() {
        for (target in listOf("https://evil.example/x", "http://github.com/x", "https://github.com.evil.example/x", "https://user@github.com/x", "https://github.com:8443/x", "ftp://github.com/x", "file:///etc/passwd")) {
            http.routes.clear()
            http.redirect(APK_URL, target)
            http.text(target, "secret")
            assertEquals(ErrorKind.REDIRECT_REFUSED, kind { fetcher.getText(APK_URL, 100, "*/*") }, target)
            assertEquals(1, http.requests.size.also { http.requests.clear() }, "the refused target is never requested: $target")
        }
    }

    @Test
    fun refusesAStartUrlThatIsNotOnTheList() {
        assertEquals(ErrorKind.REDIRECT_REFUSED, kind { fetcher.getText("http://api.github.com/x", 10, "*/*") })
        assertEquals(ErrorKind.REDIRECT_REFUSED, kind { fetcher.getText("https://example.com/x", 10, "*/*") })
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun stopsAtTooManyRedirectsAndARedirectWithoutLocation() {
        http.redirect("https://github.com/a", "https://github.com/a")
        assertEquals(ErrorKind.REDIRECT_REFUSED, kind { fetcher.getText("https://github.com/a", 10, "*/*") })
        http.routes["https://github.com/n"] = FakeHttp.Reply(302)
        assertEquals(ErrorKind.BAD_RESPONSE, kind { fetcher.getText("https://github.com/n", 10, "*/*") })
    }

    @Test
    fun mapsStatusCodes() {
        http.routes["https://github.com/404"] = FakeHttp.Reply(404)
        http.routes["https://github.com/500"] = FakeHttp.Reply(503)
        http.routes["https://github.com/429"] = FakeHttp.Reply(429)
        http.routes["https://github.com/limit"] = FakeHttp.Reply(403, headers = mapOf("X-RateLimit-Remaining" to "0"))
        http.routes["https://github.com/403"] = FakeHttp.Reply(403)
        http.routes["https://github.com/204"] = FakeHttp.Reply(204)
        val e404 = assertFailsWith<UpdateException> { fetcher.getText("https://github.com/404", 10, "*/*") }.error
        assertEquals(UpdateError(ErrorKind.HTTP, "404"), e404)
        assertEquals(UpdateError(ErrorKind.HTTP, "503"), assertFailsWith<UpdateException> { fetcher.getText("https://github.com/500", 10, "*/*") }.error)
        assertEquals(ErrorKind.RATE_LIMITED, kind { fetcher.getText("https://github.com/429", 10, "*/*") })
        assertEquals(ErrorKind.RATE_LIMITED, kind { fetcher.getText("https://github.com/limit", 10, "*/*") })
        assertEquals(ErrorKind.HTTP, kind { fetcher.getText("https://github.com/403", 10, "*/*") })
        assertEquals(ErrorKind.HTTP, kind { fetcher.getText("https://github.com/204", 10, "*/*") })
    }

    @Test
    fun networkFailuresBecomeNetworkErrors() {
        for (e in listOf(UnknownHostException("api.github.com"), SocketTimeoutException("slow"), javax.net.ssl.SSLHandshakeException("bad cert"))) {
            http.routes["https://github.com/x"] = FakeHttp.Reply(failWith = e)
            assertEquals(ErrorKind.NETWORK, kind { fetcher.getText("https://github.com/x", 10, "*/*") }, e.javaClass.simpleName)
        }
        http.routes["https://github.com/y"] = FakeHttp.Reply(bodyFactory = { object : InputStream() { override fun read(): Int = throw IOException("reset") } })
        assertEquals(ErrorKind.NETWORK, kind { fetcher.getText("https://github.com/y", 10, "*/*") })
    }

    @Test
    fun textIsCappedByContentLengthAndByWhatArrives() {
        http.routes["https://github.com/big"] = FakeHttp.Reply(body = ByteArray(50))
        assertEquals(ErrorKind.TOO_LARGE, kind { fetcher.getText("https://github.com/big", 49, "*/*") })
        assertEquals(50, fetcher.getText("https://github.com/big", 50, "*/*").length)
        // a server that does not say how long it is, or lies
        http.routes["https://github.com/lie"] = FakeHttp.Reply(body = ByteArray(500), contentLength = 10)
        assertEquals(ErrorKind.TOO_LARGE, kind { fetcher.getText("https://github.com/lie", 100, "*/*") })
        http.routes["https://github.com/unknown"] = FakeHttp.Reply(body = ByteArray(500), contentLength = -1)
        assertEquals(ErrorKind.TOO_LARGE, kind { fetcher.getText("https://github.com/unknown", 100, "*/*") })
    }

    @Test
    fun downloadWritesTheFileAndReportsProgress() {
        val dir = tempDir("dl")
        val body = ByteArray(100_000) { (it % 251).toByte() }
        http.routes[APK_URL] = FakeHttp.Reply(body = body)
        val seen = ArrayList<Pair<Long, Long>>()
        val dest = dir.resolve("a.apk")
        val n = fetcher.download(APK_URL, dest, 1_000_000, body.size.toLong(), CancelToken()) { d, t -> seen += d to t }
        assertEquals(100_000, n)
        assertTrue(dest.readBytes().contentEquals(body))
        assertEquals(listOf("a.apk"), dir.list()!!.toList(), "no .part file is left")
        assertEquals(100_000L to 100_000L, seen.last())
        assertTrue(seen.zipWithNext().all { (a, b) -> a.first < b.first }, "progress only moves forward")
    }

    @Test
    fun downloadRefusesAnOversizedFileBeforeAndWhileReading() {
        val dir = tempDir("dl")
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(10), contentLength = 5_000)
        assertEquals(ErrorKind.TOO_LARGE, kind { fetcher.download(APK_URL, dir.resolve("a.apk"), 1_000, -1, CancelToken()) { _, _ -> } })
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(5_000), contentLength = -1)
        assertEquals(ErrorKind.TOO_LARGE, kind { fetcher.download(APK_URL, dir.resolve("a.apk"), 1_000, -1, CancelToken()) { _, _ -> } })
        assertEquals(emptyList(), dir.list()!!.toList(), "nothing is left behind")
    }

    @Test
    fun downloadRefusesASizeThatDisagreesWithTheRelease() {
        val dir = tempDir("dl")
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(100))
        assertEquals(ErrorKind.BAD_RESPONSE, kind { fetcher.download(APK_URL, dir.resolve("a.apk"), 1_000, 99, CancelToken()) { _, _ -> } })
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(100), contentLength = -1)
        assertEquals(ErrorKind.BAD_RESPONSE, kind { fetcher.download(APK_URL, dir.resolve("a.apk"), 1_000, 101, CancelToken()) { _, _ -> } })
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun downloadThatIsCutOffLeavesNothing() {
        val dir = tempDir("dl")
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(10), contentLength = 100)
        assertEquals(ErrorKind.NETWORK, kind { fetcher.download(APK_URL, dir.resolve("a.apk"), 1_000, -1, CancelToken()) { _, _ -> } })
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun cancelStopsADownloadAndDeletesWhatWasWritten() {
        val dir = tempDir("dl")
        val token = CancelToken()
        http.routes[APK_URL] = FakeHttp.Reply(body = ByteArray(1_000_000))
        val e = assertFailsWith<UpdateException> {
            fetcher.download(APK_URL, dir.resolve("a.apk"), 10_000_000, -1, token) { done, _ -> if (done > 100_000) token.cancel() }
        }
        assertEquals(ErrorKind.CANCELLED, e.error.kind)
        assertEquals(emptyList(), dir.list()!!.toList())
        assertEquals(ErrorKind.CANCELLED, kind { fetcher.getText("https://github.com/x", 1, "*/*", token) }, "a cancelled token stops the next request before it is made")
    }

    @Test
    fun cancelClosesAConnectionThatIsBlockedInARead() {
        val token = CancelToken()
        val blocked = java.util.concurrent.CountDownLatch(1)
        http.routes["https://github.com/slow"] = FakeHttp.Reply(contentLength = -1, bodyFactory = {
            object : InputStream() {
                @Volatile var closed = false
                override fun read(): Int = throw IOException()
                override fun read(b: ByteArray): Int {
                    blocked.countDown()
                    while (!token.isCancelled) Thread.sleep(5)
                    throw IOException("closed")
                }
            }
        })
        var error: UpdateException? = null
        val t = Thread { error = runCatching { fetcher.getText("https://github.com/slow", 100, "*/*", token) }.exceptionOrNull() as? UpdateException }
        t.start()
        assertTrue(blocked.await(5, java.util.concurrent.TimeUnit.SECONDS))
        token.cancel()
        t.join(5_000)
        assertEquals(ErrorKind.CANCELLED, error?.error?.kind)
    }

    @Test
    fun theHostListIsExactlyGitHub() {
        val ok = listOf(UpdateSource.LATEST_RELEASE_URL, APK_URL, "https://objects.githubusercontent.com/x", "https://release-assets.githubusercontent.com/x", "https://GitHub.com/x")
        ok.forEach { assertTrue(HostPolicy.GITHUB.allows(it), it) }
        val bad = listOf("https://raw.githubusercontent.com/x", "https://gist.github.com/x", "https://api.github.com.example/x", "https://example.com/?https://github.com/", "https://github.com@evil.example/x", "http://github.com/x", "//github.com/x", "github.com/x", "", " https://github.com/x")
        bad.forEach { assertTrue(!HostPolicy.GITHUB.allows(it), it) }
    }
}
