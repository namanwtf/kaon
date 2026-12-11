package io.github.namanwtf.kaon.spell

/**
 * A piece of a text being spell checked: the characters from [start] to [end] (exclusive) of the text, and whether it is a word
 * to check at all ([checked]). A piece that is not checked is still reported, as neither a typo nor a known word, so that an
 * app drops an old red underline on it (a word that has become part of a link, say).
 */
class SpellToken(val start: Int, val end: Int, val text: String, val checked: Boolean) {
    override fun toString(): String = "SpellToken($start..$end '$text'${if (checked) "" else " skipped"})"
}

/**
 * Splits a text into the words the spell checker looks at, with their places in the text. Pure Kotlin: no Android, no
 * dictionary.
 *
 * Words are runs of letters (and the marks of scripts that write vowels as marks, Devanagari for one), with an apostrophe,
 * a Catalan middle dot or a zero width (non-)joiner allowed between two letters ("don't", "l'homme", "col·lega"). A hyphen
 * separates words ("well-known" is two). Never checked, so never underlined:
 *
 *  - anything that looks like an address or code, taken whole up to the next space: links ("https://...", "www.x", "x.com"),
 *    email addresses, @mentions and #tags, paths and anything with `/ \ _ = < > { } [ ] | ~ ^ * + $ % &` or a dot between two
 *    letters or digits ("e.g", "3.14");
 *  - words with a digit ("2nd", "mp3") and numbers;
 *  - words of one letter, and words longer than [MAX_WORD] characters;
 *  - acronyms and other words in capitals ("NASA", "OK"), and words with a capital after a small letter ("iPhone", "McDonald",
 *    "JavaScript"): names and brands the dictionaries do not hold.
 */
object SpellText {
    /** The longest word that is checked; anything longer is not a word anyone types by hand. */
    const val MAX_WORD = 48

    /** The pieces of [text] in order, at most [max] of them (the rest of the text is then not looked at). */
    fun tokens(text: CharSequence, max: Int = Int.MAX_VALUE): List<SpellToken> {
        val out = ArrayList<SpellToken>()
        val n = text.length
        var i = 0
        while (i < n && out.size < max) {
            if (text[i].isWhitespace()) {
                i++
                continue
            }
            var j = i
            while (j < n && !text[j].isWhitespace()) j++
            chunk(text, i, j, out, max)
            i = j
        }
        return out
    }

    /** The pieces of the text between two spaces, [from] to [to]. */
    private fun chunk(text: CharSequence, from: Int, to: Int, out: MutableList<SpellToken>, max: Int) {
        // the chunk without the punctuation around it: "(see" and "end." and "\"quoted\"," hold one word each
        var a = from
        var b = to
        while (a < b && isOuterPunctuation(text[a])) a++
        while (b > a && isOuterPunctuation(text[b - 1])) b--
        if (a >= b) return
        if (looksLikeAddress(text, a, b)) {
            out += SpellToken(a, b, text.substring(a, b), checked = false)
            return
        }
        var k = a
        while (k < b && out.size < max) {
            if (!isWordChar(text[k])) {
                k++
                continue
            }
            val start = k
            k++
            while (k < b) {
                val c = text[k]
                if (isWordChar(c)) {
                    k++
                } else if (isJoiner(c) && k + 1 < b && isWordChar(text[k + 1]) && isWordChar(text[k - 1])) {
                    k += 2
                } else {
                    break
                }
            }
            val word = text.substring(start, k)
            out += SpellToken(start, k, word, checked = isCheckable(word))
        }
    }

    /** True if [word] (a run of word characters, see [tokens]) is checked; see the class comment for what is not. */
    fun isCheckable(word: String): Boolean {
        if (word.length > MAX_WORD) return false
        if (word.codePointCount(0, word.length) < 2) return false
        var letters = 0
        var upper = 0
        var cased = 0
        var previousLower = false
        for (c in word) {
            if (c.isDigit()) return false
            if (c.isLetter()) {
                letters++
                if (c.isUpperCase() || c.isTitleCase()) {
                    upper++
                    cased++
                    if (previousLower) return false // a capital after a small letter: iPhone, McDonald
                    previousLower = false
                } else if (c.isLowerCase()) {
                    cased++
                    previousLower = true
                } else {
                    previousLower = false
                }
            } else {
                previousLower = false // an apostrophe: "O'Brien" is not "iPhone"
            }
        }
        if (letters < 2) return false
        if (cased > 0 && upper == cased) return false // NASA, OK, USB
        return true
    }

    private fun looksLikeAddress(text: CharSequence, a: Int, b: Int): Boolean {
        for (k in a until b) {
            val c = text[k]
            if (c in ADDRESS_CHARS) return true
            if (c == '.' && k > a && k + 1 < b && text[k - 1].isLetterOrDigit() && text[k + 1].isLetterOrDigit()) return true
        }
        return false
    }

    /** A letter, a digit (so that "mp3" is one piece, and skipped), or a mark that belongs to the letter before it. */
    private fun isWordChar(c: Char): Boolean {
        if (c.isLetterOrDigit()) return true
        return when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }

    /** Allowed between two word characters only: apostrophes, the Catalan middle dot, zero width joiners. */
    private fun isJoiner(c: Char): Boolean = c == '\'' || c == '’' || c == '·' || c == '‌' || c == '‍'

    private fun isOuterPunctuation(c: Char): Boolean = c in OUTER_PUNCTUATION

    private const val ADDRESS_CHARS = "@#/\\_=<>{}[]|~^*+$%&"
    private const val OUTER_PUNCTUATION = "()\"'‘’“”«»‹›,.;:!?…¿¡-–—،؟।॥"
}
