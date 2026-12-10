package io.github.namanwtf.kaon.prediction

import java.util.Locale

/**
 * "Pick its or it's by the sentence": a stroke cannot tell "its" from "it's" (they share their keys), and the swipe decoder used
 * to put "it's" first almost always, because it is a little more frequent (203 against 196) and the English word pairs, built
 * from text split at apostrophes, never offer either after a word they could tell apart. On people's swipes, 69 of 71 "its"
 * were read as "it's" ("the dog wagged it's tail"). Pure rules, read from the data the keyboard already ships; off (the
 * setting), none of this is read and the keyboard works exactly as 0.1.28.
 *
 * The rule looks at the word right before (the next word is not typed yet when the word goes in) and picks the plain word
 * ([plainWanted]) where that word takes a noun after it and never a new sentence part, so "it's" cannot follow it:
 *
 *  * a preposition ([PREPOSITIONS]: "of its", "in its", "for its", "within its"), without the ones that also join a sentence part
 *    ("like it's", "after it's done", "since it's late", "before it's too late", "as it's");
 *  * a word the dictionary's word pairs list "its" after ("celebrates its", "retains its", "extend its");
 *  * a word the word pairs show taking a noun phrase and not a sentence part ([takesNounPhrase]): its followers include a
 *    determiner (the, a, my, their...) and none of the words that start or follow a subject (I, we, he, she, they, that, if,
 *    what, how, is, was, are, will...): "changed its", "lost its", "has its", "got its"; "think", "said", "know", "sure",
 *    "fact" ("in fact it's"), "course" ("of course it's") are left alone, as is a word without pairs ("wagged").
 *
 * Elsewhere, at the start of a sentence above all ("Its name" and "It's raining" both start one), nothing changes: the decoder's
 * own order stands and the other word is next on the bar. The user's own pairs win: where they wrote the other word after the
 * same word more often, the rule does nothing.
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
     * Prepositions that take a noun after them and never a sentence part. Left out on purpose: like, as, after, before, since,
     * until, till, than, but, so (they also join a clause: "like it's nothing", "before it's too late") and "to", which is
     * kept: "to its" is the possessive ("to it's credit" is the misspelling).
     */
    val PREPOSITIONS: Set<String> = setOf(
        "of", "in", "on", "at", "for", "with", "from", "by", "into", "onto", "upon", "about", "through", "throughout", "over",
        "under", "within", "without", "during", "across", "against", "among", "amongst", "between", "beyond", "despite",
        "toward", "towards", "via", "near", "behind", "beneath", "beside", "along", "around", "inside", "outside", "unlike",
        "per", "regarding", "concerning", "including", "to",
    )

    /** Determiners: a word the pairs show followed by one takes a noun phrase. */
    private val DETERMINERS = setOf("the", "a", "an", "my", "your", "his", "her", "their", "our", "this")

    /**
     * Words that show a sentence part after the word (a subject, or a conjunction that starts one) or that the word is a subject
     * itself (a verb after it): "think I", "said he", "know that", "fact is", "course will".
     */
    private val CLAUSE = setOf("i", "we", "he", "she", "they", "that", "if", "what", "how", "is", "was", "are", "were", "will", "would", "can", "has", "have")

    /** True for the dictionary languages the rule is for: English. */
    fun applies(language: String): Boolean = language == "en" || language.startsWith("en-") || language.startsWith("en_")

    /**
     * True if the plain word [plain] (a key of [PAIRS]) is the one the sentence asks for after [previous], the word right
     * before it (as written; null at the start of a sentence or field). [pairs]: the dictionary whose word pairs are read (none:
     * the prepositions only). [userWeights]: the user's own followers of a word (lower case) with their weights, asked only
     * when needed; where they hold the contraction after [previous] more than the plain word, false.
     */
    fun plainWanted(
        plain: String, previous: String?, pairs: KdicDictionary?, userWeights: ((String) -> List<Pair<String, Float>>)? = null,
    ): Boolean {
        val contraction = PAIRS[plain] ?: return false
        val prev = previous?.let { clean(it) }?.takeIf { it.isNotEmpty() } ?: return false
        val own = userWeights?.invoke(prev).orEmpty()
        if (own.isNotEmpty()) {
            var forPlain = 0f
            var forContraction = 0f
            for ((w, weight) in own) {
                val k = clean(w)
                if (k == plain) forPlain += weight else if (k == contraction) forContraction += weight
            }
            if (forContraction > forPlain) return false
        }
        if (prev in PREPOSITIONS) return true
        if (pairs == null) return false
        if (pairs.pairProbability(prev, plain) > 0f) return true
        return takesNounPhrase(pairs, prev)
    }

    /**
     * True if the word pairs of [pairs] show [previous] (lower case) followed by a determiner and by none of [CLAUSE]: a verb
     * or preposition that takes a noun phrase, never a sentence part, so "it's" cannot follow it.
     */
    fun takesNounPhrase(pairs: KdicDictionary, previous: String): Boolean {
        val followers = pairs.followersOf(previous)
        if (followers.isEmpty()) return false
        var det = false
        for (f in followers) {
            if (f.word in CLAUSE) return false
            if (f.word in DETERMINERS) det = true
        }
        return det
    }

    /**
     * [words] (a swipe's, best first, as they are to be shown) with the plain word first where the best one is its contraction
     * and [plainWanted] says so; the plain word must be among [words] (the decoder found it). Otherwise [words] itself.
     */
    fun reorder(
        words: List<String>, previous: String?, pairs: KdicDictionary?, userWeights: ((String) -> List<Pair<String, Float>>)? = null,
    ): List<String> {
        val best = words.firstOrNull() ?: return words
        val plain = plainOf(clean(best)) ?: return words
        val at = words.indexOfFirst { clean(it) == plain }
        if (at <= 0) return words
        if (!plainWanted(plain, previous, pairs, userWeights)) return words
        val out = ArrayList<String>(words.size)
        out += words[at]
        for ((i, w) in words.withIndex()) if (i != at) out += w
        return out
    }

    /** Lower case, straight apostrophe, without the punctuation that may close a word. */
    fun clean(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}
