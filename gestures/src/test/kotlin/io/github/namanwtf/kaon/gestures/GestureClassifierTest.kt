package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hand-written paths. Key used unless stated: x 100..200, y 1000..1140 (W = 100, H = 140), so
 * slop = 42, flick distance = 84 (vertical) / 140 (horizontal), swipe path = 270, trackpad start = 70 (space) / 49 (long press),
 * one trackpad character = 49 px, one line = 140 px.
 */
class GestureClassifierTest {
    private val letter = KeyTouch(7, KeyRect(100f, 1000f, 200f, 1140f), KeyType.LETTER)
    private val space = KeyTouch(32, KeyRect(100f, 1000f, 500f, 1140f), KeyType.SPACE)
    private val delete = KeyTouch(8, KeyRect(100f, 1000f, 200f, 1140f), KeyType.DELETE)
    private val other = KeyTouch(9, KeyRect(100f, 1000f, 200f, 1140f), KeyType.OTHER)
    private val popup = KeyTouch(10, KeyRect(100f, 1000f, 200f, 1140f), KeyType.LETTER, hasLongPressPopup = true)

    /** (x, y, t) triples -> DOWN, MOVE..., UP. */
    private fun path(vararg p: Triple<Float, Float, Long>): List<PointerEvent> = p.mapIndexed { i, (x, y, t) ->
        PointerEvent(if (i == 0) PointerAction.DOWN else if (i == p.size - 1) PointerAction.UP else PointerAction.MOVE, x, y, t)
    }

    private fun p(x: Float, y: Float, t: Long) = Triple(x, y, t)

    private fun classify(key: KeyTouch, events: List<PointerEvent>, s: GestureSettings = GestureSettings()) =
        GestureClassifier(s).replay(key, events)

    // ---- tap -----------------------------------------------------------------------------------------------------

    @Test fun motionlessTap() {
        val out = classify(letter, path(p(150f, 1070f, 0), p(150f, 1070f, 80)))
        assertEquals(listOf<GestureEvent>(GestureEvent.Tap(7, 150f, 1070f)), out)
    }

    @Test fun tapWithJitterBelowSlop() {
        val out = classify(letter, path(p(150f, 1070f, 0), p(153f, 1074f, 20), p(147f, 1066f, 50), p(152f, 1071f, 90)))
        assertEquals(listOf<GestureEvent>(GestureEvent.Tap(7, 152f, 1071f)), out)
    }

    @Test fun deadZoneDriftBetweenSlopAndFlickIsATap() {
        // 60 px up in 100 ms: more than slop (42) but less than the 84 px flick distance
        val out = classify(letter, path(p(150f, 1100f, 0), p(150f, 1070f, 50), p(150f, 1040f, 100)))
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun slowTapStillATap() {
        val out = classify(letter, path(p(150f, 1070f, 0), p(151f, 1071f, 200), p(151f, 1071f, 290)))
        assertIs<GestureEvent.Tap>(out.single())
    }

    // ---- floors for small keyboards ------------------------------------------------------------------------------

    /** A key of a shrunk keyboard at density 2: 100 px wide and 52 px (26 dp) tall. */
    private val smallKey = KeyTouch(7, KeyRect(100f, 1000f, 200f, 1052f), KeyType.LETTER)
    private val floored = GestureSettings(density = 2f, minFlickVerticalDp = 24f, minFlickHorizontalDp = 36f)

    @Test fun withoutFloorsATinyKeyFlicksAfterAFewPixels() {
        // 0.6 key heights = 31 px: a thumb that rolls on lifting is enough
        val out = classify(smallKey, path(p(150f, 1040f, 0), p(150f, 1020f, 30), p(150f, 1008f, 60)), GestureSettings(flickUpMinDp = 0f, flickUpMinKeyHeights = 0.6f))
        assertIs<GestureEvent.FlickUp>(out.single())
    }

    @Test fun theDpFloorKeepsARollingThumbAFlickFreeTap() {
        // the same 32 px of travel is 16 dp: under the 24 dp floor, so it is a tap
        val out = classify(smallKey, path(p(150f, 1040f, 0), p(150f, 1020f, 30), p(150f, 1008f, 60)), floored)
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun aDeliberateFlickStillWorksOnTheTinyKeyWithTheFloor() {
        // 60 px = 30 dp
        val out = classify(smallKey, path(p(150f, 1048f, 0), p(150f, 1020f, 30), p(150f, 985f, 60), p(150f, 966f, 80)), floored)
        assertIs<GestureEvent.FlickUp>(out.single())
    }

    @Test fun theHorizontalFloorAppliesToo() {
        // 52 px of travel is 26 dp; without the floor 1 key height (52 px) is enough, with 36 dp (72 px) it is not
        val move = path(p(120f, 1026f, 0), p(100f, 1026f, 30), p(68f, 1026f, 60))
        assertIs<GestureEvent.FlickLeft>(classify(smallKey, move, GestureSettings(density = 2f)).single())
        assertIs<GestureEvent.Tap>(classify(smallKey, move, floored).single())
    }

    @Test fun theSystemTouchSlopIsALowerBoundForTheTapSlop() {
        // 0.3 key heights = 15.6 px, but the system says 30 px of wobble is still a touch: a 40 px drift is not enough for a flick
        val s = GestureSettings(density = 2f, touchSlopPx = 30f)
        val out = classify(smallKey, path(p(150f, 1040f, 0), p(150f, 1015f, 30), p(150f, 1000f, 60)), s)
        assertIs<GestureEvent.Tap>(out.single())
    }

    // ---- flicks --------------------------------------------------------------------------------------------------

    @Test fun flickUp() {
        // flick up is deliberate: 135 px = 0.96 key heights in 75 ms (the other flicks need 0.6 H, see FlickUpIntentTest)
        val out = classify(letter, path(p(150f, 1100f, 0), p(150f, 1050f, 30), p(150f, 990f, 60), p(151f, 965f, 90)))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(7)), out)
    }

    @Test fun flickDown() {
        val out = classify(letter, path(p(150f, 1030f, 0), p(150f, 1070f, 30), p(150f, 1125f, 60), p(150f, 1131f, 80)))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickDown(7)), out)
    }

    @Test fun flickLeft() {
        val out = classify(letter, path(p(190f, 1070f, 0), p(130f, 1068f, 40), p(40f, 1066f, 90), p(30f, 1066f, 110)))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickLeft(7)), out)
    }

    @Test fun flickRightIsOffByDefaultAndBecomesATap() {
        val ev = path(p(110f, 1070f, 0), p(180f, 1072f, 40), p(260f, 1072f, 90), p(270f, 1072f, 110))
        assertIs<GestureEvent.Tap>(classify(letter, ev).single())
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickRight(7)), classify(letter, ev, GestureSettings(flickRightEnabled = true)))
    }

    @Test fun diagonalTooFarOffAxisIsNotAFlick() {
        // 45 degrees, 100 px each axis
        val out = classify(letter, path(p(120f, 1120f, 0), p(150f, 1090f, 40), p(190f, 1050f, 80), p(220f, 1020f, 110)))
        assertTrue(out.none { it.kind in setOf(GestureKind.FLICK_UP, GestureKind.FLICK_RIGHT) }, out.toString())
    }

    @Test fun slowUpwardDragIsNotAFlick() {
        // 100 px up but over 700 ms, ends inside the key margin: tap
        val out = classify(letter, path(p(150f, 1100f, 0), p(150f, 1050f, 100), p(150f, 1040f, 500), p(150f, 1000f, 700)))
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun flickThatComesBackIsNotAFlick() {
        val out = classify(letter, path(p(150f, 1100f, 0), p(150f, 1010f, 60), p(150f, 1060f, 120), p(150f, 1095f, 170)))
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun disabledFlickDirectionFallsBackToTap() {
        val ev = path(p(150f, 1100f, 0), p(150f, 1060f, 30), p(150f, 1004f, 80))
        assertIs<GestureEvent.Tap>(classify(letter, ev, GestureSettings(flickUpEnabled = false)).single())
    }

    @Test fun deleteKeyNeverFlicks() {
        val ev = path(p(190f, 1070f, 0), p(130f, 1068f, 40), p(30f, 1066f, 90))
        assertIs<GestureEvent.Tap>(classify(delete, ev).single())
    }

    @Test fun declaredFlickOnAnOtherKeyCommitsBeforeLift() {
        val key = KeyTouch(9, KeyRect(100f, 1000f, 200f, 1140f), KeyType.OTHER, flicks = setOf(FlickDir.UP))
        val c = GestureClassifier()
        c.onDown(150f, 1100f, 0, key)
        assertEquals(emptyList(), c.onMove(150f, 1080f, 20))
        val early = c.onMove(150f, 965f, 60)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(9)), early)
        assertEquals(GestureClassifier.Phase.RESOLVED, c.phase)
        assertEquals(emptyList(), c.onUp(150f, 1000f, 90)) // nothing more
        assertEquals(GestureClassifier.Phase.IDLE, c.phase)
    }

    @Test fun undeclaredFlicksOnOtherKeysAreTaps() {
        // Shift / Enter / comma / period / layer keys: a flick-like stroke must never swallow the keystroke
        val up = path(p(150f, 1100f, 0), p(150f, 1060f, 30), p(150f, 1004f, 80))
        val down = path(p(150f, 1030f, 0), p(150f, 1070f, 30), p(150f, 1125f, 60))
        val left = path(p(190f, 1070f, 0), p(130f, 1068f, 40), p(40f, 1066f, 90))
        val right = path(p(110f, 1070f, 0), p(180f, 1072f, 40), p(260f, 1072f, 90))
        val on = GestureSettings(flickRightEnabled = true)
        for (ev in listOf(up, down, left, right)) assertIs<GestureEvent.Tap>(classify(other, ev, on).single())
    }

    @Test fun layerSwitchKeySupportsOnlyFlickDown() {
        val layer = KeyTouch(11, KeyRect(100f, 1000f, 200f, 1140f), KeyType.OTHER, isLayerSwitch = true)
        val down = path(p(150f, 1030f, 0), p(150f, 1070f, 30), p(150f, 1125f, 60))
        val up = path(p(150f, 1100f, 0), p(150f, 1060f, 30), p(150f, 1004f, 80))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickDown(11)), classify(layer, down))
        assertIs<GestureEvent.Tap>(classify(layer, up).single())
    }

    @Test fun spaceFlicksLeftButNotUpOrDown() {
        val noPad = GestureSettings(spaceTrackpadEnabled = false)
        val left = path(p(400f, 1070f, 0), p(330f, 1068f, 40), p(200f, 1066f, 90))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickLeft(32)), classify(space, left, noPad))
        val up = path(p(300f, 1100f, 0), p(300f, 1060f, 30), p(300f, 1004f, 80))
        assertIs<GestureEvent.Tap>(classify(space, up, noPad).single())
    }

    @Test fun keyTouchSupportDefaults() {
        assertEquals(FlickDir.entries.toSet(), letter.supportedFlicks)
        assertEquals(setOf(FlickDir.LEFT, FlickDir.RIGHT), space.supportedFlicks)
        assertEquals(emptySet(), delete.supportedFlicks)
        assertEquals(emptySet(), other.supportedFlicks)
        assertEquals(setOf(FlickDir.DOWN), KeyTouch(1, KeyRect(0f, 0f, 1f, 1f), KeyType.OTHER, isLayerSwitch = true).supportedFlicks)
        assertEquals(setOf(FlickDir.UP), KeyTouch(1, KeyRect(0f, 0f, 1f, 1f), KeyType.OTHER, flicks = setOf(FlickDir.UP)).supportedFlicks)
    }

    @Test fun nonFiniteCoordinatesAreIgnored() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        assertEquals(emptyList(), c.onMove(Float.NaN, 1070f, 10))
        assertEquals(emptyList(), c.onMove(150f, Float.POSITIVE_INFINITY, 20))
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
        assertEquals(listOf<GestureEvent>(GestureEvent.Tap(7, 150f, 1070f)), c.onUp(150f, 1070f, 60))
    }

    @Test fun nonFiniteCoordinatesDoNotBreakTheTrackpad() {
        val c = GestureClassifier()
        c.onDown(300f, 1070f, 0, space)
        c.onMove(380f, 1070f, 100) // starts the trackpad
        assertEquals(GestureClassifier.Phase.TRACKPAD, c.phase)
        assertEquals(emptyList(), c.onMove(Float.NaN, Float.NaN, 120))
        val after = c.onMove(450f, 1070f, 200)
        assertTrue(after.all { it is GestureEvent.TrackpadMove }, after.toString())
        assertTrue(c.onUp(450f, 1070f, 220).any { it == GestureEvent.TrackpadEnd })
    }

    @Test fun emptyResultsAreSharedNotAllocated() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        val a = c.onMove(151f, 1070f, 10)
        val b = c.onMove(152f, 1070f, 20)
        assertTrue(a.isEmpty() && b.isEmpty())
        assertTrue(a === b, "empty results should be the shared emptyList()")
    }

    @Test fun letterFlickWaitsForLiftBecauseItMayBecomeSwipeTyping() {
        val c = GestureClassifier()
        c.onDown(150f, 1100f, 0, letter)
        assertEquals(emptyList(), c.onMove(150f, 965f, 60))
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(7)), c.onUp(150f, 960f, 80))
    }

    @Test fun letterFlickWithSwipeTypingOffCommitsEarly() {
        // a flick down from a letter is decided as soon as its distance is reached
        val c = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        c.onDown(150f, 1030f, 0, letter)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickDown(7)), c.onMove(150f, 1125f, 60))
    }

    @Test fun flickUpFromALetterAlwaysWaitsForTheLiftEvenWithSwipeTypingOff() {
        // the finger may still slide back (the cue is shown while it is down), so nothing is inserted before the lift
        val c = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        c.onDown(150f, 1100f, 0, letter)
        assertEquals(emptyList(), c.onMove(150f, 965f, 60))
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(7)), c.onUp(150f, 960f, 80))
    }

    // ---- swipe typing --------------------------------------------------------------------------------------------

    @Test fun swipeTypingDecidedWhileMoving() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        assertEquals(emptyList(), c.onMove(200f, 1075f, 30))
        assertEquals(emptyList(), c.onMove(250f, 1080f, 60))
        assertEquals(emptyList(), c.onMove(330f, 1060f, 90))
        assertEquals(emptyList(), c.onMove(400f, 1040f, 120)) // path ~ 255, still short of 280
        val all = c.onMove(440f, 1040f, 140)
        assertEquals(listOf<GestureEvent>(GestureEvent.SwipeTypingCandidate(7, 150f, 1070f, 0)), all)
        assertEquals(GestureClassifier.Phase.SWIPE_TYPING, c.phase)
        assertEquals(emptyList(), c.onMove(480f, 1030f, 150))
        assertEquals(emptyList(), c.onUp(500f, 1030f, 170))
    }

    @Test fun upThenSideways_aToQThenOn_isSwipeTypingNotFlick() {
        // one key up (a flick shape) and then it continues to the right across keys
        val c = GestureClassifier()
        c.onDown(150f, 1100f, 0, letter)
        assertEquals(emptyList(), c.onMove(150f, 1040f, 40))
        assertEquals(emptyList(), c.onMove(152f, 1000f, 70))
        val ev = c.onMove(230f, 990f, 110) + c.onMove(320f, 985f, 150) + c.onMove(420f, 985f, 200)
        assertTrue(ev.any { it is GestureEvent.SwipeTypingCandidate }, ev.toString())
    }

    @Test fun slowSlideOffTheKeyIsSwipeTyping() {
        val c = GestureClassifier()
        c.onDown(190f, 1070f, 0, letter)
        // moving (so no long press), but slowly: 100 px in 300 ms, 90 px beyond the key edge
        val ev = c.onMove(230f, 1070f, 100) + c.onMove(260f, 1070f, 200) + c.onMove(290f, 1070f, 300)
        assertTrue(ev.single() is GestureEvent.SwipeTypingCandidate, ev.toString())
    }

    @Test fun swipeTypingOffMeansLongStrokeIsATap() {
        val ev = path(p(150f, 1070f, 0), p(250f, 1075f, 100), p(350f, 1080f, 200), p(450f, 1060f, 300), p(500f, 1050f, 360))
        val out = classify(letter, ev, GestureSettings(swipeTypingEnabled = false))
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun swipeTypingNeverStartsOnNonLetterKeys() {
        val ev = path(p(150f, 1070f, 0), p(250f, 1075f, 100), p(350f, 1080f, 200), p(450f, 1060f, 300), p(500f, 1050f, 360))
        assertTrue(classify(other, ev).none { it is GestureEvent.SwipeTypingCandidate })
    }

    // ---- trackpad ------------------------------------------------------------------------------------------------

    @Test fun spaceDragStartsTrackpadImmediately() {
        val c = GestureClassifier()
        c.onDown(300f, 1070f, 0, space)
        assertEquals(emptyList(), c.onMove(320f, 1070f, 50)) // 20 px < 70
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadStart(32)), c.onMove(380f, 1070f, 100)) // 80 px
        assertEquals(GestureClassifier.Phase.TRACKPAD, c.phase)
        // step = 49 px; slow movement (no acceleration)
        val m = c.onMove(478f, 1070f, 600) // 98 px in 500 ms -> exactly 2 chars
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadMove(2, 0)), m)
        val back = c.onMove(429f, 1070f, 1100) // -49 px -> -1
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadMove(-1, 0)), back)
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadEnd), c.onUp(429f, 1070f, 1200))
        assertEquals(GestureClassifier.Phase.IDLE, c.phase)
    }

    @Test fun trackpadKeepsFractionalRemainder() {
        val c = GestureClassifier()
        c.onDown(300f, 1070f, 0, space)
        c.onMove(380f, 1070f, 100)
        var total = 0
        var x = 380f
        repeat(10) { // ten slow 10 px moves = 100 px = 2.04 characters
            x += 10f
            val ev = c.onMove(x, 1070f, 200L + it * 300L)
            total += ev.filterIsInstance<GestureEvent.TrackpadMove>().sumOf { m -> m.dxSteps }
        }
        assertEquals(2, total)
    }

    @Test fun trackpadVerticalMovesByLines() {
        val c = GestureClassifier()
        c.onDown(300f, 1070f, 0, space)
        c.onMove(300f, 1150f, 100) // 80 px: starts trackpad
        val ev = c.onMove(300f, 1290f, 900) // 140 px = 1 line
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadMove(0, 1)), ev)
        val up = c.onMove(300f, 1150f, 1700) // -140 px
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadMove(0, -1)), up)
    }

    @Test fun fastTrackpadDragIsAccelerated() {
        fun total(durationPerStep: Long): Int {
            val c = GestureClassifier()
            c.onDown(300f, 1070f, 0, space)
            c.onMove(380f, 1070f, 100)
            var x = 380f
            var t = 100L
            var sum = 0
            repeat(20) {
                x += 20f
                t += durationPerStep
                sum += c.onMove(x, 1070f, t).filterIsInstance<GestureEvent.TrackpadMove>().sumOf { it.dxSteps }
            }
            return sum
        }
        val slow = total(200) // 100 px/s
        val fast = total(8) // 2500 px/s = 17.9 H/s
        assertTrue(fast > slow * 2, "slow=$slow fast=$fast")
        assertEquals(8, slow) // 400 px / 49 px
    }

    @Test fun accelerationCanBeSwitchedOff() {
        val c = GestureClassifier(GestureSettings(trackpadMaxGain = 1f))
        c.onDown(300f, 1070f, 0, space)
        c.onMove(380f, 1070f, 100)
        var sum = 0
        var x = 380f
        var t = 100L
        repeat(20) { x += 20f; t += 8; sum += c.onMove(x, 1070f, t).filterIsInstance<GestureEvent.TrackpadMove>().sumOf { it.dxSteps } }
        assertEquals(8, sum)
    }

    @Test fun spaceTapIsATap() {
        val out = classify(space, path(p(300f, 1070f, 0), p(305f, 1075f, 40), p(310f, 1078f, 90)))
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun spaceFlickWorksWhenTrackpadIsOff() {
        val ev = path(p(450f, 1070f, 0), p(380f, 1068f, 40), p(280f, 1066f, 90), p(270f, 1066f, 110))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickLeft(32)), classify(space, ev, GestureSettings(spaceTrackpadEnabled = false)))
        assertTrue(classify(space, ev).first() is GestureEvent.TrackpadStart)
    }

    @Test fun longPressThenDragStartsTrackpadOnAnyKey() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        assertEquals(300L, c.nextTimerMillis())
        assertEquals(emptyList(), c.onMove(151f, 1071f, 100))
        assertEquals(emptyList(), c.onTime(300)) // armed, popup-less letter: no LongPress event
        assertNull(c.nextTimerMillis())
        assertEquals(emptyList(), c.onMove(160f, 1071f, 350)) // 10 px < 49
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadStart(7)), c.onMove(215f, 1071f, 400))
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadMove(1, 0)), c.onMove(264f, 1071f, 900))
        assertEquals(listOf<GestureEvent>(GestureEvent.TrackpadEnd), c.onUp(264f, 1071f, 950))
    }

    @Test fun longPressDragWorksWithNoSamplesWhileStill() {
        // Android sends no events while the finger is perfectly still; replay() fires the timer like the app must
        val ev = path(p(150f, 1070f, 0), p(150f, 1070f, 600), p(230f, 1070f, 700), p(300f, 1070f, 1200))
        val out = classify(letter, ev)
        assertTrue(out.first() is GestureEvent.TrackpadStart, out.toString())
    }

    @Test fun longPressTrackpadCanBeDisabled() {
        val ev = path(p(150f, 1070f, 0), p(150f, 1070f, 600), p(230f, 1070f, 700), p(235f, 1070f, 720))
        val off = GestureSettings(longPressTrackpadEnabled = false)
        // a plain letter has no long-press meaning: it stays a tap (lift commits the key)
        assertIs<GestureEvent.Tap>(classify(letter, ev, off).first())
        // a key with a popup still reports the long press
        assertEquals(GestureEvent.LongPress(10), classify(popup, ev, off).first())
    }

    @Test fun movingBeforeLongPressTimeNeverArmsTrackpad() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        c.onMove(190f, 1070f, 100) // 40 px, still < slop, but then...
        c.onMove(150f, 1070f, 150)
        c.onMove(120f, 1070f, 200) // maxDist 40 px <= 42
        c.onMove(190f, 1100f, 250) // beyond slop (maxDist now ~ 50)
        assertEquals(emptyList(), c.onTime(300))
        assertEquals(emptyList(), c.onMove(150f, 1070f, 400))
        val out = c.onUp(150f, 1070f, 500)
        assertIs<GestureEvent.Tap>(out.single())
    }

    // ---- long press ----------------------------------------------------------------------------------------------

    @Test fun longPressOnPopupKey() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, popup)
        assertEquals(listOf<GestureEvent>(GestureEvent.LongPress(10)), c.onTime(300))
        assertEquals(GestureClassifier.Phase.RESOLVED, c.phase)
        assertEquals(emptyList(), c.onMove(150f, 1000f, 500)) // popup selection is the app's job
        assertEquals(emptyList(), c.onUp(150f, 1000f, 600))
    }

    @Test fun longPressOnDeleteStartsRepeat() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, delete)
        assertEquals(listOf<GestureEvent>(GestureEvent.LongPress(8)), c.onTime(300))
    }

    @Test fun timerIsNotNeededAfterDecision() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        assertEquals(300L, c.nextTimerMillis())
        c.onUp(150f, 1070f, 80)
        assertNull(c.nextTimerMillis())
        assertEquals(emptyList(), c.onTime(400))
    }

    // ---- lifecycle / settings ------------------------------------------------------------------------------------

    @Test fun cancelDuringTrackpadEndsItThenCancels() {
        val c = GestureClassifier()
        c.onDown(300f, 1070f, 0, space)
        c.onMove(380f, 1070f, 100)
        assertEquals(listOf(GestureEvent.TrackpadEnd, GestureEvent.Cancelled), c.onCancel())
        assertEquals(GestureClassifier.Phase.IDLE, c.phase)
        assertEquals(emptyList(), c.onCancel())
    }

    @Test fun newDownWhileActiveCancelsThePreviousStroke() {
        val c = GestureClassifier()
        c.onDown(150f, 1070f, 0, letter)
        assertEquals(listOf<GestureEvent>(GestureEvent.Cancelled), c.onDown(160f, 1070f, 50, other))
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
    }

    @Test fun eventsWithoutDownAreIgnored() {
        val c = GestureClassifier()
        assertEquals(emptyList(), c.onMove(1f, 1f, 1))
        assertEquals(emptyList(), c.onUp(1f, 1f, 2))
    }

    @Test fun sensitivityLowersFlickDistance() {
        val ev = path(p(150f, 1030f, 0), p(150f, 1065f, 30), p(150f, 1100f, 60)) // 70 px down
        assertIs<GestureEvent.Tap>(classify(letter, ev).single())
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickDown(7)), classify(letter, ev, GestureSettings(sensitivity = 1.5f)))
    }

    @Test fun smallKeysUseTheDensityBasedSlop() {
        // key only 20 px tall: 0.3 H = 6 px but minimum slop is 3 dp * 3 = 9 px, so 8 px of jitter is still a tap
        val tiny = KeyTouch(1, KeyRect(0f, 0f, 20f, 20f), KeyType.LETTER)
        val ev = path(p(10f, 10f, 0), p(18f, 10f, 30), p(10f, 10f, 60))
        assertIs<GestureEvent.Tap>(classify(tiny, ev, GestureSettings(density = 3f)).single())
    }

    @Test fun decisionsAreDeterministic() {
        val g = StrokeGenerator(99)
        val strokes = List(50) { g.flick(GestureKind.FLICK_UP) } + List(50) { g.swipeTyping() } + List(50) { g.tap() }
        for (s in strokes) {
            val a = GestureClassifier().replay(s.key, s.events)
            val b = GestureClassifier().replay(s.key, s.events)
            assertEquals(a, b)
        }
    }

    @Test fun reusableAfterEachStroke() {
        val c = GestureClassifier()
        repeat(3) {
            c.onDown(150f, 1100f, it * 1000L, letter)
            c.onMove(150f, 1040f, it * 1000L + 30)
            val out = c.onUp(150f, 970f, it * 1000L + 80)
            assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(7)), out)
        }
    }

    @Test fun kindsMapOneToOne() {
        assertEquals(GestureKind.TAP, GestureEvent.Tap(1, 0f, 0f).kind)
        assertEquals(GestureKind.TRACKPAD, GestureEvent.TrackpadMove(1, 0).kind)
        assertEquals(GestureKind.CANCELLED, GestureEvent.Cancelled.kind)
        assertEquals(GestureKind.SWIPE_TYPING, GestureEvent.SwipeTypingCandidate(1, 0f, 0f, 0).kind)
    }
}
