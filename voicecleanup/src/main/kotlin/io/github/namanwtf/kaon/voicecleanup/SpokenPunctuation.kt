package io.github.namanwtf.kaon.voicecleanup

/**
 * Spoken punctuation / commands ("period", "comma", "question mark", "new line", "new paragraph", "exclamation
 * mark"...), only when [CleanOptions.spokenPunctuation] is on.
 *
 * Unambiguous commands ("question mark", "new line", "exclamation mark") always fire. The ambiguous ones ("full
 * stop", "period", "comma", "colon", "semicolon") fire only when the word before is not a determiner, preposition or
 * similar blocker ("the period of", "a comma splice", "I need a full stop", "come to a full stop") and the command is
 * not the very first word. Longer phrases win over shorter ones ("dot dot dot" before nothing, "new paragraph" before "new line").
 */
internal object SpokenPunctuation {
    fun apply(ctx: Ctx) {
        val commands = ctx.spokenCommands
        if (commands.isEmpty()) return
        val blockers = ctx.commandBlockers
        var i = 0
        while (i < ctx.t.size) {
            val c = commands.firstOrNull { ctx.matches(i, it.words) && allowed(ctx, i, it, blockers) }
            if (c == null) {
                i++
                continue
            }
            val j = i + c.words.size
            val first = ctx.t[i]
            val span = ctx.t.subList(i, j)
            val start = span.minOf { it.start }
            val end = span.maxOf { it.end }
            val replacementText = when (c.kind) {
                SpokenKind.NEWLINE -> "\n"
                SpokenKind.PARAGRAPH -> "\n\n"
                else -> c.symbol
            }
            ctx.record(EditType.SPOKEN_PUNCTUATION, i, j, replacementText)
            val wasSpace = first.space
            val repl = ArrayList<Tok>()
            when (c.kind) {
                SpokenKind.NEWLINE -> repl += Tok("\n", TK.NEWLINE, false, start, end)
                SpokenKind.PARAGRAPH -> {
                    repl += Tok("\n", TK.NEWLINE, false, start, end)
                    repl += Tok("\n", TK.NEWLINE, false, start, end)
                }
                SpokenKind.OPEN_BRACKET -> repl += Tok(c.symbol, TK.PUNCT, wasSpace, start, end)
                else -> repl += Tok(c.symbol, TK.PUNCT, false, start, end)
            }
            ctx.t.subList(i, j).clear()
            ctx.t.addAll(i, repl)
            var k = i + repl.size
            // the engine often wrote its own punctuation after the word ("period."): drop the duplicate
            val isTermOrComma = c.kind == SpokenKind.SYMBOL && (c.symbol in setOf(".", "?", "!", ",", "…"))
            if (isTermOrComma) {
                while (k < ctx.t.size && ctx.t[k].kind == TK.PUNCT && ctx.t[k].text in setOf(".", ",", "?", "!") &&
                    !ctx.t[k].space
                ) {
                    ctx.t.removeAt(k)
                }
            }
            if (c.kind == SpokenKind.OPEN_BRACKET && k < ctx.t.size) ctx.t[k].space = false
            i = k
        }
    }

    private fun allowed(ctx: Ctx, i: Int, c: SpokenCommand, blockers: Set<String>): Boolean {
        if (!c.ambiguous) return true
        if (i == 0) return false
        val prev = ctx.t[i - 1]
        if (prev.kind == TK.PUNCT || prev.isNewline) return false
        if (prev.norm in blockers) return false
        return true
    }
}
