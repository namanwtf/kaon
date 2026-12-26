package io.github.namanwtf.kaon.writing

import java.io.Closeable

/**
 * Something that continues a prompt: the real one is llama.cpp with the downloaded model (:writingengine, native); the tests
 * use a fake. [generate] blocks and runs on one background thread, one call at a time; [cancel] may be called from any thread
 * and stops the running call soon (at its next token). [close] frees the model (its memory); a later call opens it again.
 */
interface WritingEngine : Closeable {
    /** The engine can run on this phone (its library loads, the model opens). Opening is done here, on the caller's thread. */
    fun available(): Boolean

    /** How many tokens [text] is for the model (special tokens of the template read as such), or -1 when it cannot say. */
    fun countTokens(text: String): Int

    /** What the model writes after [prompt], at most [maxTokens] tokens. */
    fun generate(prompt: WritingPrompt.Prompt, maxTokens: Int): Generation

    /**
     * Forgets an earlier [cancel]: called by the one thread that runs requests, before each one (so that a cancel that comes
     * while a request starts is never lost: see WritingService).
     */
    fun reset() {}

    /** Stops the running [generate] (it returns [Generation.Cancelled]). */
    fun cancel()

    sealed interface Generation {
        data class Text(val text: String, val promptTokens: Int, val outTokens: Int) : Generation
        data object Cancelled : Generation
        data object TooLong : Generation
        data class Failed(val reason: String) : Generation
    }
}
