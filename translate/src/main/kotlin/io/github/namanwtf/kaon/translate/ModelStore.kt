package io.github.namanwtf.kaon.translate

import java.io.File
import java.io.IOException

/**
 * Where the downloaded models live on the phone and whether they are complete: `<root>/<direction>/<file>`, unpacked, each
 * with a pin note (`<file>.sha256`, [NOTE_SUFFIX]) holding the SHA-256 the download was verified against. [root] is in the
 * app's private no-backup folder: other apps cannot read it, Android's backup leaves it out, and Settings, Translation deletes it.
 *
 * A direction counts as installed only when all three of its files are there and each note equals this build's pin for it
 * ([ModelCatalog]) and its size is the unpacked size the catalog lists: a file without a note, verified for another pin (an
 * older or newer Kaon), or cut short or grown since (a damaged disk, a full disk while a backup tool copied it) counts as
 * missing and is downloaded again. The size matters: the engine reads a model file without bounds checks, so a truncated one
 * must never reach it. Checking is a few file lookups and 64-byte reads, never a hash of the whole file.
 *
 * Nothing here touches the network: the download is the settings' job (`updates/TranslationModelsController`).
 */
class ModelStore(val root: File, private val catalog: ModelCatalog = ModelCatalog.BUILT_IN) {

    fun dir(direction: Direction): File = File(root, direction.id)

    fun file(model: DirectionModel, kind: FileKind): File = File(dir(model.direction), model.file(kind).localName)

    fun installed(direction: Direction): Boolean {
        val model = catalog.model(direction) ?: return false
        return model.files.all { verified(dir(direction), it.localName, it.sha256, it.unpackedBytes) }
    }

    /** Both directions of [code] are on the phone. */
    fun languageInstalled(code: String): Boolean {
        val lang = catalog.language(code) ?: return false
        return lang.directions.all { installed(it.direction) }
    }

    /** The languages whose two directions are on the phone, in the catalog's order. */
    fun installedLanguages(): List<String> = catalog.languages.filter { languageInstalled(it.code) }.map { it.code }

    /** True when at least one language can be translated: what makes the keyboard's translate button appear. */
    fun anyInstalled(): Boolean = catalog.languages.any { languageInstalled(it.code) }

    /** Bytes the files of [code] take (finished, partial and notes). */
    fun bytesOnDisk(code: String): Long {
        val lang = catalog.language(code) ?: return 0
        return lang.directions.sumOf { m -> dir(m.direction).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L }
    }

    /** Deletes everything of [code] (both directions, partial downloads included). */
    fun remove(code: String): Boolean {
        val lang = catalog.language(code) ?: return true
        var ok = true
        for (m in lang.directions) {
            val d = dir(m.direction)
            d.listFiles()?.forEach { if (!it.delete()) ok = false }
            if (d.exists() && !d.delete()) ok = false
        }
        return ok
    }

    /** Deletes every model, and anything else in the folder (a model of an older Kaon that this one no longer lists). */
    fun removeAll(): Boolean = !root.exists() || root.deleteRecursively()

    /**
     * The route from [from] to [to]: one direction when either is English, otherwise two through English (Hindi to Spanish is
     * Hindi to English, then English to Spanish). Null when a direction is not in the catalog.
     */
    fun route(from: String, to: String): List<Direction>? = routeOf(from, to)?.takeIf { r -> r.all { catalog.model(it) != null } }

    /** [route] when every direction of it is installed. */
    fun installedRoute(from: String, to: String): List<Direction>? = route(from, to)?.takeIf { r -> r.all { installed(it) } }

    companion object {
        /** The pin note's suffix: the same as the downloader's `ModelDownloader.PIN_SUFFIX` (a test compares the two). */
        const val NOTE_SUFFIX = ".sha256"

        private val PIN = Regex("[0-9a-f]{64}")

        fun routeOf(from: String, to: String): List<Direction>? = when {
            from == to -> null
            from == ModelCatalog.ENGLISH || to == ModelCatalog.ENGLISH -> listOf(Direction(from, to))
            else -> listOf(Direction(from, ModelCatalog.ENGLISH), Direction(ModelCatalog.ENGLISH, to))
        }

        /** [name] is in [dir], [bytes] long (any length but 0 when [bytes] is 0), and its note says it was verified against [pin]. */
        fun verified(dir: File, name: String, pin: String, bytes: Long = 0): Boolean {
            if (!PIN.matches(pin)) return false
            val f = File(dir, name)
            if (!f.isFile || f.length() == 0L) return false
            if (bytes > 0 && f.length() != bytes) return false
            val note = File(dir, name + NOTE_SUFFIX)
            return try {
                note.isFile && note.length() <= 256 && note.readText().trim().lowercase() == pin
            } catch (_: IOException) {
                false
            }
        }
    }
}
