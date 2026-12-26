package io.github.namanwtf.kaon.ime.cjk

/**
 * Hangul composition for the Korean 2-set (Dubeolsik) layout (docs/CJK.md, "Korean"). Pure and stateless: everything is read
 * from the text itself, so a word put back by a backspace or reopened later composes and decomposes the same way.
 *
 * The keys type the compatibility jamo (ㄱ U+3131 to ㅣ U+3163); [type] puts a key on the end of the word being typed:
 *  * a consonant after a vowel becomes the syllable's final (가 + ㄴ = 간); a second one may join it into a double final
 *    (ㄱㅅ ㄳ, ㄴㅈ ㄵ, ㄴㅎ ㄶ, ㄹㄱ ㄺ, ㄹㅁ ㄻ, ㄹㅂ ㄼ, ㄹㅅ ㄽ, ㄹㅌ ㄾ, ㄹㅍ ㄿ, ㄹㅎ ㅀ, ㅂㅅ ㅄ); ㄸ ㅃ ㅉ are never finals;
 *  * a vowel after a consonant makes a syllable (ㄱ + ㅏ = 가); after a syllable with a final, the final moves on to start the
 *    next syllable (간 + ㅏ = 가나; a double final splits: 값 + ㅏ = 갑사);
 *  * a vowel may join the one before into a double vowel (ㅗㅏ ㅘ, ㅗㅐ ㅙ, ㅗㅣ ㅚ, ㅜㅓ ㅝ, ㅜㅔ ㅞ, ㅜㅣ ㅟ, ㅡㅣ ㅢ);
 *  * the doubled consonants ㄲ ㄸ ㅃ ㅆ ㅉ come from their own (shifted) keys only: ㄱ then ㄱ is two letters.
 *
 * [backspace] takes back the last key: 값 → 갑 → 가 → ㄱ, 과 → 고 → ㄱ. [keys] is the keys a text was typed with (each compound
 * split), [compose] types keys from the start; for any text made of whole syllables `compose(keys(s)) == s`, which is how the
 * Korean dictionary is stored and searched (by keys, so a word half typed still finds its completions: 갑 finds 가방).
 */
object Hangul {
    private const val BASE = 0xAC00
    private const val LAST = 0xD7A3
    private const val V_COUNT = 21
    private const val T_COUNT = 28

    /** The 19 initial consonants, in Unicode's order, as compatibility jamo. */
    private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

    /** The 21 vowels, in Unicode's order. */
    private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"

    /** The 27 finals, in Unicode's order (index + 1 is the final's number; 0 is none). */
    private const val FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    /** The double vowels and the two keys of each. */
    private val VOWEL_PAIRS = mapOf("ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ')

    /** The double finals and the two keys of each. */
    private val FINAL_PAIRS = mapOf(
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ', "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ',
        "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ',
    )
    private val SPLIT: Map<Char, String> = (VOWEL_PAIRS + FINAL_PAIRS).entries.associate { (k, v) -> v to k }

    /** True for a compatibility jamo a key of the layout types (a consonant or a vowel), compounds included. */
    fun isJamo(c: Char): Boolean = c in 'ㄱ'..'ㅣ'

    fun isVowel(c: Char): Boolean = c in 'ㅏ'..'ㅣ'

    fun isConsonant(c: Char): Boolean = c in 'ㄱ'..'ㅎ'

    fun isSyllable(c: Char): Boolean = c.code in BASE..LAST

    /** True if [s] has a letter and every letter is Hangul (syllables or jamo): a word the Korean layout writes. */
    fun isHangulWord(s: CharSequence): Boolean {
        var any = false
        for (c in s) {
            if (isSyllable(c) || isJamo(c)) any = true else if (Character.isLetter(c)) return false
        }
        return any
    }

    private fun syllable(l: Int, v: Int, t: Int): Char = (BASE + (l * V_COUNT + v) * T_COUNT + t).toChar()

    /** [text] with the key [key] typed at its end (anything but a jamo is appended as it is). */
    fun type(text: CharSequence, key: String): String {
        if (key.length != 1 || !isJamo(key[0]) || text.isEmpty()) return text.toString() + key
        val k = key[0]
        val head = text.subSequence(0, text.length - 1).toString()
        val last = text[text.length - 1]
        val joined = join(last, k) ?: return text.toString() + key
        return head + joined
    }

    /** What [last] and the key [k] become together (one or two characters), or null when [k] simply follows it. */
    private fun join(last: Char, k: Char): String? {
        if (isSyllable(last)) {
            val i = last.code - BASE
            val l = i / (V_COUNT * T_COUNT)
            val v = (i / T_COUNT) % V_COUNT
            val t = i % T_COUNT
            if (isConsonant(k)) {
                if (t == 0) {
                    val f = FINALS.indexOf(k)
                    return if (f >= 0) syllable(l, v, f + 1).toString() else null
                }
                val pair = FINAL_PAIRS["${FINALS[t - 1]}$k"] ?: return null
                return syllable(l, v, FINALS.indexOf(pair) + 1).toString()
            }
            // a vowel
            if (t == 0) {
                val pair = VOWEL_PAIRS["${VOWELS[v]}$k"] ?: return null
                return syllable(l, VOWELS.indexOf(pair), 0).toString()
            }
            // the final moves on to start the next syllable; a double final leaves its first part
            val fin = FINALS[t - 1]
            val split = SPLIT[fin]
            val stays = if (split != null) FINALS.indexOf(split[0]) + 1 else 0
            val moves = split?.get(1) ?: fin
            return syllable(l, v, stays).toString() + syllable(INITIALS.indexOf(moves), VOWELS.indexOf(k), 0)
        }
        if (isConsonant(last) && isVowel(k)) {
            val l = INITIALS.indexOf(last)
            return if (l >= 0) syllable(l, VOWELS.indexOf(k), 0).toString() else null
        }
        if (isVowel(last) && isVowel(k)) return VOWEL_PAIRS["$last$k"]?.toString()
        return null
    }

    /** [text] with its last key taken back: a syllable loses its last part, a double jamo its second key, anything else goes. */
    fun backspace(text: CharSequence): String {
        if (text.isEmpty()) return ""
        val head = text.subSequence(0, text.length - 1).toString()
        val last = text[text.length - 1]
        if (Character.isLowSurrogate(last) && text.length >= 2 && Character.isHighSurrogate(text[text.length - 2])) {
            return text.subSequence(0, text.length - 2).toString()
        }
        if (isSyllable(last)) {
            val i = last.code - BASE
            val l = i / (V_COUNT * T_COUNT)
            val v = (i / T_COUNT) % V_COUNT
            val t = i % T_COUNT
            if (t > 0) {
                val split = SPLIT[FINALS[t - 1]]
                return head + syllable(l, v, if (split != null) FINALS.indexOf(split[0]) + 1 else 0)
            }
            val split = SPLIT[VOWELS[v]]
            return head + if (split != null) syllable(l, VOWELS.indexOf(split[0]), 0) else INITIALS[l]
        }
        val split = SPLIT[last]
        return if (split != null) head + split[0] else head
    }

    /** The keys [text] is typed with: each syllable as its consonants and vowels, each double jamo as its two keys. */
    fun keys(text: CharSequence): String {
        val out = StringBuilder(text.length * 3)
        for (c in text) {
            if (isSyllable(c)) {
                val i = c.code - BASE
                val l = i / (V_COUNT * T_COUNT)
                val v = (i / T_COUNT) % V_COUNT
                val t = i % T_COUNT
                out.append(INITIALS[l])
                appendKeys(out, VOWELS[v])
                if (t > 0) appendKeys(out, FINALS[t - 1])
            } else {
                appendKeys(out, c)
            }
        }
        return out.toString()
    }

    private fun appendKeys(out: StringBuilder, c: Char) {
        val s = SPLIT[c]
        if (s != null) out.append(s) else out.append(c)
    }

    /** [keys] typed one after the other from nothing: the text they make. */
    fun compose(keys: CharSequence): String {
        var s = ""
        for (c in keys) s = type(s, c.toString())
        return s
    }

    /** True if [text] holds a syllable or jamo the keys can still change (its last character): Hangul being composed. */
    fun composes(text: CharSequence): Boolean = text.isNotEmpty() && text[text.length - 1].let { isSyllable(it) || isJamo(it) }
}
