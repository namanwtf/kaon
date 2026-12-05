package io.github.namanwtf.kaon.prediction

/**
 * Suggestions for the word being typed.
 *
 * This is the small interface the keyboard's suggestion strip needs. [PredictionEngine] is the implementation;
 * use its richer `predict` API when you also need the auto-correct decision.
 */
interface Predictor {
    /**
     * Up to [max] suggestions, best first.
     *
     * @param prefix the word typed so far (may be empty: then next-word predictions after [previousWord] are returned,
     *   or likely sentence starters when [previousWord] is null). Typed case is preserved in the suggestions
     *   ("Teh" -> "The", "TEH" -> "THE"). The typed word itself is not repeated in the result.
     * @param previousWord the word before the cursor in the same sentence, or null at the start of a sentence.
     */
    fun suggest(prefix: String, previousWord: String?, max: Int = 3): List<String>
}
