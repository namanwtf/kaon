package io.github.namanwtf.kaon.voicecleanup

import java.io.BufferedReader
import java.io.InputStream
import java.text.Normalizer

/**
 * Writes the Devanagari in a transcript in Latin letters, the way Hinglish is typed in chat ("कल मिलते हैं" -> "Kal milte
 * hain"), and leaves everything else as it is (Latin words, digits, punctuation, emoji).
 *
 * A Devanagari word is spelled
 *  1. as the keyboard's Hinglish dictionary spells it, from [words]: the Hindi words whose dictionary spelling is not the
 *     rules' own (the table `assets/voice/hi-latn-voice.tsv`, written by `tools/voice/build_hinglish_voice.py`): "meeting"
 *     for मीटिंग, "accha" for अच्छा, "phone" for फ़ोन. English words that Hindi speech recognition writes in Devanagari come
 *     back in English this way;
 *  2. otherwise by the dictionary's own rules ([DevanagariRules]), which give the rest of the dictionary's spellings;
 *  3. a word the rules cannot read (a sign they do not cover) is left in Devanagari.
 *
 * The danda (।, ॥) becomes a full stop on the word before it (with a space after it when a word follows), Devanagari
 * digits become 0-9, a Devanagari word glued to a Latin word or a number is set apart by a space, and a romanised word that starts a
 * sentence gets a capital, as the clean-up gives every other dictation. Other scripts are left as they are: Urdu (Perso-
 * Arabic) letters, which the model writes for Hindi speech when asked for "hi", are not read. No I/O and no state: one instance can be shared by any thread.
 */
class HinglishRomaniser(private val words: Map<String, String> = emptyMap()) {

    /** [text] with every Devanagari word in Latin letters; [text] itself when it has no Devanagari. */
    fun romanise(text: String): String {
        if (text.none { isDevanagari(it) }) return text
        val sb = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                // a joiner in front of a word belongs to nothing (one inside an emoji sequence is kept)
                (c == ZWJ || c == ZWNJ) && i + 1 < text.length && isWordChar(text[i + 1]) -> {}
                isWordChar(c) -> {
                    var j = i
                    while (j < text.length && (isWordChar(text[j]) || text[j] == ZWJ || text[j] == ZWNJ)) j++
                    val latin = word(text.substring(i, j))
                    // a Devanagari word glued to a Latin word or a number ("meetingमें", "5बजे") is two words
                    if (sb.isNotEmpty() && (sb[sb.length - 1].isLatinLetter() || sb[sb.length - 1] in '0'..'9') &&
                        latin.firstOrNull()?.isLatinLetter() == true
                    ) sb.append(' ')
                    sb.append(if (startsSentence(sb) && latin.isNotEmpty() && latin[0].isLowerCase()) latin.replaceFirstChar { it.uppercaseChar() } else latin)
                    if (j < text.length && text[j].isLatinLetter() && latin.lastOrNull()?.isLatinLetter() == true) sb.append(' ')
                    i = j
                    continue
                }
                c == DANDA || c == DOUBLE_DANDA -> {
                    // a full stop sits on its word ("है ।" -> "hai."), is not added after one ("है?।" -> "hai?"), and a word
                    // (or an opening quote) right after it gets its space
                    while (sb.isNotEmpty() && (sb[sb.length - 1] == ' ' || sb[sb.length - 1] == '\u00A0')) sb.setLength(sb.length - 1)
                    if (sb.isEmpty() || sb[sb.length - 1] !in ".?!") sb.append('.')
                    if (startsWord(text, i + 1) || (i + 1 < text.length && text[i + 1] in QUOTES && startsWord(text, i + 2))) sb.append(' ')
                }
                c in '\u0966'..'\u096F' -> sb.append('0' + (c - '\u0966'))
                c == ABBREVIATION -> sb.append('.')
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** One Devanagari word in Latin letters (lower case), or the word itself when the rules cannot read it. */
    fun word(deva: String): String {
        val w = Normalizer.normalize(deva.filter { it != ZWJ && it != ZWNJ && !isExtraMark(it) }.map { SAME_AS[it] ?: it }.joinToString(""), Normalizer.Form.NFC)
        if (w.isEmpty()) return ""
        words[w]?.let { return it }
        DevanagariRules.best(w)?.let { return it }
        val plain = w.filter { it !in IGNORABLE }
        if (plain != w && plain.isNotEmpty()) DevanagariRules.best(plain)?.let { return it }
        return deva
    }

    private fun startsWord(text: String, at: Int): Boolean =
        at < text.length && (isWordChar(text[at]) || text[at].isLetterOrDigit())

    private fun startsSentence(sb: StringBuilder): Boolean {
        var k = sb.length - 1
        while (k >= 0 && (sb[k].isWhitespace() || sb[k] in OPENING)) k--
        return k < 0 || sb[k] == '.' || sb[k] == '!' || sb[k] == '?'
    }

    companion object {
        private const val ZWJ = '\u200D'
        private const val ZWNJ = '\u200C'
        private const val DANDA = '\u0964'
        private const val DOUBLE_DANDA = '\u0965'
        private const val ABBREVIATION = '\u0970'
        private const val OPENING = "\"'“‘(["
        private const val QUOTES = "\"'“”‘’«»"

        /** Signs that change nothing in chat spelling: the Vedic accents, the avagraha and the om-like ligature marks. */
        private val IGNORABLE = setOf('\u0951', '\u0952', '\u0953', '\u0954', '\u093D', '\u0971')

        /**
         * Letters that the rules spell as another: the Marathi candra A (ॲ, the "a" of English "app") as अ, and the inverted
         * candrabindu (ऀ) as the candrabindu.
         */
        private val SAME_AS = mapOf('\u0972' to '\u0905', '\u0900' to '\u0901')

        /** Vedic signs (U+1CD0-1CFF) and Devanagari Extended (U+A8E0-A8FF): part of a word, dropped from its spelling. */
        private fun isExtraMark(c: Char): Boolean = c in '\u1CD0'..'\u1CFF' || c in '\uA8E0'..'\uA8FF'

        /**
         * A character of a Devanagari word: the block without its punctuation (danda), digits and abbreviation sign, and the
         * Vedic and extended signs ([isExtraMark]).
         */
        fun isWordChar(c: Char): Boolean =
            (c in '\u0900'..'\u097F' && c != DANDA && c != DOUBLE_DANDA && c !in '\u0966'..'\u096F' && c != ABBREVIATION) || isExtraMark(c)

        private fun isDevanagari(c: Char): Boolean = c in '\u0900'..'\u097F' || isExtraMark(c)

        private fun Char.isLatinLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

        /**
         * Reads the word table: one `devanagari<TAB>latin` pair per line; lines starting with `#` and blank lines are skipped,
         * and so is a line that is not a pair of a Devanagari word and a lower-case Latin spelling (a damaged file costs
         * those words their dictionary spelling, nothing else).
         */
        fun readTable(input: InputStream): Map<String, String> {
            val out = HashMap<String, String>(8192)
            BufferedReader(input.reader(Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == '#') continue
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || tab == line.length - 1) continue
                    val deva = Normalizer.normalize(line.substring(0, tab), Normalizer.Form.NFC)
                    val latin = line.substring(tab + 1).trim()
                    if (!deva.all { isWordChar(it) } || !latin.all { it in 'a'..'z' }) continue
                    out[deva] = latin
                }
            }
            return out
        }
    }
}
