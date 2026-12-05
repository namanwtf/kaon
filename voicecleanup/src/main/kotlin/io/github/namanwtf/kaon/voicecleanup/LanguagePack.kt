package io.github.namanwtf.kaon.voicecleanup

/**
 * Where a filler may be removed. Fillers that are also real words ("like", "you know", "actually") are only
 * removed in the contexts that make them unambiguous; everything else is left alone.
 */
enum class FillerContext {
    /** Anywhere. Only for sounds that are never words: um, uh, er. */
    ALWAYS,

    /** First word of a sentence/utterance, whatever follows ("Actually I think so"). */
    LEADING,

    /** First word of a sentence AND followed by a comma ("Like, I was walking"). */
    LEADING_COMMA,

    /** After a comma and followed by a comma or the end of the sentence ("it was, like, huge"). */
    COMMA_DELIMITED,

    /** Last word(s) of a sentence after a comma ("that is fine, na."). */
    TRAILING_COMMA,

    /** The phrase said twice in a row ("like like"); both copies go. */
    DOUBLED,
}

/** A filler phrase (lower-case words) and where it may be dropped. */
data class FillerRule(val phrase: List<String>, val contexts: Set<FillerContext>)

/**
 * A spoken self-correction cue. [strong] cues ("no wait", "actually no") are unambiguous enough to fire without
 * commas; weak cues ("sorry", "I mean") must be preceded by a comma, and only fire when what follows has the same
 * kind (number / name) as something just before them.
 */
data class CorrectionMarker(val words: List<String>, val strong: Boolean)

/**
 * All language-specific data of the cleaner. Adding a language means adding one of these (no code changes):
 * see [LanguagePacks.EN] and [LanguagePacks.HI]. Everything is lower-case; matching is case-insensitive.
 */
data class LanguagePack(
    val id: String,
    /** Filler words/phrases and the contexts they may be removed in. */
    val fillers: List<FillerRule> = emptyList(),
    /** Cues such as "no wait" / "sorry" that replace the closest earlier value. */
    val correctionMarkers: List<CorrectionMarker> = emptyList(),
    /** Cues such as "scratch that" that drop the previous clause. */
    val scratchMarkers: List<List<String>> = emptyList(),
    /**
     * Function words: (a) a run of the same one ("the the", "I I I") is a stutter and is collapsed, (b) they never
     * count as the "word" being corrected.
     */
    val functionWords: Set<String> = emptySet(),
    /** Function words that are legitimately doubled ("had had", "that that"): collapsed only from three in a row. */
    val legitimateDoubles: Set<String> = emptySet(),
    /** Words that are doubled for emphasis ("no no", "very very", "bye bye"): never collapsed. */
    val emphasisWords: Set<String> = emptySet(),
    /** Spelled-out numbers: single token -> value (scale words 100, 1000, 1000000 multiply). */
    val numberWords: Map<String, Long> = emptyMap(),
    /** Whole-output speech-model hallucinations on silence ("thank you"); dropped only when the audio was silent. */
    val silenceHallucinations: Set<String> = emptySet(),
    /** Sentence-initial words that make an utterance a question ("kya", "what"). */
    val questionStarters: Set<String> = emptySet(),
    /** Starters that make a question only when followed by one of [inversionFollowers] ("do you", "is it"). */
    val inversionStarters: Set<String> = emptySet(),
    val inversionFollowers: Set<String> = emptySet(),
    /** A sentence ending in one of these is probably unfinished: no full stop is added. */
    val incompleteEndings: Set<String> = emptySet(),
    /** Capitalise the pronoun "i" (English). */
    val capitaliseI: Boolean = false,
    /** Words after which a sentence starting with a question starter is not a question ("how to", "what a"). */
    val nonQuestionFollowers: Map<String, Set<String>> = emptyMap(),
    /** Spoken-punctuation commands: phrase -> symbol (see [SpokenPunctuation]). */
    val spokenPunctuation: List<SpokenCommand> = emptyList(),
    /** Words after which "period"/"comma"... are ordinary nouns ("the period of", "a comma splice"). */
    val commandBlockers: Set<String> = emptySet(),
) {
    // Longest phrase first (so "sorry i mean" beats "sorry"), sorted once per pack and shared by every call. The
    // lists are immutable after creation, so concurrent use is safe.
    internal val fillersLongestFirst: List<FillerRule> by lazy { fillers.sortedByDescending { it.phrase.size } }
    internal val correctionMarkersLongestFirst: List<CorrectionMarker> by lazy {
        correctionMarkers.sortedByDescending { it.words.size }
    }
    internal val scratchMarkersLongestFirst: List<List<String>> by lazy { scratchMarkers.sortedByDescending { it.size } }
    internal val spokenPunctuationLongestFirst: List<SpokenCommand> by lazy {
        spokenPunctuation.sortedByDescending { it.words.size }
    }
}

enum class SpokenKind { SYMBOL, NEWLINE, PARAGRAPH, OPEN_BRACKET, CLOSE_BRACKET }

/** [ambiguous] commands ("period", "comma") are only taken as commands when not preceded by a blocker word. */
data class SpokenCommand(val words: List<String>, val symbol: String, val kind: SpokenKind, val ambiguous: Boolean)

object LanguagePacks {

    private fun f(phrase: String, vararg c: FillerContext) = FillerRule(phrase.split(' '), c.toSet())

    private fun m(words: String, strong: Boolean) = CorrectionMarker(words.split(' '), strong)

    private fun cmd(words: String, symbol: String, kind: SpokenKind = SpokenKind.SYMBOL, ambiguous: Boolean = false) =
        SpokenCommand(words.split(' '), symbol, kind, ambiguous)

    private val digits = mapOf(
        "zero" to 0L, "one" to 1L, "two" to 2L, "three" to 3L, "four" to 4L, "five" to 5L, "six" to 6L,
        "seven" to 7L, "eight" to 8L, "nine" to 9L, "ten" to 10L, "eleven" to 11L, "twelve" to 12L,
        "thirteen" to 13L, "fourteen" to 14L, "fifteen" to 15L, "sixteen" to 16L, "seventeen" to 17L,
        "eighteen" to 18L, "nineteen" to 19L, "twenty" to 20L, "thirty" to 30L, "forty" to 40L, "fifty" to 50L,
        "sixty" to 60L, "seventy" to 70L, "eighty" to 80L, "ninety" to 90L, "hundred" to 100L,
        "thousand" to 1000L, "million" to 1_000_000L,
    )

    /**
     * English.
     *
     * Choices (see also the README of the module):
     *  - um/uh/er/hmm and friends: always removed.
     *  - "ah": removed unless it is an exclamation ("Ah!").
     *  - like, you know, I mean, sort of, kind of: only between commas / sentence-initial with a comma (a real word
     *    otherwise: "I like cats", "you know the guy", "what kind of music").
     *  - basically / actually: removed as the first word of a sentence ("Actually, ..."); "basically" also between
     *    commas. Mid-sentence "it is basically a box" is meaningful and stays.
     *  - "like like": doubled filler, both removed.
     */
    val EN = LanguagePack(
        id = "en",
        fillers = listOf(
            f("um", FillerContext.ALWAYS), f("umm", FillerContext.ALWAYS), f("uhm", FillerContext.ALWAYS),
            f("uh", FillerContext.ALWAYS), f("uhh", FillerContext.ALWAYS), f("er", FillerContext.ALWAYS),
            f("erm", FillerContext.ALWAYS), f("hmm", FillerContext.ALWAYS), f("hmmm", FillerContext.ALWAYS),
            f("hm", FillerContext.ALWAYS), f("mm", FillerContext.ALWAYS), f("mmm", FillerContext.ALWAYS),
            f("mhm", FillerContext.ALWAYS), f("uh-huh", FillerContext.ALWAYS), f("um-hmm", FillerContext.ALWAYS),
            f("ah", FillerContext.ALWAYS), f("ahh", FillerContext.ALWAYS),
            f("like", FillerContext.LEADING_COMMA, FillerContext.COMMA_DELIMITED, FillerContext.DOUBLED),
            f("you know", FillerContext.LEADING_COMMA, FillerContext.COMMA_DELIMITED),
            f("i mean", FillerContext.LEADING_COMMA, FillerContext.COMMA_DELIMITED),
            f("sort of", FillerContext.COMMA_DELIMITED),
            f("kind of", FillerContext.COMMA_DELIMITED),
            f("basically", FillerContext.LEADING, FillerContext.COMMA_DELIMITED),
            f("actually", FillerContext.LEADING),
        ),
        correctionMarkers = listOf(
            m("no wait", true), m("wait no", true), m("actually no", true), m("or rather", true),
            m("make that", true), m("no sorry", true), m("correction", true), m("oh wait", true),
            m("sorry i mean", true), m("sorry", false), m("i mean", false), m("rather", false),
        ),
        scratchMarkers = listOf(listOf("scratch", "that"), listOf("strike", "that")),
        functionWords = setOf(
            "i", "you", "he", "she", "it", "we", "they", "me", "him", "her", "us", "them", "my", "your", "his",
            "our", "their", "its", "a", "an", "the", "this", "that", "these", "those", "and", "or", "but", "so",
            "if", "of", "to", "in", "on", "at", "for", "with", "from", "by", "as", "is", "are", "was", "were",
            "am", "be", "been", "do", "does", "did", "have", "has", "had", "will", "would", "can", "could",
            "should", "not", "i'm", "i'll", "i've", "i'd", "it's", "that's", "we're", "they're", "you're",
            "don't", "can't", "won't", "isn't", "there", "then", "than", "what", "when", "where", "who", "which",
            "how", "why", "because", "just", "also", "up", "out", "about", "into", "over", "no", "yes",
        ),
        legitimateDoubles = setOf("had", "that", "is", "do", "can"),
        emphasisWords = setOf(
            "no", "yes", "very", "really", "so", "bye", "ha", "haha", "hey", "go", "well", "knock", "boom",
            "tick", "tock", "yeah", "yep", "nope", "ok", "okay", "please", "again", "more", "far", "long", "ago",
            "pretty", "ding", "dong", "blah", "bla", "chop", "hip", "hooray", "wow", "oh", "ooh", "ah", "la",
            "na", "yada", "mama", "papa", "dada", "bye-bye", "night", "choo", "zzz", "beep", "tap", "step",
        ),
        numberWords = digits,
        silenceHallucinations = setOf(
            "thank you", "thanks", "thank you very much", "thank you so much", "thanks for watching",
            "thank you for watching", "thank you for watching this video", "bye", "bye bye", "goodbye", "you",
            "okay", "ok", "so", "yeah", "please subscribe", "subtitles by the amara.org community",
            "i'll see you in the next video", "see you in the next video", "see you next time",
        ),
        questionStarters = setOf("what", "why", "how", "who", "whom", "whose", "which", "where"),
        inversionStarters = setOf(
            "do", "does", "did", "is", "are", "am", "was", "were", "can", "could", "will", "would", "should",
            "shall", "have", "has", "had", "may", "might", "isn't", "aren't", "don't", "doesn't", "didn't",
            "can't", "couldn't", "won't", "wouldn't", "shouldn't", "haven't", "hasn't",
        ),
        inversionFollowers = setOf(
            "you", "i", "we", "he", "she", "it", "they", "there", "this", "that", "these", "those", "the", "a",
            "an", "my", "your", "his", "her", "our", "their", "anyone", "anybody", "everyone", "somebody",
            "someone", "any", "we're",
        ),
        incompleteEndings = setOf(
            "a", "an", "the", "and", "or", "but", "nor", "to", "of", "in", "on", "at", "for", "with", "from", "by",
            "as", "if", "because", "although", "while", "when", "where", "whose", "my", "your", "his", "her", "our",
            "their", "its", "will", "would", "can", "could", "should", "may", "might", "must", "am", "is", "are",
            "was", "were", "be", "been", "not", "very", "also", "just", "than", "into", "onto", "about", "over",
            "under", "between", "through", "like", "um", "uh", "plus", "although", "though",
        ),
        capitaliseI = true,
        nonQuestionFollowers = mapOf(
            "what" to setOf("a", "an", "i", "we", "he", "she", "they"),
            "why" to setOf("not"),
            "which" to setOf("is"),
            "do" to setOf("it", "that", "this", "these", "those", "the", "a", "an", "my", "your", "his", "her", "our", "their", "any"),
            "have" to setOf("a", "an", "the", "my", "your", "his", "her", "our", "their", "any", "some"),
            "had" to setOf("a", "an", "the", "my", "your", "his", "her", "our", "their", "any", "some"),
            "who" to setOf("i", "we"),
            "where" to setOf("i", "we", "he", "she", "they"),
            "how" to setOf("to", "i", "we", "he", "she", "they"),
        ),
        spokenPunctuation = listOf(
            cmd("full stop", ".", ambiguous = true), cmd("period", ".", ambiguous = true), cmd("comma", ",", ambiguous = true),
            cmd("question mark", "?"), cmd("exclamation mark", "!"), cmd("exclamation point", "!"),
            cmd("colon", ":", ambiguous = true), cmd("semicolon", ";", ambiguous = true),
            cmd("new paragraph", "\n\n", SpokenKind.PARAGRAPH), cmd("new line", "\n", SpokenKind.NEWLINE),
            cmd("newline", "\n", SpokenKind.NEWLINE), cmd("open bracket", "(", SpokenKind.OPEN_BRACKET),
            cmd("close bracket", ")", SpokenKind.CLOSE_BRACKET), cmd("ellipsis", "…"),
            cmd("dot dot dot", "…"),
        ),
        commandBlockers = setOf(
            "the", "a", "an", "this", "that", "these", "those", "my", "your", "his", "her", "our", "their",
            "last", "next", "same", "whole", "entire", "grace", "trial", "time", "ice", "probation", "first",
            "second", "third", "each", "every", "any", "some", "no", "of", "in", "during", "for",
            "over", "per", "full", "short", "long", "that's", "its", "reporting", "a", "free", "billing",
        ),
    )

    /**
     * Hindi / Hinglish (romanised and Devanagari), used together with [EN] for "hi", "hinglish" and "en-IN".
     *
     * Choices:
     *  - "matlab" (= "I mean"/"meaning"): removed only as a leading or comma-delimited discourse marker; "iska matlab
     *    kya hai" keeps it. Also a weak correction cue.
     *  - "achha"/"accha": removed only as the first word followed by a comma ("Achha, theek hai").
     *  - "toh" / "तो": removed only as the first word followed by a comma ("Toh, chalo"). Without the comma it is a real
 *    connective ("so" / "then" / "indeed"), so "Toh main chalta hoon" and "तो मैं चलता हूं" keep it.
     *  - "na": removed only as a comma-delimited tag at the very end ("theek hai, na."); "tum aao na" keeps it
     *    because there it is a request particle.
     *  - "haan": it is a real answer, so it is removed only when commas set it off in the middle of a sentence.
     *  - "yaar": kept (address form that carries tone; switching it off would flatten the speaker's voice).
     */
    val HI = LanguagePack(
        id = "hi",
        fillers = listOf(
            f("matlab", FillerContext.LEADING_COMMA, FillerContext.COMMA_DELIMITED),
            f("achha", FillerContext.LEADING_COMMA), f("accha", FillerContext.LEADING_COMMA),
            f("acha", FillerContext.LEADING_COMMA),
            f("toh", FillerContext.LEADING_COMMA),
            f("na", FillerContext.TRAILING_COMMA),
            f("haan", FillerContext.COMMA_DELIMITED), f("han", FillerContext.COMMA_DELIMITED),
            f("मतलब", FillerContext.LEADING_COMMA, FillerContext.COMMA_DELIMITED), // matlab
            f("अच्छा", FillerContext.LEADING_COMMA), // achha
            f("तो", FillerContext.LEADING_COMMA), // toh
            f("ना", FillerContext.TRAILING_COMMA), // na
        ),
        correctionMarkers = listOf(
            m("nahi wait", true), m("wait nahi", true), m("nahin wait", true), m("nahi ruko", true),
            m("ruko nahi", true), m("matlab", false), m("maaf kijiye", false),
            m("नहीं रुको", true), // nahin ruko
            m("मतलब", false),
        ),
        functionWords = setOf(
            "main", "mai", "hum", "tum", "aap", "yeh", "ye", "woh", "wo", "hai", "hain", "tha", "thi", "the", "ho",
            "ka", "ki", "ke", "ko", "se", "mein", "me", "par", "pe", "aur", "ya", "lekin", "magar", "toh", "bhi",
            "kya", "nahi", "nahin", "ek", "jo", "ki", "mera", "meri", "mere", "tera", "teri", "tumhara", "hamara",
            "मैं", "है", "का", "की", "के", "को",
            "से", "में", "पर", "और", "या", "भी",
            "यह", "वो", "तो", "था", "थी",
        ),
        legitimateDoubles = setOf("hai", "है"),
        emphasisWords = setOf(
            "nahi", "nahin", "haan", "bahut", "accha", "achha", "acha", "chalo", "arre", "are", "ruko", "dheere",
            "jaldi", "bas", "kab", "kitna", "kya", "ghar", "abhi", "thoda", "dhire", "ek", "do", "wah", "waah",
            // the same words in Devanagari: reduplication is normal Hindi ("धीरे धीरे", "नहीं नहीं", "क्या क्या")
            "नहीं", "नही", "हां", "हाँ", "बहुत", "अच्छा", "चलो", "अरे", "रुको", "धीरे", "जल्दी", "बस", "कब",
            "कितना", "क्या", "घर", "अभी", "थोड़ा", "एक", "दो", "वाह", "कौन", "कहाँ", "कहां", "कैसे", "क्यों",
        ),
        numberWords = mapOf(
            "ek" to 1L, "do" to 2L, "teen" to 3L, "char" to 4L, "chaar" to 4L, "paanch" to 5L, "panch" to 5L,
            "chhe" to 6L, "chhah" to 6L, "che" to 6L, "saat" to 7L, "aath" to 8L, "nau" to 9L, "das" to 10L,
            "gyarah" to 11L, "barah" to 12L, "bees" to 20L, "tees" to 30L, "pachaas" to 50L, "sau" to 100L,
            "एक" to 1L, "दो" to 2L, "तीन" to 3L, "चार" to 4L,
            "पांच" to 5L, "छह" to 6L, "सात" to 7L,
            "आठ" to 8L, "नौ" to 9L, "दस" to 10L,
        ),
        silenceHallucinations = setOf(
            "dhanyavaad", "shukriya", "धन्यवाद", "शुक्रिया",
        ),
        questionStarters = setOf(
            "kya", "kab", "kahan", "kaun", "kyun", "kyon", "kaise", "kitna", "kitne", "kitni", "kiska", "kisne",
            "क्या", "कब", "कहाँ", "कहां",
            "कौन", "क्यों", "कैसे",
            "कितना",
        ),
        incompleteEndings = setOf(
            "aur", "ya", "lekin", "magar", "ki", "ka", "ke", "ko", "se", "mein", "par", "jo", "agar", "kyunki",
            "और", "या", "लेकिन", "कि", "का",
            "के", "को", "से", "में", "पर",
        ),
    )

    /** All built-in packs. */
    val BUILT_IN: List<LanguagePack> = listOf(EN, HI)

    /**
     * Packs for a BCP-47-ish language tag. `null` means unknown and uses English. Hindi, "hinglish", "hi-Latn",
     * "en-IN" and "ur" use English plus Hindi (code-mixed speech). A tag matching an [extra] pack id (exactly or by
     * primary subtag) uses that pack alone. Any other language gets no word lists (neutral rules only).
     */
    fun forLanguage(language: String?, extra: List<LanguagePack> = emptyList()): List<LanguagePack> {
        if (language.isNullOrBlank()) return listOf(EN)
        val tag = language.trim().lowercase().replace('_', '-')
        val primary = tag.substringBefore('-')
        extra.firstOrNull { it.id.lowercase() == tag }?.let { return listOf(it) }
        extra.firstOrNull { it.id.lowercase() == primary }?.let { return listOf(it) }
        return when {
            primary == "hi" || primary == "ur" || tag == "hinglish" || tag == "en-in" -> listOf(EN, HI)
            primary == "en" -> listOf(EN)
            else -> emptyList()
        }
    }
}
