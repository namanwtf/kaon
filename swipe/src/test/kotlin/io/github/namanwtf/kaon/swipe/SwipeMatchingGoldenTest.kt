/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The swipe matching against recorded output of the released code ([SwipeMatchingGolden]), so that "switch off is exactly
 * the previous release" is checked against that release and not against today's code with a flag off: a change to code
 * every matching shares (the beam, the final scores, the shape rescoring, the prior, the engine) shows here even when it
 * changes the old and the new matching alike.
 *
 * - `matching_v0.1.27.txt` was recorded by the code of Kaon 0.1.27 (tag v0.1.27): the matching of 0.1.22, the sharper one
 *   with "Better short words" off and on, the model-free fallback, each without and with a sentence-context prior. Today's
 *   code with "Better long words" off must give the same candidates, frequencies and scores (bit for bit for the
 *   model-free fallback; within [NEURAL_TOLERANCE] where the encoder is used, see [compare]).
 * - `matching_v0.1.28.txt` was recorded by the code of Kaon 0.1.28 (tag v0.1.28) with "Better long words" on, the default.
 *
 * A failure means the matching changed. If the change is meant, record the defaults file again (see
 * [SwipeMatchingGoldenWriter]) and say so in the commit; the 0.1.27 file holds a release's output and is never re-recorded
 * from newer code.
 */
class SwipeMatchingGoldenTest {

    companion object {
        /**
         * Natural-log points a score that goes through the encoder may differ by between machines. Moving every value the
         * encoder gives by up to 1024 float ulps moved no score of the set by more than 0.00035 and changed no candidate; a
         * real change of the matching moves scores by far more.
         */
        const val NEURAL_TOLERANCE = 1e-3
    }

    private fun golden(file: String): List<String> =
        checkNotNull(SwipeMatchingGoldenTest::class.java.getResourceAsStream("/swipe/golden/$file")) { "missing golden file $file" }
            .bufferedReader().useLines { lines -> lines.filter { it.isNotEmpty() && !it.startsWith("#") }.toList() }

    private fun check(file: String, configs: List<SwipeMatchingGolden.Config>) {
        val want = golden(file)
        val got = SwipeMatchingGolden.record(configs)
        assertEquals("$file: lines", want.size, got.size)
        val diffs = ArrayList<String>()
        var maxNeural = 0.0
        var exact = 0
        for (i in want.indices) {
            val (why, worst) = compare(want[i], got[i])
            maxNeural = maxOf(maxNeural, worst)
            if (want[i] == got[i]) exact++
            if (why != null) diffs += "$why\n want ${want[i]}\n got  ${got[i]}"
        }
        if (diffs.isNotEmpty()) {
            fail(
                "$file: ${diffs.size} of ${want.size} lines differ ($exact identical; largest encoder score difference within " +
                    "the tolerance $maxNeural)\n" + diffs.take(12).joinToString("\n"),
            )
        }
    }

    private class Candidate(val surface: String, val freq: String, val score: Double)

    private fun candidates(line: String): List<Candidate> =
        line.split('\t').drop(2).map { c -> c.split(' ').let { Candidate(it[0], it[1], it[2].toDouble()) } }

    /**
     * Why [got] is not [want] (null if it is), and the largest score difference allowed through.
     *
     * Configuration, case, candidates and frequencies must be the same. The model-free fallback is plain JVM arithmetic, so
     * its scores must be the same doubles, bit for bit (the text is only their spelling). Scores that go through the encoder
     * may differ by [NEURAL_TOLERANCE]: ONNX Runtime picks its kernels by CPU, and CI runners differ (the same golden data
     * matched bit for bit on one runner and not on another). Candidates whose scores lie within the tolerance of each other
     * may come in either order.
     */
    private fun compare(want: String, got: String): Pair<String?, Double> {
        val a = want.split('\t')
        val b = got.split('\t')
        if (a[0] != b[0] || a[1] != b[1]) return "not the same configuration and case" to 0.0
        val neural = a[0].startsWith("neural ")
        val x = candidates(want)
        val y = candidates(got)
        if (x.size != y.size) return "not as many candidates" to 0.0
        if (!neural) {
            for (k in x.indices) {
                if (x[k].surface != y[k].surface || x[k].freq != y[k].freq) return "other candidates" to 0.0
                if (x[k].score.toRawBits() != y[k].score.toRawBits()) return "other scores (the fallback must match exactly)" to 0.0
            }
            return null to 0.0
        }
        val bySurface = y.associateBy { it.surface + " " + it.freq }
        if (bySurface.size != y.size) return "a candidate twice" to 0.0
        var worst = 0.0
        for (c in x) {
            val d = bySurface[c.surface + " " + c.freq] ?: return "other candidates" to 0.0
            val diff = Math.abs(c.score - d.score)
            if (!(diff <= NEURAL_TOLERANCE)) return "a score off by $diff" to 0.0
            worst = maxOf(worst, diff)
        }
        // same candidates with scores within the tolerance: any change of order is between near-equal scores
        return null to worst
    }

    @Test
    fun switchesOffAreTheMatchingOf0127() = check(SwipeMatchingGolden.OFF_FILE, SwipeMatchingGolden.switchesOff)

    @Test
    fun defaultsAreTheMatchingOf0128() = check(SwipeMatchingGolden.DEFAULTS_FILE, SwipeMatchingGolden.defaults)

    /** The set is worth having: long words on changes some lists, the prior changes some, and every case has candidates. */
    @Test
    fun theGoldenSetCoversWhatItClaims() {
        val off = golden(SwipeMatchingGolden.OFF_FILE)
        val on = golden(SwipeMatchingGolden.DEFAULTS_FILE)
        assertEquals(off.size, on.size)
        val cases = SwipeMatchingGolden.cases.size
        assertEquals(SwipeMatchingGolden.switchesOff.size * cases, off.size)
        assertTrue("every case has candidates", off.all { it.split('\t').size > 2 } && on.all { it.split('\t').size > 2 })
        fun candidates(l: String) = l.split('\t').drop(2)
        // "Better long words" changes the encoder's sharper matching only
        var changed = 0
        for (i in off.indices) {
            val key = off[i].substringBefore('\t')
            if (candidates(off[i]) != candidates(on[i])) {
                assertTrue("$key: long words changed ${off[i]}", key.startsWith("neural classic=0"))
                changed++
            }
        }
        assertTrue("long words changed $changed lists", changed > 0)
        // the prior changes some lists (cases come in pairs: without, then with the prior)
        var priorChanged = 0
        for (i in off.indices step 2) if (candidates(off[i]) != candidates(off[i + 1])) priorChanged++
        assertTrue("the prior changed $priorChanged lists", priorChanged > 0)
    }
}
