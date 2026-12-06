package io.github.namanwtf.kaon.keyboard.emoji

/**
 * Decides which emoji, if any, to suggest for the word being typed (or the word just finished), and keeps them rare.
 * Nothing here allocates per call: the typed word is folded into a buffer and looked up in [EmojiWordIndex] by binary search.
 *
 * Matching:
 *  - the word, folded (see [TextFold]), is a word of the index: its one or two emoji are offered; "hearts" finds "heart" when
 *    "hearts" itself is not in the index;
 *  - while a word is still being typed, a prefix that the data allows (at least 5 letters, and no common word begins like it:
 *    "birthd" -> birthday, never "compa" -> compass) offers its emoji, but not in the first word of a sentence;
 *  - after a space, only an exact match of the word before it is offered (a word typed by gesture, or one that was not offered
 *    while it was typed).
 *
 * Frequency: words are counted as they appear. A word that got emoji suggestions keeps them while it is typed and just after its
 * space, and the next suggestion comes at least two words later, so never two words in a row; a suggestion after a space needs one
 * more word of distance. Every offer that is not taken pushes the next one a word further away (up to six), and a taken one
 * resets that. All of this is memory only and starts again with every field ([reset]).
 */
class EmojiSuggester(private val index: EmojiWordIndex) {
    /** The suggested emoji, as positions in the emoji list, best first; valid for the first [count] entries after [update]. */
    val picks = IntArray(2)
    var count = 0
        private set

    private val buf = CharArray(TextFold.MAX_WORD)
    private val plural = CharArray(TextFold.MAX_WORD)
    private val last = CharArray(TextFold.MAX_WORD)
    private var lastLen = NO_WORD
    private var lastCompleted = false

    /** The number of the word at the cursor (words are numbered as they appear); the one a suggestion was last shown for; the one a suggestion was taken for. */
    private var seq = 0
    private var offerSeq = -100
    private var takenSeq = -100

    /** Suggestions shown since the last one that was taken. */
    private var ignored = 0

    /**
     * The typing state changed: [word] is being typed ([completed] false) or was just finished by a space ([completed] true), or is
     * empty when there is no word at the cursor; [startsSentence]: no word before it in its sentence. Returns the number of emoji to
     * suggest (also in [count] and [picks]).
     */
    fun update(word: CharSequence, completed: Boolean, startsSentence: Boolean): Int {
        count = 0
        if (word.isEmpty()) {
            lastLen = NO_WORD
            return 0
        }
        val n = TextFold.foldInto(word, buf)
        if (n < 0) {
            // something that is not a plain word ("e-mail", "a/b"): it counts as one word, whatever its length
            if (lastLen != UNFOLDABLE) seq++
            lastLen = UNFOLDABLE
            lastCompleted = completed
            return 0
        }
        if (!sameWordAsLast(n, completed)) seq++
        lastLen = n
        lastCompleted = completed
        System.arraycopy(buf, 0, last, 0, n)
        if (n < 2 || seq == takenSeq) return 0
        // the word that was offered something keeps it while it is typed and after its space; a new word needs distance
        val gap = BASE_GAP + (ignored - 1).coerceIn(0, MAX_EXTRA_GAP) + if (completed) 1 else 0
        val allowNew = seq == offerSeq || seq - offerSeq >= gap
        return match(n, completed, startsSentence, allowNew)
    }

    /**
     * Whether the word of [n] folded characters in [buf] is the word the last call was about: the same one still being typed (it
     * grew or shrank), finished by its space, or reopened by a backspace. A word that merely starts like the one before it, after
     * its space, is a new word.
     */
    private fun sameWordAsLast(n: Int, completed: Boolean): Boolean {
        val m = lastLen
        if (m < 0) return false
        if (lastCompleted && n != m) return false
        val k = minOf(n, m)
        for (i in 0 until k) if (buf[i] != last[i]) return false
        return true
    }

    private fun match(n: Int, completed: Boolean, startsSentence: Boolean, allowNew: Boolean): Int {
        var p = index.find(buf, n)
        if (p < 0 && n >= 4 && buf[n - 1] == 's') {
            System.arraycopy(buf, 0, plural, 0, n - 1)
            p = index.find(plural, n - 1)
        }
        var c = 0
        if (p >= 0) {
            picks[0] = index.firstEmoji(p)
            c = 1
            val s = index.secondEmoji(p)
            if (s >= 0 && s != picks[0]) {
                picks[1] = s
                c = 2
            }
        } else if (!completed && !startsSentence && n >= PREFIX_MIN) {
            val e = uniquePrefix(n)
            if (e >= 0) {
                picks[0] = e
                c = 1
            }
        }
        if (c == 0 || !allowNew) return 0
        if (seq != offerSeq) {
            // a new offer: counted as not taken until it is
            offerSeq = seq
            ignored++
        }
        count = c
        return c
    }

    /** The one emoji all the words that start with the typed prefix lead to, or -1. */
    private fun uniquePrefix(n: Int): Int {
        val start = index.lowerBound(buf, n)
        var emoji = -1
        var k = 0
        while (index.hasPrefix(start + k, buf, n)) {
            if (++k > MAX_PREFIX_WORDS) return -1
            val at = start + k - 1
            val from = index.prefixFrom(at)
            if (from == 0 || from > n) return -1
            val e = index.firstEmoji(at)
            if (emoji == -1) emoji = e else if (e != emoji) return -1
        }
        return emoji
    }

    /** One of the suggested emoji was inserted. */
    fun chosen() {
        ignored = 0
        takenSeq = seq
        count = 0
    }

    /** A new field: nothing is remembered. */
    fun reset() {
        count = 0
        lastLen = NO_WORD
        lastCompleted = false
        seq = 0
        offerSeq = -100
        takenSeq = -100
        ignored = 0
    }

    private companion object {
        const val NO_WORD = -1
        const val UNFOLDABLE = -2
        const val BASE_GAP = 2
        const val MAX_EXTRA_GAP = 4
        const val PREFIX_MIN = 5
        const val MAX_PREFIX_WORDS = 8
    }
}
