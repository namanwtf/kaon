package io.github.namanwtf.kaon.ime.cjk

/**
 * Romaji to hiragana, as Japanese keyboards type it (docs/CJK.md, "Japanese"): Hepburn and the "wapuro" spellings both (shi and
 * si, chi and ti, tsu and tu, fu and hu, ja and zya), a doubled consonant for っ (kka → っか), n before a consonant or nn for ん,
 * x or l before a small kana (xa → ぁ, xtsu → っ, lya → ゃ). Stateless like [Hangul]: it works on the text of the word being
 * typed, whose kana are done and whose Latin letters at the end are still waiting for the rest of their syllable.
 */
object Romaji {
    private val TABLE: Map<String, String> = buildMap {
        val vowels = "aiueo"
        fun row(c: String, kana: String) {
            for (i in 0 until 5) if (kana[i] != '・') put(c + vowels[i], kana[i].toString())
        }
        row("", "あいうえお")
        row("k", "かきくけこ"); row("g", "がぎぐげご")
        row("s", "さしすせそ"); row("z", "ざじずぜぞ")
        row("t", "たちつてと"); row("d", "だぢづでど")
        row("n", "なにぬねの"); row("h", "はひふへほ"); row("b", "ばびぶべぼ"); row("p", "ぱぴぷぺぽ")
        row("m", "まみむめも"); row("y", "や・ゆ・よ"); row("r", "らりるれろ"); row("l", "ぁぃぅぇぉ"); row("x", "ぁぃぅぇぉ")
        row("w", "わ・・・を")
        put("wi", "うぃ"); put("we", "うぇ"); put("ye", "いぇ")
        put("shi", "し"); put("chi", "ち"); put("tsu", "つ"); put("fu", "ふ"); put("ji", "じ")
        put("va", "ゔぁ"); put("vi", "ゔぃ"); put("vu", "ゔ"); put("ve", "ゔぇ"); put("vo", "ゔぉ")
        put("fa", "ふぁ"); put("fi", "ふぃ"); put("fe", "ふぇ"); put("fo", "ふぉ")
        put("ja", "じゃ"); put("ju", "じゅ"); put("jo", "じょ"); put("je", "じぇ")
        put("sha", "しゃ"); put("shu", "しゅ"); put("sho", "しょ"); put("she", "しぇ")
        put("cha", "ちゃ"); put("chu", "ちゅ"); put("cho", "ちょ"); put("che", "ちぇ")
        put("tsa", "つぁ"); put("thi", "てぃ"); put("dhi", "でぃ"); put("twu", "とぅ"); put("dwu", "どぅ")
        put("nn", "ん"); put("n'", "ん"); put("xn", "ん")
        put("xtu", "っ"); put("xtsu", "っ"); put("ltu", "っ"); put("ltsu", "っ")
        put("xya", "ゃ"); put("xyu", "ゅ"); put("xyo", "ょ"); put("lya", "ゃ"); put("lyu", "ゅ"); put("lyo", "ょ")
        put("xwa", "ゎ"); put("lwa", "ゎ"); put("xka", "ゕ"); put("xke", "ゖ")
        // the -y- syllables: kya きゃ, gya ぎゃ ... and the z/j spellings of the same
        val ya = mapOf('a' to "ゃ", 'u' to "ゅ", 'o' to "ょ", 'e' to "ぇ", 'i' to "ぃ")
        for ((c, i) in listOf("k" to "き", "g" to "ぎ", "s" to "し", "z" to "じ", "t" to "ち", "d" to "ぢ", "n" to "に", "h" to "ひ",
            "b" to "び", "p" to "ぴ", "m" to "み", "r" to "り", "j" to "じ", "c" to "ち", "f" to "ふ", "v" to "ゔ")) {
            for ((v, small) in ya) put("${c}y$v", i + small)
        }
    }

    /** Every beginning of a spelling in [TABLE]: the letters typed so far may still become one. */
    private val PREFIXES: Set<String> = buildSet { for (k in TABLE.keys) for (i in 1 until k.length) add(k.substring(0, i)) }

    private fun isLatin(c: Char) = c in 'a'..'z' || c == '\''

    /** [text] (kana, then the Latin letters still waiting) with the letter [key] typed. */
    fun type(text: CharSequence, key: String): String {
        var start = text.length
        while (start > 0 && isLatin(text[start - 1]) && text.length - start < 4) start--
        return text.subSequence(0, start).toString() + resolve(text.subSequence(start, text.length).toString() + key.lowercase(), false)
    }

    /** The letters [s] as kana as far as they go; [final]: the word ends here (an n left over is ん). */
    private fun resolve(s: String, final: Boolean): String {
        val out = StringBuilder()
        var rest = s
        while (rest.isNotEmpty()) {
            val whole = TABLE[rest]
            if (whole != null) {
                out.append(whole)
                return out.toString()
            }
            if (rest in PREFIXES) {
                if (final && rest == "n") out.append('ん') else out.append(rest)
                return out.toString()
            }
            val c = rest[0]
            val next = rest.getOrNull(1)
            when {
                // a doubled consonant is っ and the consonant again (kk → っk); n is ん before any other consonant
                next != null && c == next && c != 'n' && c !in "aiueo'" && c.isLetter() -> { out.append('っ'); rest = rest.substring(1) }
                c == 'n' && next != null && next !in "aiueoy'" -> { out.append('ん'); rest = rest.substring(1) }
                else -> {
                    // the longest spelling at the start, else the letter as it is
                    val k = (minOf(4, rest.length) downTo 1).firstOrNull { TABLE.containsKey(rest.substring(0, it)) }
                    if (k != null) {
                        out.append(TABLE[rest.substring(0, k)])
                        rest = rest.substring(k)
                    } else {
                        out.append(c)
                        rest = rest.substring(1)
                    }
                }
            }
        }
        return out.toString()
    }

    /** [text] as it is committed: a trailing n is ん ("nihon" ends in ん); other letters still waiting stay as typed. */
    fun finish(text: CharSequence): String {
        var start = text.length
        while (start > 0 && isLatin(text[start - 1])) start--
        if (start == text.length) return text.toString()
        return text.subSequence(0, start).toString() + resolve(text.subSequence(start, text.length).toString(), true).replace("'", "")
    }

    /** Whether [text] holds only kana (and ー): what the conversion dictionary is asked with. */
    fun isKana(text: CharSequence): Boolean = text.isNotEmpty() && text.all { it in '\u3041'..'\u3096' || it == 'ー' }

    /**
     * The 12-key layout's marks key ([Cjk.JAPANESE_12KEY]): the kana [c] with the mark [mark] changed, or null when it takes none.
     * A tap ([VOICED], ゛) goes round every form of the kana (か が, つ っ づ, は ば ぱ, あ ぁ); a flick to [SEMI_VOICED] (゜) or
     * [SMALL] (小) goes to that form and back.
     */
    fun marked(c: Char, mark: String): Char? {
        val forms = MARKS.firstOrNull { c in it } ?: return null
        val at = forms.indexOf(c)
        val next = when (mark) {
            VOICED -> forms[(at + 1) % forms.length]
            SEMI_VOICED -> SEMI[forms[0]]?.let { if (c == it) forms[0] else it }
            SMALL -> LITTLE[forms[0]]?.let { if (c == it) forms[0] else it }
            else -> null
        }
        return next?.takeIf { it != c }
    }

    const val VOICED = "\u309b"
    const val SEMI_VOICED = "\u309c"
    const val SMALL = "小"

    /** Whether [text] is one of the marks of [marked]. */
    fun isMark(text: String): Boolean = text == VOICED || text == SEMI_VOICED || text == SMALL

    /** Every form of a kana, plain first, in the order a tap of ゛ goes round them. */
    private val MARKS = listOf(
        "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
        "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ", "やゃ", "ゆゅ", "よょ", "わゎ",
    )
    private val SEMI = mapOf('は' to 'ぱ', 'ひ' to 'ぴ', 'ふ' to 'ぷ', 'へ' to 'ぺ', 'ほ' to 'ぽ')
    private val LITTLE = mapOf(
        'あ' to 'ぁ', 'い' to 'ぃ', 'う' to 'ぅ', 'え' to 'ぇ', 'お' to 'ぉ', 'つ' to 'っ', 'や' to 'ゃ', 'ゆ' to 'ゅ', 'よ' to 'ょ', 'わ' to 'ゎ',
    )

    /** Hiragana as katakana (ー stays). */
    fun katakana(text: CharSequence): String = buildString(text.length) {
        for (c in text) append(if (c in '\u3041'..'\u3096') c + 0x60 else c)
    }
}
