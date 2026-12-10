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
 *   code with "Better long words" off must give the same candidates, frequencies and scores, to the last bit.
 * - `matching_v0.1.28.txt` was recorded by the code of Kaon 0.1.28 (tag v0.1.28) with "Better long words" on, the default.
 *
 * A failure means the matching changed. If the change is meant, record the defaults file again (see
 * [SwipeMatchingGoldenWriter]) and say so in the commit; the 0.1.27 file holds a release's output and is never re-recorded
 * from newer code.
 */
class SwipeMatchingGoldenTest {

    private fun golden(file: String): List<String> =
        checkNotNull(SwipeMatchingGoldenTest::class.java.getResourceAsStream("/swipe/golden/$file")) { "missing golden file $file" }
            .bufferedReader().useLines { lines -> lines.filter { it.isNotEmpty() && !it.startsWith("#") }.toList() }

    private fun check(file: String, configs: List<SwipeMatchingGolden.Config>) {
        val want = golden(file)
        val got = SwipeMatchingGolden.record(configs)
        assertEquals("$file: lines", want.size, got.size)
        val diffs = ArrayList<String>()
        var wordsDiffer = 0
        var maxDiff = 0.0
        for (i in want.indices) {
            if (sameLine(want[i], got[i])) continue
            diffs += "want ${want[i]}\n got  ${got[i]}"
            val a = want[i].split('\t')
            val b = got[i].split('\t')
            if (a.size != b.size || (2 until a.size).any { a[it].substringBeforeLast(' ') != b[it].substringBeforeLast(' ') }) wordsDiffer++
            else for (k in 2 until a.size) maxDiff = maxOf(maxDiff, Math.abs(a[k].substringAfterLast(' ').toDouble() - b[k].substringAfterLast(' ').toDouble()))
        }
        if (diffs.isNotEmpty()) {
            fail(
                "$file: ${diffs.size} of ${want.size} lines differ, $wordsDiffer of them in their candidates, the others by at most " +
                    "$maxDiff in a score\n" + diffs.take(12).joinToString("\n"),
            )
        }
    }

    /** Same configuration, case and candidates; scores compared as doubles, bit for bit (the text is only their spelling). */
    private fun sameLine(a: String, b: String): Boolean {
        val x = a.split('\t')
        val y = b.split('\t')
        if (x.size != y.size || x[0] != y[0] || x[1] != y[1]) return false
        for (k in 2 until x.size) {
            val p = x[k].split(' ')
            val q = y[k].split(' ')
            if (p.size != 3 || q.size != 3 || p[0] != q[0] || p[1] != q[1]) return false
            if (p[2].toDouble().toRawBits() != q[2].toDouble().toRawBits()) return false
        }
        return true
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
