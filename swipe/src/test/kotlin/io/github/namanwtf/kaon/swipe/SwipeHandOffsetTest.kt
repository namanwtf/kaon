/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Learn where you swipe" ([SwipeHandOffset]): the offset of a stroke from a word's keys, and the stroke moved back. */
class SwipeHandOffsetTest {

    private val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()

    /** Ten keys a row, in a box at (40, 300) of 1000 x 300 px: keys 100 px wide, rows 99 px apart. */
    private val layout = SwipeLayout(
        letters,
        FloatArray(26) { (it % 10) * 0.1f + 0.05f },
        FloatArray(26) { (it / 10) * 0.33f + 0.17f },
        originX = 40f, originY = 300f, width = 1000f, height = 300f,
    )

    /** A stroke through [word]'s key centres (on each of them for a word of five letters), moved by [dx] key widths and [dy] row pitches, in px. */
    private fun stroke(word: String, dx: Float = 0f, dy: Float = 0f, n: Int = 41): Pair<FloatArray, FloatArray> {
        fun x(ch: Char) = 40f + layout.centersX[layout.indexOf(ch)] * 1000f + dx * 100f
        fun y(ch: Char) = 300f + layout.centersY[layout.indexOf(ch)] * 300f + dy * 99f
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val f = i / (n - 1f) * (word.length - 1)
            val a = minOf(f.toInt(), word.length - 2)
            val r = f - a
            xs[i] = x(word[a]) + r * (x(word[a + 1]) - x(word[a]))
            ys[i] = y(word[a]) + r * (y(word[a + 1]) - y(word[a]))
        }
        return xs to ys
    }

    @Test
    fun aStrokeOnTheKeysHasNoOffset() {
        val (xs, ys) = stroke("hello")
        val o = SwipeHandOffset.measure(xs, ys, xs.size, layout, "hello")!!
        assertEquals(0f, o[0], 1e-3f)
        assertEquals(0f, o[1], 1e-3f)
    }

    @Test
    fun aStrokeOffTheKeysIsMeasuredInKeyUnitsAndMovedBack() {
        for ((dx, dy) in listOf(0.2f to 0.3f, -0.35f to 0.1f, 0f to -0.25f)) {
            val (xs, ys) = stroke("world", dx, dy)
            val o = SwipeHandOffset.measure(xs, ys, xs.size, layout, "world")!!
            assertEquals("$dx", dx, o[0], 0.01f)
            assertEquals("$dy", dy, o[1], 0.01f)
            val keptX = xs.copyOf()
            val keptY = ys.copyOf()
            val (bx, by) = SwipeHandOffset.shifted(xs, ys, xs.size, layout, o[0], o[1])
            assertArrayEquals("the stroke given is not changed", keptX, xs, 0f)
            assertArrayEquals(keptY, ys, 0f)
            val back = SwipeHandOffset.measure(bx, by, bx.size, layout, "world")!!
            assertEquals(0f, back[0], 0.01f)
            assertEquals(0f, back[1], 0.01f)
        }
    }

    @Test
    fun nothingToMoveGivesTheSameArrays() {
        val (xs, ys) = stroke("abc")
        val (a, b) = SwipeHandOffset.shifted(xs, ys, xs.size, layout, 0f, 0f)
        assertSame(xs, a)
        assertSame(ys, b)
    }

    /** A word of one key, a letter the layout lacks, too few points or another word than the one drawn teach nothing. */
    @Test
    fun whatCannotBeMeasuredTeachesNothing() {
        val (xs, ys) = stroke("hello")
        assertNull(SwipeHandOffset.measure(xs, ys, xs.size, layout, "a"))
        assertNull(SwipeHandOffset.measure(xs, ys, xs.size, layout, "aa"))
        assertNull(SwipeHandOffset.measure(xs, ys, xs.size, layout, "helλo"))
        assertNull(SwipeHandOffset.measure(xs, ys, 1, layout, "hello"))
        assertNull(SwipeHandOffset.measure(xs, ys, xs.size + 1, layout, "hello"))
        // drawn a key and a half low: further than a key on average
        val (lx, ly) = stroke("qwe", 0f, 1.5f)
        assertNull(SwipeHandOffset.measure(lx, ly, lx.size, layout, "qwe"))
        val nan = xs.copyOf().also { it[3] = Float.NaN }
        val o = SwipeHandOffset.measure(nan, ys, xs.size, layout, "hello")
        assertTrue("a point that is not a number is left out", o != null && Math.abs(o[0]) < 0.05f)
    }
}
