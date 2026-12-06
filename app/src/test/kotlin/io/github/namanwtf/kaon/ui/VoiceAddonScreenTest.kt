package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.ReleaseAsset
import io.github.namanwtf.kaon.updater.ReleaseParser
import io.github.namanwtf.kaon.updater.SemVer
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateOffer
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UpdateTarget
import io.github.namanwtf.kaon.updater.VerifiedApk
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings, Voice typing, as the add-on's install flow drives it: every state of the add-on (absent, installed and older,
 * installed and current, unavailable, another key) and every step and failure of the download, on the phone's outer screen and
 * on the unfolded one. The controller is replaced by a fake host; its own behaviour is in AddonControllerTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class VoiceAddonScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    private class FakeHost(start: UpdateState = UpdateState.Idle) : UpdatesHost {
        override var state: UpdateState by mutableStateOf(start)
        override val canSelfUpdate = true
        override var checkOnOpen = false
        val calls = ArrayList<String>()
        override fun check() { calls += "check" }
        override fun download() { calls += "download" }
        override fun install() { calls += "install" }
        override fun cancel() { calls += "cancel" }
        override fun dismiss() { calls += "dismiss" }
        override fun reopenConfirmation() { calls += "reopen" }
    }

    private val base = "https://github.com/namanwtf/kaon/releases/download/v0.1.6/"
    private fun offer(size: Long = 61L * 1024 * 1024) = UpdateOffer(
        ReleaseParser.parse("""{"tag_name":"v0.1.6","html_url":"https://github.com/namanwtf/kaon/releases/tag/v0.1.6","assets":[]}"""),
        ReleaseAsset("kaon-voice-0.1.5-arm64-v8a.apk", base + "kaon-voice-0.1.5-arm64-v8a.apk", size),
        ReleaseAsset("SHA256SUMS.txt", base + "SHA256SUMS.txt", 300),
        null, UpdateTarget.VOICE, SemVer.parse("0.1.5")!!,
    )

    private fun show(
        host: UpdatesHost,
        state: VoiceAddonState = VoiceAddonState.NOT_INSTALLED,
        canInstall: Boolean = true,
        pages: MutableList<String> = ArrayList(),
        setups: MutableList<String> = ArrayList(),
    ) {
        rule.setContent {
            KaonTheme(theme) {
                VoiceScreen(
                    rememberPrefsModel(prefs), state, canInstall = canInstall, canOpenSetup = true,
                    onInstall = { pages += "page" }, onOpenSetup = { setups += "setup" }, onBack = {}, addonInstall = host,
                )
            }
        }
    }

    private fun gone(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty()

    @Test
    fun absentShowsTheDownloadButtonWithItsSizeAndTapsStartTheDownload() {
        val host = FakeHost()
        val pages = ArrayList<String>()
        show(host, pages = pages)
        rule.onNodeWithText("The Kaon Voice add-on is not installed.", substring = true).assertExists()
        rule.onNodeWithText("Nothing is requested before you tap.", substring = true).assertExists()
        rule.onNodeWithText("Download add-on (about 60 MB)").performClick()
        assertEquals(listOf("download"), host.calls)
        rule.onNodeWithText("Open the download page instead").performClick()
        assertEquals(listOf("page"), pages, "the browser page stays as a fallback")
        assertEquals(listOf("download"), host.calls, "the fallback asks nothing of the updater")
        assertTrue(gone("Check for add-on update"), "nothing to check for an add-on that is not there")
    }

    @Test
    fun theDownloadShowsProgressThenVerifyingThenTheInstallerSteps() {
        val host = FakeHost(UpdateState.Checking)
        show(host)
        rule.onNodeWithText("Asking GitHub for the latest release...").assertExists()
        assertTrue(gone("Download add-on"), "the button is replaced by the steps")
        rule.onNodeWithText("Cancel").performClick()

        host.state = UpdateState.Downloading(offer(), 15L * 1024 * 1024, 60L * 1024 * 1024)
        rule.waitForIdle()
        rule.onNodeWithText("Downloading the add-on... 25%").assertExists()
        rule.onNodeWithText("Cancel").performClick()

        host.state = UpdateState.Verifying(offer())
        rule.waitForIdle()
        rule.onNodeWithText("Verifying the download", substring = true).assertExists()
        rule.onNodeWithText("Cancel").performClick()

        host.state = UpdateState.Installing(offer())
        rule.waitForIdle()
        rule.onNodeWithText("Handing the add-on to Android...").assertExists()
        host.state = UpdateState.WaitingForConfirmation(offer())
        rule.waitForIdle()
        rule.onNodeWithText("Show the installer").performClick()
        rule.onNodeWithText("Dismiss").performClick()
        assertEquals(listOf("cancel", "cancel", "cancel", "reopen", "dismiss"), host.calls)
    }

    @Test
    fun theInstallPermissionGuidanceIsShownAndInstallIsATap() {
        val host = FakeHost(UpdateState.NeedsInstallPermission(offer(), VerifiedApk(File("x"), "00")))
        show(host)
        rule.onNodeWithText("Android needs your permission before Kaon can install the add-on", substring = true).assertExists()
        rule.onNodeWithText("Install").performClick()
        rule.onNodeWithText("Delete download").performClick()
        assertEquals(listOf("install", "dismiss"), host.calls)
    }

    @Test
    fun everyFailureSaysWhatHappenedInPlainWordsAndOffersARetryWhereOneHelps() {
        val host = FakeHost()
        show(host)
        val cases = listOf(
            ErrorKind.NETWORK to "Could not reach GitHub",
            ErrorKind.RATE_LIMITED to "GitHub is asking for a pause",
            ErrorKind.NO_STABLE_RELEASE to "No published release was found.",
            ErrorKind.NO_MATCHING_APK to "The newest release has no add-on download for this phone.",
            ErrorKind.CHECKSUM_MISMATCH to "does not match its published checksum",
            ErrorKind.SIGNER_MISMATCH to "not signed with the same key as this keyboard",
            ErrorKind.WRONG_PACKAGE to "a different app",
            ErrorKind.NOT_NEWER to "not newer than the one you have",
            ErrorKind.TOO_LARGE to "bigger than Kaon allows",
            ErrorKind.STORAGE to "could not write the file",
            ErrorKind.INSTALL_FAILED to "Android did not install the add-on: x",
        )
        for ((kind, text) in cases) {
            host.state = UpdateState.Failed(UpdateError(kind, "x"), null)
            rule.waitForIdle()
            rule.onNodeWithText(text, substring = true).assertExists()
            rule.onNodeWithText("Try again").assertExists()
        }
        // a release without the add-on: trying again is useless, the page link is shown instead
        host.state = UpdateState.Failed(UpdateError(ErrorKind.NO_ADDON), null)
        rule.waitForIdle()
        rule.onNodeWithText("The newest release has no Kaon Voice add-on.").assertExists()
        assertTrue(gone("Try again"))
        rule.onNodeWithText("Open the download page instead").assertExists()
        // an add-on with the old key: uninstall first, and trying again would be pointless
        host.state = UpdateState.Failed(UpdateError(ErrorKind.ADDON_SIGNER_DIFFERS), null)
        rule.waitForIdle()
        rule.onNodeWithText("Uninstall it in Android", substring = true).assertExists()
        assertTrue(gone("Try again"))
        // a test build cannot install the release add-on: the page is the way
        host.state = UpdateState.Failed(UpdateError(ErrorKind.TEST_BUILD), null)
        rule.waitForIdle()
        rule.onNodeWithText("This is a test build", substring = true).assertExists()
        assertTrue(gone("Try again"))
        // the retry of a failed attempt of an absent add-on downloads again
        host.state = UpdateState.Failed(UpdateError(ErrorKind.NETWORK), null)
        rule.waitForIdle()
        rule.onNodeWithText("Try again").performClick()
        rule.onNodeWithText("Dismiss").performClick()
        assertEquals(listOf("download", "dismiss"), host.calls)
    }

    @Test
    fun anInstalledAddonOffersACheckAndThenTheUpdateOrSaysUpToDate() {
        val host = FakeHost()
        show(host, VoiceAddonState.READY)
        rule.onNodeWithText("The add-on is ready.", substring = true).assertExists()
        assertTrue(gone("Download add-on"))
        rule.onNodeWithText("Kaon asks GitHub for a newer add-on only when you tap.").assertExists()
        rule.onNodeWithText("Check for add-on update").performClick()
        assertEquals(listOf("check"), host.calls)

        host.state = UpdateState.UpToDate("0.1.5")
        rule.waitForIdle()
        rule.onNodeWithText("Up to date. Kaon Voice 0.1.5 is the newest add-on.").assertExists()
        rule.onNodeWithText("Check again").assertExists()

        host.state = UpdateState.Available(offer())
        rule.waitForIdle()
        rule.onNodeWithText("A newer add-on is available: Kaon Voice 0.1.5 (about 61 MB).").assertExists()
        rule.onNodeWithText("Update add-on").performClick()
        assertEquals(listOf("check", "download"), host.calls)
    }

    @Test
    fun anInstalledAddonThatNeedsSetupKeepsItsSetupButtonWhileAnUpdateRuns() {
        val host = FakeHost(UpdateState.Downloading(offer(), 1, 100))
        val setups = ArrayList<String>()
        show(host, VoiceAddonState.NEEDS_SETUP, setups = setups)
        rule.onNodeWithText("Open add-on setup").performClick()
        assertEquals(listOf("setup"), setups)
        rule.onNodeWithText("Downloading the add-on... 1%").assertExists()
    }

    @Test
    fun anAddonWithAnotherKeyIsExplainedAndHasNoDownloadButton() {
        val host = FakeHost()
        show(host, VoiceAddonState.UNTRUSTED)
        rule.onNodeWithText("Uninstall the old add-on", substring = true).assertExists()
        assertTrue(gone("Download add-on"))
        assertTrue(gone("Check for add-on update"))
    }

    @Test
    fun whereThereIsNoAddonInThisBuildNothingIsOffered() {
        show(FakeHost(), canInstall = false)
        rule.onNodeWithText("Voice typing is not available in this build.", substring = true).assertExists()
        assertTrue(gone("Download add-on"))
        assertTrue(gone("download page"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-xxhdpi")
    fun theUnfoldedScreenShowsTheSameStates() {
        val host = FakeHost(UpdateState.Downloading(offer(), 30, 60))
        show(host)
        rule.onNodeWithText("Downloading the add-on... 50%").assertExists()
        rule.onNodeWithText("Cancel").assertExists()
        host.state = UpdateState.Idle
        rule.waitForIdle()
        rule.onNodeWithText("Download add-on (about 60 MB)").assertExists()
    }

    @Test
    fun theUpdatesScreenPointsToVoiceTypingWhereTheAddonIsUpdated() {
        var opened = 0
        val urls = ArrayList<String>()
        val offerWithVoice = UpdateOffer(
            ReleaseParser.parse("""{"tag_name":"v0.1.6","html_url":"https://github.com/namanwtf/kaon/releases/tag/v0.1.6","assets":[]}"""),
            ReleaseAsset("kaon-0.1.6-arm64-v8a.apk", base + "kaon-0.1.6-arm64-v8a.apk", 40L * 1024 * 1024),
            ReleaseAsset("SHA256SUMS.txt", base + "SHA256SUMS.txt", 300), SemVer.parse("0.1.5"),
        )
        rule.setContent { KaonTheme(theme) { UpdatesScreen(FakeHost(UpdateState.Available(offerWithVoice)), "0.1.5", { urls += it }, {}, onOpenVoice = { opened++ }) } }
        rule.onNodeWithText("You can update it in Voice typing", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Open Voice typing").performScrollTo().performClick()
        assertEquals(1, opened)
        assertTrue(urls.isEmpty())
        // the release page link of before is still there
        rule.onNodeWithText("Open the release page").performScrollTo().performClick()
        assertEquals(listOf("https://github.com/namanwtf/kaon/releases/tag/v0.1.6"), urls)
    }

    @Test
    fun theUpdatesScreenShowsTheVerifyingStepToo() {
        rule.setContent { KaonTheme(theme) { UpdatesScreen(FakeHost(UpdateState.Verifying(offer())), "0.1.5", {}, {}) } }
        rule.onNodeWithText("Checking the download...").assertExists()
        rule.onNodeWithText("Cancel").assertExists()
    }
}
