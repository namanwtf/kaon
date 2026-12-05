package io.github.namanwtf.kaon.dictation

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ui.state.KaonUiHooks
import io.github.namanwtf.kaon.ui.state.VoiceAddon
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.voiceclient.AddonStatus
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Is the add-on installed and signed like the keyboard: the settings' view of it, on a simulated package manager. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KaonVoiceAddonStatusTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val keyboardSignature = "aa11bb22"

    private fun install(pkg: String, signature: String) {
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(signature))
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    private fun status() = KaonVoiceAddonStatus(app)

    @Test
    fun withoutTheAddonItIsNotInstalledAndThereIsNothingToOpen() {
        install(app.packageName, keyboardSignature)
        val s = status()
        assertEquals(VoiceAddonState.NOT_INSTALLED, s.state())
        assertNull(s.onboardingIntent())
    }

    @Test
    fun anAddonSignedLikeTheKeyboardIsAccepted() {
        install(app.packageName, keyboardSignature)
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val s = status()
        assertEquals(VoiceAddonState.READY, s.state())
        val intent = assertNotNull(s.onboardingIntent())
        assertEquals(VoiceProtocol.ADDON_PACKAGE, intent.component?.packageName)
        assertEquals(VoiceProtocol.ONBOARDING_CLASS, intent.component?.className)
    }

    @Test
    fun theDebugBuildOfTheAddonCountsToo() {
        install(app.packageName, keyboardSignature)
        install(VoiceProtocol.ADDON_DEBUG_PACKAGE, keyboardSignature)
        val s = status()
        assertEquals(VoiceAddonState.READY, s.state())
        assertEquals(VoiceProtocol.ADDON_DEBUG_PACKAGE, s.onboardingIntent()?.component?.packageName)
    }

    @Test
    fun anAddonSignedWithAnotherKeyIsUntrustedAndHasNoSetupScreenToOpen() {
        install(app.packageName, keyboardSignature)
        install(VoiceProtocol.ADDON_PACKAGE, "ffee0011")
        val s = status()
        assertEquals(VoiceAddonState.UNTRUSTED, s.state())
        assertNull(s.onboardingIntent(), "the keyboard does not send the user into an app it does not trust")
    }

    @Test
    fun aTrustedAddonWinsOverAMismatchedOne() {
        install(app.packageName, keyboardSignature)
        install(VoiceProtocol.ADDON_PACKAGE, "ffee0011")
        install(VoiceProtocol.ADDON_DEBUG_PACKAGE, keyboardSignature)
        assertEquals(VoiceAddonState.READY, status().state())
    }

    @Test
    fun theInstallLinkIsTheReleasesPageOverHttps() {
        val url = status().installUrl()
        assertEquals(VoiceAddon.RELEASES_URL, url)
        assertTrue(url!!.startsWith("https://github.com/"), url)
        assertEquals(VoiceClient.ADDON_RELEASES_URL, url, "the settings and the keyboard point to the same page")
    }

    @Test
    fun theKeyboardRegistersTheRealStatusByDefault() {
        install(app.packageName, keyboardSignature)
        val s = KaonUiHooks.voiceAddon(app)
        assertTrue(s is KaonVoiceAddonStatus)
        assertNotNull(s.installUrl())
    }

    // ---- the add-on's own readiness, with a fake probe ----

    private class FakeProbe : AddonProbe {
        var availability = VoiceClient.Availability.AVAILABLE
        var answer: AddonStatus? = null
        var queries = 0
        var released = false
        override fun availability() = availability
        override fun resolvePackage(): String? = if (availability == VoiceClient.Availability.AVAILABLE) VoiceProtocol.ADDON_PACKAGE else null
        override fun query(onResult: (AddonStatus?) -> Unit) { queries++; onResult(answer) }
        override fun release() { released = true }
    }

    @Test
    fun anInstalledAddonCountsAsReadyUntilItIsAsked() {
        val probe = FakeProbe()
        assertEquals(VoiceAddonState.READY, KaonVoiceAddonStatus(probe).state())
        assertEquals(0, probe.queries, "state() is a package lookup, it never binds the add-on")
    }

    @Test
    fun aMissingMicrophonePermissionOrModelNeedsSetup() {
        val probe = FakeProbe()
        val s = KaonVoiceAddonStatus(probe)
        var changes = 0

        probe.answer = AddonStatus(modelReady = true, modelName = "base", micGranted = false)
        s.refresh { changes++ }
        assertEquals(VoiceAddonState.NEEDS_SETUP, s.state())
        assertEquals(1, changes)

        probe.answer = AddonStatus(modelReady = false, modelName = null, micGranted = true)
        s.refresh { changes++ }
        assertEquals(VoiceAddonState.NEEDS_SETUP, s.state())
        assertEquals(2, changes, "a different answer is reported, even when the state words stay the same")
    }

    @Test
    fun readyOnceThePermissionAndTheModelArePresent() {
        val probe = FakeProbe()
        val s = KaonVoiceAddonStatus(probe)
        probe.answer = AddonStatus(true, "base", false)
        s.refresh {}
        probe.answer = AddonStatus(true, "base", true)
        var changed = false
        s.refresh { changed = true }
        assertEquals(VoiceAddonState.READY, s.state())
        assertTrue(changed)
    }

    @Test
    fun aFailedQueryKeepsWhatWasKnown() {
        val probe = FakeProbe()
        val s = KaonVoiceAddonStatus(probe)
        probe.answer = AddonStatus(true, "base", false)
        s.refresh {}
        probe.answer = null
        var changed = false
        s.refresh { changed = true }
        assertEquals(VoiceAddonState.NEEDS_SETUP, s.state())
        assertFalse(changed)
    }

    @Test
    fun anAddonThatIsNotTrustedIsNeverAsked() {
        val probe = FakeProbe().apply { availability = VoiceClient.Availability.SIGNATURE_MISMATCH }
        val s = KaonVoiceAddonStatus(probe)
        s.refresh {}
        assertEquals(0, probe.queries, "no binding to an add-on we do not trust")
        assertEquals(VoiceAddonState.UNTRUSTED, s.state())
    }

    @Test
    fun uninstallingTheAddonForgetsItsOldAnswer() {
        val probe = FakeProbe()
        val s = KaonVoiceAddonStatus(probe)
        probe.answer = AddonStatus(true, "base", false)
        s.refresh {}
        probe.availability = VoiceClient.Availability.NOT_INSTALLED
        s.refresh {}
        assertEquals(VoiceAddonState.NOT_INSTALLED, s.state())
        probe.availability = VoiceClient.Availability.AVAILABLE
        assertEquals(VoiceAddonState.READY, s.state(), "a reinstalled add-on is not judged by the old one's answer")
    }

    @Test
    fun releaseGoesToTheProbe() {
        val probe = FakeProbe()
        KaonVoiceAddonStatus(probe).release()
        assertTrue(probe.released)
    }
}
