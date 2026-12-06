package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Flick up inserts a word, so it must only fire for a clearly intended flick. Synthetic traces (px = dp, density 1) on a key
 * 40 wide and 48 tall, the size of a phone key. At Normal: at least max(0.85 H = 40.8, 36 dp) upward, reached within 250 ms (or 1.3 H within 480 ms),
 * at most 35 degrees off the vertical, straightness 0.85, at most 1.7 H of path, decided at the lift.
 */
class FlickUpIntentTest {
    private val key = KeyTouch(5, KeyRect(100f, 1000f, 140f, 1048f), KeyType.LETTER)

    private fun path(vararg p: Triple<Float, Float, Long>): List<PointerEvent> = p.mapIndexed { i, (x, y, t) ->
        PointerEvent(if (i == 0) PointerAction.DOWN else if (i == p.size - 1) PointerAction.UP else PointerAction.MOVE, x, y, t)
    }

    private fun p(x: Float, y: Float, t: Long) = Triple(x, y, t)

    private fun classify(events: List<PointerEvent>, s: GestureSettings = GestureSettings(swipeTypingEnabled = false)) =
        GestureClassifier(s).replay(key, events)

    private fun assertNoFlick(out: List<GestureEvent>, what: String) =
        assertTrue(out.none { it is GestureEvent.FlickUp }, "$what: $out")

    /** A straight upward stroke of [px] over [ms], sampled every 10 ms with a smooth ease-in/out. */
    private fun up(px: Float, ms: Long, dx: Float = 0f, startY: Float = 1030f): List<PointerEvent> {
        val n = (ms / 10).toInt().coerceAtLeast(2)
        return List(n + 1) { i ->
            val u = i.toFloat() / n
            val m = u * u * (3 - 2 * u)
            PointerEvent(
                if (i == 0) PointerAction.DOWN else if (i == n) PointerAction.UP else PointerAction.MOVE,
                120f + dx * m, startY - px * m, i * ms / n,
            )
        }
    }

    @Test fun aTapWithALittleSlideUpIsATap() {
        assertIs<GestureEvent.Tap>(classify(up(12f, 70)).single())
        assertIs<GestureEvent.Tap>(classify(up(25f, 60)).single()) // a quick 25 px: still under 36 dp
        assertIs<GestureEvent.Tap>(classify(up(34f, 80)).single()) // just under the floor
    }

    @Test fun aRealFlickIsAFlick() {
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(60f, 90)))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(48f, 110))) // the shortest comfortable flick
    }

    @Test fun aSlowDragUpIsNeverAFlick() {
        assertNoFlick(classify(up(45f, 400)), "gentle drag, 45 px in 400 ms")
        assertNoFlick(classify(up(70f, 700)), "70 px in 700 ms")
        assertNoFlick(classify(up(50f, 360)), "50 px in 360 ms is still too slow")
    }

    @Test fun aSlowDragOutThroughTheStripNeverInsertsAnything() {
        assertNoFlick(classify(up(160f, 1500)), "slow drag out of the keyboard")
        assertNoFlick(classify(up(160f, 1500), GestureSettings()), "slow drag out of the keyboard, swipe typing on")
    }

    @Test fun aFlickThatKeepsDriftingUpAndOutIsNotAFlick() {
        // 45 px in 100 ms (would qualify), then the finger keeps going slowly up to 140 px: longer than 1.7 key heights of path
        val ev = path(
            p(120f, 1030f, 0), p(120f, 1000f, 60), p(120f, 985f, 100), p(120f, 975f, 300), p(120f, 950f, 500),
            p(120f, 920f, 700), p(120f, 890f, 900),
        )
        assertNoFlick(classify(ev), "fast start, then a slow drift out")
    }

    @Test fun aDiagonalStrokeIsNotAFlickUp() {
        assertNoFlick(classify(up(60f, 90, dx = 55f)), "45 degrees")
        assertNoFlick(classify(up(60f, 90, dx = 50f)), "40 degrees")
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(60f, 90, dx = 40f))) // 34 degrees: drift into the next key is fine
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(60f, 90, dx = 20f))) // 18 degrees is fine
    }

    @Test fun aCurvedStrokeIsNotAFlickUp() {
        val ev = path(p(120f, 1030f, 0), p(100f, 1015f, 40), p(112f, 995f, 80), p(135f, 980f, 120), p(120f, 975f, 160))
        assertNoFlick(classify(ev), "curved")
    }

    @Test fun theFingerMayRestOnTheCueAndStillInsert() {
        // flick up 60 px in 90 ms, then rest 800 ms looking at the word that is shown, then lift
        val ev = up(60f, 90).dropLast(1) + PointerEvent(PointerAction.UP, 120f, 970f, 900)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(ev))
    }

    @Test fun slidingBackBeforeTheLiftCancelsTheInsert() {
        val ev = up(60f, 90).dropLast(1) + PointerEvent(PointerAction.MOVE, 120f, 1000f, 300) +
            PointerEvent(PointerAction.UP, 120f, 1026f, 380)
        assertNoFlick(classify(ev), "slid back")
    }

    @Test fun nothingIsInsertedBeforeTheLift() {
        val c = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        c.onDown(120f, 1030f, 0, key)
        assertEquals(emptyList(), c.onMove(120f, 990f, 50))
        assertEquals(emptyList(), c.onMove(120f, 960f, 90))
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
    }

    @Test fun pendingFlickTellsWhenALiftWouldInsert() {
        val c = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        c.onDown(120f, 1030f, 0, key)
        c.onMove(120f, 1020f, 30)
        assertNull(c.pendingFlick(), "10 px")
        c.onMove(120f, 985f, 70)
        assertEquals(FlickDir.UP, c.pendingFlick(), "45 px in 70 ms")
        c.onMove(120f, 1005f, 200)
        assertNull(c.pendingFlick(), "slid back: the cue goes away")
        c.onMove(120f, 980f, 260)
        // wiggling up and down spends the path allowance (1.7 key heights): not armed again
        assertNull(c.pendingFlick())
    }

    @Test fun pendingFlickNeverArmsForASlowDrag() {
        val c = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        c.onDown(120f, 1030f, 0, key)
        var t = 0L
        var y = 1030f
        while (y > 900f) {
            t += 20; y -= 2f
            c.onMove(120f, y, t)
            assertNull(c.pendingFlick(), "slow drag at y=$y t=$t")
        }
    }

    @Test fun pendingFlickIsNullWithoutATouchAndNamesOtherDirections() {
        val c = GestureClassifier()
        assertNull(c.pendingFlick())
        c.onDown(120f, 1000f, 0, key)
        c.onMove(120f, 1045f, 60)
        assertEquals(FlickDir.DOWN, c.pendingFlick())
        c.onCancel()
        assertNull(c.pendingFlick())
    }

    // ---- sensitivity ----

    @Test fun lightNeedsAShorterAndFirmALongerFlickUp() {
        val stroke = up(36f, 80)
        assertNoFlick(classify(stroke), "36 px at Normal")
        assertIs<GestureEvent.FlickUp>(classify(stroke, GestureSettings(swipeTypingEnabled = false, sensitivity = 1.3f)).single())
        val fifty = up(50f, 90)
        assertIs<GestureEvent.FlickUp>(classify(fifty).single())
        assertNoFlick(classify(fifty, GestureSettings(swipeTypingEnabled = false, sensitivity = 0.75f)), "50 px at Firm (needs 54)")
    }

    // ---- populations ----

    @Test fun noUpwardDriftOfAnyKindInsertsAWord() {
        for (hard in listOf(false, true)) {
            val g = StrokeGenerator(if (hard) 11 else 12, hard)
            var flicks = 0
            val n = 4000
            repeat(n) {
                val s = g.upwardDrift(g.letterKey())
                for (swipe in listOf(false, true)) {
                    val out = GestureClassifier(GestureSettings(swipeTypingEnabled = swipe)).replay(s.key, s.events)
                    if (out.any { it is GestureEvent.FlickUp }) flicks++
                }
            }
            assertEquals(0, flicks, "upward drift read as a flick (hard=$hard) in $flicks of ${2 * n}")
        }
    }

    @Test fun deliberateFlicksAreStillRecognised() {
        val g = StrokeGenerator(13)
        val n = 1000
        val ok = (0 until n).count { i ->
            val s = g.flick(GestureKind.FLICK_UP)
            GestureClassifier(GestureSettings(swipeTypingEnabled = i % 2 == 0)).replay(s.key, s.events).any { it is GestureEvent.FlickUp }
        }
        assertTrue(ok >= 0.97 * n, "flick up recall $ok / $n")
    }

    @Test fun ordinaryTapsNeverInsertAWord() {
        val g = StrokeGenerator(14, hard = true)
        repeat(5000) {
            val s = g.tap()
            assertNoFlick(GestureClassifier().replay(s.key, s.events), "tap ${s.note}")
        }
    }
}

/** The flick up of earlier versions stays reachable (Settings, Gestures: "Older, more sensitive flick up"). */
class FlickUpClassicTest {
    private val key = KeyTouch(5, KeyRect(100f, 1000f, 140f, 1048f), KeyType.LETTER)
    private fun stroke(px: Float, ms: Long) = List(6) { i ->
        PointerEvent(if (i == 0) PointerAction.DOWN else if (i == 5) PointerAction.UP else PointerAction.MOVE, 120f, 1030f - px * i / 5f, i * ms / 5)
    }

    @Test fun theOldRulesAcceptAShortQuickSlideTheNewOnesRefuse() {
        val classic = GestureSettings(swipeTypingEnabled = false, flickUpClassic = true)
        val careful = GestureSettings(swipeTypingEnabled = false)
        val ev = stroke(30f, 100) // 0.63 key heights
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), GestureClassifier(classic).replay(key, ev))
        assertTrue(GestureClassifier(careful).replay(key, ev).none { it is GestureEvent.FlickUp })
    }
}
