package io.github.namanwtf.kaon.keyboard.theme

/**
 * The arithmetic of the photo theme, on plain numbers and ARGB pixel arrays, so it is tested without Android
 * (see [PhotoThemeStore] for the part that reads and writes files).
 *
 * A chosen photo is cropped to a keyboard-like shape, scaled down to at most [TARGET_LONG] pixels on its long side, lightly
 * blurred and stored once. When the keyboard draws it, it is blurred more if the user asked for that and dimmed ([dim]).
 */
object PhotoProcessing {
    /** The long side of the stored copy: sharp enough under a blur on a big screen, small on disk (about 100 KB). */
    const val TARGET_LONG = 1080

    /** Narrower than square is cropped to a square; wider than this is cropped to it (an unfolded foldable is about 2.4:1). */
    const val MIN_ASPECT = 1.0f
    const val MAX_ASPECT = 2.4f

    /** Pictures with a side smaller than this are refused (an icon would only be a smear). */
    const val MIN_SIDE = 64

    /** Pictures that claim a side larger than this are refused before anything is decoded. */
    const val MAX_SIDE = 20_000

    /** The file is read at most this far (a huge or endless stream is refused, not read into memory). */
    const val MAX_BYTES = 64L * 1024 * 1024

    /** The light blur every stored photo gets, in pixels of the stored copy. */
    const val LIGHT_BLUR_RADIUS = 3

    enum class Check { OK, UNREADABLE, TOO_SMALL, TOO_LARGE }

    /** Whether a picture of [width] x [height] (as its header says) is taken. */
    fun check(width: Int, height: Int): Check = when {
        width <= 0 || height <= 0 -> Check.UNREADABLE
        width > MAX_SIDE || height > MAX_SIDE -> Check.TOO_LARGE
        width < MIN_SIDE || height < MIN_SIDE -> Check.TOO_SMALL
        else -> Check.OK
    }

    /** The power of two to decode with so that the long side stays at least [TARGET_LONG] (no more memory than needed). */
    fun sampleSize(width: Int, height: Int, target: Int = TARGET_LONG): Int {
        val long = maxOf(width, height)
        var s = 1
        while (long / (s * 2) >= target) s *= 2
        return s
    }

    /** The centred crop (left, top, width, height) that brings the picture's shape between [MIN_ASPECT] and [MAX_ASPECT]. */
    fun cropRect(width: Int, height: Int): IntArray {
        val aspect = width.toFloat() / height
        return when {
            aspect < MIN_ASPECT -> {
                val h = (width / MIN_ASPECT).toInt().coerceAtMost(height)
                intArrayOf(0, (height - h) / 2, width, h)
            }
            aspect > MAX_ASPECT -> {
                val w = (height * MAX_ASPECT).toInt().coerceAtMost(width)
                intArrayOf((width - w) / 2, 0, w, height)
            }
            else -> intArrayOf(0, 0, width, height)
        }
    }

    /** The size the crop is scaled to: the long side at most [TARGET_LONG], never enlarged. */
    fun scaledSize(width: Int, height: Int): IntArray {
        val long = maxOf(width, height)
        if (long <= TARGET_LONG) return intArrayOf(width, height)
        val f = TARGET_LONG.toFloat() / long
        return intArrayOf(maxOf(1, Math.round(width * f)), maxOf(1, Math.round(height * f)))
    }

    /**
     * A box blur of [radius] in both directions, [passes] times (three passes look like a Gaussian). Opaque output. Runs over
     * one scratch array of the same size; a few milliseconds for a stored photo, done once when it is chosen or drawn.
     */
    fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int, passes: Int = 2) {
        if (radius <= 0 || w <= 0 || h <= 0) return
        val tmp = IntArray(px.size)
        repeat(passes) {
            blurLine(px, tmp, w, h, radius, horizontal = true)
            blurLine(tmp, px, w, h, radius, horizontal = false)
        }
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val k = i.coerceIn(0, len - 1)
                return if (horizontal) src[line * w + k] else src[k * w + line]
            }
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = at(i)
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (i in 0 until len) {
                val out = (0xFF shl 24) or ((sr / window) shl 16) or ((sg / window) shl 8) or (sb / window)
                if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                val add = at(i + r + 1)
                val sub = at(i - r)
                sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }

    /** Darkens every pixel towards black by [percent] (0..100): what [Backdrop.Photo.samples] promises. */
    fun dim(px: IntArray, percent: Int) {
        val keep = (100 - percent.coerceIn(0, 100)) * 256 / 100
        for (i in px.indices) {
            val c = px[i]
            val r = (((c shr 16) and 0xFF) * keep) shr 8
            val g = (((c shr 8) and 0xFF) * keep) shr 8
            val b = ((c and 0xFF) * keep) shr 8
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** How much smaller the picture is drawn from for a stronger blur (scaled back up with filtering, which softens it). */
    fun blurDownscale(blur: PhotoBlur): Int = when (blur) {
        PhotoBlur.LIGHT -> 1
        PhotoBlur.MEDIUM -> 4
        PhotoBlur.STRONG -> 8
    }
}
