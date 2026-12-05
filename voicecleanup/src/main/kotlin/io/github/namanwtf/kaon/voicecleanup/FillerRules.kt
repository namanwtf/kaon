package io.github.namanwtf.kaon.voicecleanup

/** Filler removal, driven by the [LanguagePack.fillers] tables. See [FillerContext] for where each may go. */
internal object FillerRules {

    /** Pass 1: sounds that are never words (um, uh, er, hmm...). Runs before self-corrections. */
    fun removePure(ctx: Ctx) = run(ctx, pure = true)

    /** Pass 2: filler words that are also real words, only in their safe contexts. Runs after self-corrections. */
    fun removeContextual(ctx: Ctx) = run(ctx, pure = false)

    private fun run(ctx: Ctx, pure: Boolean) {
        val rules = ctx.fillerRules.filter { (FillerContext.ALWAYS in it.contexts) == pure }
        if (rules.isEmpty()) return
        var i = 0
        while (i < ctx.t.size) {
            val tok = ctx.t[i]
            if (!tok.isWord) {
                i++
                continue
            }
            var removed = false
            for (rule in rules) {
                if (!ctx.matches(i, rule.phrase)) continue
                val j = i + rule.phrase.size
                if (pure) {
                    // "Ah!" is an exclamation, not a hesitation
                    if (rule.phrase[0].startsWith("ah") && j < ctx.t.size && ctx.t[j].text == "!") continue
                    removeWithPunctuation(ctx, i, j)
                    removed = true
                    break
                }
                val k = contextualEnd(ctx, i, j, rule) ?: continue
                removeWithPunctuation(ctx, i, k)
                removed = true
                break
            }
            if (!removed) i++ // after a removal re-examine the same index
        }
    }

    private val CLAUSE_STARTERS = setOf(
        "and", "but", "or", "so", "because", "i", "we", "you", "he", "she", "they", "it", "i'm", "i'll", "i've", "i'd",
        "we're", "you're", "they're", "it's", "that's", "there",
        // adverbs and answers that open a new clause: "I don't know, you know, maybe" keeps its comma
        "maybe", "perhaps", "probably", "anyway", "now", "okay", "ok", "yes", "no", "sure", "honestly", "however",
        "otherwise", "still", "hopefully", "then", "whatever",
    )

    /** True if a removable (non-pure) filler phrase starts at token [idx]. */
    private fun startsContextualFiller(ctx: Ctx, idx: Int): Boolean =
        ctx.fillerRules.any { FillerContext.ALWAYS !in it.contexts && ctx.matches(idx, it.phrase) }

    /** End (exclusive) of the span to remove when [rule] is in a removable context at [i, j), or null. */
    private fun contextualEnd(ctx: Ctx, i: Int, j: Int, rule: FillerRule): Int? {
        val t = ctx.t
        val atStart = Tokens.isSentenceStart(t, i)
        val commaBefore = i > 0 && t[i - 1].isComma
        val commaAfter = j < t.size && t[j].isComma
        val atEnd = j >= t.size || ctx.isTerm(j)
        val c = rule.contexts
        if (FillerContext.DOUBLED in c && ctx.matches(j, rule.phrase)) return j + rule.phrase.size
        if (FillerContext.LEADING_COMMA in c && atStart && commaAfter) return j
        if (FillerContext.LEADING in c && atStart && !atEnd) return j
        if (FillerContext.COMMA_DELIMITED in c && commaBefore && (commaAfter || atEnd)) return j
        if (FillerContext.TRAILING_COMMA in c && commaBefore && atEnd) return j
        return null
    }

    /**
     * Remove tokens [i, j) plus the commas that only existed to set the filler off:
     *  "Um, I think" -> "I think";  "so it was, like, huge" -> "so it was huge" (after a function word both commas
     *  go) but "Well, you know, I think" -> "Well, I think" (one comma stays);  "fine, um." -> "fine."
     */
    private fun removeWithPunctuation(ctx: Ctx, i: Int, j: Int) {
        val t = ctx.t
        var start = i
        var end = j
        val commaBefore = i > 0 && t[i - 1].isComma
        val commaAfter = j < t.size && t[j].isComma
        val atSentenceStart = Tokens.isSentenceStart(t, i)
        val atEnd = j >= t.size || ctx.isTerm(j)
        when {
            commaBefore && commaAfter -> {
                // The filler sat between two commas ("I went, you know, to the store"). Both commas only existed to
                // set it off, so both go -- unless the first one is a real boundary: after an opening interjection
                // ("Well, you know, I think so"), before a conjunction / new subject ("home, you know, and slept"),
                // or when another filler follows and still needs its own comma ("is, um, like, really").
                val before = if (i - 2 >= 0) t[i - 2] else null
                val after = t.getOrNull(j + 1)
                val beforeIsFunctionWord = before != null && before.isWord && before.norm in ctx.functionWords
                val keepFirst = before != null && !ctx.isTerm(i - 2) && (
                    startsContextualFiller(ctx, j + 1) ||
                        (!beforeIsFunctionWord && (
                            Tokens.isSentenceStart(t, i - 2) ||
                                (after != null && after.isWord && after.norm in CLAUSE_STARTERS)
                            ))
                    )
                if (keepFirst) {
                    end = j + 1
                } else {
                    start = i - 1
                    end = j + 1
                }
            }
            commaAfter && atSentenceStart -> end = j + 1
            commaBefore && atEnd -> start = i - 1
            commaAfter -> end = j + 1 // pause after the filler: "so um, yes" -> "so yes"
        }
        ctx.record(EditType.FILLER, start, end, "")
        ctx.remove(start, end)
    }
}
