package io.github.namanwtf.kaon.shortcuts

import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.personal.PersonalValues
import io.github.namanwtf.kaon.prediction.UserDictionary
import java.util.Locale

/**
 * A text shortcut the user made: typing [trigger] ("omw") offers [expansion] ("On my way!") on the bar. [language] is a
 * dictionary language ("en", "hi-latn") or [OwnWords.ALL_LANGUAGES].
 */
data class TextShortcut(val trigger: String, val expansion: String, val language: String = OwnWords.ALL_LANGUAGES)

/** A word the user added to their dictionary by hand, for one [language] or for [OwnWords.ALL_LANGUAGES]. */
data class OwnWord(val word: String, val language: String = OwnWords.ALL_LANGUAGES)

/**
 * Everything the user wrote into "Your words and shortcuts", as one immutable value: their [shortcuts] and their own [words].
 * Nothing here is learned: it is only what the user typed into the settings, and it changes only there (or by an import).
 *
 * The file format (inside the sealed file, see [OwnWordsStore]) is UTF-8 text:
 *
 *     KAON-OWN 1
 *     S<TAB>language<TAB>trigger<TAB>expansion     a shortcut (the language is empty for every language)
 *     W<TAB>language<TAB>word                      a word
 *
 * with backslash, tab and line break in a field written as `\\`, `\t` and `\n`. Lines that do not parse or break a rule of
 * [checkShortcut] or [checkWord] are skipped, so a damaged line never takes the others with it.
 */
class OwnWords private constructor(val shortcuts: List<TextShortcut>, val words: List<OwnWord>) {

    /** Shortcuts made for one language, by language, then by trigger key ([key], by that language's rules). */
    private val byTrigger: Map<String, Map<String, TextShortcut>> =
        shortcuts.filter { it.language != ALL_LANGUAGES }.groupBy { it.language }.mapValues { (_, l) -> l.associateBy { key(it.trigger, it.language) } }

    /**
     * The shortcuts for every language, keyed as the language being typed folds a word: by the root rules, and (made the
     * first time a Turkish or Azerbaijani keyboard asks) by theirs, where a capital I is the dotless ı. So "IG", saved for
     * every language, is found as "ig" in English and as "ıg" in Turkish, as each keyboard writes it.
     */
    private val allRoot: Map<String, TextShortcut> by lazy { forAll().associateBy { key(it.trigger, ALL_LANGUAGES) } }
    private val allDotlessI: Map<String, TextShortcut> by lazy { forAll().associateBy { key(it.trigger, "tr") } }

    private fun forAll(): List<TextShortcut> = shortcuts.filter { it.language == ALL_LANGUAGES }

    val isEmpty: Boolean get() = shortcuts.isEmpty() && words.isEmpty()

    /**
     * The shortcut [typed] (the word being typed, any case) stands for in [language]: the one made for that language first, then
     * the one for every language. Null when it is none. A few map lookups: fine on every keystroke.
     */
    fun shortcutFor(language: String, typed: String): TextShortcut? {
        if (shortcuts.isEmpty() || typed.isEmpty() || typed.length > MAX_TRIGGER) return null
        val k = key(typed, language)
        return byTrigger[language]?.get(k) ?: (if (dotlessI(language)) allDotlessI else allRoot)[k]
    }

    /** The words the user added for [language] and for every language, as they wrote them. */
    fun wordsFor(language: String): List<String> =
        words.filter { it.language == language || it.language == ALL_LANGUAGES }.map { it.word }

    /** This value with [s] added, or in place of [replacing] (an edit). See [checkShortcut] for what is refused. */
    fun withShortcut(s: TextShortcut, replacing: TextShortcut? = null): OwnWords {
        val clean = s.copy(trigger = s.trigger.trim(), expansion = cleanExpansion(s.expansion))
        val rest = shortcuts.filter { it != replacing && !(it.language == clean.language && key(it.trigger, it.language) == key(clean.trigger, clean.language)) }
        return OwnWords(rest + clean, words)
    }

    fun withoutShortcut(s: TextShortcut): OwnWords = OwnWords(shortcuts.filter { it != s }, words)

    fun withWord(w: OwnWord, replacing: OwnWord? = null): OwnWords {
        val clean = w.copy(word = w.word.trim())
        val rest = words.filter { it != replacing && !(it.language == clean.language && wordKey(it.word, it.language) == wordKey(clean.word, clean.language)) }
        return OwnWords(shortcuts, rest + clean)
    }

    fun withoutWord(w: OwnWord): OwnWords = OwnWords(shortcuts, words.filter { it != w })

    /**
     * What [s] would break if it were added (in place of [replacing]), or null when it can be. A trigger is a word as the keyboard
     * composes it (a letter, then letters, digits or apostrophes; [MIN_TRIGGER] to [MAX_TRIGGER] characters); an expansion is
     * some text (at most [MAX_EXPANSION] characters, no control characters but line breaks) that does not look like a card
     * number, an account number, a long code or a key ([PersonalValues.looksSecret]): Kaon never keeps those.
     */
    fun checkShortcut(s: TextShortcut, replacing: TextShortcut? = null): Problem? {
        val t = s.trigger.trim()
        val e = cleanExpansion(s.expansion)
        if (t.isEmpty()) return Problem.NO_TRIGGER
        if (!isTrigger(t)) return Problem.BAD_TRIGGER
        if (e.isBlank()) return Problem.NO_EXPANSION
        if (e.length > MAX_EXPANSION || e.any { it.isISOControl() && it != '\n' }) return Problem.BAD_EXPANSION
        if (PersonalValues.looksSecret(PersonalKind.ADDRESS, e)) return Problem.SECRET
        if (!isLanguage(s.language)) return Problem.BAD_LANGUAGE
        val clash = shortcuts.any { it != replacing && it.language == s.language && key(it.trigger, it.language) == key(t, s.language) }
        if (clash) return Problem.DUPLICATE
        if (replacing == null && shortcuts.size >= MAX_SHORTCUTS) return Problem.FULL
        return null
    }

    /** What [w] would break if it were added (in place of [replacing]), or null: a plain word, as the learned words are. */
    fun checkWord(w: OwnWord, replacing: OwnWord? = null): Problem? {
        val t = w.word.trim()
        if (t.isEmpty()) return Problem.NO_WORD
        if (!UserDictionary.isPlainWord(t)) return Problem.BAD_WORD
        if (!isLanguage(w.language)) return Problem.BAD_LANGUAGE
        if (words.any { it != replacing && it.language == w.language && wordKey(it.word, it.language) == wordKey(t, w.language) }) return Problem.DUPLICATE
        if (replacing == null && words.size >= MAX_WORDS) return Problem.FULL
        return null
    }

    /**
     * This value with what [other] brings that is not here yet (an import): a shortcut or a word already here for the same
     * language keeps its own version. Entries that break a rule, and any beyond the limits, are left out. Returns the merged value
     * and how many shortcuts and words were added.
     */
    fun merge(other: OwnWords): Triple<OwnWords, Int, Int> {
        val haveS = shortcuts.mapTo(HashSet()) { it.language to key(it.trigger, it.language) }
        val haveW = words.mapTo(HashSet()) { it.language to wordKey(it.word, it.language) }
        val addS = other.shortcuts.filter { haveS.add(it.language to key(it.trigger, it.language)) }.take((MAX_SHORTCUTS - shortcuts.size).coerceAtLeast(0))
        val addW = other.words.filter { haveW.add(it.language to wordKey(it.word, it.language)) }.take((MAX_WORDS - words.size).coerceAtLeast(0))
        // [other] was made by [of] or [parse], so its entries keep the rules already
        return Triple(OwnWords(shortcuts + addS, words + addW), addS.size, addW.size)
    }

    fun serialize(): ByteArray {
        val sb = StringBuilder(HEADER).append('\n')
        for (s in shortcuts) sb.append("S\t").append(esc(s.language)).append('\t').append(esc(s.trigger)).append('\t').append(esc(s.expansion)).append('\n')
        for (w in words) sb.append("W\t").append(esc(w.language)).append('\t').append(esc(w.word)).append('\n')
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    override fun equals(other: Any?): Boolean = other is OwnWords && other.shortcuts == shortcuts && other.words == words
    override fun hashCode(): Int = shortcuts.hashCode() * 31 + words.hashCode()

    /** Why an entry cannot be added. */
    enum class Problem { NO_TRIGGER, BAD_TRIGGER, NO_EXPANSION, BAD_EXPANSION, SECRET, NO_WORD, BAD_WORD, BAD_LANGUAGE, DUPLICATE, FULL }

    companion object {
        /** The language of an entry that is for every language. */
        const val ALL_LANGUAGES = ""
        const val HEADER = "KAON-OWN 1"
        const val MIN_TRIGGER = 2
        const val MAX_TRIGGER = 24
        const val MAX_EXPANSION = 1000
        const val MAX_SHORTCUTS = 500
        const val MAX_WORDS = 2000

        /** The largest file read: far more than the limits above need. */
        const val MAX_FILE_BYTES = 2_000_000

        val EMPTY = OwnWords(emptyList(), emptyList())

        private val LANGUAGE = Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})?")

        /** The entries that keep every rule, in order; of two for the same trigger (or word) and language the first stays. */
        fun of(shortcuts: List<TextShortcut>, words: List<OwnWord>): OwnWords {
            val s = ArrayList<TextShortcut>()
            val seenS = HashSet<Pair<String, String>>()
            for (x in shortcuts) {
                if (s.size >= MAX_SHORTCUTS) break
                if (EMPTY.checkShortcut(x) != null || !seenS.add(x.language to key(x.trigger, x.language))) continue
                s += x.copy(trigger = x.trigger.trim(), expansion = cleanExpansion(x.expansion))
            }
            val w = ArrayList<OwnWord>()
            val seenW = HashSet<Pair<String, String>>()
            for (x in words) {
                if (w.size >= MAX_WORDS) break
                if (EMPTY.checkWord(x) != null || !seenW.add(x.language to wordKey(x.word, x.language))) continue
                w += x.copy(word = x.word.trim())
            }
            return OwnWords(s, w)
        }

        /**
         * A trigger's key: lower case (the same on every phone, whatever its language setting), with the straight apostrophe.
         * In Turkish and Azerbaijani ([language]) the capital "I" is the dotless "ı" and "İ" is "i"; elsewhere "I" is "i".
         */
        fun key(trigger: String, language: String = ALL_LANGUAGES): String = fold(trigger.trim().replace('\u2019', '\''), language)

        /**
         * Lower case by the root rules, with the Turkish capital dotted "İ" as "i" in every language (in the root rules it would
         * be "i" and a combining dot, and match nothing). In Turkish and Azerbaijani the capital "I" is first made "ı", as those
         * languages write it: "IYI" is not "iyi" there. The dotless "ı" stays a letter of its own everywhere.
         */
        private fun fold(s: String, language: String): String {
            val t = if (dotlessI(language)) s.replace('I', '\u0131').replace('\u0130', 'i') else s
            return t.lowercase(Locale.ROOT).replace("i\u0307", "i")
        }

        /** Whether [language] writes the capital of "ı" as "I" (Turkish, Azerbaijani). */
        private fun dotlessI(language: String): Boolean {
            val base = language.substringBefore('-')
            return base == "tr" || base == "az"
        }

        private fun wordKey(word: String, language: String): String = fold(word.trim(), language)

        /** A word as the keyboard composes it: a letter, then letters, marks, digits or apostrophes. */
        fun isTrigger(t: String): Boolean {
            val n = t.codePointCount(0, t.length)
            if (n < MIN_TRIGGER || n > MAX_TRIGGER) return false
            var i = 0
            var first = true
            while (i < t.length) {
                val cp = t.codePointAt(i)
                val ok = if (first) Character.isLetter(cp) else Character.isLetterOrDigit(cp) || cp == '\''.code || cp == 0x2019 ||
                    Character.getType(cp) == Character.NON_SPACING_MARK.toInt() || Character.getType(cp) == Character.COMBINING_SPACING_MARK.toInt()
                if (!ok) return false
                first = false
                i += Character.charCount(cp)
            }
            return true
        }

        private fun isLanguage(l: String): Boolean = l == ALL_LANGUAGES || LANGUAGE.matches(l)

        /** An expansion as kept: line breaks made plain, and no spaces or breaks at its ends. */
        private fun cleanExpansion(e: String): String = e.replace("\r\n", "\n").replace('\r', '\n').trim()

        /** Reads what [serialize] wrote. Throws [IllegalArgumentException] for a file that is not this format at all. */
        fun parse(bytes: ByteArray): OwnWords {
            require(bytes.size <= MAX_FILE_BYTES) { "too large" }
            val lines = String(bytes, Charsets.UTF_8).split('\n')
            require(lines.firstOrNull()?.trimEnd('\r') == HEADER) { "not a Kaon own-words file" }
            val shortcuts = ArrayList<TextShortcut>()
            val words = ArrayList<OwnWord>()
            for (raw in lines.drop(1)) {
                val f = raw.trimEnd('\r').split('\t')
                when {
                    f.size == 4 && f[0] == "S" -> shortcuts += TextShortcut(unesc(f[2]), unesc(f[3]), unesc(f[1]))
                    f.size == 3 && f[0] == "W" -> words += OwnWord(unesc(f[2]), unesc(f[1]))
                }
            }
            return of(shortcuts, words)
        }

        private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

        private fun unesc(s: String): String {
            if (s.indexOf('\\') < 0) return s
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        't' -> sb.append('\t')
                        'n' -> sb.append('\n')
                        else -> sb.append(s[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}
