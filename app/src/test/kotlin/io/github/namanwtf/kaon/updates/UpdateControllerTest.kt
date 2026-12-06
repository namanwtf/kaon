package io.github.namanwtf.kaon.updates

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.updater.ApkFacts
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.InstalledApp
import io.github.namanwtf.kaon.updater.UpdateEngine
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.VerifiedApk
import io.github.namanwtf.kaon.updater.UpdateState
import org.junit.Before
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
 * The controller that the Updates screen talks to, run with fakes: no network, no Android installer, a manual executor so
 * "while it is busy" can be tested. The real engine runs (release parsing, checksum, package and signer checks); it is
 * covered in depth by the :updater tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateControllerTest {
    private val apkBytes = "apk-bytes".toByteArray()
    private val apkHash = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
    private val base = "https://github.com/namanwtf/kaon/releases/download/v0.1.3/"
    private val routes = HashMap<String, ByteArray>()
    private val requested = ArrayList<String>()

    private lateinit var work: File
    private lateinit var prefs: UiPrefs
    private var inspected: ApkFacts? = ApkFacts(InstalledApp.RELEASE_PACKAGE, 103, setOf("aa"))

    private class ManualExecutor : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.add(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private class FakeInstaller : InstallerGateway {
        var allowed = false
        val permissionScreens = ArrayList<Intent>()
        var installed: File? = null
        var listener: ((InstallEvent) -> Unit)? = null
        var failToStart: Throwable? = null
        var opened = 0
        var cancelled = 0
        var installedDigest: String? = null
        override fun canInstall() = allowed
        override fun permissionScreen(): Intent = Intent("fake.PERMISSION_SCREEN")
        var sawCancelled: Boolean? = null
        override fun install(apk: VerifiedApk, cancelled: () -> Boolean, onEvent: (InstallEvent) -> Unit) {
            failToStart?.let { throw it }
            sawCancelled = cancelled()
            if (sawCancelled == true) throw java.util.concurrent.CancellationException("dismissed")
            installed = apk.file
            installedDigest = apk.sha256
            listener = onEvent
        }
        override fun cancel() { cancelled++ }
        override fun openConfirmation(confirm: Intent): Boolean { opened++; return true }
    }

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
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

    private val executor = ManualExecutor()
    private val installer = FakeInstaller()
    private val launched = ArrayList<Intent>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(UiPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = UiPrefs.from(context)
        work = java.nio.file.Files.createTempDirectory("updates").toFile()
        routes["https://api.github.com/repos/namanwtf/kaon/releases/latest"] = release("v0.1.3").toByteArray()
        routes[base + "SHA256SUMS.txt"] = "$apkHash  kaon-0.1.3-arm64-v8a.apk\n".toByteArray()
        routes[base + "kaon-0.1.3-arm64-v8a.apk"] = apkBytes
    }

    private fun release(tag: String) = """{"tag_name":"$tag","name":"Kaon","body":"Notes","assets":[
        {"name":"kaon-0.1.3-arm64-v8a.apk","browser_download_url":"${base}kaon-0.1.3-arm64-v8a.apk","size":${apkBytes.size}},
        {"name":"SHA256SUMS.txt","browser_download_url":"${base}SHA256SUMS.txt","size":90}]}"""

    private fun controller(version: String = "0.1.2", pkg: String = InstalledApp.RELEASE_PACKAGE, canSelfUpdate: Boolean = true): UpdateController {
        val app = InstalledApp(ApkFacts(pkg, 102, setOf("aa")), version, listOf("arm64-v8a"))
        return UpdateController(
            uiPrefs = prefs,
            engineFactory = { UpdateEngine(Fetcher(http), app, { inspected }, work) },
            installer = installer,
            background = executor,
            onMain = { it() },
            launch = { launched += it; true },
            canSelfUpdate = canSelfUpdate,
        )
    }

    private fun UpdateController.toReady(): UpdateState.Ready {
        check(); executor.runAll()
        download(); executor.runAll()
        return assertIs<UpdateState.Ready>(state)
    }

    @Test
    fun nothingHappensUntilACheckIsAsked() {
        val c = controller()
        assertEquals(UpdateState.Idle, c.state)
        assertTrue(executor.queue.isEmpty())
        assertTrue(requested.isEmpty(), "no request without a tap")
        assertFalse(c.checkOnOpen, "the automatic check is off by default")
    }

    @Test
    fun aCheckFindsTheNewerRelease() {
        val c = controller()
        c.check()
        assertEquals(UpdateState.Checking, c.state)
        executor.runAll()
        val a = assertIs<UpdateState.Available>(c.state)
        assertEquals("0.1.3", a.offer.release.version.toString())
        assertEquals(listOf("https://api.github.com/repos/namanwtf/kaon/releases/latest"), requested)
    }

    @Test
    fun aCheckOfTheLatestVersionSaysUpToDate() {
        controller("0.1.3").also { it.check(); executor.runAll() }.let { assertEquals(UpdateState.UpToDate("0.1.3"), it.state) }
    }

    @Test
    fun aSecondTapWhileBusyDoesNothing() {
        val c = controller()
        c.check(); c.check(); c.download()
        assertEquals(1, executor.queue.size)
        executor.runAll()
        assertEquals(1, requested.size)
    }

    @Test
    fun cancellingACheckGoesBackToTheStart() {
        val c = controller()
        c.check()
        c.cancel()
        executor.runAll()
        assertEquals(UpdateState.Idle, c.state)
    }

    @Test
    fun anErrorIsShownAndKeepsTheOfferForARetry() {
        val c = controller()
        c.check(); executor.runAll()
        routes[base + "kaon-0.1.3-arm64-v8a.apk"] = "apk-bytez".toByteArray()
        c.download(); executor.runAll()
        val failed = assertIs<UpdateState.Failed>(c.state)
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, failed.error.kind)
        assertEquals("0.1.3", failed.offer?.release?.version.toString())
        assertEquals(emptyList(), work.list()!!.toList(), "the bad file is deleted")
        routes[base + "kaon-0.1.3-arm64-v8a.apk"] = apkBytes
        c.download(); executor.runAll()
        assertIs<UpdateState.Ready>(c.state)
    }

    @Test
    fun aDownloadIsVerifiedAndWaitsForTheInstallTap() {
        val c = controller()
        val ready = c.toReady()
        assertTrue(ready.file.isFile)
        assertEquals(null, installer.installed, "nothing is installed before the tap on Install")
    }

    @Test
    fun aTestBuildNeverDownloads() {
        val c = controller(pkg = "io.github.namanwtf.kaon.qa", canSelfUpdate = false)
        c.check(); executor.runAll()
        assertIs<UpdateState.Available>(c.state)
        c.download()
        assertEquals(ErrorKind.TEST_BUILD, assertIs<UpdateState.Failed>(c.state).error.kind)
        assertEquals(1, requested.size, "only the check went out")
    }

    @Test
    fun installAsksForTheUnknownAppsPermissionFirst() {
        val c = controller()
        c.toReady()
        c.install()
        assertIs<UpdateState.NeedsInstallPermission>(c.state)
        assertEquals("fake.PERMISSION_SCREEN", launched.single().action)
        assertNull(installer.installed)
        installer.allowed = true
        c.install(); executor.runAll()
        assertIs<UpdateState.Installing>(c.state)
        assertEquals(File(work, UpdateEngine.APK_FILE), installer.installed)
    }

    @Test
    fun theInstallersAnswersMoveTheState() {
        val c = controller().also { installer.allowed = true }
        val file = c.toReady().file
        c.install(); executor.runAll()
        installer.listener!!(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        assertIs<UpdateState.WaitingForConfirmation>(c.state)
        assertEquals(1, installer.opened, "the confirmation opens on its own")
        c.reopenConfirmation()
        assertEquals(2, installer.opened)
        installer.listener!!(InstallEvent.Aborted)
        assertIs<UpdateState.Available>(c.state)
        assertFalse(file.exists(), "the downloaded file does not stay in the cache")
    }

    @Test
    fun anInstallFailureIsReportedAndCleanedUp() {
        val c = controller().also { installer.allowed = true }
        val file = c.toReady().file
        c.install(); executor.runAll()
        installer.listener!!(InstallEvent.Failed("INSTALL_FAILED_INSUFFICIENT_STORAGE"))
        val failed = assertIs<UpdateState.Failed>(c.state)
        assertEquals(UpdateEngine.APK_FILE, file.name)
        assertEquals(ErrorKind.INSTALL_FAILED, failed.error.kind)
        assertEquals("INSTALL_FAILED_INSUFFICIENT_STORAGE", failed.error.detail)
        assertFalse(file.exists())
    }

    @Test
    fun aSessionThatCannotStartIsAFailureNotACrash() {
        val c = controller().also { installer.allowed = true; installer.failToStart = SecurityException("no") }
        val file = c.toReady().file
        c.install(); executor.runAll()
        assertEquals(ErrorKind.INSTALL_FAILED, assertIs<UpdateState.Failed>(c.state).error.kind)
        assertFalse(file.exists())
    }

    @Test
    fun theInstallerIsHandedTheDigestTheDownloadWasVerifiedWith() {
        val c = controller().also { installer.allowed = true }
        c.toReady()
        c.install(); executor.runAll()
        assertEquals(apkHash, installer.installedDigest)
    }

    @Test
    fun aFileThatChangedAfterTheCheckIsRefusedAndDeleted() {
        val c = controller().also { installer.allowed = true; installer.failToStart = UpdateException(ErrorKind.CHECKSUM_MISMATCH, "changed") }
        val file = c.toReady().file
        c.install(); executor.runAll()
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, assertIs<UpdateState.Failed>(c.state).error.kind)
        assertFalse(file.exists())
    }

    @Test
    fun dismissingWhileHandingOverAbandonsTheSessionAndKeepsTheOffer() {
        val c = controller().also { installer.allowed = true }
        val file = c.toReady().file
        c.install()
        assertIs<UpdateState.Installing>(c.state)
        c.dismiss()
        assertIs<UpdateState.Available>(c.state)
        assertEquals(1, installer.cancelled, "the open session is abandoned")
        assertFalse(file.exists(), "nothing stays in the cache")
        // the background copy then fails or answers late: that changes nothing
        installer.failToStart = SecurityException("session abandoned")
        executor.runAll()
        assertIs<UpdateState.Available>(c.state)
        assertTrue(c.canDownloadAgain())
    }

    private fun UpdateController.canDownloadAgain(): Boolean {
        download(); executor.runAll()
        return state is UpdateState.Ready
    }

    @Test
    fun dismissingWhileWaitingForTheInstallerGivesItUpAndIgnoresALateAnswer() {
        val c = controller().also { installer.allowed = true }
        val file = c.toReady().file
        c.install(); executor.runAll()
        val answer = installer.listener!!
        answer(InstallEvent.NeedsConfirmation(Intent("fake.CONFIRM")))
        assertIs<UpdateState.WaitingForConfirmation>(c.state)
        c.dismiss()
        assertIs<UpdateState.Available>(c.state)
        assertEquals(1, installer.cancelled)
        assertFalse(file.exists())
        c.reopenConfirmation()
        assertEquals(1, installer.opened, "the old confirmation cannot be reopened")
        answer(InstallEvent.Success) // a late answer of the abandoned session
        assertIs<UpdateState.Available>(c.state, "a late answer of a dismissed attempt is ignored")
    }

    @Test
    fun theBusyStatesOfTheNetworkStillIgnoreDismiss() {
        val c = controller()
        c.check()
        assertIs<UpdateState.Checking>(c.state)
        c.dismiss()
        assertIs<UpdateState.Checking>(c.state, "a check is stopped with Cancel, not Dismiss")
        assertEquals(0, installer.cancelled)
    }

    @Test
    fun dismissingAVerifiedDownloadDeletesIt() {
        val c = controller()
        val file = c.toReady().file
        c.dismiss()
        assertEquals(UpdateState.Idle, c.state)
        assertFalse(file.exists())
    }

    @Test
    fun theAutomaticCheckRunsOnlyWhenSwitchedOnAndIdle() {
        val c = controller()
        c.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = false)
        assertTrue(executor.queue.isEmpty() && requested.isEmpty())
        c.checkOnOpen = true
        assertTrue(prefs.checkForUpdatesOnOpen, "the switch is stored")
        c.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = false); executor.runAll()
        assertIs<UpdateState.Available>(c.state)
        c.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = false); executor.runAll()
        assertEquals(1, requested.size, "a result is not asked for again")
        c.checkOnOpen = false
        assertFalse(prefs.checkForUpdatesOnOpen)
    }

    @Test
    fun theAutomaticCheckRunsOnlyForAFreshMainStartWithTheSwitchOn() {
        // the one case that runs
        val on = controller().also { it.checkOnOpen = true }
        on.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = false); executor.runAll()
        assertIs<UpdateState.Available>(on.state)
        assertEquals(1, requested.size)
        // an intent that is not MAIN (another app, a deep link, a plain component start): no request
        for (action in listOf(null, Intent.ACTION_VIEW, "some.other.ACTION")) {
            val c = controller().also { it.checkOnOpen = true }
            c.checkOnOpenIfEnabled(action, restored = false); executor.runAll()
            assertEquals(UpdateState.Idle, c.state, "action $action")
        }
        // restored after a rotation or a killed process: no request
        val restored = controller().also { it.checkOnOpen = true }
        restored.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = true); executor.runAll()
        assertEquals(UpdateState.Idle, restored.state)
        // switch off: no request
        val off = controller().also { it.checkOnOpen = false }
        off.checkOnOpenIfEnabled(Intent.ACTION_MAIN, restored = false); executor.runAll()
        assertEquals(UpdateState.Idle, off.state)
        assertEquals(1, requested.size, "only the one allowed case went out")
    }

    @Test
    fun theGateItselfIsAMainStartThatIsNotARestore() {
        assertTrue(UpdateController.autoCheckGate(Intent.ACTION_MAIN, restored = false))
        assertFalse(UpdateController.autoCheckGate(Intent.ACTION_MAIN, restored = true))
        assertFalse(UpdateController.autoCheckGate(null, restored = false))
        assertFalse(UpdateController.autoCheckGate(Intent.ACTION_VIEW, restored = false))
    }

    @Test
    fun aDismissThatComesBeforeTheInstallStartsStopsItFromCommitting() {
        val c = controller().also { installer.allowed = true }
        val file = c.toReady().file
        c.install()           // queued on the background thread, not started yet
        c.dismiss()           // the user gives up first
        executor.runAll()     // the install thread now starts: it must see that it was cancelled
        assertEquals(true, installer.sawCancelled)
        assertNull(installer.installed, "nothing was handed to the installer")
        assertIs<UpdateState.Available>(c.state)
        assertFalse(file.exists())
    }

    @Test
    fun leftoversAreCleanedOnlyWhenNothingIsHeld() {
        val c = controller()
        work.resolve("old.apk").writeText("x")
        c.cleanLeftovers(); executor.runAll()
        assertEquals(emptyList(), work.list()!!.toList())
        val ready = c.toReady()
        c.cleanLeftovers(); executor.runAll()
        assertTrue(ready.file.isFile, "a verified download the user may still install is kept")
    }
}
