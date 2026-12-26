package io.github.namanwtf.kaon.keyboard.stickers

import java.io.InputStream

/**
 * The sticker pack the app may download (app/src/main/assets/stickers.tsv, written by tools/stickers/build_stickers.py): the
 * release it is on, its archive's name, SHA-256, size and number of stickers. Only Settings reads it.
 */
class StickerPins(val release: String, val name: String, val sha256: String, val bytes: Long, val count: Int) {
    companion object {
        const val ASSET = "stickers.tsv"
        private val RELEASE = Regex("stickers-[1-9][0-9]{0,3}")
        private val NAME = Regex("[A-Za-z0-9._-]+\\.zip")
        private val SHA = Regex("[0-9a-f]{64}")

        /** The pins, or null when the catalog has no pack (or is not one). */
        fun parse(input: InputStream): StickerPins? {
            var release: String? = null
            var pack: List<String>? = null
            input.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trimEnd('\r')
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val f = line.split('\t')
                    when {
                        f[0] == "release" && f.size == 2 && release == null -> release = f[1]
                        f[0] == "pack" && f.size == 6 && pack == null -> pack = f
                        else -> return null
                    }
                }
            }
            val r = release ?: return null
            val p = pack ?: return null
            val bytes = p[4].toLongOrNull() ?: return null
            val count = p[5].toIntOrNull() ?: return null
            if (!RELEASE.matches(r) || !NAME.matches(p[2]) || !SHA.matches(p[3]) || bytes <= 0 || count <= 0) return null
            return StickerPins(r, p[2], p[3], bytes, count)
        }
    }
}
