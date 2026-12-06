package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals

class DeleteSlideTest {
    private val slop = 14f
    private val step = 54f

    /** Units along a slide through [travels], each from the count before it. */
    private fun follow(travels: List<Float>): List<Int> {
        var units = 0
        return travels.map { t -> DeleteSlide.unitsFor(t, slop, step, units).also { units = it } }
    }

    @Test
    fun nothingUntilOneFullStepBeyondTheSlopThenOneUnitPerStep() {
        assertEquals(0, DeleteSlide.unitsFor(0f, slop, step, 0))
        assertEquals(0, DeleteSlide.unitsFor(13f, slop, step, 0))
        assertEquals(0, DeleteSlide.unitsFor(-200f, slop, step, 0), "rightward travel selects nothing")
        // past the slop the slide has begun, but a tap that drifts selects nothing: the first word needs one more full step
        assertEquals(0, DeleteSlide.unitsFor(slop + 0.5f * step, slop, step, 0))
        assertEquals(0, DeleteSlide.unitsFor(slop + 0.9f * step, slop, step, 0))
        // the hysteresis: a boundary counts once passed by 15 % of a step
        assertEquals(0, DeleteSlide.unitsFor(slop + 1.1f * step, slop, step, 0))
        assertEquals(1, DeleteSlide.unitsFor(slop + 1.2f * step, slop, step, 0))
        assertEquals(2, DeleteSlide.unitsFor(slop + 2.2f * step, slop, step, 1))
        assertEquals(4, DeleteSlide.unitsFor(slop + 4.5f * step, slop, step, 1), "a fast finger may skip a count")
    }

    @Test
    fun aFingerRestingOnABoundaryDoesNotFlicker() {
        val b = slop + 3f * step // the boundary between 2 and 3
        val wobble = listOf(b + 0.2f * step, b - 0.05f * step, b + 0.05f * step, b - 0.1f * step, b + 0.1f * step)
        assertEquals(listOf(3, 3, 3, 3, 3), follow(listOf(b - step, b - 0.5f * step) + wobble).drop(2))
        assertEquals(2, DeleteSlide.unitsFor(b - 0.2f * step, slop, step, 3), "clearly back: one word less")
    }

    @Test
    fun backToTheStartIsNothingAndTheCountIsCapped() {
        assertEquals(listOf(1, 3, 1, 0), follow(listOf(slop + 1.3f * step, slop + 3.3f * step, slop + 1.3f * step, 0f)))
        assertEquals(DeleteSlide.MAX_UNITS, DeleteSlide.unitsFor(1_000_000f, slop, step, 0))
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
