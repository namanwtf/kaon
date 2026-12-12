package io.github.namanwtf.kaon.prediction.translit

/**
 * An Indian language typed in Latin letters, written in its own script by rules: the fallback of [Transliterator] for a word
 * the table ([TranslitTable]) does not have, on the "Latin letters" layouts of the languages after Hindi (Hindi's rules are
 * [LatinToDevanagari], unchanged). The rules are data, one small file per language (`assets/translit/<lang>.rules`, read by
 * [parse]); the way they are applied is [LatinToDevanagari]'s:
 *
 *  - consonants and vowels by longest match (vowels first), a virama between two consonants with no vowel between them;
 *  - after a consonant a vowel is its sign, the inherent `a` none; elsewhere the vowel letter;
 *  - at the end of a word an `a` after a consonant is [Scheme.finalA] in the first spelling (the inherent vowel in the second)
 *    and an `i` is [Scheme.finalI]; a final `n` after one of [Scheme.nasalAfter] is the nasal sign [Scheme.nasal];
 *  - a word-final consonant has no virama, unless the script writes one there ([Scheme.finalVirama], Tamil and Malayalam).
 *
 * Rules file format (UTF-8; `#` starts a comment line; fields separated by spaces):
 * ```
 * virama ்                     the sign that joins two consonants
 * nasal ं                      the nasal sign of a final n (optional)
 * nasal-after ai e o oo        the Latin vowels after which a final n is the nasal sign (optional)
 * nasal-m yes                  a final m after a consonant and a vowel is the nasal sign (Telugu మనం for "manam")
 * final-a ा                    the sign of a word-final a after a consonant in the first spelling (- for none)
 * final-i ी                    the sign of a word-final i after a consonant (- for the vowel's own sign)
 * final-i-letter ई             the letter of a word-final i after a vowel (optional)
 * final-virama yes             a word-final consonant keeps the virama (Tamil: கல் for "kal")
 * c kh ख                       a consonant: Latin, then the script
 * c^ n ந                       a consonant only at the start of a word (Tamil n: ந at the start, ன elsewhere)
 * c+ y য                       a consonant only right after a consonant (Bengali y: the য-phala ্য of ক্যা)
 * v aa आ ा                     a vowel: Latin, letter, sign after a consonant (- for none: the inherent vowel)
 * ```
 * Anything but the letters a-z gives nothing. Written for Kaon.
 */
class IndicRules private constructor(private val scheme: Scheme) {

    /** The data of a rules file. */
    class Scheme(
        val virama: String,
        val nasal: String?,
        val nasalAfter: Set<String>,
        val nasalM: Boolean,
        val finalA: String,
        val finalI: String?,
        val finalILetter: String?,
        val finalVirama: Boolean,
        /** (Latin, script, where: [ANYWHERE], [AT_START] of a word or [AFTER_CONSONANT]), longest Latin first. */
        val consonants: List<Triple<String, String, Int>>,
        /** (Latin, letter, sign), longest Latin first. */
        val vowels: List<Triple<String, String, String>>,
    )

    private sealed class Unit(val latin: String) {
        class C(latin: String, val script: String) : Unit(latin)
        class V(latin: String, val letter: String, val sign: String) : Unit(latin)
    }

    private fun units(latin: String): List<Unit>? {
        val out = ArrayList<Unit>(latin.length)
        var i = 0
        while (i < latin.length) {
            val v = scheme.vowels.firstOrNull { latin.startsWith(it.first, i) }
            if (v != null) {
                out += Unit.V(v.first, v.second, v.third)
                i += v.first.length
                continue
            }
            val afterConsonant = out.lastOrNull() is Unit.C
            val c = scheme.consonants.firstOrNull { (l, _, where) ->
                (where == ANYWHERE || (where == AT_START && i == 0) || (where == AFTER_CONSONANT && afterConsonant)) && latin.startsWith(l, i)
            } ?: return null
            out += Unit.C(c.first, c.second)
            i += c.first.length
        }
        return out
    }

    /**
     * [latin] in the script: the usual spelling first, then (for a word ending in a consonant and `a`, where the two differ) the
     * one with the inherent vowel at the end. Empty if [latin] is not letters a-z only ([LatinToDevanagari.accepts]).
     */
    fun transliterate(latin: String): List<String> {
        if (!LatinToDevanagari.accepts(latin)) return emptyList()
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
                    val nasalHere = (x.latin == "n" && prev is Unit.V && prev.latin in scheme.nasalAfter) ||
                        (x.latin == "m" && scheme.nasalM && prev is Unit.V)
                    if (last && scheme.nasal != null && nasalHere && u.getOrNull(i - 2) is Unit.C) {
                        sb.append(scheme.nasal)
                        pendingConsonant = false
                    } else {
                        if (pendingConsonant) sb.append(scheme.virama)
                        sb.append(x.script)
                        pendingConsonant = true
                    }
                }
                is Unit.V -> {
                    if (pendingConsonant) {
                        when {
                            last && finalLong && x.latin == "a" -> sb.append(scheme.finalA)
                            last && x.latin == "i" && scheme.finalI != null -> sb.append(scheme.finalI)
                            else -> sb.append(x.sign)
                        }
                        pendingConsonant = false
                    } else {
                        sb.append(if (last && x.latin == "i" && i > 0 && scheme.finalILetter != null) scheme.finalILetter else x.letter)
                    }
                }
            }
        }
        if (pendingConsonant && scheme.finalVirama) sb.append(scheme.virama)
        return sb.toString()
    }

    companion object {
        /** The rules of a rules file's text; throws [IllegalArgumentException] if it is damaged (a line it cannot read). */
        fun parse(text: String): IndicRules {
            var virama: String? = null
            var nasal: String? = null
            var nasalAfter = emptySet<String>()
            var nasalM = false
            var finalA = ""
            var finalI: String? = null
            var finalILetter: String? = null
            var finalVirama = false
            val consonants = ArrayList<Triple<String, String, Int>>()
            val vowels = ArrayList<Triple<String, String, String>>()
            for ((n, raw) in text.lines().withIndex()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val f = line.split(Regex("\\s+"))
                fun need(k: Int) = require(f.size == k) { "line ${n + 1}: $line" }
                fun sign(s: String) = if (s == "-") "" else s
                when (f[0]) {
                    "virama" -> { need(2); virama = f[1] }
                    "nasal" -> { need(2); nasal = f[1] }
                    "nasal-after" -> nasalAfter = f.drop(1).toSet()
                    "nasal-m" -> { need(2); nasalM = f[1] == "yes" }
                    "final-a" -> { need(2); finalA = sign(f[1]) }
                    "final-i" -> { need(2); finalI = if (f[1] == "-") null else f[1] }
                    "final-i-letter" -> { need(2); finalILetter = f[1] }
                    "final-virama" -> { need(2); finalVirama = f[1] == "yes" }
                    "c", "c^", "c+" -> {
                        need(3)
                        require(f[1].all { it in 'a'..'z' }) { "line ${n + 1}: $line" }
                        consonants += Triple(f[1], f[2], when (f[0]) { "c^" -> AT_START; "c+" -> AFTER_CONSONANT; else -> ANYWHERE })
                    }
                    "v" -> {
                        need(4)
                        require(f[1].all { it in 'a'..'z' }) { "line ${n + 1}: $line" }
                        vowels += Triple(f[1], f[2], sign(f[3]))
                    }
                    else -> throw IllegalArgumentException("line ${n + 1}: $line")
                }
            }
            val v = requireNotNull(virama) { "no virama" }
            require(consonants.isNotEmpty() && vowels.isNotEmpty()) { "no letters" }
            // longest first; of the same length the file's order (a start-of-word consonant before the plain one)
            val c = consonants.withIndex().sortedWith(compareByDescending<IndexedValue<Triple<String, String, Int>>> { it.value.first.length }.thenBy { it.index }).map { it.value }
            val w = vowels.withIndex().sortedWith(compareByDescending<IndexedValue<Triple<String, String, String>>> { it.value.first.length }.thenBy { it.index }).map { it.value }
            return IndicRules(Scheme(v, nasal, nasalAfter, nasalM, finalA, finalI, finalILetter, finalVirama, c, w))
        }

        const val ANYWHERE = 0
        const val AT_START = 1
        const val AFTER_CONSONANT = 2
    }
}
