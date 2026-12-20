package io.github.namanwtf.kaon.ime

/**
 * Telex, the usual way of typing Vietnamese on a Latin keyboard, for the Vietnamese layout ([LAYOUT]) while "Telex" is on
 * (`KaonPrefs.Keys.VIETNAMESE_TELEX`, off by default: the layout then types exactly as in 0.1.33). Letters typed after the
 * word being typed change it (docs/MULTILANGUAGE.md, "Vietnamese Telex"):
 *
 *  * `aa` â, `ee` ê, `oo` ô, `aw` ă, `ow` ơ, `uw` ư, `uow` ươ, `w` alone ư; `d` typed anywhere in a word that starts with d makes
 *    that first letter đ (`ddi` and `did` both give đi, as in Unikey);
 *  * the tones: `s` sắc (á), `f` huyền (à), `r` hỏi (ả), `x` ngã (ã), `j` nặng (ạ), `z` takes the tone away. A tone goes where
 *    Vietnamese puts it (on the vowel with a mark, ơ in ươ, the middle of three vowels, the second of two before a final
 *    consonant, else the first: hòa, thủy, toán) and moves there again as letters follow (`tosan` toán);
 *  * undo: the same key again right after a change takes it back and types the letter (`aaa` aa, `ass` as, `ddd` dd, `ww` w);
 *    after an undo the rest of the word is typed as it is.
 *
 * A change happens only while the word can be a Vietnamese syllable (initial consonants, vowels, one of the final consonants c,
 * ch, m, n, ng, nh, p, t): "string" or "facebook" stay as typed. Swiped words are not touched (they come from the dictionary,
 * already with their marks). One instance per keyboard; it remembers only the word it produced last, to know when a key repeats,
 * and the keys typed for it ([keysOf]), so that a word typed in another language can be given back as typed when it ends
 * (`InputLogic`, with `SuggestionProvider.telexKeepsKeys`).
 */
class VietnameseTelex {
    private var forWord: String? = null
    private var last: Step? = null
    private var frozen = false

    /** The keys typed for [forWord] since its first letter; null when the word was not typed from its start here. */
    private var keys: StringBuilder? = null

    private class Step(val before: String, val key: Char, val after: String)

    private class Change(val word: String, val undo: Boolean = false)

    /** The word [word] becomes when [key] (one cased letter, or anything else, appended as it is) is typed at its end. */
    fun type(word: String, key: String): String {
        if (word != forWord) {
            last = null
            frozen = false
            keys = if (word.isEmpty()) StringBuilder() else null
        }
        keys?.append(key)
        val out = next(word, key)
        forWord = out
        return out
    }

    /** The keys typed for [word] when it is the word produced last, typed from its first letter; else null. */
    fun keysOf(word: String): String? = if (word.isNotEmpty() && word == forWord) keys?.toString() else null

    private fun next(word: String, key: String): String {
        if (key.length != 1 || !key[0].isLetter() || frozen) return word + key
        val k = key[0].lowercaseChar()
        val l = last
        last = null
        if (l != null && l.key == k && l.after == word) {
            frozen = true
            return l.before + key
        }
        val c = change(word, key[0])
        if (c != null) {
            if (c.undo) frozen = true else last = Step(word, k, c.word)
            return c.word
        }
        return placeTone(word + key)
    }

    private fun change(word: String, key: Char): Change? {
        val upper = key.isUpperCase()
        return when (val k = key.lowercaseChar()) {
            'd' -> when {
                word.isEmpty() -> null
                word[0] == 'd' || word[0] == 'D' -> if (parse(word) != null || isInitial(word.lowercase())) Change((if (word[0] == 'D') 'Đ' else 'đ') + word.substring(1)) else null
                word[0] == 'đ' || word[0] == 'Đ' -> Change((if (word[0] == 'Đ') 'D' else 'd') + word.substring(1) + key, undo = true)
                else -> null
            }
            's', 'f', 'r', 'x', 'j', 'z' -> tone(word, key, TONE_KEYS.indexOf(k))
            'a', 'e', 'o' -> hat(word, key, k)
            'w' -> horn(word, key, upper)
            else -> null
        }
    }

    private fun tone(word: String, key: Char, want: Int): Change? {
        val s = parse(word) ?: return null
        val have = toneOf(word, s)
        if (want == 0) return if (have == 0) null else Change(withTone(word, s, 0))
        if (have == want) return Change(withTone(word, s, 0) + key, undo = true)
        return Change(withTone(word, s, want))
    }

    private fun hat(word: String, key: Char, k: Char): Change? {
        val s = parse(word) ?: return null
        val hatted = when (k) {
            'a' -> 'â'
            'e' -> 'ê'
            else -> 'ô'
        }
        val tone = toneOf(word, s)
        val chars = word.toCharArray()
        for (i in s.end - 1 downTo s.start) {
            val b = base(chars[i])
            if (b == k || (k == 'a' && b == 'ă') || (k == 'o' && b == 'ơ')) {
                chars[i] = cased(hatted, chars[i])
                return Change(retone(String(chars), tone))
            }
        }
        for (i in s.end - 1 downTo s.start) {
            if (base(chars[i]) == hatted) {
                chars[i] = cased(k, chars[i])
                return Change(retone(String(chars), tone) + key, undo = true)
            }
        }
        return null
    }

    private fun horn(word: String, key: Char, upper: Boolean): Change? {
        val s = parse(word)
        if (s == null) {
            // no vowel yet: w writes ư (after an initial that can take it: "tw" tư, "w" ư)
            return if (isInitial(word.lowercase())) Change(word + if (upper) 'Ư' else 'ư') else null
        }
        val tone = toneOf(word, s)
        val chars = word.toCharArray()
        val bases = (s.start until s.end).map { base(chars[it]) }
        fun set(i: Int, c: Char) {
            chars[i] = cased(c, chars[i])
        }
        // u o side by side: both get their horn (người, được)
        for (j in 0 until bases.size - 1) {
            if (bases[j] in "uư" && bases[j + 1] in "oơ" && !(bases[j] == 'ư' && bases[j + 1] == 'ơ')) {
                set(s.start + j, 'ư')
                set(s.start + j + 1, 'ơ')
                return Change(retone(String(chars), tone))
            }
        }
        val u = bases.indexOf('u')
        val oa = bases.joinToString("").startsWith("oa")
        val target = when {
            u >= 0 -> u to 'ư'
            oa -> 1 to 'ă'
            bases.indexOf('o') >= 0 -> bases.indexOf('o') to 'ơ'
            bases.indexOf('a') >= 0 -> bases.indexOf('a') to 'ă'
            else -> null
        }
        if (target != null) {
            set(s.start + target.first, target.second)
            return Change(retone(String(chars), tone))
        }
        // a horn already there: taken back, and the w typed
        val undone = bases.indices.filter { bases[it] in "ăơư" }
        if (undone.isNotEmpty()) {
            for (j in undone) set(s.start + j, PLAIN.getValue(bases[j]))
            return Change(retone(String(chars), tone) + key, undo = true)
        }
        return null
    }

    /** The vowels of a word that can be a Vietnamese syllable: indices [start] until [end]; the final consonants after. */
    private class Syllable(val start: Int, val end: Int, val hasFinal: Boolean)

    private fun parse(word: String): Syllable? {
        var i = 0
        while (i < word.length && !isVowel(word[i])) i++
        if (i == word.length) return null
        var start = i
        val initial = word.substring(0, i).lowercase()
        // the u of qu and the i of gi before another vowel belong to the consonant (quý, gì but gia)
        if (start + 1 < word.length && isVowel(word[start + 1]) &&
            ((initial == "q" && base(word[start]) == 'u') || (initial == "g" && base(word[start]) == 'i'))
        ) {
            start++
        }
        var end = start
        while (end < word.length && isVowel(word[end])) end++
        val fullInitial = word.substring(0, start).lowercase().map { base(it) }.joinToString("")
        val final = word.substring(end).lowercase()
        if (!isInitial(fullInitial) || final !in FINALS || end - start > 3) return null
        return Syllable(start, end, final.isNotEmpty())
    }

    /** The tone of the syllable [s] of [word] (the first vowel carrying one), 0 for none. */
    private fun toneOf(word: String, s: Syllable): Int {
        for (i in 0 until s.end) {
            val t = toneOfChar(word[i])
            if (t > 0) return t
        }
        return 0
    }

    /** [word] with [tone] (0 = none) on the vowel that carries it, every other tone taken away. */
    private fun withTone(word: String, s: Syllable, tone: Int): String {
        val chars = word.toCharArray()
        for (i in 0 until s.end) if (isVowel(chars[i])) chars[i] = toned(chars[i], 0)
        if (tone > 0) {
            val at = tonePlace(chars, s)
            chars[at] = toned(chars[at], tone)
        }
        return String(chars)
    }

    private fun retone(word: String, tone: Int): String {
        val s = parse(word) ?: return word
        return withTone(word, s, tone)
    }

    /** A word with a tone, after a plain letter: the tone moved to where it goes now (`tóa` + n is toán). */
    private fun placeTone(word: String): String {
        val s = parse(word) ?: return word
        val tone = toneOf(word, s)
        return if (tone == 0) word else withTone(word, s, tone)
    }

    private fun tonePlace(chars: CharArray, s: Syllable): Int {
        val marked = (s.start until s.end).filter { base(chars[it]) in "ăâêôơư" }
        if (marked.isNotEmpty()) return marked.last()
        return when (s.end - s.start) {
            1 -> s.start
            3 -> s.start + 1
            else -> if (s.hasFinal) s.start + 1 else s.start
        }
    }

    private fun isInitial(s: String): Boolean = s in INITIALS

    companion object {
        /** The Vietnamese layout, the only one Telex works on. */
        const val LAYOUT = "vi_qwerty"

        fun isLayout(layoutId: String?): Boolean = layoutId == LAYOUT

        /** The tone keys, by tone: none (z), sắc, huyền, hỏi, ngã, nặng. */
        private const val TONE_KEYS = "zsfrxj"

        /** Every vowel with each tone (none, sắc, huyền, hỏi, ngã, nặng). */
        private val ROWS = listOf(
            "aáàảãạ", "ăắằẳẵặ", "âấầẩẫậ", "eéèẻẽẹ", "êếềểễệ", "iíìỉĩị",
            "oóòỏõọ", "ôốồổỗộ", "ơớờởỡợ", "uúùủũụ", "ưứừửữự", "yýỳỷỹỵ",
        )
        private val PLAIN = mapOf('ă' to 'a', 'ơ' to 'o', 'ư' to 'u')
        private val INITIALS = setOf(
            "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "qu",
            "r", "s", "t", "th", "tr", "v", "x",
        )
        private val FINALS = setOf("", "c", "ch", "m", "n", "ng", "nh", "p", "t")

        private val LOOKUP: Map<Char, Pair<Int, Int>> = HashMap<Char, Pair<Int, Int>>().apply {
            ROWS.forEachIndexed { r, row -> row.forEachIndexed { t, c -> put(c, r to t) } }
        }

        private fun isVowel(c: Char): Boolean = c.lowercaseChar() in LOOKUP

        /** The vowel without its tone (â for ấ), or the lower-cased letter for any other character. */
        private fun base(c: Char): Char {
            val l = c.lowercaseChar()
            val p = LOOKUP[l] ?: return l
            return ROWS[p.first][0]
        }

        private fun toneOfChar(c: Char): Int = LOOKUP[c.lowercaseChar()]?.second ?: 0

        private fun toned(c: Char, tone: Int): Char {
            val p = LOOKUP[c.lowercaseChar()] ?: return c
            return cased(ROWS[p.first][tone], c)
        }

        /** [c] in the case of [like]. */
        private fun cased(c: Char, like: Char): Char = if (like.isUpperCase()) c.uppercaseChar() else c
    }
}
