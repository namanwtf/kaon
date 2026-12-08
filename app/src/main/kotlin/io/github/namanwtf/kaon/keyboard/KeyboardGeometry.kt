package io.github.namanwtf.kaon.keyboard

/**
 * Where every key of a layout sits for a given view size, and which key a touch belongs to.
 * Plain arrays and no allocation after [layout] has been called, so [keyAt] is safe to call from touch handlers.
 *
 * Every point of the keyboard area belongs to some key: the gaps between keys are split between the neighbours and
 * touches above/below the keys count for the nearest row, so there are no dead zones. The one exception is the middle of a
 * split keyboard ([layoutSplit]), which is empty on purpose.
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

    // split keyboard (see [layoutSplit]): how far each key and row was moved right, the empty middle of each row, and where
    // each row's halves meet in the whole keyboard; all neutral for a whole keyboard
    private var keyShift = FloatArray(0)
    private var rowShift = FloatArray(0)
    private var rowDeadL = FloatArray(0)
    private var rowDeadR = FloatArray(0)
    private var rowJoinL = FloatArray(0)
    private var rowJoinR = FloatArray(0)
    private var rowCentreY = FloatArray(0)

    /** Split: the right edge of the left half and the left edge of the right half, over all rows (the gap is between). */
    var leftHalfEnd = 0f
        private set
    var rightHalfStart = 0f
        private set

    /** True when the last layout was split ([layoutSplit]). */
    var isSplit = false
        private set

    /** One key width of a split layout (the unit of [toUnsplitX]'s bend). */
    private var joinUnit = 0f
        private set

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
    ) = place(layout, null, 0f, 0f, viewWidth, areaLeft, areaWidth, rowHeight, hGap, vGap, padH, padTop)

    /**
     * The split form of a page ([SplitLayout]): each half against its edge of the area, one key width [unit] for every row,
     * and an empty middle. A touch counts for the nearest key up to [reach] into the gap; the rest of the gap is empty
     * ([keyAt] answers -1 there). The other parameters are those of [layout].
     */
    fun layoutSplit(
        split: SplitLayout,
        viewWidth: Float,
        areaLeft: Float,
        areaWidth: Float,
        rowHeight: Float,
        hGap: Float,
        vGap: Float,
        padH: Float,
        padTop: Float,
        unit: Float,
        reach: Float,
    ) = place(split.layout, split, unit, reach, viewWidth, areaLeft, areaWidth, rowHeight, hGap, vGap, padH, padTop)

    private fun place(
        layout: KeyboardLayout,
        split: SplitLayout?,
        splitUnit: Float,
        reach: Float,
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
            keyShift = FloatArray(n)
        }
        val rows = layout.rows.size
        if (rowFirst.size < rows) {
            rowFirst = IntArray(rows); rowEnd = IntArray(rows); rowHitBottom = FloatArray(rows)
            rowShift = FloatArray(rows); rowDeadL = FloatArray(rows); rowDeadR = FloatArray(rows)
            rowJoinL = FloatArray(rows); rowJoinR = FloatArray(rows); rowCentreY = FloatArray(rows)
        }
        keyCount = n
        rowCount = rows
        isSplit = split != null
        joinUnit = splitUnit
        this.areaLeft = areaLeft
        this.areaWidth = areaWidth
        this.rowHeight = rowHeight
        hitMinX = if (areaLeft <= 0.5f) Float.NEGATIVE_INFINITY else areaLeft
        hitMaxX = if (areaLeft + areaWidth >= viewWidth - 0.5f) Float.POSITIVE_INFINITY else areaLeft + areaWidth

        val usable = areaWidth - 2f * padH
        leftHalfEnd = Float.NEGATIVE_INFINITY
        rightHalfStart = Float.POSITIVE_INFINITY
        var k = 0
        for (r in 0 until rows) {
            val row = layout.rows[r]
            val bandTop = padTop + r * rowHeight
            val unit = if (split == null) usable / row.totalWeight else splitUnit
            // split: the right half is the whole row's right part moved so that it ends at the right edge
            val shift = if (split == null) 0f else usable - split.rowWeight[r] * unit
            val rightFrom = split?.rightFrom?.get(r) ?: -1
            rowFirst[r] = k
            rowShift[r] = shift
            rowDeadL[r] = Float.POSITIVE_INFINITY
            rowDeadR[r] = Float.POSITIVE_INFINITY
            var x = areaLeft + padH
            var prevReal = -1
            var pendingGapStart = 0f
            var sawGapAfterPrev = false
            var lastLeft = -1
            var keyShiftNow = 0f
            for ((j, key) in row.keys.withIndex()) {
                if (j == rightFrom) {
                    // the end of the left half: what lies between it and the right half is the gap, not a key's
                    lastLeft = prevReal
                    x = areaLeft + padH + split!!.rightStart[r] * unit + shift
                    keyShiftNow = shift
                    sawGapAfterPrev = false
                    prevReal = -1
                }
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
                    keyShift[k] = keyShiftNow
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
            if (prevReal >= 0) hitRight[prevReal] = Float.POSITIVE_INFINITY
            if (split != null) {
                if (rightFrom >= row.keys.size) lastLeft = prevReal // no right half in this row
                val x0 = areaLeft + padH
                val gapL = x0 + split.leftEnd[r] * unit
                val gapR = x0 + split.rightStart[r] * unit + shift
                rowJoinL[r] = x0 + split.rightStart[r] * unit
                rowJoinR[r] = gapL
                val into = minOf(reach, (gapR - gapL) * SplitSizing.REACH_MAX_GAP_SHARE).coerceAtLeast(0f)
                val hasLeft = lastLeft >= 0
                val hasRight = k > (if (hasLeft) lastLeft + 1 else rowFirst[r])
                rowDeadL[r] = if (hasLeft) gapL + into else Float.NEGATIVE_INFINITY
                rowDeadR[r] = if (hasRight) gapR - into else Float.POSITIVE_INFINITY
                if (hasLeft && hasRight) hitRight[lastLeft] = rowDeadL[r]
                if (hasLeft) leftHalfEnd = maxOf(leftHalfEnd, gapL)
                if (hasRight) rightHalfStart = minOf(rightHalfStart, gapR)
            }
            rowEnd[r] = k
            rowHitBottom[r] = if (r == rows - 1) Float.POSITIVE_INFINITY else bandTop + rowHeight
            rowCentreY[r] = bandTop + rowHeight * 0.5f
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
        if (x >= rowDeadL[r] && x < rowDeadR[r]) return -1 // the empty middle of a split keyboard
        var k = rowFirst[r]
        val end = rowEnd[r] - 1
        while (k < end && x >= hitRight[k]) k++
        return k
    }

    /** True when key [i] is on the right half of a split keyboard. */
    fun onRightHalf(i: Int): Boolean = isSplit && keyShift[i] > 0f

    /** How far key [i] was moved right by the split (0 on a whole keyboard and on the left half). */
    fun shiftOf(i: Int): Float = if (isSplit) keyShift[i] else 0f

    /** Left and right edge of key [i] where it would be on the whole keyboard (the same as drawn when not split). */
    fun unsplitLeft(i: Int): Float = left[i] - shiftOf(i)
    fun unsplitRight(i: Int): Float = right[i] - shiftOf(i)

    /**
     * Where the point ([x], [y]) of a split keyboard lies on the whole keyboard, for swipe typing. In each row ([rowUnsplitX])
     * the left half stays and the right half moves back by its row's shift; near the middle the gap is closed up to a narrow
     * band where the halves meet, and the key on each side of it (a key on both halves: each copy) is squeezed to make room
     * for that band. So a finger that crosses the gap draws a steep slant over the whole keyboard, not a jump, and every
     * key's centre lands on that key. Between the centres of two rows the two rows' answers are blended by height, so a
     * straight vertical stroke stays continuous where rows of different widths (and so different shifts) meet, and the
     * mapping keeps the order of the keys along each height. [x] unchanged when not split. No allocation.
     */
    fun toUnsplitX(x: Float, y: Float): Float {
        if (!isSplit || rowCount == 0) return x
        var r = 0
        while (r < rowCount - 1 && y >= rowCentreY[r + 1]) r++
        if (r == rowCount - 1 || y <= rowCentreY[r]) return rowUnsplitX(r, x)
        val t = (y - rowCentreY[r]) / (rowCentreY[r + 1] - rowCentreY[r])
        return rowUnsplitX(r, x) * (1f - t) + rowUnsplitX(r + 1, x) * t
    }

    /** [toUnsplitX] within row [r] alone: continuous and non-decreasing in [x]. */
    private fun rowUnsplitX(r: Int, x: Float): Float {
        val joinL = rowJoinL[r] // where the right half starts, on the whole keyboard
        val joinR = rowJoinR[r] // where the left half ends (beyond joinL when a key is on both)
        val d = rowShift[r]
        val u = joinUnit
        val mid = (joinL + joinR) * 0.5f
        val zoneL = minOf(joinL, joinR - u) // squeezed on the left: the repeated key, or the last key
        val zoneR = maxOf(joinR, joinL + u)
        val band = JOIN_BAND * minOf(mid - zoneL, zoneR - mid)
        val gapEnd = joinL + d // where the right half starts, as drawn
        return when {
            x <= zoneL -> x
            x <= joinR -> zoneL + (x - zoneL) * (mid - band - zoneL) / (joinR - zoneL)
            x < gapEnd -> mid - band + (x - joinR) * (2f * band) / (gapEnd - joinR)
            x < zoneR + d -> mid + band + (x - gapEnd) * (zoneR - mid - band) / (zoneR - joinL)
            else -> x - d
        }
    }

    /** The row of key [i] (a few comparisons, no allocation), or -1 for an index that is not laid out. */
    fun rowOf(i: Int): Int {
        if (i < 0 || i >= keyCount) return -1
        var r = rowCount - 1
        while (r > 0 && rowFirst[r] > i) r--
        return r
    }

    /** The first key of row [r] and one past its last. */
    fun rowStart(r: Int): Int = rowFirst[r]
    fun rowEndExclusive(r: Int): Int = rowEnd[r]

    /** Where a touch stops belonging to key [i] on its right: the middle of what lies between it and the next key of its row. */
    fun hitRightOf(i: Int): Float = hitRight[i]

    /** Where a touch stops belonging to row [r] at the bottom (infinite for the last row). */
    fun rowHitBottomOf(r: Int): Float = rowHitBottom[r]

    /** True if (x, y) is within [slop] of the rectangle of key [i] (used to keep a pressed key from flickering to its neighbour). */
    fun isNear(i: Int, x: Float, y: Float, slop: Float): Boolean =
        x >= left[i] - slop && x <= right[i] + slop && y >= top[i] - slop && y <= bottom[i] + slop

    companion object {
        /** Half the band the gap closes up to, as a share of the room next to the middle ([toUnsplitX]). */
        private const val JOIN_BAND = 0.6f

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

    /** [rowBoost] (1 on phones, up to [BigScreen.MAX_BOOST] on big screens) comes from [BigScreen.plan]. */
    fun rowHeightPx(density: Float, scalePercent: Int, rows: Int, screenHeightPx: Int, rowBoost: Float = 1f): Float {
        val scale = scalePercent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT) / 100f
        val wanted = BASE_ROW_DP * density * scale * rowBoost
        val cap = screenHeightPx * MAX_SCREEN_SHARE / rows.coerceAtLeast(1)
        return minOf(wanted, cap)
    }
}

/** How wide the keyboard is on a big screen (an unfolded foldable, a tablet). Phones are never affected. */
enum class BigScreenWidth(val id: String) {
    /** Edge to edge, as on a phone. */
    FULL("full"),

    /** At most [BigScreen.COMFORTABLE_MAX_DP] wide, centred (the default). */
    COMFORTABLE("comfortable"),

    /** At most [BigScreen.SIDE_MAX_DP] wide, against the left edge: for a thumb. */
    LEFT("left"),

    /** The same, against the right edge. */
    RIGHT("right");

    companion object {
        fun fromId(id: String?): BigScreenWidth = entries.firstOrNull { it.id == id } ?: COMFORTABLE
    }
}

/**
 * Where the keyboard goes on a big screen, from the real width of the window it is in (never a device name), so that an
 * unfold, a fold, a rotation and a resized multi-window all just give another answer.
 *
 * "Big" means the window is at least [MIN_WINDOW_DP] wide AND the display's smallest side is at least [MIN_SMALLEST_DP]: a
 * phone turned sideways is wide but short, and its keys are still within reach of both thumbs, so it keeps the full width.
 *
 * Key sizes this gives (dp; one row of ten keys, 5 dp gaps, row height 52 dp x boost, the key itself 5 dp smaller each way):
 *
 *  | window                         | mode        | keys area | row (boost)   | key w x h  | w / h |
 *  |--------------------------------|-------------|-----------|---------------|------------|-------|
 *  | cover screen, 411              | any         | 411       | 52 (1.00)     | 35.6 x 47  | 0.76  |
 *  | phone sideways, 900 x 411      | any         | 900       | 52 (1.00)     | 85   x 47  | 1.8   |
 *  | unfolded, 840 wide             | comfortable | 600       | 59.4 (1.14)   | 54.5 x 54.4| 1.00  |
 *  | unfolded, 840 wide             | left/right  | 520       | 54.5 (1.05)   | 46.5 x 49.5| 0.94  |
 *  | unfolded, 840 wide             | full        | 840       | 52 (1.00)     | 78.5 x 47  | 1.67  |
 *  | unfolded sideways, 900 wide    | comfortable | 600       | 59.4 (1.14)   | 54.5 x 54.4| 1.00  |
 *  | unfolded sideways, 900 wide    | full        | 900       | 52 (1.00)     | 84.5 x 47  | 1.80  |
 *
 * (the numbers are checked by BigScreenTest.) Full is the keyboard as it always was: no boost. In the other modes the row height grows with the square root-ish of the width (exponent 0.6) up to
 * 25 %, so keys stay close to as wide as they are tall without the keyboard growing too tall for the screen.
 */
object BigScreen {
    const val MIN_WINDOW_DP = 600f
    const val MIN_SMALLEST_DP = 600f
    const val COMFORTABLE_MAX_DP = 600f
    const val SIDE_MAX_DP = 520f

    /** Row height starts growing from this keyboard width, exponent and ceiling. */
    const val BOOST_FROM_DP = 480f
    const val BOOST_EXPONENT = 0.6f
    const val MAX_BOOST = 1.25f

    /** The answer of [plan]; reused so that measuring allocates nothing. */
    class Plan {
        /** Pixels between the left edge of the available width and the keyboard. */
        var left = 0
        var width = 0

        /** Pixels left empty on the right. */
        var right = 0
        var rowBoost = 1f

        /** True when the window counts as a big screen. */
        var big = false
    }

    /** The mode that is really applied: one-handed mode on a big screen puts the keyboard on that side, whatever was chosen except Full. */
    fun effectiveMode(mode: BigScreenWidth, oneHanded: OneHandedMode): BigScreenWidth = when {
        mode == BigScreenWidth.FULL || oneHanded == OneHandedMode.OFF -> mode
        oneHanded == OneHandedMode.LEFT -> BigScreenWidth.LEFT
        else -> BigScreenWidth.RIGHT
    }

    fun isBig(availableDp: Float, smallestWidthDp: Int): Boolean = availableDp >= MIN_WINDOW_DP && smallestWidthDp >= MIN_SMALLEST_DP

    fun rowBoost(areaWidthDp: Float): Float =
        if (areaWidthDp <= BOOST_FROM_DP) 1f
        else Math.pow((areaWidthDp / BOOST_FROM_DP).toDouble(), BOOST_EXPONENT.toDouble()).toFloat().coerceAtMost(MAX_BOOST)

    /** A split keyboard ([SplitDecision]): the whole width, both halves at its edges, the rows as tall as a centred keyboard's. */
    fun planSplit(availablePx: Int, density: Float, out: Plan, gap: SplitGap = SplitGap.DEFAULT) {
        out.left = 0
        out.width = availablePx.coerceAtLeast(0)
        out.right = 0
        out.big = true
        out.rowBoost = if (density > 0f) SplitSizing.rowBoost(availablePx / density, gap) else 1f
    }

    /** Fills [out] for a window with [availablePx] of width (what the keyboard may use). */
    fun plan(mode: BigScreenWidth, availablePx: Int, density: Float, smallestWidthDp: Int, out: Plan) {
        out.left = 0
        out.width = availablePx.coerceAtLeast(0)
        out.right = 0
        out.rowBoost = 1f
        out.big = false
        if (availablePx <= 0 || density <= 0f) return
        val availableDp = availablePx / density
        if (!isBig(availableDp, smallestWidthDp)) return
        out.big = true
        val capDp = when (mode) {
            BigScreenWidth.FULL -> availableDp
            BigScreenWidth.COMFORTABLE -> COMFORTABLE_MAX_DP
            BigScreenWidth.LEFT, BigScreenWidth.RIGHT -> SIDE_MAX_DP
        }
        val width = minOf(availablePx.toFloat(), capDp * density).toInt()
        val free = availablePx - width
        out.width = width
        out.left = when (mode) {
            BigScreenWidth.FULL, BigScreenWidth.LEFT -> 0
            BigScreenWidth.RIGHT -> free
            BigScreenWidth.COMFORTABLE -> free / 2
        }
        out.right = free - out.left
        // Full is the keyboard as it has always been: edge to edge and the usual row height
        out.rowBoost = if (mode == BigScreenWidth.FULL) 1f else rowBoost(width / density)
    }
}
