package io.github.namanwtf.kaon.voicecleanup

/**
 * Stutters and immediate repetitions.
 *
 *  - Partial-word stutter: "w-wait" -> "wait", "I-I" -> "I", "th-the" -> "the". Only a one-letter prefix or one of a
 *    few typical stutter onsets (th, wh, sh, ch, st, sp...) counts, so real hyphenated words ("re-read", "e-mail",
 *    "t-shirt", "co-op") stay.
 *  - Same word repeated: function words ("I I I", "the the", "to to") collapse from two copies on (a word that is
 *    legitimately doubled, "had had", "that that", only from three); other words from three copies on ("want want
 *    want"); emphasis words ("no no", "very very", "bye bye") are never touched. Numbers are never touched.
 *  - A capitalised second copy ("the The", "The The") is not a stutter (band and proper names), except for "I".
 *  - Repeated phrase: "I want I want to go" -> "I want to go" when the phrase starts with a function word.
 */
internal object StutterRules {

    private val ONSETS = setOf(
        "th", "wh", "sh", "ch", "st", "sp", "sc", "sk", "sl", "sm", "sn", "sw", "tr", "tw", "pr", "pl", "br", "bl",
        "gr", "gl", "fr", "fl", "cl", "cr", "dr",
    )

    fun apply(ctx: Ctx) {
        var changed = true
        var guard = 0
        while (changed && guard++ < 50) {
            changed = false
            changed = partial(ctx) or changed
            changed = unigrams(ctx) or changed
            changed = phrases(ctx) or changed
        }
    }

    private fun partial(ctx: Ctx): Boolean {
        var any = false
        for (i in ctx.t.indices) {
            val tok = ctx.t[i]
            if (!tok.isWord || '-' !in tok.text) continue
            val parts = tok.text.split('-')
            if (parts.size < 2 || parts.any { it.isEmpty() }) continue
            val last = parts.last()
            val lastLower = last.lowercase()
            val prefixes = parts.dropLast(1)
            val ok = prefixes.all { p ->
                val pl = p.lowercase()
                lastLower.startsWith(pl) && (pl.length == 1 || (pl.length <= 3 && (pl in ONSETS || pl == lastLower)))
            }
            if (!ok || last.length < 2 && prefixes.any { it.length > 1 }) continue
            // keep the capital of the first fragment ("W-wait" at sentence start)
            val replacement = if (parts.first()[0].isUpperCase() && last[0].isLowerCase()) last.replaceFirstChar { it.uppercase() } else last
            ctx.record(EditType.STUTTER, i, i + 1, replacement)
            tok.text = replacement
            any = true
        }
        return any
    }

    private fun isStutterable(ctx: Ctx, tok: Tok) = tok.isWord && tok.text.any { it.isLetter() }

    private fun unigrams(ctx: Ctx): Boolean {
        val t = ctx.t
        var i = 0
        var any = false
        while (i < t.size) {
            val a = t[i]
            if (!isStutterable(ctx, a)) {
                i++
                continue
            }
            val norm = a.norm
            var j = i + 1
            var count = 1
            var commaSeparated = false
            while (j < t.size) {
                var k = j
                var viaComma = false
                if (t[k].isComma && k + 1 < t.size) {
                    k++
                    viaComma = true
                }
                val b = t[k]
                if (!b.isWord || b.norm != norm) break
                if (b.startsUpper && !a.startsUpper && norm != "i") break // "the The"
                if (b.startsUpper && norm != "i" && !norm.startsWith("i'")) break // names: "The The"
                if (viaComma) commaSeparated = true
                count++
                j = k + 1
            }
            if (count >= 2 && shouldCollapse(ctx, norm, count, commaSeparated)) {
                ctx.record(EditType.STUTTER, i, j, a.text)
                ctx.remove(i + 1, j)
                any = true
            }
            i++
        }
        return any
    }

    private fun shouldCollapse(ctx: Ctx, norm: String, count: Int, viaComma: Boolean): Boolean {
        if (norm in ctx.emphasisWords) return false
        val isFunction = norm in ctx.functionWords
        if (viaComma && (!isFunction || norm in ctx.legitimateDoubles)) return false
        return when {
            isFunction && norm in ctx.legitimateDoubles -> count >= 3
            isFunction -> count >= 2
            else -> count >= 3
        }
    }

    private fun phrases(ctx: Ctx): Boolean {
        val t = ctx.t
        var any = false
        var i = 0
        while (i < t.size) {
            var done = false
            for (n in 3 downTo 2) {
                if (i + 2 * n > t.size) continue
                if (!(0 until 2 * n).all { t[i + it].isWord }) continue
                val first = t[i].norm
                if (first !in ctx.functionWords) continue
                val same = (0 until n).all { t[i + it].norm == t[i + n + it].norm }
                if (!same) continue
                if ((0 until n).all { t[i + it].norm == first }) continue // plain repetition: unigram rule decides
                if (t[i + n].startsUpper && t[i + n].norm != "i" && !t[i + n].norm.startsWith("i'")) continue
                ctx.record(EditType.STUTTER, i, i + 2 * n, (0 until n).joinToString(" ") { t[i + it].text })
                ctx.remove(i + n, i + 2 * n)
                any = true
                done = true
                break
            }
            if (!done) i++
        }
        return any
    }
}
