package io.github.namanwtf.kaon.updater

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The same engine run for the Kaon Voice add-on (docs/UPDATES.md, "The add-on"): the asset is chosen by the add-on's own
 * version and the phone's ABIs, and the download is accepted only for the add-on's package, a higher version code than the
 * installed add-on (or no add-on at all) and exactly the keyboard's signing certificates.
 */
class AddonTargetTest {
    private val http = FakeHttp()
    private val work = tempDir("addon-work")
    private val apkBytes = "addon-apk-bytes".toByteArray()
    private val apkHash = Checksums.sha256(apkBytes.inputStream())
    private val keyboardSigners = setOf("aa")
    private val addonUrl = "https://github.com/namanwtf/kaon/releases/download/v0.1.6/kaon-voice-0.1.5-arm64-v8a.apk"
    private val sumsUrl = "https://github.com/namanwtf/kaon/releases/download/v0.1.6/SHA256SUMS.txt"

    private fun context(
        installed: ApkFacts? = null,
        versionName: String? = installed?.let { "0.1.4" },
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
        canInstall: Boolean = true,
        trusted: Set<String> = keyboardSigners,
    ) = UpdateContext(UpdateTarget.VOICE, installed, versionName, trusted, abis, canInstall)

    private var inspected: ApkFacts? = ApkFacts(UpdateTarget.VOICE.packageName, 105, keyboardSigners)
    private fun engine(c: UpdateContext = context()) = UpdateEngine(Fetcher(http), c, { inspected }, work)

    /** A 0.1.6 keyboard release that carries the add-on 0.1.5 (the add-on's own version is older than the release's). */
    private fun releaseJson(vararg names: String, tag: String = "v0.1.6", size: Long = apkBytes.size.toLong()): String {
        val assets = names.joinToString(",") {
            """{"name":"$it","state":"uploaded","size":$size,"browser_download_url":"https://github.com/namanwtf/kaon/releases/download/$tag/$it"}"""
        }
        return """{"tag_name":"$tag","html_url":"https://github.com/namanwtf/kaon/releases/tag/$tag","assets":[$assets]}"""
    }

    private val usual = arrayOf(
        "kaon-0.1.6-arm64-v8a.apk", "kaon-0.1.6-universal.apk", "kaon-voice-0.1.5-arm64-v8a.apk", "kaon-voice-0.1.5-armeabi-v7a.apk",
        "kaon-voice-0.1.5-universal.apk", "SHA256SUMS.txt",
    )

    private fun serveRelease(json: String = releaseJson(*usual)) = http.text(UpdateSource.LATEST_RELEASE_URL, json)
    private fun serveFiles(hash: String = apkHash) {
        http.text(sumsUrl, "$hash  kaon-voice-0.1.5-arm64-v8a.apk\n${"0".repeat(64)}  kaon-0.1.6-arm64-v8a.apk\n")
        http.routes[addonUrl] = FakeHttp.Reply(body = apkBytes)
    }

    private fun offer(e: UpdateEngine = engine()): UpdateOffer {
        serveRelease()
        return assertIs<CheckResult.Available>(e.check()).offer
    }

    @Test
    fun theAddonIsChosenByItsOwnVersionNotTheReleasesAndByTheFirstAbiThePhonePrefers() {
        serveRelease()
        val o = assertIs<CheckResult.Available>(engine().check()).offer
        assertEquals("kaon-voice-0.1.5-arm64-v8a.apk", o.apk.name)
        assertEquals("0.1.5", o.version.toString())
        assertEquals("0.1.6", o.release.version.toString())
        assertEquals(UpdateTarget.VOICE, o.target)
        assertNull(o.newerVoiceAddon)
        assertEquals(1, http.requests.size, "a check is exactly one request")
        val second = assertIs<CheckResult.Available>(engine(context(abis = listOf("armeabi-v7a"))).check()).offer
        assertEquals("kaon-voice-0.1.5-armeabi-v7a.apk", second.apk.name)
    }

    @Test
    fun anAbiThePhoneHasNoFileForFallsBackToTheUniversalApkAndThenToAClearError() {
        serveRelease()
        assertEquals("kaon-voice-0.1.5-universal.apk", assertIs<CheckResult.Available>(engine(context(abis = listOf("riscv64"))).check()).offer.apk.name)
        serveRelease(releaseJson("kaon-voice-0.1.5-arm64-v8a.apk", "SHA256SUMS.txt"))
        assertEquals(ErrorKind.NO_MATCHING_APK, assertFailsWith<UpdateException> { engine(context(abis = listOf("x86_64"))).check() }.error.kind)
    }

    @Test
    fun theKeyboardsFilesAreNeverTakenForTheAddonAndTheOtherWayRound() {
        serveRelease(releaseJson("kaon-0.1.6-arm64-v8a.apk", "kaon-0.1.6-universal.apk", "SHA256SUMS.txt"))
        assertEquals(ErrorKind.NO_ADDON, assertFailsWith<UpdateException> { engine().check() }.error.kind)
        serveRelease(releaseJson("kaon-voice-0.1.5-arm64-v8a.apk", "SHA256SUMS.txt"))
        val kb = UpdateEngine(Fetcher(http), InstalledApp(ApkFacts(InstalledApp.RELEASE_PACKAGE, 100, keyboardSigners), "0.1.0", listOf("arm64-v8a")), { null }, work)
        assertEquals(ErrorKind.NO_MATCHING_APK, assertFailsWith<UpdateException> { kb.check() }.error.kind)
    }

    @Test
    fun theNewestAddonVersionWinsAndAPreReleaseOrBadNameNeverDoes() {
        serveRelease(releaseJson("kaon-voice-0.1.4-arm64-v8a.apk", "kaon-voice-0.1.5-universal.apk", "kaon-voice-0.2.0-rc1-arm64-v8a.apk", "kaon-voice-x-arm64-v8a.apk", "SHA256SUMS.txt"))
        // 0.1.5 is the newest stable one, and it has only a universal file: an older arm64 file does not stand in for it
        assertEquals("kaon-voice-0.1.5-universal.apk", assertIs<CheckResult.Available>(engine().check()).offer.apk.name)
    }

    @Test
    fun anAddonThatIsAbsentGetsTheOfferAndOneThatIsCurrentOrNewerDoesNot() {
        serveRelease()
        assertIs<CheckResult.Available>(engine(context(installed = null)).check())
        val have = ApkFacts(UpdateTarget.VOICE.packageName, 104, keyboardSigners)
        assertIs<CheckResult.Available>(engine(context(have, "0.1.4")).check())
        val same = assertIs<CheckResult.UpToDate>(engine(context(have, "0.1.5")).check())
        assertEquals("0.1.5", same.latest.toString())
        assertIs<CheckResult.UpToDate>(engine(context(have, "0.2.0")).check(), "never a downgrade")
        // a version name the engine cannot read does not block the offer: the version code decides at download
        assertIs<CheckResult.Available>(engine(context(have, "garbage")).check())
    }

    @Test
    fun aVerifiedAddonDownloadIsReturnedUnderItsOwnFileName() {
        val e = engine()
        val o = offer(e)
        serveFiles()
        val steps = ArrayList<String>()
        val v = e.download(o, CancelToken(), verifying = { steps += "verifying" }) { _, _ -> if (steps.isEmpty()) steps += "progress" }
        assertEquals(File(work, "kaon-voice-update.apk"), v.file)
        assertEquals(apkHash, v.sha256)
        assertEquals(listOf("progress", "verifying"), steps.distinct(), "progress first, then the checks")
        assertEquals(listOf(sumsUrl, addonUrl), http.requests.drop(1).map { it.first }, "checksums first, then the add-on, nothing else")
    }

    @Test
    fun aChecksumMismatchDeletesTheAddon() {
        val e = engine()
        val o = offer(e)
        serveFiles(hash = "e".repeat(64))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertEquals(emptyList(), work.list()!!.toList())
    }

    @Test
    fun theAddonMustBeTheAddonsPackageNewerThanTheInstalledOneAndSignedLikeTheKeyboard() {
        val have = ApkFacts(UpdateTarget.VOICE.packageName, 104, keyboardSigners)
        for ((facts, installed, kind) in listOf(
            Triple(ApkFacts(InstalledApp.RELEASE_PACKAGE, 105, keyboardSigners), null, ErrorKind.WRONG_PACKAGE), // the keyboard's own package
            Triple(ApkFacts(UpdateTarget.VOICE.packageName + ".debug", 105, keyboardSigners), null, ErrorKind.WRONG_PACKAGE),
            Triple(ApkFacts(UpdateTarget.VOICE.packageName, 104, keyboardSigners), have, ErrorKind.NOT_NEWER),
            Triple(ApkFacts(UpdateTarget.VOICE.packageName, 103, keyboardSigners), have, ErrorKind.NOT_NEWER),
            Triple(ApkFacts(UpdateTarget.VOICE.packageName, 105, setOf("bb")), null, ErrorKind.SIGNER_MISMATCH),
            Triple(ApkFacts(UpdateTarget.VOICE.packageName, 105, setOf("aa", "bb")), null, ErrorKind.SIGNER_MISMATCH),
            Triple(null, null, ErrorKind.UNREADABLE_APK),
        )) {
            inspected = facts
            val e = engine(context(installed))
            val o = offer(e)
            serveFiles()
            assertEquals(kind, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind, "$facts over $installed")
            assertEquals(emptyList(), work.list()!!.toList(), "the file is deleted: $kind")
        }
    }

    @Test
    fun anAddonWithNoInstalledCopyMayHaveAnyVersionCode() {
        inspected = ApkFacts(UpdateTarget.VOICE.packageName, 1, keyboardSigners)
        val e = engine()
        val o = offer(e)
        serveFiles()
        assertEquals(apkHash, e.download(o, CancelToken()) { _, _ -> }.sha256)
    }

    @Test
    fun anInstalledAddonSignedWithAnotherKeyIsRefusedBeforeAnyRequest() {
        val old = ApkFacts(UpdateTarget.VOICE.packageName, 104, setOf("old-key"))
        val e = engine(context(old))
        serveRelease()
        assertEquals(ErrorKind.ADDON_SIGNER_DIFFERS, assertFailsWith<UpdateException> { e.check() }.error.kind)
        assertTrue(http.requests.isEmpty(), "uninstalling comes first; nothing is asked of GitHub")
        // and the download repeats the check: the add-on may have been replaced since the offer
        val o = offer(engine(context(null)))
        assertEquals(ErrorKind.ADDON_SIGNER_DIFFERS, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertTrue(http.requests.size == 1, "only the check above went out")
    }

    @Test
    fun theKeyboardsOwnSignersMustBeKnownOrNothingIsAccepted() {
        val e = engine(context(trusted = emptySet()))
        val o = offer(e)
        serveFiles()
        assertEquals(ErrorKind.SIGNER_MISMATCH, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
    }

    @Test
    fun aTestBuildNeverDownloadsTheAddon() {
        val e = engine(context(canInstall = false))
        val o = offer(e)
        serveFiles()
        assertEquals(ErrorKind.TEST_BUILD, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind)
        assertEquals(1, http.requests.size, "no request after the check")
    }

    @Test
    fun theSizeCapIsTheAddonsOwnAndStillABound() {
        // a 60 MB add-on is far under the cap; a file above it is stopped
        assertTrue(UpdateTarget.VOICE.maxApkBytes in (70L * 1024 * 1024)..(256L * 1024 * 1024), "the add-on's cap is generous but bounded")
        assertTrue(UpdateTarget.KEYBOARD.maxApkBytes < UpdateTarget.VOICE.maxApkBytes)
        val e = engine()
        serveRelease(releaseJson(*usual, size = UpdateTarget.VOICE.maxApkBytes + 1))
        val o = assertIs<CheckResult.Available>(e.check()).offer
        http.text(sumsUrl, "$apkHash  kaon-voice-0.1.5-arm64-v8a.apk\n")
        http.routes[addonUrl] = FakeHttp.Reply(body = apkBytes)
        assertEquals(ErrorKind.TOO_LARGE, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind, "a release that lists more than the cap")
        assertEquals(emptyList(), work.list()!!.toList())
        // and a body that grows past the cap although the release listed less
        val big = UpdateTarget.VOICE.maxApkBytes + 10
        serveRelease()
        val o2 = assertIs<CheckResult.Available>(e.check()).offer
        http.routes[addonUrl] = FakeHttp.Reply(contentLength = -1, bodyFactory = { zeros(big) })
        assertEquals(ErrorKind.TOO_LARGE, assertFailsWith<UpdateException> { e.download(o2, CancelToken()) { _, _ -> } }.error.kind)
        assertEquals(emptyList(), work.list()!!.toList())
    }

    private fun zeros(n: Long) = object : java.io.InputStream() {
        private var left = n
        override fun read(): Int = if (left-- > 0) 0 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val k = minOf(len.toLong(), left).toInt()
            left -= k
            return k
        }
    }

    @Test
    fun aRedirectOfTheAddonToAnotherHostPlainHttpOrAnotherPortIsRefusedAndLeavesNothing() {
        for (to in listOf("https://evil.example/kaon-voice.apk", "http://github.com/x.apk", "https://github.com:8443/x.apk", "https://user@github.com/x.apk")) {
            val e = engine()
            val o = offer(e)
            serveFiles()
            http.redirect(addonUrl, to)
            assertEquals(ErrorKind.REDIRECT_REFUSED, assertFailsWith<UpdateException> { e.download(o, CancelToken()) { _, _ -> } }.error.kind, to)
            assertEquals(emptyList(), work.list()!!.toList())
            assertTrue(http.requests.none { it.first == to }, "never requested: $to")
        }
        // and the allowed hop of GitHub's own (release-assets host) still works for the add-on
        val e = engine()
        val o = offer(e)
        serveFiles()
        http.redirect(addonUrl, "https://release-assets.githubusercontent.com/x/kaon-voice.apk")
        http.routes["https://release-assets.githubusercontent.com/x/kaon-voice.apk"] = FakeHttp.Reply(body = apkBytes)
        assertEquals(apkHash, e.download(o, CancelToken()) { _, _ -> }.sha256)
    }

    @Test
    fun anOfferForTheOtherTargetIsRefused() {
        val kbOffer = run {
            serveRelease(releaseJson("kaon-0.1.6-arm64-v8a.apk", "SHA256SUMS.txt"))
            val kb = UpdateEngine(Fetcher(http), InstalledApp(ApkFacts(InstalledApp.RELEASE_PACKAGE, 100, keyboardSigners), "0.1.0", listOf("arm64-v8a")), { null }, work)
            assertIs<CheckResult.Available>(kb.check()).offer
        }
        assertEquals(ErrorKind.BAD_RESPONSE, assertFailsWith<UpdateException> { engine().download(kbOffer, CancelToken()) { _, _ -> } }.error.kind)
    }

    @Test
    fun theAddonsPackageNameIsTheOneInItsBuildFile() {
        val root = File(System.getProperty("kaon.rootDir") ?: error("kaon.rootDir is not set"))
        val gradle = File(root, "voice/build.gradle.kts").readText()
        val id = Regex("""applicationId = "([^"]+)"""").find(gradle)!!.groupValues[1]
        assertEquals(id, UpdateTarget.VOICE.packageName)
        val kb = Regex("""applicationId = "([^"]+)"""").find(File(root, "app/build.gradle.kts").readText())!!.groupValues[1]
        assertEquals(kb, UpdateTarget.KEYBOARD.packageName)
        assertEquals(kb, InstalledApp.RELEASE_PACKAGE)
    }

    @Test
    fun hostsAreTheSameAsForTheKeyboardAndTheFileNamesAreFixedPatterns() {
        // the add-on needs no host of its own: its files are release assets of the same repository
        assertTrue(HostPolicy.GITHUB.allows(addonUrl))
        assertEquals("kaon-voice", UpdateTarget.VOICE.assetPrefix)
        assertEquals("kaon", UpdateTarget.KEYBOARD.assetPrefix)
        assertTrue(UpdateTarget.VOICE.workFileName != UpdateTarget.KEYBOARD.workFileName)
    }
}
