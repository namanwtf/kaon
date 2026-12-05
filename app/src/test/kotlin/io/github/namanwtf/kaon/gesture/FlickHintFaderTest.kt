package io.github.namanwtf.kaon.gesture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlickHintFaderTest {
    private fun fader(vararg words: String?): FlickHintFader = FlickHintFader().also {
        it.reset(words.size)
        words.forEachIndexed { i, w -> it.setWanted(i, w) }
    }

    private fun FlickHintFader.run(ms: Int, n: Int, visible: Boolean = true, dt: Float = 8f) {
        var t = 0f
        while (t < ms) {
            step(dt, n, visible)
            t += dt
        }
    }

    @Test
    fun aWordFadesInOverTheInDuration() {
        val f = fader("good", null)
        f.step(8f, 2, true)
        assertEquals("good", f.shown[0], "the word takes its slot first")
        assertEquals(0f, f.level[0])
        f.step(90f, 2, true)
        assertEquals(0.5f, f.level[0], 1e-4f)
        assertTrue(f.step(8f, 2, true), "still changing")
        f.run(300, 2)
        assertEquals(1f, f.level[0])
        assertFalse(f.step(8f, 2, true), "settled: no more frames needed")
        assertNull(f.shown[1])
        assertEquals(0f, f.level[1])
    }

    @Test
    fun aChangedWordFadesOutBeforeTheNewOneFadesIn() {
        val f = fader("good")
        f.run(400, 1)
        f.setWanted(0, "great")
        f.step(45f, 1, true)
        assertEquals("good", f.shown[0], "the old word stays while it fades")
        assertEquals(0.5f, f.level[0], 1e-4f)
        f.step(45f, 1, true)
        assertEquals("good", f.shown[0])
        assertEquals(0f, f.level[0], 1e-4f)
        f.step(8f, 1, true)
        assertEquals("great", f.shown[0], "swapped only when invisible")
        assertTrue(f.swappedAt(0))
        assertEquals(0f, f.level[0])
        f.run(400, 1)
        assertEquals("great", f.shown[0])
        assertEquals(1f, f.level[0])
    }

    @Test
    fun hidingFadesEverythingAwayButKeepsTheWantedWords() {
        val f = fader("good", "the")
        f.run(400, 2)
        f.run(400, 2, visible = false)
        assertNull(f.shown[0])
        assertEquals(0f, f.level[1])
        assertEquals("good", f.wanted[0])
        f.run(400, 2)
        assertEquals("good", f.shown[0])
        assertEquals(1f, f.level[0])
    }

    @Test
    fun withdrawnWordsFadeAway() {
        val f = fader("good")
        f.run(400, 1)
        f.clearWanted(1)
        f.run(400, 1)
        assertNull(f.shown[0])
        assertEquals(0f, f.level[0])
    }

    @Test
    fun onlyTheSlotsThatChangedAreReported() {
        val f = fader("good", "the", null)
        f.run(400, 3)
        f.setWanted(1, "this")
        f.step(8f, 3, true)
        assertEquals(1, f.changedCount)
        assertEquals(1, f.changedAt(0))
    }

    @Test
    fun resetEmptiesEverySlot() {
        val f = fader("good")
        f.run(400, 1)
        f.reset(1)
        assertNull(f.shown[0])
        assertNull(f.wanted[0])
        assertEquals(0f, f.level[0])
    }

    @Test
    fun bigStepsNeverOvershoot() {
        val f = fader("good")
        f.step(8f, 1, true)
        f.step(10_000f, 1, true)
        assertEquals(1f, f.level[0])
        f.setWanted(0, null)
        f.step(10_000f, 1, true)
        assertEquals(0f, f.level[0])
    }
}
