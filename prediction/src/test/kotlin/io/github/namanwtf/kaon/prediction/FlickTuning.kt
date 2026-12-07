package io.github.namanwtf.kaon.prediction

import kotlin.test.Test

/** Calibration of the contextual flick words on the development part of the play. Runs only with -Pkaon.tune=flick. */
class FlickTuning {
    @Test fun calibrate() {
        if (System.getProperty("kaon.tune") != "flick") return
        val dict = TestDicts.load("en")
        val dev = FlickEvaluation.playDev()
        for (lambda in (System.getProperty("kaon.split") ?: "").split(",").filter { it.isNotEmpty() }.map { it.toFloat() }.ifEmpty { listOf(0.6f) }) {
            val engine = TestDicts.engine("en", config = PredictionConfig(flickPairWeight = lambda, flickMinNext = 0f, flickMinStart = 0f, flickMinTyped = 0f, flickMinTypedMore = 0f))
            // buckets of log10 p, per typed group (0, 1+)
            val count = Array(3) { IntArray(40) }
            val onKey = Array(3) { IntArray(40) }
            val right = Array(3) { IntArray(40) }
            val hits = IntArray(3); val pos = IntArray(3); val starts = IntArray(2)
            for (sentence in dev.sentences) for ((i, original) in sentence.withIndex()) {
                val word = original.lowercase()
                val previous = if (i == 0) null else sentence[i - 1]
                for (k in 0..2) {
                    if (word.length <= k || !word[k].isLetter()) continue
                    val shown = engine.flickWords(original.substring(0, k), previous, previous == null)
                    pos[k]++
                    if (k == 0) starts[if (previous == null) 0 else 1]++
                    val g = if (k > 0) 2 else if (previous == null) 0 else 1
                    for (s in shown) {
                        val t = s.text.lowercase()
                        val b = (-Math.log10(s.score.toDouble()) * 4).toInt().coerceIn(0, 39)
                        count[g][b]++
                        if (t[k] == word[k]) onKey[g][b]++
                        if (t == word) { right[g][b]++; hits[k]++ }
                    }
                }
            }
            println("lambda=$lambda  hit (no threshold): typed0 %.1f%%  typed1 %.1f%%  typed2 %.1f%%".format(100.0 * hits[0] / pos[0], 100.0 * hits[1] / pos[1], 100.0 * hits[2] / pos[2]))
            for (g in 0..2) {
                println("  ${listOf("typed 0, sentence start", "typed 0, after a word", "typed 1-2")[g]}: p bucket, shown, on the user's next key, right, key precision, cumulative keys/position, cumulative hit")
                var cumKeys = 0; var cumHits = 0
                val positions = if (g == 2) pos[1] + pos[2] else starts[g]
                for (b in 0 until 40) {
                    if (count[g][b] == 0) continue
                    cumKeys += count[g][b]; cumHits += right[g][b]
                    println("   p>=%.5f  %6d  %6d  %6d  %5.1f%%  %5.2f  %5.1f%%".format(Math.pow(10.0, -(b + 1) / 4.0), count[g][b], onKey[g][b], right[g][b],
                        100.0 * right[g][b] / maxOf(1, onKey[g][b]), cumKeys.toDouble() / positions, 100.0 * cumHits / positions))
                }
            }
        }
    }
}
