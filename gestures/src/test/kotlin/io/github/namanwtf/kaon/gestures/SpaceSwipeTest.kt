package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The space bar read twice: a quick straight swipe changes the language, a drag that goes on moves the caret.
 * Key: x 100..500, y 1000..1140 (H = 140): trackpad start = 70 px, slop = 42, swipe minimum = max(28 dp, 1.5 slop, trackpad start) = 70 px
 * at density 1. The arbitration is by time: a stroke younger than 200 ms does not start the trackpad, so its lift decides.
 */
class SpaceSwipeTest {
    private val space = KeyTouch(32, KeyRect(100f, 1000f, 500f, 1140f), KeyType.SPACE)
    private val on = GestureSettings(spaceSwipeEnabled = true)

    private fun path(vararg p: Triple<Float, Float, Long>): List<PointerEvent> = p.mapIndexed { i, (x, y, t) ->
        PointerEvent(if (i == 0) PointerAction.DOWN else if (i == p.size - 1) PointerAction.UP else PointerAction.MOVE, x, y, t)
    }

    private fun p(x: Float, y: Float, t: Long) = Triple(x, y, t)

    private fun classify(events: List<PointerEvent>, s: GestureSettings = on) = GestureClassifier(s).replay(space, events)

    @Test fun aQuickSwipeRightIsNextLanguage() {
        val out = classify(path(p(300f, 1070f, 0), p(340f, 1072f, 30), p(400f, 1074f, 60), p(430f, 1075f, 90)))
        assertEquals(listOf<GestureEvent>(GestureEvent.SpaceSwipe(32, forward = true)), out)
    }

    @Test fun aQuickSwipeLeftIsThePreviousLanguage() {
        val out = classify(path(p(300f, 1070f, 0), p(260f, 1068f, 30), p(200f, 1066f, 60), p(170f, 1066f, 80)))
        assertEquals(listOf<GestureEvent>(GestureEvent.SpaceSwipe(32, forward = false)), out)
    }

    @Test fun theTrackpadDoesNotStartWhileTheStrokeIsStillYoung() {
        val c = GestureClassifier(on)
        c.onDown(300f, 1070f, 0, space)
        assertEquals(emptyList(), c.onMove(380f, 1070f, 60)) // 80 px: far enough for a trackpad, but only 60 ms old
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
    }

    @Test fun aSwipeAlsoWorksWhenTheTrackpadIsOff() {
        val s = on.copy(spaceTrackpadEnabled = false)
        val out = classify(path(p(300f, 1070f, 0), p(380f, 1070f, 50), p(430f, 1070f, 90)), s)
        assertEquals(listOf<GestureEvent>(GestureEvent.SpaceSwipe(32, forward = true)), out)
    }

    @Test fun aStrokeStillDownAfterTheDecisionTimeIsATrackpadDrag() {
        // the same distance as a swipe, but the finger keeps moving: at 200 ms the trackpad starts, no language change
        val out = classify(path(p(300f, 1070f, 0), p(380f, 1070f, 60), p(420f, 1070f, 210), p(470f, 1070f, 260), p(470f, 1070f, 300)))
        assertTrue(out.first() is GestureEvent.TrackpadStart, "$out")
        assertTrue(out.none { it is GestureEvent.SpaceSwipe })
        assertTrue(out.last() === GestureEvent.TrackpadEnd)
    }

    @Test fun aSlowDragIsATrackpadDragExactlyAsBefore() {
        val with = classify(path(p(300f, 1070f, 0), p(330f, 1070f, 150), p(390f, 1070f, 300), p(450f, 1070f, 450), p(450f, 1070f, 480)))
        val without = classify(path(p(300f, 1070f, 0), p(330f, 1070f, 150), p(390f, 1070f, 300), p(450f, 1070f, 450), p(450f, 1070f, 480)), GestureSettings())
        assertEquals(without, with)
        assertTrue(with.first() is GestureEvent.TrackpadStart)
    }

    @Test fun aSlantedQuickStrokeIsNotASwipe() {
        // 90 px right but 90 px down: the straightness 1.2 is not met; it ends as the short trackpad drag it always was
        val out = classify(path(p(300f, 1000f, 0), p(340f, 1040f, 40), p(390f, 1090f, 90)))
        assertEquals(listOf(GestureEvent.TrackpadStart(32), GestureEvent.TrackpadEnd), out)
    }

    @Test fun aShortQuickStrokeIsATap() {
        val out = classify(path(p(300f, 1070f, 0), p(320f, 1070f, 30), p(345f, 1070f, 60))) // 45 px
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun withTheSwitchOffTheTrackpadStartsAtOnce() {
        val out = classify(path(p(300f, 1070f, 0), p(380f, 1070f, 60), p(430f, 1070f, 90)), GestureSettings())
        assertTrue(out.first() is GestureEvent.TrackpadStart)
        assertTrue(out.none { it is GestureEvent.SpaceSwipe })
    }

    @Test fun aVerySlowStrokeIsNeverASwipe() {
        // trackpad off, so nothing else claims it: 700 ms is too long for a swipe, it is a tap on the space bar
        val s = on.copy(spaceTrackpadEnabled = false, longPressTrackpadEnabled = false)
        val out = classify(path(p(300f, 1070f, 0), p(360f, 1070f, 300), p(420f, 1070f, 700)), s)
        assertIs<GestureEvent.Tap>(out.single())
    }

    @Test fun theSwipeSupersedesTheSpaceBarFlicks() {
        // trackpad off and swipe left deletes: a swipe along the space bar changes language, it does not delete a word
        val s = on.copy(spaceTrackpadEnabled = false, flickLeftEnabled = true)
        val out = classify(path(p(300f, 1070f, 0), p(240f, 1070f, 40), p(180f, 1070f, 80)), s)
        assertIs<GestureEvent.SpaceSwipe>(out.single())
    }

    @Test fun otherKeysNeverSwipeLanguages() {
        val letter = KeyTouch(7, KeyRect(100f, 1000f, 200f, 1140f), KeyType.LETTER)
        val out = GestureClassifier(on.copy(flickLeftEnabled = false)).replay(letter, path(p(190f, 1070f, 0), p(130f, 1070f, 40), p(40f, 1070f, 80)))
        assertTrue(out.none { it is GestureEvent.SpaceSwipe })
    }

    @Test fun aSecondDownCancelsTheUndecidedStroke() {
        val c = GestureClassifier(on)
        c.onDown(300f, 1070f, 0, space)
        c.onMove(380f, 1070f, 60)
        assertEquals(listOf<GestureEvent>(GestureEvent.Cancelled), c.onCancel())
    }

    // ---- sensitivity ----

    @Test fun firmNeedsALongerSwipeAndLightAShorterOne() {
        val ninety = path(p(300f, 1070f, 0), p(345f, 1070f, 40), p(390f, 1070f, 80)) // 90 px
        assertIs<GestureEvent.SpaceSwipe>(classify(ninety, on).single())
        // firm 0.75: minimum 70 / 0.75 = 93 px, the same stroke is now a short drag that ends as a tap-sized trackpad drag
        val firm = classify(ninety, on.copy(sensitivity = 0.75f))
        assertTrue(firm.none { it is GestureEvent.SpaceSwipe }, "$firm")
        // light 1.3: the minimum falls from 70 px to 1.5 slop = 63 px
        val short = path(p(300f, 1070f, 0), p(330f, 1070f, 30), p(366f, 1070f, 60)) // 66 px
        assertTrue(classify(short, on).single() is GestureEvent.Tap)
        assertIs<GestureEvent.SpaceSwipe>(classify(short, on.copy(sensitivity = 1.3f)).single())
    }

    @Test fun sensitivityDoesNotChangeHowFastTheCaretMoves() {
        fun steps(sens: Float): Int {
            val out = classify(
                path(p(200f, 1070f, 0), p(300f, 1070f, 300), p(400f, 1070f, 500), p(500f, 1070f, 700)),
                GestureSettings(sensitivity = sens, trackpadMaxGain = 1f),
            )
            return out.filterIsInstance<GestureEvent.TrackpadMove>().sumOf { it.dxSteps }
        }
        assertEquals(steps(1f), steps(0.75f))
        assertEquals(steps(1f), steps(1.3f))
    }
}
