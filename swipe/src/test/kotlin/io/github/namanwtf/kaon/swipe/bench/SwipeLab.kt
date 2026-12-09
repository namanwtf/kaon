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

/** Development lab, run by hand with KAON_SWIPE_LAB set; not part of the bench. */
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

        fun cost(c: Case, surface: String, s: Shape, stroke: Pair<DoubleArray, DoubleArray>): Double {
            val (wx0, wy0) = wordPoly(surface) ?: return -1.0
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

    private fun sd(x: List<Double>): Double { val m = x.average(); return sqrt(x.sumOf { (it - m) * (it - m) } / x.size.coerceAtLeast(1)) }
    @Suppress("unused") private fun sq(x: Double) = sqrt(x)
    @Suppress("unused") private val root = Locale.ROOT
}

