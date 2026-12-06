package io.github.namanwtf.kaon.keyboard.emoji

import android.graphics.Paint
import androidx.core.graphics.PaintCompat
import java.io.File
import java.io.IOException

/** Whether the phone's fonts can draw a string as one glyph (so the panel never shows an empty box). */
fun interface GlyphProbe {
    fun canDraw(text: String): Boolean

    companion object {
        /** The system font, through the platform's own check ([PaintCompat] adds a width test for joined sequences on old systems). */
        fun system(): GlyphProbe {
            val paint = Paint()
            // one Paint is asked from the loading thread and from the main thread (the tone variants): never at the same time
            return GlyphProbe { text -> synchronized(paint) { PaintCompat.hasGlyph(paint, text) } }
        }
    }
}

/**
 * Which emoji of the list the phone can draw. Asking the font about every emoji takes a moment, so the answer is worked out
 * once, off the main thread, and stored in a small file keyed by the Android build and the emoji font file: it is computed
 * again after a system update, not at every start.
 */
object EmojiSupport {
    private const val MAGIC = "kaon-emoji-support 1"
    private const val NL = '\n'.code.toByte()

    /** One flag per entry of [list]. */
    fun compute(list: EmojiList, probe: GlyphProbe): BooleanArray =
        BooleanArray(list.entries.size) { probe.canDraw(list.entries[it].text) }

    /** What identifies the fonts and the data: a change of any of them makes a stored answer stale. */
    fun cacheKey(sdk: Int, fingerprint: String, setHash: String, fontStamp: String): String =
        "$sdk|$fingerprint|$setHash|$fontStamp"

    /** Size and modification time of the system emoji font file, or "" when it cannot be found. Only a file stat. */
    fun fontStamp(fontDirs: List<File> = listOf(File("/system/fonts"), File("/system/product/fonts"), File("/product/fonts"))): String {
        val sb = StringBuilder()
        for (dir in fontDirs) {
            val files = dir.listFiles { f -> f.name.contains("emoji", ignoreCase = true) } ?: continue
            for (f in files.sortedBy { it.name }) sb.append(f.name).append(':').append(f.length()).append(':').append(f.lastModified()).append(';')
        }
        return sb.toString()
    }

    fun encode(key: String, flags: BooleanArray): ByteArray {
        val head = "$MAGIC\n$key\n${flags.size}\n".toByteArray(Charsets.UTF_8)
        val body = ByteArray((flags.size + 7) / 8)
        for (i in flags.indices) if (flags[i]) body[i shr 3] = (body[i shr 3].toInt() or (1 shl (i and 7))).toByte()
        return head + body
    }

    /** The flags stored by [encode] for [key], or null when the data is for another key or size, or damaged. */
    fun decode(bytes: ByteArray, key: String, size: Int): BooleanArray? {
        var pos = 0
        fun line(): String? {
            var end = pos
            while (end < bytes.size && bytes[end] != NL) end++
            if (end >= bytes.size) return null
            val s = String(bytes, pos, end - pos, Charsets.UTF_8)
            pos = end + 1
            return s
        }
        if (line() != MAGIC || line() != key || line()?.toIntOrNull() != size) return null
        if (bytes.size - pos != (size + 7) / 8) return null
        return BooleanArray(size) { (bytes[pos + (it shr 3)].toInt() shr (it and 7)) and 1 == 1 }
    }

    /** Reads [file] if it holds an answer for [key]; otherwise computes it with [probe] and stores it (a failure to store is ignored). */
    fun load(list: EmojiList, key: String, file: File?, probe: GlyphProbe): BooleanArray {
        if (file != null) {
            try {
                if (file.isFile) decode(file.readBytes(), key, list.entries.size)?.let { return it }
            } catch (_: IOException) {
            } catch (_: SecurityException) {
            }
        }
        val flags = compute(list, probe)
        if (file != null) {
            try {
                file.parentFile?.mkdirs()
                file.writeBytes(encode(key, flags))
            } catch (_: IOException) {
            } catch (_: SecurityException) {
            }
        }
        return flags
    }
}
