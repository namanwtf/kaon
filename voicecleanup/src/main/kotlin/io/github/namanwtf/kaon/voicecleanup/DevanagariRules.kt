package io.github.namanwtf.kaon.voicecleanup

import java.text.Normalizer

/**
 * A Devanagari word in Latin letters, the way Hindi is typed in chat: the rules of `tools/dicts/hinglish_rules.py` (the ones
 * that spell the Hinglish dictionary), ported line for line, and only their most probable spelling.
 *
 *  - the inherent vowel is dropped where Hindi speakers drop it: kamal, karna, ladki, samajhna, but kampani;
 *  - a long vowel is written double in the middle of a word and single at its end: baat, kaam, but kya, tha, pata, bhi;
 *  - nasal endings are written with n: hain, mein, nahi, kahan, logon;
 *  - the independent vowels after a vowel get a glide: liye, gaye.
 *
 * A unit test holds the port to the Python rules on thousands of words (`rules_top1.tsv`, written by
 * `tools/voice/build_hinglish_voice.py`). [best] returns null for a word with a character the rules do not cover.
 */
internal object DevanagariRules {
    private const val VIRAMA = '\u094D'
    private const val NUKTA = '\u093C'
    private const val ANUSVARA = '\u0902'
    private const val CANDRABINDU = '\u0901'
    private const val VISARGA = '\u0903'

    private val CONS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh",
        'ञ' to "n", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d",
        'ध' to "dh", 'न' to "n", 'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r",
        'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l",
    )
    private val NUKTA_CONS = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "g", 'ज' to "z", 'ड' to "d", 'ढ' to "dh", 'फ' to "f", 'य' to "y", 'र' to "r", 'न' to "n",
    )

    private class Opt(val text: String, val p: Double)

    private fun o(vararg pairs: Pair<String, Double>): List<Opt> = pairs.map { Opt(it.first, it.second) }

    private val OPTIONS: Map<Pair<Char, Boolean>, List<Opt>> = mapOf(
        ('छ' to false) to o("chh" to 0.55, "ch" to 0.45),
        ('फ' to false) to o("ph" to 0.65, "f" to 0.35),
        ('फ' to true) to o("f" to 0.75, "ph" to 0.25),
        ('क' to true) to o("k" to 0.6, "q" to 0.4),
        ('ग' to true) to o("g" to 0.8, "gh" to 0.2),
        ('ज' to true) to o("z" to 0.55, "j" to 0.45),
        ('ड' to true) to o("d" to 0.7, "r" to 0.3),
        ('ढ' to true) to o("dh" to 0.8, "rh" to 0.2),
    )
    private val INDEP_VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ii", 'उ' to "u", 'ऊ' to "uu", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai",
        'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e", 'ऎ' to "e", 'ऒ' to "o",
    )
    private val MATRAS = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ii", 'ु' to "u", 'ू' to "uu", 'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o",
        'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e", 'ॆ' to "e", 'ॊ' to "o",
    )
    private const val LABIAL = "पफबभम"

    private val VOWEL_MID = mapOf(
        "aa" to o("aa" to 0.70, "a" to 0.30),
        "ii" to o("ee" to 0.50, "i" to 0.50),
        "uu" to o("oo" to 0.55, "u" to 0.45),
    )
    private val VOWEL_END = mapOf(
        "aa" to o("a" to 0.94, "aa" to 0.06),
        "ii" to o("i" to 0.92, "ee" to 0.08),
        "uu" to o("oo" to 0.55, "u" to 0.45),
    )
    private val PLAIN_VOWEL = mapOf("a" to "a", "i" to "i", "u" to "u", "ri" to "ri", "e" to "e", "ai" to "ai", "o" to "o", "au" to "au")
    private val VOWEL_NASAL_END = mapOf(
        "ii" to o("i" to 0.50, "in" to 0.44, "ee" to 0.03, "een" to 0.03),
        "e" to o("ein" to 0.40, "e" to 0.35, "en" to 0.25),
        "ai" to o("ain" to 0.80, "ai" to 0.20),
        "o" to o("on" to 0.92, "o" to 0.08),
        "aa" to o("an" to 0.62, "aan" to 0.28, "a" to 0.10),
        "uu" to o("un" to 0.40, "oon" to 0.30, "u" to 0.20, "oo" to 0.10),
        "i" to o("in" to 1.0), "u" to o("un" to 1.0), "au" to o("aun" to 0.7, "au" to 0.3), "a" to o("an" to 1.0),
        "ri" to o("rin" to 1.0),
    )
    private val GEMINATE_CHH = o("chh" to 0.40, "cch" to 0.30, "ch" to 0.30)
    private val GEMINATE_CCH = o("cch" to 0.40, "chch" to 0.25, "ch" to 0.35)
    private val ONE_A = o("a" to 1.0)
    private val A_OR_E = o("a" to 0.65, "e" to 0.35)
    private val GLIDE_STRONG = o("y" to 0.85, "" to 0.15)
    private val GLIDE_WEAK = o("y" to 0.45, "" to 0.55)
    private val AA_BEFORE_VOWEL = o("a" to 0.6, "aa" to 0.4)
    private val UU_AFTER_VOWEL = o("u" to 0.6, "oo" to 0.4)
    private val W_FIRST = o("w" to 0.62, "v" to 0.38)
    private val V_FIRST = o("v" to 0.80, "w" to 0.20)

    private const val BEAM = 24
    private const val MIN_PROB = 0.01

    /** C consonant, V vowel, A inherent a, N nasal sign, H visarga. */
    private class Tok(val kind: Char, val value: String, val nukta: Boolean = false, val indep: Boolean = false) {
        var deleted = false
        val cons: Char get() = value[0]
    }

    /** The most probable chat spelling of a Devanagari [word], or null if it has a character the rules do not cover. */
    fun best(word: String): String? {
        val toks = parse(word) ?: return null
        if (toks.isEmpty()) return null
        deleteSchwas(toks)
        var beam: List<Pair<String, Double>> = listOf("" to 1.0)
        for (opts in slots(toks)) {
            val next = LinkedHashMap<String, Double>()
            for ((text, p) in beam) {
                for (opt in opts) {
                    val s = text + opt.text
                    next[s] = (next[s] ?: 0.0) + p * opt.p
                }
            }
            beam = next.entries.map { it.key to it.value }
                .sortedWith(compareBy<Pair<String, Double>> { -it.second }.thenBy { it.first })
                .take(BEAM)
        }
        return beam.firstOrNull { it.first.isNotEmpty() && it.second >= MIN_PROB }?.first
    }

    private fun parse(word: String): MutableList<Tok>? {
        val w = Normalizer.normalize(word, Normalizer.Form.NFC)
        val toks = ArrayList<Tok>()
        var i = 0
        while (i < w.length) {
            val ch = w[i]
            val nxt = if (i + 1 < w.length) w[i + 1] else '\u0000'
            when {
                ch in CONS -> {
                    val nuk = nxt == NUKTA && ch in NUKTA_CONS
                    if (nxt == NUKTA) i++
                    toks += Tok('C', ch.toString(), nuk)
                    toks += Tok('A', "a")
                }
                ch in MATRAS -> {
                    if (toks.isEmpty() || toks.last().kind != 'A') return null
                    toks[toks.size - 1] = Tok('V', MATRAS.getValue(ch))
                }
                ch == VIRAMA -> {
                    if (toks.isEmpty() || toks.last().kind != 'A') return null
                    toks.removeAt(toks.size - 1)
                }
                ch in INDEP_VOWELS -> toks += Tok('V', INDEP_VOWELS.getValue(ch), indep = true)
                ch == ANUSVARA || ch == CANDRABINDU -> {
                    if (toks.isEmpty() || toks.last().kind == 'N') return null
                    toks += Tok('N', ch.toString())
                }
                ch == VISARGA -> toks += Tok('H', "h")
                else -> return null
            }
            i++
        }
        return toks
    }

    /** Marks the inherent vowels that are not spoken (right to left), as `delete_schwas` does. */
    private fun deleteSchwas(toks: List<Tok>) {
        val n = toks.size
        fun bears(i: Int) = i in 0 until n && (toks[i].kind == 'V' || toks[i].kind == 'A') && !toks[i].deleted
        val first = toks.indexOfFirst { it.kind == 'A' || it.kind == 'V' }
        val lastCore = toks.indices.lastOrNull { toks[it].kind != 'H' && toks[it].kind != 'N' } ?: -1
        for (i in n - 1 downTo 0) {
            val t = toks[i]
            if (t.kind != 'A') continue
            if (i + 1 < n && toks[i + 1].kind == 'N') continue // kampani, zindagi: a nasal sign keeps the vowel
            if (i == first) continue // the vowel of the first syllable is always spoken
            if (i == lastCore) {
                val cons = toks[i - 1]
                val before = if (i >= 2) toks[i - 2] else null
                if (before != null && before.kind == 'C' && (cons.value == "य" || cons.value == "र")) continue // satya, mitra
                t.deleted = true
                continue
            }
            val prevVowel = i >= 2 && bears(i - 2)
            var k = i + 1
            while (k < n && toks[k].kind == 'C') k++
            if (prevVowel && k < n && bears(k)) t.deleted = true
        }
    }

    private fun consOptions(t: Tok, next: Tok?, prevCons: Tok?): List<Opt> {
        OPTIONS[t.cons to t.nukta]?.let { return it }
        if (t.cons == 'व') {
            // w in the colloquial words (wo, wahan, wala, jawab), v in the Sanskrit ones (vichar, vikas); ishwar, vishwas
            var wv = next != null && (next.kind == 'A' || next.kind == 'V') && next.value in W_VOWELS && !next.deleted
            if (prevCons != null && prevCons.kind == 'C' && (prevCons.cons == 'श' || prevCons.cons == 'द')) wv = true
            return if (wv) W_FIRST else V_FIRST
        }
        if (t.nukta) return o(NUKTA_CONS.getValue(t.cons) to 1.0)
        return o(CONS.getValue(t.cons) to 1.0)
    }

    private val W_VOWELS = setOf("a", "aa", "o", "ai", "au")

    private fun double(s: String): String = when {
        s == "chh" || s == "ch" -> s
        s.length > 1 -> s[0] + s
        else -> s + s
    }

    /** The word as slots; each slot is a list of (text, probability) alternatives. */
    private fun slots(toks: List<Tok>): List<List<Opt>> {
        val out = ArrayList<List<Opt>>()
        val n = toks.size
        val coreEnd = toks.indices.lastOrNull { toks[it].kind != 'H' } ?: -1
        var i = 0
        while (i < n) {
            val t = toks[i]
            val prev = if (i > 0) toks[i - 1] else null
            val nxt = if (i + 1 < n) toks[i + 1] else null
            when (t.kind) {
                'C' -> {
                    if (nxt != null && nxt.kind == 'C' && !t.nukta && !nxt.nukta) {
                        val special = when {
                            t.cons == 'क' && nxt.cons == 'ष' -> o("ksh" to 1.0)
                            t.cons == 'ज' && nxt.cons == 'ञ' -> o("gy" to 1.0)
                            t.cons == 'च' && (nxt.cons == 'छ' || nxt.cons == 'च') -> if (nxt.cons == 'छ') GEMINATE_CHH else GEMINATE_CCH
                            t.cons == nxt.cons -> {
                                val one = CONS.getValue(t.cons)
                                o(double(one) to 0.80, one to 0.20)
                            }
                            else -> null
                        }
                        if (special != null) {
                            out += special
                            i += 2
                            continue
                        }
                    }
                    out += consOptions(t, nxt, if (prev != null && prev.kind == 'C') prev else null)
                }
                'A' -> if (!t.deleted) {
                    // an a before an h that closes the syllable is often spoken (and written) e: pehle, kehna, rehna
                    val afterH = nxt
                    val hA = if (i + 2 < n) toks[i + 2] else null
                    if (afterH != null && afterH.kind == 'C' && afterH.cons == 'ह' && hA != null && hA.kind == 'A' && hA.deleted) {
                        out += A_OR_E
                    } else {
                        out += ONE_A
                    }
                }
                'V' -> {
                    val nasalEnd = nxt != null && nxt.kind == 'N' && i + 2 == n
                    val final = i == coreEnd || nasalEnd
                    val afterVowel = prev != null && (prev.kind == 'V' || (prev.kind == 'A' && !prev.deleted))
                    if (t.indep && afterVowel) {
                        val pv = if (prev!!.kind == 'V') prev.value else "a"
                        if (t.value in GLIDE_VOWELS && pv in GLIDE_AFTER) out += GLIDE_STRONG
                        else if ((t.value == "e" || t.value == "ai") && pv in BACK_VOWELS) out += GLIDE_WEAK
                    }
                    if (nasalEnd) {
                        out += VOWEL_NASAL_END.getValue(t.value)
                        i += 2
                        continue
                    }
                    out += when {
                        t.value == "aa" && nxt != null && nxt.kind == 'V' && nxt.indep -> AA_BEFORE_VOWEL // jaunga, gao
                        t.value == "uu" && t.indep && afterVowel -> UU_AFTER_VOWEL // aaunga
                        t.value in VOWEL_MID -> (if (final) VOWEL_END else VOWEL_MID).getValue(t.value)
                        else -> o(PLAIN_VOWEL.getValue(t.value) to 1.0)
                    }
                }
                'N' -> out += if (nxt != null && nxt.kind == 'C' && nxt.cons in LABIAL) o("m" to 1.0) else o("n" to 1.0)
                'H' -> out += o("h" to 1.0)
            }
            i++
        }
        return out
    }

    private val GLIDE_VOWELS = setOf("e", "ai", "i", "ii")
    private val GLIDE_AFTER = setOf("i", "ii", "a", "aa", "e", "ai")
    private val BACK_VOWELS = setOf("u", "uu", "o")
}
