package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteSlideTest {
    private val slop = 14f
    private val step = 54f
    private val first = DeleteSlide.firstPx(step)

    /** Units along a slide through [travels], each from the count before it. */
    private fun follow(travels: List<Float>, s: Float = step, sl: Float = slop): List<Int> {
        var units = 0
        return travels.map { t -> DeleteSlide.unitsFor(t, sl, DeleteSlide.firstPx(s), s, units).also { units = it } }
    }

    /**
     * Changed deliberately after 0.1.7 (it was "nothingUntilOneFullStepBeyondTheSlopThenOneUnitPerStep", with the first unit a
     * whole step past the slop): the first unit now comes 0.6 of a step past the slop, then one more per step.
     */
    @Test
    fun nothingUntilAFirstPartStepBeyondTheSlopThenOneUnitPerStep() {
        assertEquals(0.6f * step, first)
        assertEquals(0, DeleteSlide.unitsFor(0f, slop, first, step, 0))
        assertEquals(0, DeleteSlide.unitsFor(13f, slop, first, step, 0))
        assertEquals(0, DeleteSlide.unitsFor(-200f, slop, first, step, 0), "rightward travel selects nothing")
        // past the slop the slide has begun, but a tap that drifts selects nothing: the first word needs 0.6 of a step more
        assertEquals(0, DeleteSlide.unitsFor(slop + 0.5f * step, slop, first, step, 0))
        // the hysteresis: a boundary counts once passed by 15 % of a step
        assertEquals(0, DeleteSlide.unitsFor(slop + 0.7f * step, slop, first, step, 0))
        assertEquals(1, DeleteSlide.unitsFor(slop + 0.8f * step, slop, first, step, 0))
        assertEquals(1, DeleteSlide.unitsFor(slop + 1.7f * step, slop, first, step, 1))
        assertEquals(2, DeleteSlide.unitsFor(slop + 1.8f * step, slop, first, step, 1))
        assertEquals(4, DeleteSlide.unitsFor(slop + 3.8f * step, slop, first, step, 1), "a fast finger may skip a count")
    }

    @Test
    fun aFingerRestingOnABoundaryDoesNotFlicker() {
        val b = slop + first + 2f * step // the boundary between 2 and 3
        val wobble = listOf(b + 0.2f * step, b - 0.05f * step, b + 0.05f * step, b - 0.1f * step, b + 0.1f * step)
        assertEquals(listOf(3, 3, 3, 3, 3), follow(listOf(b - step, b - 0.5f * step) + wobble).drop(2))
        assertEquals(2, DeleteSlide.unitsFor(b - 0.2f * step, slop, first, step, 3), "clearly back: one word less")
        // the first boundary too: a finger resting where the first word comes does not make it come and go
        val b1 = slop + first
        assertEquals(listOf(1, 1, 1, 1), follow(listOf(b1 + 0.2f * step, b1 - 0.1f * step, b1 + 0.1f * step, b1 - 0.12f * step)))
    }

    @Test
    fun backToTheStartIsNothingAndTheCountIsCapped() {
        assertEquals(listOf(1, 3, 1, 0), follow(listOf(slop + 1.0f * step, slop + 2.9f * step, slop + 1.0f * step, 0f)))
        assertEquals(DeleteSlide.MAX_UNITS, DeleteSlide.unitsFor(1_000_000f, slop, first, step, 0))
    }

    @Test
    fun theCountFollowsThePositionOnlyNeverTheSpeed() {
        // a slow slide (1 dp a sample) and a fast one (a third of a step or 2.3 steps a sample) to the same places agree
        // wherever the fast one has a sample: a sample never adds more than the distance it covered says
        val end = slop + first + 4.4f * step
        val slow = (0..end.toInt()).map { it.toFloat() }
        val slowAt = slow.zip(follow(slow)).toMap()
        for (jump in listOf(step / 3f, 2.3f * step)) {
            val fast = generateSequence(0f) { it + jump }.takeWhile { it <= end }.toList() + end
            val counts = follow(fast)
            for ((t, c) in fast.zip(counts)) {
                val plain = DeleteSlide.unitsFor(t, slop, first, step, 0) // straight from nothing: the most the position allows
                assertTrue(c <= plain, "travel $t (jump $jump): $c words, the position gives $plain")
            }
            assertEquals(follow(slow).last(), counts.last(), "jump $jump: the same words at the end")
            assertEquals(slowAt[end.toInt().toFloat()], DeleteSlide.unitsFor(end.toInt().toFloat(), slop, first, step, 0))
        }
    }

    /** The table the slide gives on the owner's foldable, in dp (density 1): slop 15.6 dp (0.3 of a 52 dp row). */
    private fun wordsAt(keys: Float, keyWidth: Float, sensitivity: GestureSensitivity, byCharacter: Boolean = false): Int {
        val s = DeleteSlide.stepPx(keyWidth, 1f, sensitivity, byCharacter)
        return follow((1..100).map { keys * keyWidth * it / 100f }, s, 15.6f).last()
    }

    @Test
    fun wordsPerSlideOnTheOuterAndTheUnfoldedScreen() {
        val keys = listOf(0.5f, 1.25f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 5f)
        // outer screen: keys 35.6 dp wide; unfolded (the comfortable width): 54.5 dp; the same table, as a key width per word
        val normal = listOf(0, 1, 1, 1, 2, 2, 3, 3, 4)
        for (w in listOf(35.6f, 54.5f)) {
            assertEquals(normal, keys.map { wordsAt(it, w, GestureSensitivity.NORMAL) }, "Normal, keys $w dp")
        }
        // Light is a little shorter, Firm longer
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 4, 4, 5), keys.map { wordsAt(it, 35.6f, GestureSensitivity.LIGHT) }, "Light, outer")
        assertEquals(listOf(0, 0, 1, 1, 1, 2, 2, 3, 3), keys.map { wordsAt(it, 35.6f, GestureSensitivity.FIRM) }, "Firm, outer")
        assertEquals(listOf(0, 1, 1, 2, 3, 3, 4, 4, 6), keys.map { wordsAt(it, 54.5f, GestureSensitivity.LIGHT) }, "Light, unfolded")
        assertEquals(listOf(0, 1, 1, 1, 2, 2, 2, 3, 4), keys.map { wordsAt(it, 54.5f, GestureSensitivity.FIRM) }, "Firm, unfolded")
    }

    @Test
    fun aStepIsAKeyWidthWithAFloorAndFollowsTheSensitivity() {
        assertEquals(35.6f * 3f, DeleteSlide.stepPx(35.6f * 3f, 3f, GestureSensitivity.NORMAL, byCharacter = false), 0.01f)
        assertEquals(54.5f * 3f, DeleteSlide.stepPx(54.5f * 3f, 3f, GestureSensitivity.NORMAL, byCharacter = false), 0.01f)
        // narrow keys (a small phone, one-handed mode): never less than 30 dp
        assertEquals(90f, DeleteSlide.stepPx(24f * 3f, 3f, GestureSensitivity.NORMAL, byCharacter = false), 0.01f)
        assertEquals(35.6f / 1.25f, DeleteSlide.stepPx(35.6f, 1f, GestureSensitivity.LIGHT, byCharacter = false), 0.01f)
        assertEquals(35.6f / 0.8f, DeleteSlide.stepPx(35.6f, 1f, GestureSensitivity.FIRM, byCharacter = false), 0.01f)
        // characters (a password field): half a key width, at least 16 dp
        assertEquals(27.25f, DeleteSlide.stepPx(54.5f, 1f, GestureSensitivity.NORMAL, byCharacter = true), 0.01f)
        assertEquals(17.8f, DeleteSlide.stepPx(35.6f, 1f, GestureSensitivity.NORMAL, byCharacter = true), 0.01f)
        assertEquals(16f, DeleteSlide.stepPx(24f, 1f, GestureSensitivity.NORMAL, byCharacter = true), 0.01f)
        assertEquals(0.6f * 40f, DeleteSlide.firstPx(40f), 0.001f)
    }

    @Test
    fun wordBoundariesAreThoseOfDeleteWord() {
        val out = IntArray(DeleteSlide.MAX_UNITS + 1)
        val text = "Hi, my friend!! 😀 "
        val n = DeleteSlide.boundaries(text, byCharacter = false, out = out)
        var end = text.length
        for (k in 1..n) {
            end -= DeleteWordLogic.charsToDelete(text.substring(0, end))
            assertEquals(text.length - end, out[k], "unit $k")
        }
        assertEquals(0, end, "the units cover the whole text")
        assertEquals(0, out[0])
    }

    @Test
    fun byCharacterAGraphemeIsOneUnit() {
        val out = IntArray(DeleteSlide.MAX_UNITS + 1)
        val text = "ab👍🏽c"
        assertEquals(4, DeleteSlide.boundaries(text, byCharacter = true, out = out))
        assertEquals(listOf(0, 1, 5, 6, 7), out.take(5))
    }

    @Test
    fun theUnitsStopAtTheSizeOfTheArrayAndAtTheStartOfTheText() {
        val small = IntArray(3)
        assertEquals(2, DeleteSlide.boundaries("one two three four", byCharacter = false, out = small))
        assertEquals(0, DeleteSlide.boundaries("", byCharacter = false, out = IntArray(5)))
        assertEquals(-1, DeleteSlide.boundaries("x", byCharacter = true, out = IntArray(0)))
    }
}
