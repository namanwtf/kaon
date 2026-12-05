package io.github.namanwtf.kaon.voicecleanup

/** Punctuation tidy-up, capitalisation, ending punctuation and the final rendering (spacing). */
internal object Formatter {
    private val CLOSERS = setOf(".", ",", ";", ":", "!", "?", "%", ")", "]", "}", "…", "।")
    private val OPENERS = setOf("(", "[", "{", "¿", "¡", "$", "£", "€", "#", "@")
    private val SENTENCE_OPENERS = setOf("\"", "'", "(", "[", "{", "“", "‘", "¿", "¡", "*")
    private val NEED_SPACE_AFTER = setOf(",", ";", "!", "?")
    private val PRONOUN_I = setOf("i", "i'm", "i'll", "i've", "i'd", "i'd've", "i'ma")

    /** Remove stray/duplicate commas and terminators left behind by earlier passes. */
    fun tidy(ctx: Ctx) {
        val t = ctx.t
        var i = 0
        while (i < t.size) {
            val tok = t[i]
            val prev = t.getOrNull(i - 1)
            val next = t.getOrNull(i + 1)
            val strayComma = tok.isComma && (
                prev == null || prev.isComma || prev.isNewline || Tokens.isTerminator(t, i - 1) ||
                    (next == null && !ctx.opts.spokenPunctuation) || (next != null && next.isTermPunct && Tokens.isTerminator(t, i + 1))
                )
            val strayTerm = tok.kind == TK.PUNCT && (tok.text == "." || tok.text == ",") && !tok.isComma &&
                (prev == null || prev.isNewline)
            val doubleTerm = tok.isTermPunct && prev != null && prev.isTermPunct && tok.space
            if (strayComma || strayTerm || doubleTerm) {
                if (i + 1 < t.size && i == 0) t[i + 1].space = false
                t.removeAt(i)
            } else i++
        }
    }

    fun capitalise(ctx: Ctx) {
        val t = ctx.t
        val i2I = ctx.packs.any { it.capitaliseI }
        var newSentence = true
        for (i in t.indices) {
            val tok = t[i]
            when {
                tok.isNewline -> newSentence = true
                tok.kind == TK.PUNCT && Tokens.isTerminator(t, i) -> newSentence = true
                tok.kind == TK.PUNCT && tok.text in SENTENCE_OPENERS -> {}
                tok.isWord -> {
                    if (newSentence) upperFirst(tok)
                    if (i2I && tok.norm in PRONOUN_I && tok.text[0] == 'i') tok.text = "I" + tok.text.substring(1)
                    newSentence = false
                }
                else -> newSentence = false
            }
        }
    }

    private fun upperFirst(tok: Tok) {
        val s = tok.text
        if (s.isEmpty() || !s[0].isLowerCase()) return
        if (s.drop(1).any { it.isUpperCase() }) return // iPhone, eBay
        tok.text = s.replaceFirstChar { it.uppercase() }
    }

    /** Append "." or "?" when the final sentence looks complete and has no terminal punctuation. */
    fun addEnding(ctx: Ctx) {
        val t = ctx.t
        if (t.isEmpty()) return
        val last = t.last()
        if (!(last.isWord || last.isNumber)) return
        var s = t.size - 1
        while (s > 0 && !Tokens.isTerminator(t, s - 1)) s--
        val sentence = t.subList(s, t.size)
        val words = sentence.filter { it.isWord || it.isNumber }
        if (words.size < 3) return
        if (t.size >= 2) {
            val p = t[t.size - 2]
            if (p.kind == TK.PUNCT && p.text in setOf(".", "@", "#", "/", "_", "-", "\\", ":") && !last.space) return
        }
        val norms = words.map { it.norm }
        val question = isQuestion(ctx, norms)
        if (!question && last.norm in ctx.incompleteEndings) return
        val devanagari = last.text.any { it in 'ऀ'..'ॿ' }
        val mark = if (question) "?" else if (devanagari) "।" else "."
        t.add(Tok(mark, TK.PUNCT, false, ctx.raw.length, ctx.raw.length))
        ctx.recordRaw(EditType.ENDING_PUNCTUATION, ctx.raw.length, ctx.raw.length, mark)
    }

    private fun isQuestion(ctx: Ctx, norms: List<String>): Boolean {
        val first = norms[0]
        val second = norms.getOrNull(1)
        for (p in ctx.packs) {
            if (first in p.questionStarters) {
                val blocked = p.nonQuestionFollowers[first]
                if (!(second != null && blocked != null && second in blocked)) return true
            }
            if (first in p.inversionStarters && second != null && second in p.inversionFollowers) {
                val blocked = p.nonQuestionFollowers[first]
                if (blocked == null || second !in blocked) return true
            }
        }
        return false
    }

    fun render(ctx: Ctx): String {
        val opts = ctx.opts
        val sb = StringBuilder()
        var prev: Tok? = null
        for (tok in ctx.t) {
            if (prev != null) {
                if (tok.isNewline || prev.isNewline) {
                    // no spaces around line breaks
                } else {
                    var space = tok.space
                    if (opts.fixSpacing) {
                        if (tok.kind == TK.PUNCT && tok.text in CLOSERS) space = false
                        else if (prev.kind == TK.PUNCT && prev.text in OPENERS) space = false
                        else if (prev.kind == TK.PUNCT && prev.text in NEED_SPACE_AFTER && (tok.isWord || tok.isNumber)) space = true
                    }
                    if (space) sb.append(' ')
                }
            }
            sb.append(if (tok.isNewline) "\n" else tok.text)
            prev = tok
        }
        return sb.toString().trim(' ', '\t')
    }
}
