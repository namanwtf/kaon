/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipeTestData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.util.zip.GZIPInputStream

/**
 * Swipes drawn by people, replayed on Kaon's keyboard geometry. Run by hand only, with a local file of traces that is never
 * committed and never shipped (docs/BENCHMARK.md, "Swipe: strokes drawn by people"):
 *
 *     KAON_SWIPE_REAL=~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz ./gradlew :swipe:test --tests '*RealTraceBench*' -i
 *
 * The file is what `tools/bench/fetch_real_swipes.py` writes: one row per line of the FUTO swipe-1 data set (MIT licence,
 * `futo-org/swipe.futo.org`), as its rows come: `word`, `data` (points `x`, `y` in 0..1 over the letter area of the keyboard
 * the person used, `t` in ms), `sentence`, `word_idx`, `potentially_invalid_sentence`. Its `test` split is the held-out
 * part: the bundled encoder was not trained on it (its `dev` split may have been used to pick the encoder's checkpoint, so it
 * is not reported here). Rows whose sentence is marked possibly invalid, with fewer than three points or a word that is not
 * letters and apostrophes are skipped.
 *
 * Each trace is mapped from its 0..1 frame onto the letter keys of Kaon's QWERTY (the frame the encoder works in, rows at
 * 1/6, 1/2, 5/6, the middle row half a key in and the bottom row one and a half) at the sizes of a phone, an unfolded foldable
 * and the one-handed keyboard, and decoded with the lexicon the keyboard builds from the shipped English dictionary. Reported:
 * top-1 and top-3 without the sentence context (Kaon 0.1.13) and with it (the previous word of the row's sentence), by word
 * length, for words with a doubled letter and with an apostrophe, the share of words the dictionary does not have, and the
 * decode time. Output: stdout, and KAON_SWIPE_REAL_OUT if set.
 */
class RealTraceBench {
    /** One trace; [hasContext] is false when the row has no sentence (no context is applied to it then). */
    class Row(val word: String, val previous: String?, val hasContext: Boolean, val xs: FloatArray, val ys: FloatArray, val ts: LongArray)

    class Geometry(val id: String, val width: Float, val height: Float)

    /** Letter areas in px: a phone (1080 x 480), an unfolded foldable (about 1800 x 560), the one-handed keyboard (0.8 of a phone). */
    private val geometries = listOf(Geometry("phone", 1080f, 480f), Geometry("unfolded", 1800f, 560f), Geometry("one-handed", 864f, 384f))

    private val cpu = ManagementFactory.getThreadMXBean()
    private fun now() = if (cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else System.nanoTime()

    @Test fun real() {
        val path = System.getenv("KAON_SWIPE_REAL")
        assumeTrue("set KAON_SWIPE_REAL to a local file of real traces (see the class comment)", !path.isNullOrBlank())
        val file = File(path!!.replaceFirst("~", System.getProperty("user.home")))
        assumeTrue("no file $file", file.isFile)
        val max = System.getenv("KAON_SWIPE_REAL_MAX")?.toIntOrNull() ?: 20_000
        val rows = read(file, max)
        val dict = KdicDictionary.read(File("../app/src/main/assets/dicts/en.kdic").readBytes())
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        val report = StringBuilder()
        report.appendLine("Real traces: ${rows.size} rows of ${file.name}")
        val engine = SwipeEngine.withBundledModel()
        try {
            check(engine.usesNeuralModel) { "the bundled model did not load: ${engine.neuralFailure}" }
            for (g in geometries) {
                val layout = layout(g)
                val lex = SwipeLexiconBuilder.build(layout.letters, words)
                report.append(run(g, layout, lex, dict, rows, engine))
            }
        } finally {
            engine.close()
        }
        println(report)
        System.getenv("KAON_SWIPE_REAL_OUT")?.let { File(it).writeText(report.toString()) }
    }

    /** The encoder's frame (the golden fixture's layout, which is Kaon's QWERTY) at [g]'s size in px. */
    private fun layout(g: Geometry): SwipeLayout {
        val n = SwipeTestData.goldenLayout
        return SwipeLayout(n.letters, n.centersX, n.centersY, 0f, 0f, g.width, g.height, g.width / 10f)
    }

    private class Tally {
        var n = 0
        var top1 = 0
        var top3 = 0
        fun add(rank: Int) { n++; if (rank == 0) top1++; if (rank in 0..2) top3++ }
        fun cell() = if (n == 0) "-" else "%.1f / %.1f (%d)".format(100.0 * top1 / n, 100.0 * top3 / n, n)
    }

    private fun run(g: Geometry, layout: SwipeLayout, lex: SwipeLexicon, dict: KdicDictionary, rows: List<Row>, engine: SwipeEngine): String {
        val base = Tally()
        val ctx = Tally()
        val inDict = Tally()
        val buckets = linkedMapOf("1-2" to Tally(), "3-4" to Tally(), "5-7" to Tally(), "8+" to Tally())
        val ctxBuckets = linkedMapOf("1-2" to Tally(), "3-4" to Tally(), "5-7" to Tally(), "8+" to Tally())
        val doubled = Tally()
        val apostrophe = Tally()
        var oov = 0
        var fixed = 0
        var broken = 0
        val times = ArrayList<Double>()
        val params = SwipeContextPrior.Params()
        val priors = HashMap<String?, SwipeContextPrior?>()
        for (r in rows) {
            val xs = FloatArray(r.xs.size) { r.xs[it] * g.width }
            val ys = FloatArray(r.ys.size) { r.ys[it] * g.height }
            val c0 = now()
            val cands = engine.decode(xs, ys, r.ts, xs.size, layout, lex, SentenceSwipes.POOL)
            times += (now() - c0) / 1e6
            val known = dict.contains(SwipeContextPrior.key(r.word))
            if (!known) oov++
            val b = rank(cands, r.word)
            val prior = if (!r.hasContext) null
            else if (priors.containsKey(r.previous)) priors[r.previous]
            else SentenceSwipes.prior(dict, r.previous, params).also { priors[r.previous] = it }
            val c = rank(SentenceSwipes.withPrior(cands, prior), r.word)
            base.add(b)
            ctx.add(c)
            if (known) inDict.add(b)
            if (c == 0 && b != 0) fixed++
            if (c != 0 && b == 0) broken++
            val len = r.word.count { it.isLetter() }
            val key = when { len <= 2 -> "1-2"; len <= 4 -> "3-4"; len <= 7 -> "5-7"; else -> "8+" }
            buckets[key]!!.add(b)
            ctxBuckets[key]!!.add(c)
            if (r.word.zipWithNext().any { (a, z) -> a == z && a.isLetter() }) doubled.add(b)
            if ('\'' in r.word || '’' in r.word) apostrophe.add(b)
        }
        times.sort()
        fun q(p: Int) = if (times.isEmpty()) 0.0 else times[(times.size * p / 100).coerceAtMost(times.size - 1)]
        return buildString {
            appendLine()
            appendLine("## ${g.id} (${g.width.toInt()} x ${g.height.toInt()} px letter area)")
            appendLine("| set | top-1 / top-3 % (n) |")
            appendLine("|---|---|")
            appendLine("| all, no sentence context (0.1.13) | ${base.cell()} |")
            appendLine("| all, with sentence context | ${ctx.cell()} |")
            appendLine("| words the dictionary has, no context | ${inDict.cell()} |")
            for ((k, t) in buckets) appendLine("| length $k, no context / with context | ${t.cell()} / ${ctxBuckets[k]!!.cell()} |")
            appendLine("| doubled letter, no context | ${doubled.cell()} |")
            appendLine("| apostrophe, no context | ${apostrophe.cell()} |")
            appendLine()
            appendLine("Not in the dictionary: %.1f %%. Context fixed %d, broke %d. Decode CPU p50 / p95 %.2f / %.2f ms.".format(100.0 * oov / rows.size.coerceAtLeast(1), fixed, broken, q(50), q(95)))
        }
    }

    private fun rank(list: List<SwipeCandidate>, word: String) = list.indexOfFirst { SwipeContextPrior.key(it.surface) == SwipeContextPrior.key(word) }

    private val wordOk = Regex("[a-zA-Z][a-zA-Z'’]*")

    private fun read(file: File, max: Int): List<Row> {
        val input = if (file.name.endsWith(".gz")) GZIPInputStream(file.inputStream()) else file.inputStream()
        val out = ArrayList<Row>()
        input.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (out.size >= max) break
                if (line.isBlank()) continue
                val o = Json.parseToJsonElement(line).jsonObject
                val row = (o["row"] as? JsonObject) ?: o // the rows API wraps each row
                row(row)?.let { out += it }
            }
        }
        return out
    }

    private fun row(o: JsonObject): Row? {
        if (o["potentially_invalid_sentence"]?.jsonPrimitive?.booleanOrNull == true) return null
        val word = o["word"]?.jsonPrimitive?.content?.trim() ?: return null
        if (!wordOk.matches(word)) return null
        val pts = o["data"]?.jsonArray ?: return null
        if (pts.size < 3) return null
        val xs = FloatArray(pts.size)
        val ys = FloatArray(pts.size)
        val ts = LongArray(pts.size)
        for ((i, p) in pts.withIndex()) {
            val q = p.jsonObject
            xs[i] = q["x"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: return null
            ys[i] = q["y"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: return null
            ts[i] = q["t"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: return null
        }
        val known = sentenceOf(o) != null && (o["word_idx"] as? JsonPrimitive)?.intOrNull != null
        return Row(word, if (known) previous(o) else null, known, xs, ys, ts)
    }

    private fun sentenceOf(o: JsonObject): String? = (o["sentence"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    /** The word before this one in the row's sentence; null at the start of a sentence. */
    private fun previous(o: JsonObject): String? {
        val sentence = sentenceOf(o) ?: return null
        val idx = (o["word_idx"] as? JsonPrimitive)?.intOrNull ?: return null
        if (idx <= 0) return null
        val tokens = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val prev = tokens.getOrNull(idx - 1) ?: return null
        if (prev.last() in ".!?") return null
        return prev.trim { !it.isLetter() && it != '\'' && it != '’' }.takeIf { it.isNotEmpty() }
    }
}
