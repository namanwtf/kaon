package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PopupGeometryTest {
    private fun popup(count: Int, keyLeft: Float, keyRight: Float, topLimit: Float = -100f, maxCols: Int = 5): PopupGeometry =
        PopupGeometry().also {
            it.compute(count, keyLeft, keyRight, 300f, 1000f, topLimit, 100f, 80f, maxCols, 5f)
        }

    @Test
    fun aKeyOnTheLeftOpensRightwardsStartingAboveTheKey() {
        val p = popup(3, 100f, 200f)
        assertFalse(p.leftwards)
        assertEquals(100f, p.cellLeft(0))
        assertEquals(200f, p.cellLeft(1))
        assertEquals(300f, p.cellLeft(2))
    }

    @Test
    fun aKeyOnTheRightOpensLeftwardsEndingAboveTheKey() {
        val p = popup(3, 800f, 900f)
        assertTrue(p.leftwards)
        assertEquals(800f, p.cellLeft(0))
        assertEquals(700f, p.cellLeft(1))
        assertEquals(600f, p.cellLeft(2))
    }

    @Test
    fun thePopupStaysInsideTheView() {
        val p = popup(5, 920f, 1000f)
        assertTrue(p.right <= 1000f)
        val q = popup(5, 0f, 80f)
        assertTrue(q.left >= 0f)
    }

    @Test
    fun manyPopupsWrapOntoASecondRowAbove() {
        val p = popup(7, 100f, 200f, maxCols = 5)
        assertEquals(5, p.cols)
        assertEquals(2, p.rows)
        assertTrue(p.cellTop(5) < p.cellTop(0))
        assertEquals(p.cellLeft(0), p.cellLeft(5))
    }

    @Test
    fun thePopupSitsAboveTheKey() {
        val p = popup(2, 100f, 200f)
        assertEquals(295f, p.bottom)
        assertEquals(295f - 80f, p.top)
    }

    @Test
    fun cellsShrinkWhenThereIsNotEnoughRoomAbove() {
        val p = PopupGeometry().also { it.compute(7, 100f, 200f, 120f, 1000f, 0f, 100f, 80f, 4, 5f) }
        assertTrue(p.top >= 0f)
        assertTrue(p.cellHeight < 80f)
    }

    @Test
    fun theNearestCellWinsWhereverTheFingerIs() {
        val p = popup(3, 100f, 200f)
        assertEquals(0, p.indexAt(150f, 320f)) // still on the key
        assertEquals(1, p.indexAt(250f, 260f))
        assertEquals(2, p.indexAt(900f, 100f)) // far right and far up clamps to the last cell
        assertEquals(0, p.indexAt(-300f, 260f))
    }

    @Test
    fun selectionMirrorsWhenOpeningLeftwards() {
        val p = popup(3, 800f, 900f)
        assertEquals(0, p.indexAt(850f, 260f))
        assertEquals(1, p.indexAt(750f, 260f))
        assertEquals(2, p.indexAt(650f, 260f))
    }

    @Test
    fun aShortLastRowOnlySelectsExistingCells() {
        val p = popup(7, 100f, 200f, maxCols = 5)
        // second row has two cells (indices 5 and 6); a finger far to the right in that row picks the last one
        assertEquals(6, p.indexAt(480f, 295f - 80f - 40f))
    }
}

class PopupWithoutHeadroomTest {
    private fun compute(count: Int, keyTop: Float, topLimit: Float, maxCols: Int = 5) =
        PopupGeometry().also { it.compute(count, 100f, 200f, keyTop, 1000f, topLimit, 100f, 80f, maxCols, 5f) }

    @Test
    fun aTopRowKeyWithNoStripAboveItKeepsThePopupInsideTheWindow() {
        // the keyboard view starts at the top of the window: the key's top edge is about one gap below it
        val p = compute(3, keyTop = 8f, topLimit = 2f)
        assertTrue(p.top >= 2f, "top ${p.top}")
        assertEquals(80f, p.cellHeight, "cells keep their size and cover the key row instead of being squeezed away")
        assertEquals(80f, p.bottom - p.top, 0.01f)
    }

    @Test
    fun noRoomAtAllStillGivesAVisiblePopup() {
        val p = compute(3, keyTop = 0f, topLimit = 0f)
        assertTrue(p.top >= 0f)
        assertTrue(p.cellHeight > 0f)
    }

    @Test
    fun twoRowsStayInsideToo() {
        val p = compute(7, keyTop = 8f, topLimit = 2f, maxCols = 4)
        assertTrue(p.top >= 2f)
        assertEquals(2, p.rows)
        assertEquals(160f, p.bottom - p.top, 0.01f)
        // every cell is inside the popup, and the nearest-cell lookup still works
        for (i in 0 until 7) assertTrue(p.cellTop(i) >= p.top - 0.01f && p.cellTop(i) + p.cellHeight <= p.bottom + 0.01f)
        assertEquals(0, p.indexAt(150f, p.bottom - 10f))
    }

    @Test
    fun withHeadroomNothingChanges() {
        val p = compute(3, keyTop = 300f, topLimit = -44f)
        assertEquals(295f, p.bottom)
        assertEquals(215f, p.top)
    }

    @Test
    fun mildlyTightSpaceStillShrinksTheCells() {
        // 70 px of room for one row of 80 px cells: 87%, shrunk to fit rather than moved over the key
        val p = compute(2, keyTop = 75f, topLimit = 0f)
        assertEquals(70f, p.cellHeight, 0.01f)
        assertEquals(70f, p.bottom, 0.01f)
    }
}

class ShiftStateMachineTest {
    private val s = ShiftStateMachine(doubleTapMs = 300)

    private fun tap(at: Long) {
        s.onShiftDown()
        s.onShiftUp(at)
    }

    @Test
    fun tapTurnsShiftOnceAndAgainOff() {
        tap(0)
        assertEquals(ShiftState.ONCE, s.state)
        tap(1000)
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun aDoubleTapLocksCapsAndATapUnlocks() {
        tap(0)
        tap(200)
        assertEquals(ShiftState.LOCKED, s.state)
        tap(5000)
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun aSlowSecondTapIsNotADoubleTap() {
        tap(0)
        tap(301)
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun onceFallsBackToOffAfterACharacter() {
        tap(0)
        assertTrue(s.onCharacterTyped())
        assertEquals(ShiftState.OFF, s.state)
        assertFalse(s.onCharacterTyped())
    }

    @Test
    fun lockedStaysAfterCharacters() {
        tap(0)
        tap(100)
        s.onCharacterTyped()
        assertEquals(ShiftState.LOCKED, s.state)
    }

    @Test
    fun holdingShiftWhileTypingCapitalisesAndThenReleases() {
        s.onShiftDown()
        assertEquals(ShiftState.ONCE, s.state)
        s.onOtherKeyDown()
        s.onCharacterTyped()
        assertTrue(s.isUpperCase) // still held: the next key is a capital too
        s.onShiftUp(500)
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun holdingShiftOverACapsLockLeavesTheLock() {
        tap(0)
        tap(100)
        s.onShiftDown()
        s.onOtherKeyDown()
        s.onShiftUp(1000)
        assertEquals(ShiftState.LOCKED, s.state)
    }

    @Test
    fun automaticCapitalisationRaisesAndLowersShift() {
        assertTrue(s.setAuto(true))
        assertEquals(ShiftState.ONCE, s.state)
        assertTrue(s.isAuto)
        assertTrue(s.setAuto(false))
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun automaticCapitalisationNeverOverridesTheUsersChoice() {
        tap(0) // user turned shift on
        assertFalse(s.setAuto(false))
        assertEquals(ShiftState.ONCE, s.state)
        s.reset()
        tap(0)
        tap(100)
        assertFalse(s.setAuto(true))
        assertFalse(s.setAuto(false))
        assertEquals(ShiftState.LOCKED, s.state)
    }

    @Test
    fun tappingAnAutoShiftTurnsItOff() {
        s.setAuto(true)
        tap(5000)
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun aQuickTapOnAnAutoShiftIsNotACapsLockRequest() {
        s.setAuto(true)
        tap(10) // within the double tap window of time zero, but an automatic capital is simply switched off
        assertEquals(ShiftState.OFF, s.state)
    }

    @Test
    fun cancellingAHoldRestoresTheState() {
        s.onShiftDown()
        s.cancelHold()
        assertEquals(ShiftState.OFF, s.state)
        tap(0)
        tap(100)
        s.onShiftDown()
        s.cancelHold()
        assertEquals(ShiftState.LOCKED, s.state)
    }

    @Test
    fun setLockedAndResetWork() {
        s.setLocked(true)
        assertEquals(ShiftState.LOCKED, s.state)
        s.setLocked(false)
        assertEquals(ShiftState.OFF, s.state)
        tap(0)
        s.reset()
        assertEquals(ShiftState.OFF, s.state)
    }
}
