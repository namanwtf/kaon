package io.github.namanwtf.kaon.updater

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Picks the files of a release. Names are those of the release workflow: `kaon-<version>-<abi>.apk`, `kaon-voice-<version>-<abi>.apk`, SHA256SUMS.txt. */
object AssetSelection {
    const val UNIVERSAL = "universal"

    /**
     * The keyboard APK for this phone: the first of [supportedAbis] (the phone's own order of preference, Build.SUPPORTED_ABIS)
     * that the release has an APK for, else the universal APK, else null. Only exact `kaon-<version>-<abi>.apk` names count,
     * so the add-on's `kaon-voice-...` files are never picked.
     */
    fun keyboardApk(release: Release, supportedAbis: List<String>): ReleaseAsset? {
        val byName = release.assets.associateBy { it.name }
        for (abi in supportedAbis + UNIVERSAL) {
            byName["kaon-${release.version}-$abi.apk"]?.let { return it }
        }
        return null
    }

    /**
     * The APK of [target] for this phone. The keyboard's has the release's own version ([keyboardApk]). The add-on carries its
     * own version, which can be older than the release's: the highest stable version the release has an add-on APK for is
     * taken, and only that one (an older add-on never stands in for a newer one that has no APK for this phone), then the first
     * of [supportedAbis] that has a file, else the universal one.
     */
    fun apk(release: Release, target: UpdateTarget, supportedAbis: List<String>): ReleaseAsset? {
        if (target.versionedByRelease) return keyboardApk(release, supportedAbis)
        val newest = addonVersion(release, target) ?: return null
        val byName = release.assets.associateBy { it.name }
        for (abi in supportedAbis + UNIVERSAL) {
            byName["${target.assetPrefix}-$newest-$abi.apk"]?.let { return it }
        }
        return null
    }

    /** The highest add-on version (a stable one) that the release carries an APK for, whatever the ABI, or null. */
    fun addonVersion(release: Release, target: UpdateTarget = UpdateTarget.VOICE): SemVer? {
        val pattern = Regex("^" + Regex.escape(target.assetPrefix) + "-(.+)-(arm64-v8a|armeabi-v7a|x86_64|universal)\\.apk$")
        return release.assets.mapNotNull { a -> pattern.matchEntire(a.name)?.let { SemVer.parse(it.groupValues[1]) } }
            .filter { !it.isPreRelease }.maxOrNull()
    }

    fun checksums(release: Release): ReleaseAsset? = release.assets.firstOrNull { it.name == UpdateSource.CHECKSUMS_NAME }

    /** The highest add-on version the release carries an APK for, or null if it has none. Used only to say that a newer add-on exists. */
    fun voiceVersion(release: Release): SemVer? = addonVersion(release, UpdateTarget.VOICE)
}

/** SHA256SUMS.txt (`sha256sum` output: `<64 hex digits>  <file name>`, `*` before the name in binary mode). */
object Checksums {
    const val MAX_BYTES = 64L * 1024

    /** File name to lower-case hex SHA-256. A name listed twice with different digests makes the whole file unusable (an empty map). */
    fun parse(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        val line = Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""")
        for (raw in text.lineSequence()) {
            val m = line.matchEntire(raw.trimEnd('\r')) ?: continue
            val name = m.groupValues[2]
            val hex = m.groupValues[1].lowercase()
            val previous = out.put(name, hex)
            if (previous != null && previous != hex) return emptyMap()
        }
        return out
    }

    fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = try { input.read(buf) } catch (e: IOException) { throw UpdateException(ErrorKind.STORAGE, "read", e) }
            if (n < 0) break
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** True when [file] hashes to [expectedHex] (case-insensitive). */
    fun matches(file: File, expectedHex: String): Boolean = sha256(file).equals(expectedHex, ignoreCase = true)
}
