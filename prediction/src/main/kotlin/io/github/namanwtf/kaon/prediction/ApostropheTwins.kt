package io.github.namanwtf.kaon.prediction

import java.util.Locale

/**
 * "Pick its or it's by the sentence": a stroke cannot tell "its" from "it's" (they share their keys), and the swipe decoder used
 * to put "it's" first almost always, because it is a little more frequent (203 against 196) and the English word pairs, built
 * from text split at apostrophes, never offer either after a word they could tell apart. On people's swipes, 69 of 71 "its"
 * were read as "it's" ("the dog wagged it's tail"). Pure rules, read from the data the keyboard already ships; off (the
 * setting), none of this is read and the keyboard works exactly as 0.1.28.
 *
 * The rule looks at the word right before (the next word is not typed yet when the word goes in; null after a comma or any
 * other mark) and picks the plain word ([plainWanted]) where that word takes a noun after it and never a new sentence part, so
 * "it's" cannot follow it:
 *
 *  * never after a word of [NEVER]: conjunctions and words that start a sentence part ("and", "because", "when", "where",
 *    "that"), and the words of chat that stand on their own ("no it's not", "ok it's fine", "yeah", "lol", "well", "now");
 *  * never after a word of [PARTICLES]: prepositions that also end a phrasal verb in chat written without commas ("come on
 *    it's fine", "hold on", "come in it's cold", "it's over it's done"), so "on its", "in its" are left as they were;
 *  * a preposition of [PREPOSITIONS]: "of its", "for its", "with its", "within its"; without the ones that also join a
 *    sentence part ("like it's", "after it's done", "since it's late", "before it's too late", "as it's");
 *  * a word the dictionary's word pairs show taking a noun phrase and never a sentence part ([takesNounPhrase]): determiners
 *    (the, a, my, their, its...) for at least [MIN_DETERMINER_SHARE] of its followers, and none of the words that start or
 *    follow a subject (I, we, he, she, they, that, if, what, how, is, was, are, will...): "changed its", "received its",
 *    "opened its"; "think", "said", "know", "sure", "fact" ("in fact it's"), "course" ("of course it's") are left alone, as is
 *    a word without pairs ("wagged") and an adverb in -ly. Among the 3000 most common words this and the prepositions give 92,
 *    reviewed by hand (ApostropheTwinsTest pins them): [NEVER] holds the ones taken out ("quit", "celebrate", "lost").
 *
 * Elsewhere, at the start of a sentence above all ("Its name" and "It's raining" both start one), nothing changes: the decoder's
 * own order stands and the other word is next on the bar. The user's own pairs win where they clearly hold the other word
 * after the same word: at least [USER_MARGIN] times the weight of the plain word there and at least [userMinWeight] (twice
 * what makes a pair learned at all), so the few "of it's" pairs 0.1.28 may have taught by putting "it's" in do not switch the
 * rule off.
 *
 * Only "its" / "it's": the other twins ("were" / "we're", "well" / "we'll", "ill" / "I'll", "hell" / "he'll", "shell" /
 * "she'll", "id" / "I'd", "wed" / "we'd") could not be measured (people's swipes hold one or two of each, with the apostrophes
 * taken out of the sentences), so they are left as they were.
 */
object ApostropheTwins {

    /** The plain word and its contraction, as the dictionary spells them. */
    val PAIRS: Map<String, String> = mapOf("its" to "it's")

    /** The plain word of [contraction] (lower case, straight apostrophe), or null. */
    fun plainOf(contraction: String): String? = PAIRS.entries.firstOrNull { it.value == contraction }?.key

    /**
     * Prepositions that take a noun after them and never a sentence part, and are not used as the end of a phrasal verb ("come
     * on"). Left out on purpose: like, as, after, before, since, until, till, than, but, so (they also join a clause: "like it's
     * nothing", "before it's too late"), and [PARTICLES]. "to" is kept: "to its" is the possessive ("to it's credit" is the
     * misspelling).
     */
    val PREPOSITIONS: Set<String> = setOf(
        "of", "for", "with", "from", "into", "onto", "upon", "within", "without", "during", "against", "among", "amongst",
        "between", "beyond", "despite", "toward", "towards", "via", "beneath", "beside", "throughout", "unlike", "per",
        "regarding", "concerning", "including", "to",
    )

    /**
     * Prepositions and adverbs that also end a phrasal verb, so that chat without commas has "it's" after them: "come on it's
     * fine", "hold on it's", "come in it's cold", "it's over it's done", "how about it's", "stop by it's". The rule leaves them
     * alone whatever the word pairs say (the pairs, from web text, list "its" after all of them).
     */
    val PARTICLES: Set<String> = setOf(
        "on", "in", "at", "by", "about", "over", "through", "inside", "outside", "along", "around", "round", "near", "behind",
        "across", "under", "past", "up", "down", "off", "out", "away", "back", "apart", "aside", "forward", "home", "together",
        "ahead", "above", "below", "underneath",
    )

    /**
     * Words after which the rule never picks the plain word, whatever the word pairs say (they come from web text, which often
     * writes "its" for "it's"): conjunctions, words that start a sentence part, pronouns, and the words of chat that stand on
     * their own before a sentence ("no it's not", "ok it's fine", "omg it's here", "well it's late").
     */
    val NEVER: Set<String> = setOf(
        // conjunctions and words that start a sentence part
        "and", "but", "so", "or", "nor", "yet", "because", "cause", "cuz", "coz", "cos", "bc", "since", "as", "if", "unless",
        "though", "tho", "although", "while", "whilst", "once", "until", "till", "til", "then", "than", "when", "whenever",
        "where", "wherever", "whereas", "whether", "how", "what", "whatever", "who", "whoever", "whom", "why", "which", "that",
        "like", "before", "after", "except", "otherwise", "besides", "plus", "lest",
        // pronouns and the words that are a subject or end a clause
        "i", "you", "he", "she", "we", "they", "it", "me", "him", "us", "them", "this", "these", "those", "there", "here",
        "everything", "something", "nothing", "anything",
        // chat words that stand on their own
        "no", "nope", "nah", "not", "ok", "okay", "k", "kk", "yes", "yeah", "yea", "ya", "yep", "yup", "sure", "hey", "hi",
        "hello", "wow", "omg", "lol", "lmao", "haha", "hahaha", "please", "pls", "plz", "thanks", "thank", "thx", "sorry",
        "damn", "dang", "oh", "ah", "aw", "aww", "um", "uh", "hmm", "ugh", "well", "now", "also", "just", "still", "even",
        "actually", "really", "basically", "literally", "honestly", "seriously", "anyway", "anyways", "maybe", "perhaps",
        "probably", "definitely", "obviously", "apparently", "hopefully", "luckily", "unfortunately", "fortunately", "sadly",
        "cool", "nice", "great", "good", "fine", "right", "true", "bro", "dude", "man", "guys", "girl", "babe", "dear", "lord",
        "god", "jeez", "geez", "btw", "idk", "imo", "tbh", "ngl", "fr", "rn", "again", "too", "already", "always", "never",
        "sometimes", "often", "today", "tomorrow", "yesterday", "tonight", "soon", "later", "finally", "only",
        // adverbs, adjectives and names of times that the word pairs show before a noun but that end a sentence part as often
        // ("so far it's good", "given it's late", "overall it's fine", "on friday it's")
        "far", "almost", "quite", "twice", "half", "earlier", "overall", "further", "given", "according", "re", "al",
        "myself", "yourself", "himself", "herself", "itself", "ourselves", "themselves",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "january", "february", "march", "april",
        "may", "june", "july", "august", "september", "october", "november", "december",
        // reviewed by hand among the 3000 most common words: the word pairs show them before a noun, but in chat they also end a
        // sentence part ("I quit it's too hard", "let's celebrate it's my birthday", "we lost it's over", "after the match it's",
        // "no pain no gain it's", "I'm eating it's good")
        "fit", "quit", "celebrate", "win", "won", "winning", "lost", "losing", "finished", "complete", "spent", "broke", "ran",
        "eating", "playing", "played", "plays", "singing", "shooting", "fighting", "killing", "riding", "escape", "bear",
        "match", "change", "draw", "tie", "lay", "cross", "strike", "share", "gain", "increase", "purchase", "launch", "display",
        "combat", "conduct", "secure", "reserve", "produce", "wins", "defeat",
    )

    /**
     * The least share of a word's followers in the word pairs that must be determiners ([DETERMINERS]) for the word to take a
     * noun phrase: verbs that take an object ("opened the", "changed the") are well above it, nouns and adverbs that only
     * sometimes come before one ("meeting the", "nearly the") are below.
     */
    const val MIN_DETERMINER_SHARE = 0.2f

    /** Determiners: a word the pairs show followed by one takes a noun phrase. */
    private val DETERMINERS = setOf("the", "a", "an", "my", "your", "his", "her", "their", "our", "this", "its")

    /**
     * Words that show a sentence part after the word (a subject, or a conjunction that starts one) or that the word is a subject
     * itself (a verb after it): "think I", "said he", "know that", "fact is", "course will".
     */
    private val CLAUSE = setOf("i", "we", "he", "she", "they", "you", "it", "that", "if", "what", "how", "is", "was", "are", "were", "will", "would", "can", "has", "have")

    /** The user's own pairs switch the rule off only where they hold the contraction at least this many times the plain word. */
    const val USER_MARGIN = 2f

    /**
     * The least weight of the user's own pair with the contraction that switches the rule off: twice [learnThreshold], the uses
     * after which a pair is learned at all ([UserDictionary.Config.learnThreshold], 2: so 4 uses).
     */
    fun userMinWeight(learnThreshold: Int): Float = 2f * maxOf(1, learnThreshold)

    /** True for the dictionary languages the rule is for: English. */
    fun applies(language: String): Boolean = language == "en" || language.startsWith("en-") || language.startsWith("en_")

    /**
     * True if the plain word [plain] (a key of [PAIRS]) is the one the sentence asks for after [previous], the word right
     * before it (as written; null at the start of a sentence or field). [pairs]: the dictionary whose word pairs are read (none:
     * the prepositions only). [userWeights]: the user's own followers of a word (lower case) with their weights, asked only
     * when needed; where they hold the contraction after [previous] at least [USER_MARGIN] times the plain word and at least
     * [userMin], false.
     */
    fun plainWanted(
        plain: String,
        previous: String?,
        pairs: KdicDictionary?,
        userWeights: ((String) -> List<Pair<String, Float>>)? = null,
        userMin: Float = userMinWeight(UserDictionary.Config().learnThreshold),
    ): Boolean {
        val contraction = PAIRS[plain] ?: return false
        val prev = previous?.let { clean(it) }?.takeIf { it.isNotEmpty() } ?: return false
        if (prev in NEVER || prev in PARTICLES) return false
        val own = userWeights?.invoke(prev).orEmpty()
        if (own.isNotEmpty()) {
            var forPlain = 0f
            var forContraction = 0f
            for ((w, weight) in own) {
                val k = clean(w)
                if (k == plain) forPlain += weight else if (k == contraction) forContraction += weight
            }
            if (forContraction >= userMin && forContraction >= USER_MARGIN * forPlain) return false
        }
        if (prev in PREPOSITIONS) return true
        if (pairs == null) return false
        return takesNounPhrase(pairs, prev)
    }

    /**
     * True if the word pairs of [pairs] show [previous] (lower case) followed by determiners (or "its") for at least
     * [MIN_DETERMINER_SHARE] of what follows it, and by none of [CLAUSE]: a verb or preposition that takes a noun phrase, never a
     * sentence part, so "it's" cannot follow it. An adverb in -ly never does ("suddenly it's", "ultimately it's").
     */
    fun takesNounPhrase(pairs: KdicDictionary, previous: String): Boolean {
        if (previous.length > 3 && previous.endsWith("ly")) return false
        val followers = pairs.followersOf(previous)
        if (followers.isEmpty()) return false
        var det = 0f
        for (f in followers) {
            if (f.word in CLAUSE) return false
            if (f.word in DETERMINERS) det += f.probability
        }
        return det >= MIN_DETERMINER_SHARE
    }

    /**
     * [words] (a swipe's, best first, as they are to be shown) with the plain word first where the best one is its contraction
     * and [plainWanted] says so; the plain word must be among [words] (the decoder found it). Otherwise [words] itself.
     */
    fun reorder(
        words: List<String>,
        previous: String?,
        pairs: KdicDictionary?,
        userWeights: ((String) -> List<Pair<String, Float>>)? = null,
        userMin: Float = userMinWeight(UserDictionary.Config().learnThreshold),
    ): List<String> {
        val best = words.firstOrNull() ?: return words
        val plain = plainOf(clean(best)) ?: return words
        val at = words.indexOfFirst { clean(it) == plain }
        if (at <= 0) return words
        if (!plainWanted(plain, previous, pairs, userWeights, userMin)) return words
        val out = ArrayList<String>(words.size)
        out += words[at]
        for ((i, w) in words.withIndex()) if (i != at) out += w
        return out
    }

    /** Lower case, straight apostrophe, without the punctuation that may close a word. */
    fun clean(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}
