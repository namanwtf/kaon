package io.github.namanwtf.kaon.keyboard.stickers

import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * Unpacks the downloaded sticker archive (already checked against its pin) into `files/stickers/pack/`, through a new folder
 * that replaces the old one only when everything is in it: the pack is whole or absent. Only the index, the notice and plain
 * picture names are taken ([StickerFiles.NAME]; no folder, no path), each at most [MAX_FILE] bytes and [MAX_TOTAL] in all,
 * and every listed picture must be there. Then the archive goes. Call off the main thread.
 */
object StickerPack {
    const val MAX_FILE = 1L shl 20
    const val MAX_TOTAL = 64L shl 20
    private const val MAX_FILES = 4000

    /** Unpacks [zip] (whose SHA-256 is [pin]) for [filesDir]; false, with nothing changed, when it is not a sticker archive. */
    fun install(zip: File, filesDir: File, pin: String): Boolean {
        val root = StickerFiles.root(filesDir)
        val dest = StickerFiles.pack(filesDir)
        val tmp = File(root, "pack.tmp")
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) return false
        try {
            var total = 0L
            var count = 0
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name
                    val ok = !e.isDirectory && (name == StickerFiles.INDEX || name == NOTICE || StickerFiles.NAME.matches(name))
                    if (!ok || ++count > MAX_FILES) return false
                    val out = File(tmp, name)
                    if (out.exists()) return false
                    var size = 0L
                    out.outputStream().use { o ->
                        while (true) {
                            val n = z.read(buf)
                            if (n < 0) break
                            size += n
                            total += n
                            if (size > MAX_FILE || total > MAX_TOTAL) return false
                            o.write(buf, 0, n)
                        }
                    }
                }
            }
            val index = File(tmp, StickerFiles.INDEX)
            if (!index.isFile) return false
            val listed = StickerCatalog.parseIndex(index.readText())
            if (listed.isEmpty() || listed.any { !File(tmp, it.first).isFile }) return false
            File(tmp, StickerFiles.PIN).writeText(pin)
            val old = File(root, "pack.old")
            old.deleteRecursively()
            if (dest.exists() && !dest.renameTo(old)) return false
            if (!tmp.renameTo(dest)) {
                old.renameTo(dest)
                return false
            }
            old.deleteRecursively()
            zip.delete()
            return true
        } catch (_: IOException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false // a damaged name in the archive
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Deletes the pack (the user's own stickers stay). */
    fun remove(filesDir: File) {
        // the pin note first, so that a pack half deleted is never taken as whole
        File(StickerFiles.pack(filesDir), StickerFiles.PIN).delete()
        StickerFiles.pack(filesDir).deleteRecursively()
        StickerFiles.download(filesDir).deleteRecursively()
    }

    /** The pack's licence notice (a few hundred bytes), or null when the pack is not on the phone. */
    fun notice(filesDir: File): String? {
        if (!StickerFiles.packInstalled(filesDir)) return null
        val f = File(StickerFiles.pack(filesDir), NOTICE)
        return try {
            if (f.length() in 1..MAX_NOTICE) f.readText().trim() else null
        } catch (_: IOException) {
            null
        }
    }

    private const val MAX_NOTICE = 16L * 1024

    /** The pack's size on the phone. */
    fun bytes(filesDir: File): Long = StickerFiles.pack(filesDir).listFiles()?.sumOf { it.length() } ?: 0L

    const val NOTICE = "NOTICE.txt"
}
