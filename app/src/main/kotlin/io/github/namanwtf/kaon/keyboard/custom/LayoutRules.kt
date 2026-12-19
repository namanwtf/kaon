package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout

/** The limits of a custom layout and of its file (docs/MULTILANGUAGE.md, "Your own layouts"). */
object LayoutLimits {
    /** A layout file is read only up to this many bytes; a bigger one is refused unread. */
    const val MAX_FILE_BYTES = 16 * 1024
    const val MAX_LINES = 64
    const val MAX_LINE_CHARS = 2000
    const val MAX_ROWS = 6
    const val MAX_KEYS_PER_ROW = 14
    const val MAX_KEYS = 80
    const val MAX_POPUPS = 24

    /** Code points of one long-press entry ("{.com}" style strings) or one shifted form. */
    const val MAX_POPUP_LENGTH = 8
    const val MAX_NAME_LENGTH = 40

    /** How many custom layouts can be kept. */
    const val MAX_LAYOUTS = 20

    const val MIN_WIDTH = 0.5f
    const val MAX_CHARACTER_WIDTH = 3f
    const val MAX_SPECIAL_WIDTH = 8f
    const val MIN_GAP = 0.1f
    const val MAX_GAP = 3f

    /** The sum of the widths of a row (a key of the usual width counts 1; the widest built-in row is 13). */
    const val MAX_ROW_WIDTH = 16f

    /**
     * Whether [cp] may be on a key: letters, marks, digits, punctuation and symbols, and the two joiners the Indian scripts
     * use. Never control or format characters (other than the joiners), white space, surrogates, private-use or unassigned
     * code points.
     */
    fun allowedCodePoint(cp: Int): Boolean {
        if (cp == 0x200C || cp == 0x200D) return true
        return when (Character.getType(cp)) {
            Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.SURROGATE.toInt(), Character.PRIVATE_USE.toInt(),
            Character.UNASSIGNED.toInt(), Character.SPACE_SEPARATOR.toInt(), Character.LINE_SEPARATOR.toInt(),
            Character.PARAGRAPH_SEPARATOR.toInt() -> false
            else -> true
        }
    }

    fun allowedText(s: String): Boolean = s.isNotEmpty() && s.codePoints().allMatch { allowedCodePoint(it) }
}

/** Something that keeps a draft from being saved. [row] and [key] point at it (-1: the whole layout or row). */
data class LayoutProblem(val kind: Kind, val row: Int = -1, val key: Int = -1, val what: DraftKind? = null) {
    enum class Kind {
        UNKNOWN_BASE, NAME_EMPTY, NAME_TOO_LONG, NAME_CHARACTERS, NO_ROWS, TOO_MANY_ROWS, EMPTY_ROW, TOO_MANY_KEYS_IN_ROW,
        TOO_MANY_KEYS, ROW_TOO_WIDE, WIDTH, EMPTY_KEY, CHARACTER, SHIFTED, POPUP_COUNT, POPUP, MISSING_KEY, DUPLICATE_KEY,
        DUPLICATE_LETTER, NO_LETTERS, DOES_NOT_PARSE,
    }
}

/** The checks a custom layout passes before it is saved or used. Pure. */
object LayoutRules {
    /** The keys every custom layout keeps: without them the keyboard could not type a space, delete, send or reach the symbols. */
    private val ALWAYS = listOf(DraftKind.SPACE, DraftKind.DELETE, DraftKind.ENTER, DraftKind.SYMBOLS)

    /**
     * Every problem of [draft], made from the built-in layout [base] (null: not a built-in language layout). An empty list
     * means it can be saved. The checks are cheap: run on every edit.
     */
    fun validate(draft: LayoutDraft, base: KeyboardLayout?): List<LayoutProblem> {
        val out = ArrayList<LayoutProblem>()
        if (base == null || !base.isLetterPage || CustomLayoutIds.isCustom(draft.base) || base.id != draft.base) {
            out += LayoutProblem(LayoutProblem.Kind.UNKNOWN_BASE)
        }
        val name = draft.name.trim()
        when {
            name.isEmpty() -> out += LayoutProblem(LayoutProblem.Kind.NAME_EMPTY)
            name.codePointCount(0, name.length) > LayoutLimits.MAX_NAME_LENGTH -> out += LayoutProblem(LayoutProblem.Kind.NAME_TOO_LONG)
            name.codePoints().anyMatch { it != ' '.code && !LayoutLimits.allowedCodePoint(it) } -> out += LayoutProblem(LayoutProblem.Kind.NAME_CHARACTERS)
        }
        val rows = draft.rows
        if (rows.isEmpty()) out += LayoutProblem(LayoutProblem.Kind.NO_ROWS)
        if (rows.size > LayoutLimits.MAX_ROWS) out += LayoutProblem(LayoutProblem.Kind.TOO_MANY_ROWS)
        var total = 0
        val letters = HashMap<String, Pair<Int, Int>>()
        var letterCount = 0
        val counts = HashMap<DraftKind, Int>()
        for ((r, row) in rows.withIndex()) {
            val real = row.count { it.kind != DraftKind.GAP }
            total += real
            if (real == 0) out += LayoutProblem(LayoutProblem.Kind.EMPTY_ROW, r)
            if (real > LayoutLimits.MAX_KEYS_PER_ROW) out += LayoutProblem(LayoutProblem.Kind.TOO_MANY_KEYS_IN_ROW, r)
            if (row.sumOf { it.effectiveWidth.toDouble() } > LayoutLimits.MAX_ROW_WIDTH + 1e-4) out += LayoutProblem(LayoutProblem.Kind.ROW_TOO_WIDE, r)
            for ((k, key) in row.withIndex()) {
                counts[key.kind] = (counts[key.kind] ?: 0) + 1
                val (min, max) = when (key.kind) {
                    DraftKind.CHARACTER -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_CHARACTER_WIDTH
                    DraftKind.GAP -> LayoutLimits.MIN_GAP to LayoutLimits.MAX_GAP
                    else -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_SPECIAL_WIDTH
                }
                val w = key.effectiveWidth
                if (!(w >= min - 1e-4f && w <= max + 1e-4f)) out += LayoutProblem(LayoutProblem.Kind.WIDTH, r, k)
                when (key.kind) {
                    DraftKind.CHARACTER -> {
                        when {
                            key.main.isEmpty() -> out += LayoutProblem(LayoutProblem.Kind.EMPTY_KEY, r, k)
                            !DraftTokens.isOneGrapheme(key.main) || !LayoutLimits.allowedText(key.main) -> out += LayoutProblem(LayoutProblem.Kind.CHARACTER, r, k)
                            isLetterLike(key.main) -> {
                                letterCount++
                                val folded = key.main.lowercase(java.util.Locale.ROOT)
                                if (letters.put(folded, r to k) != null) out += LayoutProblem(LayoutProblem.Kind.DUPLICATE_LETTER, r, k)
                            }
                        }
                        key.shifted?.let { s ->
                            if (!LayoutLimits.allowedText(s) || s.codePointCount(0, s.length) > LayoutLimits.MAX_POPUP_LENGTH) {
                                out += LayoutProblem(LayoutProblem.Kind.SHIFTED, r, k)
                            }
                        }
                    }
                    DraftKind.COMMA, DraftKind.PERIOD -> if (key.main.isNotEmpty() && (!DraftTokens.isOneGrapheme(key.main) || !LayoutLimits.allowedText(key.main))) {
                        out += LayoutProblem(LayoutProblem.Kind.CHARACTER, r, k)
                    }
                    else -> {}
                }
                if (key.popups.size > LayoutLimits.MAX_POPUPS) out += LayoutProblem(LayoutProblem.Kind.POPUP_COUNT, r, k)
                if (key.popups.any { !LayoutLimits.allowedText(it) || it.codePointCount(0, it.length) > LayoutLimits.MAX_POPUP_LENGTH }) {
                    out += LayoutProblem(LayoutProblem.Kind.POPUP, r, k)
                }
            }
        }
        if (total > LayoutLimits.MAX_KEYS) out += LayoutProblem(LayoutProblem.Kind.TOO_MANY_KEYS)
        if (rows.isNotEmpty() && letterCount == 0) out += LayoutProblem(LayoutProblem.Kind.NO_LETTERS)
        val required = ALWAYS.toMutableList()
        if (base != null && base.keys.any { it.type == KeyType.SHIFT }) required += DraftKind.SHIFT
        if (base != null && base.keys.any { it.type == KeyType.LANGUAGE_SWITCH }) required += DraftKind.LANGUAGE
        for (kind in required) if ((counts[kind] ?: 0) == 0) out += LayoutProblem(LayoutProblem.Kind.MISSING_KEY, what = kind)
        for ((kind, n) in counts) if (kind.isSpecial && n > 1) out += LayoutProblem(LayoutProblem.Kind.DUPLICATE_KEY, what = kind)
        return out
    }

    /** True if [main] is typed as a letter (it takes part in words and swipe typing), as `LayoutParser` decides. */
    fun isLetterLike(main: String): Boolean {
        val cp = main.codePointAt(0)
        return Character.isLetter(cp) || DraftTokens.isMark(cp)
    }
}
