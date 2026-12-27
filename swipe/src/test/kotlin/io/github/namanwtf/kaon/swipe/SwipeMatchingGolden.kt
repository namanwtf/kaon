/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

/**
 * Golden data of the swipe matching ([SwipeMatchingGoldenTest]): a fixed set of strokes decoded by every matching the
 * keyboard offers, as text, one line per configuration and stroke.
 *
 * Everything that goes into a decode is fixed here so that only the engine's own code can change the output: the strokes
 * (drawn here, with [java.util.Random], whose sequence the JDK specifies), the layouts, the word lists (frozen test
 * resources, not the shipped dictionaries, which are rebuilt from time to time) and the sentence-context priors. The
 * encoder is the bundled model.
 *
 * Line format, tab separated: configuration, case, then the candidates best first as `surface freq score`.
 */
object SwipeMatchingGolden {

    const val TOP_K = 5

    /** One way the keyboard decodes: the encoder or the model-free fallback, and its switches. */
    data class Config(val neural: Boolean, val classic: Boolean, val shortWords: Boolean, val longWords: Boolean) {
        val key: String
            get() = (if (neural) "neural" else "fallback") +
                " classic=${classic.bit()} short=${shortWords.bit()} long=${longWords.bit()}"

        private fun Boolean.bit() = if (this) 1 else 0
    }

    /**
     * The matchings with every switch newer than Kaon 0.1.27 off: the matching of 0.1.22 ("Sharper swipe matching" off) and
     * the sharper one, "Better short words" off and on, and the fallback. Recorded from the code of 0.1.27.
     */
    val switchesOff: List<Config> = configs(longWords = false)

    /** The same with "Better long words" on (the default since 0.1.28). Recorded from the code of 0.1.28. */
    val defaults: List<Config> = configs(longWords = true)

    private fun configs(longWords: Boolean): List<Config> {
        val out = ArrayList<Config>()
        for (classic in listOf(true, false)) for (short in listOf(false, true)) out += Config(true, classic, short, longWords)
        // the fallback has no short- or long-word variant: its switches stay as the keyboard sets them
        for (classic in listOf(true, false)) out += Config(false, classic, true, longWords)
        return out
    }

    class Stroke(val xs: FloatArray, val ys: FloatArray, val ts: LongArray) {
        val size: Int get() = xs.size
    }

    class Case(val name: String, val stroke: Stroke, val layout: SwipeLayout, val lexicon: SwipeLexicon, val prior: Map<String, Float>?)

    private val alphabet = "abcdefghijklmnopqrstuvwxyz".toCharArray()

    private fun wordList(resource: String): List<Pair<String, Int>> =
        checkNotNull(SwipeMatchingGolden::class.java.getResourceAsStream("/swipe/$resource")) { "missing test resource $resource" }
            .bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { l -> l.split('\t').let { it[0] to it[1].toInt() } }.toList()
            }

    private val english: SwipeLexicon by lazy { SwipeLexiconBuilder.build(alphabet, wordList("en_wordfreq_50k.tsv")) }
    private val hinglish: SwipeLexicon by lazy { SwipeLexiconBuilder.build(alphabet, wordList("golden/hi_latn_words.tsv")) }

    private val qwertyRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    /** QWERTY from key rectangles: [keyW] x [keyH] px keys, rows indented by [indent] key widths, top left at ([x0], [y0]). */
    private fun qwerty(keyW: Float, keyH: Float, indent: FloatArray, x0: Float, y0: Float): SwipeLayout {
        val letters = StringBuilder()
        val l = ArrayList<Float>(); val t = ArrayList<Float>(); val r = ArrayList<Float>(); val b = ArrayList<Float>()
        for ((row, keys) in qwertyRows.withIndex()) for ((i, ch) in keys.withIndex()) {
            letters.append(ch)
            l += x0 + (indent[row] + i) * keyW; r += x0 + (indent[row] + i + 1) * keyW
            t += y0 + row * keyH; b += y0 + (row + 1) * keyH
        }
        return SwipeLayout.fromKeyRects(letters.toString().toCharArray(), l.toFloatArray(), t.toFloatArray(), r.toFloatArray(), b.toFloatArray())
    }

    /** The benchmark's 1080 x 480 px keyboard (keys 108 px wide, 160 px tall). */
    private val wide = qwerty(108f, 160f, floatArrayOf(0f, 0.5f, 1.5f), 0f, 0f)

    /** A 360 px keyboard with taller rows (keys 36 x 62 px). */
    private val narrow = qwerty(36f, 62f, floatArrayOf(0f, 0.5f, 1.5f), 0f, 0f)

    /** A phone in portrait, the keyboard at the bottom of the screen and not at the origin (keys 70 x 150 px). */
    private val phone = qwerty(70f, 150f, floatArrayOf(0f, 0.5f, 1.5f), 10f, 1600f)

    private val englishWords = listOf(
        "is", "to", "the", "hello", "people", "keyboard", "something", "beautiful", "information", "relationship",
    )
    private val hinglishWords = listOf("hai", "nahi", "kaam", "bahut", "saath", "chahiye", "jaankari", "pareshani")

    /** The sentence so far, as the probabilities of the words after the previous word ([SwipeContextPrior]). */
    private val englishContext = mapOf(
        "the" to 0.18f, "to" to 0.12f, "tho" to 0.2f, "is" to 0.06f, "its" to 0.1f, "hell" to 0.3f, "people" to 0.03f,
        "peoples" to 0.05f, "something" to 0.02f, "beautiful" to 0.01f, "information" to 0.01f, "informative" to 0.04f,
    )
    private val hinglishContext = mapOf(
        "hai" to 0.25f, "hain" to 0.2f, "kaam" to 0.05f, "kam" to 0.15f, "nahi" to 0.08f, "nahin" to 0.1f, "bahut" to 0.03f,
        "saath" to 0.02f, "sath" to 0.06f, "chahiye" to 0.04f,
    )

    /** Every stroke, each without and with a sentence-context prior. */
    val cases: List<Case> by lazy {
        val out = ArrayList<Case>()
        fun add(layoutName: String, l: SwipeLayout, lexName: String, lex: SwipeLexicon, context: Map<String, Float>, w: String, variants: List<String>) {
            for (v in variants) {
                val s = when (v) {
                    "clean" -> clean(w, l)
                    "sloppy" -> sloppy(clean(w, l), l)
                    else -> noisy(w, l, seed = "$layoutName/$lexName/$w".hashCode().toLong())
                }
                out += Case("$layoutName/$lexName/$w/$v/none", s, l, lex, null)
                out += Case("$layoutName/$lexName/$w/$v/context", s, l, lex, context)
            }
        }
        for (w in englishWords) add("wide", wide, "en", english, englishContext, w, listOf("clean", "sloppy", "noisy"))
        for (w in englishWords) add("narrow", narrow, "en", english, englishContext, w, listOf("noisy"))
        for (w in englishWords) add("phone", phone, "en", english, englishContext, w, listOf("sloppy"))
        for (w in hinglishWords) add("wide", wide, "hi-latn", hinglish, hinglishContext, w, listOf("clean", "sloppy", "noisy"))
        out
    }

    private fun centre(l: SwipeLayout, ch: Char): Pair<Double, Double> {
        val c = l.indexOf(ch)
        require(c >= 0) { "letter $ch not on the layout" }
        return (l.originX + l.centersX[c] * l.width).toDouble() to (l.originY + l.centersY[c] * l.height).toDouble()
    }

    private fun keyPath(w: String, l: SwipeLayout): List<Pair<Double, Double>> {
        val pts = ArrayList<Pair<Double, Double>>()
        for (ch in w) centre(l, ch).let { if (pts.lastOrNull() != it) pts += it }
        return pts
    }

    /** A polyline through the key centres, 0.16 key widths every 8 ms, lifted on the last centre. */
    private fun clean(w: String, l: SwipeLayout): Stroke = polyline(keyPath(w, l), 0.16 * l.keyWidth) { 8L }

    private fun polyline(pts: List<Pair<Double, Double>>, step: Double, dt: () -> Long): Stroke {
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>(); val ts = ArrayList<Long>()
        xs += pts[0].first.toFloat(); ys += pts[0].second.toFloat(); ts += 0L
        var t = 0L
        for (i in 1 until pts.size) {
            val (x0, y0) = pts[i - 1]
            val (x1, y1) = pts[i]
            val dx = x1 - x0
            val dy = y1 - y0
            val steps = maxOf(1, (sqrt(dx * dx + dy * dy) / step).toInt() + 1)
            for (s in 1..steps) {
                t += dt()
                xs += (x0 + dx * s / steps).toFloat(); ys += (y0 + dy * s / steps).toFloat(); ts += t
            }
        }
        t += dt()
        xs += xs.last(); ys += ys.last(); ts += t
        return Stroke(xs.toFloatArray(), ys.toFloatArray(), ts.toLongArray())
    }

    /** [s] moved by (0.3, -0.2) key widths and its last point pushed 0.35 key widths further on, as people's strokes are. */
    private fun sloppy(s: Stroke, l: SwipeLayout): Stroke {
        val k = l.keyWidth.toDouble()
        val n = s.size
        val xs = FloatArray(n) { (s.xs[it] + 0.3 * k).toFloat() }
        val ys = FloatArray(n) { (s.ys[it] - 0.2 * k).toFloat() }
        val ex = (s.xs[n - 1] - s.xs[maxOf(0, n - 3)]).toDouble()
        val ey = (s.ys[n - 1] - s.ys[maxOf(0, n - 3)]).toDouble()
        val len = sqrt(ex * ex + ey * ey)
        if (len > 1e-6) {
            xs[n - 1] = (xs[n - 1] + ex / len * 0.35 * k).toFloat()
            ys[n - 1] = (ys[n - 1] + ey / len * 0.35 * k).toFloat()
        }
        return Stroke(xs, ys, s.ts)
    }

    /**
     * A seeded wobbly stroke: each key missed by up to 0.35 key widths, inner corners cut by a fifth, steps of 0.1 to 0.25 key
     * widths every 6 to 11 ms, and up to 0.05 key widths of tremor on every point. Uniform noise only, no transcendental
     * functions, so the stroke is the same on every JVM.
     */
    private fun noisy(w: String, l: SwipeLayout, seed: Long): Stroke {
        val rnd = java.util.Random(seed)
        val k = l.keyWidth.toDouble()
        fun u(a: Double) = (rnd.nextDouble() * 2 - 1) * a
        val keys = keyPath(w, l).map { (x, y) -> (x + u(0.35 * k)) to (y + u(0.35 * k)) }
        val pts = keys.mapIndexed { i, p ->
            if (i == 0 || i == keys.size - 1) p
            else (p.first + 0.2 * ((keys[i - 1].first + keys[i + 1].first) / 2 - p.first)) to
                (p.second + 0.2 * ((keys[i - 1].second + keys[i + 1].second) / 2 - p.second))
        }
        val s = polyline(pts, (0.1 + rnd.nextDouble() * 0.15) * k) { 6L + rnd.nextInt(6) }
        val xs = FloatArray(s.size) { (s.xs[it] + u(0.05 * k)).toFloat() }
        val ys = FloatArray(s.size) { (s.ys[it] + u(0.05 * k)).toFloat() }
        return Stroke(xs, ys, s.ts)
    }

    /** The engine of [c], fresh, so that no decode depends on the ones before it. */
    private fun engine(c: Config, model: ByteArray): SwipeEngine {
        val e = if (c.neural) SwipeEngine.withModel(model) else SwipeEngine.geometricOnly()
        check(e.usesNeuralModel == c.neural) { "${c.key}: the encoder could not be created" }
        e.classic = c.classic
        e.shortWords = c.shortWords
        e.longWords = c.longWords
        // "Sharper word choice" (after 0.1.37) is off for these files: both were recorded before it (SwipeWordChoiceTest)
        e.rerank = false
        return e
    }

    /** The golden lines of [configs] over every case, in order. */
    fun record(configs: List<Config>): List<String> {
        val model = checkNotNull(OnnxEmissionModel.bundledModelBytes()) { "bundled model missing" }
        val out = ArrayList<String>()
        for (c in configs) {
            engine(c, model).use { e ->
                // the keyboard's prior follows "Sharper swipe matching"
                val params = if (c.classic) SwipeContextPrior.Params() else SwipeContextPrior.Params.SHARPER
                for (k in cases) {
                    val prior = k.prior?.let { SwipeContextPrior(it, params) }
                    val got = e.decode(k.stroke.xs, k.stroke.ys, k.stroke.ts, k.stroke.size, k.layout, k.lexicon, TOP_K, prior)
                    check(e.lastDecodeError == null) { "${c.key} ${k.name}: ${e.lastDecodeError}" }
                    out += (listOf(c.key, k.name) + got.map { "${it.surface} ${it.freq} ${it.score}" }).joinToString("\t")
                }
                check(e.usesNeuralModel == c.neural) { "${c.key}: the encoder failed: ${e.neuralFailure}" }
            }
        }
        return out
    }

    const val OFF_FILE = "matching_v0.1.27.txt"
    const val DEFAULTS_FILE = "matching_v0.1.28.txt"
}

/**
 * Writes the golden files, only when asked: to regenerate them deliberately, run from the root of a checkout of the release
 * whose output they hold (copy this file there if it is older; on 0.1.27, which has no "Better long words", drop the
 * `e.longWords` line and record the switches-off set only):
 *
 *     KAON_SWIPE_GOLDEN_OUT=$PWD/swipe/src/test/resources/swipe/golden KAON_SWIPE_GOLDEN_SET=off KAON_SWIPE_GOLDEN_FROM=v0.1.27 \
 *         ./gradlew --no-daemon :swipe:test --tests '*SwipeMatchingGoldenWriter*'
 *
 * (`KAON_SWIPE_GOLDEN_SET=defaults` records the defaults set into [SwipeMatchingGolden.DEFAULTS_FILE].) Regenerating from
 * newer code than the release named in the file name defeats the test: do so only when a change of the matching is meant,
 * and say so in the commit.
 */
class SwipeMatchingGoldenWriter {
    @Test
    fun writeWhenAsked() {
        val dir = System.getenv("KAON_SWIPE_GOLDEN_OUT")
        assumeTrue("set KAON_SWIPE_GOLDEN_OUT to write the golden files", !dir.isNullOrEmpty())
        val set = System.getenv("KAON_SWIPE_GOLDEN_SET") ?: "off"
        val from = System.getenv("KAON_SWIPE_GOLDEN_FROM") ?: "unknown code"
        val (configs, file) = when (set) {
            "off" -> SwipeMatchingGolden.switchesOff to SwipeMatchingGolden.OFF_FILE
            "defaults" -> SwipeMatchingGolden.defaults to SwipeMatchingGolden.DEFAULTS_FILE
            else -> error("KAON_SWIPE_GOLDEN_SET is off or defaults, not $set")
        }
        val header = listOf(
            "# Swipe matching golden data ($set): the output of $from, recorded by SwipeMatchingGolden (swipe tests).",
            "# Checked by SwipeMatchingGoldenTest. Columns: configuration, case, then candidates as surface freq score.",
        )
        File(dir!!, file).writeText((header + SwipeMatchingGolden.record(configs)).joinToString("\n", postfix = "\n"))
    }
}
