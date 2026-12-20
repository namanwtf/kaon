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

    /** Small words that are never meant twice in a row (not "on" or "in": "turn it on on Monday", "plug it in in the kitchen"). */
    val DOUBLED: Set<String> = setOf(
        "the", "a", "an", "to", "of", "at", "for", "with", "from", "by", "and", "or", "my", "your", "his", "our",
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

    /** Words said letter by letter, or two ways, in small letters too ("a url", "a uk number", "a ufo", "an mri", "a faq"): not judged. */
    private val SPELLED_OUT = setOf("url", "urls", "uk", "ufo", "ufos", "usb", "usa", "uv", "ui", "ux", "uri", "uris", "uae", "ucla", "utc", "un", "uber", "mri", "mba", "fbi", "faq", "sql")

    /** Words in "h" whose "h" is silent: "an hour". */
    private val SILENT_H = listOf("hour", "honest", "honor", "honour", "heir")

    /**
     * Whether [word] starts with a vowel sound: true ("apple", "hour", "umbrella"), false ("car", "university", "one", "euro"),
     * or null where the rule does not judge (a word in capitals, a single letter, a number, a filler, a word in "x", a word in
     * "h" whose "h" may be said or not, a word said letter by letter: "url", "uk", "ufo", "mri").
     */
    fun vowelSound(word: String): Boolean? {
        if (word.length < 2 || word.any { it.isDigit() } || !word.all { it.isLetter() || it == '\'' || it == '’' }) return null
        if (word.count { it.isUpperCase() } >= 2) return null // an acronym or a word in capitals
        val w = word.lowercase(Locale.ROOT)
        if (w in FILLERS || w in SPELLED_OUT) return null
        if (w.none { it in "aeiouy" }) return null // said letter by letter: "mri", "nba", "html"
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
    private val YOURE_NEXT = setOf("not", "so", "the", "a", "an", "gonna", "kidding", "joking", "too", "such")

    /** After "their" these mean "they're" (not "really", "always", "never": "their really cute dog"). */
    private val THEYRE_NEXT = setOf("gonna", "not", "so")

    /**
     * Words that never follow "I'll", "he'll", "I'd" and the other contractions with a verb: a word after them says the plain
     * word was meant ("think ill of me", "if id is null", "hell exists"); so does a word in -ing ("shell scripting").
     */
    private val NOT_AFTER_CONTRACTION = setOf(
        "is", "was", "are", "were", "has", "does", "isn't", "wasn't", "doesn't", "of", "exists", "fails", "works", "and", "or",
        "number", "card", "script", "scripts",
    )

    /** Words of [NOT_AFTER_CONTRACTION] that are verbs too ("I'll number them"): not used by [contractionRuledOutStrictly]. */
    private val ALSO_VERBS = setOf("number", "card", "script")

    /** Words of [NOT_AFTER_CONTRACTION] that follow a "be" contraction ("we're of the same mind"): not for we're, you're, they're. */
    private val BE_TAKES = setOf("of", "and", "or")

    /**
     * Words of [NOT_AFTER_HELL] that may follow "he'll" ("he'll no longer", "he'll no doubt"): only a sentence's end right after
     * them says "hell" ("hell no."), and the strict rule judges the word after before anything follows it, so it leaves them out.
     */
    private val HELL_ONLY_AT_THE_END = setOf("no", "yes")

    /** Words that never follow "he'll": "so hell yeah", "and then hell broke loose". */
    private val NOT_AFTER_HELL = setOf("yeah", "yes", "no", "nah", "broke", "breaks", "freezes", "froze")

    /** Participles in -n that never follow a will contraction: "now well known", "a well done steak". */
    private val PARTICIPLES_N = setOf(
        "known", "shown", "grown", "drawn", "thrown", "flown", "blown", "sown", "done", "given", "taken", "written", "broken",
        "eaten", "beaten", "forgotten", "chosen", "driven", "hidden", "stolen", "frozen", "spoken", "woken", "proven", "ridden",
        "worn", "torn", "sworn", "born", "made", "paid", "said", "kept", "spent", "built", "meant", "sent", "thought",
    )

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
                if (pairs && !partOfAWord(text, w.start, w.end)) {
                    val p = prev(i)
                    val want = ContextPairs.wanted(w.text, p)
                    if (want != null && want != low && w.text.count { it.isUpperCase() } <= 1 && !nextSaysPlain(want, next(i))) {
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

    /**
     * The pairs by the sentence of German and French ([ContextPairs.appliesMore], "Also das/dass, a/à and the like"): each word of a
     * pair of [language] that the word right before (spaces only between) asks to be the other word of its pair, as a finding.
     * Not after a word joined to the one before it by a hyphen ("dit-il à"), nor for a word in capitals or one joined to more
     * of a word ("est-ce"); the word after is not read. A word with an apostrophe ("m'a") is given with the curly one where
     * the text has only curly ones ("qu’il m’a"). Empty for any other language.
     */
    fun checkPairs(text: CharSequence, words: List<Word>, language: String): List<Finding> {
        if (!ContextPairs.appliesMore(language)) return emptyList()
        val curly = text.indexOf('\u2019') >= 0 && text.indexOf('\'') < 0
        val out = ArrayList<Finding>()
        for ((i, w) in words.withIndex()) {
            if (i == 0 || !w.joined || w.text.any { it.isUpperCase() } || partOfAWord(text, w.start, w.end)) continue
            val p = words[i - 1]
            if (p.start > 0 && text[p.start - 1].let { it == '-' || it == '‐' }) continue
            val want = ContextPairs.wanted(w.text, p.text, language) ?: continue
            if (want == LightGrammar.clean(w.text)) continue
            out += Finding(i, i, if (curly) want.replace('\'', '\u2019') else want, "pair")
        }
        return out
    }

    /** True if [want], a contraction, cannot stand before [next] (the word after, joined by spaces), so the plain word was meant. */
    private fun nextSaysPlain(want: String, next: Word?): Boolean = next != null && contractionRuledOutBy(want, next.text)

    /**
     * True if [want], a contraction ("he'll", lower case, straight apostrophe), cannot stand before [next], the word right after
     * it (joined by spaces): the plain word ("hell") was meant. The spell checker's rule, also used by the keyboard to put back
     * a swiped word the word after rules out ("Let the next word fix a swiped pair").
     */
    fun contractionRuledOutBy(want: String, next: String): Boolean {
        if ('\'' !in want) return false
        val n = LightGrammar.clean(next)
        // "we'll going" is never right, "we're going" is: only a will / would contraction is ruled out by an -ing word
        val will = want.endsWith("'ll")
        val willOrWould = will || want.endsWith("'d")
        if (n in NOT_AFTER_CONTRACTION || (willOrWould && n.length > 4 && n.endsWith("ing"))) return true
        if (want == "he'll" && n in NOT_AFTER_HELL) return true
        // "well worth it", "well maintained", "well known": a will contraction takes a verb, never "worth" or a participle
        // (not "I'd": "I'd tried", "I'd known" are right; nor "-eed": "we'll need")
        return will && (n == "worth" || n in PARTICIPLES_N || (n.length > 4 && n.endsWith("ed") && !n.endsWith("eed")))
    }

    /**
     * The strict form of [contractionRuledOutBy], for the keyboard putting back a swiped word by the word after it ("Let the next
     * word fix a swiped pair"), where a wrong call changes a right word: only words on the fixed lists, never a word by its
     * ending ("I'll bring", "she'll string", "we'll embed" are right), and not the nouns that are also verbs ("I'll number them",
     * "I'll script it"), not "of", "and", "or" after a "be" contraction ("we're of help"), nor "no", "yes" after "he'll" ("he'll no
     * longer"). "think I'll of me", "think he'll exists", "so he'll yeah", "now we'll known".
     */
    fun contractionRuledOutStrictly(want: String, next: String): Boolean {
        if ('\'' !in want) return false
        val n = LightGrammar.clean(next)
        // a "be" contraction takes "of", "and", "or" ("we're of help", "glad we're of use", "you're and always will be")
        val be = want.endsWith("'re")
        if (n in NOT_AFTER_CONTRACTION && n !in ALSO_VERBS && !(be && n in BE_TAKES)) return true
        // "he'll no longer", "he'll no doubt": not "no" or "yes", which only say "hell" at a sentence's end ("hell no.")
        if (want == "he'll" && n in NOT_AFTER_HELL && n !in HELL_ONLY_AT_THE_END) return true
        return want.endsWith("'ll") && (n == "worth" || n in PARTICIPLES_N)
    }

    /** "your" / "their" / "there" / "to" by the word after them. */
    private fun nextWordPair(i: Int, words: List<Word>, text: CharSequence): Finding? {
        val w = words[i]
        if (w.text.count { it.isUpperCase() } > 1) return null
        val low = LightGrammar.clean(w.text)
        val nx = if (i + 1 < words.size && words[i + 1].joined) words[i + 1] else null
        // the word after is the start of a compound: "their so-called experts", "your A-game"
        if (nx != null && partOfAWord(text, nx.start, nx.end)) return null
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
                if (nlow in THEYRE_NEXT) return Finding(i, i, sameCase(w.text, "they're"), "pair")
            }
            "to" -> {
                // only "Me to!" on its own and "love you to" / "miss you to" at the end of a sentence: "too" ("Do you want me
                // to?", "I told you to." are right)
                val prevLow = if (i > 0 && w.joined) LightGrammar.clean(words[i - 1].text) else null
                val end = endsSentenceAfter(text, w.end, if (i + 1 < words.size) words[i + 1].start else text.length)
                if (!end) return null
                val meAlone = prevLow == "me" && !words[i - 1].joined && sentenceStartsAt(text, words[i - 1].start)
                val loveYou = prevLow == "you" && words[i - 1].joined && LightGrammar.clean(words[i - 2].text) in setOf("love", "miss")
                if (meAlone || loveYou) return Finding(i, i, sameCase(w.text, "too"), "pair")
            }
        }
        return null
    }

    /** True if nothing but spaces and quotes stands before [at] since the start of the text or the last mark that ends a sentence. */
    private fun sentenceStartsAt(text: CharSequence, at: Int): Boolean {
        var k = at - 1
        while (k >= 0) {
            val c = text[k]
            if (c == '.' || c == '!' || c == '?' || c == '…' || c == '\n') return true
            if (!c.isWhitespace() && c !in "\"'(“‘") return false
            k--
        }
        return true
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
