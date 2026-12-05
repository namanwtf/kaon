package io.github.namanwtf.kaon.voicecleanup

/**
 * Optional "obvious" spoken numbers -> digits ([CleanOptions.numbersAsDigits], off by default). English words only.
 *
 * Converted: a spelled number of 10 or more ("twelve", "twenty five", "one hundred and five", "twenty-five"), or any
 * number followed by a unit (pm, am, percent, dollars, km, kg...: "five pm" -> "5 pm", "fifty percent" -> "50%").
 * Left alone: single digits in prose ("five apples", "one of them"), "a hundred", and two number phrases next to each
 * other ("twenty twenty four", "five thirty"), because the right reading is unclear.
 */
internal object NumberRules {
    private val UNITS = setOf(
        "pm", "am", "percent", "dollars", "dollar", "bucks", "rupees", "rupee", "euros", "euro", "pounds", "cents",
        "degrees", "km", "kg", "kilometers", "kilometres", "kilograms", "kilos", "miles", "meters", "metres", "cm",
        "mm", "gb", "mb", "kb", "ghz", "mhz", "mph", "kmph", "grams", "litres", "liters", "ml",
    )

    fun apply(ctx: Ctx) {
        val words = LanguagePacks.EN.numberWords
        if (ctx.packs.none { it.id == "en" }) return
        var i = 0
        while (i < ctx.t.size) {
            val tok = ctx.t[i]
            if (!tok.isWord) {
                i++
                continue
            }
            val n = ctx.numberAt(i, words)
            if (n == null) {
                i++
                continue
            }
            val first = tok.norm.substringBefore('-')
            val unit = ctx.t.getOrNull(n.end)?.takeIf { it.isWord }?.norm
            val hasUnit = unit != null && unit in UNITS
            var chainEnd = n.end
            var adjacent = false
            while (true) {
                val nx = ctx.numberAt(chainEnd, words) ?: break
                adjacent = true
                chainEnd = nx.end
            }
            val startsWithScale = first == "hundred" || first == "thousand" || first == "million"
            if (adjacent) {
                i = chainEnd // "twenty twenty four", "five thirty": ambiguous, leave the whole run
                continue
            }
            if (startsWithScale || !(n.value >= 10 || hasUnit)) {
                i = n.end
                continue
            }
            val percent = hasUnit && unit == "percent"
            val endExclusive = if (percent) n.end + 1 else n.end
            val span = ctx.t.subList(i, endExclusive)
            val start = span.minOf { it.start }
            val end = span.maxOf { it.end }
            val digits = Tok(n.value.toString(), TK.NUMBER, tok.space, start, end)
            ctx.record(EditType.NUMBER_TO_DIGITS, i, endExclusive, if (percent) "${n.value}%" else n.value.toString())
            ctx.t.subList(i, endExclusive).clear()
            ctx.t.add(i, digits)
            if (percent) ctx.t.add(i + 1, Tok("%", TK.PUNCT, false, start, end))
            i += if (percent) 2 else 1
        }
    }
}
