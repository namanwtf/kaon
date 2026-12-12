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
 *  * apostrophe twins a stroke cannot tell apart, as "its" / "it's": "were" / "we're" ("you were", "I think we're"), "well" /
 *    "we'll" ("very well", "I hope we'll"), "ill" / "I'll" ("was ill"), "hell" / "he'll" ("the hell", "I think he'll"),
 *    "shell" / "she'll" ("a shell", "maybe she'll"), "id" / "I'd" ("your id"); and "lose" / "loose", which a stroke cannot
 *    tell apart either (the doubled letter is one key): "to lose", "is loose";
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

    /** Determiners and possessives: a noun or an adjective follows them, never a subject and its verb. */
    private val DETERMINERS = setOf("the", "a", "an", "my", "your", "his", "her", "their", "our", "its")

    /** Subject pronouns: their verb follows ("you were", "they were", "I lose"). */
    private val SUBJECTS = setOf("i", "you", "he", "she", "it", "we", "they")

    /** Modal and helping verbs, and "to": a verb follows them ("to lose", "will affect", "don't lose"). */
    private val VERB_BEFORE = setOf(
        "to", "will", "would", "could", "can", "can't", "cannot", "don't", "doesn't", "didn't", "won't", "wouldn't", "couldn't",
        "shouldn't", "not", "never", "might", "may", "must", "should", "gonna", "wanna", "gotta",
    )

    /** Words before "hell freezes over". */
    private val HELL_IDIOM = setOf("when", "whenever", "until", "till", "unless", "once")

    val PAIRS: List<Pair> = listOf(
        Pair(
            "were", "we're",
            firstAfter = SUBJECTS + setOf("there", "these", "those"),
            // not "when" ("when were you born?"), "sure", "probably", "definitely" ("they sure were"), nor any interjection
            secondAfter = CLAUSE_START - setOf("when", "whenever", "sure", "probably", "definitely", "surely") + setOf("mean", "glad", "since"),
            swipe = true,
        ),
        Pair(
            "well", "we'll",
            firstAfter = setOf(
                "very", "pretty", "really", "quite", "too", "did", "do", "does", "done", "doing", "went", "go", "goes",
                "going", "gone", "play", "plays", "played", "playing", "work", "works", "worked", "working", "sleep", "slept",
                "sleeping", "feel", "feels", "felt", "feeling", "get", "gets", "sing", "sings", "sang", "speak", "speaks", "spoke",
                "cook", "cooks", "write", "writes", "eat", "ate", "eating", "paid", "pays", "perform", "performs", "performed",
                "fairly", "extremely", "equally", "remarkably", "perfectly", "reasonably", "relatively", "exceptionally",
                "incredibly", "surprisingly", "particularly",
            ),
            secondAfter = CLAUSE_START + setOf("then", "now", "tomorrow", "tonight", "later", "soon", "otherwise"),
            swipe = true,
        ),
        Pair(
            "ill", "i'll",
            firstAfter = BE + DETERMINERS + setOf(
                "feel", "feels", "felt", "feeling", "fell", "fall", "falls", "falling", "got", "get", "gets", "getting", "became",
                "become", "becomes", "becoming", "look", "looks", "looked", "seem", "seems", "seemed", "seriously", "mentally",
                "critically", "terminally", "chronically", "gravely", "very", "quite",
            ),
            // not "if", "when", "probably", "definitely", "surely": "if ill, stay home", "he is probably ill"
            secondAfter = CLAUSE_START - setOf("if", "when", "whenever", "probably", "definitely", "surely") + setOf("then", "now"),
            swipe = true,
        ),
        Pair(
            "hell", "he'll",
            firstAfter = BE + setOf("the", "a", "to", "of", "in", "from", "through", "bloody", "living"),
            // not "when", "until", "unless", "once": "when hell freezes over"
            secondAfter = CLAUSE_START - HELL_IDIOM + setOf("so", "then", "now", "know"),
            swipe = true,
        ),
        Pair(
            "shell", "she'll",
            firstAfter = DETERMINERS + setOf("this", "egg", "sea", "outer", "hard", "turtle", "snail", "crab", "bash", "command", "empty"),
            secondAfter = CLAUSE_START + setOf("so", "then", "now", "know"),
            swipe = true,
        ),
        Pair(
            "id", "i'd",
            firstAfter = DETERMINERS + setOf(
                "this", "user", "email", "login", "caller", "order", "apple", "student", "photo", "session", "transaction",
                "tracking", "device", "account", "employee", "customer", "product", "game", "player", "chat", "valid", "unique",
                "insta", "fb", "gmail", "steam", "discord", "google", "ticket", "voter", "aadhar", "aadhaar", "national",
                "company", "staff", "membership", "member", "booking", "reference", "application", "network",
            ),
            secondAfter = setOf("think", "guess", "knew", "thought", "hope", "if", "when", "so", "said"),
            swipe = true,
        ),
        Pair(
            "lose", "loose",
            firstAfter = VERB_BEFORE + SUBJECTS - setOf("it", "not") + setOf("always"),
            secondAfter = BE + DETERMINERS + setOf(
                "too", "so", "very", "came", "come", "comes", "coming", "broke", "break", "breaks", "breaking", "cut", "let",
                "hang", "set", "turned", "got", "get", "gets", "getting", "fairly", "quite", "bit", "pretty", "kinda", "of",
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

    /** Lower case, straight apostrophe, without the punctuation that may close a word. */
    fun clean(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}
