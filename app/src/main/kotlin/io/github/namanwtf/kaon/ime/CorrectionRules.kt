package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.personal.PersonalValues
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.prediction.WordFlags

/**
 * Which words the user fixed by hand ("Learn from your corrections") are worth learning as a typed-to-meant pair, and which
 * fixes were slips at all. Pure, so every rule is tested without a device. See `docs/LEARNING_STYLE.md`, "Learn from your
 * corrections".
 *
 * A pair is learned only when all of these hold:
 *  - Both words are letters (with their combining marks, as Devanagari writes vowels) and apostrophes only: never a number, an email or web address, a phone number or a postal
 *    address (those have digits, "@", "." or "/"), and never a value that looks like a secret ([PersonalValues.looksSecret]).
 *  - Neither word is a name: not a proper noun of the dictionary (other than "I" and its contractions, "I'm"), not a name the
 *    keyboard learned ([UserDictionary.isLearnedName]), and not written with a capital in the middle of a sentence.
 *  - The typed word is no word of the user's: not a common word of the dictionary (an ambiguous form such as "its", "were" or
 *    "well" is never learned into something else) and not a word the user keeps typing on purpose.
 *  - The meant word is a word of the dictionary, or of another enabled language's the keyboard holds (English with Spanish:
 *    "graicas" into "gracias"; those of the same alphabet, the only ones a slip or a short form can reach). A word the keyboard
 *    only learned is never the meant side: it may be a name typed in lower case ("zarina"), and a name is never learned into
 *    a pair.
 *  - The fix looks like a slip ([isSlipFix]) or like writing out a short form in full (the typed letters, in order, starting the
 *    meant word's first letter: "abt" into "about"); a word picked from the bar that only completes the typed one is not.
 *
 * Fields where nothing personal may be learned (email, phone, web address, postal address, person name, password, incognito)
 * never get this far: [InputLogic] does not report a fix there.
 */
internal object CorrectionRules {
    /** A typed word at least this common in the dictionary (32 x Zipf: 3.0) is a real word, not a slip to learn. */
    const val MAX_TYPED_FREQUENCY = 96

    /** The most letters a hand fix may change (an optimal string alignment distance; one for words of four letters or less). */
    const val MAX_EDITS = 2

    /**
     * True if [typed] fixed into [meant] is worth learning as a pair (see the class). [previousWord] null or empty: a sentence
     * start. [others]: the dictionaries of the other enabled languages the keyboard holds; the meant word may be one of theirs.
     */
    fun worthLearning(
        typed: String, meant: String, previousWord: String?, viaBar: Boolean, dict: KdicDictionary, user: UserDictionary,
        others: List<KdicDictionary> = emptyList(),
    ): Boolean {
        if (!wordShaped(typed) || !wordShaped(meant)) return false
        if (PersonalValues.looksSecret(PersonalKind.ADDRESS, meant) || PersonalValues.looksSecret(PersonalKind.ADDRESS, typed)) return false
        val midSentence = !previousWord.isNullOrEmpty()
        if (isName(typed, midSentence, dict, user) || isName(meant, midSentence, dict, user)) return false
        if (others.any { isName(meant, midSentence, it, user) }) return false // a proper noun of the other language
        val t = typed.lowercase(dict.locale)
        val m = meant.lowercase(dict.locale)
        if (t == m) return false
        if (dict.frequency(t) >= MAX_TYPED_FREQUENCY) return false
        if (user.isLearnedWord(t)) return false // still learned after the slip was forgotten: the user types it on purpose
        // a word of a dictionary; a learned word may be a name typed in lower case
        if (!dict.contains(m) && others.none { it.contains(meant.lowercase(it.locale)) }) return false
        if (viaBar && m.startsWith(t)) return false // a completion picked from the bar, not a fix
        return isSlipFix(t, m) || isShortForm(t, m)
    }

    /**
     * True if [typed] into [meant] (any case) looks like fixing a slip: at most [MAX_EDITS] letters changed (one for a word of
     * four letters or less), and neither word only lengthens or shortens the other ("Kaon" into "Kaons" is a new word, not a fix).
     */
    fun isSlipFix(typed: String, meant: String): Boolean {
        val t = typed.lowercase()
        val m = meant.lowercase()
        if (t == m || t.isEmpty() || m.isEmpty()) return false
        if (m.startsWith(t) || t.startsWith(m)) return false
        val limit = if (minOf(t.length, m.length) <= 4) 1 else MAX_EDITS
        return osa(t, m, limit) <= limit
    }

    /** "abt" into "about": the typed letters in order, the first letters the same, the meant word at most three times as long. */
    private fun isShortForm(t: String, m: String): Boolean {
        if (t.length < 2 || m.length <= t.length || m.length > 3 * t.length || t[0] != m[0]) return false
        var i = 0
        for (c in m) if (i < t.length && c == t[i]) i++
        return i == t.length
    }

    private fun wordShaped(w: String): Boolean =
        w.length >= 2 && w.all {
            val type = Character.getType(it)
            it.isLetter() || it == '\'' || it == '’' || type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()
        }

    /**
     * True if a pair read from a backup the user imports ([typed] into [meant], lower case) passes the rules a pair learned
     * on this phone passes ([worthLearning], as at the start of a sentence and as typed, not picked): letters only, no name,
     * no secret, the typed word no common word nor one of the user's (in [imported], the backup's own learned words), the
     * meant word one of [dict] or of [others] (the other enabled languages), and a slip or a short form. Null [dict] (no
     * dictionary for the language): false.
     */
    fun importable(
        typed: String, meant: String, dict: KdicDictionary?, imported: UserDictionary, others: List<KdicDictionary> = emptyList(),
    ): Boolean = dict != null && worthLearning(typed, meant, null, viaBar = false, dict = dict, user = imported, others = others)

    /** A name: a proper noun of the dictionary (not "I'm"), a learned name, or a capital in the middle of a sentence. */
    internal fun isName(word: String, midSentence: Boolean, dict: KdicDictionary, user: UserDictionary): Boolean {
        val lower = word.lowercase(dict.locale)
        val flags = dict.flags(lower.replace('’', '\''))
        val pronoun = lower == "i" || lower.startsWith("i'") || lower.startsWith("i’")
        if (flags >= 0 && flags and WordFlags.PROPER != 0 && !pronoun) return true
        if (user.isLearnedName(lower)) return true
        if (midSentence && word.isNotEmpty() && word[0].isUpperCase() && !pronoun) return true
        return false
    }

    /** Optimal string alignment distance of [a] and [b], or [limit] + 1 once it is clearly larger. */
    internal fun osa(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
            }
        }
        return d[a.length][b.length]
    }
}
