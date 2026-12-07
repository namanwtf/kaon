package io.github.namanwtf.kaon.keyboard

/**
 * Where the long-press popup's cells sit. The popup is a grid of [cols] x [rows] cells above the pressed key; the first
 * popup character is the cell right above the key, the following ones extend towards the middle of the screen
 * (so a key on the right edge opens leftwards) and then upwards for a second row.
 *
 * Reusable: call [compute], then read the results. No allocation.
 */
class PopupGeometry {
    companion object {
        /** Cells are never squeezed below this fraction of their height; the popup moves down over the key row instead. */
        const val MIN_SHRINK = 0.6f
    }

    var count = 0
        private set
    var cols = 0
        private set
    var rows = 0
        private set
    var cellWidth = 0f
        private set
    var cellHeight = 0f
        private set

    /** Bounds of the whole popup. */
    var left = 0f
        private set
    var top = 0f
        private set
    var right = 0f
        private set
    var bottom = 0f
        private set

    /** True when cells are laid out from right to left. */
    var leftwards = false
        private set

    /**
     * @param keyLeft left edge of the pressed key
     * @param keyRight right edge of the pressed key
     * @param keyTop top edge of the pressed key
     * @param viewWidth width of the keyboard view (the popup stays inside)
     * @param topLimit the lowest y the popup may reach (negative when it may rise above the view into the suggestion strip)
     * @param cellWidth width of a cell (at least the key width is nice)
     * @param cellHeight height of a cell
     * @param maxCols most cells in one row
     * @param gap vertical space between the key and the popup
     * @param minLeft, maxRight where the popup may be (the whole view by default; on a split keyboard the pressed key's half
     *   and the gap, so a menu never covers the other half's keys)
     */
    fun compute(
        count: Int,
        keyLeft: Float,
        keyRight: Float,
        keyTop: Float,
        viewWidth: Float,
        topLimit: Float,
        cellWidth: Float,
        cellHeight: Float,
        maxCols: Int,
        gap: Float,
        minLeft: Float = 0f,
        maxRight: Float = viewWidth,
    ) {
        this.count = count
        this.cellWidth = cellWidth
        var cellH = cellHeight
        // within [minLeft, maxRight] (a split keyboard: the key's half and the gap): fewer columns, more rows, if need be
        val fit = if (cellWidth > 0f) ((maxRight - minLeft) / cellWidth).toInt() else maxCols
        cols = minOf(count, maxCols, fit).coerceAtLeast(1)
        // balance the rows: 7 cells in 4 columns -> 4 + 3
        val r = (count + cols - 1) / cols
        // not enough room above the key: shrink the cells so the popup stays visible, but not below 60% of their height
        val room = keyTop - gap - topLimit
        if (r * cellH > room && room / r >= cellHeight * MIN_SHRINK) cellH = room / r
        rows = r
        this.cellHeight = cellH
        val w = cols * cellWidth
        val h = rows * cellH
        val keyCenter = (keyLeft + keyRight) * 0.5f
        leftwards = keyCenter > viewWidth * 0.5f
        var l = if (leftwards) keyRight - w else keyLeft
        if (l < minLeft) l = minLeft
        if (l + w > maxRight) l = (maxRight - w).coerceAtLeast(minLeft)
        left = l
        right = l + w
        bottom = keyTop - gap
        top = bottom - h
        if (top < topLimit) {
            // no usable room above the key (a top row with no suggestion strip over it): the popup covers the key row
            // from the limit down instead of leaving the window
            top = topLimit
            bottom = top + h
        }
    }

    /** Left edge of the cell for popup [i]. */
    fun cellLeft(i: Int): Float {
        val col = i % cols
        return if (leftwards) right - (col + 1) * cellWidth else left + col * cellWidth
    }

    /** Top edge of the cell for popup [i]; the first row is the one nearest the key. */
    fun cellTop(i: Int): Float {
        val row = i / cols
        return bottom - (row + 1) * cellHeight
    }

    /**
     * The popup cell nearest to (x, y): the pointer may be anywhere, the closest cell wins, so a sloppy slide still
     * selects something sensible. Returns 0 if there are no cells.
     */
    fun indexAt(x: Float, y: Float): Int {
        if (count == 0) return 0
        val cx = ((x - left) / cellWidth).toInt().coerceIn(0, cols - 1)
        val col = if (leftwards) cols - 1 - cx else cx
        val rowFromBottom = ((bottom - y) / cellHeight).toInt().coerceIn(0, rows - 1)
        var idx = rowFromBottom * cols + col
        if (idx >= count) {
            // the last row is short: take the nearest existing cell in that row, else the row below
            idx = rowFromBottom * cols + ((count - 1) % cols).let { lastCol -> minOf(col, lastCol) }
            if (idx >= count) idx = count - 1
        }
        return idx
    }
}
