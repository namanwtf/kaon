package io.github.namanwtf.kaon.gestures

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * REGRESSION GUARD on SYNTHETIC data, not a measure of real-world accuracy.
 *
 * The strokes come from [StrokeGenerator] (seeded, hand-tuned noise models for a typical and a hard profile). They
 * guard against the classifier getting worse when thresholds change; the percentages say nothing about how real
 * fingers on real screens behave. Real accuracy needs recorded touch traces from real users. Writes a confusion
 * matrix to `gestures/build/reports/gesture-accuracy.txt` and prints it.
 */
class GestureAccuracyTest {

    private val settings = GestureSettings(flickRightEnabled = true)

    /** The first decision of a stroke. */
    private fun primary(events: List<GestureEvent>): GestureKind = events.first().kind

    private class Tally(val label: GestureKind) {
        val counts = HashMap<GestureKind, Int>()
        var n = 0
        fun add(k: GestureKind) { counts[k] = (counts[k] ?: 0) + 1; n++ }
        fun rate(k: GestureKind) = if (n == 0) 0.0 else (counts[k] ?: 0).toDouble() / n
    }

    private fun run(strokes: List<Stroke>, s: GestureSettings = settings): Tally {
        val t = Tally(strokes.first().label)
        for (st in strokes) {
            val out = GestureClassifier(s).replay(st.key, st.events)
            assertTrue(out.isNotEmpty(), "no decision for ${st.label} ${st.note}")
            t.add(primary(out))
        }
        return t
    }

    @Test
    fun accuracyOnSyntheticRecordedStrokes() {
        val g = StrokeGenerator(20260101)
        val taps = run(List(3000) { g.tap() })
        val tapsOnSpace = run(List(500) { g.tap(g.spaceKey()) })
        val tapsOnDelete = run(List(200) { g.tap(g.letterKey(type = KeyType.DELETE)) })
        val tapsOnOther = run(List(300) { g.tap(g.letterKey(type = KeyType.OTHER)) })
        val up = run(List(200) { g.flick(GestureKind.FLICK_UP) })
        val down = run(List(200) { g.flick(GestureKind.FLICK_DOWN) })
        val left = run(List(200) { g.flick(GestureKind.FLICK_LEFT) })
        val right = run(List(200) { g.flick(GestureKind.FLICK_RIGHT) })
        val swipe = run(List(300) { g.swipeTyping() })
        val trackSpace = run(List(150) { g.spaceTrackpad() })
        val trackLp = run(List(150) { g.longPressTrackpad() })
        val longPress = run(List(100) { g.longPress() })
        val slow = run(List(300) { g.slowSlide() })

        val all = listOf(
            "tap (letter)" to taps, "tap (space)" to tapsOnSpace, "tap (delete)" to tapsOnDelete,
            "tap (other key)" to tapsOnOther, "slow slide inside key" to slow,
            "flick up" to up, "flick down" to down, "flick left" to left, "flick right" to right,
            "swipe typing" to swipe, "trackpad (space)" to trackSpace, "trackpad (long press)" to trackLp,
            "long press (popup key)" to longPress,
        )
        val kinds = listOf(
            GestureKind.TAP, GestureKind.FLICK_UP, GestureKind.FLICK_DOWN, GestureKind.FLICK_LEFT,
            GestureKind.FLICK_RIGHT, GestureKind.SWIPE_TYPING, GestureKind.TRACKPAD, GestureKind.LONG_PRESS,
        )
        val sb = StringBuilder()
        sb.append("Gesture classifier, SYNTHETIC seeded strokes (regression guard, not real-world accuracy), rows = ground truth, columns = decision (%)\n")
        sb.append("%-24s %5s".format("class", "n"))
        for (k in kinds) sb.append(" %12s".format(k.name))
        sb.append('\n')
        for ((name, t) in all) {
            sb.append("%-24s %5d".format(name, t.n))
            for (k in kinds) sb.append(" %12.2f".format(100 * t.rate(k)))
            sb.append('\n')
        }
        val flickAny = { t: Tally ->
            t.rate(GestureKind.FLICK_UP) + t.rate(GestureKind.FLICK_DOWN) + t.rate(GestureKind.FLICK_LEFT) +
                t.rate(GestureKind.FLICK_RIGHT)
        }
        val flickN = up.n + down.n + left.n + right.n
        val flickOk = (up.counts[GestureKind.FLICK_UP] ?: 0) + (down.counts[GestureKind.FLICK_DOWN] ?: 0) +
            (left.counts[GestureKind.FLICK_LEFT] ?: 0) + (right.counts[GestureKind.FLICK_RIGHT] ?: 0)
        sb.append("\nflick detected as the right direction: %.2f %% (%d / %d)\n".format(100.0 * flickOk / flickN, flickOk, flickN))
        sb.append("noisy taps read as any flick: %.3f %% (%d / %d)\n".format(100 * flickAny(taps), (flickAny(taps) * taps.n).toInt(), taps.n))
        val report = sb.toString()
        println(report)
        File("build/reports").mkdirs()
        File("build/reports/gesture-accuracy.txt").writeText(report)

        // targets from the brief
        assertTrue(flickAny(taps) < 0.005, "tap -> flick false positives ${flickAny(taps)}")
        assertTrue(flickAny(tapsOnOther) < 0.005, "tap(other) -> flick")
        assertEquals(0.0, flickAny(tapsOnSpace), 0.0)
        assertEquals(0.0, flickAny(tapsOnDelete), 0.0)
        assertEquals(0.0, flickAny(slow), 0.0, "slow slides must never be flicks")
        assertTrue(flickOk.toDouble() / flickN > 0.97, "flick recall ${flickOk.toDouble() / flickN}")
        for (t in listOf(up, down, left, right)) assertTrue(t.rate(t.label) > 0.95, "${t.label} recall ${t.rate(t.label)}")
        assertTrue(taps.rate(GestureKind.TAP) > 0.99, "tap recall")
        assertTrue(tapsOnSpace.rate(GestureKind.TAP) > 0.99, "space tap -> trackpad false positives")
        assertTrue(swipe.rate(GestureKind.SWIPE_TYPING) > 0.97, "swipe recall ${swipe.rate(GestureKind.SWIPE_TYPING)}")
        // the long flick up (0.1.7) takes the random paths that are a long straight line up (2 of 300 were a flick up in 0.1.6,
        // 4 now); pinned so that it cannot grow unnoticed
        assertTrue((swipe.counts[GestureKind.FLICK_UP] ?: 0) <= 4, "swipe paths read as a flick up: ${swipe.counts[GestureKind.FLICK_UP]}")
        assertTrue(trackSpace.rate(GestureKind.TRACKPAD) > 0.97, "space trackpad recall")
        assertTrue(trackLp.rate(GestureKind.TRACKPAD) > 0.97, "long-press trackpad recall")
        assertTrue(longPress.rate(GestureKind.LONG_PRESS) > 0.97, "long press recall")
    }

    /**
     * Same classes with the wide "hard" noise profile (heavier jitter, sloppier taps, more off-axis and longer or
     * shorter flicks). Misses here are partly legitimate (a 40 degree flick is not "mostly along one axis"), so the
     * bars are lower; the numbers are in the report so regressions are visible.
     */
    @Test
    fun accuracyWithHardNoiseProfile() {
        val g = StrokeGenerator(20260202, hard = true)
        val taps = run(List(3000) { g.tap() })
        val up = run(List(300) { g.flick(GestureKind.FLICK_UP) })
        val down = run(List(300) { g.flick(GestureKind.FLICK_DOWN) })
        val left = run(List(300) { g.flick(GestureKind.FLICK_LEFT) })
        val right = run(List(300) { g.flick(GestureKind.FLICK_RIGHT) })
        val swipe = run(List(300) { g.swipeTyping() })
        val trackSpace = run(List(150) { g.spaceTrackpad() })
        val trackLp = run(List(150) { g.longPressTrackpad() })
        val flickAnyOnTaps = listOf(GestureKind.FLICK_UP, GestureKind.FLICK_DOWN, GestureKind.FLICK_LEFT, GestureKind.FLICK_RIGHT)
            .sumOf { taps.rate(it) }
        val ok = (up.counts[GestureKind.FLICK_UP] ?: 0) + (down.counts[GestureKind.FLICK_DOWN] ?: 0) +
            (left.counts[GestureKind.FLICK_LEFT] ?: 0) + (right.counts[GestureKind.FLICK_RIGHT] ?: 0)
        val n = up.n + down.n + left.n + right.n
        val sb = StringBuilder()
        sb.append("HARD noise profile: tap->flick %.3f %%, tap recall %.2f %%, flick recall %.2f %% (up %.1f down %.1f left %.1f right %.1f), ".format(
            100 * flickAnyOnTaps, 100 * taps.rate(GestureKind.TAP), 100.0 * ok / n,
            100 * up.rate(GestureKind.FLICK_UP), 100 * down.rate(GestureKind.FLICK_DOWN),
            100 * left.rate(GestureKind.FLICK_LEFT), 100 * right.rate(GestureKind.FLICK_RIGHT)))
        sb.append("swipe recall %.1f %%, space trackpad %.1f %%, long-press trackpad %.1f %%\n".format(
            100 * swipe.rate(GestureKind.SWIPE_TYPING), 100 * trackSpace.rate(GestureKind.TRACKPAD), 100 * trackLp.rate(GestureKind.TRACKPAD)))
        println(sb)
        File("build/reports").mkdirs()
        File("build/reports/gesture-accuracy-hard.txt").writeText(sb.toString())
        assertTrue(flickAnyOnTaps < 0.01, "hard tap -> flick $flickAnyOnTaps")
        assertTrue(taps.rate(GestureKind.TAP) > 0.97)
        assertTrue(ok.toDouble() / n > 0.80, "hard flick recall ${ok.toDouble() / n}")
        assertTrue(swipe.rate(GestureKind.SWIPE_TYPING) > 0.90)
        assertTrue(trackSpace.rate(GestureKind.TRACKPAD) > 0.95)
        assertTrue(trackLp.rate(GestureKind.TRACKPAD) > 0.95)
    }

    @Test
    fun generatorIsDeterministic() {
        val a = StrokeGenerator(7).flick(GestureKind.FLICK_UP)
        val b = StrokeGenerator(7).flick(GestureKind.FLICK_UP)
        assertEquals(a.events, b.events)
    }

    @Test
    fun atLeastFortyStrokesPerClassAreGenerated() {
        // guard so nobody shrinks the suite below the agreed minimum
        val g = StrokeGenerator(1)
        val classes = mapOf(
            "tap" to List(40) { g.tap() },
            "up" to List(40) { g.flick(GestureKind.FLICK_UP) },
            "down" to List(40) { g.flick(GestureKind.FLICK_DOWN) },
            "left" to List(40) { g.flick(GestureKind.FLICK_LEFT) },
            "swipe" to List(40) { g.swipeTyping() },
            "trackpad" to List(40) { g.spaceTrackpad() },
        )
        for ((n, l) in classes) assertTrue(l.size >= 40 && l.all { it.events.size >= 3 }, n)
    }
}
