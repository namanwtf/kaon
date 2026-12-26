package io.github.namanwtf.kaon.keyboard.emoji

/**
 * One emoji cell. [display] is what is drawn and inserted (the skin-tone variant when one was chosen), [entry] is the list
 * entry it belongs to (null for a recent emoji that is no longer in the list), [tone] is the tone [display] shows (-1 none).
 * A sticker's cell has its [sticker] (and the emoji it shows as [display], or nothing for one of the user's own).
 */
class EmojiItem(
    val display: String,
    val entry: EmojiEntry?,
    val tone: Int = -1,
    val sticker: io.github.namanwtf.kaon.keyboard.stickers.Sticker? = null,
)

/**
 * A titled run of cells: a category, the recent emoji, or a group of kaomoji. [tab] is the glyph on its tab; an empty [tab]
 * puts the section under the tab of the section before it (the kaomoji groups share one tab), [tabTitle] being what that
 * tab is called when it is not [title]. A cell is [span] columns wide (a kaomoji is wider than an emoji); [isText] cells
 * are text drawn in the key colour, not emoji. A row of a sticker section ([isSticker]) is [rowScale] cells tall; its tab
 * shows the picture of [tabSticker].
 */
class EmojiSection(
    val key: Int,
    val title: String,
    val tab: String,
    val items: List<EmojiItem>,
    val isRecents: Boolean = false,
    val span: Int = 1,
    val isText: Boolean = false,
    val tabTitle: String? = null,
    val isSticker: Boolean = false,
    val rowScale: Float = 1f,
    val tabSticker: io.github.namanwtf.kaon.keyboard.stickers.Sticker? = null,
) {
    companion object {
        const val RECENTS_KEY = -1

        /** The first kaomoji group's key; the others follow. */
        const val KAOMOJI_KEY = 1000

        /** The first sticker section's key; the others follow. */
        const val STICKERS_KEY = 2000
    }
}

/**
 * The geometry of the scrolling grid, with no Android in it: sections one after the other, each a title row and rows of
 * [columns] cells. [layout] must be called before anything else is asked. Heights are in pixels (any unit, as long as it is
 * the same everywhere).
 */
class EmojiGridModel {
    var sections: List<EmojiSection> = emptyList()
        private set
    var columns = 1
        private set
    var cellHeight = 1f
        private set
    var headerHeight = 0f
        private set

    /** Total height of all rows. */
    var contentHeight = 0f
        private set

    // one entry per row
    private var perRow = IntArray(0)
    private var rowTop = FloatArray(0)
    private var rowSection = IntArray(0)

    /** Index (in the section) of the first item of the row; -1 for a title row. */
    private var rowFirst = IntArray(0)
    private var rowCount = 0
    private var sectionStart = IntArray(0)

    fun layout(sections: List<EmojiSection>, columns: Int, cellHeight: Float, headerHeight: Float) {
        this.sections = sections
        this.columns = columns.coerceAtLeast(1)
        this.cellHeight = cellHeight
        this.headerHeight = headerHeight
        perRow = IntArray(sections.size) { (this.columns / sections[it].span.coerceAtLeast(1)).coerceAtLeast(1) }
        var rows = 0
        for (si in sections.indices) {
            val s = sections[si]
            if (s.items.isNotEmpty()) rows += 1 + (s.items.size + perRow[si] - 1) / perRow[si]
        }
        rowTop = FloatArray(rows + 1)
        rowSection = IntArray(rows)
        rowFirst = IntArray(rows)
        sectionStart = IntArray(sections.size)
        var r = 0
        var y = 0f
        for (si in sections.indices) {
            val s = sections[si]
            if (s.items.isEmpty()) {
                sectionStart[si] = -1
                continue
            }
            sectionStart[si] = r
            rowTop[r] = y; rowSection[r] = si; rowFirst[r] = -1; r++
            y += headerHeight
            var i = 0
            while (i < s.items.size) {
                rowTop[r] = y; rowSection[r] = si; rowFirst[r] = i; r++
                y += cellHeight * s.rowScale
                i += perRow[si]
            }
        }
        rowTop[r] = y
        rowCount = r
        contentHeight = y
    }

    val rows: Int get() = rowCount

    fun rowTopOf(row: Int): Float = rowTop[row]
    fun rowBottomOf(row: Int): Float = rowTop[row + 1]
    fun isHeader(row: Int): Boolean = rowFirst[row] < 0
    fun sectionOfRow(row: Int): Int = rowSection[row]

    /** How many cells a row of section [index] holds: [columns], or fewer for wide cells. */
    fun perRow(index: Int): Int = perRow.getOrNull(index) ?: columns

    /** The height of row [row] (a title row's, or its cells'). */
    fun rowHeight(row: Int): Float = rowTop[row + 1] - rowTop[row]

    /** The row that holds item [item] of section [section], or -1. */
    fun rowOfItem(section: Int, item: Int): Int {
        val start = sectionStart.getOrNull(section) ?: return -1
        return if (start < 0) -1 else start + 1 + item / perRow(section)
    }

    /** First item (index in its section) of cell row [row], or -1 for a title row. */
    fun firstItemOfRow(row: Int): Int = rowFirst[row]

    /** The row that contains vertical position [y] (in content coordinates), or -1 above the first or below the last. */
    fun rowAt(y: Float): Int {
        if (rowCount == 0 || y < 0f || y >= rowTop[rowCount]) return -1
        var lo = 0
        var hi = rowCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (rowTop[mid] <= y) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The cell at content position ([x] within [width], [y]): the section and the item in it, or null where there is none. */
    fun cellAt(x: Float, y: Float, width: Float, rtl: Boolean, out: IntArray): Boolean {
        val row = rowAt(y)
        if (row < 0 || rowFirst[row] < 0 || width <= 0f || x < 0f || x >= width) return false
        val n = perRow[rowSection[row]]
        var col = (x / (width / n)).toInt().coerceIn(0, n - 1)
        if (rtl) col = n - 1 - col
        val section = sections[rowSection[row]]
        val item = rowFirst[row] + col
        if (item >= section.items.size) return false
        out[0] = rowSection[row]
        out[1] = item
        return true
    }

    /** The title row of section [index], or -1 for a section that is empty or unknown. */
    fun sectionStartRow(index: Int): Int = sectionStart.getOrNull(index) ?: -1

    /** Where section [index] starts (the top of its title row), or 0 for a section that is empty or unknown. */
    fun sectionTop(index: Int): Float {
        val r = sectionStart.getOrNull(index) ?: return 0f
        return if (r < 0) 0f else rowTop[r]
    }

    /** The section a viewer at scroll offset [scrollY] is reading (the one at the top edge; the last one when scrolled to the end). */
    fun sectionAt(scrollY: Float): Int {
        val row = rowAt(scrollY.coerceIn(0f, (contentHeight - 1f).coerceAtLeast(0f)))
        return if (row < 0) 0 else rowSection[row]
    }

    /** Largest scroll offset for a viewport of [viewport] pixels. */
    fun maxScroll(viewport: Float): Float = (contentHeight - viewport).coerceAtLeast(0f)
}
