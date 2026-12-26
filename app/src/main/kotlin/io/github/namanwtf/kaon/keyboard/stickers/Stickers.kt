package io.github.namanwtf.kaon.keyboard.stickers

import java.io.File

/**
 * One sticker: a WebP picture in Kaon's private storage ([file]), from the downloaded pack (with the [emoji] it shows, whose
 * names and keywords find it in the search) or one of the user's own (no emoji). [id] names it in the recents: `p/<file>` or
 * `o/<file>`.
 */
class Sticker(val id: String, val file: File, val emoji: String?) {
    val own: Boolean get() = id.startsWith(OWN)

    override fun equals(other: Any?) = other is Sticker && other.id == id
    override fun hashCode() = id.hashCode()

    companion object {
        const val PACK = "p/"
        const val OWN = "o/"
    }
}

/**
 * Where stickers live (docs/STICKERS.md): `files/stickers/pack/` (the downloaded pack, unpacked: its index `stickers.txt`, its
 * notice and the pictures) and `files/stickers/own/` (the user's own, copied there from the photo picker). Only these two
 * folders are served to other apps, by [StickerProvider], one picture at a time to the app it is sent to.
 */
object StickerFiles {
    const val INDEX = "stickers.txt"
    const val HEADER = "kaon-stickers 1"

    /** The pin of the archive the pack was unpacked from (to know it is whole and which one it is). */
    const val PIN = "pin.txt"

    /** A picture's name: what the pack's index may list and what an own sticker is called; nothing else is ever read. */
    val NAME = Regex("[0-9a-z_-]{1,64}\\.webp")

    fun root(filesDir: File) = File(filesDir, "stickers")
    fun pack(filesDir: File) = File(root(filesDir), "pack")
    fun own(filesDir: File) = File(root(filesDir), "own")

    /** Where the archive is downloaded to before it is unpacked (and deleted). */
    fun download(filesDir: File) = File(root(filesDir), "dl")

    /** Whether the pack is on the phone, whole (its pin note is written last). */
    fun packInstalled(filesDir: File): Boolean = File(pack(filesDir), PIN).isFile

    /** The user's own stickers, newest first. */
    fun ownFiles(filesDir: File): List<File> =
        own(filesDir).listFiles { f -> f.isFile && NAME.matches(f.name) }?.sortedByDescending { it.name }.orEmpty()

    /** Anything to show at all (the panel's Stickers tab exists only then); two quick looks at the disk, no reading. */
    fun any(filesDir: File): Boolean = packInstalled(filesDir) || ownFiles(filesDir).isNotEmpty()
}

/**
 * The stickers on the phone: the pack's (in its index order, which is Kaon's emoji order) and the user's own (newest first).
 * Read on a background thread when the panel opens, never kept while it is closed.
 */
class StickerCatalog(val pack: List<Sticker>, val own: List<Sticker>) {
    private val byId: Map<String, Sticker> = (pack + own).associateBy { it.id }
    private val byEmoji: Map<String, Sticker> = pack.filter { it.emoji != null }.associateBy { it.emoji!! }

    val isEmpty: Boolean get() = pack.isEmpty() && own.isEmpty()

    /** The same stickers as [other], in the same order (a new read that changes nothing does not rebuild the panel). */
    fun sameAs(other: StickerCatalog): Boolean = pack.map { it.id } == other.pack.map { it.id } && own.map { it.id } == other.own.map { it.id }

    fun byId(id: String): Sticker? = byId[id]

    /** The pack's sticker for [emoji] (an emoji as Kaon's list writes it), or null. */
    fun forEmoji(emoji: String): Sticker? = byEmoji[emoji]

    /** Whether [emoji] has a sticker (the search asks this of each emoji it considers). */
    fun hasEmoji(emoji: String): Boolean = emoji in byEmoji

    /** The stickers of [ranked], the emoji search's answer (best first), in that order. */
    fun search(ranked: List<String>): List<Sticker> = ranked.mapNotNull { byEmoji[it] }

    companion object {
        val EMPTY = StickerCatalog(emptyList(), emptyList())

        /** Reads what is in [filesDir]'s sticker folders: the pack only once it is whole. Call off the main thread. */
        fun read(filesDir: File): StickerCatalog {
            val packDir = StickerFiles.pack(filesDir)
            val pack = if (!StickerFiles.packInstalled(filesDir)) emptyList() else try {
                parseIndex(File(packDir, StickerFiles.INDEX).readText()).mapNotNull { (name, emoji) ->
                    File(packDir, name).takeIf { it.isFile }?.let { Sticker(Sticker.PACK + name, it, emoji) }
                }
            } catch (_: java.io.IOException) {
                emptyList()
            }
            val own = StickerFiles.ownFiles(filesDir).map { Sticker(Sticker.OWN + it.name, it, null) }
            return StickerCatalog(pack, own)
        }

        /**
         * The pack's index: `kaon-stickers 1`, comment lines (`# `), then `<file><TAB><emoji>`. A line whose file is not a plain
         * picture name is skipped; an index with another first line is none. Each file and each emoji once.
         */
        fun parseIndex(text: String): List<Pair<String, String>> {
            val lines = text.split('\n')
            if (lines.firstOrNull()?.trimEnd('\r') != StickerFiles.HEADER) return emptyList()
            val out = ArrayList<Pair<String, String>>()
            val names = HashSet<String>()
            val emoji = HashSet<String>()
            for (raw in lines.drop(1)) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty() || line.startsWith("# ")) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val name = line.substring(0, tab)
                val e = line.substring(tab + 1)
                if (!StickerFiles.NAME.matches(name) || e.isEmpty() || e.length > 32 || !names.add(name) || !emoji.add(e)) continue
                out += name to e
            }
            return out
        }
    }
}

/**
 * What an app's field accepts (EditorInfoCompat.getContentMimeTypes): a sticker (image/webp) goes in only where one of the
 * field's types covers it (image/webp itself, any image, or anything), compared as Android's ClipDescription does, case aside.
 */
object StickerMime {
    const val WEBP = "image/webp"

    fun accepts(accepted: Array<String>?, mime: String = WEBP): Boolean {
        if (accepted.isNullOrEmpty()) return false
        val type = mime.substringBefore('/')
        return accepted.any {
            val a = it.trim().lowercase()
            a == mime || a == "*/*" || a == "$type/*"
        }
    }
}
