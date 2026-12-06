package io.github.namanwtf.kaon.updater

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateEngineTest {
    private val http = FakeHttp()
    private val work = tempDir("work")
    private val apkBytes = "apk-bytes".toByteArray() // 9 bytes
    private val apkHash = Checksums.sha256(apkBytes.inputStream())

    private fun app(version: String = "0.1.2", pkg: String = InstalledApp.RELEASE_PACKAGE, voice: String? = null, abis: List<String> = listOf("arm64-v8a", "armeabi-v7a")) =
        InstalledApp(ApkFacts(pkg, 102, setOf("aa")), version, abis, voice)

    private var inspected: ApkFacts? = ApkFacts(InstalledApp.RELEASE_PACKAGE, 103, setOf("aa"))
    private fun engine(app: InstalledApp = app()) = UpdateEngine(Fetcher(http), app, { inspected }, work)

    private fun serveRelease(json: String = releaseJson(apkSize = apkBytes.size.toLong())) = http.text(UpdateSource.LATEST_RELEASE_URL, json)
    private fun serveFiles(hash: String = apkHash) {
        http.text(SUMS_URL, "$hash  kaon-0.1.3-arm64-v8a.apk\n${"0".repeat(64)}  kaon-0.1.3-universal.apk\n")
        http.routes[APK_URL] = FakeHttp.Reply(body = apkBytes)
    }

    private fun offer(e: UpdateEngine = engine()): UpdateOffer {
        serveRelease()
        return assertIs<CheckResult.Available>(e.check()).offer
    }

    @Test
    fun anOlderInstalledVersionGetsTheOffer() {
        serveRelease()
        val o = assertIs<CheckResult.Available>(engine().check()).offer
        assertEquals("0.1.3", o.release.version.toString())
        assertEquals("kaon-0.1.3-arm64-v8a.apk", o.apk.name)
        assertEquals("SHA256SUMS.txt", o.checksums.name)
        assertEquals(1, http.requests.size, "a check is exactly one request")
        assertEquals(UpdateSource.LATEST_RELEASE_URL, http.requests.single().first)
    }

    @Test
    fun theSameOrANewerInstalledVersionIsNeverOfferedADowngrade() {
        serveRelease()
        assertIs<CheckResult.UpToDate>(engine(app("0.1.3")).check())
        val ahead = assertIs<CheckResult.UpToDate>(engine(app("0.2.0")).check())
        assertEquals("0.1.3", ahead.latest.toString())
        assertEquals("0.2.0", ahead.installed.toString())
    }

    @Test
    fun aDevBuildOfTheSameVersionIsOfferedTheRelease() {
        serveRelease()
        assertIs<CheckResult.Available>(engine(app("0.1.3-dev")).check())
    }

    @Test
    fun draftsPreReleasesAndMalformedAnswersAreErrorsNotOffers() {
        for ((json, kind) in listOf(
            releaseJson(draft = true) to ErrorKind.NO_STABLE_RELEASE,
            releaseJson(prerelease = true) to ErrorKind.NO_STABLE_RELEASE,
            "<html>rate limited</html>" to ErrorKind.BAD_RESPONSE,
        )) {
            serveRelease(json)
            assertEquals(kind, assertFailsWith<UpdateException> { engine().check() }.error.kind)
        }
    }

    @Test
    fun noPublishedReleaseIsSaidPlainlyNotAsAnHttpError() {
        http.routes[UpdateSource.LATEST_RELEASE_URL] = FakeHttp.Reply(status = 404)
        assertEquals(ErrorKind.NO_STABLE_RELEASE, assertFailsWith<UpdateException> { engine().check() }.error.kind)
        http.routes[UpdateSource.LATEST_RELEASE_URL] = FakeHttp.Reply(status = 500)
        val e = assertFailsWith<UpdateException> { engine().check() }.error
        assertEquals(ErrorKind.HTTP, e.kind)
        assertEquals("500", e.detail)
    }

    @Test
    fun aRenamedRepositoryIsFollowedAndItsDownloadsVerifiedAsBefore() {
        val moved = "https://api.github.com/repositories/42/releases/latest"
        http.redirect(UpdateSource.LATEST_RELEASE_URL, moved, status = 301)
        http.text(moved, releaseJson(apkSize = apkBytes.size.toLong()).replace("github.com/namanwtf/kaon/", "github.com/newowner/kaon-keyboard/"))
        val offer = assertIs<CheckResult.Available>(engine().check()).offer
        assertTrue(offer.apk.url.startsWith("https://github.com/newowner/kaon-keyboard/releases/download/"))
        http.text(offer.checksums.url, "$apkHash  kaon-0.1.3-arm64-v8a.apk\n")
        http.routes[offer.apk.url] = FakeHttp.Reply(body = apkBytes)
        val verified = engine().download(offer, CancelToken()) { _, _ -> }
        assertTrue(verified.file.isFile)
    }

    @Test
    fun aReleaseWithoutAnApkForThePhoneOrWithoutChecksumsIsReportedAtCheckTime() {
        serveRelease()
        // the universal APK is there, so even an unknown ABI gets an offer
        assertEquals("kaon-0.1.3-universal.apk", assertIs<CheckResult.Available>(engine(app(abis = listOf("riscv64"))).check()).offer.apk.name)
        serveRelease(releaseJson().replace("kaon-0.1.3-universal.apk", "other.bin").replace("kaon-0.1.3-arm64-v8a.apk", "other2.bin"))
        assertEquals(ErrorKind.NO_MATCHING_APK, assertFailsWith<UpdateException> { engine(app(abis = listOf("riscv64"))).check() }.error.kind)
        serveRelease(releaseJson().replace("SHA256SUMS.txt", "SUMS.txt"))
        assertEquals(ErrorKind.NO_CHECKSUM, assertFailsWith<UpdateException> { engine().check() }.error.kind)
    }

    @Test
    fun aNewerAddonIsMentionedOnlyWhenOneIsInstalledAndOlder() {
        serveRelease()
        assertEquals("0.1.3", assertIs<CheckResult.Available>(engine(app(voice = "0.1.2")).check()).offer.newerVoiceAddon.toString())
        assertNull(assertIs<CheckResult.Available>(engine(app(voice = "0.1.3")).check()).offer.newerVoiceAddon)
        assertNull(assertIs<CheckResult.Available>(engine(app(voice = null)).check()).offer.newerVoiceAddon, "no add-on installed: nothing to update")
        assertNull(assertIs<CheckResult.Available>(engine(app(voice = "garbage")).check()).offer.newerVoiceAddon)
    }

    @Test
    fun aVerifiedDownloadIsReturnedAndKept() {
        val e = engine()
        val o = offer(e)
        serveFiles()
        val progress = ArrayList<Long>()
        val verified = e.download(o, CancelToken()) { d, _ -> progress += d }
        val f = verified.file
        assertEquals(File(work, UpdateEngine.APK_FILE), f)
        assertEquals(Checksums.sha256(f).lowercase(), verified.sha256, "the digest handed on is the one of the verified bytes")
        assertTrue(f.readBytes().contentEquals(apkBytes))
        assertEquals(apkBytes.size.toLong(), progress.last())
        assertEquals(listOf(UpdateEngine.APK_FILE), work.list()!!.toList())
        assertEquals(listOf(SUMS_URL, APK_URL), http.requests.drop(1).map { it.first }, "checksums first, then the APK, nothing else")
    }

    @Test
    fun aChecksumMismatchDeletesTheFile() {
        val e = engine()
        val o = offer(e)
        serveFiles(hash = "f".repeat(64))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertEquals(emptyList(), work.list()!!.toList())
    }

    @Test
    fun anApkWithoutAChecksumEntryIsNotDownloaded() {
        val e = engine()
        val o = offer(e)
        http.text(SUMS_URL, "${apkHash}  some-other.apk\n")
        http.routes[APK_URL] = FakeHttp.Reply(body = apkBytes)
        assertEquals(ErrorKind.NO_CHECKSUM, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertTrue(http.requests.none { it.first == APK_URL }, "the APK is not even requested")
    }

    @Test
    fun theDownloadedApkMustBeThisPackageNewerAndSignedByTheSameKeys() {
        for ((facts, kind) in listOf(
            ApkFacts("io.github.namanwtf.kaon.voice", 103, setOf("aa")) to ErrorKind.WRONG_PACKAGE,
            ApkFacts(InstalledApp.RELEASE_PACKAGE, 102, setOf("aa")) to ErrorKind.NOT_NEWER,
            ApkFacts(InstalledApp.RELEASE_PACKAGE, 103, setOf("bb")) to ErrorKind.SIGNER_MISMATCH,
            ApkFacts(InstalledApp.RELEASE_PACKAGE, 103, setOf("aa", "bb")) to ErrorKind.SIGNER_MISMATCH,
            null to ErrorKind.UNREADABLE_APK,
        )) {
            inspected = facts
            val e = engine()
            val o = offer(e)
            serveFiles()
            assertEquals(kind, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
            assertEquals(emptyList(), work.list()!!.toList(), "the file is deleted: $kind")
        }
    }

    @Test
    fun aDebugOrQaBuildNeverDownloads() {
        val e = engine(app(pkg = "io.github.namanwtf.kaon.debug"))
        val o = offer(e)
        serveFiles()
        assertEquals(ErrorKind.TEST_BUILD, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertTrue(http.requests.drop(1).isEmpty())
    }

    @Test
    fun aNewDownloadStartsFromACleanDirectory() {
        val e = engine()
        val o = offer(e)
        serveFiles()
        work.resolve("old.apk").writeText("stale")
        e.download(o, CancelToken()) { _, _ -> }
        assertEquals(listOf(UpdateEngine.APK_FILE), work.list()!!.toList())
        e.clean()
        assertEquals(emptyList(), work.list()!!.toList())
    }

    @Test
    fun cancelDuringTheDownloadLeavesNothing() {
        val e = engine()
        val o = offer(e)
        serveFiles()
        val token = CancelToken()
        assertEquals(ErrorKind.CANCELLED, assertFailsWith<UpdateException> { e.download(o, token) { _, _ -> token.cancel() } }.error.kind)
        assertEquals(emptyList(), work.list()!!.toList())
        assertNotNull(token)
    }
}
