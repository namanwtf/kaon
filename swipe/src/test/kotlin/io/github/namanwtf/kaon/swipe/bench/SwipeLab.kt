/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.Emissions
import io.github.namanwtf.kaon.swipe.OnnxEmissionModel
import io.github.namanwtf.kaon.swipe.SwipeBeamDecoder
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeFeaturizer
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipeScoringParams
import io.github.namanwtf.kaon.swipe.SwipeTestData
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.WordFolding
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
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Development lab, run by hand with KAON_SWIPE_LAB set (modes, comma separated); not part of the bench. KAON_SWIPE_REAL adds
 * the FUTO strokes of that file (tools/bench/fetch_real_swipes.py), KAON_SWIPE_LAB_OUT names the report.
 *
 * - `diag`, `exp`, `langs`, `offset`: the measurements behind "Sharper swipe matching" (swipe/docs/swipe-accuracy.md).
 * - `shortdiag`: the short words (2 to 4 keys) each set misses, by kind, with the parts of their scores.
 * - `short`: variants of the final score for short strokes (groups in KAON_SWIPE_LAB_SHORT, sets in KAON_SWIPE_LAB_SETS),
 *   top-1 / top-3 by length of the key path and fixed / broken against "shipped", the rescoring of 0.1.26 (shape weight 3
 *   everywhere); KAON_SWIPE_LAB_BYRANK adds a table by frequency rank.
 * - `probe` (KAON_SWIPE_LAB_PROBE words), `pairs`, `ends`: one word's strokes, the dictionary's word pairs, where people's
 *   strokes start and end against the word's keys.
 * - `long`: variants of the decoder's final score (groups in KAON_SWIPE_LAB_LONG), top-1 / top-3 by length of the key path and
 *   fixed / broken against 0.1.27; KAON_SWIPE_LAB_LONG_DIAG names one variant whose fixes and breaks are listed.
 * - `longlangs`: the same variants on the synthetic strokes of every layout (KAON_SWIPE_LAB_LAYOUTS, KAON_SWIPE_LAB_TOP words).
 *   "Long words (after 0.1.27)" in swipe/docs/swipe-accuracy.md.
 */
class SwipeLab {
    private val dictDir = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).first { it.isDirectory }
    private val layoutDir = BenchLayouts.dir
    private val corpusDir = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    private val qwerty: SwipeLayout by lazy {
        val g = SwipeTestData.goldenLayout
        SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
    }

    private val model by lazy { OnnxEmissionModel(SwipeTestData.modelBytes) }

    class Case(
        val word: String, val prev: String?, val path: String, val freq: Int, val rank: Int,
        val em: Emissions, val nx: DoubleArray, val ny: DoubleArray, val m: Int,
    )

    private fun words(dict: KdicDictionary): List<Pair<String, Int>> {
        val list = ArrayList<Pair<String, Int>>(dict.wordCount)
        dict.forEachEntry { _, display, frequency, flags -> if (flags and WordFlags.OFFENSIVE == 0 && frequency > 0) list += display to frequency }
        list.sortByDescending { it.second }
        return list
    }

    /** As SwipeEngine.decodeInternal up to the remapped emissions. */
    private fun prepare(xs: FloatArray, ys: FloatArray, ts: LongArray, layout: SwipeLayout, lex: SwipeLexicon): Triple<Emissions, DoubleArray, DoubleArray>? {
        val n = xs.size
        val nx = DoubleArray(n); val ny = DoubleArray(n); val nt = DoubleArray(n)
        var last = 0.0
        var length = 0.0
        for (i in 0 until n) {
            if (i > 0) length += hypot((xs[i] - xs[i - 1]).toDouble(), (ys[i] - ys[i - 1]).toDouble())
            nx[i] = ((xs[i] - layout.originX) / layout.width).toDouble()
            ny[i] = ((ys[i] - layout.originY) / layout.height).toDouble()
            val t = (ts[i] - ts[0]).toDouble()
            last = if (t < last) last else t
            nt[i] = last
        }
        if (n < 3 || length < 1.2 * layout.keyWidth) return null
        val f = SwipeFeaturizer.featurize(nx, ny, nt, n)
        val em = model.emit(f, layout.padded)
        val map = IntArray(lex.alphabet.size) { layout.indexOf(lex.alphabet[it]) }
        return Triple(em.remap(map), nx, ny)
    }

    // ---------------------------------------------------------------- rescoring variants

    data class Shape(
        val weight: Double = 3.0, val pool: Int = 12, val points: Int = 32, val cap: Double = 3.0,
        val mode: String = "mean", val endW: Double = 0.0, val band: Int = 4, val dtwW: Double = 0.0, val startW: Double = 0.0,
    )

    data class Variant(
        val name: String,
        val params: SwipeScoringParams = SwipeScoringParams.tunedV3(),
        val shape: Shape? = Shape(),
        val ctx: Boolean = false,
        val ctxParams: SwipeContextPrior.Params = SwipeContextPrior.Params(),
    )

    private class Rescorer(val layout: SwipeLayout, val lex: SwipeLexicon) {
        val kw: Double
        val rh: Double
        init {
            val keys = layout.padded.keys
            val (w, h) = estimate(keys, layout.padded.numLetters)
            kw = w; rh = h
        }

        fun resample(px: DoubleArray, py: DoubleArray, m: Int, n: Int): Pair<DoubleArray, DoubleArray>? {
            val ox = DoubleArray(n); val oy = DoubleArray(n)
            if (m == 1) { ox.fill(px[0]); oy.fill(py[0]); return ox to oy }
            var total = 0.0
            for (i in 1 until m) total += hypot(px[i] - px[i - 1], py[i] - py[i - 1])
            if (!(total > 1e-9)) return null
            var seg = 0
            var segStart = 0.0
            var segLen = hypot(px[1] - px[0], py[1] - py[0])
            for (j in 0 until n) {
                val target = total * j / (n - 1)
                while (seg < m - 2 && segStart + segLen < target) {
                    segStart += segLen; seg++
                    segLen = hypot(px[seg + 1] - px[seg], py[seg + 1] - py[seg])
                }
                val f = if (segLen > 1e-12) ((target - segStart) / segLen).coerceIn(0.0, 1.0) else 0.0
                ox[j] = px[seg] + f * (px[seg + 1] - px[seg])
                oy[j] = py[seg] + f * (py[seg + 1] - py[seg])
            }
            return ox to oy
        }

        /** [wordPoly] with its last segment carried on [ext] keys past the last key (how far people overshoot), and its first segment started [pre] keys early. */
        fun wordPolyExt(surface: String, ext: Double, pre: Double = 0.0): Pair<DoubleArray, DoubleArray>? {
            val (x, y) = wordPoly(surface) ?: return null
            if (x.size < 2) return x to y
            val k = x.size
            val ox = x.copyOf(); val oy = y.copyOf()
            run {
                val dx = x[k - 1] - x[k - 2]; val dy = y[k - 1] - y[k - 2]; val l = hypot(dx, dy)
                if (l > 1e-9) { ox[k - 1] = x[k - 1] + ext * dx / l; oy[k - 1] = y[k - 1] + ext * dy / l }
            }
            if (pre != 0.0) {
                val dx = x[0] - x[1]; val dy = y[0] - y[1]; val l = hypot(dx, dy)
                if (l > 1e-9) { ox[0] = x[0] + pre * dx / l; oy[0] = y[0] + pre * dy / l }
            }
            return ox to oy
        }

        fun wordPoly(surface: String): Pair<DoubleArray, DoubleArray>? {
            val path = WordFolding.fold(surface, lex::columnOf) ?: return null
            val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
            var last = -1
            for (ch in path) {
                val col = layout.indexOf(ch)
                if (col < 0) return null
                if (col == last) continue
                last = col
                xs += layout.centersX[col] / kw; ys += layout.centersY[col] / rh
            }
            if (xs.isEmpty()) return null
            return xs.toDoubleArray() to ys.toDoubleArray()
        }

        fun cost(c: Case, surface: String, s: Shape, stroke: Pair<DoubleArray, DoubleArray>, ext: Double = 0.0, pre: Double = 0.0): Double {
            val (wx0, wy0) = (if (ext == 0.0 && pre == 0.0) wordPoly(surface) else wordPolyExt(surface, ext, pre)) ?: return -1.0
            val (wx, wy) = resample(wx0, wy0, wx0.size, s.points) ?: return -1.0
            val (sx, sy) = stroke
            val n = s.points
            var sum = 0.0
            for (i in 0 until n) sum += min(hypot(sx[i] - wx[i], sy[i] - wy[i]), s.cap)
            var cost = sum / n
            if (s.endW > 0.0) {
                val d0 = min(hypot(sx[0] - wx[0], sy[0] - wy[0]), s.cap)
                val d1 = min(hypot(sx[n - 1] - wx[n - 1], sy[n - 1] - wy[n - 1]), s.cap)
                cost += s.endW * (d0 + d1) / 2
            }
            if (s.startW > 0.0) cost += s.startW * min(hypot(sx[0] - wx[0], sy[0] - wy[0]), s.cap)
            if (s.mode == "dtw" || s.dtwW > 0.0) {
                val d = dtw(sx, sy, wx, wy, n, s.band, s.cap)
                cost = if (s.mode == "dtw") d + (cost - sum / n) else cost + s.dtwW * d
            }
            return cost
        }

        fun dtw(ax: DoubleArray, ay: DoubleArray, bx: DoubleArray, by: DoubleArray, n: Int, band: Int, cap: Double): Double {
            val inf = Double.MAX_VALUE / 4
            val d = Array(n) { DoubleArray(n) { inf } }
            val len = Array(n) { IntArray(n) }
            for (i in 0 until n) {
                val lo = maxOf(0, i - band); val hi = minOf(n - 1, i + band)
                for (j in lo..hi) {
                    val c = min(hypot(ax[i] - bx[j], ay[i] - by[j]), cap)
                    if (i == 0 && j == 0) { d[i][j] = c; len[i][j] = 1; continue }
                    var best = inf; var bl = 0
                    if (i > 0 && d[i - 1][j] < best) { best = d[i - 1][j]; bl = len[i - 1][j] }
                    if (j > 0 && d[i][j - 1] < best) { best = d[i][j - 1]; bl = len[i][j - 1] }
                    if (i > 0 && j > 0 && d[i - 1][j - 1] <= best) { best = d[i - 1][j - 1]; bl = len[i - 1][j - 1] }
                    d[i][j] = best + c; len[i][j] = bl + 1
                }
            }
            return d[n - 1][n - 1] / len[n - 1][n - 1]
        }

        fun rescore(cands: List<SwipeCandidate>, c: Case, s: Shape, topK: Int): List<SwipeCandidate> {
            if (cands.size < 2 || s.weight == 0.0) return cands.take(topK)
            val px = DoubleArray(c.m) { c.nx[it] / kw }
            val py = DoubleArray(c.m) { c.ny[it] / rh }
            val stroke = resample(px, py, c.m, s.points) ?: return cands.take(topK)
            val count = min(cands.size, s.pool)
            val out = ArrayList<SwipeCandidate>()
            for (i in 0 until count) {
                val cc = cands[i]
                val cost = cost(c, cc.surface, s, stroke)
                out += if (cost < 0) cc else cc.copy(score = cc.score - s.weight * cost)
            }
            for (i in count until cands.size) out += cands[i]
            out.sortByDescending { it.score }
            return out.take(topK)
        }

        companion object {
            fun estimate(keys: FloatArray, k: Int): Pair<Double, Double> {
                val gaps = ArrayList<Double>()
                for (i in 0 until k) {
                    var best = Double.MAX_VALUE
                    for (j in 0 until k) {
                        if (i == j || kotlin.math.abs(keys[2 * i + 1] - keys[2 * j + 1]) > 0.02) continue
                        val d = kotlin.math.abs((keys[2 * i] - keys[2 * j]).toDouble())
                        if (d > 1e-6 && d < best) best = d
                    }
                    if (best < Double.MAX_VALUE) gaps.add(best)
                }
                val rows = (0 until k).map { keys[2 * it + 1].toDouble() }.sorted()
                val rowGaps = ArrayList<Double>()
                for (i in 1 until rows.size) { val d = rows[i] - rows[i - 1]; if (d > 0.02) rowGaps.add(d) }
                val keyW = if (gaps.isEmpty()) 0.1 else gaps.sorted()[gaps.size / 2]
                val rowH = if (rowGaps.isEmpty()) keyW else rowGaps.sorted()[rowGaps.size / 2]
                return keyW to rowH
            }
        }
    }

    private val decoders = HashMap<SwipeScoringParams, SwipeBeamDecoder>()

    private fun run(v: Variant, c: Case, r: Rescorer, dict: KdicDictionary?, topK: Int = 5): List<SwipeCandidate> {
        val dec = decoders.getOrPut(v.params) { SwipeBeamDecoder(v.params) }
        val pool = maxOf(topK, v.shape?.pool ?: 0, if (v.ctx) 12 else 0)
        var cands = dec.decode(c.em, r.lex, pool)
        if (v.shape != null) cands = r.rescore(cands, c, v.shape, pool)
        if (v.ctx && dict != null) {
            val p = SentenceSwipes.prior(dict, c.prev, v.ctxParams)
            cands = SentenceSwipes.withPrior(cands, p)
        }
        return cands.take(topK)
    }

    private fun same(a: String, b: String) = SwipeContextPrior.key(a) == SwipeContextPrior.key(b)

    // ---------------------------------------------------------------- data sets

    private fun synthetic(
        words: List<Triple<String, String?, Int>>, freqRank: Map<String, Int>, freqOf: Map<String, Int>,
        layout: SwipeLayout, lex: SwipeLexicon, seed: Long, sd: Double, over: Double, dyRows: Double = 0.0,
    ): List<Case> {
        val gen = SyntheticSwipes(layout, seed, sd, over)
        val out = ArrayList<Case>(words.size)
        val rowPx = layout.height / 3.0
        for ((w, prev, _) in words) {
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            val t = gen.generate(path) ?: continue
            val ys = if (dyRows != 0.0) FloatArray(t.size) { (t.ys[it] + dyRows * rowPx).toFloat() } else t.ys
            val (em, nx, ny) = prepare(t.xs, ys, t.ts, layout, lex) ?: continue
            out += Case(w, prev, path, freqOf[SwipeContextPrior.key(w)] ?: 0, freqRank[SwipeContextPrior.key(w)] ?: 999_999, em, nx, ny, nx.size)
        }
        return out
    }

    private fun realCases(lex: SwipeLexicon, freqRank: Map<String, Int>, freqOf: Map<String, Int>, max: Int): List<Case> {
        val path = System.getenv("KAON_SWIPE_REAL") ?: return emptyList()
        val file = File(path)
        if (!file.isFile) return emptyList()
        val out = ArrayList<Case>()
        val ok = Regex("[a-zA-Z][a-zA-Z'’]*")
        GZIPInputStream(file.inputStream()).bufferedReader().useLines { lines ->
            for (line in lines) {
                if (out.size >= max) break
                val o = Json.parseToJsonElement(line).jsonObject.let { (it["row"] as? JsonObject) ?: it }
                if (o["potentially_invalid_sentence"]?.jsonPrimitive?.booleanOrNull == true) continue
                val word = o["word"]?.jsonPrimitive?.content?.trim() ?: continue
                if (!ok.matches(word)) continue
                val pts = o["data"]?.jsonArray ?: continue
                if (pts.size < 3) continue
                val xs = FloatArray(pts.size); val ys = FloatArray(pts.size); val ts = LongArray(pts.size)
                for ((i, p) in pts.withIndex()) {
                    val q = p.jsonObject
                    xs[i] = (q["x"]!!.jsonPrimitive.doubleOrNull!! * 1080).toFloat()
                    ys[i] = (q["y"]!!.jsonPrimitive.doubleOrNull!! * 480).toFloat()
                    ts[i] = q["t"]!!.jsonPrimitive.doubleOrNull!!.toLong()
                }
                val sentence = (o["sentence"] as? JsonPrimitive)?.content
                val idx = (o["word_idx"] as? JsonPrimitive)?.intOrNull
                var prev: String? = null
                if (sentence != null && idx != null && idx > 0) {
                    val tok = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    val p = tok.getOrNull(idx - 1)
                    if (p != null && p.last() !in ".!?") prev = p.trim { !it.isLetter() && it != '\'' && it != '’' }.ifEmpty { null }
                }
                val kp = WordFolding.fold(word, lex::columnOf) ?: continue
                val (em, nx, ny) = prepare(xs, ys, ts, qwerty, lex) ?: continue
                out += Case(word, prev, kp, freqOf[SwipeContextPrior.key(word)] ?: 0, freqRank[SwipeContextPrior.key(word)] ?: 999_999, em, nx, ny, nx.size)
            }
        }
        return out
    }

    private fun heldOut(lang: String): List<Pair<String?, String>> {
        val files = when (lang) {
            "en" -> listOf("replay_chat_en.txt", "replay_prose_en.txt", "replay_lower_en.txt", "bench/cv_en.txt")
            "hi-latn" -> listOf("hinglish_corpus.txt")
            else -> listOf("bench/cv_$lang.txt")
        }.map { File(corpusDir, it) }.filter { it.isFile }
        return SentenceSwipes.pairs(files.flatMap { SentenceSwipes.lines(it) })
    }

    fun layoutOf(name: String): SwipeLayout? = BenchLayouts.load(name)

    // ---------------------------------------------------------------- reporting

    class Tally { var n = 0; var t1 = 0; var t3 = 0
        fun add(r: Int) { n++; if (r == 0) t1++; if (r in 0..2) t3++ }
        override fun toString() = if (n == 0) "-" else "%5.1f / %5.1f (%d)".format(100.0 * t1 / n, 100.0 * t3 / n, n)
    }

    private val report = StringBuilder()
    private fun say(s: String) { println(s); report.appendLine(s) }

    private fun lenBucket(p: String): String {
        val k = p.length
        return when { k <= 2 -> "2"; k == 3 -> "3"; k == 4 -> "4"; k <= 6 -> "5-6"; k <= 9 -> "7-9"; else -> "10+" }
    }

    private fun freqBucket(rank: Int) = when { rank < 100 -> "rank <100"; rank < 1000 -> "100-999"; rank < 3000 -> "1000-2999"; rank < 10000 -> "3000-9999"; else -> "10000+/none" }

    private fun collapse(p: String): String { val sb = StringBuilder(); for (ch in p) if (sb.isEmpty() || sb.last() != ch) sb.append(ch); return sb.toString() }

    /** What kind of confusion a top-1 miss is. */
    private fun confusion(c: Case, top: SwipeCandidate?, inTop5: Boolean, lex: SwipeLexicon): String {
        if (top == null) return "nothing decoded"
        val tp = WordFolding.fold(top.surface, lex::columnOf) ?: return "other"
        val e = c.path
        return when {
            tp == e -> if (top.surface.lowercase() == c.word.lowercase()) "case only" else if (top.surface.any { it == '\'' } || c.word.any { it == '\'' || it == '’' }) "same path: apostrophe" else if (top.surface.any { it.code > 127 } || c.word.any { it.code > 127 }) "same path: accent" else "same path: other"
            collapse(tp) == collapse(e) -> "double letter"
            e.startsWith(tp) -> "ending cut (top is prefix)"
            tp.startsWith(e) -> "ending added (word is prefix)"
            tp.first() != e.first() -> "different start"
            tp.last() != e.last() -> "different end"
            collapse(tp).length != collapse(e).length -> "middle: key count"
            else -> "middle: other key"
        } + if (inTop5) "" else " [not in top5]"
    }

    // ---------------------------------------------------------------- the runs

    @Test fun lab() {
        val mode = System.getenv("KAON_SWIPE_LAB")
        assumeTrue("set KAON_SWIPE_LAB", !mode.isNullOrBlank())
        val modes = mode!!.split(',')
        if ("diag" in modes) diag()
        if ("exp" in modes) exp()
        if ("langs" in modes) langs()
        if ("offset" in modes) offsets()
        if ("shortdiag" in modes) shortDiag()
        if ("short" in modes) shortExp()
        if ("probe" in modes) probe()
        if ("pairs" in modes) pairs()
        if ("ends" in modes) endsProbe()
        if ("long" in modes) longExp()
        if ("longlangs" in modes) longLangs()
        File(System.getenv("KAON_SWIPE_LAB_OUT") ?: "build/swipe-lab.md").writeText(report.toString())
    }

    private class LangData(val dict: KdicDictionary, val lex: SwipeLexicon, val top: List<Triple<String, String?, Int>>, val rank: Map<String, Int>, val freq: Map<String, Int>)

    private fun langData(lang: String, layout: SwipeLayout, n: Int): LangData {
        val dict = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
        val list = words(dict)
        val lex = SwipeLexiconBuilder.build(layout.letters, list)
        val rank = HashMap<String, Int>(); val freq = HashMap<String, Int>()
        for ((i, p) in list.withIndex()) { val k = SwipeContextPrior.key(p.first); if (k !in rank) { rank[k] = i; freq[k] = p.second } }
        val top = ArrayList<Triple<String, String?, Int>>()
        for ((w, f) in list) {
            if (top.size >= n) break
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            top += Triple(w, null, f)
        }
        return LangData(dict, lex, top, rank, freq)
    }

    private fun sets(lang: String, d: LangData, layout: SwipeLayout, top: Int = 10_000): List<Pair<String, () -> List<Case>>> {
        val ws = d.top.take(top)
        val held = heldOut(lang).map { Triple(it.second, it.first, 0) }
        val out = ArrayList<Pair<String, () -> List<Case>>>()
        if (System.getenv("KAON_SWIPE_LAB_ONLY_REAL") != null) {
            out += "en real" to { realCases(d.lex, d.rank, d.freq, System.getenv("KAON_SWIPE_LAB_REAL_MAX")?.toIntOrNull() ?: 20_000) }
            return out
        }
        out += "$lang top${ws.size} std" to { synthetic(ws, d.rank, d.freq, layout, d.lex, 20261207L + lang.hashCode(), 0.18, 0.0) }
        out += "$lang top${ws.size} sloppy" to { synthetic(ws, d.rank, d.freq, layout, d.lex, 20261308L + lang.hashCode(), 0.30, 0.35) }
        if (System.getenv("KAON_SWIPE_LAB_MORE") != null) {
            out += "$lang top${ws.size} offset 0.25 row" to { synthetic(ws, d.rank, d.freq, layout, d.lex, 20261409L + lang.hashCode(), 0.18, 0.0, 0.25) }
            out += "$lang top${ws.size} very sloppy" to { synthetic(ws, d.rank, d.freq, layout, d.lex, 20261510L + lang.hashCode(), 0.40, 0.5) }
        }
        if (held.isNotEmpty()) {
            out += "$lang held-out std" to { synthetic(held, d.rank, d.freq, layout, d.lex, 20261611L + lang.hashCode(), 0.18, 0.0) }
            out += "$lang held-out sloppy" to { synthetic(held, d.rank, d.freq, layout, d.lex, 20261712L + lang.hashCode(), 0.30, 0.35) }
        }
        if (lang == "en" && System.getenv("KAON_SWIPE_REAL") != null) {
            val max = System.getenv("KAON_SWIPE_LAB_REAL_MAX")?.toIntOrNull() ?: 20_000
            out += "en real (FUTO test)" to { realCases(d.lex, d.rank, d.freq, max) }
        }
        return out
    }

    private fun diag() {
        val v = Variant("shipped")
        for (lang in (System.getenv("KAON_SWIPE_LAB_LANGS") ?: "en,hi-latn").split(',')) {
            val layout = if (lang == "en" || lang == "hi-latn") qwerty else layoutOf(lang)!!
            val d = langData(lang, layout, 10_000)
            val r = Rescorer(layout, d.lex)
            for ((name, make) in sets(lang, d, layout)) {
                val cases = make()
                val all = Tally(); val ctx = Tally()
                val byLen = sortedMapOf<String, Tally>(); val byFreq = sortedMapOf<String, Tally>()
                val conf = HashMap<String, Int>()
                val examples = HashMap<String, MutableList<String>>()
                var inPool = 0; var inBeam = 0; var misses = 0
                val wide = Variant("wide", SwipeScoringParams.tunedV3(300), Shape(pool = 50))
                for (c in cases) {
                    val res = run(v, c, r, d.dict)
                    val rk = res.indexOfFirst { same(it.surface, c.word) }
                    all.add(rk)
                    if (c.prev != null || name.contains("held") || name.contains("real")) ctx.add(run(v.copy(ctx = true), c, r, d.dict).indexOfFirst { same(it.surface, c.word) })
                    byLen.getOrPut(lenBucket(c.path)) { Tally() }.add(rk)
                    byFreq.getOrPut(freqBucket(c.rank)) { Tally() }.add(rk)
                    if (rk != 0) {
                        misses++
                        val k = confusion(c, res.firstOrNull(), rk >= 0, d.lex)
                        conf[k] = (conf[k] ?: 0) + 1
                        val ex = examples.getOrPut(k) { ArrayList() }
                        if (ex.size < 8) ex += "${c.word}->${res.firstOrNull()?.surface}"
                        if (rk < 0) {
                            // was it in the decoder's 12 at all? in a wide beam?
                            val dec = decoders.getOrPut(v.params) { SwipeBeamDecoder(v.params) }
                            if (dec.decode(c.em, d.lex, 12).any { same(it.surface, c.word) }) inPool++
                            if (run(wide, c, r, d.dict, 50).any { same(it.surface, c.word) }) inBeam++
                        }
                    }
                }
                say("\n### $name — top-1 / top-3 (n): $all; with context: $ctx")
                say("by key-path length: " + byLen.entries.joinToString("; ") { "${it.key}: ${it.value}" })
                say("by frequency rank: " + byFreq.entries.joinToString("; ") { "${it.key}: ${it.value}" })
                say("misses $misses; not in top5 but in decoder 12: $inPool; found by beam 300 / pool 50: $inBeam")
                for ((k, n) in conf.entries.sortedByDescending { it.value }) say("  %-40s %5d (%.1f %% of words)  e.g. %s".format(k, n, 100.0 * n / cases.size, examples[k]!!.joinToString(", ")))
            }
        }
    }

    private fun variants(): List<Variant> {
        val spec = System.getenv("KAON_SWIPE_LAB_VARIANTS") ?: "base"
        val base = Variant("shipped")
        val out = ArrayList<Variant>()
        out += base
        for (s in spec.split(';')) {
            when (s.trim()) {
                "lambda" -> for (l in listOf(3.0, 3.5, 4.5, 5.0)) out += Variant("lambda $l", SwipeScoringParams.tunedV3().copy(lambda = l))
                "beta" -> for (b in listOf(0.0, 0.5, 0.75)) out += Variant("beta $b", SwipeScoringParams.tunedV3().copy(beta = b))
                "gamma" -> for (g in listOf(0.7, 0.8, 1.0)) out += Variant("gamma $g", SwipeScoringParams.tunedV3().copy(gamma = g))
                "weight" -> for (w in listOf(2.0, 4.0, 5.0, 6.0)) out += Variant("shape w $w", shape = Shape(weight = w))
                "pool" -> for (p in listOf(20, 30)) out += Variant("pool $p", shape = Shape(pool = p))
                "beam" -> for (b in listOf(50, 200)) out += Variant("beam $b", SwipeScoringParams.tunedV3(b))
                "ends" -> for (e in listOf(0.5, 1.0, 2.0)) for (w in listOf(3.0, 4.0)) out += Variant("ends $e w $w", shape = Shape(weight = w, endW = e))
                "dtw" -> for (band in listOf(3, 6)) for (w in listOf(3.0, 4.0, 5.0)) out += Variant("dtw band $band w $w", shape = Shape(weight = w, mode = "dtw", band = band))
                "mix" -> for (dw in listOf(0.5, 1.0, 2.0)) out += Variant("mean+dtw $dw", shape = Shape(dtwW = dw))
                "points" -> for (p in listOf(24, 48)) out += Variant("points $p", shape = Shape(points = p))
                "cap" -> for (c in listOf(1.5, 2.0)) out += Variant("cap $c", shape = Shape(cap = c))
                "v4" -> out += Variant("v4 visits", SwipeScoringParams.tunedV4())
                "v4x" -> { val p = SwipeScoringParams.tunedV4(); for (l in listOf(3.5, 4.5)) out += Variant("v4 lambda $l", p.copy(lambda = l)); for (b in listOf(0.0, 0.5)) out += Variant("v4 beta $b", p.copy(beta = b)) }
                "ctx" -> { out += Variant("ctx", ctx = true); for (cap in listOf(1.0, 1.5, 2.5)) out += Variant("ctx cap $cap", ctx = true, ctxParams = SwipeContextPrior.Params(cap = cap)) }
                "v4ctx" -> { val p = SwipeScoringParams.tunedV4(); out += Variant("v4 ctx", p, ctx = true); for (cap in listOf(1.0, 1.5)) out += Variant("v4 ctx cap $cap", p, ctx = true, ctxParams = SwipeContextPrior.Params(cap = cap)) }
                "combo" -> { val p = SwipeScoringParams.tunedV4(); for (b in listOf(0.25, 0.5)) for (e in listOf(0.0, 0.5, 1.0, 2.0)) out += Variant("v4 beta $b ends $e", p.copy(beta = b), Shape(endW = e)) }
                "v4ends" -> { val p = SwipeScoringParams.tunedV4(); for (e in listOf(0.5, 1.0, 1.5, 2.0)) for (w in listOf(2.5, 3.0, 4.0)) out += Variant("v4 ends $e w $w", p, Shape(weight = w, endW = e)) }
                "v4beam" -> { out += Variant("v4 beam 150", SwipeScoringParams.tunedV4(150)); out += Variant("v4 beam 200", SwipeScoringParams.tunedV4(200)) }
                "start" -> { val p = SwipeScoringParams.tunedV4(); for (e in listOf(0.25, 0.5, 1.0, 1.5)) out += Variant("v4 start $e", p, Shape(startW = e)); for (e in listOf(0.5, 1.0)) out += Variant("v4 start $e w 2.5", p, Shape(weight = 2.5, startW = e)) }
                "v4w" -> { val p = SwipeScoringParams.tunedV4(); for (w in listOf(2.0, 2.5)) out += Variant("v4 w $w", p, Shape(weight = w)) }
                "base", "" -> {}
                else -> error("unknown variant set $s")
            }
        }
        return out
    }

    private fun exp() {
        val vs = variants()
        for (lang in (System.getenv("KAON_SWIPE_LAB_LANGS") ?: "en,hi-latn").split(',')) {
            val layout = if (lang == "en" || lang == "hi-latn") qwerty else layoutOf(lang)!!
            val top = System.getenv("KAON_SWIPE_LAB_TOP")?.toIntOrNull() ?: 10_000
            val d = langData(lang, layout, top)
            val r = Rescorer(layout, d.lex)
            for ((name, make) in sets(lang, d, layout, top)) {
                val cases = make()
                val tallies = vs.map { Tally() }
                val weighted = vs.map { doubleArrayOf(0.0, 0.0) }
                for (c in cases) for ((i, v) in vs.withIndex()) {
                    val rk = run(v, c, r, d.dict).indexOfFirst { same(it.surface, c.word) }
                    tallies[i].add(rk)
                    val w = Math.pow(10.0, c.freq / 32.0)
                    weighted[i][0] += w; if (rk == 0) weighted[i][1] += w
                }
                say("\n### $name")
                for ((i, v) in vs.withIndex()) say("  %-28s %s  usage-weighted top-1 %.2f".format(v.name, tallies[i], 100 * weighted[i][1] / weighted[i][0]))
            }
        }
    }

    private fun langs() {
        val v3 = Variant("v3")
        val v4 = Variant("v4", SwipeScoringParams.tunedV4())
        val held = listOf(
            Variant("v3 none"), Variant("v3 ctx", ctx = true), Variant("v4 none", SwipeScoringParams.tunedV4()),
            Variant("v4 ctx", SwipeScoringParams.tunedV4(), ctx = true),
            Variant("v4 ctx1", SwipeScoringParams.tunedV4(), ctx = true, ctxParams = SwipeContextPrior.Params(cap = 1.0)),
        )
        val only = System.getenv("KAON_SWIPE_LAB_LAYOUTS")?.split(',')
        val layouts = layoutDir.listFiles()!!.map { it.name.removeSuffix(".layout") }.sorted()
        say("| layout | top2000 std v3 | v4 | held-out words | " + held.joinToString(" | ") { "std ${it.name}" } + " | " + held.joinToString(" | ") { "sloppy ${it.name}" } + " |")
        for (name in layouts) {
            if (only != null && name !in only) continue
            val lang = name.substringBefore('_').let { if (name.startsWith("hi_latn")) "hi-latn" else it }
            if (name == "en_dvorak" || !File(dictDir, "$lang.kdic").isFile) continue
            val layout = layoutOf(name) ?: continue
            val d = langData(lang, layout, 2000)
            val r = Rescorer(layout, d.lex)
            val cases = synthetic(d.top, d.rank, d.freq, layout, d.lex, 99L + lang.hashCode(), 0.18, 0.0)
            val t3 = Tally(); val t4 = Tally()
            for (c in cases) {
                t3.add(run(v3, c, r, d.dict).indexOfFirst { same(it.surface, c.word) })
                t4.add(run(v4, c, r, d.dict).indexOfFirst { same(it.surface, c.word) })
            }
            val words = heldOut(lang).take(1500).map { Triple(it.second, it.first, 0) }
            val cells = ArrayList<String>()
            for ((li, lv) in listOf(0.18 to 0.0, 0.30 to 0.35).withIndex()) {
                val hc = synthetic(words, d.rank, d.freq, layout, d.lex, 555L + li + lang.hashCode(), lv.first, lv.second)
                val ts = held.map { Tally() }
                for (c in hc) for ((k, v) in held.withIndex()) ts[k].add(run(v, c, r, d.dict).indexOfFirst { same(it.surface, c.word) })
                cells += ts.map { if (it.n == 0) "-" else "%.1f".format(100.0 * it.t1 / it.n) }
                if (li == 0) cells.add(0, words.size.toString())
            }
            say("| $name | %.1f | %.1f | ".format(100.0 * t3.t1 / t3.n.coerceAtLeast(1), 100.0 * t4.t1 / t4.n.coerceAtLeast(1)) + cells.joinToString(" | ") + " |")
        }
    }

    // ---------------------------------------------------------------- per-user offset (FUTO sessions)

    class RealRow(val session: String, val word: String, val xs: FloatArray, val ys: FloatArray, val ts: LongArray)

    private fun realRows(file: String, max: Int): List<RealRow> {
        val out = ArrayList<RealRow>()
        val ok = Regex("[a-zA-Z][a-zA-Z'’]*")
        GZIPInputStream(File(file).inputStream()).bufferedReader().useLines { lines ->
            for (line in lines) {
                if (out.size >= max) break
                val o = Json.parseToJsonElement(line).jsonObject.let { (it["row"] as? JsonObject) ?: it }
                if (o["potentially_invalid_sentence"]?.jsonPrimitive?.booleanOrNull == true) continue
                val word = o["word"]?.jsonPrimitive?.content?.trim() ?: continue
                if (!ok.matches(word)) continue
                val pts = o["data"]?.jsonArray ?: continue
                if (pts.size < 3) continue
                val xs = FloatArray(pts.size); val ys = FloatArray(pts.size); val ts = LongArray(pts.size)
                for ((i, p) in pts.withIndex()) {
                    val q = p.jsonObject
                    xs[i] = (q["x"]!!.jsonPrimitive.doubleOrNull!! * 1080).toFloat()
                    ys[i] = (q["y"]!!.jsonPrimitive.doubleOrNull!! * 480).toFloat()
                    ts[i] = q["t"]!!.jsonPrimitive.doubleOrNull!!.toLong()
                }
                out += RealRow(o["session"]?.jsonPrimitive?.content ?: "", word, xs, ys, ts)
            }
        }
        return out
    }

    /** Residual (dx, dy) in px of a stroke against the ideal path of [word]: "ends" = first/last point, else arc-length mean. */
    private fun residual(row: RealRow, word: String, lex: SwipeLexicon, how: String): DoubleArray? {
        val path = WordFolding.fold(word, lex::columnOf) ?: return null
        val cols = ArrayList<Int>()
        for (ch in path) { val c = qwerty.indexOf(ch); if (c < 0) return null; if (cols.isEmpty() || cols.last() != c) cols += c }
        if (cols.size < 2) return null
        val kx = DoubleArray(cols.size) { qwerty.centersX[cols[it]] * 1080.0 }
        val ky = DoubleArray(cols.size) { qwerty.centersY[cols[it]] * 480.0 }
        val n = row.xs.size
        if (how == "ends") {
            val dx = ((row.xs[0] - kx[0]) + (row.xs[n - 1] - kx.last())) / 2
            val dy = ((row.ys[0] - ky[0]) + (row.ys[n - 1] - ky.last())) / 2
            return doubleArrayOf(dx, dy)
        }
        val r = Rescorer(qwerty, lex)
        val (sx, sy) = r.resample(DoubleArray(n) { row.xs[it].toDouble() }, DoubleArray(n) { row.ys[it].toDouble() }, n, 32) ?: return null
        val (wx, wy) = r.resample(kx, ky, kx.size, 32) ?: return null
        var dx = 0.0; var dy = 0.0
        for (i in 0 until 32) { dx += sx[i] - wx[i]; dy += sy[i] - wy[i] }
        return doubleArrayOf(dx / 32, dy / 32)
    }

    private fun offsets() {
        val file = System.getenv("KAON_SWIPE_REAL") ?: return
        val d = langData("en", qwerty, 10)
        val rows = realRows(file, System.getenv("KAON_SWIPE_LAB_REAL_MAX")?.toIntOrNull() ?: 20_000)
        val v = Variant("shipped")
        val r = Rescorer(qwerty, d.lex)
        fun rankWith(row: RealRow, dx: Double, dy: Double): Int {
            val xs = FloatArray(row.xs.size) { (row.xs[it] - dx).toFloat() }
            val ys = FloatArray(row.ys.size) { (row.ys[it] - dy).toFloat() }
            val (em, nx, ny) = prepare(xs, ys, row.ts, qwerty, d.lex) ?: return -1
            val c = Case(row.word, null, "", 0, 0, em, nx, ny, nx.size)
            return run(v, c, r, d.dict).indexOfFirst { same(it.surface, row.word) }
        }
        val bySession = rows.groupBy { it.session }
        say("\n### per-user offset, FUTO ${rows.size} rows, ${bySession.size} sessions (median ${bySession.values.map { it.size }.sorted()[bySession.size / 2]} rows)")
        // the residuals themselves
        val all = rows.mapNotNull { residual(it, it.word, d.lex, "mean") }
        say("mean residual over all rows (px, key 108 x 160): dx %.1f dy %.1f".format(all.map { it[0] }.average(), all.map { it[1] }.average()))
        val sessMeans = bySession.values.map { rs -> val res = rs.mapNotNull { residual(it, it.word, d.lex, "mean") }; doubleArrayOf(res.map { it[0] }.average(), res.map { it[1] }.average()) }
        say("per-session mean residual sd: dx %.1f dy %.1f px".format(sd(sessMeans.map { it[0] }), sd(sessMeans.map { it[1] })))
        val base = Tally()
        val oracle = HashMap<String, Tally>()
        val online = HashMap<String, Tally>()
        val configs = listOf("mean" to 0.1, "mean" to 0.2, "mean" to 0.3, "ends" to 0.2)
        for ((sess, rs) in bySession) {
            val res = rs.mapNotNull { residual(it, it.word, d.lex, "mean") }
            val ox = res.map { it[0] }.average(); val oy = res.map { it[1] }.average()
            val states = configs.map { doubleArrayOf(0.0, 0.0, 0.0) } // dx, dy, count
            for (row in rs) {
                val b = rankWith(row, 0.0, 0.0)
                base.add(b)
                oracle.getOrPut("global session mean") { Tally() }.add(rankWith(row, ox, oy))
                for ((i, cfg) in configs.withIndex()) {
                    val st = states[i]
                    // shrink towards 0 while few words are seen
                    val k = st[2] / (st[2] + 5.0)
                    val rk = rankWith(row, st[0] * k, st[1] * k)
                    online.getOrPut("${cfg.first} ema ${cfg.second}") { Tally() }.add(rk)
                    if (rk == 0) {
                        val rr = residual(row, row.word, d.lex, cfg.first) ?: continue
                        val a = maxOf(cfg.second, 1.0 / (st[2] + 1))
                        st[0] += a * (rr[0] - st[0]); st[1] += a * (rr[1] - st[1]); st[2] += 1
                    }
                }
            }
        }
        say("no offset: $base")
        for ((k, t) in oracle) say("oracle $k: $t")
        for ((k, t) in online) say("online $k: $t")
    }

    // ---------------------------------------------------------------- short words (after 0.1.26)

    private fun keyVisits(path: String) = collapse(path).length

    /** Length of the stroke in key units (x by key width, y by row pitch). */
    private fun strokeKeys(c: Case, r: Rescorer): Double {
        var s = 0.0
        for (i in 1 until c.m) s += hypot((c.nx[i] - c.nx[i - 1]) / r.kw, (c.ny[i] - c.ny[i - 1]) / r.rh)
        return s
    }

    /** Length of a word's ideal path (key centres) in key units. */
    private fun wordKeys(surface: String, r: Rescorer): Double {
        val (wx, wy) = r.wordPoly(surface) ?: return -1.0
        var s = 0.0
        for (i in 1 until wx.size) s += hypot(wx[i] - wx[i - 1], wy[i] - wy[i - 1])
        return s
    }

    private fun shortSets(d: LangData, lang: String): List<Pair<String, () -> List<Case>>> {
        val ws = d.top.take(System.getenv("KAON_SWIPE_LAB_TOP")?.toIntOrNull() ?: 10_000)
        val out = ArrayList<Pair<String, () -> List<Case>>>()
        val only = System.getenv("KAON_SWIPE_LAB_SETS")?.split(',')
        fun add(name: String, make: () -> List<Case>) { if (only == null || only.any { name.contains(it) }) out += name to make }
        if (lang == "en" && System.getenv("KAON_SWIPE_REAL") != null) {
            add("en real") { realCases(d.lex, d.rank, d.freq, System.getenv("KAON_SWIPE_LAB_REAL_MAX")?.toIntOrNull() ?: 20_000) }
        }
        add("$lang top${ws.size} std") { synthetic(ws, d.rank, d.freq, qwerty, d.lex, 20261207L + lang.hashCode(), 0.18, 0.0) }
        add("$lang top${ws.size} sloppy") { synthetic(ws, d.rank, d.freq, qwerty, d.lex, 20261308L + lang.hashCode(), 0.30, 0.35) }
        val held = heldOut(lang).map { Triple(it.second, it.first, 0) }
        if (held.isNotEmpty()) add("$lang held-out std") { synthetic(held, d.rank, d.freq, qwerty, d.lex, 20261611L + lang.hashCode(), 0.18, 0.0) }
        return out
    }

    /** Where the short words lose: the shipped matching (tunedV4, shape 3, context cap 1.0), misses of 2 to 4 key visits. */
    private fun shortDiag() {
        val v = Variant("now", SwipeScoringParams.tunedV4(), ctx = true, ctxParams = SwipeContextPrior.Params.SHARPER)
        val p = v.params
        for (lang in (System.getenv("KAON_SWIPE_LAB_LANGS") ?: "en").split(',')) {
            val d = langData(lang, qwerty, 10_000)
            val r = Rescorer(qwerty, d.lex)
            for ((name, make) in shortSets(d, lang)) {
                val cases = make()
                say("\n### $name (${cases.size}): short-word misses")
                val byLen = sortedMapOf<Int, Tally>()
                val conf = HashMap<String, Int>()
                val ex = HashMap<String, MutableList<String>>()
                // component sums winner - expected, per confusion kind: ctc/len^g, beta*len, lambda*lnf, -w*shape, ctx
                val comp = HashMap<String, DoubleArray>()
                var inPool = 0; var inWide = 0; var miss = 0
                val ratioOk = ArrayList<Double>(); val ratioWin = ArrayList<Double>()
                for (c in cases) {
                    val k = keyVisits(c.path)
                    val useCtx = c.prev != null || name.contains("real") || name.contains("held")
                    val res = run(v.copy(ctx = useCtx), c, r, d.dict, 12)
                    val rk = res.indexOfFirst { same(it.surface, c.word) }
                    byLen.getOrPut(minOf(k, 8)) { Tally() }.add(rk)
                    if (k > 4 || rk == 0) continue
                    miss++
                    val kind = "len $k " + confusion(c, res.firstOrNull(), rk in 0..4, d.lex).replace(" [not in top5]", "") + if (rk in 0..2) " (top3)" else if (rk >= 0) " (top12)" else " (out)"
                    conf[kind] = (conf[kind] ?: 0) + 1
                    val e = ex.getOrPut(kind) { ArrayList() }
                    if (e.size < 10) e += "${c.word}->${res.firstOrNull()?.surface}"
                    val dec = decoders.getOrPut(p) { SwipeBeamDecoder(p) }
                    val raw = dec.decode(c.em, d.lex, 30)
                    if (raw.any { same(it.surface, c.word) }) inPool++
                    if (SwipeBeamDecoder(SwipeScoringParams.tunedV4(400)).decode(c.em, d.lex, 100).any { same(it.surface, c.word) }) inWide++
                    val win = res.firstOrNull() ?: continue
                    val exp = raw.firstOrNull { same(it.surface, c.word) } ?: continue
                    val winRaw = raw.firstOrNull { it.surface == win.surface } ?: continue
                    fun parts(cand: SwipeCandidate): DoubleArray? {
                        val path = WordFolding.fold(cand.surface, d.lex::columnOf) ?: return null
                        val len = keyVisits(path)
                        val lnf = kotlin.math.ln(cand.freq + 1e-10)
                        val ctcN = cand.score - p.beta * len - p.lambda * lnf
                        val stroke = r.resample(DoubleArray(c.m) { c.nx[it] / r.kw }, DoubleArray(c.m) { c.ny[it] / r.rh }, c.m, 32) ?: return null
                        val shape = r.cost(c, cand.surface, Shape(), stroke)
                        val ctx = if (useCtx) SentenceSwipes.prior(d.dict, c.prev, v.ctxParams)?.bonus(cand.surface, cand.freq) ?: 0.0 else 0.0
                        return doubleArrayOf(ctcN, p.beta * len, p.lambda * lnf, -3.0 * shape, ctx, ctcN * Math.pow(len.toDouble(), p.gamma))
                    }
                    val a = parts(winRaw) ?: continue
                    val b = parts(exp) ?: continue
                    val sums = comp.getOrPut(kind) { DoubleArray(7) }
                    for (i in 0 until 6) sums[i] += a[i] - b[i]
                    sums[6] += 1.0
                    val sk = strokeKeys(c, r)
                    ratioOk += sk / wordKeys(c.word, r).coerceAtLeast(0.3)
                    ratioWin += sk / wordKeys(win.surface, r).coerceAtLeast(0.3)
                }
                say("by key visits: " + byLen.entries.joinToString("; ") { "${it.key}: ${it.value}" })
                say("short misses $miss; expected in decoder pool 30: $inPool; in beam 400 / 100: $inWide")
                say("stroke length / ideal length, median: expected %.2f, winner %.2f".format(ratioOk.sorted().getOrElse(ratioOk.size / 2) { 0.0 }, ratioWin.sorted().getOrElse(ratioWin.size / 2) { 0.0 }))
                say("  kind | n | winner - expected: ctc/len^g, beta*len, lambda*lnf, -3*shape, ctx, raw ctc | examples")
                for ((kind, n) in conf.entries.sortedByDescending { it.value }.take(30)) {
                    val s = comp[kind]
                    val cell = if (s == null || s[6] == 0.0) "-" else (0 until 6).joinToString(" ") { "%+.2f".format(s[it] / s[6]) }
                    say("  %-52s %4d  %s  %s".format(kind, n, cell, ex[kind]!!.joinToString(", ")))
                }
            }
        }
    }

    /** Every case of the words in KAON_SWIPE_LAB_PROBE: previous word, rank, top 3 and the context bonus of each. */
    private fun probe() {
        val words = System.getenv("KAON_SWIPE_LAB_PROBE")!!.split(',').map { SwipeContextPrior.key(it) }.toSet()
        val v = Variant("now", SwipeScoringParams.tunedV4())
        val d = langData("en", qwerty, 10_000)
        val r = Rescorer(qwerty, d.lex)
        for ((name, make) in shortSets(d, "en")) {
            say("\n### probe $name")
            val hist = HashMap<String, Int>()
            for (c in make()) {
                if (SwipeContextPrior.key(c.word) !in words) continue
                val res = run(v, c, r, d.dict, 12)
                val p = SentenceSwipes.prior(d.dict, c.prev, SwipeContextPrior.Params.SHARPER)
                val rk = SentenceSwipes.withPrior(res, p).indexOfFirst { same(it.surface, c.word) }
                val top = res.take(3).joinToString(" ") { "%s(%.2f f%d b%.2f p%.4f)".format(it.surface, it.score, it.freq, p?.bonus(it.surface, it.freq) ?: 0.0, p?.probability(it.surface) ?: 0.0) }
                say("  ${c.word} prev=${c.prev} rank=$rk  $top")
                val k = "${c.word.lowercase()} rank ${if (rk == 0) "1" else "miss"}"
                hist[k] = (hist[k] ?: 0) + 1
            }
            say("  $hist")
        }
    }

    /** One candidate of the decoder's pool with what each part of the score says about it. */
    class CF(
        val surface: String, val dec: Double, val ctc: Double, val len: Int, val lnf: Double, val shape: Double,
        val p: Double, val ideal: Double, val freq: Int, val endD: Double, val startD: Double,
        val ext: DoubleArray = DoubleArray(0),
    )

    class CaseF(val word: String, val visits: Int, val pathLen: Int, val stroke: Double, val ctx: Boolean, val cands: List<CF>, val rank: Int = 0, val freq: Int = 0)

    private val EXTS = doubleArrayOf(0.1, 0.2, 0.3, 0.45)

    class SV(val name: String, val pool: Int = 12, val score: (CaseF, CF) -> Double)

    private fun bonus(p: Double, cap: Double, weight: Double = 1.0, scale: Double = 30.0) =
        if (p <= 0.0) 0.0 else min(cap, weight * kotlin.math.ln(1.0 + scale * p))

    private fun features(c: Case, r: Rescorer, d: LangData, ctx: Boolean, priors: HashMap<String?, SwipeContextPrior?>, exts: Boolean = true): CaseF {
        val params = SwipeScoringParams.tunedV4()
        val dec = decoders.getOrPut(params) { SwipeBeamDecoder(params) }
        val raw = dec.decode(c.em, d.lex, 30)
        val stroke = r.resample(DoubleArray(c.m) { c.nx[it] / r.kw }, DoubleArray(c.m) { c.ny[it] / r.rh }, c.m, 32)
        val prior = if (!ctx) null else {
            val key = c.prev?.lowercase()
            if (priors.containsKey(key)) priors[key] else SentenceSwipes.prior(d.dict, c.prev, SwipeContextPrior.Params.SHARPER).also { priors[key] = it }
        }
        val out = ArrayList<CF>(raw.size)
        for (cand in raw) {
            val path = WordFolding.fold(cand.surface, d.lex::columnOf) ?: continue
            val len = keyVisits(path)
            val lnf = kotlin.math.ln(cand.freq + 1e-10)
            val ctcN = cand.score - params.beta * len - params.lambda * lnf
            var shape = 0.0; var endD = 0.0; var startD = 0.0
            if (stroke != null) {
                shape = r.cost(c, cand.surface, Shape(), stroke).coerceAtLeast(0.0)
                val wp = r.wordPoly(cand.surface)
                if (wp != null) {
                    val (sx, sy) = stroke
                    startD = min(hypot(sx[0] - wp.first[0], sy[0] - wp.second[0]), 3.0)
                    endD = min(hypot(sx[31] - wp.first.last(), sy[31] - wp.second.last()), 3.0)
                }
            }
            val ext = if (!exts) DoubleArray(0) else if (stroke == null) DoubleArray(EXTS.size) { shape } else DoubleArray(EXTS.size) { r.cost(c, cand.surface, Shape(), stroke, EXTS[it]).coerceAtLeast(0.0) }
            out += CF(cand.surface, cand.score, ctcN * Math.pow(len.toDouble(), params.gamma), len, lnf, shape,
                prior?.probability(cand.surface) ?: 0.0, wordKeys(cand.surface, r), cand.freq, endD, startD, ext)
        }
        return CaseF(c.word, keyVisits(c.path), c.path.length, strokeKeys(c, r), ctx, out, c.rank, c.freq)
    }

    private fun base(f: CaseF, c: CF, w: Double = 3.0, cap: Double = 1.0) = c.dec - w * c.shape + (if (f.ctx) bonus(c.p, cap) else 0.0)

    /** Final score recomputed from the raw CTC with other length terms. */
    private fun refinal(c: CF, gamma: Double = 0.9, beta: Double = 0.25, lambda: Double = 4.0) =
        c.ctc / Math.pow(c.len.coerceAtLeast(1).toDouble(), gamma) + beta * c.len + lambda * c.lnf

    private fun shortVariants(): List<SV> {
        val out = ArrayList<SV>()
        out += SV("shipped") { f, c -> base(f, c) }
        for (g in (System.getenv("KAON_SWIPE_LAB_SHORT") ?: "").split(',')) when (g.trim()) {
            "lamstroke" -> for (lim in listOf(2.5, 3.5, 5.0)) for (dl in listOf(0.5, 1.0, 2.0)) out += SV("lambda +$dl stroke<$lim") { f, c -> base(f, c) + (if (f.stroke < lim) dl * c.lnf else 0.0) }
            "lamcand" -> for (k in listOf(2, 3)) for (dl in listOf(0.5, 1.0, 2.0)) out += SV("lambda +$dl cand<=$k") { f, c -> base(f, c) + (if (c.len <= k) dl * c.lnf else 0.0) }
            "shapestroke" -> for (lim in listOf(2.5, 3.5, 5.0)) for (w in listOf(1.5, 2.0, 4.0, 5.0)) out += SV("shape $w stroke<$lim") { f, c -> base(f, c, if (f.stroke < lim) w else 3.0) }
            "ctxstroke" -> for (lim in listOf(2.5, 3.5, 5.0)) for (cap in listOf(1.5, 2.0, 3.0)) out += SV("ctx cap $cap stroke<$lim") { f, c -> base(f, c, cap = if (f.stroke < lim) cap else 1.0) }
            "gamma" -> for (gm in listOf(0.7, 0.8, 1.0, 1.1)) out += SV("gamma $gm") { f, c -> base(f, c) - c.dec + refinal(c, gamma = gm) }
            "beta" -> for (b in listOf(0.0, 0.1, 0.4)) out += SV("beta $b") { f, c -> base(f, c) - c.dec + refinal(c, beta = b) }
            "betashort" -> for (lim in listOf(3.5, 5.0)) for (b in listOf(0.0, 0.1, 0.5)) out += SV("beta $b stroke<$lim") { f, c -> base(f, c) - c.dec + refinal(c, beta = if (f.stroke < lim) b else 0.25) }
            "gammashort" -> for (lim in listOf(3.5, 5.0)) for (gm in listOf(0.7, 1.1, 1.3)) out += SV("gamma $gm stroke<$lim") { f, c -> base(f, c) - c.dec + refinal(c, gamma = if (f.stroke < lim) gm else 0.9) }
            "ratio" -> for (w in listOf(0.5, 1.0, 2.0)) out += SV("length ratio $w") { f, c -> base(f, c) - w * kotlin.math.abs(kotlin.math.ln(f.stroke.coerceAtLeast(0.3) / c.ideal.coerceAtLeast(0.3))) }
            "ratioshort" -> for (lim in listOf(3.5, 5.0)) for (w in listOf(0.5, 1.0, 2.0)) out += SV("length ratio $w stroke<$lim") { f, c -> base(f, c) - (if (f.stroke < lim) w * kotlin.math.abs(kotlin.math.ln(f.stroke.coerceAtLeast(0.3) / c.ideal.coerceAtLeast(0.3))) else 0.0) }
            "pool" -> for (pl in listOf(6, 20, 30)) out += SV("pool $pl", pool = pl) { f, c -> base(f, c) }
            "endsshort" -> for (lim in listOf(3.5, 5.0)) for (w in listOf(0.5, 1.0)) out += SV("ends $w stroke<$lim") { f, c -> base(f, c) - (if (f.stroke < lim) 3.0 * w * (c.startD + c.endD) / 2 else 0.0) }
            "linf" -> for (mu in listOf(0.015, 0.02, 0.025, 0.03, 0.04)) out += SV("linear f $mu") { f, c -> base(f, c) - 4.0 * c.lnf + mu * c.freq }
            "mixf" -> for (l in listOf(2.0, 3.0)) for (mu in listOf(0.005, 0.01, 0.015)) out += SV("ln f $l + linear $mu") { f, c -> base(f, c) - (4.0 - l) * c.lnf + mu * c.freq }
            "linfshort" -> for (lim in listOf(3.5, 5.0, 7.0)) for (mu in listOf(0.02, 0.03)) out += SV("linear f $mu stroke<$lim") { f, c -> base(f, c) + (if (f.stroke < lim) -4.0 * c.lnf + mu * c.freq else 0.0) }
            "lamlow" -> for (lim in listOf(3.5, 5.0, 7.0)) for (l in listOf(2.5, 3.0, 3.5)) out += SV("lambda $l stroke<$lim") { f, c -> base(f, c) + (if (f.stroke < lim) (l - 4.0) * c.lnf else 0.0) }
            "ext" -> for ((i, e) in EXTS.withIndex()) out += SV("overshoot $e") { f, c -> base(f, c) + 3.0 * (c.shape - c.ext[i]) }
            "extshort" -> for (lim in listOf(3.5, 5.0, 7.0)) for ((i, e) in EXTS.withIndex()) out += SV("overshoot $e stroke<$lim") { f, c -> base(f, c) + (if (f.stroke < lim) 3.0 * (c.shape - c.ext[i]) else 0.0) }
            "ctcw" -> for (lim in listOf(3.5, 5.0, 7.0)) for (k in listOf(0.8, 1.25, 1.5)) out += SV("ctc x$k stroke<$lim") { f, c -> base(f, c) + (if (f.stroke < lim) (k - 1.0) * (c.dec - 0.25 * c.len - 4.0 * c.lnf) else 0.0) }
            "ctcvis" -> for (vis in listOf(2, 3, 4)) for (k in listOf(0.8, 1.25)) out += SV("ctc x$k top visits<=$vis") { f, c -> base(f, c) + (if (f.cands.isNotEmpty() && f.cands[0].len <= vis) (k - 1.0) * (c.dec - 0.25 * c.len - 4.0 * c.lnf) else 0.0) }
            "combo" -> {
                out += SV("mixf2/0.01 + overshoot 0.2") { f, c -> base(f, c) - 2.0 * c.lnf + 0.01 * c.freq + 3.0 * (c.shape - c.ext[1]) }
                out += SV("mixf2/0.01 + gamma 0.8") { f, c -> base(f, c) - c.dec + refinal(c, gamma = 0.8) - 2.0 * c.lnf + 0.01 * c.freq }
                out += SV("gamma 0.8 + overshoot 0.2") { f, c -> base(f, c) - c.dec + refinal(c, gamma = 0.8) + 3.0 * (c.shape - c.ext[1]) }
                out += SV("overshoot 0.1 + shape 2 stroke<5") { f, c -> base(f, c, if (f.stroke < 5.0) 2.0 else 3.0) + (if (f.stroke < 5.0) 2.0 else 3.0) * (c.shape - c.ext[0]) }
            }
            "grid" -> for (lim in listOf(4.0, 5.0, 6.0)) for (w in listOf(1.5, 2.0, 2.5, 3.0)) for (ei in listOf(-1, 0, 1)) {
                if (w == 3.0 && ei == -1) continue
                val e = if (ei < 0) 0.0 else EXTS[ei]
                out += SV("short<$lim shape $w overshoot $e") { f, c -> if (f.stroke >= lim) base(f, c) else base(f, c, w) + w * (c.shape - (if (ei < 0) c.shape else c.ext[ei])) }
            }
            "final" -> {
                out += SV("A: short<5 shape 1.5 overshoot 0.1") { f, c -> if (f.stroke >= 5.0) base(f, c) else base(f, c, 1.5) + 1.5 * (c.shape - c.ext[0]) }
                out += SV("overshoot 0.2 (all)") { f, c -> base(f, c) + 3.0 * (c.shape - c.ext[1]) }
                out += SV("gamma 0.8 (all)") { f, c -> base(f, c) - c.dec + refinal(c, gamma = 0.8) }
                out += SV("ln f 2 + linear 0.01 (all)") { f, c -> base(f, c) - 2.0 * c.lnf + 0.01 * c.freq }
            }
            "", "base" -> {}
            else -> error("unknown short variant group $g")
        }
        return out
    }

    private fun pairs() {
        val dict = KdicDictionary.read(File(dictDir, "en.kdic").readBytes())
        say("starters: " + dict.sentenceStarters().take(25).joinToString { "%s %.4f".format(it.word, it.probability) })
        say("starters with it: " + dict.sentenceStarters().filter { it.word.lowercase().startsWith("it") }.joinToString { "%s %.4f".format(it.word, it.probability) })
        for (w in listOf("of", "in", "and", "to", "for", "but", "on", "that")) {
            val f = dict.followersOf(w)
            say("$w: ${f.size} followers; " + f.take(12).joinToString { "%s %.3f".format(it.word, it.probability) } + " | it*: " + f.filter { it.word.lowercase().startsWith("it") }.joinToString { "%s %.4f".format(it.word, it.probability) })
        }
    }

    /** Where people's strokes start and end against the word's first and last keys, along and across the first / last segment. */
    private fun endsProbe() {
        val d = langData("en", qwerty, 10_000)
        val r = Rescorer(qwerty, d.lex)
        val v = Variant("now", SwipeScoringParams.tunedV4())
        for ((name, make) in shortSets(d, "en")) {
            val groups = linkedMapOf<String, MutableList<DoubleArray>>()
            for (c in make()) {
                val (wx, wy) = r.wordPoly(c.word) ?: continue
                if (wx.size < 2) continue
                val k = wx.size
                val px = DoubleArray(c.m) { c.nx[it] / r.kw }; val py = DoubleArray(c.m) { c.ny[it] / r.rh }
                fun along(ax: Double, ay: Double, bx: Double, by: Double, qx: Double, qy: Double): DoubleArray {
                    val dx = bx - ax; val dy = by - ay; val l = hypot(dx, dy).coerceAtLeast(1e-9)
                    val ex = qx - bx; val ey = qy - by
                    return doubleArrayOf((ex * dx + ey * dy) / l, (-ex * dy + ey * dx) / l)
                }
                val e = along(wx[k - 2], wy[k - 2], wx[k - 1], wy[k - 1], px[c.m - 1], py[c.m - 1])
                val s0 = along(wx[1], wy[1], wx[0], wy[0], px[0], py[0]) // positive = before the first key, away from the second
                val rk = run(v, c, r, d.dict, 5).indexOfFirst { same(it.surface, c.word) }
                val g = (if (k <= 4) "visits ${k}" else "visits 5+") + if (rk == 0) " hit" else " miss"
                groups.getOrPut(g) { ArrayList() } += doubleArrayOf(e[0], kotlin.math.abs(e[1]), s0[0], kotlin.math.abs(s0[1]))
            }
            say("\n### ends $name: stroke end past the last key along the last segment (+ overshoot), across; start before the first key, across (key units; median, quartiles)")
            for ((g, l) in groups.toSortedMap()) {
                fun q(i: Int): String { val x = l.map { it[i] }.sorted(); return "%.2f [%.2f, %.2f]".format(x[x.size / 2], x[x.size / 4], x[3 * x.size / 4]) }
                say("  %-16s n=%5d  end along %s  across %s | start before %s  across %s".format(g, l.size, q(0), q(1), q(2), q(3)))
            }
        }
    }

    private fun shortExp() {
        val vs = shortVariants()
        for (lang in (System.getenv("KAON_SWIPE_LAB_LANGS") ?: "en,hi-latn").split(',')) {
            val d = langData(lang, qwerty, 10_000)
            val r = Rescorer(qwerty, d.lex)
            for ((name, make) in shortSets(d, lang)) {
                val priors = HashMap<String?, SwipeContextPrior?>()
                val feats = make().map { features(it, r, d, it.prev != null || name.contains("real") || name.contains("held"), priors) }
                val buckets = listOf("2", "3", "4", "5-6", "7-9", "10+")
                say("\n### $name (${feats.size}) — top-1 / top-3 by key path length (letters, as in the 0.1.22 analysis)")
                say("| variant | all | " + buckets.joinToString(" | ") + " | fixed / broken vs shipped |")
                var baseRanks: IntArray? = null
                for (v in vs) {
                    val all = Tally(); val by = buckets.associateWith { Tally() }
                    val ranks = IntArray(feats.size)
                    for ((i, f) in feats.withIndex()) {
                        val pool = f.cands.take(v.pool)
                        val sorted = pool.sortedByDescending { v.score(f, it) }
                        val rk = sorted.indexOfFirst { same(it.surface, f.word) }
                        ranks[i] = rk
                        all.add(rk); by[lenBucket("x".repeat(f.pathLen))]!!.add(rk)
                    }
                    val fb = baseRanks?.let { b -> var fx = 0; var br = 0; for (i in b.indices) { if (b[i] != 0 && ranks[i] == 0) fx++; if (b[i] == 0 && ranks[i] != 0) br++ }; "$fx / $br" } ?: "-"
                    if (baseRanks == null) baseRanks = ranks
                    fun cell(t: Tally) = if (t.n == 0) "-" else "%.2f / %.2f".format(100.0 * t.t1 / t.n, 100.0 * t.t3 / t.n)
                    say("| ${v.name} | ${cell(all)} | " + buckets.joinToString(" | ") { cell(by[it]!!) } + " | $fb |")
                }
                say("bucket sizes: " + buckets.joinToString(", ") { b -> "$b: ${feats.count { lenBucket("x".repeat(it.pathLen)) == b }}" })
                if (System.getenv("KAON_SWIPE_LAB_BYRANK") != null) {
                    val v = vs[0]
                    val tab = sortedMapOf<String, Tally>()
                    for (f in feats) {
                        val rk = f.cands.take(v.pool).sortedByDescending { v.score(f, it) }.indexOfFirst { same(it.surface, f.word) }
                        tab.getOrPut(lenBucket("x".repeat(f.pathLen)) + " | " + freqBucket(f.rank)) { Tally() }.add(rk)
                    }
                    for ((k, t) in tab) say("  ${v.name} $k: $t")
                }
            }
        }
    }


    // ---------------------------------------------------------------- long words (after 0.1.27)

    /** The final score of 0.1.27: "Better short words" (shape weight 2 below 5 key units), context cap 1.0. */
    private fun now27(f: CaseF, c: CF) = base(f, c, if (f.stroke < 5.0) 2.0 else 3.0)

    /** A variant of the decoder's final score [dec]: it picks the pool of 12 the rescoring sees and replaces the decoder's score in it. */
    class LV(val name: String, val dec: (CaseF, CF) -> Double)

    private fun ctcPart(c: CF, gamma: Double) = c.ctc / Math.pow(c.len.coerceAtLeast(1).toDouble(), gamma)
    private fun rest(c: CF) = 0.25 * c.len + 4.0 * c.lnf

    private fun longVariants(): List<LV> {
        val out = ArrayList<LV>()
        out += LV("0.1.27") { _, c -> c.dec }
        fun ref(f: CaseF) = f.cands.firstOrNull()?.len?.coerceAtLeast(1)?.toDouble() ?: 1.0
        for (g in (System.getenv("KAON_SWIPE_LAB_LONG") ?: "").split(',')) when (g.trim()) {
            "gamma" -> for (gm in listOf(0.6, 0.7, 0.8)) out += LV("gamma $gm") { _, c -> ctcPart(c, gm) + rest(c) }
            // gamma for the whole stroke once the stroke is long enough (key units)
            "gstroke" -> for (lim in listOf(6.0, 8.0, 10.0, 12.0)) for (gm in listOf(0.7, 0.8)) out += LV("gamma $gm stroke>=$lim") { f, c -> if (f.stroke >= lim) ctcPart(c, gm) + rest(c) else c.dec }
            // the exponent by the candidate's own key visits: 0.9 up to k visits, gm beyond (a per-candidate normalisation)
            "gcand" -> for (k in listOf(4, 5, 6, 7)) for (gm in listOf(0.7, 0.8)) out += LV("gamma $gm cand>$k") { _, c -> if (c.len > k) ctcPart(c, gm) * Math.pow(k.toDouble(), gm - 0.9) + rest(c) else c.dec }
            // the two effects of a lower gamma apart: (a) shorter candidates gain against longer ones, the CTC weight kept at
            // the stroke's length; (b) the CTC weighs more against frequency and shape on long strokes, no cross-length change
            "split" -> for (gm in listOf(0.7, 0.8)) {
                out += LV("gamma $gm cross-length only") { f, c -> ctcPart(c, gm) * Math.pow(ref(f), gm - 0.9) + rest(c) }
                out += LV("gamma $gm weight only") { f, c -> ctcPart(c, 0.9) * Math.pow(ref(f), 0.9 - gm) + rest(c) }
            }
            // the weight effect apart: F = (top candidate's visits)^e scales the CTC term only, the CTC and the frequency (so
            // shape, length bonus and context lose), or the CTC and the shape (so frequency, length bonus and context lose)
            "wparts" -> for (e in listOf(0.1, 0.2)) {
                fun fac(f: CaseF) = Math.pow(ref(f), e)
                fun sw(f: CaseF) = if (f.stroke < 5.0) 2.0 else 3.0
                out += LV("w$e ctc") { f, c -> ctcPart(c, 0.9) * fac(f) + rest(c) }
                out += LV("w$e ctc+freq") { f, c -> (ctcPart(c, 0.9) + 4.0 * c.lnf) * fac(f) + 0.25 * c.len }
                out += LV("w$e ctc+shape") { f, c -> ctcPart(c, 0.9) * fac(f) + rest(c) - (fac(f) - 1.0) * sw(f) * c.shape }
                out += LV("w$e ctc+shape+freq") { f, c -> (ctcPart(c, 0.9) + 4.0 * c.lnf) * fac(f) + 0.25 * c.len - (fac(f) - 1.0) * sw(f) * c.shape }
            }
            // the weight effect by the stroke's length in key units instead of a candidate's visits
            "wstroke" -> for (e in listOf(0.1, 0.2)) for (lo in listOf(0.0, 6.0, 10.0)) out += LV("w$e ctc by stroke from $lo") { f, c -> ctcPart(c, 0.9) * Math.pow(maxOf(1.0, f.stroke / maxOf(1.0, lo)), e) + rest(c) }
            "ctcw" -> for (lim in listOf(0.0, 6.0, 8.0, 10.0)) for (k in listOf(1.15, 1.3, 1.5)) out += LV("ctc x$k stroke>=$lim") { f, c -> if (f.stroke >= lim) k * ctcPart(c, 0.9) + rest(c) else c.dec }
            "lam" -> for (lim in listOf(0.0, 8.0)) for (l in listOf(3.0, 3.5)) out += LV("lambda $l stroke>=$lim") { f, c -> if (f.stroke >= lim) ctcPart(c, 0.9) + 0.25 * c.len + l * c.lnf else c.dec }
            "mild" -> {
                for (e in listOf(0.1, 0.15, 0.2)) for (lo in listOf(6.0, 8.0)) out += LV("w$e ctc by stroke from $lo") { f, c -> ctcPart(c, 0.9) * Math.pow(maxOf(1.0, f.stroke / lo), e) + rest(c) }
                for (lim in listOf(8.0, 10.0, 12.0)) for (k in listOf(1.1, 1.15, 1.2)) out += LV("ctc x$k stroke>=$lim") { f, c -> if (f.stroke >= lim) k * ctcPart(c, 0.9) + rest(c) else c.dec }
            }
            // the weight by the key visits of the decoder's best candidate (its word length as the encoder reads it), with or
            // without the stroke's length
            "visits" -> for (v in listOf(5, 6, 7, 8)) for (k in listOf(1.15, 1.2, 1.3)) {
                out += LV("ctc x$k visits>=$v") { f, c -> if (ref(f) >= v) k * ctcPart(c, 0.9) + rest(c) else c.dec }
                out += LV("ctc x$k visits>=$v stroke>=10") { f, c -> if (ref(f) >= v && f.stroke >= 10.0) k * ctcPart(c, 0.9) + rest(c) else c.dec }
            }
            "visits2" -> for ((v, ks) in listOf(6 to listOf(1.25), 7 to listOf(1.4, 1.5, 1.7, 2.0), 8 to listOf(1.5, 1.7, 2.0))) for (k in ks) {
                out += LV("ctc x$k visits>=$v") { f, c -> if (ref(f) >= v) k * ctcPart(c, 0.9) + rest(c) else c.dec }
            }
            "pick2" -> {
                out += LV("ctc x1.15 stroke>=10.0") { f, c -> if (f.stroke >= 10.0) 1.15 * ctcPart(c, 0.9) + rest(c) else c.dec }
                out += LV("ctc x1.5 visits>=7") { f, c -> if (ref(f) >= 7) 1.5 * ctcPart(c, 0.9) + rest(c) else c.dec }
            }
            "pick" -> {
                out += LV("w0.2 ctc") { f, c -> ctcPart(c, 0.9) * Math.pow(ref(f), 0.2) + rest(c) }
                out += LV("w0.15 ctc by stroke from 6.0") { f, c -> ctcPart(c, 0.9) * Math.pow(maxOf(1.0, f.stroke / 6.0), 0.15) + rest(c) }
                out += LV("ctc x1.15 stroke>=10.0") { f, c -> if (f.stroke >= 10.0) 1.15 * ctcPart(c, 0.9) + rest(c) else c.dec }
            }
            "beta" -> for (b in listOf(0.0, 0.1, 0.4, 0.6)) out += LV("beta $b") { _, c -> ctcPart(c, 0.9) + b * c.len + 4.0 * c.lnf }
            "", "base" -> {}
            else -> error("unknown long variant group $g")
        }
        return out
    }

    /** Variants of the length terms on people's and synthetic strokes, by length; KAON_SWIPE_LAB_LONG_DIAG lists what one variant breaks. */
    private fun longExp() {
        val vs = longVariants()
        val diag = System.getenv("KAON_SWIPE_LAB_LONG_DIAG")
        for (lang in (System.getenv("KAON_SWIPE_LAB_LANGS") ?: "en,hi-latn").split(',')) {
            val d = langData(lang, qwerty, 10_000)
            val r = Rescorer(qwerty, d.lex)
            for ((name, make) in shortSets(d, lang)) {
                val priors = HashMap<String?, SwipeContextPrior?>()
                val feats = make().map { features(it, r, d, it.prev != null || name.contains("real") || name.contains("held"), priors) }
                val buckets = listOf("2", "3", "4", "5-6", "7-9", "10+")
                say("\n### $name (${feats.size}) — top-1 / top-3 by key path length, with the context where the set has it")
                say("| variant | all | " + buckets.joinToString(" | ") + " | fixed / broken vs 0.1.27 | usage-weighted top-1 |")
                var baseRanks: IntArray? = null
                val tops = HashMap<String, Array<String?>>()
                for (v in vs) {
                    val all = Tally(); val by = buckets.associateWith { Tally() }
                    var uw = 0.0; var uw1 = 0.0
                    val ranks = IntArray(feats.size)
                    val top = arrayOfNulls<String>(feats.size)
                    for ((i, f) in feats.withIndex()) {
                        val pool = f.cands.sortedByDescending { v.dec(f, it) }.take(12)
                        val sorted = pool.sortedByDescending { now27(f, it) - it.dec + v.dec(f, it) }
                        val rk = sorted.indexOfFirst { same(it.surface, f.word) }
                        ranks[i] = rk; top[i] = sorted.firstOrNull()?.surface
                        all.add(rk); by[lenBucket("x".repeat(f.pathLen))]!!.add(rk)
                        val wt = Math.pow(10.0, f.freq / 32.0)
                        uw += wt; if (rk == 0) uw1 += wt
                    }
                    tops[v.name] = top
                    val fb = baseRanks?.let { b -> var fx = 0; var br = 0; for (i in b.indices) { if (b[i] != 0 && ranks[i] == 0) fx++; if (b[i] == 0 && ranks[i] != 0) br++ }; "$fx / $br" } ?: "-"
                    if (baseRanks == null) baseRanks = ranks
                    fun cell(t: Tally) = if (t.n == 0) "-" else "%.2f / %.2f".format(100.0 * t.t1 / t.n, 100.0 * t.t3 / t.n)
                    val usage = if (name.contains("real") || uw == 0.0) "-" else "%.2f".format(100.0 * uw1 / uw)
                    say("| ${v.name} | ${cell(all)} | " + buckets.joinToString(" | ") { cell(by[it]!!) } + " | $fb | $usage |")
                    if (diag != null && v.name == diag) {
                        val b = baseRanks!!
                        val base = tops[vs[0].name]!!
                        val kinds = sortedMapOf<String, IntArray>()
                        val examples = ArrayList<String>()
                        for ((i, f) in feats.withIndex()) {
                            val fixed = b[i] != 0 && ranks[i] == 0
                            val broken = b[i] == 0 && ranks[i] != 0
                            if (!fixed && !broken) continue
                            val other = if (broken) top[i] else base[i]
                            val ol = other?.let { o -> f.cands.firstOrNull { same(it.surface, o) }?.len } ?: -1
                            val dl = if (ol < 0) "?" else (ol - f.visits).coerceIn(-3, 3).toString()
                            val k = "winner visits - word visits $dl"
                            kinds.getOrPut(k) { IntArray(2) }[if (fixed) 0 else 1]++
                            if (examples.size < 60 && (broken || examples.size < 30)) examples += (if (fixed) "fixed " else "broken ") + "${f.word} (${f.visits} visits, stroke %.1f) vs $other".format(f.stroke)
                        }
                        for ((k, n) in kinds) say("  $k: fixed ${n[0]}, broken ${n[1]}")
                        for (e in examples) say("  $e")
                    }
                }
            }
        }
    }

    /** The long-word variants on synthetic strokes of every layout: common words (std) and held-out sentences (std, sloppy, with context). */
    private fun longLangs() {
        val vs = longVariants()
        val only = System.getenv("KAON_SWIPE_LAB_LAYOUTS")?.split(',')
        val n = System.getenv("KAON_SWIPE_LAB_TOP")?.toIntOrNull() ?: 1000
        val layouts = layoutDir.listFiles()!!.map { it.name.removeSuffix(".layout") }.sorted()
        say("\n### every layout: top-1 of 0.1.27, then each variant's change (top$n std | held-out std | held-out sloppy)")
        say("| layout | n | " + vs.joinToString(" | ") { it.name } + " |")
        for (name in layouts) {
            if (only != null && name !in only) continue
            val lang = name.substringBefore('_').let { if (name.startsWith("hi_latn")) "hi-latn" else it }
            if (name == "en_dvorak" || !File(dictDir, "$lang.kdic").isFile) continue
            val layout = layoutOf(name) ?: continue
            val d = langData(lang, layout, n)
            val r = Rescorer(layout, d.lex)
            val priors = HashMap<String?, SwipeContextPrior?>()
            val words = heldOut(lang).take(n).map { Triple(it.second, it.first, 0) }
            val groups = listOf(
                synthetic(d.top, d.rank, d.freq, layout, d.lex, 99L + lang.hashCode(), 0.18, 0.0).map { features(it, r, d, false, priors, false) },
                synthetic(words, d.rank, d.freq, layout, d.lex, 555L + lang.hashCode(), 0.18, 0.0).map { features(it, r, d, true, priors, false) },
                synthetic(words, d.rank, d.freq, layout, d.lex, 556L + lang.hashCode(), 0.30, 0.35).map { features(it, r, d, true, priors, false) },
            )
            val cells = vs.map { ArrayList<String>() }
            for (feats in groups) {
                var base = 0.0
                for ((k, v) in vs.withIndex()) {
                    var t1 = 0
                    for (f in feats) {
                        val pool = f.cands.sortedByDescending { v.dec(f, it) }.take(12)
                        if (pool.maxByOrNull { now27(f, it) - it.dec + v.dec(f, it) }?.let { same(it.surface, f.word) } == true) t1++
                    }
                    val pct = if (feats.isEmpty()) Double.NaN else 100.0 * t1 / feats.size
                    if (k == 0) base = pct
                    cells[k] += if (feats.isEmpty()) "-" else if (k == 0) "%.1f".format(pct) else "%+.1f".format(pct - base)
                }
            }
            say("| $name | ${groups[0].size}/${groups[1].size} | " + cells.joinToString(" | ") { it.joinToString(" / ") } + " |")
        }
    }

    private fun sd(x: List<Double>): Double { val m = x.average(); return sqrt(x.sumOf { (it - m) * (it - m) } / x.size.coerceAtLeast(1)) }
    @Suppress("unused") private fun sq(x: Double) = sqrt(x)
    @Suppress("unused") private val root = Locale.ROOT
}

