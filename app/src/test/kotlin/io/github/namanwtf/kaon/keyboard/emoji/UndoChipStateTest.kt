package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UndoChipStateTest {
    private val s = UndoChipState(delayMs = 300, ttlMs = 3000)

    @Test
    fun nothingToUndoShowsNothing() {
        s.update(null, 0)
        assertFalse(s.visible(10))
        assertEquals(-1L, s.nextChangeAt(10))
    }

    @Test
    fun theChipAppearsAfterTheDelayAndGoesAfterTheTtl() {
        val t = Any()
        s.update(t, 1000)
        assertFalse(s.visible(1100))
        assertEquals(1300L, s.nextChangeAt(1100))
        assertTrue(s.visible(1300))
        assertEquals(4300L, s.nextChangeAt(1300))
        assertTrue(s.visible(4299))
        assertFalse(s.visible(4300))
    }

    @Test
    fun aChipThatTimedOutStaysAwayUntilSomethingNewCanBeUndone() {
        val t = Any()
        s.update(t, 0)
        assertFalse(s.visible(5000))
        s.update(t, 5001) // the same offer again: still expired
        assertFalse(s.visible(5400))
        val u = Any()
        s.update(u, 6000)
        assertTrue(s.visible(6400))
    }

    @Test
    fun aNewOfferRestartsTheClock() {
        val a = Any()
        val b = Any()
        s.update(a, 0)
        assertTrue(s.visible(2900))
        s.update(b, 3000)
        assertFalse(s.visible(3100))
        assertTrue(s.visible(3400))
    }

    @Test
    fun theSameOfferDoesNotRestartTheClock() {
        val a = Any()
        s.update(a, 0)
        s.update(a, 2000)
        assertFalse(s.visible(3300))
    }

    @Test
    fun nothingToUndoHidesTheChipAtOnce() {
        val a = Any()
        s.update(a, 0)
        assertTrue(s.visible(500))
        s.update(null, 600)
        assertFalse(s.visible(700))
    }
}
