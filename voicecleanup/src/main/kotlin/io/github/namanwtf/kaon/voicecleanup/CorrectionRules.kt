package io.github.namanwtf.kaon.voicecleanup

import kotlin.math.max

/**
 * Spoken self-corrections. Conservative by design: nothing is changed unless an explicit cue is present AND the
 * thing said after the cue has the same kind as something said shortly before it. When unsure, the text is left as is.
 *
 * Cues ([LanguagePack.correctionMarkers]):
 *  - strong ("no wait", "wait no", "actually no", "or rather", "make that", "no sorry", "oh wait", "correction",
 *    "sorry I mean"): fire with or without commas;
 *  - weak ("sorry", "I mean", "rather"): need a comma before them, and what follows must end the clause.
 *
 * What gets replaced (the closest earlier item of the same kind, in the same sentence, at most 6 words back):
 *  1. NUMBER: "at 5, no wait, 6" -> "at 6";  "five pm, I mean, six pm" -> "six pm". Digits or spelled numbers.
 *  2. NAME (capitalised words): "send it to John, sorry, Jane" -> "send it to Jane".
 *  3. RESTART: the corrected clause begins again with the same two words: "let's meet at the cafe, no wait, let's
 *     meet at the library" -> "let's meet at the library".
 *  4. WORD (strong cues only): a single plain word right before the cue and a single plain word after it: "I like
 *     cats, no wait, dogs" -> "I like dogs". Never when either is a function word, when the old word follows a
 *     negation/auxiliary/modal ("don't know"), and never when the new word is just an addition ("it is tall, no
 *     wait, very tall" is kept). Weak cues never replace a plain word: "I can't go, sorry, tomorrow" and "I don't
 *     know, I mean, maybe" are ordinary speech.
 *  A function word that repeats the one before the old item is absorbed: "at 5, no wait, at 6" -> "at 6".
 *  A cue at the start of a sentence may reach into the previous sentence, but only if the correction ends the
 *  utterance or sentence ("Meet at five. No wait, six." -> "Meet at six.").
 *
 * "scratch that" / "strike that": only when it is a clause of its own (it starts the utterance or a sentence, or
 * follows a comma, and the clause ends right after it). It then drops the previous clause = the text since the last
 * comma or sentence end (excluding the punctuation right before the cue). "I'll be late, scratch that" -> "" ;
 * "Hello John, I'll be late, scratch that, see you" -> "Hello John, see you". Mid-sentence verb phrases ("I have to
 * scratch that itch", "he said scratch that") are never edits.
 */
internal object CorrectionRules {

    private val CONJUNCTIONS = setOf("and", "or", "but", "nor", "then")

    /** Negations, auxiliaries and modals: a plain word right after one of these is never swapped by a cue. */
    private val NEGATION_AUX_MODAL = setOf(
        "not", "no", "never", "cannot", "don't", "doesn't", "didn't", "can't", "couldn't", "won't", "wouldn't",
        "shouldn't", "isn't", "aren't", "wasn't", "weren't", "haven't", "hasn't", "hadn't", "mustn't", "needn't",
        "do", "does", "did", "can", "could", "will", "would", "shall", "should", "may", "might", "must", "need",
        "i'll", "we'll", "you'll", "he'll", "she'll", "they'll", "i'd", "we'd", "you'd", "let's",
    )

    fun apply(ctx: Ctx) {
        val scratch = ctx.scratchMarkers
        val markers = ctx.correctionMarkers
        var i = 0
        var guard = 0
        while (i < ctx.t.size && guard++ < 2000) {
            val s = scratch.firstOrNull { ctx.matches(i, it) }
            if (s != null && isStandaloneClause(ctx, i, s.size)) {
                i = scratchThat(ctx, i, s.size)
                continue
            }
            val m = markers.firstOrNull { ctx.matches(i, it.words) }
            if (m != null) {
                val next = tryCorrection(ctx, i, m)
                if (next != null) {
                    i = next
                    continue
                }
            }
            i++
        }
    }

    // ---- scratch that ------------------------------------------------------------------------------------------

    /** Words after which "scratch that" is reported speech or a command to somebody else, not a spoken edit. */
    private val REPORTING = setOf(
        "said", "says", "say", "saying", "told", "tell", "tells", "wrote", "write", "writes", "typed", "type", "types",
        "yelled", "shouted", "asked", "ask", "whispered", "replied", "answered",
    )

    /**
     * "scratch that" is a spoken edit only when it is a clause of its own: it starts the utterance/sentence or follows
     * a comma, and it is followed by the end of the clause (comma, sentence end, line break or the end of the text).
     * Mid-sentence uses ("I have to scratch that itch", "I'll scratch that off the list", "let's strike that deal",
     * "Please don't scratch that", "he said scratch that") are ordinary verb phrases and are left alone.
     */
    private fun isStandaloneClause(ctx: Ctx, i: Int, len: Int): Boolean {
        val t = ctx.t
        val end = i + len
        val endsClause = end >= t.size || t[end].isComma || ctx.isTerm(end)
        if (!endsClause) return false
        if (i == 0 || ctx.isTerm(i - 1)) return true
        if (!t[i - 1].isComma) return false
        // after a comma: not when the comma only closes a reporting verb ("he said, scratch that")
        var p = i - 2
        while (p >= 0 && t[p].isComma) p--
        return p < 0 || !(t[p].isWord && t[p].norm in REPORTING)
    }

    private fun scratchThat(ctx: Ctx, i: Int, len: Int): Int {
        val t = ctx.t
        var p = i - 1
        while (p >= 0 && (t[p].isComma || t[p].isTermPunct)) p--
        var start = i
        if (p >= 0 && !t[p].isNewline) {
            var q = p
            while (q >= 0 && !ctx.isTerm(q) && !t[q].isComma) q--
            start = q + 1
        }
        var end = i + len
        while (end < t.size && t[end].isComma) end++
        val atSentenceStart = Tokens.isSentenceStart(t, i)
        if (atSentenceStart && end < t.size && t[end].isTermPunct && t[end].text == ".") end++
        ctx.record(EditType.SCRATCH_THAT, start, end, "")
        ctx.remove(start, end)
        return max(0, start - 1)
    }

    // ---- value corrections -------------------------------------------------------------------------------------

    private enum class Kind { NUMBER, NAME }

    private fun tryCorrection(ctx: Ctx, i: Int, m: CorrectionMarker): Int? {
        val t = ctx.t
        if (i == 0) return null
        val j = i + m.words.size
        val crossSentence = Tokens.isSentenceStart(t, i)
        val commaBefore = t[i - 1].isComma
        if (!m.strong && (!commaBefore || crossSentence)) return null
        var rs0 = j
        while (rs0 < t.size && t[rs0].isComma) rs0++
        if (rs0 >= t.size || ctx.isTerm(rs0)) return null

        val sStart = if (crossSentence) Tokens.sentenceStart(t, i - 1) else Tokens.sentenceStart(t, i)
        val wEnd = if (crossSentence) i - 1 else i
        val wStart = max(sStart, wEnd - 16)
        if (wEnd <= wStart) return null

        for (s in 0..2) {
            val rs = rs0 + s
            if (rs >= t.size || ctx.isTerm(rs)) break
            if (s > 0 && !(0 until s).all { t[rs0 + it].isWord && t[rs0 + it].norm in ctx.functionWords }) break
            ctx.numberAt(rs)?.let { n ->
                replaceTyped(ctx, Kind.NUMBER, i, rs0, s, n.end, m, crossSentence, sStart, wStart, wEnd)?.let { return it }
            }
            val ne = ctx.nameEnd(rs)
            if (ne > rs) {
                replaceTyped(ctx, Kind.NAME, i, rs0, s, ne, m, crossSentence, sStart, wStart, wEnd)?.let { return it }
            }
        }
        if (!crossSentence) restart(ctx, i, rs0, sStart)?.let { return it }
        // Weak cues ("sorry", "I mean", "rather", "matlab") never replace a plain word: "I don't know, I mean, maybe",
        // "I can't go, sorry, tomorrow", "We should leave, rather soon" are not corrections. Numbers, names and
        // restarts (above) are the only things they may replace.
        if (!m.strong) return null
        return replaceWord(ctx, i, rs0, m, crossSentence, sStart, wEnd)
    }

    private fun replaceTyped(
        ctx: Ctx, kind: Kind, i: Int, rs0: Int, s: Int, re: Int, m: CorrectionMarker,
        crossSentence: Boolean, sStart: Int, wStart: Int, wEnd: Int,
    ): Int? {
        val t = ctx.t
        val rs = rs0 + s
        // closest earlier item of the same kind
        var ls = -1
        var le = -1
        var p = wStart
        while (p < wEnd) {
            val end = when (kind) {
                Kind.NUMBER -> ctx.numberAt(p)?.end?.takeIf { it <= wEnd } ?: -1
                Kind.NAME -> {
                    val ne = ctx.nameEnd(p)
                    if (ne > p && ne <= wEnd && (p != sStart || onlyCommasUntil(ctx, ne, wEnd))) ne else -1
                }
            }
            if (end > p) {
                ls = p; le = end; p = end
            } else p++
        }
        if (ls < 0) return null
        if (kind == Kind.NUMBER) {
            // multi-part numbers ("555 1234", "five thirty") are ambiguous: leave the text alone
            val before = ls > 0 && (t[ls - 1].isNumber || ctx.numberAt(ls - 1)?.end == ls)
            val afterOld = le < t.size && (t[le].isNumber || ctx.numberAt(le) != null)
            val afterNew = re < t.size && (t[re].isNumber || ctx.numberAt(re) != null)
            if (before || afterOld || afterNew) return null
        }
        // what lies between the old item and the cue
        var bEnd = i
        while (bEnd > le && t[bEnd - 1].isComma) bEnd--
        if (crossSentence) bEnd = i // keep the sentence terminator in between
        val between = t.subList(le, bEnd).toList()
        val betweenWords = between.count { it.isWord || it.isNumber }
        if (betweenWords > 6) return null
        if (!crossSentence && between.indices.any { ctx.isTerm(le + it) }) return null
        if (s > 0) {
            if (ls - s < sStart) return null
            for (k in 0 until s) if (t[ls - s + k].norm != t[rs0 + k].norm) return null
        }
        val after = t.subList(re, t.size).toList()
        val bWordNorms = between.filter { it.isWord || it.isNumber }.map { it.norm }
        val dup = bWordNorms.isNotEmpty() && after.size >= bWordNorms.size &&
            bWordNorms.indices.all { after[it].norm == bWordNorms[it] && (after[it].isWord || after[it].isNumber) }
        if (crossSentence) {
            if (after.isNotEmpty() && !Tokens.isTerminator(after, 0)) return null
        } else if (!m.strong) {
            val ok = after.isEmpty() || Tokens.isTerminator(after, 0) || after[0].isComma || dup
            if (!ok) return null
        }
        val replacement = t.subList(rs, re).toList()
        var keptBetween = between
        if (crossSentence && keptBetween.isNotEmpty() && after.isNotEmpty() && Tokens.isTerminator(after, 0)) {
            keptBetween = keptBetween.dropLastWhile { it.isTermPunct }
        }
        val keptAfter = if (dup) after.drop(bWordNorms.size) else after
        replacement[0].space = t[ls].space
        val replacementText = render(replacement + keptBetween)
        ctx.record(EditType.SELF_CORRECTION, ls, re, replacementText)
        val rebuilt = ArrayList<Tok>(t.size)
        rebuilt.addAll(t.subList(0, ls))
        rebuilt.addAll(replacement)
        rebuilt.addAll(keptBetween)
        rebuilt.addAll(keptAfter)
        ctx.t = rebuilt
        return max(0, ls - 1)
    }

    private fun onlyCommasUntil(ctx: Ctx, from: Int, to: Int): Boolean {
        for (k in from until to) if (!ctx.t[k].isComma) return false
        return true
    }

    /** "let's meet at the cafe, no wait, let's meet at the library": drop the clause that is restarted. */
    private fun restart(ctx: Ctx, i: Int, rs0: Int, sStart: Int): Int? {
        val t = ctx.t
        if (rs0 + 1 >= t.size || !t[rs0].isWord || !t[rs0 + 1].isWord) return null
        val a = t[rs0].norm
        val b = t[rs0 + 1].norm
        var p = i - 2
        while (p >= sStart) {
            if (t[p].isWord && t[p + 1].isWord && t[p].norm == a && t[p + 1].norm == b && p + 1 < i) {
                ctx.record(EditType.SELF_CORRECTION, p, rs0, "")
                ctx.remove(p, rs0)
                return max(0, p - 1)
            }
            p--
        }
        return null
    }

    /** "I like cats, I mean dogs" -> "I like dogs": one plain word replaces the plain word before the cue. */
    private fun replaceWord(ctx: Ctx, i: Int, rs0: Int, m: CorrectionMarker, crossSentence: Boolean, sStart: Int, wEnd: Int): Int? {
        val t = ctx.t
        var li = (if (crossSentence) wEnd else i) - 1
        while (li >= 0 && t[li].isComma) li--
        if (li < sStart) return null
        val l = t[li]
        if (!l.isWord || l.startsUpper || l.norm in ctx.functionWords || !l.text.all { it.isLetter() }) return null
        if (ctx.numberAt(li) != null) return null
        // the old word is the object of a negation / auxiliary / modal ("I don't know, no wait, ...")
        if (li - 1 >= sStart && t[li - 1].isWord && t[li - 1].norm in NEGATION_AUX_MODAL) return null
        for (s in 0..2) {
            val ri = rs0 + s
            if (ri >= t.size || ctx.isTerm(ri)) break
            if (s > 0) {
                if (!(0 until s).all { t[rs0 + it].isWord && t[rs0 + it].norm in ctx.functionWords }) break
                if (li - s < sStart) break
                if (!(0 until s).all { t[li - s + it].norm == t[rs0 + it].norm }) break
            }
            val r = t[ri]
            if (!r.isWord || r.startsUpper || r.norm in ctx.functionWords || !r.text.all { it.isLetter() }) continue
            if (l.norm == r.norm || ctx.numberAt(ri) != null) continue
            val a0 = t.getOrNull(ri + 1)
            val endsClause = a0 == null || Tokens.isTerminator(t, ri + 1)
            if (crossSentence) {
                if (!endsClause) continue
            } else if (m.strong) {
                if (a0 != null && !endsClause && (a0.norm == l.norm || a0.norm in CONJUNCTIONS || a0.isComma)) continue
            } else if (!endsClause) continue
            // keep what is before the old word and after the new one; in the cross-sentence case also the terminator
            val between = if (crossSentence) t.subList(li + 1, i).toList().dropLastWhile { it.isComma } else emptyList()
            val keptBetween = if (crossSentence && a0 != null && endsClause) between.dropLastWhile { it.isTermPunct } else between
            r.space = l.space
            ctx.record(EditType.SELF_CORRECTION, li, ri + 1, r.text)
            val rebuilt = ArrayList<Tok>(t.size)
            rebuilt.addAll(t.subList(0, li))
            rebuilt.add(r)
            rebuilt.addAll(keptBetween)
            rebuilt.addAll(t.subList(ri + 1, t.size))
            ctx.t = rebuilt
            return max(0, li - 1)
        }
        return null
    }

    private fun render(tokens: List<Tok>): String {
        val sb = StringBuilder()
        for ((k, tok) in tokens.withIndex()) {
            if (k > 0 && tok.space) sb.append(' ')
            sb.append(tok.text)
        }
        return sb.toString()
    }
}
