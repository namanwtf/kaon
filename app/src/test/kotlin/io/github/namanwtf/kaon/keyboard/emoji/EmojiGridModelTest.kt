package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmojiGridModelTest {
    private fun section(key: Int, n: Int) = EmojiSection(key, "s$key", "t", List(n) { EmojiItem("e$key-$it", null) })

    private val model = EmojiGridModel().apply { layout(listOf(section(0, 10), section(1, 0), section(2, 3)), columns = 4, cellHeight = 50f, headerHeight = 30f) }

    @Test
    fun rowsAreATitleAndThenCellRowsPerNonEmptySection() {
        // section 0: title + 3 rows; section 2: title + 1 row
        assertEquals(6, model.rows)
        assertEquals(30f + 150f + 30f + 50f, model.contentHeight)
        assertTrue(model.isHeader(0))
        assertFalse(model.isHeader(1))
        assertEquals(0, model.firstItemOfRow(1))
        assertEquals(8, model.firstItemOfRow(3))
    }

    @Test
    fun sectionTopsSkipEmptySections() {
        assertEquals(0f, model.sectionTop(0))
        assertEquals(0f, model.sectionTop(1), "an empty section has no place")
        assertEquals(180f, model.sectionTop(2))
    }

    @Test
    fun aTouchFindsItsCellAndRtlMirrorsTheColumns() {
        val out = IntArray(2)
        // first cell row of section 0 starts at y=30; width 400 gives 100 px columns
        assertTrue(model.cellAt(150f, 40f, 400f, rtl = false, out))
        assertEquals(0 to 1, out[0] to out[1])
        assertTrue(model.cellAt(150f, 40f, 400f, rtl = true, out))
        assertEquals(0 to 2, out[0] to out[1])
    }

    @Test
    fun theTitleRowAndCellsPastTheLastItemAreNotCells() {
        val out = IntArray(2)
        assertFalse(model.cellAt(10f, 10f, 400f, false, out), "title row")
        // last row of section 0 has two items (8, 9)
        assertFalse(model.cellAt(350f, 30f + 100f + 10f, 400f, false, out))
        assertFalse(model.cellAt(10f, 5000f, 400f, false, out))
        assertFalse(model.cellAt(-1f, 40f, 400f, false, out))
    }

    @Test
    fun theSectionAtTheTopEdgeAndTheScrollLimit() {
        assertEquals(0, model.sectionAt(0f))
        assertEquals(2, model.sectionAt(200f))
        assertEquals(2, model.sectionAt(10_000f))
        assertEquals(0f, model.maxScroll(1000f))
        assertEquals(model.contentHeight - 100f, model.maxScroll(100f))
    }

    @Test
    fun noSectionsMeansNoRows() {
        val m = EmojiGridModel().apply { layout(emptyList(), 5, 10f, 10f) }
        assertEquals(0, m.rows)
        assertEquals(-1, m.rowAt(0f))
        assertEquals(0, m.sectionAt(0f))
    }
}
