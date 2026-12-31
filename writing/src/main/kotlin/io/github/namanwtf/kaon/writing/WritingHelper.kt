package io.github.namanwtf.kaon.writing

/**
 * One request of writing help, from the field's text to a suggestion (docs/WRITING_HELP.md): checks the length, builds the
 * prompt ([WritingPrompt]), runs the [engine] and cleans what it wrote ([WritingResult]). The text and the suggestion are never
 * kept or written anywhere; only the outcome and the time it took come back.
 */
class WritingHelper(
    private val engine: WritingEngine,
    /** The chat template of the model the engine runs (WritingModelPin.template). */
    private val template: WritingPrompt.Template = WritingPrompt.Template.GRANITE,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    sealed interface Result {
        /** A suggestion for the text ([text]), different from it. */
        data class Done(val text: String, val millis: Long) : Result

        /** The model gave the text back as it was (Proofread: nothing to correct). */
        data object NoChange : Result
        data object Empty : Result
        data object TooLong : Result

        /** The engine or the model is not on the phone, or did not load. */
        data object NotInstalled : Result
        data object Cancelled : Result

        /** The model wrote nothing usable. */
        data object Nothing : Result
        data class Failed(val reason: String) : Result
    }

    /**
     * [variant] 0 asks for the suggestion; 1 and 2 for other versions of it (Try again: the instruction in other words,
     * [WritingPrompt.instruction]), 3 for the first again, and so on. [checked] false (*Check suggestions* off): the prompt and
     * the cleaning as Writing help first came, every suggestion shown ([WritingResult.plausible] and "it is already correct"
     * not read).
     */
    fun rewrite(text: String, style: WritingStyle, variant: Int = 0, checked: Boolean = true): Result {
        val t = text.trim()
        if (t.isEmpty()) return Result.Empty
        if (t.length > MAX_CHARS) return Result.TooLong
        val started = clock()
        if (!engine.available()) return Result.NotInstalled
        val tokens = engine.countTokens(WritingPrompt.sanitize(t)).takeIf { it > 0 } ?: (t.length / 3 + 1)
        return when (val g = engine.generate(
            WritingPrompt.build(style, t, template, variant.coerceAtLeast(0) % WritingPrompt.VERSIONS, checked),
            WritingPrompt.maxNewTokens(style, tokens),
        )) {
            is WritingEngine.Generation.Text -> {
                val s = WritingResult.clean(g.text, t, checked)
                when {
                    s == null -> Result.Nothing
                    // the text given back unchanged: for Proofread it is right; for a rewrite (a rude text "made formal", a
                    // text in a language the model hardly knows) it is no rewrite, not a sign that nothing needs one
                    WritingResult.same(s, t) -> if (checked && style != WritingStyle.PROOFREAD) Result.Nothing else Result.NoChange
                    checked && style == WritingStyle.PROOFREAD && WritingResult.saysUnchanged(s, t) -> Result.NoChange
                    checked && !WritingResult.plausible(style, t, s) -> Result.Nothing
                    else -> Result.Done(s, clock() - started)
                }
            }
            WritingEngine.Generation.Cancelled -> Result.Cancelled
            WritingEngine.Generation.TooLong -> Result.TooLong
            is WritingEngine.Generation.Failed -> Result.Failed(g.reason)
        }
    }

    companion object {
        /**
         * The longest text the panel sends: about a long message (some 150–200 words of English); longer text is refused, not
         * cut, so the user selects a part. It keeps a request within a few seconds on a phone and within the engine's context.
         */
        const val MAX_CHARS = 1000

        /** The model's context: the prompt and the answer together (its memory, the KV cache, is about 28 KB a token). */
        const val CONTEXT_TOKENS = 1024
    }
}
