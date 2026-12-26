package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.swipe.SwipeNextWordModel

/**
 * The "Better suggestions" download of a language ([KdlmModel]) as the swipe decoder asks it ([SwipeNextWordModel]): the
 * probability of a word after [previous] (the words before the swipe in its sentence, oldest first, lower case, at most the
 * last two count; empty at the start of a sentence). Nothing is read when this is made: the model's place for the words before
 * is looked up at the first question, which comes on the decoding thread (the model is a file mapped into memory, and its
 * pages may have to be read). Reads only.
 */
class KdlmSwipeModel(private val model: KdlmModel, private val previous: List<String>) : SwipeNextWordModel {
    private val context by lazy(LazyThreadSafetyMode.PUBLICATION) { model.context(previous) }

    /** After a word the model does not know ("" is none of its words): the pair model of the unknown word only. */
    private val anyWord by lazy(LazyThreadSafetyMode.PUBLICATION) { model.context(listOf(""), knownStart = false) }

    override val knowsPrevious: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) { previous.isEmpty() || model.knows(previous.last()) }

    override fun probability(key: String): Double = model.probability(context, key).toDouble()

    override fun probabilityAfterAnyWord(key: String): Double = model.probability(anyWord, key).toDouble()
}
