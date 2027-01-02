package io.github.namanwtf.kaon.prediction

/**
 * The tuning of "More slips caught when typing in a hurry" ([PredictionEngine.predict] with hurried = true; docs/AUTOCORRECT.md,
 * "Hurried typing"). Like "Catch slips when typing quickly" it only adds corrections where the rules before it make none.
 * It reads the candidates' ranking as the noisy channel it is: a candidate's score is its frequency and its fit after the
 * word before it, less the cost of the slips, each changed letter costed by where it was tapped ([TouchEvidence]). When every
 * changed letter was tapped towards the key it becomes and that score is high, a word that is no word was a slip, whatever
 * the rarer frequency floor or the wider lead of the older rules say. Every value was chosen on the bench's tuning split
 * (`NoiseBench`, KAON_NOISE_SET=tune), never on its held-out text.
 */
data class HurriedCorrection(
    /** The least score (Zipf, less 2.4 per unit of slip cost, plus the pair bonus) the best candidate needs. */
    val minScore: Float = 2.2f,
    /** The least frequent word (Zipf) it may give: as "Catch slips" (a rarer one is too often a right word: "use npm" is no "bpm", "the dojo" no "soho"). */
    val minZipf: Float = 3.4f,
    /**
     * A word that is no word needs at least this many letters: a short word of a language that is not enabled is a key or two
     * from a word as often as a slip is ("ein" is no "win", "das" no "dad").
     */
    val minLength: Int = 4,
    /** A word of fewer letters than this may have only one letter changed ("vous" is no "boys"). */
    val oneSlipUnder: Int = 6,
    /** The lead over the next candidate (score points) it needs. */
    val margin: Float = 0.3f,
    /**
     * Each letter it changes must have been tapped at a spatial cost of at most this: with the default spread, nearly a quarter
     * of the way from the middle of its key towards the key it becomes (a tap in the middle of the key next door costs 0.57).
     * Looser, words of a language that is not enabled change more often ("nuit" into "unit").
     */
    val tapMax: Float = 0.3f,
    /**
     * In a language that writes its nouns with a capital ([NOUN_LANGUAGES]), a capitalised word inside a sentence is a noun
     * more often than a name: it may be corrected there, with [nounMinScore].
     */
    val nouns: Boolean = true,
    /** A capitalised word at the start of a sentence may be corrected: off, as a name is as likely there as anywhere ("Kaja" is no "Naja"). */
    val capitalisedAtStart: Boolean = false,
    /** [minScore] for such a capitalised word. */
    val nounMinScore: Float = 2.6f,
    /** [tapMax] for such a capitalised word: at least a fifth of the way towards the other key, so a name typed with care stays. */
    val nounTapMax: Float = 0.35f,
    /** Below this score such a capitalised word becomes only a word the word pairs know after the word before it. */
    val nounPairUnder: Float = 3.2f,
    /** A slip that spelled a real word may be corrected too ... */
    val realWords: Boolean = true,
    /** ... of at least this many letters ... */
    val realMinLength: Int = 3,
    /** ... when every letter the correction changes was tapped at a spatial cost of at most this ... */
    val realTapMax: Float = 0.3f,
    /** ... into a word at least this frequent (Zipf) ... */
    val realMinZipf: Float = 4.5f,
    /** ... whose score beats the typed word's (its frequency and its fit after the word before it) by this much ... */
    val realGap: Float = 2.0f,
    /** ... and, when true, only into a word the word pairs know after the word before it, never when they know the typed one. */
    val realNeedsPair: Boolean = true,
) {
    companion object {
        /** Languages whose nouns are written with a capital (their dictionaries hold them in lower case, so the capital tells nothing). */
        val NOUN_LANGUAGES: Set<String> = setOf("de", "lb")
    }
}
