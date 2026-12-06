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
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
import java.io.File

/** Reads package, version code and signing certificates the way the system sees them (installed app, or an APK file). */
object PackageFacts {

    @Suppress("DEPRECATION")
    private val SIGNATURE_FLAG: Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** The facts of this installed app, or null if the system cannot tell (no signing certificates). */
    fun installed(context: Context): ApkFacts? {
        val pm = context.packageManager
        val info = try {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(SIGNATURE_FLAG.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageInfo(context.packageName, SIGNATURE_FLAG)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return facts(info)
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

    fun inspector(context: Context): ApkInspector = ApkInspector { archive(context.applicationContext, it) }
}
