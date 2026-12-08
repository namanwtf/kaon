package io.github.namanwtf.kaon.keyboard

/**
 * "Split keyboard" (Appearance): on a big screen the letters go to the two sides, under the thumbs, with a calm empty gap
 * between them. See docs/BIG_SCREENS.md for the research behind the choices made here.
 */
enum class SplitMode(val id: String) {
    /**
     * Split on the unfolded inner screen of a foldable and on a big screen held sideways (the default), unless the user chose
     * one-handed mode or a big-screen width other than Comfortable: then the keyboard stays as they set it, as in 0.1.8.
     */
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
     * @param oneHanded the user's one-handed mode is on
     * @param width the user's "Keyboard width on big screens"
     */
    fun shouldSplit(
        mode: SplitMode,
        widthDp: Float,
        heightDp: Float,
        smallestWidthDp: Int,
        oneHanded: Boolean = false,
        width: BigScreenWidth = BigScreenWidth.COMFORTABLE,
    ): Boolean {
        if (mode == SplitMode.OFF) return false
        // a phone (cover screen) never: width class medium or larger AND a big display; a phone held sideways is wide but short
        if (WidthClass.of(widthDp) == WidthClass.COMPACT || !BigScreen.isBig(widthDp, smallestWidthDp)) return false
        if (mode == SplitMode.BIG_SCREENS) return true
        // Automatic keeps what the user chose themselves: one-handed mode, or a width other than the default, stays as in 0.1.8
        if (oneHanded || width != BigScreenWidth.COMFORTABLE) return false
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
 * @property variant the kind of this geometry: the first part of [KeyboardView.geometryVariant]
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
    /** The kinds of geometry a page can have: the first part of [KeyboardView.geometryVariant]. */
    const val VARIANT_FULL = "full"
    const val VARIANT_SPLIT = "split"
    const val VARIANT_SPLIT_REPEAT = "split-repeat"

    /**
     * The geometry variant of [shown] (the page as drawn, whole or split) in a geometry of [kind]: "kind.xxxxxxxx", where the
     * second part is a 32-bit FNV-1a hash of the keys as drawn, row by row (each key's type by its name, its text, and its
     * width to a thousandth). Any change to the key set or to its arrangement (the number row, a field's own keys, the mic,
     * emoji or globe key, the split) gives another variant; the same page gives the same variant in every process and in
     * every version, as long as the keys do not change (the type is hashed by name, not by its place in [KeyType], so adding
     * a type changes nothing; renaming one would, and SplitKeyboardTest pins known variants to catch that). The hash
     * says nothing about which layout it is, and two layouts could share one: data kept per variant is keyed by the layout's
     * id as well. Not on the touch or draw path ([KeyboardView] keeps it per page).
     */
    fun variantOf(kind: String, shown: KeyboardLayout): String {
        var h = FNV_OFFSET
        fun mix(v: Int) { h = (h xor v) * FNV_PRIME }
        for (row in shown.rows) {
            mix(ROW_MARK)
            for (key in row.keys) {
                for (c in key.type.name) mix(c.code)
                mix(TYPE_END)
                for (c in key.text) mix(c.code)
                mix(java.lang.Float.floatToIntBits(Math.round(key.weight * 1000f) / 1000f))
            }
        }
        return kind + "." + String.format(java.util.Locale.ROOT, "%08x", h)
    }

    private const val FNV_OFFSET = -0x7ee3623b // 0x811c9dc5
    private const val FNV_PRIME = 0x01000193
    private const val ROW_MARK = -1
    private const val TYPE_END = -2

    /** The narrowest piece of the space bar on either half, in key widths (see [spaceRow]). */
    const val MIN_SPACE_PIECE = 1f

    private const val EPS = 1e-3f

    /**
     * Index of the space bar that shows the language's name on [page]: the only one, or of the two pieces of a cut bar the
     * larger one (the name fits best there), on a tie the one on the side the script starts from. -1 with no space bar.
     */
    fun labelledSpace(page: KeyboardLayout): Int {
        var best = -1
        for ((i, key) in page.keys.withIndex()) {
            if (key.type != KeyType.SPACE) continue
            val w = key.weight
            best = when {
                best < 0 -> i
                w > page.keys[best].weight + EPS -> i
                w < page.keys[best].weight - EPS -> best
                else -> if (page.rtl) i else best
            }
        }
        return best
    }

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
            val spaceAt = row.keys.indexOfFirst { it.type == KeyType.SPACE }
            if (spaceAt >= 0 && row.keys.count { it.type == KeyType.SPACE } == 1) {
                // the space bar's row: a piece of the bar under each thumb, whatever sits beside it (see [spaceRow])
                k = spaceRow(row, spaceAt, middle, k, left, right, leftSrc, rightSrc, rightSecond)
            } else {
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

    /**
     * The row of the space bar, cut so that each half has a piece of the bar at least [MIN_SPACE_PIECE] wide: the keys before
     * the bar stay on the left half, the keys after it on the right, each half is half the row, and the bar fills what is
     * left of each half. Keys beside the bar that leave less than that are narrowed together (they keep their order and
     * side) rather than the bar being dropped from a half. Returns the next key id.
     */
    private fun spaceRow(
        row: RowDef, spaceAt: Int, half: Float, firstId: Int,
        left: MutableList<KeyDef>, right: MutableList<KeyDef>,
        leftSrc: MutableList<Int>, rightSrc: MutableList<Int>, rightSecond: MutableList<Boolean>,
    ): Int {
        var id = firstId
        val before = fitted(row.keys.subList(0, spaceAt), half - MIN_SPACE_PIECE)
        val after = fitted(row.keys.subList(spaceAt + 1, row.keys.size), half - MIN_SPACE_PIECE)
        for (key in before) { left += key; if (key.type != KeyType.GAP) leftSrc += id++ }
        val space = row.keys[spaceAt]
        val spaceId = id++
        left += space.copy(weight = half - before.sumOf { it.weight.toDouble() }.toFloat())
        leftSrc += spaceId
        right += space.copy(weight = half - after.sumOf { it.weight.toDouble() }.toFloat())
        rightSrc += spaceId
        rightSecond += true
        for (key in after) { right += key; if (key.type != KeyType.GAP) { rightSrc += id++; rightSecond += false } }
        return id
    }

    /** [keys] as they are if they fit in [room] key widths, else all narrowed by the same factor to fit. */
    private fun fitted(keys: List<KeyDef>, room: Float): List<KeyDef> {
        val total = keys.sumOf { it.weight.toDouble() }.toFloat()
        if (total <= room + EPS || total <= 0f) return keys
        val scale = room / total
        return keys.map { if (it.type == KeyType.GAP) KeyDef.gap(it.weight * scale) else it.copy(weight = it.weight * scale) }
    }
}
