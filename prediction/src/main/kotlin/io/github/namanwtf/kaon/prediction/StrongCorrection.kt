package io.github.namanwtf.kaon.prediction

/**
 * The tuning of "Catch slips when typing quickly" ([PredictionEngine.predict] with strong = true; docs/AUTOCORRECT.md,
 * "Catch slips when typing quickly"). It only adds corrections where the rules of 0.1.33 make none: how sure the ranking
 * of the candidates (frequency, sentence and where each letter was tapped) must be to act on it. Every value was chosen on the
 * bench's tuning split (`NoiseBench`, KAON_NOISE_SET=tune), never on its held-out text.
 */
data class StrongCorrection(
    /** The least frequent word (Zipf) a correction the taps support may give (0.1.33: [PredictionConfig.autoCorrectMinZipf]). */
    val slipMinZipf: Float = 3.4f,
    /** The lead over the next candidate (score points, Zipf) a correction the taps support needs. */
    val margin: Float = 0.5f,
    /** A correction the taps support may cost this many times [PredictionConfig.autoCorrectBudget]. */
    val budgetScale: Float = 1.6f,
    /** A letter counts as tapped near the key it becomes when its spatial cost is at most this. */
    val tapMax: Float = 0.3f,
    /** A two-letter real word ([realMaxZipf]) is corrected only when the spatial costs of its changed letters sum to at most this. */
    val shortSure: Float = 0.25f,
    /** A typed real word at most this frequent (Zipf) may be a slip for a much more frequent one ... */
    val realMaxZipf: Float = 4.0f,
    /** ... at least this much more frequent (Zipf). */
    val realGap: Float = 3.0f,
    /**
     * A slip or a rare real word is corrected only into a word the dictionary's word pairs know after the word before it ("I
     * think og the" -> "of", as "think of" is a known pair), never at the start of a text, and a real word never when the
     * pairs know it after that word. "Friend or foe" has no "or for", so "foe" stays; a word of a language that is not
     * enabled is no slip either, unless the correction also fits after the word before it.
     */
    val needsPair: Boolean = true,
    /** A missed space ("ofthe") is put back only when both words are at least this frequent (Zipf) ... */
    val spaceMinZipf: Float = 4.0f,
    /** ... and, for a space simply missing (no letter in its place), one of them at least this frequent ... */
    val spaceCommonZipf: Float = 6.0f,
    /** ... and the pair, with the missed space costed as a missed letter, beats the best single word by this much (log10). */
    val spaceMargin: Float = 1.0f,
    /** ... and the first of the two words is a known pair after the word before it (never at the start of a text). */
    val spaceNeedsPrevious: Boolean = true,
    /** A bottom-row letter tapped at least this far below where the user taps that key (key heights) may be a space. */
    val spaceLow: Float = 0.35f,
) {
    companion object {
        /**
         * The languages a missed space is put back in: those it was measured in, and that do not join words into new ones
         * the dictionary cannot know ("nachkommendes" is no "nachkommen des"). Only when every enabled language is one of them
         * (Hinglish's "hogaya" is no "ho gaya", even typed on the English layout).
         */
        val SPACE_LANGUAGES: Set<String> = setOf("en", "fr", "es", "it", "pt")
    }
}
