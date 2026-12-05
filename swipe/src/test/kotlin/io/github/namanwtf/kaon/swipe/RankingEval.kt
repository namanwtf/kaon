/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Regression set and helpers for ranking quality on common words: repeated letters (hello,
 * little, coffee...), words that contain a shorter word as a prefix (the/there/then/these...) and
 * neighbours that differ in one key (help/hello). All strokes are SYNTHETIC: ideal polylines
 * like the emulator test injects, and seeded noisy "human-like" strokes from [SyntheticSwipes]
 * (landing noise, corner cutting or overshoot, speed variation, dwell, jitter, tremor).
 */
object RankingEval {

    /** At least 60 common words, repeated-letter words first. All are in the 50k test lexicon. */
    val doubleLetterWords = listOf(
        "hello", "little", "coffee", "balloon", "tomorrow", "off", "all", "see", "too", "good", "need", "book", "pool",
        "will", "well", "tell", "call", "still", "small", "feel", "keep", "meet", "week", "been", "seen", "green", "tree",
        "school", "door", "moon", "room", "food", "look", "took", "soon", "apple", "happy", "letter", "summer", "pretty",
        "yellow", "follow", "across", "class", "glass", "press", "address", "success", "ball", "wall", "full", "add",
    )

    /** Words that are a prefix of, or one letter from, other common words. */
    val prefixWords = listOf(
        "the", "there", "then", "these", "they", "them", "three", "he", "her", "here", "hear", "car", "care", "card",
        "cart", "to", "top", "tool", "for", "form", "were", "was", "war", "warm", "his", "this", "thus",
        "hell", "help", "held", "hero", "world", "would", "work", "word", "quick", "which",
    )

    val allWords: List<String> = (doubleLetterWords + prefixWords).distinct()

    /** Collapsed key path (consecutive repeats removed): what a finger traces. */
    fun collapse(path: String): String {
        val sb = StringBuilder()
        for (ch in path) if (sb.isEmpty() || sb.last() != ch) sb.append(ch)
        return sb.toString()
    }

    /**
     * Words whose stroke is the same as a more frequent word's (to/too, god/good, of/off): no
     * swipe can tell them apart, only the frequency can, so top-1 is not expected for them.
     */
    fun pathAmbiguous(word: String, lexicon: SwipeLexicon): Boolean {
        val f = lexicon.frequencyOf(word)
        val key = collapse(WordFolding.fold(word, lexicon::columnOf) ?: return false)
        var ambiguous = false
        lexicon.forEachWord { w, wf ->
            if (!ambiguous && w != word && wf > f && collapse(WordFolding.fold(w, lexicon::columnOf) ?: "") == key) ambiguous = true
        }
        return ambiguous
    }

    /** The two layouts the checks run on: the benchmark's 1080 x 480 px area and a 360 px grid with taller rows. */
    val layouts: Map<String, SwipeLayout> by lazy {
        val g = SwipeTestData.goldenLayout
        mapOf(
            "1080x480" to SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f),
            "360 grid" to SwipeEngineTest.gridLayout(),
        )
    }

    class Stroke(val xs: FloatArray, val ys: FloatArray, val ts: LongArray) {
        val size: Int get() = xs.size
    }

    /**
     * What the emulator test injects: a polyline through the key centres (repeated letters once),
     * moving [stepKeyWidths] key widths every [stepMs] ms, no dwell, lifted on the last centre.
     * 0.16 key widths per 8 ms is the e2e test's 6 dp per 8 ms on a 38 dp key.
     */
    fun idealStroke(word: String, layout: SwipeLayout, stepKeyWidths: Double = 0.16, stepMs: Long = 8): Stroke {
        val pts = ArrayList<Pair<Double, Double>>()
        for (ch in word) {
            val c = layout.indexOf(ch)
            require(c >= 0) { "letter $ch not on the layout" }
            val p = (layout.originX + layout.centersX[c] * layout.width).toDouble() to (layout.originY + layout.centersY[c] * layout.height).toDouble()
            if (pts.lastOrNull() != p) pts.add(p)
        }
        val step = stepKeyWidths * layout.keyWidth
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val ts = ArrayList<Long>()
        xs.add(pts[0].first.toFloat()); ys.add(pts[0].second.toFloat()); ts.add(0L)
        var t = 0L
        for (i in 1 until pts.size) {
            val (x0, y0) = pts[i - 1]
            val (x1, y1) = pts[i]
            val steps = maxOf(1, ceil(hypot(x1 - x0, y1 - y0) / step).toInt())
            for (s in 1..steps) {
                t += stepMs
                xs.add((x0 + (x1 - x0) * s / steps).toFloat()); ys.add((y0 + (y1 - y0) * s / steps).toFloat()); ts.add(t)
            }
        }
        t += stepMs
        xs.add(xs.last()); ys.add(ys.last()); ts.add(t)
        return Stroke(xs.toFloatArray(), ys.toFloatArray(), ts.toLongArray())
    }

    /** [perWord] noisy strokes per word, seeded; half corner-cutting, half overshooting. */
    fun noisyStrokes(words: List<String>, layout: SwipeLayout, perWord: Int, seed: Long): List<Pair<String, Stroke>> {
        val cutting = SyntheticSwipes(layout, seed)
        val overshooting = SyntheticSwipes(layout, seed + 1, overshoot = 0.35)
        val out = ArrayList<Pair<String, Stroke>>()
        for (w in words) {
            val path = WordFolding.fold(w) { if (it in 'a'..'z') 0 else -1 } ?: continue
            for (i in 0 until perWord) {
                val gen = if (i % 2 == 0) cutting else overshooting
                val tr = gen.generate(path) ?: continue
                out += w to Stroke(tr.xs, tr.ys, tr.ts)
            }
        }
        return out
    }

    class Score(val n: Int, val top1: Int, val top3: Int) {
        fun p1() = top1.toDouble() / n
        fun p3() = top3.toDouble() / n
        fun fmt(): String = String.format(Locale.ROOT, "%.1f%% / %.1f%% (n=%d)", p1() * 100, p3() * 100, n)
    }

    fun score(
        engine: SwipeEngine, layout: SwipeLayout, lexicon: SwipeLexicon, items: List<Pair<String, Stroke>>,
        filter: (String) -> Boolean = { true },
    ): Score {
        var n = 0
        var t1 = 0
        var t3 = 0
        for ((w, s) in items) {
            if (!filter(w)) continue
            val r = engine.decode(s.xs, s.ys, s.ts, s.size, layout, lexicon, 5)
            n++
            val rank = r.indexOfFirst { it.surface == w }
            if (rank == 0) t1++
            if (rank in 0..2) t3++
        }
        return Score(n, t1, t3)
    }

    /** The app's bundled seed list when the test runs from the repository (`:swipe` working dir), else null. */
    fun appSeedLexicon(): SwipeLexicon? {
        val f = File("../app/src/main/assets/dicts/en_swipe_seed.tsv")
        if (!f.isFile) return null
        val words = f.readLines().filter { !it.startsWith("#") && it.contains('\t') }
            .map { l -> l.split('\t').let { it[0] to it[1].trim().toInt() } }
        return SwipeLexiconBuilder.build(('a'..'z').toList().toCharArray(), words)
    }
}
