package io.github.namanwtf.kaon.prediction.translit

/**
 * Hindi typed in Latin letters, written in Devanagari by rules: the fallback of [Transliterator] for a word the table
 * ([TranslitTable]) does not have (a name, a rare word, an English word to be written in Devanagari). Written for Kaon.
 *
 * The rules follow how people type Hindi in chat, not a scholarly scheme: lower case only (the keyboard capitalises the
 * start of a sentence, so case cannot carry meaning), no retroflex or long-vowel capitals.
 *
 *  - consonants, longest first: `ksh` क्ष, `chh` छ, `cch` च्छ, `kh gh ch jh th dh ph bh sh`, then one letter each; `f z q` are
 *    फ़ ज़ क़, `x` is क्स, `w` and `v` are व, `c` is क;
 *  - two consonants with no vowel between them join with a virama (namste नमस्ते, kya क्या, pakka पक्का);
 *  - vowels, longest first: `aa ai au ee ei ii oo ou uu a e i o u`; after a consonant a vowel sign, the inherent `a` none,
 *    elsewhere the vowel letter (aap आप, gae गए);
 *  - at the end of a word `a` after a consonant is ा (kya क्या, raha रहा) and `i` is ी (bhi भी, ladki लड़की), as chat writes
 *    them; the other spelling (inherent a: pata पत) is the second variant;
 *  - a final `n` after the vowel sign of `ai ei e o oo uu au ou` is the nasal sign (hain हैं, mein में, logon लोगों, hoon हूं);
 *  - a word-final consonant has no virama (kal कल, haal हाल).
 *
 * Anything but the letters a-z gives no Devanagari.
 */
object LatinToDevanagari {
    private const val VIRAMA = "्"
    private const val ANUSVARA = "ं"

    private val CONSONANTS: List<Pair<String, String>> = listOf(
        "ksh" to "क्ष", "chh" to "छ", "cch" to "च्छ",
        "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ", "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ", "sh" to "श",
        "k" to "क", "g" to "ग", "c" to "क", "j" to "ज", "t" to "त", "d" to "द", "n" to "न", "p" to "प", "b" to "ब", "m" to "म",
        "y" to "य", "r" to "र", "l" to "ल", "v" to "व", "w" to "व", "s" to "स", "h" to "ह", "f" to "फ़", "z" to "ज़", "q" to "क़",
        "x" to "क्स",
    )

    /** Latin vowel -> (vowel letter, vowel sign after a consonant), longest first. */
    private val VOWELS: List<Triple<String, String, String>> = listOf(
        Triple("aa", "आ", "ा"), Triple("ai", "ऐ", "ै"), Triple("au", "औ", "ौ"), Triple("ee", "ई", "ी"),
        Triple("ei", "ए", "े"), Triple("ii", "ई", "ी"), Triple("oo", "ऊ", "ू"), Triple("ou", "औ", "ौ"),
        Triple("uu", "ऊ", "ू"), Triple("a", "अ", ""), Triple("e", "ए", "े"), Triple("i", "इ", "ि"),
        Triple("o", "ओ", "ो"), Triple("u", "उ", "ु"),
    )

    /** The vowels after which a word-final n is the nasal sign. */
    private val NASAL_BEFORE_FINAL_N = setOf("ai", "ei", "e", "o", "oo", "uu", "au", "ou")

    private sealed class Unit(val latin: String) {
        class C(latin: String, val deva: String) : Unit(latin)
        class V(latin: String, val letter: String, val sign: String) : Unit(latin)
    }

    private fun units(latin: String): List<Unit>? {
        val out = ArrayList<Unit>(latin.length)
        var i = 0
        while (i < latin.length) {
            val v = VOWELS.firstOrNull { latin.startsWith(it.first, i) }
            if (v != null) {
                out += Unit.V(v.first, v.second, v.third)
                i += v.first.length
                continue
            }
            val c = CONSONANTS.firstOrNull { latin.startsWith(it.first, i) } ?: return null
            out += Unit.C(c.first, c.second)
            i += c.first.length
        }
        return out
    }

    /** True if [word] is something these rules write: letters a-z only (either case), at most [MAX_LENGTH]. */
    fun accepts(word: String): Boolean =
        word.isNotEmpty() && word.length <= MAX_LENGTH && word.all { it in 'a'..'z' || it in 'A'..'Z' }

    /**
     * [latin] in Devanagari: the usual spelling first, then (for a word ending in a consonant and `a`) the one with the inherent
     * vowel at the end. Empty if [latin] is not letters a-z only ([accepts]).
     */
    fun transliterate(latin: String): List<String> {
        if (!accepts(latin)) return emptyList()
        val u = units(latin.lowercase(java.util.Locale.ROOT)) ?: return emptyList()
        val first = write(u, finalLong = true)
        val second = write(u, finalLong = false)
        return if (second == first) listOf(first) else listOf(first, second)
    }

    private fun write(u: List<Unit>, finalLong: Boolean): String {
        val sb = StringBuilder(u.size * 2)
        var pendingConsonant = false
        for ((i, x) in u.withIndex()) {
            val last = i == u.size - 1
            when (x) {
                is Unit.C -> {
                    val prev = u.getOrNull(i - 1)
                    if (last && x.latin == "n" && prev is Unit.V && prev.latin in NASAL_BEFORE_FINAL_N && u.getOrNull(i - 2) is Unit.C) {
                        sb.append(ANUSVARA)
                    } else {
                        if (pendingConsonant) sb.append(VIRAMA)
                        sb.append(x.deva)
                        pendingConsonant = true
                    }
                }
                is Unit.V -> {
                    if (pendingConsonant) {
                        when {
                            last && finalLong && x.latin == "a" -> sb.append('ा')
                            last && x.latin == "i" -> sb.append('ी')
                            else -> sb.append(x.sign)
                        }
                        pendingConsonant = false
                    } else {
                        sb.append(if (last && x.latin == "i" && i > 0) "ई" else x.letter)
                    }
                }
            }
        }
        return sb.toString()
    }

    /** The longest word the rules write (a longer one is not a word). */
    const val MAX_LENGTH = 30
}
