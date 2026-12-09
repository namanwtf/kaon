package io.github.namanwtf.kaon.prediction

import java.util.Locale

/**
 * "Fix missing apostrophes (dont → don't)": the English words typed without their apostrophe, and what the keyboard does with
 * them on an English or Hinglish layout ([applies]). Pure data and rules; [PredictionEngine.withMissingApostrophes] applies
 * them to a prediction. Off (the setting), none of this is read and the keyboard corrects exactly as 0.1.24.
 *
 *  * [ALWAYS]: forms that are no English word, or almost never one ("cant", "wont"), become the contraction on space.
 *    English already did this for most of them in 0.1.24; Hinglish did not, because its dictionary (built from chat text) holds
 *    "dont", "im", "didnt" and the like as words of their own.
 *  * [CONTEXT]: "lets" is a word too ("she lets him"): it becomes "let's" only where the sentence leaves no doubt, at the start
 *    of a sentence or after a word that asks for a suggestion ("ok lets go", "chalo lets go"); elsewhere "let's" is offered first.
 *  * [AMBIGUOUS]: "its", "were", "well", "ill", "id", "hell", "shell", "wed" (and "lets" outside its context) are common words
 *    as typed. They are never replaced; the contraction is offered first on the bar. The dictionaries' word pairs hold no
 *    contraction at all (they are built from text split at apostrophes), so they cannot tell "were here" from "we're here", and
 *    the word that would tell (the next one) is not typed yet when space decides.
 */
object MissingApostrophes {

    /** The forms typed without an apostrophe that always mean the contraction, and the contraction, as the dictionary spells it. */
    val ALWAYS: Map<String, String> = linkedMapOf(
        "dont" to "don't", "cant" to "can't", "wont" to "won't", "didnt" to "didn't", "doesnt" to "doesn't", "isnt" to "isn't",
        "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't", "havent" to "haven't", "hasnt" to "hasn't",
        "hadnt" to "hadn't", "couldnt" to "couldn't", "wouldnt" to "wouldn't", "shouldnt" to "shouldn't", "im" to "i'm",
        "ive" to "i've", "youre" to "you're", "youve" to "you've", "youll" to "you'll", "theyre" to "they're",
        "theyve" to "they've", "thats" to "that's", "whats" to "what's", "wouldve" to "would've", "shouldve" to "should've",
        "couldve" to "could've",
    )

    /** Forms that are the contraction only where the sentence says so ([contextSaysContraction]). */
    val CONTEXT: Map<String, String> = mapOf("lets" to "let's")

    /** Forms that are common words as typed: the contraction is offered first, never put in by itself. */
    val AMBIGUOUS: Map<String, String> = linkedMapOf(
        "its" to "it's", "were" to "we're", "well" to "we'll", "ill" to "i'll", "id" to "i'd", "hell" to "he'll",
        "shell" to "she'll", "wed" to "we'd", "lets" to "let's",
    )

    /**
     * Words after which "lets" asks for something ("ok lets go", "so lets see", "chalo lets go"): none of them is a subject that
     * "lets" could follow as a verb. Words such as "now" or "then" are left out ("the app now lets you", "he then lets go").
     */
    private val LETS_AFTER = setOf(
        "ok", "okay", "k", "so", "yes", "yeah", "yep", "alright", "please", "pls", "plz", "guys", "hey", "oh", "come", "on",
        "chalo", "acha", "accha", "achha", "haan", "han", "theek", "thik",
    )

    /** After these, "wont" is the noun ("his wont", "the wont"), so it is not made "won't" by itself (as the English rule of 0.1.10). */
    private val WONT_AS_NOUN_AFTER = setOf("his", "her", "their", "my", "your", "our", "its", "the", "one's")

    /** The contraction a rule would give spelled as shown: "i'm" -> "I'm". */
    fun shown(contraction: String): String = if (contraction.startsWith("i'")) "I" + contraction.substring(1) else contraction

    /** True for the dictionary languages these rules are for: English, and Hinglish (English words are part of it). */
    fun applies(language: String): Boolean = language == "en" || language.startsWith("en-") || language.startsWith("en_") || language == "hi-latn"

    /**
     * The contraction [typedKey] (lower case, as typed) is to become by itself, or null: one of [ALWAYS] ("wont" not after a
     * possessive or "the"), or "lets" where [contextSaysContraction].
     */
    fun automatic(typedKey: String, previousWord: String?, atSentenceStart: Boolean): String? {
        val prev = previousWord?.let { clean(it) }
        ALWAYS[typedKey]?.let { target ->
            if (typedKey == "wont" && prev != null && prev in WONT_AS_NOUN_AFTER) return null
            return target
        }
        val target = CONTEXT[typedKey] ?: return null
        return if (contextSaysContraction(prev, atSentenceStart)) target else null
    }

    /** "lets" at the start of a sentence, or after a word of [LETS_AFTER]. */
    private fun contextSaysContraction(prev: String?, atSentenceStart: Boolean): Boolean =
        atSentenceStart || prev != null && prev in LETS_AFTER

    private fun clean(w: String): String =
        w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':').lowercase(Locale.ROOT)
}
