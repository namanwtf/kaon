package io.github.namanwtf.kaon.keyboard

/**
 * "Split keyboard" (Appearance): on a big screen the letters go to the two sides, under the thumbs, with a calm empty gap
 * between them. See docs/BIG_SCREENS.md for the research behind the choices made here.
 */
enum class SplitMode(val id: String) {
    /** Split on the unfolded inner screen of a foldable and on a big screen held sideways (the default). */
    AUTO("auto"),

    /** Split on every big screen, in both orientations. */
    BIG_SCREENS("big_screens"),

    /** Never split: the keyboard exactly as in 0.1.8. */
    OFF("off");

    companion object {
        fun fromId(id: String?): SplitMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/** The Material window size classes (developer.android.com, "Use window size classes"), by width. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED;

    companion object {
        const val MEDIUM_FROM_DP = 600f
        const val EXPANDED_FROM_DP = 840f

        fun of(widthDp: Float): WidthClass = when {
            widthDp < MEDIUM_FROM_DP -> COMPACT
            widthDp < EXPANDED_FROM_DP -> MEDIUM
            else -> EXPANDED
        }
    }
}

/**
 * Whether the keyboard is split, from the window it is in: its width, its height and the display's smallest side, all in dp
 * (never a device name). The same numbers come back after every fold, unfold, rotation and window resize, so the answer
 * follows them by itself.
 */
object SplitDecision {
    /**
     * A big portrait window at most this much taller than wide is the unfolded inner screen of a book-style foldable (about
     * 1.0 to 1.2: Galaxy Z Fold, Pixel Fold, OnePlus Open); a tablet held upright is taller (1.4 to 1.6).
     */
    const val NEAR_SQUARE_MAX_RATIO = 1.3f

    /**
     * @param widthDp width the keyboard has
     * @param heightDp height of the window (the app area of the screen), 0 or less when unknown
     * @param smallestWidthDp the display's smallest side
     */
    fun shouldSplit(mode: SplitMode, widthDp: Float, heightDp: Float, smallestWidthDp: Int): Boolean {
        if (mode == SplitMode.OFF) return false
        // a phone (cover screen) never: width class medium or larger AND a big display; a phone held sideways is wide but short
        if (WidthClass.of(widthDp) == WidthClass.COMPACT || !BigScreen.isBig(widthDp, smallestWidthDp)) return false
        if (mode == SplitMode.BIG_SCREENS) return true
        if (heightDp <= 0f) return false
        if (widthDp >= heightDp) return true // sideways: a tablet in landscape, the unfolded screen turned
        return heightDp / widthDp <= NEAR_SQUARE_MAX_RATIO // upright: only the near-square unfolded screen
    }
}

/** How big the two halves are. Pure arithmetic, shared by the view, the frame and the tests. */
object SplitSizing {
    /** Each half is at most this wide: about 48 mm, the reach of a thumb from the edge it holds. */
    const val HALF_MAX_DP = 300f

    /** The gap between the halves is at least this wide (it is wider on most screens). */
    const val MIN_GAP_DP = 48f

    /** A touch may land this many key widths into the gap and still count for the nearest key (thumbs overshoot)... */
    const val REACH_KEYS = 0.5f

    /** ...but never more than this share of the gap, so its middle always stays empty. */
    const val REACH_MAX_GAP_SHARE = 0.33f

    /** Width of one half for [usableDp] of width (the keys' area less its side padding). */
    fun halfDp(usableDp: Float): Float = minOf(HALF_MAX_DP, (usableDp - MIN_GAP_DP) * 0.5f).coerceAtLeast(0f)

    fun halfPx(usablePx: Float, density: Float): Float = if (density <= 0f) 0f else halfDp(usablePx / density) * density

    /** The row-height boost of a split keyboard: the same as a centred keyboard as wide as both halves together. */
    fun rowBoost(availableDp: Float): Float = BigScreen.rowBoost(2f * halfDp(availableDp))
}

/**
 * A page cut in two halves along the middle of each row. The rows of [layout] hold the left half's keys, then the right half's
 * (from index [rightFrom] of the row): the geometry puts them against the two edges ([KeyboardGeometry.layoutSplit]).
 *
 * Every key keeps the position it has in the whole page, counted in key widths, so each half is a piece of the unsplit
 * keyboard: the stagger of the rows is kept, and the right half is the left one moved sideways by a row's [shift]. That is
 * also how a swipe across the gap is understood: its points are moved back by that shift.
 *
 * A key that the middle cuts in two (G and V on QWERTY, whose rows are staggered) is on both halves when [repeatMiddle] is
 * on, as Gboard does; otherwise it goes to the side that holds more of it (on a tie, the side the script starts from). The
 * space bar is cut at the middle into two space keys.
 *
 * @property base the whole page
 * @property source for each key of [layout], the index of the key in [base]: a stable key id that is the same in both
 *   geometries (both copies of a repeated key and both pieces of the space bar have the id of the one key they come from)
 * @property second for each key of [layout], true for the right-hand copy of a repeated key or piece of a cut key
 * @property rightFrom per row: index in `layout.rows[r].keys` where the right half starts
 * @property rowWeight per row: the row's total weight in the whole page
 * @property leftEnd per row: where the left half ends, in key widths from the row's start
 * @property rightStart per row: where the right half starts, in key widths (smaller than [leftEnd] when a key is on both)
 * @property maxHalf the widest half of any row, in key widths: one half's width is this many keys
 * @property variant the name of this geometry, for anything that keeps data per geometry (see [KeyboardView.geometryVariant])
 */
class SplitLayout(
    val base: KeyboardLayout,
    val layout: KeyboardLayout,
    val source: IntArray,
    val second: BooleanArray,
    val rightFrom: IntArray,
    val rowWeight: FloatArray,
    val leftEnd: FloatArray,
    val rightStart: FloatArray,
    val maxHalf: Float,
    val repeatMiddle: Boolean,
) {
    val variant: String get() = if (repeatMiddle) SplitLayouts.VARIANT_SPLIT_REPEAT else SplitLayouts.VARIANT_SPLIT
}

object SplitLayouts {
    /** Names of the geometries a page can have ([KeyboardView.geometryVariant]). */
    const val VARIANT_FULL = "full"
    const val VARIANT_SPLIT = "split"
    const val VARIANT_SPLIT_REPEAT = "split-repeat"

    /** A piece of the space bar narrower than this many key widths is not made: the bar goes whole to one side instead. */
    const val MIN_SPACE_PIECE = 1f

    private const val EPS = 1e-3f

    /** Pages that are split: the letters and the two symbols pages. A number or phone pad stays whole (see docs). */
    fun splits(kind: LayerKind): Boolean = kind == LayerKind.LETTERS || kind == LayerKind.SYMBOLS1 || kind == LayerKind.SYMBOLS2

    /** The split form of [page], or null for a page that is not split ([splits]). Not on the draw or touch path. */
    fun build(page: KeyboardLayout, repeatMiddle: Boolean): SplitLayout? {
        if (!splits(page.kind)) return null
        val rows = ArrayList<RowDef>(page.rows.size)
        val source = ArrayList<Int>()
        val second = ArrayList<Boolean>()
        val rightFrom = IntArray(page.rows.size)
        val rowWeight = FloatArray(page.rows.size)
        val leftEnd = FloatArray(page.rows.size)
        val rightStart = FloatArray(page.rows.size)
        var maxHalf = 0f
        var k = 0 // index of the next real key of the base page
        for ((r, row) in page.rows.withIndex()) {
            val w = row.totalWeight
            val middle = w * 0.5f
            val left = ArrayList<KeyDef>()
            val right = ArrayList<KeyDef>()
            val leftSrc = ArrayList<Int>()
            val rightSrc = ArrayList<Int>()
            val rightSecond = ArrayList<Boolean>()
            var x = 0f
            for (key in row.keys) {
                val a = x
                val b = x + key.weight
                x = b
                val real = key.type != KeyType.GAP
                val id = if (real) k++ else -1
                fun toLeft(d: KeyDef = key) { left += d; if (d.type != KeyType.GAP) leftSrc += id }
                fun toRight(d: KeyDef = key, copy: Boolean = false) { right += d; if (d.type != KeyType.GAP) { rightSrc += id; rightSecond += copy } }
                when {
                    b <= middle + EPS -> toLeft()
                    a >= middle - EPS -> toRight()
                    key.type == KeyType.GAP -> { toLeft(KeyDef.gap(middle - a)); toRight(KeyDef.gap(b - middle)) }
                    key.type == KeyType.SPACE && minOf(middle - a, b - middle) >= MIN_SPACE_PIECE -> {
                        toLeft(key.copy(weight = middle - a))
                        toRight(key.copy(weight = b - middle), copy = true)
                    }
                    repeatMiddle && key.isTypingKey -> { toLeft(); toRight(copy = true) }
                    else -> {
                        val l = middle - a
                        val rr = b - middle
                        val goLeft = if (kotlin.math.abs(l - rr) <= EPS) !page.rtl else l > rr
                        if (goLeft) toLeft() else toRight()
                    }
                }
            }
            rightFrom[r] = left.size
            rowWeight[r] = w
            leftEnd[r] = left.sumOf { it.weight.toDouble() }.toFloat()
            rightStart[r] = w - right.sumOf { it.weight.toDouble() }.toFloat()
            maxHalf = maxOf(maxHalf, leftEnd[r], w - rightStart[r])
            rows += RowDef(left + right)
            source.addAll(leftSrc); second.addAll(leftSrc.map { false })
            source.addAll(rightSrc); second.addAll(rightSecond)
        }
        val shown = page.withRows(rows)
        check(shown.keys.size == source.size) { "split of ${page.id}: ${shown.keys.size} keys, ${source.size} ids" }
        return SplitLayout(
            page, shown, source.toIntArray(), second.toBooleanArray(), rightFrom, rowWeight, leftEnd, rightStart,
            maxHalf.coerceAtLeast(1f), repeatMiddle,
        )
    }
}
