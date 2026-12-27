package io.github.namanwtf.kaon.translate

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/**
 * The translation engine as a download (docs/TRANSLATE.md, "The engine is a download"): `libkaontranslate.so` is not in the APK.
 * tools/translate/build_engine.sh builds it reproducibly for each ABI, and this pin, compiled into the app from `engine.tsv`,
 * says which file the app accepts: its [name] in Kaon's release `translate-engine-1`, its SHA-256 and its exact size.
 */
data class EnginePin(val abi: String, val name: String, val sha256: String, val bytes: Long)

/** An engine of an earlier [release] (`translate-engine-M`) that the app still accepts on the phone, by its [pin]. */
data class OlderEngine(val release: String, val pin: EnginePin) {
    val number: Int get() = release.substringAfterLast('-').toInt()
}

/**
 * The pins of `engine.tsv`, one per ABI (arm64-v8a, x86_64): read by the app, by tools/translate/build_engine.sh and by CI.
 * [release] is the release that carries them (`translate-engine-N`, the file's `release` line): new pins need a new tag.
 *
 * [older]: the engines of earlier releases that a phone may still have (the file's `older` lines: `translate-engine-1`, which
 * 0.1.31 to 0.1.37 downloaded). One that is on the phone is used as it is, never downloaded again: an update of Kaon keeps
 * translation working without a download ([EngineStore.installedPin]). CI checks each against that release's manifest.
 */
class EngineCatalog(val pins: List<EnginePin>, val release: String = FIRST_RELEASE, val older: List<OlderEngine> = emptyList()) {
    fun pin(abi: String?): EnginePin? = pins.firstOrNull { it.abi == abi }

    /** The older engines for [abi], newest first. */
    fun older(abi: String?): List<OlderEngine> = older.filter { it.pin.abi == abi }.sortedByDescending { it.number }

    companion object {
        /** Where the pins are among the app's Java resources (an absolute path: a minified build finds it too). */
        const val RESOURCE = "/io/github/namanwtf/kaon/translate/engine.tsv"

        val BUILT_IN: EngineCatalog by lazy {
            val stream = EngineCatalog::class.java.getResourceAsStream(RESOURCE) ?: error("engine.tsv is missing from the build")
            stream.use { parse(it) }
        }

        const val FIRST_RELEASE = "translate-engine-1"
        private val RELEASE = Regex("translate-engine-([1-9][0-9]{0,3})")
        private val PIN = Regex("[0-9a-f]{64}")
        private val ABI = Regex("arm64-v8a|x86_64")
        private val NAME = Regex("libkaontranslate-(arm64-v8a|x86_64)\\.so")

        /**
         * `abi name sha256 bytes`, tab separated, `#` starts a comment, one `release<TAB>translate-engine-N` line, and
         * `older<TAB>translate-engine-M<TAB>abi name sha256 bytes` lines for engines of earlier releases (M below N). A
         * malformed line is an error (a test reads the file).
         */
        fun parse(input: InputStream): EngineCatalog {
            val pins = ArrayList<EnginePin>()
            val releases = ArrayList<String>()
            val older = ArrayList<OlderEngine>()
            fun pinOf(f: List<String>, line: String): EnginePin {
                require(f.size == 4) { "engine line has ${f.size} fields: $line" }
                require(ABI.matches(f[0])) { "bad ABI: ${f[0]}" }
                require(NAME.matches(f[1]) && f[1] == "libkaontranslate-${f[0]}.so") { "bad file name: ${f[1]}" }
                require(PIN.matches(f[2])) { "bad SHA-256 for ${f[1]}" }
                val bytes = f[3].toLong()
                require(bytes > 0) { "bad size for ${f[1]}" }
                return EnginePin(f[0], f[1], f[2], bytes)
            }
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && RELEASE.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                if (f[0] == "older") {
                    require(f.size == 6 && RELEASE.matches(f[1])) { "bad older line: $line" }
                    older += OlderEngine(f[1], pinOf(f.drop(2), line))
                    return@forEachLine
                }
                pins += pinOf(f, line)
            }
            require(pins.map { it.abi }.toSet().size == pins.size) { "an ABI is pinned twice" }
            require(releases.size == 1) { "engine.tsv needs one release line, has ${releases.size}" }
            val number = RELEASE.matchEntire(releases[0])!!.groupValues[1].toInt()
            require(older.all { it.number < number }) { "an older engine of a release that is not earlier than ${releases[0]}" }
            require(older.map { it.release to it.pin.abi }.toSet().size == older.size) { "an older engine named twice" }
            require(older.none { o -> pins.any { it.sha256 == o.pin.sha256 } }) { "an older engine that is the current one" }
            return EngineCatalog(pins, releases[0], older)
        }
    }
}

/**
 * The engine on the phone: `<root>/engine/libkaontranslate-<abi>.so` with its pin note, in the same private no-backup folder as
 * the models ([ModelStore]). [pin] is null where there is no engine for the phone (a 32-bit phone): nothing is ever installed.
 *
 * [installed] is the cheap check (the note and the exact size, as for a model); [verifiedFile] hashes the whole file and is
 * what the engine's process asks before it loads the library: code is loaded only when its bytes are exactly the pinned ones.
 */
class EngineStore(val root: File, val pin: EnginePin?, val older: List<OlderEngine> = emptyList()) {
    val dir: File get() = File(root, FOLDER)

    val file: File? get() = pin?.let { File(dir, it.name) }

    /** The pinned engine is on the phone (the cheap check). */
    fun installed(): Boolean = pin != null && ModelStore.verified(dir, pin.name, pin.sha256, pin.bytes)

    /**
     * The pin of the engine on the phone: the pinned one, else an older engine the catalog still accepts (`translate-engine-1`
     * kept from 0.1.37: it translates, one model at a time), else null. The cheap check, as [installed].
     */
    fun installedPin(): EnginePin? = when {
        pin == null -> null
        installed() -> pin
        else -> older.firstOrNull { it.pin.abi == pin.abi && ModelStore.verified(dir, it.pin.name, it.pin.sha256, it.pin.bytes) }?.pin
    }

    /** The older engine on the phone, when it is one (not the pinned one): it works, and the pinned one is an update to offer. */
    fun olderInstalled(): OlderEngine? = installedPin()?.let { p -> older.firstOrNull { it.pin == p } }

    /**
     * The library when it is installed, read-only and its SHA-256 is its pin ([installedPin]: the pinned one or an accepted
     * older engine's; read in full: a few tens of milliseconds), else
     * null. Read-only is applied again first (as the download left it), and checked: a file that cannot be made read-only is
     * never handed to the loader. On the phone the engine's process uses the app's VerifiedEngine instead, which hashes and
     * loads one open file; this is the same check by path (the JVM tests, and what the settings show).
     */
    fun verifiedFile(): File? {
        val p = installedPin() ?: return null
        val f = File(dir, p.name)
        f.setReadOnly()
        if (!readOnly(f)) return null
        return f.takeIf { sha256(it) == p.sha256 }
    }

    /** The room the engine takes (the library, its note, a partial download). */
    fun bytesOnDisk(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** Deletes the engine (and anything else in its folder: an engine of an older Kaon). */
    fun remove(): Boolean = !dir.exists() || dir.deleteRecursively()

    companion object {
        const val FOLDER = "engine"

        fun sha256(file: File): String? = try {
            file.inputStream().use(::sha256)
        } catch (_: IOException) {
            null
        }

        /** The SHA-256 of what [input] holds from where it is to its end (not closed here). */
        fun sha256(input: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** Nobody may write [file]: no write permission for its owner, group or others (not File.canWrite, which root passes). */
        fun readOnly(file: File): Boolean = try {
            val write = setOf(PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE)
            Files.getPosixFilePermissions(file.toPath()).none { it in write }
        } catch (_: UnsupportedOperationException) {
            !file.canWrite()
        } catch (_: IOException) {
            false
        }
    }
}
