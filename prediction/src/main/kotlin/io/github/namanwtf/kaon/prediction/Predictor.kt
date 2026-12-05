package io.github.namanwtf.kaon.prediction

/** Suggestions for the word being typed. Real implementation lands in the prediction PR. */
interface Predictor {
    fun suggest(prefix: String, previousWord: String?, max: Int = 3): List<String>
}
