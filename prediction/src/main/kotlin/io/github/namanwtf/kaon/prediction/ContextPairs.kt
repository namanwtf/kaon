package io.github.namanwtf.kaon.prediction

import java.util.Locale

/**
 * "Fix it's/its-like pairs by the sentence": words a swipe or a typist mixes up with another word, where the word right before
 * says which one is meant. Pure rules on fixed word lists (no word pairs, nothing learned is read); English only ([applies]).
 * Off (the setting), none of this is read and the keyboard works exactly as 0.1.30. "its" / "it's" has its own rule and setting
 * ([ApostropheTwins]).
 *
 * Each [Pair] lists the words after which each of its two words is meant ([Pair.firstAfter], [Pair.secondAfter]); after any
 * other word, at the start of a sentence and after a comma or any other mark, nothing changes. The lists were written from
 * how the words are used and then cut to what the evaluation sentences and people's swipes showed safe (docs/AUTOCORRECT.md,
 * "Pairs by the sentence"):
 *
 *  * apostrophe twins a stroke cannot tell apart, as "its" / "it's": "were" / "we're" ("you were", "I think we're"), and,
 *    only ever from the plain word to the contraction, "well" / "we'll" ("I hope we'll"), "ill" / "I'll" ("I think I'll"),
 *    "hell" / "he'll", "shell" / "she'll" ("maybe she'll"), "id" / "I'd" ("I guess I'd"): a contraction is never turned into
 *    its plain word, as the word before cannot rule out a new sentence part ("tell her I'll call", "the ticket I'd booked");
 *    and "lose" / "loose", which a stroke cannot tell apart either (the doubled letter is one key): "to lose", "is loose";
 *  * words a typist mixes up: "then" / "than" ("rather than", "and then"), "affect" / "effect" ("the effect", "will affect").
 *
 * Never after an interjection or a particle of chat ("ok", "lol", "yeah", "oh", "hey": no list names one, as people leave
 * out the comma after them), and never across a comma (the word before must be parted from this one by spaces only, which
 * the callers see to).
 */
object ContextPairs {

    /**
     * Two words of a pair ([first], [second]; lower case, straight apostrophe, as the dictionary spells them) and the words
     * right before after which each one is meant. [swipe]: a stroke cannot tell them apart (the same keys).
     */
    class Pair(
        val first: String,
        val second: String,
        val firstAfter: Set<String>,
        val secondAfter: Set<String>,
        val swipe: Boolean,
    ) {
        /** The other word of the pair. */
        fun other(w: String): String = if (w == first) second else first

        /** The word of the pair meant after [previous] (cleaned), or null. */
        fun wantedAfter(previous: String): String? = when (previous) {
            in firstAfter -> first
            in secondAfter -> second
            else -> null
        }
    }

    /** Words that start a sentence part, and chat words that do: a contraction with a subject follows them. */
    private val CLAUSE_START = setOf(
        "think", "hope", "guess", "bet", "sure", "maybe", "hopefully", "probably", "definitely", "surely", "if", "when",
        "whenever", "because", "cause", "cuz", "coz", "cos", "unless", "until", "till", "once", "promise",
    )

    /** The forms of "to be" and the verbs of becoming: an adjective follows them ("was ill", "is loose", "was hell"). */
    private val BE = setOf("is", "was", "are", "were", "be", "been", "being", "am", "it's", "that's", "he's", "she's", "i'm", "you're", "they're", "we're")

    /**
     * Determiners and possessives: a noun or an adjective follows them, never a subject and its verb. Not "her", which is an
     * object as often ("made her lose weight", "tell her I'll call").
     */
    private val DETERMINERS = setOf("the", "a", "an", "my", "your", "his", "their", "our", "its")

    /** Subject pronouns: their verb follows ("you were", "they were", "I lose"). */
    private val SUBJECTS = setOf("i", "you", "he", "she", "it", "we", "they")

    /** Modal and helping verbs, and "to": a verb follows them ("to lose", "will affect", "don't lose"). */
    private val VERB_BEFORE = setOf(
        "to", "will", "would", "could", "can", "can't", "cannot", "don't", "doesn't", "didn't", "won't", "wouldn't", "couldn't",
        "shouldn't", "not", "never", "might", "may", "must", "should", "gonna", "wanna", "gotta",
    )

    /** Words before an adverb "well" as often as before "we'll": "definitely well worth it", "if well maintained". */
    private val WELL_ADVERB_BEFORE = setOf(
        "because", "cause", "cuz", "coz", "cos", "probably", "definitely", "surely", "sure", "if", "when", "whenever", "once",
        "until", "till",
    )

    /** Words before "hell freezes over". */
    private val HELL_IDIOM = setOf("when", "whenever", "until", "till", "unless", "once")

    val PAIRS: List<Pair> = listOf(
        Pair(
            "were", "we're",
            firstAfter = SUBJECTS + setOf("there", "these", "those"),
            // not "when" ("when were you born?"), "sure", "probably", "definitely" ("they sure were"), nor any interjection; not
            // "mean" either ("I mean were you even there?")
            secondAfter = CLAUSE_START - setOf("when", "whenever", "sure", "probably", "definitely", "surely") + setOf("glad", "since"),
            swipe = true,
        ),
        Pair(
            "well", "we'll",
            // never "well" for a "we'll" ("I have a feeling we'll win", "once it's done we'll go"), as for the twins below
            firstAfter = emptySet(),
            // not "because" ("because well idk"), nor the words an adverb "well" follows: "definitely well worth it", "now well
            // known", "if well maintained", "when well rested", "once well established"
            secondAfter = CLAUSE_START - WELL_ADVERB_BEFORE + setOf("then", "tomorrow", "tonight", "later", "soon", "otherwise"),
            swipe = true,
        ),
        Pair(
            "ill", "i'll",
            // never "ill" for an "I'll": "tell her I'll call", "Look I'll do it", "all I know is I'll be there"
            firstAfter = emptySet(),
            // not "if", "when", "probably", "definitely", "surely": "if ill, stay home", "he is probably ill"
            secondAfter = CLAUSE_START - setOf("if", "when", "whenever", "probably", "definitely", "surely") + setOf("then", "now"),
            swipe = true,
        ),
        Pair(
            "hell", "he'll",
            // never "hell" for a "he'll": "the thing is he'll come"
            firstAfter = emptySet(),
            // not "when", "until", "unless", "once" ("when hell freezes over"), nor "if", nor "probably", "definitely", "surely"
            // ("it was probably hell"); not "so" or "then" ("so hell yeah", "and then hell broke loose")
            secondAfter = CLAUSE_START - HELL_IDIOM - setOf("if", "probably", "definitely", "surely") + setOf("now", "know"),
            swipe = true,
        ),
        Pair(
            "shell", "she'll",
            // never "shell" for a "she'll": "told her she'll love it"
            firstAfter = emptySet(),
            // not "if" ("if shell fails") nor "know" ("I know shell scripting")
            secondAfter = CLAUSE_START - setOf("if") + setOf("so", "then", "now"),
            swipe = true,
        ),
        Pair(
            "id", "i'd",
            // never "id" for an "I'd": "told her I'd come", "the ticket I'd booked"
            firstAfter = emptySet(),
            // not "if" or "when": "if id is null", "when id is missing"
            secondAfter = setOf("think", "guess", "knew", "thought", "hope", "so", "said"),
            swipe = true,
        ),
        Pair(
            "lose", "loose",
            // not "always": "my laces are always loose"
            firstAfter = VERB_BEFORE + SUBJECTS - setOf("it", "not"),
            secondAfter = BE + DETERMINERS + setOf(
                "too", "so", "very", "came", "come", "comes", "coming", "broke", "break", "breaks", "breaking", "cut", "let",
                "hang", "set", "turned", "got", "get", "gets", "getting", "fairly", "quite", "bit", "pretty", "of",
            ),
            swipe = true,
        ),
        Pair(
            "then", "than",
            firstAfter = setOf("and", "since", "until", "till", "by", "back", "just", "but", "from", "even", "only"),
            secondAfter = setOf(
                "rather", "other", "more", "less", "fewer", "better", "worse", "bigger", "smaller", "larger", "greater", "older",
                "younger", "faster", "slower", "higher", "lower", "cheaper", "easier", "harder", "longer", "shorter", "taller",
                "stronger", "weaker", "richer", "smarter", "nicer", "sooner",
            ),
            swipe = false,
        ),
        Pair(
            "affect", "effect",
            firstAfter = VERB_BEFORE - setOf("to") + setOf("negatively", "directly", "adversely"),
            secondAfter = DETERMINERS + setOf(
                "no", "side", "positive", "negative", "big", "huge", "little", "any", "greenhouse", "domino", "butterfly", "placebo",
                "ripple", "cumulative", "desired", "opposite", "special", "sound", "net", "adverse", "lasting", "immediate",
                "overall", "combined", "total", "real", "great", "strong", "same", "in", "into", "take", "takes", "took", "taking",
            ),
            swipe = false,
        ),
        Pair(
            "affects", "effects",
            firstAfter = emptySet(),
            secondAfter = DETERMINERS + setOf("side", "positive", "negative", "special", "sound", "adverse", "lasting", "ill", "harmful", "these", "those", "visual"),
            swipe = false,
        ),
    )

    private val BY_WORD: Map<String, Pair> = HashMap<String, Pair>().also { m -> for (p in PAIRS) { m[p.first] = p; m[p.second] = p } }

    /** The pair [word] (any case, either apostrophe) belongs to, or null. */
    fun pairOf(word: String): Pair? = BY_WORD[clean(word)]

    /** True for the dictionary languages the rules are for: English. */
    fun applies(language: String): Boolean = ApostropheTwins.applies(language)

    /**
     * The word of [word]'s pair that the word right before ([previous], as written; null at the start of a sentence or after a
     * mark) asks for, lower case as in [PAIRS], or null (no pair, or the word before says nothing).
     */
    fun wanted(word: String, previous: String?): String? {
        val pair = pairOf(word) ?: return null
        val prev = previous?.let { clean(it) }?.takeIf { it.isNotEmpty() } ?: return null
        return pair.wantedAfter(prev)
    }

    /**
     * [words] (a swipe's, best first, as they are to be shown) with the word the sentence asks for first, where the best one
     * is of a pair a stroke cannot tell apart ([Pair.swipe]), the other word is among [words] and [wanted] after [previous] is
     * that other word. Otherwise [words] itself.
     */
    fun reorder(words: List<String>, previous: String?): List<String> {
        val best = words.firstOrNull() ?: return words
        val pair = pairOf(best) ?: return words
        if (!pair.swipe) return words
        val want = wanted(best, previous) ?: return words
        if (want == clean(best)) return words
        val at = words.indexOfFirst { clean(it) == want }
        if (at <= 0) return words
        val out = ArrayList<String>(words.size)
        out += words[at]
        for ((i, w) in words.withIndex()) if (i != at) out += w
        return out
    }

    /**
     * "Let the next word fix a swiped pair": true if [next], the word that came right after a swiped word this rule changed
     * from [plain] to [fixed] ([reorder]), says [plain] was meant after all. Only the word after can tell these apart:
     *  - a contraction the word after rules out, by fixed lists only ([SentenceCheck.contractionRuledOutStrictly]): "think
     *    I'll of me", "think he'll exists", "now we'll known" (never by a word's ending: "I'll bring", "she'll string" stay);
     *  - joined by a hyphen ([hyphen]), the same word again: "a loose-lose situation" (a doubled compound).
     * Nothing else: the rule's word stays.
     */
    fun plainMeantBefore(fixed: String, plain: String, next: String, hyphen: Boolean): Boolean {
        val f = clean(fixed)
        val p = clean(plain)
        val pair = pairOf(p) ?: return false
        if (!pair.swipe || pair.other(p) != f) return false
        return if (hyphen) clean(next) == p else SentenceCheck.contractionRuledOutStrictly(f, next)
    }

    /** Lower case, straight apostrophe, without the punctuation that may close a word. */
    fun clean(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}
