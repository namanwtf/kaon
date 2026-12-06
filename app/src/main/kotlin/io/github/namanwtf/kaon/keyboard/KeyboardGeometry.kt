package io.github.namanwtf.kaon.keyboard

/**
 * Where every key of a layout sits for a given view size, and which key a touch belongs to.
 * Plain arrays and no allocation after [layout] has been called, so [keyAt] is safe to call from touch handlers.
 *
 * Every point of the keyboard area belongs to some key: the gaps between keys are split between the neighbours and
 * touches above/below the keys count for the nearest row, so there are no dead zones.
 */
class KeyboardGeometry {
    var keyCount = 0
        private set
    var rowCount = 0
        private set

    /** Key rectangles as drawn (inside the gaps). Indexed by key index. */
    var left = FloatArray(0)
        private set
    var top = FloatArray(0)
        private set
    var right = FloatArray(0)
        private set
    var bottom = FloatArray(0)
        private set

    private var hitRight = FloatArray(0)
    private var rowFirst = IntArray(0)
    private var rowEnd = IntArray(0)
    private var rowHitBottom = FloatArray(0)
    private var hitMinX = Float.NEGATIVE_INFINITY
    private var hitMaxX = Float.POSITIVE_INFINITY

    /** Left edge and width of the area the keys occupy (differs from the view in one-handed mode). */
    var areaLeft = 0f
        private set
    var areaWidth = 0f
        private set
    var rowHeight = 0f
        private set

    fun keyWidth(i: Int) = right[i] - left[i]
    fun keyHeight(i: Int) = bottom[i] - top[i]
    fun centerX(i: Int) = (left[i] + right[i]) * 0.5f
    fun centerY(i: Int) = (top[i] + bottom[i]) * 0.5f

    /**
     * @param viewWidth the view's width
     * @param areaLeft left edge of the keys' area (0 normally)
     * @param areaWidth width of the keys' area (viewWidth normally)
     * @param rowHeight height of one row including its vertical gap
     * @param hGap horizontal gap between keys
     * @param vGap vertical gap between rows
     * @param padH padding at the left and right inside the area
     * @param padTop padding above the first row
     */
    fun layout(
        layout: KeyboardLayout,
        viewWidth: Float,
        areaLeft: Float,
        areaWidth: Float,
        rowHeight: Float,
        hGap: Float,
        vGap: Float,
        padH: Float,
        padTop: Float,
    ) {
        val n = layout.keys.size
        if (left.size < n) {
            left = FloatArray(n); top = FloatArray(n); right = FloatArray(n); bottom = FloatArray(n); hitRight = FloatArray(n)
        }
        val rows = layout.rows.size
        if (rowFirst.size < rows) {
            rowFirst = IntArray(rows); rowEnd = IntArray(rows); rowHitBottom = FloatArray(rows)
        }
        keyCount = n
        rowCount = rows
        this.areaLeft = areaLeft
        this.areaWidth = areaWidth
        this.rowHeight = rowHeight
        hitMinX = if (areaLeft <= 0.5f) Float.NEGATIVE_INFINITY else areaLeft
        hitMaxX = if (areaLeft + areaWidth >= viewWidth - 0.5f) Float.POSITIVE_INFINITY else areaLeft + areaWidth

        val usable = areaWidth - 2f * padH
        var k = 0
        for (r in 0 until rows) {
            val row = layout.rows[r]
            val bandTop = padTop + r * rowHeight
            val unit = usable / row.totalWeight
            rowFirst[r] = k
            var x = areaLeft + padH
            var prevReal = -1
            var pendingGapStart = 0f
            var sawGapAfterPrev = false
            for (key in row.keys) {
                val slot = key.weight * unit
                if (key.type == KeyType.GAP) {
                    if (prevReal >= 0 && !sawGapAfterPrev) {
                        pendingGapStart = x
                        sawGapAfterPrev = true
                    }
                } else {
                    left[k] = x + hGap * 0.5f
                    right[k] = x + slot - hGap * 0.5f
                    top[k] = bandTop + vGap * 0.5f
                    bottom[k] = bandTop + rowHeight - vGap * 0.5f
                    if (prevReal >= 0) {
                        // boundary between two real keys: the middle of whatever lies between them
                        val gapStart = if (sawGapAfterPrev) pendingGapStart else x
                        hitRight[prevReal] = (gapStart + x) * 0.5f
                    }
                    prevReal = k
                    sawGapAfterPrev = false
                    k++
                }
                x += slot
            }
            hitRight[prevReal] = Float.POSITIVE_INFINITY
            rowEnd[r] = k
            rowHitBottom[r] = if (r == rows - 1) Float.POSITIVE_INFINITY else bandTop + rowHeight
        }
    }

    /**
     * Forgets the keys: [keyAt] answers -1 and nothing is drawn until the next [layout]. For the moment between a new page
     * being set on the view and the view being measured, when the arrays still describe the old page.
     */
    fun invalidate() {
        keyCount = 0
        rowCount = 0
    }

    /** Index of the key under (x, y), or -1 when the point is outside the keyboard's area horizontally. */
    fun keyAt(x: Float, y: Float): Int {
        if (keyCount == 0 || x < hitMinX || x > hitMaxX) return -1
        var r = 0
        while (r < rowCount - 1 && y >= rowHitBottom[r]) r++
        var k = rowFirst[r]
        val end = rowEnd[r] - 1
        while (k < end && x >= hitRight[k]) k++
        return k
    }

    /** True if (x, y) is within [slop] of the rectangle of key [i] (used to keep a pressed key from flickering to its neighbour). */
    fun isNear(i: Int, x: Float, y: Float, slop: Float): Boolean =
        x >= left[i] - slop && x <= right[i] + slop && y >= top[i] - slop && y <= bottom[i] + slop

    companion object {
        fun totalHeight(rows: Int, rowHeight: Float, padTop: Float, padBottom: Float): Float =
            rows * rowHeight + padTop + padBottom
    }
}

/** Sizing rules shared by the view and the tests. */
object KeyboardMetrics {
    const val BASE_ROW_DP = 52f
    const val MIN_SCALE_PERCENT = 60
    const val MAX_SCALE_PERCENT = 150

    /** The keyboard may use at most this share of the screen height, whatever the scale. */
    const val MAX_SCREEN_SHARE = 0.5f

    /** Share of the width the keys use in one-handed mode. */
    const val ONE_HANDED_WIDTH = 0.8f

    fun rowHeightPx(density: Float, scalePercent: Int, rows: Int, screenHeightPx: Int): Float {
        val scale = scalePercent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT) / 100f
        val wanted = BASE_ROW_DP * density * scale
        val cap = screenHeightPx * MAX_SCREEN_SHARE / rows.coerceAtLeast(1)
        return minOf(wanted, cap)
    }
}
