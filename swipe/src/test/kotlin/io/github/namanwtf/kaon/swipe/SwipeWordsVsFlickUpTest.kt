/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.gestures.GestureClassifier
import io.github.namanwtf.kaon.gestures.GestureEvent
import io.github.namanwtf.kaon.gestures.GestureSensitivity
import io.github.namanwtf.kaon.gestures.GestureSettings
import io.github.namanwtf.kaon.gestures.KeyRect
import io.github.namanwtf.kaon.gestures.KeyTouch
import io.github.namanwtf.kaon.gestures.KeyType
import io.github.namanwtf.kaon.gestures.PointerAction
import io.github.namanwtf.kaon.gestures.PointerEvent
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.random.Random

/**
 * Do swiped WORDS get mistaken for a flick up (which inserts the word shown on the first key instead)?
 *
 * Flick up from a letter accepts a long straight stroke toward the suggestion bar (the long flick up of 0.1.7). That is safe
 * only because a swiped word changes direction at its keys: almost no word is a straight line going up. This runs words of
 * the English test list, swiped by [SyntheticSwipes] (the motion model of the accuracy benchmark), through the touch-gesture
 * classifier as the keyboard runs it (swipe typing on, flick up on, Normal sensitivity, the app's dp floors and touch slop
 * at density 2.625) on the key sizes of the owner's foldable, before (the 0.1.6 rules: no long flick up) and after.
 *
 * "Stolen" = the classifier reports a flick (the word would not be swiped). Synthetic traces, not people: the numbers compare
 * rule versions, they are not a promise about real hands. The report goes to `build/reports/swipe-vs-flick.md`.
 */
class SwipeWordsVsFlickUpTest {

    private val density = 2.625f

    /** Key sizes in dp: the outer screen, the unfolded screen (Comfortable 600 dp frame and full width), the benchmark's 108 x 160 px. */
    private class Screen(val name: String, val keyWdp: Float, val keyHdp: Float)

    private val screens = listOf(
        Screen("outer 35.6 x 47 dp", 35.6f, 47f),
        Screen("inner Comfortable 54.5 x 54.4 dp", 54.5f, 54.4f),
        Screen("inner full width 78.5 x 60 dp", 78.5f, 60f),
        Screen("benchmark 108 x 160 px", 108f / 2.625f, 160f / 2.625f),
    )

    private val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowOffset = floatArrayOf(0.5f, 1.0f, 2.0f) // key centre of the first key of each row, in key widths

    private class Geometry(val layout: SwipeLayout, val w: Float, val h: Float, val cx: Map<Char, Float>, val cy: Map<Char, Float>, val top: Float)

    /** QWERTY letter keys in pixels, the strip and the number row above them (the keys start 1.2 key heights down). */
    private fun geometry(s: Screen): Geometry {
        val w = s.keyWdp * density
        val h = s.keyHdp * density
        val top = 1.2f * h
        val letters = StringBuilder()
        val cx = HashMap<Char, Float>()
        val cy = HashMap<Char, Float>()
        for ((r, row) in rows.withIndex()) for ((i, ch) in row.withIndex()) {
            letters.append(ch)
            cx[ch] = (i + rowOffset[r]) * w
            cy[ch] = top + (r + 0.5f) * h
        }
        val width = 10 * w
        val height = 3 * h
        val l = letters.toString().toCharArray()
        val layout = SwipeLayout(
            l, FloatArray(l.size) { cx[l[it]]!! / width }, FloatArray(l.size) { (cy[l[it]]!! - top) / height },
            0f, top, width, height, w,
        )
        return Geometry(layout, w, h, cx, cy, top)
    }

    private fun settings(long: Boolean): GestureSettings {
        val base = GestureSettings(
            flickUpEnabled = true, flickDownEnabled = true, flickLeftEnabled = false, flickRightEnabled = false,
            swipeTypingEnabled = true, density = density, touchSlopPx = 8f * density,
            minFlickVerticalDp = 24f, minFlickHorizontalDp = 36f,
        )
        val normal = GestureSensitivity.NORMAL.applyTo(base)
        return if (long) normal else normal.copy(flickUpLongMaxTotalMillis = 0)
    }

    private fun events(t: SyntheticSwipes.Trace): List<PointerEvent> = List(t.size) { i ->
        PointerEvent(if (i == 0) PointerAction.DOWN else if (i == t.size - 1) PointerAction.UP else PointerAction.MOVE, t.xs[i], t.ys[i], t.ts[i])
    }

    private fun keyOf(g: Geometry, ch: Char) = KeyTouch(
        1, KeyRect(g.cx[ch]!! - g.w / 2, g.cy[ch]!! - g.h / 2, g.cx[ch]!! + g.w / 2, g.cy[ch]!! + g.h / 2), KeyType.LETTER,
    )

    /** What the classifier makes of a swiped word: "flick up", "other flick" or "swipe" (anything else leaves the stroke to the engine). */
    private fun verdict(s: GestureSettings, key: KeyTouch, ev: List<PointerEvent>, letterTop: Float): String {
        // the app tells the classifier where the letter rows start (KeyboardGestureInterpreter)
        val out = GestureClassifier(s).also { it.letterAreaTop = letterTop }.replay(key, ev)
        return when {
            out.any { it is GestureEvent.FlickUp } -> "flick up"
            out.any { it is GestureEvent.FlickDown || it is GestureEvent.FlickLeft || it is GestureEvent.FlickRight } -> "other flick"
            else -> "swipe"
        }
    }

    /** The word list as (surface, key path), most frequent first, words of two letters or more on a..z. */
    private val words: List<Pair<String, String>> by lazy {
        val lex = SwipeTestData.enLexicon
        SwipeTestData.enWords.mapNotNull { (w, _) ->
            val p = WordFolding.fold(w, lex::columnOf) ?: return@mapNotNull null
            if (p.length >= 2 && p.all { it in 'a'..'z' }) w to p else null
        }
    }

    private class Count(
        var n: Int = 0, var weight: Double = 0.0, var stolenOld: Int = 0, var stolenNew: Int = 0, var wOld: Double = 0.0, var wNew: Double = 0.0,
        var longWordsNewlyStolen: Int = 0,
    ) {
        val newlyStolen = LinkedHashMap<String, Int>()
    }

    @Test
    fun swipedWordsAreAlmostNeverReadAsAFlickUp() {
        val top = 10_000
        val report = StringBuilder()
        report.appendLine("# Swiped words read as a flick (synthetic, see SwipeWordsVsFlickUpTest)")
        report.appendLine()
        report.appendLine("The $top most frequent words of the English test list (2+ letters), each swiped 3 times by the benchmark's motion model; weighted = each word counted by 1/frequency rank, like running text. Before = rules of 0.1.6, after = with the long flick up.")
        report.appendLine()
        report.appendLine("| key size | swipes | read as a flick, before | after | weighted before | weighted after |")
        report.appendLine("|---|---|---|---|---|---|")
        val failures = ArrayList<String>()
        for (sc in screens) {
            val g = geometry(sc)
            val gen = SyntheticSwipes(g.layout, 20261206L)
            val c = Count()
            val old = settings(long = false)
            val new = settings(long = true)
            for ((rank, wp) in words.take(top).withIndex()) {
                val weight = 1.0 / (rank + 1)
                repeat(3) {
                    val trace = gen.generate(wp.second) ?: return@repeat
                    val ev = events(trace)
                    val key = keyOf(g, wp.second[0])
                    val before = verdict(old, key, ev, g.top) != "swipe"
                    val after = verdict(new, key, ev, g.top) != "swipe"
                    c.n++
                    c.weight += weight
                    if (before) { c.stolenOld++; c.wOld += weight }
                    if (after) { c.stolenNew++; c.wNew += weight }
                    if (after && !before) {
                        c.newlyStolen.merge(wp.first, 1, Int::plus)
                        if (wp.second.length >= 3) c.longWordsNewlyStolen++
                    }
                }
            }
            val pOld = c.stolenOld.toDouble() / c.n
            val pNew = c.stolenNew.toDouble() / c.n
            report.appendLine("| ${sc.name} | ${c.n} | ${pct(pOld)} | ${pct(pNew)} | ${pct(c.wOld / c.weight)} | ${pct(c.wNew / c.weight)} |")
            report.appendLine()
            report.appendLine("Newly read as a flick on ${sc.name} (word: times of 3): " + c.newlyStolen.entries.take(60).joinToString(", ") { "${it.key}: ${it.value}" })
            report.appendLine()
            // with swipe typing on, the long flick up must end above the letters (in the bar) or travel 2.5 key heights, so a swiped
            // word, which ends on its last key inside the letters, is practically never taken: at most a stray two-letter swipe
            // that overshoots ("ni", "cr"), no measurable change, and never a word of three letters or more
            if (c.wNew / c.weight - c.wOld / c.weight > 0.001) failures += "${sc.name}: weighted ${pct(c.wOld / c.weight)} -> ${pct(c.wNew / c.weight)}"
            if (pNew - pOld > 0.0005) failures += "${sc.name}: ${pct(pOld)} -> ${pct(pNew)}"
            if (c.longWordsNewlyStolen > 0) failures += "${sc.name}: ${c.longWordsNewlyStolen} swipes of 3+ letter words taken by the long flick up"
        }
        val out = File("build/reports/swipe-vs-flick.md")
        out.parentFile.mkdirs()
        out.writeText(report.toString())
        println(report)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /**
     * Swipe accuracy as the user gets it: the benchmark's 3000 usage-weighted words (3+ letters, 1080 x 480 px keyboard), decoded
     * by the shipped engine; a word counts only if the classifier left the stroke to swipe typing AND the top candidate is right.
     */
    @Test
    fun swipeAccuracyBeforeAndAfterTheLongFlickUp() {
        val bench = SwipeAccuracyBenchmarkTest()
        val layout = bench.layout
        val data = bench.sampleWords(3000, SwipeAccuracyBenchmarkTest.Weighting.ZIPF)
        val engine = SwipeEngine.withModel(SwipeTestData.modelBytes)
        val lex = SwipeTestData.enLexicon
        val kw = layout.keyWidth
        val kh = layout.height / 3f
        var decoded = 0
        var keptOld = 0
        var keptNew = 0
        val old = settings(long = false)
        val new = settings(long = true)
        for (s in data) {
            val res = engine.decode(s.trace.xs, s.trace.ys, s.trace.ts, s.trace.size, layout, lex, 1)
            val right = res.firstOrNull()?.surface == s.word
            val first = WordFolding.fold(s.word, lex::columnOf)!![0]
            val col = layout.indexOf(first)
            val cx = layout.originX + layout.centersX[col] * layout.width
            val cy = layout.originY + layout.centersY[col] * layout.height
            val key = KeyTouch(1, KeyRect(cx - kw / 2, cy - kh / 2, cx + kw / 2, cy + kh / 2), KeyType.LETTER)
            val ev = events(s.trace)
            if (right) decoded++
            if (right && verdict(old, key, ev, layout.originY) == "swipe") keptOld++
            if (right && verdict(new, key, ev, layout.originY) == "swipe") keptNew++
        }
        engine.close()
        val n = data.size.toDouble()
        val line = "swipe top-1 (3000 usage-weighted words): decoder alone ${pct(decoded / n)}, as typed before ${pct(keptOld / n)}, after ${pct(keptNew / n)}"
        println(line)
        File("build/reports").mkdirs()
        File("build/reports/swipe-vs-flick-accuracy.txt").writeText(line + "\n")
        assertTrue(line, keptNew >= keptOld - (0.002 * n).toInt())
    }

    private fun pct(v: Double) = String.format(Locale.ROOT, "%.2f%%", v * 100)
}
