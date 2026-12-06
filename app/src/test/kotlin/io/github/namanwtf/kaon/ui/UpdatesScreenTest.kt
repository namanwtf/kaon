package io.github.namanwtf.kaon.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Release
import io.github.namanwtf.kaon.updater.ReleaseAsset
import io.github.namanwtf.kaon.updater.ReleaseParser
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateOffer
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.VerifiedApk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every state of the Updates screen, rendered with a fake updater: what it says and which button does what. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UpdatesScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    private class FakeHost(start: UpdateState = UpdateState.Idle, override val canSelfUpdate: Boolean = true) : UpdatesHost {
        override var state: UpdateState by mutableStateOf(start)
        override var checkOnOpen: Boolean by mutableStateOf(false)
        val calls = ArrayList<String>()
        override fun check() { calls += "check" }
        override fun download() { calls += "download" }
        override fun install() { calls += "install" }
        override fun cancel() { calls += "cancel" }
        override fun dismiss() { calls += "dismiss" }
        override fun reopenConfirmation() { calls += "reopen" }
    }

    private fun release(): Release = ReleaseParser.parse(
        """{"tag_name":"v0.1.3","name":"Kaon 0.1.3","body":"The keyboard can now check for updates.","html_url":"https://github.com/namanwtf/kaon/releases/tag/v0.1.3","assets":[]}""",
    )

    private fun offer(voice: String? = null) = UpdateOffer(
        release(),
        ReleaseAsset("kaon-0.1.3-arm64-v8a.apk", "https://github.com/namanwtf/kaon/releases/download/v0.1.3/kaon-0.1.3-arm64-v8a.apk", 42L * 1024 * 1024),
        ReleaseAsset("SHA256SUMS.txt", "https://github.com/namanwtf/kaon/releases/download/v0.1.3/SHA256SUMS.txt", 300),
        voice?.let { io.github.namanwtf.kaon.updater.SemVer.parse(it) },
    )

    private fun show(host: UpdatesHost, opened: MutableList<String> = ArrayList()) {
        rule.setContent { KaonTheme(theme) { UpdatesScreen(host, "0.1.2", { opened += it }, {}) } }
    }

    @Test
    fun theStartStatesWhatIsSentAndOnlyOffersACheck() {
        val host = FakeHost()
        show(host)
        rule.onNodeWithText("Kaon only goes online when you ask", substring = true).assertExists()
        rule.onNodeWithText("You have Kaon 0.1.2.").assertExists()
        rule.onNodeWithText("One plain HTTPS request to api.github.com", substring = true).performScrollTo().assertExists()
        assertTrue(rule.onAllNodesWithText("Download").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Check for updates").performClick()
        assertEquals(listOf("check"), host.calls)
    }

    @Test
    fun theAutomaticCheckSwitchIsOffAndWritesThrough() {
        val host = FakeHost()
        show(host)
        assertTrue(!host.checkOnOpen)
        rule.onNodeWithText("Check when Kaon settings opens").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(host.checkOnOpen)
    }

    @Test
    fun anAvailableUpdateShowsTheVersionNotesAndDownload() {
        val host = FakeHost(UpdateState.Available(offer()))
        show(host)
        rule.onNodeWithText("Kaon 0.1.3 is available (42 MB). You have 0.1.2.").assertExists()
        rule.onNodeWithText("The keyboard can now check for updates.").performScrollTo().assertExists()
        rule.onNodeWithText("Download").performClick()
        assertEquals(listOf("download"), host.calls)
    }

    @Test
    fun aTestBuildCanCheckButNotDownload() {
        val host = FakeHost(UpdateState.Available(offer()), canSelfUpdate = false)
        show(host)
        rule.onNodeWithText("test build", substring = true).assertExists()
        assertTrue(rule.onAllNodesWithText("Download").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aNewerAddonIsOnlyMentionedWithALinkToTheReleasePage() {
        val opened = ArrayList<String>()
        show(FakeHost(UpdateState.Available(offer(voice = "0.1.3"))), opened)
        rule.onNodeWithText("A newer Kaon Voice add-on (0.1.3) is in this release.", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Open the release page").performScrollTo().performClick()
        assertEquals(listOf("https://github.com/namanwtf/kaon/releases/tag/v0.1.3"), opened)
    }

    @Test
    fun progressCancelAndTheVerifiedDownload() {
        val host = FakeHost(UpdateState.Downloading(offer(), 10L * 1024 * 1024, 42L * 1024 * 1024))
        show(host)
        rule.onNodeWithText("Downloading... 23%").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), host.calls)
        host.state = UpdateState.Ready(offer(), VerifiedApk(File("x"), "00"))
        rule.waitForIdle()
        rule.onNodeWithText("the checksum, the package name and the signing key all match", substring = true).assertExists()
        rule.onNodeWithText("Install").performClick()
        rule.onNodeWithText("Delete download").performClick()
        assertEquals(listOf("cancel", "install", "dismiss"), host.calls)
    }

    @Test
    fun theInstallStatesExplainWhatAndroidNeeds() {
        val host = FakeHost(UpdateState.NeedsInstallPermission(offer(), VerifiedApk(File("x"), "00")))
        show(host)
        rule.onNodeWithText("Android needs your permission", substring = true).assertExists()
        rule.onNodeWithText("Install").performClick()
        host.state = UpdateState.WaitingForConfirmation(offer())
        rule.waitForIdle()
        rule.onNodeWithText("Waiting for you to confirm", substring = true).assertExists()
        rule.onNodeWithText("Show the installer").performClick()
        rule.onNodeWithText("Dismiss").performClick()
        assertEquals(listOf("install", "reopen", "dismiss"), host.calls)
        host.state = UpdateState.Installing(offer())
        rule.waitForIdle()
        rule.onNodeWithText("Handing the update to Android", substring = true).assertExists()
        rule.onNodeWithText("Dismiss").performClick()
        assertEquals(listOf("install", "reopen", "dismiss", "dismiss"), host.calls, "the install states have a way out")
    }

    @Test
    fun theIntroSaysWhenKaonGoesOnline() {
        show(FakeHost(UpdateState.Idle))
        rule.onNodeWithText("Kaon only goes online when you ask, or when you have switched on the check below", substring = true).assertExists()
    }

    @Test
    fun everyErrorHasAPlainSentenceAndARetry() {
        val host = FakeHost()
        show(host)
        for (kind in ErrorKind.entries) {
            host.state = UpdateState.Failed(UpdateError(kind, "x"), if (kind == ErrorKind.CHECKSUM_MISMATCH) offer() else null)
            rule.waitForIdle()
            rule.onNodeWithText("Try again").assertExists()
            // none of them shows a raw exception or class name
            assertTrue(rule.onAllNodesWithText("Exception", substring = true).fetchSemanticsNodes().isEmpty(), "$kind")
        }
        host.state = UpdateState.Failed(UpdateError(ErrorKind.CHECKSUM_MISMATCH), offer())
        rule.waitForIdle()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("download"), host.calls)
        host.state = UpdateState.Failed(UpdateError(ErrorKind.NETWORK))
        rule.waitForIdle()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("download", "check"), host.calls)
    }

    @Test
    fun upToDateAndCheckingStates() {
        val host = FakeHost(UpdateState.Checking)
        show(host)
        rule.onNodeWithText("Asking GitHub", substring = true).assertExists()
        host.state = UpdateState.UpToDate("0.1.2")
        rule.waitForIdle()
        rule.onNodeWithText("You are up to date. The latest release is 0.1.2, you have 0.1.2.").assertExists()
        rule.onNodeWithText("Check again").performClick()
        assertEquals(listOf("check"), host.calls)
    }
}
