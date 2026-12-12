package io.github.namanwtf.kaon.prediction

import java.util.Locale

/**
 * "Light grammar fixes": a few English mistakes that a rule can see with almost no doubt, from the words around them. Pure
 * rules on fixed word lists, nothing learned is read; English only. Off (the setting), none of this is read and the keyboard
 * and the spell checker work exactly as 0.1.30.
 *
 *  * "a" / "an" by the sound of the next word ("an apple", "a car"; "an hour", "an honest", "a university", "a one", "a
 *    European", "a eulogy"). A word in capitals (an acronym: "an FBI agent", "a NASA engineer"), a single letter, a number,
 *    a word in "h" that is not silent ("an historic" is accepted) and "a" after "plan", "type", "vitamin" and the like are left
 *    alone;
 *  * a small word typed twice ("the the", "to to"), only among [DOUBLED] ("had had", "that that", "bye bye", "so so" are
 *    words);
 *  * "should of", "could of", "would of", "must of", "might of" -> "have" (not before "course": "I could of course");
 *  * "i" on its own, and "i'm", "i'll", "i've", "i'd" -> "I", "I'm"... (not after "for", "int", "let" and the like, nor
 *    before a mark: "i)", "i.");
 *  * "alot" -> "a lot".
 *
 * The keyboard uses only what it can see as a word is typed (the word before): "alot" becomes "a lot" on space, and "have"
 * is offered first for an "of" typed after "should"; the spell checker sees the whole sentence ([SentenceCheck]).
 */
object LightGrammar {

    /** Small words that are never meant twice in a row. */
    val DOUBLED: Set<String> = setOf(
        "the", "a", "an", "to", "of", "in", "on", "at", "for", "with", "from", "by", "and", "or", "my", "your", "his", "our",
        "their", "its", "you",
    )

    /** The modal verbs after which "of" is "have" ("should of" -> "should have"). */
    val MODALS: Set<String> = setOf(
        "should", "could", "would", "must", "might", "shouldn't", "couldn't", "wouldn't", "mustn't", "shouldnt", "couldnt", "wouldnt",
    )

    /** Words after which "a" is a name or a letter, not the article ("plan a", "vitamin a", "type a"). */
    private val NOT_ARTICLE_AFTER = setOf(
        "vitamin", "type", "plan", "grade", "part", "section", "class", "option", "group", "row", "column", "appendix", "exhibit",
        "item", "point", "team", "side", "letter", "list", "category", "level", "tier", "size", "block", "building", "gate",
        "terminal", "platform", "line", "route", "model", "series", "version", "figure", "table", "chapter", "step", "phase",
        "round", "track", "page", "form", "unit", "division", "league", "zone", "region", "lot", "box", "cell", "key", "button",
    )

    /** Words after which "i" is a letter or a name in code, not the pronoun ("for i in", "int i", "the i"). */
    private val NOT_PRONOUN_AFTER = setOf(
        "for", "int", "let", "var", "val", "the", "letter", "an", "a", "vitamin", "type", "plan", "part", "section", "index",
        "variable", "appendix", "column", "row", "of", "each", "dot", "and/or", "where", "with",
    )

    /** Interjections that may follow an article ("a uh problem"). */
    private val FILLERS = setOf("uh", "um", "umm", "uhh", "uhm", "er", "erm", "eh", "ah", "oh")

    /** Words in "h" whose "h" is silent: "an hour". */
    private val SILENT_H = listOf("hour", "honest", "honor", "honour", "heir")

    /**
     * Whether [word] starts with a vowel sound: true ("apple", "hour", "umbrella"), false ("car", "university", "one", "euro"),
     * or null where the rule does not judge (a word in capitals, a single letter, a number, a filler, a word in "x", a word in
     * "h" whose "h" may be said or not).
     */
    fun vowelSound(word: String): Boolean? {
        if (word.length < 2 || word.any { it.isDigit() } || !word.all { it.isLetter() || it == '\'' || it == '’' }) return null
        if (word.count { it.isUpperCase() } >= 2) return null // an acronym or a word in capitals
        val w = word.lowercase(Locale.ROOT)
        if (w in FILLERS) return null
        if (SILENT_H.any { w.startsWith(it) }) return true
        val c = w[0]
        if (c == 'h' || c == 'x') return null
        if (w == "one" || w == "once" || w == "ones") return false
        if (w.startsWith("eu") || w.startsWith("ewe")) return false
        if (c == 'u') {
            if (w.startsWith("uni")) return w.startsWith("unin") || w.startsWith("unim") || w.startsWith("unid")
            if (w.startsWith("unanim") || w.startsWith("ukulele") || w.startsWith("ukrain") || w.startsWith("ubiq") || w.startsWith("uvul")) return false
            if (w.length >= 3 && w[1] in "srt" && w[2] in "aeiouy") return false // "use", "usual", "urine", "utility"
            return true
        }
        return c in "aeio"
    }

    /** The article [vowelSound] asks for before [word] ("a" / "an"), or null where it does not judge. */
    fun articleFor(word: String): String? = when (vowelSound(word)) {
        true -> "an"
        false -> "a"
        null -> null
    }

    /** True if [w] (as written) is "i" or one of its contractions in small letters ("i", "i'm", "i'll", "i've", "i'd"). */
    fun isSmallI(w: String): Boolean {
        val t = w.replace('’', '\'')
        return t == "i" || t == "i'm" || t == "i'll" || t == "i've" || t == "i'd"
    }

    /** The capital form of [isSmallI]'s words: "I", "I'm". */
    fun capitalI(w: String): String = "I" + w.substring(1)

    /** True if "of" typed after [previous] (as written) is "have": a modal verb ([MODALS]). */
    fun haveAfter(previous: String?): Boolean = previous != null && clean(previous) in MODALS

    /** True if [w] is the word "alot" (any case). */
    fun isALot(w: String): Boolean = clean(w) == "alot"

    /** "a lot" in the case of [w] ("Alot" -> "A lot"). */
    fun aLot(w: String): String = if (w.firstOrNull()?.isUpperCase() == true) "A lot" else "a lot"

    /** True if "a" is not the article after [previous] (cleaned): "plan a", "vitamin a". */
    fun notArticleAfter(previous: String?): Boolean = previous != null && previous in NOT_ARTICLE_AFTER

    /** True if "i" is not the pronoun after [previous] (cleaned): "for i", "int i". */
    fun notPronounAfter(previous: String?): Boolean = previous != null && previous in NOT_PRONOUN_AFTER

    fun clean(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}

/**
 * The sentence-level checks of the spell checker: [ContextPairs] (with "Fix it's/its-like pairs by the sentence") and
 * [LightGrammar] (with "Light grammar fixes") over the words of one text, each mistake with the words it covers and what
 * should stand there. English text only (the caller asks only for it); pure, no dictionary but what [isWord] says.
 */
object SentenceCheck {

    /**
     * One word of the text: [text] as written, its place ([start], [end]) and [joined] (only spaces part it from the word
     * before; false for the first word, after a mark or a new sentence).
     */
    class Word(val text: String, val start: Int, val end: Int, val joined: Boolean)

    /** What the rules found: the words [from] to [to] (indexes into the words, inclusive) should read [replacement]. */
    class Finding(val from: Int, val to: Int, val replacement: String, val rule: String) {
        override fun toString(): String = "$from..$to -> '$replacement' ($rule)"
    }

    /** After "your" one of these means "you're" ("your welcome" only at the end or before a mark, see [check]). */
    private val YOURE_NEXT = setOf("not", "so", "the", "a", "an", "gonna", "kidding", "joking", "really", "too", "such", "always", "never")

    /** After "welcome" these keep "your welcome" a "you're welcome" ("your welcome to join", "your welcome bro"). */
    private val WELCOME_NEXT = setOf("to", "bro", "man", "dude", "buddy", "guys", "babe", "dear", "lol", "haha", "mate", "sir", "again")

    /**
     * The mistakes in [words] (the words of one text, in order; [text] is the text itself, for what stands between them):
     * [pairs] the pairs by the sentence, [grammar] the light grammar. [isWord] says whether a word is in the English
     * dictionary (an article is judged only before one). Each word is in at most one finding.
     */
    fun check(text: CharSequence, words: List<Word>, isWord: (String) -> Boolean, pairs: Boolean, grammar: Boolean): List<Finding> {
        if (!pairs && !grammar) return emptyList()
        val out = ArrayList<Finding>()
        var i = 0
        val n = words.size
        fun prev(k: Int): String? = if (k > 0 && words[k].joined) words[k - 1].text else null
        fun next(k: Int): Word? = if (k + 1 < n && words[k + 1].joined) words[k + 1] else null
        while (i < n) {
            val w = words[i]
            val low = LightGrammar.clean(w.text)
            val found: Finding? = run {
                if (grammar) {
                    // a small word typed twice: the two words become one
                    val nx = next(i)
                    if (nx != null && low in LightGrammar.DOUBLED && LightGrammar.clean(nx.text) == low && w.text.length == nx.text.length &&
                        onlySpaces(text, w.end, nx.start) && !partOfAWord(text, w.start, nx.end)
                    ) return@run Finding(i, i + 1, w.text, "doubled")
                    if (low == "a" || low == "an") articleFinding(i, words, isWord)?.let { return@run it }
                    if (low == "of" && LightGrammar.haveAfter(prev(i))) {
                        val after = next(i)
                        if (after != null && LightGrammar.clean(after.text) != "course") return@run Finding(i, i, sameCase(w.text, "have"), "have")
                    }
                    if (LightGrammar.isSmallI(w.text) && smallIIsPronoun(text, i, words, isWord)) return@run Finding(i, i, LightGrammar.capitalI(w.text), "capital-i")
                    if (LightGrammar.isALot(w.text) && w.text.count { it.isUpperCase() } <= 1) return@run Finding(i, i, LightGrammar.aLot(w.text), "a-lot")
                }
                if (pairs) {
                    val p = prev(i)
                    val want = ContextPairs.wanted(w.text, p)
                    if (want != null && want != low && w.text.count { it.isUpperCase() } <= 1) {
                        return@run Finding(i, i, sameCase(w.text, MissingApostrophes.shown(want)), "pair")
                    }
                    nextWordPair(i, words, text)?.let { return@run it }
                }
                null
            }
            if (found != null) {
                out += found
                i = found.to + 1
            } else {
                i++
            }
        }
        return out
    }

    /** "your" / "their" / "there" / "to" by the word after them. */
    private fun nextWordPair(i: Int, words: List<Word>, text: CharSequence): Finding? {
        val w = words[i]
        if (w.text.count { it.isUpperCase() } > 1) return null
        val low = LightGrammar.clean(w.text)
        val nx = if (i + 1 < words.size && words[i + 1].joined) words[i + 1] else null
        val nlow = nx?.let { LightGrammar.clean(it.text) }
        when (low) {
            "your" -> {
                if (nlow == null) return null
                if (nlow in YOURE_NEXT) return Finding(i, i, sameCase(w.text, "you're"), "pair")
                if (nlow == "welcome") {
                    val after = if (i + 2 < words.size && words[i + 2].joined) LightGrammar.clean(words[i + 2].text) else null
                    if (after == null || after in WELCOME_NEXT) return Finding(i, i, sameCase(w.text, "you're"), "pair")
                }
            }
            "their" -> {
                if (nlow in setOf("is", "are", "was", "were")) return Finding(i, i, sameCase(w.text, "there"), "pair")
                if (nlow in setOf("gonna", "not", "so", "really", "always", "never")) return Finding(i, i, sameCase(w.text, "they're"), "pair")
            }
            "to" -> {
                // "me to!", "love you to." at the end of a sentence: "too"
                val prevLow = if (i > 0 && w.joined) LightGrammar.clean(words[i - 1].text) else null
                if (prevLow == "me" || prevLow == "you") {
                    val end = endsSentenceAfter(text, w.end, if (i + 1 < words.size) words[i + 1].start else text.length)
                    if (end) return Finding(i, i, sameCase(w.text, "too"), "pair")
                }
            }
        }
        return null
    }

    /** True if the text from [from] to [to] (between a word and the next, or the end) closes a sentence: a mark or the end. */
    private fun endsSentenceAfter(text: CharSequence, from: Int, to: Int): Boolean {
        var k = from
        var mark = false
        while (k < to && k < text.length) {
            val c = text[k]
            if (c == '.' || c == '!' || c == '?' || c == '…') mark = true else if (!c.isWhitespace() && c !in "\"')”’") return false
            k++
        }
        return mark || to >= text.length
    }

    /** "a" or "an" at [i] that does not fit the next word's sound. */
    private fun articleFinding(i: Int, words: List<Word>, isWord: (String) -> Boolean): Finding? {
        val w = words[i]
        val low = LightGrammar.clean(w.text)
        // the article as written in small letters, or capitalised at the start of a sentence ("A" in the middle is a name: "Plan A")
        val capital = w.text[0].isUpperCase()
        if (w.text.length > 1 && w.text.substring(1).any { it.isUpperCase() }) return null
        if (capital && w.joined) return null
        if (i + 1 >= words.size || !words[i + 1].joined) return null
        if (w.joined && LightGrammar.notArticleAfter(LightGrammar.clean(words[i - 1].text))) return null
        val nextWord = words[i + 1].text
        if (!isWord(nextWord)) return null
        val want = LightGrammar.articleFor(nextWord) ?: return null
        if (want == low) return null
        return Finding(i, i, sameCase(w.text, want), "article")
    }

    /** True if the small "i" at [i] is the pronoun: before a word (not a mark, not code) and not after "for", "int"... */
    private fun smallIIsPronoun(text: CharSequence, i: Int, words: List<Word>, isWord: (String) -> Boolean): Boolean {
        val w = words[i]
        if (w.start > 0 && !text[w.start - 1].isWhitespace()) return false
        if (w.joined && LightGrammar.notPronounAfter(LightGrammar.clean(words[i - 1].text))) return false
        if (w.text.length > 1) return true // "i'm", "i'll": never a letter
        if (w.end < text.length && !text[w.end].isWhitespace()) return false // "i)", "i.", "i=0"
        val nx = if (i + 1 < words.size && words[i + 1].joined) words[i + 1] else return false
        return isWord(nx.text)
    }

    /** True if the text from [from] to [to] is joined to more of a word ("in in-house", "the the's"). */
    private fun partOfAWord(text: CharSequence, from: Int, to: Int): Boolean {
        fun joins(c: Char) = c.isLetterOrDigit() || c == '-' || c == '\'' || c == '’' || c == '_'
        return (from > 0 && joins(text[from - 1])) || (to < text.length && joins(text[to]))
    }

    private fun onlySpaces(text: CharSequence, from: Int, to: Int): Boolean {
        if (to - from != 1) return false
        return text[from] == ' '
    }

    /** [replacement] in the case of [original]: capitalised if it was ("Your" -> "You're"); "I" forms as they are. */
    fun sameCase(original: String, replacement: String): String {
        if (replacement.startsWith("I'") || replacement == "I") return replacement
        // the capital of "I'll", "I'd" is the pronoun's, not the sentence's: "I'd" -> "id"
        if (original.startsWith("I'") || original.startsWith("I’")) return replacement
        return if (original.firstOrNull()?.isUpperCase() == true) replacement.replaceFirstChar { it.uppercaseChar() } else replacement
    }
}
