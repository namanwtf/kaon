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

/**
 * The pins of `engine.tsv`, one per ABI (arm64-v8a, x86_64): read by the app, by tools/translate/build_engine.sh and by CI.
 * [release] is the release that carries them (`translate-engine-N`, the file's `release` line): new pins need a new tag.
 */
class EngineCatalog(val pins: List<EnginePin>, val release: String = FIRST_RELEASE) {
    fun pin(abi: String?): EnginePin? = pins.firstOrNull { it.abi == abi }

    companion object {
        /** Where the pins are among the app's Java resources (an absolute path: a minified build finds it too). */
        const val RESOURCE = "/io/github/namanwtf/kaon/translate/engine.tsv"

        val BUILT_IN: EngineCatalog by lazy {
            val stream = EngineCatalog::class.java.getResourceAsStream(RESOURCE) ?: error("engine.tsv is missing from the build")
            stream.use { parse(it) }
        }

        const val FIRST_RELEASE = "translate-engine-1"
        private val RELEASE = Regex("translate-engine-[1-9][0-9]{0,3}")
        private val PIN = Regex("[0-9a-f]{64}")
        private val ABI = Regex("arm64-v8a|x86_64")
        private val NAME = Regex("libkaontranslate-(arm64-v8a|x86_64)\\.so")

        /**
         * `abi name sha256 bytes`, tab separated, `#` starts a comment, and one `release<TAB>translate-engine-N` line. A
         * malformed line is an error (a test reads the file).
         */
        fun parse(input: InputStream): EngineCatalog {
            val pins = ArrayList<EnginePin>()
            val releases = ArrayList<String>()
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && RELEASE.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                require(f.size == 4) { "engine line has ${f.size} fields: $line" }
                require(ABI.matches(f[0])) { "bad ABI: ${f[0]}" }
                require(NAME.matches(f[1]) && f[1] == "libkaontranslate-${f[0]}.so") { "bad file name: ${f[1]}" }
                require(PIN.matches(f[2])) { "bad SHA-256 for ${f[1]}" }
                val bytes = f[3].toLong()
                require(bytes > 0) { "bad size for ${f[1]}" }
                pins += EnginePin(f[0], f[1], f[2], bytes)
            }
            require(pins.map { it.abi }.toSet().size == pins.size) { "an ABI is pinned twice" }
            require(releases.size == 1) { "engine.tsv needs one release line, has ${releases.size}" }
            return EngineCatalog(pins, releases[0])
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
class EngineStore(val root: File, val pin: EnginePin?) {
    val dir: File get() = File(root, FOLDER)

    val file: File? get() = pin?.let { File(dir, it.name) }

    fun installed(): Boolean = pin != null && ModelStore.verified(dir, pin.name, pin.sha256, pin.bytes)

    /**
     * The library when it is installed, read-only and its SHA-256 is the pin (read in full: a few tens of milliseconds), else
     * null. Read-only is applied again first (as the download left it), and checked: a file that cannot be made read-only is
     * never handed to the loader. On the phone the engine's process uses the app's VerifiedEngine instead, which hashes and
     * loads one open file; this is the same check by path (the JVM tests, and what the settings show).
     */
    fun verifiedFile(): File? {
        val p = pin ?: return null
        if (!installed()) return null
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
