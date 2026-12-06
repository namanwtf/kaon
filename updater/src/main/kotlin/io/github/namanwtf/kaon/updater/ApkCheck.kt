package io.github.namanwtf.kaon.updater

import java.security.MessageDigest

/** What the check needs to know about an APK (a file on disk or the installed app); the app fills it from PackageManager. */
data class ApkFacts(
    val packageName: String,
    val versionCode: Long,
    /** SHA-256 (lower-case hex) of every signing certificate, see [signerDigest]. All signers count, not only the first. */
    val signers: Set<String>,
)

object ApkCheck {
    /** SHA-256 of a DER certificate, as lower-case hex. */
    fun signerDigest(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }

    sealed interface Result {
        data object Ok : Result
        data object Unreadable : Result
        data class WrongPackage(val found: String) : Result
        data object NotNewer : Result
        data object SignerMismatch : Result

        /** The installed copy of the package is signed with another key than the download, so Android would refuse the update. */
        data object InstalledSignerDiffers : Result
    }

    /**
     * Whether [candidate] (the downloaded APK, null when it could not be read) may replace [installed]: same package, a higher
     * version code, and exactly the same set of signing certificates.
     */
    fun check(installed: ApkFacts, candidate: ApkFacts?): Result =
        check(installed.packageName, installed, installed.signers, candidate)

    /**
     * The general rule, for any [UpdateTarget]: [candidate] must be a readable, signed APK of [expectedPackage]; when a copy is
     * [installed] its version code must be higher (never a downgrade, never the same build again) and its signers must be the
     * candidate's too; and the candidate must carry exactly [trustedSigners] (every certificate, not only the first).
     */
    fun check(expectedPackage: String, installed: ApkFacts?, trustedSigners: Set<String>, candidate: ApkFacts?): Result = when {
        candidate == null || candidate.signers.isEmpty() -> Result.Unreadable
        candidate.packageName != expectedPackage -> Result.WrongPackage(candidate.packageName)
        installed != null && candidate.versionCode <= installed.versionCode -> Result.NotNewer
        trustedSigners.isEmpty() || candidate.signers != trustedSigners -> Result.SignerMismatch
        installed != null && installed.signers != candidate.signers -> Result.InstalledSignerDiffers
        else -> Result.Ok
    }

    fun toError(result: Result): UpdateError? = when (result) {
        Result.Ok -> null
        Result.Unreadable -> UpdateError(ErrorKind.UNREADABLE_APK)
        is Result.WrongPackage -> UpdateError(ErrorKind.WRONG_PACKAGE, result.found)
        Result.NotNewer -> UpdateError(ErrorKind.NOT_NEWER)
        Result.SignerMismatch -> UpdateError(ErrorKind.SIGNER_MISMATCH)
        Result.InstalledSignerDiffers -> UpdateError(ErrorKind.ADDON_SIGNER_DIFFERS)
    }
}
