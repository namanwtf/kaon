package io.github.namanwtf.kaon.updater

/**
 * What the updater is fetching and installing: the keyboard itself, or the optional Kaon Voice add-on. Everything that differs
 * between the two is here (which package the file must be, how its release asset is named, how big it may be, where it is
 * kept while it is checked); the host policy, the checksum list, the download, the checks and the installer are the same code.
 */
class UpdateTarget private constructor(
    /** A short name for logs and tests. */
    val id: String,
    /** The package name the downloaded APK must have. Duplicates the applicationId in the module's build file; a test compares them. */
    val packageName: String,
    /** Release assets are `<assetPrefix>-<version>-<abi>.apk`. */
    val assetPrefix: String,
    /**
     * True when the asset's version is the release's own version (the keyboard); false when the add-on carries a version of its
     * own, which can be older than the release it is published with.
     */
    val versionedByRelease: Boolean,
    /** The most bytes an APK of this target may have: a download is stopped, and a release that lists more is refused. */
    val maxApkBytes: Long,
    /** The name of the file in the work directory. */
    val workFileName: String,
    /** About how big the download is, for a button that must show it before anything is requested (the real size is shown later). */
    val approxMegabytes: Int,
) {
    companion object {
        /** The keyboard: about 40 MB, so 100 MB leaves room for growth and still stops a wrong or hostile response. */
        val KEYBOARD = UpdateTarget("keyboard", "io.github.namanwtf.kaon", "kaon", true, 100L * 1024 * 1024, "kaon-update.apk", 40)

        /**
         * The Kaon Voice add-on: about 60 MB (the speech model is inside), and the universal APK, which holds the libraries
         * of every ABI, is the biggest. 128 MB is twice that: enough that a model upgrade does not need a new keyboard
         * release, still a hard bound on what one tap can write to the phone.
         */
        val VOICE = UpdateTarget("voice", "io.github.namanwtf.kaon.voice", "kaon-voice", false, 128L * 1024 * 1024, "kaon-voice-update.apk", 60)
    }
}

/**
 * The phone as seen from one [UpdateTarget]: what of the target is installed, which signing certificates a download must
 * carry, and what the phone can run. The app fills it from PackageManager; tests fill it with fakes.
 */
class UpdateContext(
    val target: UpdateTarget,
    /** The installed copy of the target's package, or null when it is not installed (the add-on, before the first install). */
    val installed: ApkFacts?,
    /** The installed copy's version name (without a `-debug` / `-qa` build suffix), or null when it is not installed. */
    val installedVersionName: String?,
    /**
     * The certificates (all of them) a downloaded APK must be signed with: the keyboard's own. For the keyboard that is the
     * installed copy's, which Android also requires; for the add-on it is the keyboard's, because the two are signed with
     * the same release key and the keyboard talks only to an add-on signed like itself.
     */
    val trustedSigners: Set<String>,
    /** Build.SUPPORTED_ABIS, most preferred first. */
    val supportedAbis: List<String>,
    /** False for debug and QA builds, which a release cannot replace (and whose key is not the release key). */
    val canInstall: Boolean,
    /** For the keyboard: the installed add-on's version name, only to say that the release has a newer one. */
    val addonVersionName: String? = null,
) {
    companion object {
        fun keyboard(app: InstalledApp) = UpdateContext(
            UpdateTarget.KEYBOARD, app.facts, app.versionName, app.facts.signers, app.supportedAbis, app.canSelfUpdate, app.voiceVersionName,
        )
    }
}
