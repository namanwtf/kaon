package io.github.namanwtf.kaon.ime

/** Small text helpers shared by the typing logic. Pure. */
object TextUtil {
    const val SENTENCE_END = ".!?…。।؟"

    /** Closing punctuation that eats the automatically inserted space before it. */
    const val SMART_CLOSERS = ".,!?;:)]}%…।؟،؛。"

    /** Closing punctuation French typography puts a space before: "Bonjour !", "Quoi ?", "ceci ; cela", "voici :". */
    const val FRENCH_SPACE_BEFORE = "!?;:"

    /**
     * Whether smart punctuation keeps the automatic space before [ch] in the language of [locale] (a tag such as "fr-FR"):
     * true for [FRENCH_SPACE_BEFORE] in French, false everywhere else.
     */
    fun keepsSpaceBefore(locale: String, ch: Char): Boolean {
        if (FRENCH_SPACE_BEFORE.indexOf(ch) < 0) return false
        return locale.equals("fr", ignoreCase = true) || locale.startsWith("fr-", ignoreCase = true) || locale.startsWith("fr_", ignoreCase = true)
    }

    /** Punctuation after which the next word gets its space back (see [InputLogic]). */
    const val SPACE_AFTER = ".,!?;:।؟،؛"

    /** Characters that may follow a word and still allow ". " by double space. */
    const val PERIOD_AFTER = ")]}'\"%’”"

    /** Characters before which a pending space is inserted. */
    const val OPENERS = "([{\"“‘¿¡"

    fun isApostrophe(cp: Int) = cp == '\''.code || cp == 0x2019

    /** The Catalan middle dot of "l·l" (col·legi): a word character inside a word, like an apostrophe. */
    fun isMiddleDot(cp: Int) = cp == 0x00B7

    fun isLetterOrMark(cp: Int): Boolean {
        if (Character.isLetter(cp)) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    /**
     * Whether code point [cp] belongs to a word. Digits, apostrophes and the middle dot only count inside a word
     * ([inWord] = a word is being typed), so "123" and "'quoted'" do not start composing but "don't" and "abc1" stay whole.
     */
    fun isWordCodePoint(cp: Int, inWord: Boolean): Boolean {
        if (isLetterOrMark(cp)) return true
        if (!inWord) return false
        return Character.isDigit(cp) || isApostrophe(cp) || isMiddleDot(cp)
    }

    /**
     * True if [text] is a zero-width non-joiner or joiner (U+200C, U+200D), which the Indic InScript layouts added after
     * 0.1.30 offer on a long press of the virama: typed inside a word it stays part of the word (ক্‌ষ is one word, not two).
     * No layout of 0.1.30 has a key for either.
     */
    fun isJoiner(text: String): Boolean = text == "\u200C" || text == "\u200D"

    private fun isJoinerCodePoint(cp: Int): Boolean = cp == 0x200C || cp == 0x200D

    /** True if [word] holds a zero-width non-joiner or joiner (see [isJoiner]). */
    fun hasJoiner(word: CharSequence): Boolean = word.any { it == '\u200C' || it == '\u200D' }

    /** True if [text] is exactly one word character (see [isWordCodePoint]). Longer strings never are. */
    fun isWordText(text: String, inWord: Boolean): Boolean {
        if (text.isEmpty()) return false
        val cp = text.codePointAt(0)
        if (Character.charCount(cp) != text.length) return false
        return isWordCodePoint(cp, inWord)
    }

    /**
     * Characters that join a word to the token before it: the "gmail" of john@gmail.com, the "ms" of 5ms, the "tag" of #tag,
     * the "app" of kaon.app, a path, a snake_case name, a compound. A word typed right after one is a piece of a larger token,
     * not a free word, so it is not auto-corrected (which includes forcing the dictionary's capitals on it: "gmail" stays
     * "gmail"). The automatic shift for a sentence start is a separate matter and is not touched.
     */
    const val TOKEN_JOINERS = "@#/\\_.-:&+=~"

    /**
     * Whether the word of [wordLength] characters at the end of [before] is glued to the token before it: the character
     * right before it is a digit or one of [TOKEN_JOINERS]. False when the word starts the text.
     */
    fun gluedToToken(before: CharSequence, wordLength: Int): Boolean {
        val i = before.length - wordLength - 1
        if (i < 0) return false
        val c = before[i]
        return c.isDigit() || TOKEN_JOINERS.indexOf(c) >= 0
    }

    private val SNAKE = Regex("[A-Za-z0-9_]_[A-Za-z0-9_]")
    /** camelCase: a lower-case start (two letters at least) and a capital inside, at the start of a name: "getUser", "obj.fooBar". Not "YouTube", "WhatsApp", "iPhone", "macOS". */
    private val CAMEL = Regex("(?<![A-Za-z])[a-z]{2,}[A-Z][a-z]")
    private val CALL = Regex("[A-Za-z0-9_]\\.[A-Za-z_][A-Za-z0-9_]*\\(")
    private val WINDOWS_PATH = Regex("^[A-Za-z]:\\\\")
    private val FILE_NAME = Regex("^[A-Za-z0-9_-]+\\.(txt|md|kt|kts|java|py|js|ts|tsx|jsx|json|xml|html|css|scss|sh|yml|yaml|toml|csv|cpp|hpp|rs|go|rb|php|sql|gradle|c|h)$")
    private val CODE_SYMBOLS = listOf("::", "->", "=>", "==", "!=", "&&", "||", "()", "[]", "{}", "</", "/>", "+=", "-=", "<=", ">=", "`", "\${")

    /**
     * Whether the text just before the word being typed (the word of [wordLength] characters at the end of [before]) looks
     * like source code or a command line rather than prose: one of the two whitespace-separated pieces before it, on the same
     * line, is a snake_case or camelCase name, a call or path or file name, a flag (`--force`), a shell variable, or contains an
     * operator such as `==`, `->`, `::` or `&&`. Such text is full of words that are not words ("kubectl", "my_var") and
     * correcting the next word as prose does more harm than good, so the keyboard does not auto-correct there. Looks at the
     * last 64 characters or so; ordinary prose, e-mail addresses and web addresses do not count.
     */
    fun looksLikeCode(before: CharSequence, wordLength: Int): Boolean {
        var end = before.length - wordLength
        if (end <= 0) return false
        var tokens = 0
        while (end > 0 && tokens < 2) {
            // skip the whitespace between tokens; a line break ends the search: the line above is another matter
            while (end > 0 && before[end - 1].isWhitespace()) {
                if (before[end - 1] == '\n') return false
                end--
            }
            if (end == 0) return false
            var start = end
            while (start > 0 && !before[start - 1].isWhitespace()) start--
            if (isCodeToken(before.subSequence(start, end))) return true
            end = start
            tokens++
        }
        return false
    }

    /**
     * A path without a leading slash ("src/main/kotlin/App"): three slashes, or two with a part that has a dot, an underscore,
     * a hyphen or a digit. Two plain lower-case words around two slashes are prose ("yes/no/maybe", "a/b/c").
     */
    private fun looksLikeRelativePath(s: String): Boolean {
        val slashes = s.count { it == '/' }
        if (slashes < 2 || s.none { it.isLetter() }) return false
        if (slashes >= 3) return true
        return s.any { it == '.' || it == '_' || it == '-' || it.isDigit() }
    }

    private fun isCodeToken(t: CharSequence): Boolean {
        if (t.isEmpty()) return false
        val s = t.toString()
        if (s.contains("://") || s.startsWith("www.") || s.indexOf('@') > 0) return false // an address in a sentence
        if (SNAKE.containsMatchIn(s) || CAMEL.containsMatchIn(s) || CALL.containsMatchIn(s)) return true
        if (s == "=" || CODE_SYMBOLS.any { s.contains(it) }) return true
        if (s.length > 2 && (s.startsWith("/") || s.startsWith("~/") || s.startsWith("./") || s.startsWith("../")) && s.any { it.isLetter() }) return true
        if (looksLikeRelativePath(s)) return true
        if (WINDOWS_PATH.containsMatchIn(s)) return true
        if (s.length > 2 && (s.startsWith("--") && s[2].isLetter())) return true
        if (s.length > 1 && s[0] == '$' && (s[1].isLetter() || s[1] == '{' || s[1] == '(')) return true
        return FILE_NAME.matches(s)
    }

    /**
     * Whether the word of [wordLength] characters at the end of [before] continues a word: the character right before it is
     * a letter or a mark ("ing" typed right after "work"). An apostrophe does not count: before a word it is an opening quote.
     */
    fun continuesWord(before: CharSequence, wordLength: Int): Boolean {
        val end = before.length - wordLength
        if (end <= 0) return false
        return endsInWord(before, end)
    }

    /**
     * Whether the text up to [end] ends in a letter, or in combining marks that belong to a letter (the vowel signs that end
     * most Hindi words are marks). Emoji presentation marks (variation selectors U+FE0E/U+FE0F, the keycap U+20E3) never
     * count, so "love you \u2764\uFE0F" does not end in a word, and a mark with no letter under it does not either.
     */
    fun endsInWord(before: CharSequence, end: Int): Boolean {
        var i = minOf(end, before.length)
        while (i > 0) {
            val cp = Character.codePointBefore(before, i)
            if (Character.isLetter(cp)) return true
            if (!isCombiningMark(cp) || cp == 0xFE0E || cp == 0xFE0F || cp == 0x20E3) return false
            i -= Character.charCount(cp)
        }
        return false
    }

    private fun isCombiningMark(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    private fun isWordish(cp: Int) = isLetterOrMark(cp) || Character.isDigit(cp) || isApostrophe(cp) || isMiddleDot(cp)

    /**
     * The word at the end of [before] (letters, marks, and digits/apostrophes inside it), at most [max] characters. With
     * [joiners] (the layouts added after 0.1.30 that type them) a zero-width non-joiner or joiner between two letters is part
     * of the word (ক্‌ষ is one word); without, as in 0.1.30, it ends the word.
     */
    fun trailingWord(before: CharSequence, max: Int = 48, joiners: Boolean = false): String {
        var i = before.length
        while (i > 0 && before.length - i < max) {
            val cp = Character.codePointBefore(before, i)
            if (!isWordish(cp)) {
                // a joiner inside the word: a letter (or mark) after it, already taken, and one before it
                val inside = joiners && isJoinerCodePoint(cp) && i < before.length && i - 1 > 0 &&
                    isLetterOrMark(Character.codePointBefore(before, i - 1))
                if (!inside) break
            }
            i -= Character.charCount(cp)
        }
        // a word starts with a letter
        while (i < before.length && !isLetterOrMark(Character.codePointAt(before, i))) {
            i += Character.charCount(Character.codePointAt(before, i))
        }
        return before.subSequence(i, before.length).toString()
    }

    /** Whether [after], the text right behind the cursor, starts with a letter or digit (the cursor is inside a word). */
    fun startsWithWordChar(after: CharSequence): Boolean =
        after.isNotEmpty() && Character.isLetterOrDigit(Character.codePointAt(after, 0))

    /**
     * The last [n] words before the cursor, oldest first, ignoring the last [skipTail] characters (the composing word).
     * Stops at a sentence end or a line break: words from an earlier sentence are not context. [cutAtStart]: [before] may
     * begin inside a word (the field gave only its last characters), so a word that reaches its start is left out.
     * [acrossSentences]: only a line break stops it (the language of the text before, not its grammar).
     */
    fun previousWords(before: CharSequence, skipTail: Int, n: Int = 2, cutAtStart: Boolean = false, acrossSentences: Boolean = false): List<String> {
        var i = (before.length - skipTail).coerceAtLeast(0)
        val words = ArrayList<String>(n)
        while (words.size < n) {
            var broke = false
            while (i > 0) {
                val cp = Character.codePointBefore(before, i)
                if (isWordish(cp)) break
                if (cp < 0x10000 && ((!acrossSentences && SENTENCE_END.indexOf(cp.toChar()) >= 0) || cp == '\n'.code)) broke = true
                i -= Character.charCount(cp)
            }
            if (i == 0 || broke) break
            val end = i
            while (i > 0) {
                val cp = Character.codePointBefore(before, i)
                if (!isWordish(cp)) break
                i -= Character.charCount(cp)
            }
            if (i == 0 && cutAtStart) break
            words.add(0, before.subSequence(i, end).toString())
        }
        return words
    }

    /**
     * [whole] written the way [typed], its beginning, was typed: "Birthd" and "birthday" give "Birthday", "BIRTHD" gives
     * "BIRTHDAY". Null when [whole] does not begin with [typed] (ignoring case) or is not longer.
     */
    fun completeAsTyped(typed: CharSequence, whole: String): String? {
        if (whole.length <= typed.length || typed.isEmpty() || !whole.regionMatches(0, typed.toString(), 0, typed.length, ignoreCase = true)) return null
        val rest = whole.substring(typed.length)
        val caps = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }
        return typed.toString() + if (caps) rest.uppercase() else rest
    }
}
