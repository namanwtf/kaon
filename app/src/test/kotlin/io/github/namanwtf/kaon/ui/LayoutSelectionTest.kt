package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.ui.state.LayoutSelection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LayoutSelectionTest {
    private val known = listOf("de_qwertz", "en_dvorak", "en_qwerty", "fr_azerty")

    @Test
    fun staleAndDuplicateIdsAreDropped() {
        val s = LayoutSelection.of(known, listOf("en_qwerty", "xx", "en_qwerty", "de_qwertz"))
        assertEquals(listOf("en_qwerty", "de_qwertz"), s.enabled)
        assertEquals(listOf("en_dvorak", "fr_azerty"), s.disabled)
    }

    @Test
    fun nothingValidFallsBackToEnglish() {
        assertEquals(listOf("en_qwerty"), LayoutSelection.of(known, listOf("zz")).enabled)
        assertEquals(listOf("de_qwertz"), LayoutSelection.of(listOf("de_qwertz"), emptyList()).enabled)
    }

    @Test
    fun enablingAppendsAtTheEnd() {
        val s = LayoutSelection.of(known, listOf("en_qwerty")).toggle("de_qwertz").toggle("fr_azerty")
        assertEquals(listOf("en_qwerty", "de_qwertz", "fr_azerty"), s.enabled)
    }

    @Test
    fun theLastLayoutCannotBeSwitchedOff() {
        val s = LayoutSelection.of(known, listOf("en_qwerty"))
        assertFalse(s.canDisable("en_qwerty"))
        assertSame(s, s.toggle("en_qwerty"))
        val two = s.toggle("de_qwertz")
        assertTrue(two.canDisable("en_qwerty"))
        assertEquals(listOf("de_qwertz"), two.toggle("en_qwerty").enabled)
    }

    @Test
    fun unknownIdsAreIgnored() {
        val s = LayoutSelection.of(known, listOf("en_qwerty"))
        assertSame(s, s.toggle("klingon"))
    }

    @Test
    fun movingSwapsNeighboursAndStopsAtTheEnds() {
        val s = LayoutSelection.of(known, listOf("en_qwerty", "de_qwertz", "fr_azerty"))
        assertFalse(s.canMoveUp("en_qwerty"))
        assertFalse(s.canMoveDown("fr_azerty"))
        assertSame(s, s.moveUp("en_qwerty"))
        assertSame(s, s.moveDown("fr_azerty"))
        assertEquals(listOf("de_qwertz", "en_qwerty", "fr_azerty"), s.moveUp("de_qwertz").enabled)
        assertEquals(listOf("en_qwerty", "fr_azerty", "de_qwertz"), s.moveDown("de_qwertz").enabled)
        assertSame(s, s.moveUp("en_dvorak")) // not enabled
    }

    @Test
    fun theStartLayoutFollowsTheEnabledList() {
        val s = LayoutSelection.of(known, listOf("de_qwertz", "fr_azerty"))
        assertEquals("fr_azerty", s.startLayout("fr_azerty"))
        assertEquals("de_qwertz", s.startLayout("en_qwerty"))
    }
}
