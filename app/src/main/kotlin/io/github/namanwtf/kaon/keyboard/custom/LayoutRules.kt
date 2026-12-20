package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import java.text.Normalizer
import java.util.Locale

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

    /** Combining marks after the first character of a key's own character (a letter with up to this many accents). */
    const val MAX_MARKS = 4

    /** The row of the space bar is at least this wide: split mode gives each half a piece of the bar. */
    const val MIN_SPACE_ROW = 2f

    /**
     * Whether [cp] may be on a key: letters, marks, digits, punctuation and symbols, and the two joiners the Indian scripts
     * use. Never control or format characters (other than the joiners), white space, surrogates, private-use or unassigned
     * code points, nor the characters that draw nothing although they are letters or marks (fillers, blanks, selectors).
     */
    fun allowedCodePoint(cp: Int): Boolean {
        if (cp == 0x200C || cp == 0x200D) return true
        if (invisible(cp)) return false
        return when (Character.getType(cp)) {
            Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.SURROGATE.toInt(), Character.PRIVATE_USE.toInt(),
            Character.UNASSIGNED.toInt(), Character.SPACE_SEPARATOR.toInt(), Character.LINE_SEPARATOR.toInt(),
            Character.PARAGRAPH_SEPARATOR.toInt() -> false
            else -> true
        }
    }

    /**
     * Characters that show nothing: the combining grapheme joiner, the Hangul fillers, the Khmer inherent vowels, the
     * Mongolian and the other variation selectors, and the blank Braille pattern.
     */
    private fun invisible(cp: Int): Boolean =
        cp == 0x034F || cp == 0x115F || cp == 0x1160 || cp == 0x17B4 || cp == 0x17B5 || cp in 0x180B..0x180F || cp == 0x2800 ||
            cp == 0x3164 || cp == 0xFFA0 || cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF

    fun allowedText(s: String): Boolean = s.isNotEmpty() && s.codePoints().allMatch { allowedCodePoint(it) }

    /** What a key may type as its own character: one character with at most [MAX_MARKS] combining marks after it. */
    fun keyText(s: String): Boolean =
        allowedText(s) && DraftTokens.isOneGrapheme(s) && s.codePointCount(0, s.length) <= 1 + MAX_MARKS

    /** A long-press entry or a shifted form: at most [MAX_POPUP_LENGTH] code points. */
    fun shortText(s: String): Boolean = allowedText(s) && s.codePointCount(0, s.length) <= MAX_POPUP_LENGTH
}

/**
 * Something that keeps a draft from being saved. [row] and [key] point at it (-1: the whole layout or row); [what] is the
 * special key a [Kind.SPECIAL] problem is about.
 */
data class LayoutProblem(val kind: Kind, val row: Int = -1, val key: Int = -1, val what: DraftKind? = null) {
    enum class Kind {
        /** The name is empty, too long or has a character that cannot be shown. */
        NAME,

        /** Not made from a built-in layout, no rows or too many, too many keys, or no letter. */
        LAYOUT,

        /** A row that is empty, has too many keys, is too wide, or (the space bar's) too narrow. */
        ROW,

        /** A key with no character or one that cannot be used, a bad shifted or long-press character, or a bad width. */
        KEY,

        /** A key types a letter another key types already (any case, either way of writing an accent). */
        DUPLICATE,

        /** A key every layout has is missing or there twice ([what]). */
        SPECIAL,
    }
}

/** The checks a custom layout passes before it is saved or used. Pure. */
object LayoutRules {
    /** The keys every custom layout keeps: without them the keyboard could not type a space, delete, send or reach the symbols. */
    private val ALWAYS = listOf(DraftKind.SPACE, DraftKind.DELETE, DraftKind.ENTER, DraftKind.SYMBOLS)

    /**
     * Every problem of [draft], made from the built-in layout [base] (null: not a built-in language layout), each once. An
     * empty list means it can be saved. The checks are cheap: run on every edit.
     */
    fun validate(draft: LayoutDraft, base: KeyboardLayout?): List<LayoutProblem> {
        val out = LinkedHashSet<LayoutProblem>()
        val layout = LayoutProblem(LayoutProblem.Kind.LAYOUT)
        if (base == null || !base.isLetterPage || CustomLayoutIds.isCustom(draft.base) || base.id != draft.base) out += layout
        val name = draft.name.trim()
        if (name.isEmpty() || name.codePointCount(0, name.length) > LayoutLimits.MAX_NAME_LENGTH ||
            name.codePoints().anyMatch { it != ' '.code && !LayoutLimits.allowedCodePoint(it) }
        ) {
            out += LayoutProblem(LayoutProblem.Kind.NAME)
        }
        val rows = draft.rows
        if (rows.isEmpty() || rows.size > LayoutLimits.MAX_ROWS) out += layout
        var total = 0
        val letters = HashSet<String>()
        val counts = HashMap<DraftKind, Int>()
        for ((r, row) in rows.withIndex()) {
            val real = row.count { it.kind != DraftKind.GAP }
            total += real
            val width = row.sumOf { it.effectiveWidth.toDouble() }
            if (real == 0 || real > LayoutLimits.MAX_KEYS_PER_ROW || width > LayoutLimits.MAX_ROW_WIDTH + 1e-4 ||
                (row.any { it.kind == DraftKind.SPACE } && width < LayoutLimits.MIN_SPACE_ROW - 1e-4)
            ) {
                out += LayoutProblem(LayoutProblem.Kind.ROW, r)
            }
            for ((k, key) in row.withIndex()) {
                counts[key.kind] = (counts[key.kind] ?: 0) + 1
                val (min, max) = widthRange(key.kind)
                val w = key.effectiveWidth
                var bad = !(w >= min - 1e-4f && w <= max + 1e-4f)
                when (key.kind) {
                    DraftKind.CHARACTER -> {
                        if (!LayoutLimits.keyText(key.main)) {
                            bad = true
                        } else if (isLetterLike(key.main)) {
                            // é typed as one character or as e and an accent is the same letter
                            val folded = Normalizer.normalize(key.main, Normalizer.Form.NFC).lowercase(Locale.ROOT)
                            if (!letters.add(folded)) out += LayoutProblem(LayoutProblem.Kind.DUPLICATE, r, k)
                        }
                        if (key.shifted != null && !LayoutLimits.shortText(key.shifted)) bad = true
                    }
                    DraftKind.COMMA, DraftKind.PERIOD -> if (key.main.isNotEmpty() && !LayoutLimits.keyText(key.main)) bad = true
                    else -> {}
                }
                if (key.popups.size > LayoutLimits.MAX_POPUPS || !key.popups.all { LayoutLimits.shortText(it) }) bad = true
                if (bad) out += LayoutProblem(LayoutProblem.Kind.KEY, r, k)
            }
        }
        if (total > LayoutLimits.MAX_KEYS || (rows.isNotEmpty() && letters.isEmpty())) out += layout
        val required = ALWAYS.toMutableList()
        if (base != null && base.keys.any { it.type == KeyType.SHIFT }) required += DraftKind.SHIFT
        if (base != null && base.keys.any { it.type == KeyType.LANGUAGE_SWITCH }) required += DraftKind.LANGUAGE
        for (kind in required) if ((counts[kind] ?: 0) == 0) out += LayoutProblem(LayoutProblem.Kind.SPECIAL, what = kind)
        for ((kind, n) in counts) if (kind.isSpecial && n > 1) out += LayoutProblem(LayoutProblem.Kind.SPECIAL, what = kind)
        return out.toList()
    }

    /** The narrowest and widest a key of [kind] can be. */
    fun widthRange(kind: DraftKind): Pair<Float, Float> = when (kind) {
        DraftKind.CHARACTER -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_CHARACTER_WIDTH
        DraftKind.GAP -> LayoutLimits.MIN_GAP to LayoutLimits.MAX_GAP
        else -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_SPECIAL_WIDTH
    }

    /** True if [main] is typed as a letter (it takes part in words and swipe typing), as `LayoutParser` decides. */
    fun isLetterLike(main: String): Boolean {
        val cp = main.codePointAt(0)
        return Character.isLetter(cp) || DraftTokens.isMark(cp)
    }
}
