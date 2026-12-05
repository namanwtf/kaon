package io.github.namanwtf.kaon.voicecleanup

/** Mutable state shared by the rule passes of one `clean` call. */
internal class Ctx(
    val raw: String,
    val packs: List<LanguagePack>,
    val opts: CleanOptions,
    var t: MutableList<Tok>,
    val edits: MutableList<Edit>,
) {
    val functionWords: Set<String> = packs.flatMapTo(HashSet()) { it.functionWords }
    val legitimateDoubles: Set<String> = packs.flatMapTo(HashSet()) { it.legitimateDoubles }
    val emphasisWords: Set<String> = packs.flatMapTo(HashSet()) { it.emphasisWords }
    val numberWords: Map<String, Long> = HashMap<String, Long>().also { m -> packs.forEach { m.putAll(it.numberWords) } }
    val incompleteEndings: Set<String> = packs.flatMapTo(HashSet()) { it.incompleteEndings }
    val commandBlockers: Set<String> = packs.flatMapTo(HashSet()) { it.commandBlockers }

    // Rule lists, longest phrase first. Each pack sorts its own once (see LanguagePack); with several packs the
    // already-sorted lists are merged here once per call, with one pack nothing is copied.
    private fun <T> merged(pick: (LanguagePack) -> List<T>, size: (T) -> Int): List<T> =
        if (packs.size == 1) pick(packs[0]) else packs.flatMap(pick).sortedByDescending(size)

    val fillerRules: List<FillerRule> by lazy { merged({ it.fillersLongestFirst }) { it.phrase.size } }
    val correctionMarkers: List<CorrectionMarker> by lazy { merged({ it.correctionMarkersLongestFirst }) { it.words.size } }
    val scratchMarkers: List<List<String>> by lazy { merged({ it.scratchMarkersLongestFirst }) { it.size } }
    val spokenCommands: List<SpokenCommand> by lazy { merged({ it.spokenPunctuationLongestFirst }) { it.words.size } }

    fun record(type: EditType, from: Int, toExclusive: Int, replacement: String) {
        if (from >= toExclusive) return
        val s = t.subList(from, toExclusive).minOf { it.start }
        val e = t.subList(from, toExclusive).maxOf { it.end }
        edits += Edit(type, raw.substring(s, e), replacement, s, e)
    }

    fun recordRaw(type: EditType, start: Int, end: Int, replacement: String) {
        edits += Edit(type, raw.substring(start, end), replacement, start, end)
    }

    fun isTerm(i: Int) = Tokens.isTerminator(t, i)

    /** Remove tokens [i, j) and give the next token the leading-space state of the first removed one. */
    fun remove(i: Int, j: Int) {
        if (i >= j) return
        if (j < t.size) {
            val next = t[j]
            // the token that moves up inherits the gap of the first removed one (a removed comma leaves a gap)
            if (i == 0) next.space = false
            else if (next.isWord || next.isNumber) next.space = if (t[i].kind == TK.PUNCT) true else t[i].space
        }
        t.subList(i, j).clear()
    }

    /** Match [phrase] (lower-case words) against WORD tokens starting at [i]. */
    fun matches(i: Int, phrase: List<String>): Boolean {
        if (i < 0 || i + phrase.size > t.size) return false
        for (k in phrase.indices) {
            val tok = t[i + k]
            if (!tok.isWord || tok.norm != phrase[k]) return false
        }
        return true
    }

    // ---- numbers -----------------------------------------------------------------------------------------------

    private enum class Cat { START, UNIT, TEEN, TENS, HUNDRED, BIG, AND }

    class NumParse(val end: Int, val value: Long)

    /**
     * Number phrase starting at [pos]: a digit token ("5", "5:30") or a grammatical run of spelled number words
     * ("twenty five", "one hundred and five", "twenty-five"). Returns null when there is none. A run that stops
     * because the next number word cannot continue it ("twenty twenty four") is returned up to that point.
     */
    fun numberAt(pos: Int, words: Map<String, Long> = numberWords): NumParse? {
        if (pos >= t.size) return null
        val first = t[pos]
        if (first.isNumber) return NumParse(pos + 1, first.text.filter { it.isDigit() }.take(15).toLongOrNull() ?: 0L)
        if (!first.isWord) return null
        var i = pos
        var total = 0L
        var cur = 0L
        var last = Cat.START
        var consumed = pos
        while (i < t.size && t[i].isWord) {
            val norm = t[i].norm
            if (norm == "and") {
                val nextOk = i + 1 < t.size && t[i + 1].isWord && words.containsKey(t[i + 1].norm.substringBefore('-'))
                if ((last == Cat.HUNDRED || last == Cat.BIG) && nextOk) {
                    last = Cat.AND
                    i++
                    continue
                }
                break
            }
            val parts = norm.split('-')
            if (parts.any { !words.containsKey(it) }) break
            var ok = true
            val saveTotal = total
            val saveCur = cur
            val saveLast = last
            for (w in parts) {
                val v = words.getValue(w)
                val cat = when {
                    v in 0..9 -> Cat.UNIT
                    v in 10..19 -> Cat.TEEN
                    v in 20..90 && v % 10 == 0L -> Cat.TENS
                    v == 100L -> Cat.HUNDRED
                    v >= 1000L -> Cat.BIG
                    else -> { ok = false; break }
                }
                val valid = when (cat) {
                    Cat.UNIT ->
                        if (v == 0L) last == Cat.START && parts.size == 1
                        else last == Cat.START || last == Cat.TENS || last == Cat.HUNDRED || last == Cat.AND || last == Cat.BIG
                    Cat.TEEN, Cat.TENS -> last == Cat.START || last == Cat.HUNDRED || last == Cat.AND || last == Cat.BIG
                    Cat.HUNDRED -> (last == Cat.UNIT || last == Cat.TEEN) && cur in 1..19
                    Cat.BIG -> (last == Cat.UNIT || last == Cat.TEEN || last == Cat.TENS || last == Cat.HUNDRED) && cur > 0
                    else -> false
                }
                if (!valid) { ok = false; break }
                when (cat) {
                    Cat.HUNDRED -> cur *= 100
                    Cat.BIG -> { total += (if (cur == 0L) 1 else cur) * v; cur = 0 }
                    else -> cur += v
                }
                last = cat
            }
            if (!ok) {
                total = saveTotal; cur = saveCur; last = saveLast
                break
            }
            i++
            consumed = i
        }
        if (consumed == pos) return null
        return NumParse(consumed, total + cur)
    }

    /** Capitalised run (a probable name) at [pos]: up to three capitalised non-function words. */
    fun nameEnd(pos: Int): Int {
        var i = pos
        while (i < t.size && i < pos + 3 && t[i].isWord && t[i].startsUpper && t[i].norm !in functionWords &&
            t[i].norm != "i" && t[i].text.any { it.isLowerCase() || it.isUpperCase() }
        ) i++
        return i
    }
}
