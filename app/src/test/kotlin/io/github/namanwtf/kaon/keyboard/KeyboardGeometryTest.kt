package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeyboardGeometryTest {
    private fun layout(vararg rows: String) =
        LayoutParser.parse("t", "name: T\nlocale: en\n---\n" + rows.joinToString("\n"))

    private fun geo(l: KeyboardLayout, width: Float = 1000f, rowH: Float = 100f, areaLeft: Float = 0f, areaWidth: Float = width): KeyboardGeometry =
        KeyboardGeometry().also { it.layout(l, width, areaLeft, areaWidth, rowH, 10f, 10f, 5f, 0f) }

    @Test
    fun equalWeightsMakeEqualKeys() {
        val g = geo(layout("a b c d"))
        assertEquals(4, g.keyCount)
        for (i in 0 until 4) assertEquals(g.keyWidth(0), g.keyWidth(i), 0.01f)
        // 1000 wide, 5 px padding each side, 10 px gaps: slot 247.5, key 237.5
        assertEquals(237.5f, g.keyWidth(0), 0.01f)
        assertEquals(10f, g.left[0], 0.01f)
    }

    @Test
    fun anInvalidatedGeometryHasNoKeysUntilItIsLaidOutAgain() {
        val g = geo(layout("a b c d"))
        assertEquals(1, g.keyAt(400f, 50f), "x = 400 is on the second of four keys while the page is laid out")
        g.invalidate()
        assertEquals(0, g.keyCount)
        assertEquals(-1, g.keyAt(500f, 50f), "a touch cannot index a page that is not laid out")
        g.layout(layout("a b"), 1000f, 0f, 1000f, 100f, 10f, 10f, 5f, 0f)
        assertEquals(2, g.keyCount)
        assertEquals(1, g.keyAt(900f, 50f))
    }

    @Test
    fun weightsScaleKeyWidths() {
        val g = geo(layout("a*3 b"))
        assertEquals(3f, (g.keyWidth(0) + 10f) / (g.keyWidth(1) + 10f), 0.01f)
    }

    @Test
    fun rowsStackWithTheVerticalGap() {
        val g = geo(layout("a b", "c d"))
        assertEquals(5f, g.top[0], 0.01f)
        assertEquals(95f, g.bottom[0], 0.01f)
        assertEquals(105f, g.top[2], 0.01f)
    }

    @Test
    fun aGapPushesTheKeysInward() {
        val g = geo(layout("a b c d", "{gap:0.5} e f {gap:0.5}"))
        assertTrue(g.left[4] > g.left[0])
    }

    @Test
    fun aTouchOnAKeyCentreHitsThatKey() {
        val l = layout("a b c d", "e f g h")
        val g = geo(l)
        for (i in 0 until g.keyCount) assertEquals(i, g.keyAt(g.centerX(i), g.centerY(i)))
    }

    @Test
    fun touchesInTheGapsGoToTheNearestKeyAndNothingIsDead() {
        val g = geo(layout("a b c d", "e f g h"))
        // the gap between a and b: left half belongs to a, right half to b
        val gapMid = (g.right[0] + g.left[1]) / 2f
        assertEquals(0, g.keyAt(gapMid - 1f, 50f))
        assertEquals(1, g.keyAt(gapMid + 1f, 50f))
        // the gap between row 1 and 2
        assertEquals(0, g.keyAt(g.centerX(0), 99f))
        assertEquals(4, g.keyAt(g.centerX(0), 101f))
    }

    @Test
    fun touchesBeyondTheEdgesCountForTheEdgeKeys() {
        val g = geo(layout("a b c d", "e f g h"))
        assertEquals(0, g.keyAt(-50f, 20f))
        assertEquals(3, g.keyAt(5000f, 20f))
        assertEquals(0, g.keyAt(g.centerX(0), -30f))
        assertEquals(7, g.keyAt(5000f, 5000f))
    }

    @Test
    fun hitTestingSkipsGapsBetweenKeysOfOneRow() {
        val g = geo(layout("a {gap:2} b"))
        val mid = (g.right[0] + g.left[1]) / 2f
        assertEquals(0, g.keyAt(mid - 1f, 50f))
        assertEquals(1, g.keyAt(mid + 1f, 50f))
    }

    @Test
    fun oneHandedModeOnlyAnswersInsideItsArea() {
        val l = layout("a b c d")
        val g = geo(l, areaLeft = 200f, areaWidth = 800f)
        assertEquals(-1, g.keyAt(100f, 50f))
        assertEquals(0, g.keyAt(205f, 50f))
        assertEquals(3, g.keyAt(1500f, 50f)) // area touches the right edge of the view
        assertTrue(g.left[0] >= 200f)
        val left = geo(l, areaLeft = 0f, areaWidth = 800f)
        assertEquals(-1, left.keyAt(900f, 50f))
        assertEquals(0, left.keyAt(-10f, 50f))
    }

    @Test
    fun isNearGivesTheSlideHysteresis() {
        val g = geo(layout("a b"))
        val x = g.right[0] + 4f
        assertTrue(g.isNear(0, x, 50f, 6f))
        assertTrue(!g.isNear(0, x, 50f, 2f))
    }

    @Test
    fun totalHeightAddsPadding() {
        assertEquals(4 * 100f + 8f + 12f, KeyboardGeometry.totalHeight(4, 100f, 8f, 12f))
    }

    @Test
    fun rowHeightFollowsTheScaleButNeverOverTheScreenShare() {
        assertEquals(52f * 2f, KeyboardMetrics.rowHeightPx(2f, 100, 4, 4000), 0.01f)
        assertEquals(52f * 2f * 1.2f, KeyboardMetrics.rowHeightPx(2f, 120, 4, 4000), 0.01f)
        // landscape phone: 720 px high screen, 4 rows -> at most half of it
        assertEquals(720 * 0.5f / 4, KeyboardMetrics.rowHeightPx(3f, 100, 4, 720), 0.01f)
        // out of range scales are clamped
        assertEquals(52f * 1.5f, KeyboardMetrics.rowHeightPx(1f, 900, 4, 4000), 0.01f)
        assertEquals(52f * 0.6f, KeyboardMetrics.rowHeightPx(1f, 5, 4, 4000), 0.01f)
    }

    @Test
    fun layoutCanBeReusedWithoutStaleKeys() {
        val g = KeyboardGeometry()
        g.layout(layout("a b c d e f g h"), 1000f, 0f, 1000f, 100f, 10f, 10f, 5f, 0f)
        assertEquals(8, g.keyCount)
        g.layout(layout("a b"), 1000f, 0f, 1000f, 100f, 10f, 10f, 5f, 0f)
        assertEquals(2, g.keyCount)
        assertEquals(1, g.keyAt(900f, 50f))
    }
}
