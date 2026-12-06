package io.github.namanwtf.kaon.updates

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.updater.ApkCheck
import io.github.namanwtf.kaon.updater.UpdateTarget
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

/** What the system says about the keyboard and the add-on, turned into the updater's view (the keyboard's own key is the trusted one). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackageFactsAddonTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun install(pkg: String, signature: String, code: Long = 1, name: String = "1.0") {
        val info = PackageInfo().apply {
            packageName = pkg
            versionName = name
            longVersionCode = code
            applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
            signingInfo = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(signature))) }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test
    fun withoutTheAddonThereIsNothingInstalledAndTheKeyboardsKeyIsTheTrustedOne() {
        install(app.packageName, "aa11")
        val c = assertNotNull(PackageFacts.addonContext(app))
        assertEquals(UpdateTarget.VOICE, c.target)
        assertNull(c.installed)
        assertNull(c.installedVersionName)
        assertEquals(PackageFacts.installed(app)!!.signers, c.trustedSigners)
        assertTrue(c.trustedSigners.isNotEmpty())
        assertTrue(c.supportedAbis.isNotEmpty())
    }

    @Test
    fun anInstalledAddonIsReadWithItsVersionCodeNameAndSigners() {
        install(app.packageName, "aa11")
        install(UpdateTarget.VOICE.packageName, "aa11", code = 105, name = "0.1.5")
        val c = assertNotNull(PackageFacts.addonContext(app))
        assertEquals(105, c.installed!!.versionCode)
        assertEquals("0.1.5", c.installedVersionName)
        assertEquals(c.trustedSigners, c.installed!!.signers)
    }

    @Test
    fun anAddonWithAnotherKeyCarriesItsOwnSignersSoTheEngineCanSeeTheDifference() {
        install(app.packageName, "aa11")
        install(UpdateTarget.VOICE.packageName, "bb22")
        val c = assertNotNull(PackageFacts.addonContext(app))
        assertTrue(c.installed!!.signers != c.trustedSigners)
    }

    @Test
    fun theDebugAddonIsNotTheReleaseAddonAndCountsAsAbsent() {
        install(app.packageName, "aa11")
        install(UpdateTarget.VOICE.packageName + ".debug", "aa11")
        assertNull(PackageFacts.addonContext(app)!!.installed)
    }

    @Test
    fun onlyTheReleaseBuildOfTheKeyboardMayInstallTheAddon() {
        install(app.packageName, "aa11")
        // the unit-test application id is not the release one: a debug or QA build cannot install the release add-on
        assertFalse(PackageFacts.addonContext(app)!!.canInstall)
    }

    @Test
    fun anAddonSignedLikeTheKeyboardPassesTheSignerRuleAndAnotherOneDoesNot() {
        install(app.packageName, "aa11")
        val own = PackageFacts.installed(app)!!
        val c = PackageFacts.addonContext(app)!!
        val good = own.copy(packageName = UpdateTarget.VOICE.packageName, versionCode = 2)
        assertEquals(ApkCheck.Result.Ok, ApkCheck.check(c.target.packageName, c.installed, c.trustedSigners, good))
        assertEquals(ApkCheck.Result.SignerMismatch, ApkCheck.check(c.target.packageName, c.installed, c.trustedSigners, good.copy(signers = setOf("other"))))
    }
}
