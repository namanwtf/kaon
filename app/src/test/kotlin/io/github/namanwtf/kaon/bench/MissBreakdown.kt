package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.prediction.HurriedCorrection
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.SuggestionKind
import io.github.namanwtf.kaon.prediction.TapPositions
import io.github.namanwtf.kaon.prediction.neighbours
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.Random
import kotlin.test.Test

/**
 * Why a word typed wrong under simulated taps is not put right (docs/AUTOCORRECT.md, "Hurried typing"). Measurement only;
 * skipped unless KAON_MISS_BENCH names an output directory:
 *
 *     KAON_MISS_BENCH=out KAON_MISS_SET=tune ./gradlew :app:testDebugUnitTest --tests 'io.github.namanwtf.kaon.bench.MissBreakdown'
 *
 * Each word of the text is typed with the bench's taps ([TouchModel]) into the engine the keyboard uses with its default
 * settings (one language, "Careful auto-correct" off), with the word before it as the keyboard committed it. A word typed
 * wrong that the engine does not put right is put in one bucket, the first that applies:
 *
 *  * `realword`: the slip spelled a word of the dictionary (split by whether the intended word is the bar's first correction);
 *  * `oov`: the intended word is no word of the dictionary; `caps`: a capitalised word inside a sentence (left as a name);
 *  * `short`: a word of one or two letters;
 *  * `budget`: the intended word costs more than the search looks for; `outranked`: it is found but another word is first;
 *  * `declined`: it is first, but the rule to correct said no (why: `rare`, `autobudget`, `margin`);
 *  * `miscorrected`: another word was put in.
 *
 * KAON_MISS_SET: `tune` (the tuning split) or `heldout`; KAON_MISS_LANGS (en,de,fr), KAON_MISS_LEVELS (n1,n2,n3),
 * KAON_MISS_EXAMPLES (words printed per bucket).
 */
class MissBreakdown {
    private fun env(k: String, d: String) = System.getenv(k)?.takeIf { it.isNotBlank() } ?: d

    @Test fun run() {
        val outDir = System.getenv("KAON_MISS_BENCH")
        assumeTrue("set KAON_MISS_BENCH to an output directory", outDir != null)
        val out = File(outDir!!).also { it.mkdirs() }
        val set = env("KAON_MISS_SET", "tune")
        val langs = env("KAON_MISS_LANGS", "en,de,fr").split(',')
        val levels = env("KAON_MISS_LEVELS", "clean,n1,n2,n3").split(',')
        val examples = env("KAON_MISS_EXAMPLES", "15").toInt()
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val corpora = (if (set == "tune") BenchText.tuneCorpora() else BenchText.corpora()).filter { it.id.substringBefore('.') in langs }
        val grid = System.getenv("KAON_MISS_GRID")?.let(::File)?.takeIf { it.isFile }
        val modes: List<Pair<String, PredictionConfig?>> = listOf<Pair<String, PredictionConfig?>>("off" to null) + (grid?.readLines().orEmpty()
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
                val parts = line.split(Regex("\\s+"))
                parts[0] to configFrom(parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=').toFloat() })
            })
        val report = StringBuilder()
        val summary = StringBuilder()
        for ((name, hc) in modes) {
            var leftSum = 0
            var vcN1 = 0
            var brokenSum = 0
            var wordsSum = 0
            val cells = StringBuilder()
            for (c in corpora) for ((li, level) in levels.withIndex()) {
                val touch = TouchModel.LEVELS.firstOrNull { it.id == level }
                val r = measure(dictionaries, c, touch, 4242L + 31L * li + c.id.hashCode(), examples, hc)
                if (level != "clean") leftSum += r.left
                if (level == "n1" || level == "clean") vcN1 += r.validChanged
                brokenSum += r.broken
                wordsSum += r.words
                cells.append(" %s/%s %.2f/%d/%d".format(c.id.substringBefore('.'), level, 100.0 * r.left / r.words, r.broken, r.validChanged))
                report.append("== $name ${c.id} $level: words ${r.words}, typed wrong ${r.wrong}, left wrong ${r.left}, right words changed ${r.broken}\n")
                for ((k, v) in r.buckets.entries.sortedByDescending { it.value }) {
                    report.append("   %-28s %5d  %5.2f %% of words  %5.1f %% of left\n".format(k, v, 100.0 * v / r.words, 100.0 * v / r.left.coerceAtLeast(1)))
                }
                for ((k, list) in r.examples) report.append("   ex $k: ${list.joinToString("; ")}\n")
            }
            summary.append("%-14s left %5d broken %3d validchanged(clean+n1) %3d |%s\n".format(name, leftSum, brokenSum, vcN1, cells))
        }
        println(summary)
        File(out, "misses-$set.txt").writeText(report.toString())
        File(out, "summary-$set.txt").writeText(summary.toString())
    }

    /** A grid line's values on top of the shipped tuning of "More slips caught when typing in a hurry". */
    private fun configFrom(p: Map<String, Float>): PredictionConfig {
        val b = HurriedCorrection()
        return PredictionConfig(hurried = b.copy(
            minScore = p["score"] ?: b.minScore,
            minZipf = p["zipf"] ?: b.minZipf,
            margin = p["margin"] ?: b.margin,
            tapMax = p["tapmax"] ?: b.tapMax,
            nouns = p["nouns"]?.let { it > 0f } ?: b.nouns,
            nounMinScore = p["nounscore"] ?: b.nounMinScore,
            realWords = p["real"]?.let { it > 0f } ?: b.realWords,
            realMinLength = p["reallen"]?.toInt() ?: b.realMinLength,
            realTapMax = p["realtap"] ?: b.realTapMax,
            realMinZipf = p["realzipf"] ?: b.realMinZipf,
            realGap = p["realgap"] ?: b.realGap,
            realNeedsPair = p["realpair"]?.let { it > 0f } ?: b.realNeedsPair,
        ))
    }

    private class Result {
        var words = 0
        var wrong = 0
        var left = 0
        var broken = 0
        var valid = 0
        var validChanged = 0
        val buckets = LinkedHashMap<String, Int>()
        val examples = LinkedHashMap<String, MutableList<String>>()
        fun add(k: String, ex: String, max: Int) {
            buckets[k] = (buckets[k] ?: 0) + 1
            val l = examples.getOrPut(k) { ArrayList() }
            if (l.size < max) l += ex
        }
    }

    private fun measure(dictionaries: KdicDictionaries, c: BenchCorpus, touch: TouchModel?, seed: Long, examples: Int, hurried: PredictionConfig?): Result {
        val r = Result()
        val board = TouchModel.Board(c.layoutId)
        val dict: KdicDictionary = dictionaries.get(c.layoutId) ?: error("no dictionary")
        val g = board.g
        val letters = board.layout.keys.indices.filter { board.layout.keys[it].type == KeyType.LETTER && board.layout.keys[it].text.length == 1 }
        val keys = neighbours(letters.map { board.layout.keys[it].text[0].lowercaseChar() }, letters.map { KeyCentre(g.centerX(it), g.centerY(it)) })
        val base = hurried ?: PredictionConfig()
        val config = base.copy(slipGuards = false, honourReverted = false)
        val engine = PredictionEngine(listOf(dict), null, keys, config)
        val taps = TapPositions(128, 48)
        val slotOf = HashMap<Int, Int>()
        for (k in letters) slotOf[k] = taps.addKey(board.layout.keys[k].text[0], g.centerX(k), g.centerY(k), g.keyWidth(k), g.keyHeight(k))
        val rnd = Random(seed)
        val locale = dict.locale
        for (s in c.sentences) {
            var prev: String? = null
            for ((wi, w) in BenchText.words(s).withIndex()) {
                r.words++
                taps.clearTaps()
                val typed = StringBuilder()
                var ok = true
                for ((i, ch) in w.text.withIndex()) {
                    val k = board.keyOf(ch.lowercaseChar().toString())
                    if (k < 0) { ok = false; typed.append(ch); taps.putNoTap(i, ch); continue }
                    val hit = touch?.tap(board, k, rnd) ?: k.also { board.lastX = g.centerX(k); board.lastY = g.centerY(k) }
                    val t = board.layout.keys[hit].text[0].let { if (ch.isUpperCase()) it.uppercaseChar() else it }
                    typed.append(t)
                    val slot = slotOf[hit] ?: -1
                    taps.putTap(i, t, slot, (board.lastX - g.centerX(hit)) / g.keyWidth(hit), (board.lastY - g.centerY(hit)) / g.keyHeight(hit))
                }
                val full = typed.toString()
                // an elided article ("l'", "qu'") is split off and the rest judged, as the keyboard does
                val cut = if (c.layoutId.startsWith("fr")) full.indexOf('\'').takeIf { it in 1..2 } ?: -1 else -1
                val head = if (cut > 0) full.substring(0, cut + 1) else ""
                val t = full.substring(head.length)
                val want = w.text.substring(minOf(head.length, w.text.length))
                val atStart = wi == 0
                val p = engine.predict(t, prev, 40, atStart, if (ok) taps else null, head.length, null, strong = true, strongSpace = c.layoutId.substringBefore('_') in setOf("en", "fr"), hurried = hurried != null)
                val committed = head + (p.autoCorrect?.text ?: t)
                prev = p.autoCorrect?.text ?: t
                val right = BenchText.same(full, w.text)
                if (dict.contains(t.lowercase(locale))) {
                    r.valid++
                    if (!BenchText.same(committed, full)) r.validChanged++
                }
                if (right) {
                    if (!BenchText.same(committed, w.text)) { r.broken++; r.add("BROKEN", "${w.text}->$committed", examples) }
                    continue
                }
                r.wrong++
                if (BenchText.same(committed, w.text)) continue
                r.left++
                val lower = want.lowercase(locale)
                val tl = t.lowercase(locale)
                val n = t.length
                val first = p.suggestions.firstOrNull { it.kind == SuggestionKind.CORRECTION || it.kind == SuggestionKind.COMPLETION }
                val firstIsIt = first != null && BenchText.same(first.text, want)
                val rank = p.suggestions.indexOfFirst { BenchText.same(it.text, want) }
                val cost = costOf(taps, head.length, tl, lower, config)
                val zipf = dict.frequency(lower) / 32f
                val ex = "$t>${w.text}(z%.1f c%.2f r%d prev %s; first %s)".format(zipf, cost, rank, prevWord(s, wi), first?.text)
                val key = when {
                    p.autoCorrect != null -> "miscorrected"
                    dict.contains(tl) -> if (firstIsIt) "realword first" else if (rank >= 0) "realword ranked" else "realword unseen"
                    !dict.contains(lower) -> "oov"
                    !head.isEmpty() && !BenchText.same(head, w.text.take(head.length)) -> "elision"
                    !atStart && want.isNotEmpty() && want[0].isUpperCase() -> "caps"
                    n <= 2 -> "short n=$n" + if (firstIsIt) " first" else ""
                    rank < 0 -> if (cost > config.fuzzyBudget(n)) "budget" else "notfound"
                    !firstIsIt -> "outranked" + if (dict.frequency(first!!.text.lowercase(locale)) > dict.frequency(lower)) " by freq" else ""
                    cost > config.autoCorrectBudget(n) -> "declined autobudget"
                    zipf < config.autoCorrectMinZipf -> "declined rare"
                    else -> "declined margin"
                }
                r.add(key, ex, examples)
            }
        }
        return r
    }

    private fun prevWord(s: String, wi: Int) = BenchText.words(s).getOrNull(wi - 1)?.text ?: "-"

    /** The summed substitution cost of reading [typed] as [word] (same length), as the search costs a letter with its tap. */
    private fun costOf(taps: TapPositions, offset: Int, typed: String, word: String, config: PredictionConfig): Float {
        if (typed.length != word.length) return Float.NaN
        var sum = 0f
        for (j in typed.indices) {
            if (typed[j] == word[j]) continue
            val pen = taps.penalty(offset + j, word[j])
            var c = if (pen.isNaN()) config.costs.substitution else config.spatialCosts.cost(pen)
            if (j == 0) c *= config.spatialFirstLetterFactor
            sum += c
        }
        return sum
    }
}
