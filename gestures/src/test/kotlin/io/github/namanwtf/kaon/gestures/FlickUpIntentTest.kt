package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Flick up inserts a word, so slow drags and drift must never insert one, while everything that was a flick before still is.
 * Synthetic traces (px = dp, density 1) on a key 40 wide and 48 tall, the size of a phone key. At Normal, the rules flick up
 * has always had: at least 0.6 H = 28.8 upward, reached within 250 ms (or 1.3 H within 480 ms), at most 35 degrees off the
 * vertical, straightness 0.75, at most 2 H of path, decided at the lift, total time at most 700 ms. Light and Firm are
 * looser and stricter profiles of the same rules.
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
        assertIs<GestureEvent.Tap>(classify(up(22f, 60)).single()) // a quick 22 px: still under 0.6 H
        assertIs<GestureEvent.Tap>(classify(up(27f, 80)).single()) // just under 28.8
    }

    @Test fun aRealFlickIsAFlick() {
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(60f, 90)))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(up(34f, 110))) // 0.7 H: what has always been enough
    }

    @Test fun aSlowDragUpIsNeverAFlick() {
        assertNoFlick(classify(up(45f, 600)), "gentle drag, 45 px in 600 ms")
        assertNoFlick(classify(up(70f, 700)), "70 px in 700 ms")
        assertNoFlick(classify(up(50f, 500)), "50 px in 500 ms is too slow")
    }

    @Test fun aSlowDragOutThroughTheStripNeverInsertsAnything() {
        assertNoFlick(classify(up(160f, 1500)), "slow drag out of the keyboard")
        assertNoFlick(classify(up(160f, 1500), GestureSettings()), "slow drag out of the keyboard, swipe typing on")
    }

    @Test fun aFlickThatKeepsDriftingUpAndOutIsNotAFlick() {
        // 45 px in 100 ms (would qualify), then the finger keeps going slowly up to 140 px and lifts after 900 ms: far too long
        val ev = path(
            p(120f, 1030f, 0), p(120f, 1000f, 60), p(120f, 985f, 100), p(120f, 975f, 300), p(120f, 950f, 500),
            p(120f, 920f, 700), p(120f, 890f, 900),
        )
        assertNoFlick(classify(ev), "fast start, then a slow drift out (over the 700 ms of the whole stroke)")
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
        // flick up 60 px in 90 ms, then rest 450 ms looking at the word that is shown, then lift
        val ev = up(60f, 90).dropLast(1) + PointerEvent(PointerAction.UP, 120f, 970f, 540)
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
        assertEquals(FlickDir.UP, c.pendingFlick(), "pushed up again: the cue comes back")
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

    @Test fun aSecondFingerCommitsOnlyAFlickUp() {
        // up: already clear, so it is kept
        val up = GestureClassifier(GestureSettings(swipeTypingEnabled = false))
        up.onDown(120f, 1030f, 0, key)
        up.onMove(120f, 985f, 70)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), up.commitPendingFlick())
        // down and left (pending only while swipe typing waits for the lift): the second finger commits nothing, as on main
        for ((x, y) in listOf(120f to 1075f, 75f to 1030f)) {
            val c = GestureClassifier()
            c.onDown(120f, 1030f, 0, key)
            c.onMove(x, y, 60)
            assertEquals(GestureClassifier.Phase.PENDING, c.phase)
            assertEquals(emptyList(), c.commitPendingFlick(), "no event for a stroke that is not a flick up ($x,$y)")
            assertEquals(GestureClassifier.Phase.PENDING, c.phase, "left for the caller to abort")
        }
    }

    @Test fun anArmedFlickThatBecomesALongDragOrADriftIsNoFlickAtTheLift() {
        // quick up 1.2 key heights, then a long way sideways
        val side = up(58f, 80).dropLast(1) + listOf(PointerEvent(PointerAction.MOVE, 120f + 40f, 1030f - 58f, 200), PointerEvent(PointerAction.MOVE, 120f + 90f, 1030f - 58f, 320))
        assertNoFlick(classify(side + PointerEvent(PointerAction.UP, 210f, 972f, 330)), "up then sideways")
        // quick up, then on up to three key heights: since 0.1.7 that is the long flick up toward the suggestion bar (the owner's
        // thumb flick from the bottom rows); before, it was refused for its length. Lifted far too late it is still nothing.
        val long = up(58f, 80).dropLast(1) + listOf(PointerEvent(PointerAction.MOVE, 120f, 1030f - 100f, 300), PointerEvent(PointerAction.MOVE, 120f, 1030f - 150f, 500))
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5, long = true)), classify(long + PointerEvent(PointerAction.UP, 120f, 880f, 510)), "up and on to three key heights")
        assertNoFlick(classify(long + PointerEvent(PointerAction.MOVE, 120f, 880f, 700) + PointerEvent(PointerAction.UP, 120f, 880f, 900)), "the same, lifted after 900 ms")
        assertNoFlick(classify(long + PointerEvent(PointerAction.UP, 120f, 880f, 510), GestureSettings(swipeTypingEnabled = false, flickUpLongMaxTotalMillis = 0)), "without the long flick up (0.1.6)")
        // the same quick up that stays put or recoils slightly is still a flick
        assertEquals(1, classify(up(58f, 80).dropLast(1) + PointerEvent(PointerAction.UP, 120f, 972f + 4f, 400)).count { it is GestureEvent.FlickUp })
    }

    // ---- sensitivity ----

    private fun at(sens: GestureSensitivity) = sens.applyTo(GestureSettings(swipeTypingEnabled = false))

    @Test fun lightNeedsAShorterAndFirmALongerFlickUp() {
        val short = up(24f, 70) // 0.5 H
        assertNoFlick(classify(short), "24 px at Normal")
        assertIs<GestureEvent.FlickUp>(classify(short, at(GestureSensitivity.LIGHT)).single())
        assertNoFlick(classify(short, at(GestureSensitivity.FIRM)), "24 px at Firm")
        val medium = up(34f, 90) // 0.7 H
        assertIs<GestureEvent.FlickUp>(classify(medium).single())
        assertNoFlick(classify(medium, at(GestureSensitivity.FIRM)), "34 px at Firm (needs 0.85 H = 40.8 and 36)")
        val long = up(50f, 90)
        for (s in GestureSensitivity.entries) assertIs<GestureEvent.FlickUp>(classify(long, at(s)).single(), s.name)
    }

    @Test fun firmKeepsTheCarefulRules() {
        // straightness 0.85 and 1.7 H of path: a wobbly stroke that Normal accepts is refused at Firm
        val wobbly = path(p(120f, 1030f, 0), p(108f, 1010f, 40), p(130f, 990f, 80), p(112f, 975f, 120), p(120f, 960f, 160))
        assertIs<GestureEvent.FlickUp>(classify(wobbly).single())
        assertNoFlick(classify(wobbly, at(GestureSensitivity.FIRM)), "wobbly stroke at Firm")
    }

    @Test fun aRecoilAtTheLiftNeverCancelsAFlick() {
        for (recoil in listOf(0.03f, 0.06f, 0.10f)) {
            val peak = 40f
            val ev = up(peak, 100).dropLast(1) + List(4) { k ->
                PointerEvent(if (k == 3) PointerAction.UP else PointerAction.MOVE, 120f + k * 1.5f, 1030f - peak + peak * recoil * (k + 1) / 4f, 110L + k * 15)
            }
            assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), classify(ev), "recoil ${recoil * 100}%")
        }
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
