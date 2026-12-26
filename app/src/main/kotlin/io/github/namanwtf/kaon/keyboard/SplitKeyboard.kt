package io.github.namanwtf.kaon.keyboard

/**
 * "Split keyboard" (Appearance): on a big screen the letters go to the two sides, under the thumbs, with a calm empty gap
 * between them. See docs/BIG_SCREENS.md for the research behind the choices made here.
 */
enum class SplitMode(val id: String) {
    /**
     * Split on the unfolded inner screen of a foldable and on a big screen held sideways (the default), whatever one-handed
     * mode and "Keyboard width on big screens" say: those apply where the keyboard is whole (the cover screen, a phone, a
     * tablet held upright, number pads).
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

/**
 * "Space between the halves" (key `split_gap`): the share of the width each half takes, so how wide the empty middle is, and
 * the most a half may take ([halfMaxDp]). A half is at least 200 dp and the gap at least 48 dp ([SplitSizing]).
 */
enum class SplitGap(val id: String, val halfShare: Float, val halfMaxDp: Float = SplitSizing.HALF_MAX_DP) {
    /**
     * Each half 44 % of the width, up to 340 dp: a gap of about 12 %. Its cap is higher than the others' so that it is clearly
     * narrower than Medium on an unfolded phone of 700 to 770 dp, where 300 dp would hold it at almost Medium's size.
     */
    NARROW("narrow", 0.44f, SplitSizing.NARROW_HALF_MAX_DP),

    /** Each half 41 % of the width, as Gboard on a foldable: a gap of about 18 % (the default). */
    MEDIUM("medium", 0.41f),

    /** Each half 36 % of the width: a gap of about 28 %, exactly the halves of Kaon 0.1.11 and 0.1.12. */
    WIDE("wide", SplitSizing.HALF_SHARE);

    companion object {
        val DEFAULT = MEDIUM

        fun fromId(id: String?): SplitGap = entries.firstOrNull { it.id == id } ?: DEFAULT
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
 * The screen the keyboard is on: the whole display area it spans, in dp as drawn now ([widthDp] x [heightDp]), and
 * [sizeScale], how much the user's Display size setting enlarges things (the density now over the phone's default density:
 * 1 at the default display size, about 1.1 to 1.5 when it is raised, 0.85 when lowered). [widthDp] x [sizeScale] is the
 * width the screen has at the default display size, which says how big it really is whatever the setting.
 * [shortSideInches] is the physical length of the short side, from the panel's own dots per inch, or 0 when it is not known
 * or not believable.
 */
data class ScreenShape(val widthDp: Float, val heightDp: Float, val sizeScale: Float = 1f, val shortSideInches: Float = 0f) {
    /** The shorter side at the default display size. */
    val shortSideDefaultDp: Float get() = minOf(widthDp, heightDp) * sizeScale

    /** The longer side over the shorter one (1 for a square screen). */
    val aspect: Float get() = if (minOf(widthDp, heightDp) <= 0f) 0f else maxOf(widthDp, heightDp) / minOf(widthDp, heightDp)

    val known: Boolean get() = widthDp > 0f && heightDp > 0f
}

/** What the split keyboard does on a screen, and why (also shown in Settings: "On this screen: ..."). */
enum class SplitVerdict(val splits: Boolean) {
    /** Split. */
    SPLIT(true),

    /** Whole: Split keyboard is Off. */
    OFF(false),

    /** Whole: a phone or a foldable's cover screen, upright or sideways. */
    PHONE_SIZED(false),

    /** Whole: Automatic, and a tablet held upright (taller than near square). */
    TABLET_UPRIGHT(false),

    /** Whole: the keyboard is too narrow for two halves (a very large display size on a small screen). */
    TOO_NARROW(false),

    /** Whole: the screen's size is not known. */
    UNKNOWN(false),
}

/**
 * Whether the keyboard is split, from the screen it is on ([ScreenShape]), never from a device name. The same numbers come
 * back after every fold, unfold, rotation and window resize, so the answer follows them by itself. See docs/BIG_SCREENS.md
 * for the screen sizes behind the limits.
 */
object SplitDecision {
    /**
     * A screen whose sides are both at least this long at the default display size, and that is not long and thin
     * ([UNFOLDED_MAX_ASPECT]), is an unfolded inner screen (667 to 819 dp on every book-style foldable listed in the docs).
     * Phones and cover screens are at most about 450 dp across.
     */
    const val UNFOLDED_MIN_SIDE_DP = 520f

    /** An unfolded inner screen is 1.04 to 1.2 times longer than wide; a phone or a cover screen 1.9 to 2.6. */
    const val UNFOLDED_MAX_ASPECT = 1.6f

    /** A screen whose short side is at least this at the default display size is a tablet: big, whatever its aspect. */
    const val TABLET_MIN_SIDE_DP = 600f

    /**
     * A big screen held upright splits under Automatic only when it is at most this much taller than wide: the unfolded
     * inner screen of a book-style foldable (about 1.0 to 1.2), not a tablet held upright (1.4 to 1.6).
     */
    const val NEAR_SQUARE_MAX_RATIO = 1.3f

    /** Below this keyboard width (dp, as drawn) there is no room for two halves and a gap. */
    const val MIN_KEYBOARD_DP = 400f

    /**
     * A screen whose short side is physically shorter than this (inches) is never big, whatever its size in dp says: phones
     * are 2.5 to 3.0 in across, flip phones' cover screens less, a 7 in tablet 3.5 in, unfolded inner screens 4.8 in or more.
     */
    const val PHYSICAL_NEVER_BELOW_IN = 3.3f

    /**
     * A screen whose short side is physically at least this long (inches) and that is not long and thin is big, even when
     * the default density is not the screen's own (a foldable whose two screens have different defaults).
     */
    const val PHYSICAL_UNFOLDED_FROM_IN = 4.5f

    /**
     * The inches are believed only when they agree roughly with the dp: every phone, foldable and tablet in the docs has 129
     * to 172 dp per inch at the default display size. A display that reports wrong dots per inch (some do) falls outside and
     * is judged by its dp alone.
     */
    const val MIN_DP_PER_INCH = 80f
    const val MAX_DP_PER_INCH = 240f

    /** [ScreenShape.shortSideInches] when it is known and agrees with the dp ([MIN_DP_PER_INCH]), else 0. */
    fun believedInches(screen: ScreenShape): Float {
        val inches = screen.shortSideInches
        if (inches <= 0f) return 0f
        val dpPerInch = screen.shortSideDefaultDp / inches
        return if (dpPerInch in MIN_DP_PER_INCH..MAX_DP_PER_INCH) inches else 0f
    }

    /**
     * True for an unfolded inner screen or a tablet, in either orientation, at any display size. The physical size, when
     * believed ([believedInches]), comes first: under [PHYSICAL_NEVER_BELOW_IN] never, from [PHYSICAL_UNFOLDED_FROM_IN] (and
     * not long and thin) always; in between, and when it is not known, the size at the default display size decides.
     */
    fun isBigScreen(screen: ScreenShape): Boolean {
        if (!screen.known) return false
        val inches = believedInches(screen)
        if (inches > 0f && inches < PHYSICAL_NEVER_BELOW_IN) return false
        if (inches >= PHYSICAL_UNFOLDED_FROM_IN && screen.aspect <= UNFOLDED_MAX_ASPECT) return true
        val side = screen.shortSideDefaultDp
        return side >= TABLET_MIN_SIDE_DP || (side >= UNFOLDED_MIN_SIDE_DP && screen.aspect <= UNFOLDED_MAX_ASPECT)
    }

    /**
     * What the keyboard does on [screen] under [mode], with [keyboardWidthDp] of width for its keys (the screen's width less
     * any side insets). One-handed mode and the big-screen width play no part: where the keyboard splits they are set aside,
     * and where it is whole they apply as in 0.1.8.
     */
    fun decide(mode: SplitMode, screen: ScreenShape, keyboardWidthDp: Float = screen.widthDp): SplitVerdict = when {
        mode == SplitMode.OFF -> SplitVerdict.OFF
        !screen.known -> SplitVerdict.UNKNOWN
        !isBigScreen(screen) -> SplitVerdict.PHONE_SIZED
        keyboardWidthDp < MIN_KEYBOARD_DP -> SplitVerdict.TOO_NARROW
        mode == SplitMode.BIG_SCREENS -> SplitVerdict.SPLIT
        screen.widthDp >= screen.heightDp -> SplitVerdict.SPLIT // sideways: a tablet in landscape, the unfolded screen turned
        screen.heightDp / screen.widthDp <= NEAR_SQUARE_MAX_RATIO -> SplitVerdict.SPLIT // upright: the near-square unfolded screen
        else -> SplitVerdict.TABLET_UPRIGHT
    }

    fun shouldSplit(mode: SplitMode, screen: ScreenShape, keyboardWidthDp: Float = screen.widthDp): Boolean =
        decide(mode, screen, keyboardWidthDp).splits
}

/** How big the two halves are. Pure arithmetic, shared by the view, the frame and the tests. */
object SplitSizing {
    /** Each half is at most this wide: about 48 mm, the reach of a thumb from the edge it holds (a tablet). Narrow allows 340. */
    const val HALF_MAX_DP = 300f

    /** The most a half of [SplitGap.NARROW] may take: 0.44 of a 770 dp screen (an unfolded phone held sideways). */
    const val NARROW_HALF_MAX_DP = 340f

    /** The share of the width each half took in 0.1.11 and 0.1.12: what [SplitGap.WIDE] keeps. */
    const val HALF_SHARE = 0.36f

    /** ...but a half is never narrower than this (keys about as wide as on a phone), unless the gap would close. */
    const val HALF_MIN_DP = 200f

    /** The gap between the halves is at least this wide (it is wider on most screens). */
    const val MIN_GAP_DP = 48f

    /** A touch may land this many key widths into the gap and still count for the nearest key (thumbs overshoot)... */
    const val REACH_KEYS = 0.5f

    /** ...but never more than this share of the gap, so its middle always stays empty. */
    const val REACH_MAX_GAP_SHARE = 0.33f

    /**
     * Width of one half for [usableDp] of width (the keys' area less its side padding): [gap]'s share of the width, kept
     * between [HALF_MIN_DP] and [gap]'s [SplitGap.halfMaxDp], and never so wide that the gap is under [MIN_GAP_DP].
     */
    fun halfDp(usableDp: Float, gap: SplitGap = SplitGap.DEFAULT): Float =
        minOf((usableDp * gap.halfShare).coerceIn(HALF_MIN_DP, gap.halfMaxDp), (usableDp - MIN_GAP_DP) * 0.5f).coerceAtLeast(0f)

    fun halfPx(usablePx: Float, density: Float, gap: SplitGap = SplitGap.DEFAULT): Float =
        if (density <= 0f) 0f else halfDp(usablePx / density, gap) * density

    /** The row-height boost of a split keyboard: the same as a centred keyboard as wide as both halves together. */
    fun rowBoost(availableDp: Float, gap: SplitGap = SplitGap.DEFAULT): Float = BigScreen.rowBoost(2f * halfDp(availableDp, gap))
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

    /**
     * Whether [page] is split: a page of a kind that [splits], unless it is a flick pad (the Japanese 12 keys). That is a grid
     * of five big keys a row like a number pad, whose middle column a split would cut in two, so it stays whole like one.
     */
    fun splits(page: KeyboardLayout): Boolean = splits(page.kind) && !page.flick

    /** The split form of [page], or null for a page that is not split ([splits]). Not on the draw or touch path. */
    fun build(page: KeyboardLayout, repeatMiddle: Boolean): SplitLayout? {
        if (!splits(page)) return null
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

    /**
     * [keys] as they are if they fit in [room] key widths, else all narrowed by the same factor to fit (never below nothing: a
     * row narrower than two keys, which only a layout of the user's own could be, leaves no room rather than less).
     */
    private fun fitted(keys: List<KeyDef>, room: Float): List<KeyDef> {
        val total = keys.sumOf { it.weight.toDouble() }.toFloat()
        if (total <= room + EPS || total <= 0f) return keys
        val scale = room.coerceAtLeast(0f) / total
        return keys.map { if (it.type == KeyType.GAP) KeyDef.gap(it.weight * scale) else it.copy(weight = it.weight * scale) }
    }
}
