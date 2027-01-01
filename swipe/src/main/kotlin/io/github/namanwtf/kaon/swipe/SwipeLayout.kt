/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * Geometry of a keyboard layout as the swipe engine consumes it: the letter keys in
 * emission-column order plus each key's centre in the model's normalised [0,1] frame.
 *
 * Column `c` of an [Emissions] matrix produced for this layout corresponds to `letters[c]`,
 * and `centersX[c]`/`centersY[c]` are that key's centre. The encoder has no alphabet of its
 * own: key geometry is an input, so any set of up to [SwipeFeaturizer.MAX_KEYS] letters works.
 *
 * The normalised frame is the bounding box of the LETTER keys only (not the whole keyboard):
 * `nx = (xPx - originX) / width`, `ny = (yPx - originY) / height`. That is the frame the
 * bundled encoder was trained on; [fromKeyRects] builds it from pixel key rectangles.
 *
 * @property letters lowercase letters in emission-column order, no duplicates.
 * @property centersX key centre x in the normalised frame, aligned to [letters].
 * @property centersY key centre y in the normalised frame, aligned to [letters].
 * @property originX left edge of the letter-key bounding box, in input (pixel) units.
 * @property originY top edge of the letter-key bounding box, in input (pixel) units.
 * @property width width of the letter-key bounding box, in input units (> 0).
 * @property height height of the letter-key bounding box, in input units (> 0).
 * @property keyWidth typical letter key width in input units; used to tell taps from swipes.
 * @property folds characters that are not keys but are typed with a key's shift or long press, each with its key
 *   ([SwipeKeyFolds]: the Indian-script layouts with "Swipe through every key"); empty on every other layout.
 */
class SwipeLayout(
    letters: CharArray,
    centersX: FloatArray,
    centersY: FloatArray,
    val originX: Float = 0f,
    val originY: Float = 0f,
    val width: Float = 1f,
    val height: Float = 1f,
    keyWidth: Float = Float.NaN,
    folds: Map<Char, Char> = emptyMap(),
) {
    val letters: CharArray
    val centersX: FloatArray
    val centersY: FloatArray
    val keyWidth: Float
    val folds: Map<Char, Char>

    init {
        require(letters.size == centersX.size && letters.size == centersY.size) {
            "letters/centers length mismatch: ${letters.size}/${centersX.size}/${centersY.size}"
        }
        require(width > 0f && height > 0f) { "layout frame must have a positive size" }
        // Lowercase, drop duplicates (first wins) and cap at the encoder's key capacity.
        val keep = ArrayList<Int>(letters.size)
        val seen = HashSet<Char>()
        for (i in letters.indices) {
            val ch = letters[i].lowercaseChar()
            if (keep.size < SwipeFeaturizer.MAX_KEYS && seen.add(ch)) keep.add(i)
        }
        require(keep.isNotEmpty()) { "layout must have at least one letter" }
        this.letters = CharArray(keep.size) { letters[keep[it]].lowercaseChar() }
        this.centersX = FloatArray(keep.size) { centersX[keep[it]] }
        this.centersY = FloatArray(keep.size) { centersY[keep[it]] }
        this.keyWidth = if (keyWidth.isNaN() || keyWidth <= 0f) estimateKeyWidth() else keyWidth
        this.folds = folds.filter { (c, k) -> k in this.letters && c !in this.letters }
    }

    val size: Int get() = letters.size

    /** Column of [ch] (lowercased) or -1. */
    fun indexOf(ch: Char): Int {
        val c = ch.lowercaseChar()
        for (i in letters.indices) if (letters[i] == c) return i
        return -1
    }

    fun normalizeX(xPx: Float): Float = (xPx - originX) / width
    fun normalizeY(yPx: Float): Float = (yPx - originY) / height

    /** Maps an input point into the normalised frame; returns `[nx, ny]`. */
    fun normalize(xPx: Float, yPx: Float): FloatArray = floatArrayOf(normalizeX(xPx), normalizeY(yPx))

    /** Padded encoder tensors for this layout, built once. */
    val padded: SwipeFeaturizer.PaddedLayout by lazy { SwipeFeaturizer.buildPaddedLayout(this) }

    /** Median distance from a key centre to its nearest neighbour, in input units. */
    private fun estimateKeyWidth(): Float {
        if (size < 2) return width
        val nn = FloatArray(size)
        for (i in 0 until size) {
            var best = Float.MAX_VALUE
            for (j in 0 until size) {
                if (i == j) continue
                val dx = (centersX[i] - centersX[j]) * width
                val dy = (centersY[i] - centersY[j]) * height
                val d = dx * dx + dy * dy
                if (d < best) best = d
            }
            nn[i] = kotlin.math.sqrt(best)
        }
        nn.sort()
        return nn[size / 2]
    }

    companion object {
        /**
         * Builds a layout from pixel key rectangles, normalising key centres over the bounding
         * box of the letter keys only. Duplicate letters are dropped (the first rectangle wins).
         *
         * @param letters one letter per rectangle, in the order the emission columns should use.
         * @param left left edge of each key, in pixels.
         * @param top top edge of each key, in pixels.
         * @param right right edge of each key, in pixels.
         * @param bottom bottom edge of each key, in pixels.
         */
        @JvmStatic
        fun fromKeyRects(
            letters: CharArray,
            left: FloatArray,
            top: FloatArray,
            right: FloatArray,
            bottom: FloatArray,
            folds: Map<Char, Char> = emptyMap(),
        ): SwipeLayout {
            val n = letters.size
            require(left.size == n && top.size == n && right.size == n && bottom.size == n) {
                "letters/rect length mismatch"
            }
            val keep = ArrayList<Int>(n)
            val seen = HashSet<Char>()
            for (i in 0 until n) {
                val ch = letters[i].lowercaseChar()
                if (keep.size < SwipeFeaturizer.MAX_KEYS && seen.add(ch)) keep.add(i)
            }
            require(keep.isNotEmpty()) { "no letter keys" }
            var l = Float.MAX_VALUE
            var t = Float.MAX_VALUE
            var r = -Float.MAX_VALUE
            var b = -Float.MAX_VALUE
            for (i in keep) {
                if (left[i] < l) l = left[i]
                if (top[i] < t) t = top[i]
                if (right[i] > r) r = right[i]
                if (bottom[i] > b) b = bottom[i]
            }
            val w = r - l
            val h = b - t
            require(w > 0f && h > 0f) { "letter keys span an empty box" }
            val k = keep.size
            val widths = FloatArray(k) { right[keep[it]] - left[keep[it]] }.also { it.sort() }
            return SwipeLayout(
                CharArray(k) { letters[keep[it]] },
                FloatArray(k) { ((left[keep[it]] + right[keep[it]]) / 2f - l) / w },
                FloatArray(k) { ((top[keep[it]] + bottom[keep[it]]) / 2f - t) / h },
                originX = l, originY = t, width = w, height = h,
                keyWidth = widths[k / 2],
                folds = folds,
            )
        }
    }
}
