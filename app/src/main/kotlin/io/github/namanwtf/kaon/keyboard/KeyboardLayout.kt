package io.github.namanwtf.kaon.keyboard

/** What a key does when it is pressed. */
enum class KeyType {
    /** A letter (or combining mark) of the layout's script; takes part in words and in swipe typing. */
    LETTER,

    /** Any other character: digits, punctuation, symbols, short strings such as ".com". */
    TEXT,
    SHIFT,
    DELETE,
    ENTER,
    SPACE,

    /** Switches between the letters page and the symbols pages; [KeyDef.target] says which. */
    LAYER_SWITCH,

    /** The globe key: next language, long press for the system picker. */
    LANGUAGE_SWITCH,
    COMMA,
    PERIOD,

    /** The microphone key: starts and stops dictation through the Kaon Voice add-on. Added by [LayoutTransforms.withVoiceKey]. */
    MIC,

    /** The emoji key: opens the emoji panel. Added by [LayoutTransforms.withEmojiKey] where the microphone key was. */
    EMOJI,

    /** Empty space inside a row (never drawn, never hit). */
    GAP,
}

/** The pages a keyboard can show. [LETTERS] is the language layout, the others are shared across languages. */
enum class LayerKind(val id: String) {
    LETTERS("letters"),
    SYMBOLS1("symbols1"),
    SYMBOLS2("symbols2"),
    NUMERIC("numeric"),
    PHONE("phone");

    companion object {
        fun fromId(id: String): LayerKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One key. Everything the view needs is precomputed here (including the shifted forms), so drawing and
 * typing never build strings.
 *
 * @property label text drawn on the key when shift is off ("" for icon keys)
 * @property text text typed when shift is off (for LETTER/TEXT/COMMA/PERIOD keys)
 * @property shiftedLabel label drawn while shift is on
 * @property shiftedText text typed while shift is on
 * @property popups characters offered on long press, first one is the default
 * @property shiftedPopups the same list while shift is on
 * @property weight relative width inside its row
 * @property target for [KeyType.LAYER_SWITCH] the page to go to
 * @property hint tiny corner hint (a digit that a long press produces), or null
 */
class KeyDef(
    val type: KeyType,
    val label: String,
    val text: String,
    val shiftedLabel: String,
    val shiftedText: String,
    val popups: List<String>,
    val shiftedPopups: List<String>,
    val weight: Float,
    val target: LayerKind? = null,
    val hint: String? = null,
) {
    /** True when the key produces output that differs between shift off and on. */
    val hasCase: Boolean get() = shiftedText != text

    fun labelFor(shifted: Boolean): String = if (shifted) shiftedLabel else label
    fun textFor(shifted: Boolean): String = if (shifted) shiftedText else text
    fun popupsFor(shifted: Boolean): List<String> = if (shifted) shiftedPopups else popups

    val isTypingKey: Boolean
        get() = type == KeyType.LETTER || type == KeyType.TEXT || type == KeyType.COMMA || type == KeyType.PERIOD

    fun copy(
        type: KeyType = this.type,
        label: String = this.label,
        text: String = this.text,
        shiftedLabel: String = this.shiftedLabel,
        shiftedText: String = this.shiftedText,
        popups: List<String> = this.popups,
        shiftedPopups: List<String> = this.shiftedPopups,
        weight: Float = this.weight,
        target: LayerKind? = this.target,
        hint: String? = this.hint,
    ) = KeyDef(type, label, text, shiftedLabel, shiftedText, popups, shiftedPopups, weight, target, hint)

    override fun toString(): String = "KeyDef($type '$label' w=$weight popups=${popups.size})"

    companion object {
        fun gap(weight: Float) = KeyDef(KeyType.GAP, "", "", "", "", emptyList(), emptyList(), weight)

        fun special(type: KeyType, weight: Float = 1f, target: LayerKind? = null, label: String = "") =
            KeyDef(type, label, "", label, "", emptyList(), emptyList(), weight, target)

        fun text(type: KeyType, text: String, weight: Float = 1f, popups: List<String> = emptyList(), hint: String? = null) =
            KeyDef(type, text, text, text, text, popups, popups, weight, null, hint)
    }
}

class RowDef(val keys: List<KeyDef>) {
    /** Sum of all weights including gaps: the row is stretched so that this fills the full width. */
    val totalWeight: Float = keys.sumOf { it.weight.toDouble() }.toFloat()
}

/**
 * A parsed keyboard page.
 *
 * @property id file name without extension, e.g. "en_qwerty"
 * @property name human readable name, e.g. "English (QWERTY)"
 * @property locale BCP-47-ish tag of the language, e.g. "en-US" ("" for shared pages)
 * @property script "latin", "cyrillic", "greek", "hebrew", "arabic", "devanagari" or "" for shared pages
 * @property kind which page this is
 * @property rtl true for right-to-left scripts
 * @property lettersLabel label of the key that returns to the letters page ("ABC", "АБВ", ...)
 * @property digits the ten digits (starting at 1, ending with 0) used by the number row
 * @property letters the letter keys' lowercase characters in reading order: what swipe typing is built on
 * @property flick a flick layout (the Japanese 12 keys): a typing key with popups types them by the direction the finger flicks
 *   it in, left, up, right and down, and shows them around its label; no swipe typing or gestures start on such a key
 */
class KeyboardLayout(
    val id: String,
    val name: String,
    val locale: String,
    val script: String,
    val kind: LayerKind,
    val rtl: Boolean,
    val lettersLabel: String,
    val digits: String,
    val letters: List<String>,
    val rows: List<RowDef>,
    val flick: Boolean = false,
) {
    /** All real (non-gap) keys in row-major order. The index in this list is the key index used everywhere. */
    val keys: List<KeyDef> = rows.flatMap { r -> r.keys.filter { it.type != KeyType.GAP } }

    /** For each row, the index of its first real key in [keys]. */
    val rowStart: IntArray = IntArray(rows.size).also { starts ->
        var n = 0
        rows.forEachIndexed { i, r ->
            starts[i] = n
            n += r.keys.count { it.type != KeyType.GAP }
        }
    }

    val hasShiftKey: Boolean get() = keys.any { it.type == KeyType.SHIFT }
    val isLetterPage: Boolean get() = kind == LayerKind.LETTERS

    fun withRows(newRows: List<RowDef>, newLetters: List<String> = letters, newId: String = id) =
        KeyboardLayout(newId, name, locale, script, kind, rtl, lettersLabel, digits, newLetters, newRows, flick)

    /** On a [flick] layout, whether [key] is flicked: a typing key with popups (its directions). */
    fun flicks(key: KeyDef): Boolean = flick && key.isTypingKey && key.popups.isNotEmpty()

    /** The row that contains the space bar (the bottom row), or -1. */
    fun bottomRowIndex(): Int = rows.indexOfLast { r -> r.keys.any { it.type == KeyType.SPACE } }

    companion object {
        const val DEFAULT_DIGITS = "1234567890"
    }
}
