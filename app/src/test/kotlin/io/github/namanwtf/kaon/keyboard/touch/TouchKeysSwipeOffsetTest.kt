package io.github.namanwtf.kaon.keyboard.touch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Learn where you swipe": the swipes' offset is learned into the taps' model (its own slot, per keyboard) only where the
 * setting and the field allow it, read back pulled towards none while few swipes were learned, capped, kept by a save, and
 * never moves an edge between keys.
 */
class TouchKeysSwipeOffsetTest {
    private val outer = TouchReplay.outer()
    private val g = outer.geometry
    private val layout = outer.layout

    private fun keys(model: TouchModel = TouchModel { 20000L }): TouchKeys =
        TouchKeys(model).also {
            it.bind(layout, g, outer.areaWidthDp)
            it.swipeLearning = true
            it.swipeRecording = true
        }

    @Test
    fun offByDefaultAndNothingLearnedIsNoOffset() {
        val t = TouchKeys(TouchModel { 20000L })
        t.bind(layout, g, outer.areaWidthDp)
        assertEquals(false, t.swipeLearning)
        assertEquals(false, t.swipeRecording)
        t.learnSwipe(layout.id, 0.2f, 0.3f)
        assertNull(t.swipeOffset())
        assertNull(keys().swipeOffset(), "nothing learned yet")
    }

    @Test
    fun swipesAreLearnedAndReadBackPulledTowardsNoneAtFirst() {
        val model = TouchModel { 20000L }
        val t = keys(model)
        t.learnSwipe(layout.id, 0.2f, 0.3f)
        val one = assertNotNull(t.swipeOffset())
        // one swipe of ten counts as a tenth of eleven
        assertEquals(0.2f / 11f, one[0], 1e-4f)
        assertEquals(0.3f / 11f, one[1], 1e-4f)
        repeat(199) { t.learnSwipe(layout.id, 0.2f, 0.3f) }
        val many = assertNotNull(t.swipeOffset())
        assertTrue(many[0] in 0.18f..0.2f && many[1] in 0.27f..0.3f, "${many.toList()}")
        // never more than the cap, and a swipe further than a key teaches nothing
        repeat(300) { t.learnSwipe(layout.id, 0.9f, -0.9f) }
        t.learnSwipe(layout.id, 3f, 0f)
        t.learnSwipe(layout.id, Float.NaN, 0f)
        val capped = assertNotNull(t.swipeOffset())
        assertEquals(TouchModel.MAX_OFFSET, capped[0], 1e-6f)
        assertEquals(-TouchModel.MAX_OFFSET, capped[1], 1e-6f)
        // the taps are not counted, and no key moves: the keyboard's own key detection everywhere
        assertEquals(0L, model.totalTaps)
        val w = g.areaWidth
        val h = g.bottom[g.keyCount - 1]
        var y = 0f
        while (y < h) {
            var x = 0f
            while (x < w) {
                assertEquals(g.keyAt(x, y), t.keyAt(x, y), "($x, $y)")
                x += 4f
            }
            y += 4f
        }
    }

    @Test
    fun onlyWhereTheSettingAndTheFieldAllowAndOnTheKeyboardDrawnOn() {
        val model = TouchModel { 20000L }
        val t = keys(model)
        t.swipeRecording = false // a password, incognito or no-learning field
        t.learnSwipe(layout.id, 0.2f, 0.3f)
        t.swipeRecording = true
        t.learnSwipe("other_layout", 0.2f, 0.3f) // drawn on another keyboard than the one now bound
        assertNull(t.swipeOffset())
        assertNull(model.find(assertNotNull(t.currentProfile)), "nothing was even kept")
        t.learnSwipe(layout.id, 0.2f, 0.3f)
        assertNotNull(t.swipeOffset())
        t.swipeLearning = false
        assertNull(t.swipeOffset(), "off: not read")
        t.learnSwipe(layout.id, 0.2f, 0.3f)
        t.swipeLearning = true
        assertEquals(0.2f / 11f, t.swipeOffset()!![0], 1e-4f, "off: not learned either")
    }

    @Test
    fun theOffsetIsSavedWithTheTapsAndGoesWithAReset() {
        val model = TouchModel { 20000L }
        val t = keys(model)
        repeat(30) { t.learnSwipe(layout.id, -0.1f, 0.25f) }
        val before = assertNotNull(t.swipeOffset())
        val copy = TouchModel { 20000L }
        copy.load(TouchModel.format(model.snapshot()))
        val again = assertNotNull(keys(copy).swipeOffset())
        assertEquals(before[0], again[0], 1e-4f)
        assertEquals(before[1], again[1], 1e-4f)
        model.clear()
        assertNull(t.swipeOffset())
    }
}
