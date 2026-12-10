package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The floating keyboard's place (docs/BIG_SCREENS.md, "Floating keyboard"): stored text, clamping, the default place. */
class FloatingKeyboardTest {

    @Test
    fun thePlacesOfBothOrientationsRoundTripThroughTheStoredText() {
        val places = FloatPlaces(portrait = FloatPlace(0.25f, 0.75f, 320f, 90), landscape = FloatPlace(1f, 0f, 480.5f, 70))
        val text = places.format()
        assertEquals("portrait=0.2500,0.7500,320.0,90;landscape=1.0000,0.0000,480.5,70", text)
        assertEquals(places, FloatPlaces.parse(text))
        // one orientation only: the other is null (its default place)
        val upright = FloatPlaces().with(false, FloatPlace(0f, 1f, 300f, 85))
        assertNull(FloatPlaces.parse(upright.format()).landscape)
        assertEquals(FloatPlace(0f, 1f, 300f, 85), FloatPlaces.parse(upright.format()).of(false))
        assertEquals("", FloatPlaces().format())
        assertEquals(FloatPlaces(), FloatPlaces.parse(""))
        assertEquals(FloatPlaces(), FloatPlaces.parse(null))
    }

    @Test
    fun aDamagedValueIsClampedOrLeftOutNeverUsedAsItIs() {
        val p = FloatPlaces.parse("portrait=7,-3,10,999;landscape=NaN,0,300,80;tablet=0,0,300,80")
        assertEquals(FloatPlace(1f, 0f, FloatingKeyboard.MIN_WIDTH_DP, FloatingKeyboard.MAX_HEIGHT_PERCENT), p.portrait)
        assertNull(p.landscape, "not a number: the default place")
        assertEquals(FloatPlaces(), FloatPlaces.parse("portrait=1,2,3"))
        assertEquals(FloatPlaces(), FloatPlaces.parse("garbage"))
        assertEquals(FloatPlace(0.5f, 0.5f, FloatingKeyboard.MAX_WIDTH_DP, FloatingKeyboard.MIN_HEIGHT_PERCENT), FloatPlace(0.5f, 0.5f, 1e9f, -4).clamped())
    }

    @Test
    fun theDefaultPlaceIsAtTheBottomInTheMiddle() {
        val upright = FloatingKeyboard.defaultPlace(false, 411f)
        assertEquals(0.5f, upright.x)
        assertEquals(1f, upright.y)
        assertEquals(411f * FloatingKeyboard.DEFAULT_PORTRAIT_SHARE, upright.widthDp, 0.01f)
        assertEquals(FloatingKeyboard.DEFAULT_HEIGHT_PERCENT, upright.heightPercent)
        assertEquals(FloatingKeyboard.DEFAULT_MAX_WIDTH_DP, FloatingKeyboard.defaultPlace(false, 900f).widthDp)
        assertEquals(800f * FloatingKeyboard.DEFAULT_LANDSCAPE_SHARE, FloatingKeyboard.defaultPlace(true, 800f).widthDp, 0.01f)
        assertEquals(FloatingKeyboard.DEFAULT_MAX_WIDTH_DP, FloatingKeyboard.defaultPlace(true, 891f).widthDp)
        assertEquals(FloatingKeyboard.MIN_WIDTH_DP, FloatingKeyboard.defaultPlace(true, 300f).widthDp)
    }

    @Test
    fun thePanelIsNeverWiderThanTheAreaNorNarrowerThanTheMinimum() {
        val p = FloatPlace(0.5f, 0.5f, 600f, 100)
        assertEquals(411f, FloatingKeyboard.panelWidthDp(p, 411f))
        assertEquals(600f, FloatingKeyboard.panelWidthDp(p, 900f))
        assertEquals(FloatingKeyboard.MIN_WIDTH_DP, FloatingKeyboard.panelWidthDp(p.copy(widthDp = 100f), 900f))
        assertEquals(200f, FloatingKeyboard.panelWidthDp(p, 200f), "a screen narrower than the minimum: its whole width")
    }

    @Test
    fun positionsAreSharesOfTheRoomSoTheyAreAlwaysOnScreen() {
        // an area from 72 to 72 + 1000, a panel 400 tall: 600 of room
        assertEquals(72, FloatingKeyboard.start(0f, 72, 1000, 400))
        assertEquals(672, FloatingKeyboard.start(1f, 72, 1000, 400))
        assertEquals(372, FloatingKeyboard.start(0.5f, 72, 1000, 400))
        assertEquals(672, FloatingKeyboard.start(9f, 72, 1000, 400), "clamped")
        assertEquals(72, FloatingKeyboard.start(0.5f, 72, 300, 400), "taller than the area: the top stays on screen")
        assertEquals(0.5f, FloatingKeyboard.shareAt(372, 72, 1000, 400, keep = 0f))
        assertEquals(0f, FloatingKeyboard.shareAt(-5000, 72, 1000, 400, keep = 0.3f), "a drag past the edge stops at it")
        assertEquals(1f, FloatingKeyboard.shareAt(5000, 72, 1000, 400, keep = 0.3f))
        assertEquals(0.3f, FloatingKeyboard.shareAt(100, 72, 300, 400, keep = 0.3f), "no room: the share is kept")
        // the same share in a smaller window: the same corner
        for (area in listOf(1000, 700, 450)) assertEquals(area - 400 + 72, FloatingKeyboard.start(1f, 72, area, 400))
    }

    @Test
    fun theKeysHeightFollowsTheResizeWithinTheLimits() {
        assertEquals(85, FloatingKeyboard.heightPercentFor(85, 600, 600))
        assertEquals(100, FloatingKeyboard.heightPercentFor(80, 400, 500))
        assertEquals(FloatingKeyboard.MAX_HEIGHT_PERCENT, FloatingKeyboard.heightPercentFor(85, 600, 6000))
        assertEquals(FloatingKeyboard.MIN_HEIGHT_PERCENT, FloatingKeyboard.heightPercentFor(85, 600, -600))
        assertTrue(FloatingKeyboard.MIN_HEIGHT_PERCENT == KeyboardMetrics.MIN_SCALE_PERCENT && FloatingKeyboard.MAX_HEIGHT_PERCENT == KeyboardMetrics.MAX_SCALE_PERCENT, "the range of Key height")
    }
}
