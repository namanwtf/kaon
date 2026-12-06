package io.github.namanwtf.kaon.keyboard

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The big-screen rules and the key sizes documented in [BigScreen] and docs/BIG_SCREENS.md. */
class BigScreenTest {
    private val density = 2.625f
    private fun plan(mode: BigScreenWidth, widthDp: Float, smallestDp: Int): BigScreen.Plan =
        BigScreen.Plan().also { BigScreen.plan(mode, (widthDp * density).toInt(), density, smallestDp, it) }

    private fun widthDp(p: BigScreen.Plan) = p.width / density

    @Test fun aPhoneIsNeverTouched() {
        for (mode in BigScreenWidth.entries) {
            val p = plan(mode, 411f, 411)
            assertFalse(p.big)
            assertEquals(0, p.left); assertEquals(0, p.right); assertEquals(1f, p.rowBoost)
            assertEquals((411 * density).toInt(), p.width)
        }
    }

    @Test fun aPhoneTurnedSidewaysKeepsTheFullWidth() {
        // 900 x 411 dp: wide, but the display's smallest side is 411
        for (mode in BigScreenWidth.entries) {
            val p = plan(mode, 900f, 411)
            assertFalse(p.big, "$mode")
            assertEquals(1f, p.rowBoost)
            assertEquals(0, p.left)
        }
    }

    @Test fun theUnfoldedScreenAtEveryWidth() {
        // inner screen portrait, about 840 dp wide in a window, smallest side 700
        val full = plan(BigScreenWidth.FULL, 840f, 700)
        assertTrue(full.big); assertEquals(0, full.left); assertEquals(0, full.right)
        assertEquals(840f, widthDp(full), 1f)
        val comfy = plan(BigScreenWidth.COMFORTABLE, 840f, 700)
        assertEquals(600f, widthDp(comfy), 1f)
        assertTrue(abs(comfy.left - comfy.right) <= 1, "centred")
        val left = plan(BigScreenWidth.LEFT, 840f, 700)
        assertEquals(520f, widthDp(left), 1f); assertEquals(0, left.left)
        val right = plan(BigScreenWidth.RIGHT, 840f, 700)
        assertEquals(520f, widthDp(right), 1f); assertEquals(0, right.right)
        assertEquals(1f, full.rowBoost, "Full is the old geometry exactly: edge to edge, the usual row height")
        for (p in listOf(full, comfy, left, right)) assertEquals(840 * density, (p.left + p.width + p.right).toFloat(), 2f)
    }

    @Test fun aNarrowerWindowThanTheCapIsNotShrunkAnyFurther() {
        // a split window of 620 dp on a tablet: Comfortable (600) still leaves 10 dp each side; below 600 the window is not big
        val p = plan(BigScreenWidth.COMFORTABLE, 620f, 700)
        assertTrue(p.big); assertEquals(600f, widthDp(p), 1f)
        assertFalse(plan(BigScreenWidth.COMFORTABLE, 560f, 700).big)
    }

    @Test fun foldingAndUnfoldingJustGiveAnotherAnswer() {
        val inner = plan(BigScreenWidth.COMFORTABLE, 840f, 700)
        val outer = plan(BigScreenWidth.COMFORTABLE, 411f, 411)
        assertTrue(inner.big && !outer.big)
        assertEquals(1f, outer.rowBoost)
    }

    /** The table in the class comment: key size in dp for one row of ten keys, 5 dp gaps. */
    @Test fun keySizesInDp() {
        class Row(val name: String, val mode: BigScreenWidth, val window: Float, val smallest: Int, val width: Float, val rowDp: Float)
        val rows = listOf(
            Row("cover screen 411", BigScreenWidth.COMFORTABLE, 411f, 411, 411f, 52f),
            Row("phone sideways 900x411", BigScreenWidth.COMFORTABLE, 900f, 411, 900f, 52f),
            Row("inner portrait comfortable", BigScreenWidth.COMFORTABLE, 840f, 700, 600f, 59.4f),
            Row("inner portrait left", BigScreenWidth.LEFT, 840f, 700, 520f, 54.5f),
            Row("inner portrait full", BigScreenWidth.FULL, 840f, 700, 840f, 52f),
            Row("inner landscape comfortable", BigScreenWidth.COMFORTABLE, 900f, 700, 600f, 59.4f),
            Row("inner landscape full", BigScreenWidth.FULL, 900f, 700, 900f, 52f),
        )
        for (r in rows) {
            val p = plan(r.mode, r.window, r.smallest)
            assertEquals(r.width, widthDp(p), 1f, r.name)
            assertEquals(r.rowDp, 52f * p.rowBoost, 0.6f, r.name)
            // key size: one row of ten keys with 5 dp gaps
            val keyW = (widthDp(p) - 5f) / 10f - 5f
            val keyH = 52f * p.rowBoost - 5f
            println("KEYSIZE ${r.name}: keys %.1f x %.1f dp (ratio %.2f), row %.1f dp".format(keyW, keyH, keyW / keyH, 52f * p.rowBoost))
        }
    }

    @Test fun theRowBoostGrowsGentlyAndIsCapped() {
        assertEquals(1f, BigScreen.rowBoost(300f)); assertEquals(1f, BigScreen.rowBoost(480f))
        var last = 1f
        for (w in 500..1600 step 50) {
            val b = BigScreen.rowBoost(w.toFloat())
            assertTrue(b >= last && b <= BigScreen.MAX_BOOST)
            last = b
        }
        assertEquals(BigScreen.MAX_BOOST, BigScreen.rowBoost(3000f))
    }

    @Test fun oneHandedModeOnABigScreenSitsOnItsSide() {
        assertEquals(BigScreenWidth.LEFT, BigScreen.effectiveMode(BigScreenWidth.COMFORTABLE, OneHandedMode.LEFT))
        assertEquals(BigScreenWidth.RIGHT, BigScreen.effectiveMode(BigScreenWidth.LEFT, OneHandedMode.RIGHT))
        assertEquals(BigScreenWidth.COMFORTABLE, BigScreen.effectiveMode(BigScreenWidth.COMFORTABLE, OneHandedMode.OFF))
        assertEquals(BigScreenWidth.FULL, BigScreen.effectiveMode(BigScreenWidth.FULL, OneHandedMode.RIGHT))
    }

    @Test fun unknownIdsFallBackToComfortable() {
        assertEquals(BigScreenWidth.COMFORTABLE, BigScreenWidth.fromId(null))
        assertEquals(BigScreenWidth.COMFORTABLE, BigScreenWidth.fromId("huge"))
        for (m in BigScreenWidth.entries) assertEquals(m, BigScreenWidth.fromId(m.id))
    }

    @Test fun degenerateSizesDoNotCrash() {
        val p = BigScreen.Plan()
        BigScreen.plan(BigScreenWidth.COMFORTABLE, 0, density, 700, p)
        BigScreen.plan(BigScreenWidth.COMFORTABLE, -5, density, 700, p)
        BigScreen.plan(BigScreenWidth.COMFORTABLE, 1000, 0f, 700, p)
        assertEquals(1f, p.rowBoost)
    }
}
