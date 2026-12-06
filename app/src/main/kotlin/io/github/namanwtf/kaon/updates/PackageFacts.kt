package io.github.namanwtf.kaon.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.updater.ApkCheck
import io.github.namanwtf.kaon.updater.ApkFacts
import io.github.namanwtf.kaon.updater.ApkInspector
import io.github.namanwtf.kaon.updater.InstalledApp
import io.github.namanwtf.kaon.updater.UpdateContext
import io.github.namanwtf.kaon.updater.UpdateTarget
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
import java.io.File

/** Reads package, version code and signing certificates the way the system sees them (installed app, or an APK file). */
object PackageFacts {

    @Suppress("DEPRECATION")
    private val SIGNATURE_FLAG: Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** The facts of this installed app, or null if the system cannot tell (no signing certificates). */
    fun installed(context: Context): ApkFacts? = packageInfo(context, context.packageName)?.let(::facts)

    /** The system's record of [packageName] with its signing certificates, or null when it is not installed (or not visible to us). */
    private fun packageInfo(context: Context, packageName: String): PackageInfo? {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(SIGNATURE_FLAG.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageInfo(packageName, SIGNATURE_FLAG)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** The facts of the APK at [file], or null if the system cannot parse it. */
    fun archive(context: Context, file: File): ApkFacts? {
        val pm = context.packageManager
        val info = try {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(SIGNATURE_FLAG.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(file.path, SIGNATURE_FLAG)
        } catch (_: Exception) {
            null
        } ?: return null
        return facts(info)
    }

    /** ALL signing certificates (apkContentsSigners), as SHA-256 digests. */
    @Suppress("DEPRECATION")
    private fun facts(info: PackageInfo): ApkFacts? {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val digests = signatures.orEmpty().map { ApkCheck.signerDigest(it.toByteArray()) }.toSet()
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val name = info.packageName ?: return null
        return ApkFacts(name, code, digests)
    }

    /** This app for the updater: the release name without the `-debug` / `-qa` suffix of test builds, the phone's ABIs, the add-on's version. */
    fun installedApp(context: Context): InstalledApp? {
        val facts = installed(context) ?: return null
        val name = BuildConfig.VERSION_NAME.removeSuffix("-debug").removeSuffix("-qa")
        return InstalledApp(facts, name, Build.SUPPORTED_ABIS.toList(), addonVersionName(context))
    }

    private fun addonVersionName(context: Context): String? {
        val pm = context.packageManager
        for (pkg in listOf(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.ADDON_DEBUG_PACKAGE)) {
            try {
                val name = if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)).versionName
                else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0).versionName
                if (name != null) return name
            } catch (_: PackageManager.NameNotFoundException) {
                // not installed
            }
        }
        return null
    }

    /**
     * The phone as the add-on's download sees it: the release add-on's package if it is installed (its facts, its version name),
     * the keyboard's own certificates as the ones a download must carry, the phone's ABIs. Null when the keyboard's own
     * signature cannot be read. A debug or QA keyboard may not install it ([UpdateContext.canInstall]): its key is not the
     * release key.
     */
    fun addonContext(context: Context): UpdateContext? {
        val own = installed(context) ?: return null
        val info = packageInfo(context, UpdateTarget.VOICE.packageName)
        val addon = info?.let(::facts)
        val name = info?.versionName?.removeSuffix("-debug")?.removeSuffix("-qa")
        return UpdateContext(
            UpdateTarget.VOICE, addon, name, own.signers, Build.SUPPORTED_ABIS.toList(),
            canInstall = own.packageName == InstalledApp.RELEASE_PACKAGE,
        )
    }

    fun inspector(context: Context): ApkInspector = ApkInspector { archive(context.applicationContext, it) }
}
