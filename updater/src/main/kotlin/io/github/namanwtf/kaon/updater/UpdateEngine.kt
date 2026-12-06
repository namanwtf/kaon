package io.github.namanwtf.kaon.updater

import java.io.File

/** The running app, as the updater needs to know it. The app fills it in from PackageManager and BuildConfig. */
data class InstalledApp(
    /** The package name of this build. Releases are published for [RELEASE_PACKAGE] only. */
    val facts: ApkFacts,
    /** The version name without a build suffix (`-debug`, `-qa`). */
    val versionName: String,
    /** Build.SUPPORTED_ABIS, most preferred first. */
    val supportedAbis: List<String>,
    /** The installed Kaon Voice add-on's version name, or null when it is not installed. */
    val voiceVersionName: String? = null,
) {
    /** A debug or QA build has another application id than the published APKs, so a release cannot replace it. */
    val canSelfUpdate: Boolean get() = facts.packageName == RELEASE_PACKAGE

    companion object {
        const val RELEASE_PACKAGE = "io.github.namanwtf.kaon"
    }
}

/** A newer release that can be downloaded: the release, the APK for this phone and its checksum file. */
class UpdateOffer(
    val release: Release,
    val apk: ReleaseAsset,
    val checksums: ReleaseAsset,
    /** A newer Kaon Voice add-on is in this release than the installed one (only ever mentioned, never downloaded here). */
    val newerVoiceAddon: SemVer?,
)

sealed interface CheckResult {
    /** [latest] is the newest published version; the installed one is the same or newer. */
    data class UpToDate(val installed: SemVer, val latest: SemVer) : CheckResult
    data class Available(val offer: UpdateOffer) : CheckResult
}

/** What the screens show. [UpdateEngine] never holds one; the app's controller moves through them. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: String, val newerVoiceAddon: String? = null, val releasePage: String? = null) : UpdateState
    data class Available(val offer: UpdateOffer) : UpdateState
    data class Downloading(val offer: UpdateOffer, val done: Long, val total: Long) : UpdateState

    /** Downloaded and verified (checksum, package, version, signer); waiting for the tap on Install. */
    data class Ready(val offer: UpdateOffer, val apk: VerifiedApk) : UpdateState {
        val file: File get() = apk.file
    }

    /** "Install unknown apps" must be allowed for Kaon; the settings page was opened. */
    data class NeedsInstallPermission(val offer: UpdateOffer, val apk: VerifiedApk) : UpdateState {
        val file: File get() = apk.file
    }
    data class Installing(val offer: UpdateOffer) : UpdateState

    /** Android's installer is asking the user to confirm. */
    data class WaitingForConfirmation(val offer: UpdateOffer) : UpdateState

    /** [offer] is kept (when there is one) so that the failed step can be tried again. */
    data class Failed(val error: UpdateError, val offer: UpdateOffer? = null) : UpdateState

    val busy: Boolean get() = this is Checking || this is Downloading || this is Installing || this is WaitingForConfirmation
}

/**
 * An APK that passed every check, with the SHA-256 (lower-case hex) of the bytes that were checked. The installer step hashes
 * what it copies and compares it with [sha256], so a file that changed on disk after the checks is not installed.
 */
class VerifiedApk(val file: File, val sha256: String)

/** Reads an APK file's package, version and signers (PackageManager.getPackageArchiveInfo on a phone); null when it cannot be read. */
fun interface ApkInspector {
    fun inspect(file: File): ApkFacts?
}

/**
 * The update check and the verified download, blocking, for the app to run on a background thread after a tap.
 * Nothing here installs anything.
 */
class UpdateEngine(
    private val fetcher: Fetcher,
    private val installed: InstalledApp,
    private val inspector: ApkInspector,
    private val workDir: File,
) {
    /** Asks GitHub for the latest release and compares it with the installed version. */
    fun check(cancel: CancelToken = CancelToken()): CheckResult {
        val have = SemVer.parse(installed.versionName)
            ?: throw UpdateException(ErrorKind.BAD_RESPONSE, "the installed version is not a version")
        val json = try {
            fetcher.getText(UpdateSource.LATEST_RELEASE_URL, ReleaseParser.MAX_BYTES, "application/vnd.github+json", cancel)
        } catch (e: UpdateException) {
            // GitHub answers 404 for "latest" when nothing has been published (yet): that is not a fault to retry later
            if (e.error.kind == ErrorKind.HTTP && e.error.detail == "404") throw UpdateException(ErrorKind.NO_STABLE_RELEASE, "no release published", e)
            throw e
        }
        val release = ReleaseParser.parse(json)
        // never a downgrade, and nothing to do for the same version
        if (release.version <= have) return CheckResult.UpToDate(have, release.version)
        val apk = AssetSelection.keyboardApk(release, installed.supportedAbis)
            ?: throw UpdateException(ErrorKind.NO_MATCHING_APK)
        val sums = AssetSelection.checksums(release)
            ?: throw UpdateException(ErrorKind.NO_CHECKSUM, "no ${UpdateSource.CHECKSUMS_NAME} in the release")
        val voice = AssetSelection.voiceVersion(release)
        val installedVoice = installed.voiceVersionName?.let { SemVer.parse(it) }
        val newerVoice = if (voice != null && installedVoice != null && voice > installedVoice) voice else null
        return CheckResult.Available(UpdateOffer(release, apk, sums, newerVoice))
    }

    /**
     * Downloads the offer's APK into the work directory, then checks it, in this order: the SHA-256 against the published
     * SHA256SUMS.txt, then the APK itself (same package, higher version code, the same signing certificates as the installed
     * app). A file that fails any check is deleted. Returns the verified file and the digest it was verified with.
     */
    fun download(offer: UpdateOffer, cancel: CancelToken, progress: (Long, Long) -> Unit): VerifiedApk {
        if (!installed.canSelfUpdate) throw UpdateException(ErrorKind.TEST_BUILD)
        clean()
        if (!workDir.isDirectory && !workDir.mkdirs()) throw UpdateException(ErrorKind.STORAGE, "no cache directory")
        val dest = File(workDir, APK_FILE)
        try {
            val sums = Checksums.parse(fetcher.getText(offer.checksums.url, Checksums.MAX_BYTES, "text/plain", cancel))
            val expected = sums[offer.apk.name] ?: throw UpdateException(ErrorKind.NO_CHECKSUM, "no entry for ${offer.apk.name}")
            fetcher.download(offer.apk.url, dest, MAX_APK_BYTES, offer.apk.size, cancel, progress)
            cancel.throwIfCancelled()
            val actual = Checksums.sha256(dest)
            if (!actual.equals(expected, ignoreCase = true)) throw UpdateException(ErrorKind.CHECKSUM_MISMATCH)
            val problem = ApkCheck.toError(ApkCheck.check(installed.facts, inspector.inspect(dest)))
            if (problem != null) throw UpdateException(problem)
            return VerifiedApk(dest, actual.lowercase())
        } catch (e: Throwable) {
            dest.delete()
            throw e
        }
    }

    /** Removes everything the updater left in its work directory. */
    fun clean() {
        workDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        /** The APK is about 40 MB; this stops a wrong or hostile response from filling the phone. */
        const val MAX_APK_BYTES = 100L * 1024 * 1024
        const val APK_FILE = "kaon-update.apk"
    }
}
