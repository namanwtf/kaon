package io.github.namanwtf.kaon.prediction

/**
 * The tuning of "Stronger correction for fast typing" ([PredictionEngine.predict] with strong = true; docs/AUTOCORRECT.md,
 * "Stronger correction for fast typing"). It only adds corrections where the rules of 0.1.33 make none: how sure the ranking
 * of the candidates (frequency, sentence and where each letter was tapped) must be to act on it. Every value was chosen on the
 * bench's tuning split (`NoiseBench`, KAON_NOISE_SET=tune), never on its held-out text.
 */
data class StrongCorrection(
    /** The least frequent word (Zipf) a correction the taps support may give (0.1.33: [PredictionConfig.autoCorrectMinZipf]). */
    val slipMinZipf: Float = 2.5f,
    /** The lead over the next candidate (score points, Zipf) a correction the taps support needs. */
    val margin: Float = 0.5f,
    /** A correction the taps support may cost this many times [PredictionConfig.autoCorrectBudget]. */
    val budgetScale: Float = 1.6f,
    /** A letter counts as tapped near the key it becomes when its spatial cost is at most this. */
    val tapMax: Float = 0.5f,
    /** ... in a capitalised word (a name, mostly, or a German noun): stricter, as a name typed right is often no word. */
    val nameTapMax: Float = 0.35f,
    /** ... and with at most this many of its letters changed. */
    val nameMaxChanges: Int = 1,
    /** The least frequent word (Zipf) a capitalised word supported by the taps may be corrected into. */
    val nameMinZipf: Float = 3.0f,
    /** A two-letter word is corrected only when the spatial costs of its changed letters sum to at most this. */
    val shortSure: Float = 0.25f,
    /** A typed real word at most this frequent (Zipf) may be a slip for a much more frequent one ... */
    val realMaxZipf: Float = 4.0f,
    /** ... at least this much more frequent (Zipf). */
    val realGap: Float = 3.0f,
    /** A missed space ("ofthe") is put back only when both words are at least this frequent (Zipf) ... */
    val spaceMinZipf: Float = 4.0f,
    /** ... and, for a space simply missing (no letter in its place), one of them at least this frequent ... */
    val spaceCommonZipf: Float = 6.0f,
    /** ... and the pair, with the missed space costed as a missed letter, beats the best single word by this much (log10). */
    val spaceMargin: Float = 1.0f,
)
