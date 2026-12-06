package io.github.namanwtf.kaon.updates

import android.content.Intent
import io.github.namanwtf.kaon.updater.ApkFacts
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.UpdateContext
import io.github.namanwtf.kaon.updater.UpdateEngine
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UpdateTarget
import io.github.namanwtf.kaon.updater.VerifiedApk
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The controller in add-on mode (Settings, Voice typing): one tap on download goes from the question to GitHub through the
 * download and the checks to Android's installer, and the states a screen shows along the way. Fakes for the network and the
 * installer, a manual executor; the engine itself is covered by :updater's AddonTargetTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AddonControllerTest {
    private val apkBytes = "addon-bytes".toByteArray()
    private val apkHash = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
    private val base = "https://github.com/namanwtf/kaon/releases/download/v0.1.6/"
    private val routes = HashMap<String, ByteArray>()
    private val requested = ArrayList<String>()
    private val work = java.nio.file.Files.createTempDirectory("addon").toFile()
    private var inspected: ApkFacts? = ApkFacts(UpdateTarget.VOICE.packageName, 106, setOf("aa"))
    private val executor = ManualExecutor()
    private val installer = FakeInstaller()
    private var installedCount = 0

    // hooks that let a test press Cancel at an exact moment of the chain
    private var onGet: (String) -> Unit = {}
    private var afterMain: (UpdateController) -> Unit = {}
    private var onInspect: () -> Unit = {}

    private class ManualExecutor : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.add(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private class FakeInstaller : InstallerGateway {
        var allowed = true
        var installed: File? = null
        var listener: ((InstallEvent) -> Unit)? = null
        var opened = 0
        var cancelled = 0
        var permissionScreens = 0
        override fun canInstall() = allowed
        override fun permissionScreen(): Intent { permissionScreens++; return Intent("fake.PERMISSION") }
        override fun install(apk: VerifiedApk, cancelled: () -> Boolean, onEvent: (InstallEvent) -> Unit) {
            installed = apk.file
            listener = onEvent
        }
        override fun cancel() { cancelled++ }
        override fun openConfirmation(confirm: Intent): Boolean { opened++; return true }
    }

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            onGet(url)
            val body = routes[url]
            return object : HttpResponse {
                override val status = if (body == null) 404 else 200
                override val contentLength = body?.size?.toLong() ?: 0
                override fun header(name: String): String? = null
                override val body: InputStream get() = ByteArrayInputStream(body ?: ByteArray(0))
                override fun close() {}
            }
        }
    }

    private fun release(vararg extra: String) = """{"tag_name":"v0.1.6","html_url":"https://github.com/namanwtf/kaon/releases/tag/v0.1.6","assets":[
        {"name":"kaon-voice-0.1.5-arm64-v8a.apk","browser_download_url":"${base}kaon-voice-0.1.5-arm64-v8a.apk","size":${apkBytes.size}},
        {"name":"kaon-0.1.6-arm64-v8a.apk","browser_download_url":"${base}kaon-0.1.6-arm64-v8a.apk","size":5},
        {"name":"SHA256SUMS.txt","browser_download_url":"${base}SHA256SUMS.txt","size":90}${extra.joinToString("") { ",$it" }}]}"""

    init {
        routes["https://api.github.com/repos/namanwtf/kaon/releases/latest"] = release().toByteArray()
        routes[base + "SHA256SUMS.txt"] = "$apkHash  kaon-voice-0.1.5-arm64-v8a.apk\n".toByteArray()
        routes[base + "kaon-voice-0.1.5-arm64-v8a.apk"] = apkBytes
    }

    private fun controller(
        installedAddon: ApkFacts? = null,
        versionName: String? = installedAddon?.let { "0.1.4" },
        canSelfUpdate: Boolean = true,
    ): UpdateController {
        val context = UpdateContext(UpdateTarget.VOICE, installedAddon, versionName, setOf("aa"), listOf("arm64-v8a"), canSelfUpdate)
        lateinit var self: UpdateController
        self = UpdateController(
            uiPrefs = null,
            engineFactory = { UpdateEngine(Fetcher(http), context, { onInspect(); inspected }, work) },
            installer = installer,
            background = executor,
            onMain = { it(); afterMain(self) },
            launch = { true },
            canSelfUpdate = canSelfUpdate,
            chain = true,
        )
        self.onInstalled = { installedCount++ }
        return self
    }

    private val sums = base + "SHA256SUMS.txt"
    private val apkUrl = base + "kaon-voice-0.1.5-arm64-v8a.apk"

    @Test
    fun nothingIsRequestedUntilTheTap() {
        val c = controller()
        assertEquals(UpdateState.Idle, c.state)
        assertTrue(executor.queue.isEmpty() && requested.isEmpty())
    }

    @Test
    fun oneTapGoesFromTheQuestionThroughTheChecksToTheInstaller() {
        val c = controller()
        c.download()
        assertEquals(UpdateState.Checking, c.state)
        executor.runAll() // the check, then (posted by it) the download
        val ready = c.state
        assertEquals(listOf("https://api.github.com/repos/namanwtf/kaon/releases/latest", sums, apkUrl), requested, "release, checksums, add-on, nothing else")
        // the controller moved on to the installer by itself, which has the verified file; Android's confirmation is the last word
        assertIs<UpdateState.Installing>(ready)
        assertEquals(File(work, "kaon-voice-update.apk"), installer.installed)
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        assertIs<UpdateState.WaitingForConfirmation>(c.state)
        assertEquals(1, installer.opened)
        installer.listener!!(InstallEvent.Success)
        assertEquals(UpdateState.Idle, c.state)
        assertEquals(1, installedCount, "the screen is told to read the add-on's state again")
        assertFalse(File(work, "kaon-voice-update.apk").exists(), "the file is deleted once the installer has taken it")
    }

    @Test
    fun theStatesOnTheWayAreAskingDownloadingVerifyingInstalling() {
        val history = ArrayList<String>()
        lateinit var c: UpdateController
        val context = UpdateContext(UpdateTarget.VOICE, null, null, setOf("aa"), listOf("arm64-v8a"), true)
        c = UpdateController(
            uiPrefs = null,
            engineFactory = { UpdateEngine(Fetcher(http), context, { inspected }, work) },
            installer = installer,
            background = executor,
            onMain = { it(); history += c.state::class.simpleName!! },
            launch = { true },
            canSelfUpdate = true,
            chain = true,
        )
        c.download()
        executor.runAll()
        val distinct = history.fold(ArrayList<String>()) { acc, n -> if (acc.lastOrNull() != n) acc.add(n); acc }
        assertEquals(listOf("Available", "Downloading", "Verifying", "Ready", "Installing"), distinct)
        assertTrue(UpdateState.Verifying(assertIs<UpdateState.Installing>(c.state).offer).busy, "verifying counts as busy: a second tap does nothing")
    }

    @Test
    fun aMissingInstallPermissionOpensTheSystemScreenAndWaitsForTheTap() {
        installer.allowed = false
        val c = controller()
        c.download(); executor.runAll()
        assertIs<UpdateState.NeedsInstallPermission>(c.state)
        assertEquals(1, installer.permissionScreens)
        assertNull(installer.installed)
        installer.allowed = true
        c.install()
        executor.runAll()
        assertIs<UpdateState.Installing>(c.state)
    }

    @Test
    fun cancelDuringTheDownloadGoesBackToTheStartWithNothingLeftAndNothingStartsAfterwards() {
        val c = controller()
        onGet = { url -> if (url == apkUrl) c.cancel() } // Cancel arrives while the add-on is being fetched
        c.download(); executor.runAll()
        assertEquals(UpdateState.Idle, c.state)
        assertNull(installer.installed, "the installer is never reached")
        assertEquals(emptyList(), work.list()!!.toList(), "no file, no .part")
        assertTrue(executor.queue.isEmpty())
    }

    @Test
    fun cancelAtTheLateAnswerOfTheCheckEndsTheChainAtTheStart() {
        val c = controller()
        // the answer is in (the engine has returned), and Cancel comes before the chain posts its next step
        afterMain = { self -> if (self.state is UpdateState.Idle || self.state is UpdateState.Available) self.cancel() }
        c.download(); executor.runAll()
        assertTrue(c.state is UpdateState.Idle || c.state is UpdateState.Available, "no download started: ${c.state}")
        assertEquals(listOf("https://api.github.com/repos/namanwtf/kaon/releases/latest"), requested, "only the question went out")
        assertNull(installer.installed)
    }

    @Test
    fun cancelWhileVerifyingNeverReachesTheInstaller() {
        val c = controller()
        onInspect = { c.cancel() } // the file is complete and its package is being read
        c.download(); executor.runAll()
        assertNull(installer.installed, "a cancelled attempt does not install")
        assertFalse(c.state is UpdateState.Installing || c.state is UpdateState.WaitingForConfirmation, "${c.state}")
        assertTrue(executor.queue.isEmpty())
    }

    @Test
    fun cancelOnceTheFileIsReadyNeverReachesTheInstaller() {
        val c = controller()
        afterMain = { self -> if (self.state is UpdateState.Ready) self.cancel() }
        c.download(); executor.runAll()
        assertNull(installer.installed)
        assertIs<UpdateState.Ready>(c.state) // verified and kept for a deliberate Install tap, or deleted with "Delete download"
        c.dismiss()
        assertEquals(UpdateState.Idle, c.state)
        assertEquals(emptyList(), work.list()!!.toList())
    }

    @Test
    fun cancelDuringTheCheckGoesBackToTheStartWithoutADownload() {
        val c = controller()
        onGet = { c.cancel() }
        c.download(); executor.runAll()
        assertEquals(UpdateState.Idle, c.state)
        assertEquals(1, requested.size)
    }

    @Test
    fun theKeyboardsControllerAndTheAddonsRunAtOnceWithoutSharingAnything() {
        val kbBytes = "kb-bytes".toByteArray()
        val kbHash = MessageDigest.getInstance("SHA-256").digest(kbBytes).joinToString("") { "%02x".format(it) }
        routes[sums] = "$apkHash  kaon-voice-0.1.5-arm64-v8a.apk\n$kbHash  kaon-0.1.6-arm64-v8a.apk\n".toByteArray()
        routes[base + "kaon-0.1.6-arm64-v8a.apk"] = kbBytes
        routes["https://api.github.com/repos/namanwtf/kaon/releases/latest"] = release().replace("\"size\":5", "\"size\":${kbBytes.size}").toByteArray()
        val kbWork = java.nio.file.Files.createTempDirectory("kb").toFile()
        val kbExecutor = ManualExecutor()
        val kbInstaller = FakeInstaller()
        val kbApp = io.github.namanwtf.kaon.updater.InstalledApp(ApkFacts(io.github.namanwtf.kaon.updater.InstalledApp.RELEASE_PACKAGE, 100, setOf("aa")), "0.1.0", listOf("arm64-v8a"))
        val kb = UpdateController(
            uiPrefs = null,
            engineFactory = { UpdateEngine(Fetcher(http), kbApp, { ApkFacts(kbApp.facts.packageName, 106, setOf("aa")) }, kbWork) },
            installer = kbInstaller, background = kbExecutor, onMain = { it() }, launch = { true }, canSelfUpdate = true,
        )
        val addon = controller()

        kb.check(); kbExecutor.runAll()
        assertIs<UpdateState.Available>(kb.state)
        kb.download() // queued, not run yet
        addon.download(); executor.runAll()
        assertIs<UpdateState.Installing>(addon.state)
        kbExecutor.runAll()
        assertIs<UpdateState.Ready>(kb.state, "the keyboard's own flow went on by its own taps, untouched by the add-on's")
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        assertIs<UpdateState.WaitingForConfirmation>(addon.state)
        assertIs<UpdateState.Ready>(kb.state, "a result of the add-on's session does not touch the keyboard's state")

        assertEquals(File(work, "kaon-voice-update.apk"), installer.installed)
        assertEquals(File(kbWork, "kaon-update.apk"), (kb.state as UpdateState.Ready).file)
        assertTrue(File(work, "kaon-voice-update.apk").isFile && File(kbWork, "kaon-update.apk").isFile)
        kb.cleanLeftovers() // keeps a verified download, and in any case only ever looks in its own folder
        kbExecutor.runAll()
        assertTrue(File(work, "kaon-voice-update.apk").isFile, "the keyboard's cleanup never touches the add-on's folder")
        kb.dismiss()
        assertTrue(File(work, "kaon-voice-update.apk").isFile)
        assertNull(kbInstaller.installed)
        assertTrue(work != kbWork)
    }

    @Test
    fun aRecreatedScreensHookReplacesTheOldOneAndTheOldOneCannotClearIt() {
        val c = controller()
        var first = 0
        var second = 0
        val oldHook: () -> Unit = { first++ }
        val newHook: () -> Unit = { second++ }
        c.onInstalled = oldHook
        // fold: the new activity sets its hook, then (in either order) the old one is destroyed
        c.onInstalled = newHook
        c.clearInstalledHook(oldHook)
        c.download(); executor.runAll()
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        installer.listener!!(InstallEvent.Success)
        assertEquals(0, first)
        assertEquals(1, second, "the install finished after the screen was recreated and the live screen heard it")
        c.clearInstalledHook(newHook)
        assertNull(c.onInstalled)
    }

    @Test
    fun theInstallerSayingNoOrDismissingGoesBackToTheStartNotToAnOffer() {
        val c = controller()
        c.download(); executor.runAll()
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        installer.listener!!(InstallEvent.Aborted)
        assertEquals(UpdateState.Idle, c.state)
        assertFalse(File(work, "kaon-voice-update.apk").exists())

        val d = controller()
        d.download(); executor.runAll()
        d.dismiss()
        assertEquals(UpdateState.Idle, d.state)
        assertEquals(1, installer.cancelled)
        assertFalse(File(work, "kaon-voice-update.apk").exists())
    }

    @Test
    fun aFailureKeepsTheOfferForARetryAndNothingStaysOnDisk() {
        routes[apkUrl] = "tampered!!!".toByteArray() // not the published checksum
        val c = controller()
        c.download(); executor.runAll()
        val failed = assertIs<UpdateState.Failed>(c.state)
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, failed.error.kind)
        assertEquals(emptyList(), work.list()!!.toList())
        routes[apkUrl] = apkBytes
        c.download(); executor.runAll() // retry with the offer: no second question to GitHub
        assertIs<UpdateState.Installing>(c.state)
        assertEquals(1, requested.count { it.startsWith("https://api.github.com") })
    }

    @Test
    fun aCheckFailureWithoutAnOfferStartsTheWholeChainAgain() {
        routes.remove("https://api.github.com/repos/namanwtf/kaon/releases/latest")
        val c = controller()
        c.download(); executor.runAll()
        assertIs<UpdateState.Failed>(c.state)
        routes["https://api.github.com/repos/namanwtf/kaon/releases/latest"] = release().toByteArray()
        c.download(); executor.runAll()
        assertIs<UpdateState.Installing>(c.state)
    }

    @Test
    fun anInstalledAddonChecksFirstAndUpdatesOnASecondTap() {
        val have = ApkFacts(UpdateTarget.VOICE.packageName, 104, setOf("aa"))
        val c = controller(have)
        c.check(); executor.runAll()
        val offer = assertIs<UpdateState.Available>(c.state).offer
        assertEquals(1, requested.size, "the question to GitHub only; the add-on is not downloaded before the second tap")
        c.download(); executor.runAll()
        assertIs<UpdateState.Installing>(c.state)
        assertEquals(offer.apk.name, "kaon-voice-0.1.5-arm64-v8a.apk")
    }

    @Test
    fun anInstalledCurrentAddonIsUpToDate() {
        val have = ApkFacts(UpdateTarget.VOICE.packageName, 105, setOf("aa"))
        val c = controller(have, versionName = "0.1.5")
        c.check(); executor.runAll()
        assertEquals(UpdateState.UpToDate("0.1.5"), c.state)
    }

    @Test
    fun anAddonSignedWithAnotherKeyIsExplainedBeforeAnyRequest() {
        val old = ApkFacts(UpdateTarget.VOICE.packageName, 104, setOf("old-key"))
        val c = controller(old)
        c.check(); executor.runAll()
        assertEquals(ErrorKind.ADDON_SIGNER_DIFFERS, assertIs<UpdateState.Failed>(c.state).error.kind)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun aTestBuildSaysSoWithoutAnyRequest() {
        val c = controller(canSelfUpdate = false)
        c.download(); executor.runAll()
        assertEquals(ErrorKind.TEST_BUILD, assertIs<UpdateState.Failed>(c.state).error.kind)
        assertTrue(requested.isEmpty() && executor.queue.isEmpty())
    }

    @Test
    fun theStateLivesInTheControllerSoItSurvivesTheScreenBeingRecreated() {
        // fold, unfold, rotation: the activity is recreated, the process singleton is not; what the screen reads is its state
        val c = controller()
        c.download(); executor.runAll()
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        assertIs<UpdateState.WaitingForConfirmation>(c.state)
        // a recreated screen reads the same object again and can reopen the installer's prompt
        c.reopenConfirmation()
        assertEquals(2, installer.opened)
    }

    @Test
    fun theAddonPackageNameMatchesTheOneTheKeyboardsClientLooksFor() {
        assertEquals(VoiceProtocol.ADDON_PACKAGE, UpdateTarget.VOICE.packageName)
    }

    @Test
    fun cleanLeftoversDeletesOnlyTheAddonsOwnFolder() {
        File(work, "kaon-voice-update.apk").writeText("stale")
        val c = controller()
        c.cleanLeftovers(); executor.runAll()
        assertEquals(emptyList(), work.list()!!.toList())
    }
}
