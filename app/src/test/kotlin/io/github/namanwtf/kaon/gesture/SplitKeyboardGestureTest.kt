package io.github.namanwtf.kaon.gesture

import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import io.github.namanwtf.kaon.ime.swipe.OpenNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.OneHandedMode
import io.github.namanwtf.kaon.keyboard.SplitLayouts
import io.github.namanwtf.kaon.swipe.SwipeEngine
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The split keyboard on the real view and gesture interpreter, on an 840 dp wide window: typing, swipe typing within a half
 * and across the gap, flicks, backspace and its slide, long-press menus and the space bar's trackpad, on both halves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w840dp-h700dp")
class SplitKeyboardGestureTest {
    private val executors = ArrayList<ExecutorService>()
    private val controllers = ArrayList<SwipeTypingController>()

    @After
    fun tearDown() {
        controllers.forEach { it.release() }
        executors.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    private fun rig(swipe: Boolean = true, split: Boolean = true, attach: Boolean = false, config: GestureConfig = GestureRig.ALL_ON) =
        GestureRig(swipeTyping = swipe, widthPx = 840, attach = attach, config = config).also {
            if (split) {
                it.view.setSplit(true)
                it.layoutView()
            }
        }

    private val GestureRig.shown: KeyboardLayout get() = view.currentLayout!!

    /** Index of the [copy]th key (0 left, 1 right for a repeated one) showing [text] on the page as shown. */
    private fun GestureRig.key(text: String, copy: Int = 0): Int =
        shown.keys.indices.filter { shown.keys[it].text == text && shown.keys[it].type != KeyType.SPACE }[copy]

    private fun GestureRig.keyOf(type: KeyType, copy: Int = 0): Int = shown.keys.indices.filter { shown.keys[it].type == type }[copy]

    private fun GestureRig.at(i: Int): Pair<Float, Float> = Rect().also { assertTrue(view.keyRect(i, it)) }.let { it.exactCenterX() to it.exactCenterY() }

    private fun GestureRig.dragAt(i: Int, dxHeights: Float, dyHeights: Float, ms: Long) {
        val (x, y) = at(i)
        drag(x, y, dxHeights * keyHeight, dyHeights * keyHeight, ms)
    }

    // ---- the halves ----

    @Test fun theKeysAreSplitWithAnEmptyMiddleAndTappingTypesOnBothHalves() {
        val r = rig()
        assertTrue(r.view.isSplit)
        assertEquals(SplitLayouts.VARIANT_SPLIT_REPEAT, r.view.geometryVariant)
        val q = r.at(r.key("q")); val p = r.at(r.key("p"))
        assertTrue(q.first < 300f && p.first > 540f, "q under the left thumb, p under the right: $q $p")
        for (t in listOf("q", "t", "y", "p")) r.tap(r.key(t))
        r.tap(r.key("g", 0)); r.tap(r.key("g", 1))
        assertEquals(listOf("q", "t", "y", "p", "g", "g"), r.events.texts, "G is on both halves")
        // nothing happens in the middle
        val y = r.at(r.key("h")).second
        val f = GestureRig.Finger(0, 420f, y)
        r.send(1, 1, MotionEvent.ACTION_DOWN, listOf(f)); r.send(1, 41, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(6, r.events.texts.size, "a tap in the middle of the gap types nothing")
        // both pieces of the space bar type a space
        r.tap(r.keyOf(KeyType.SPACE, 0)); r.tap(r.keyOf(KeyType.SPACE, 1))
        assertEquals(2, r.events.log.count { it == "space" })
    }

    @Test fun keyIdsAreStableAcrossTheGeometries() {
        val r = rig()
        val whole = r.layout
        for (i in r.shown.keys.indices) assertEquals(r.shown.keys[i].text, whole.keys[r.view.stableKeyId(i)].text)
        assertEquals(r.view.stableKeyId(r.key("g", 0)), r.view.stableKeyId(r.key("g", 1)), "both copies of G are one key")
        r.view.setSplit(false); r.layoutView()
        assertEquals(SplitLayouts.VARIANT_FULL, r.view.geometryVariant)
        for (i in whole.keys.indices) assertEquals(i, r.view.stableKeyId(i))
        r.view.splitRepeatMiddle = false
        r.view.setSplit(true); r.layoutView()
        assertEquals(SplitLayouts.VARIANT_SPLIT, r.view.geometryVariant)
    }

    @Test fun numberPadsStayWhole() {
        val r = rig()
        r.showLayout(SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, io.github.namanwtf.kaon.keyboard.FieldVariant.TEXT, false))
        assertFalse(r.view.isSplit)
        assertFalse(r.view.splittable)
        r.showLayer(LayerKind.SYMBOLS1)
        assertTrue(r.view.isSplit, "the symbols page is split again")
    }

    @Test fun oneHandedModeIsSetAsideWhileSplit() {
        val r = rig()
        val before = r.at(r.key("p"))
        r.view.oneHanded = OneHandedMode.LEFT
        r.layoutView()
        assertEquals(before, r.at(r.key("p")), "the halves stay at the edges")
        r.tap(r.key("p"))
        assertEquals(listOf("p"), r.events.texts)
        r.view.setSplit(false); r.layoutView()
        assertTrue(r.at(r.key("p")).first < 840f * 0.8f, "whole again, one-handed applies as before")
    }

    // ---- swipe typing ----

    private fun realController(r: GestureRig, words: (List<String>) -> Unit): SwipeTypingController {
        val ctl = SwipeTypingController(
            words = object : SwipeWordSource {
                override fun isAvailable(languageId: String) = true
                override fun load(languageId: String) = SwipeTestSupport.englishWords
            },
            deliver = { it.run() },
            engineFactory = { SwipeEngine.geometricOnly() },
            guard = OpenNeuralGuard,
            executorFactory = { SwipeTypingController.singleThread().also { executors += it } },
        )
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.output = SwipeTypingController.Output { words(it) }
        controllers += ctl
        r.view.swipeHost = ctl
        return ctl
    }

    /** Swipes [word] through the drawn keys (for a repeated key, the copy nearer the finger) and returns the best word decoded. */
    private fun swipeWord(r: GestureRig, word: String): String? {
        var got: List<String>? = null
        val latch = CountDownLatch(1)
        realController(r) { got = it; latch.countDown() }
        val centres = ArrayList<Pair<Float, Float>>()
        for (c in word) {
            val text = c.toString()
            val copies = r.shown.keys.indices.filter { r.shown.keys[it].text == text && r.shown.keys[it].type == KeyType.LETTER }.map { r.at(it) }
            val prev = centres.lastOrNull()
            val best = if (prev == null) copies.first() else copies.minBy { kotlin.math.abs(it.first - prev.first) + kotlin.math.abs(it.second - prev.second) }
            if (best != prev) centres += best
        }
        val pts = ArrayList<Pair<Float, Float>>()
        pts += centres[0]
        for (s in 1 until centres.size) for (k in 1..8) {
            val (ax, ay) = centres[s - 1]; val (bx, by) = centres[s]
            pts += (ax + (bx - ax) * k / 8f) to (ay + (by - ay) * k / 8f)
        }
        r.path(pts)
        latch.await(20, TimeUnit.SECONDS)
        return got?.firstOrNull()
    }

    @Test fun aSwipeAcrossTheGapDecodesTheSameWordAsOnTheWholeKeyboard() {
        // t-h-e, h-e-l-l-o and w-o-r-l-d cross the gap at every letter; "were" stays on the left half, "only" on the right
        for (w in listOf("the", "hello", "world", "were", "only", "great", "they", "have", "your", "what", "good", "people")) {
            val whole = swipeWord(rig(split = false), w)
            val split = swipeWord(rig(), w)
            assertEquals(w, whole, "the whole keyboard decodes $w")
            assertEquals(whole, split, "the split keyboard decodes $w as the whole one does")
        }
    }

    @Test fun theDecoderSeesTheLetterKeysOnceWhereTheyAreOnTheWholeKeyboard() {
        val r = rig()
        var heard: io.github.namanwtf.kaon.keyboard.LetterKeyGeometry? = null
        r.view.swipeHost = object : io.github.namanwtf.kaon.keyboard.SwipeTypingHost by r.events {
            override fun onLetterKeys(geometry: io.github.namanwtf.kaon.keyboard.LetterKeyGeometry) { heard = geometry }
        }
        val g = assertNotNull(heard)
        assertEquals(26, g.letters.size, "G and V once each")
        assertEquals(g.letters.toSet().size, g.letters.size)
        val t = g.letters.indexOf("t"); val y = g.letters.indexOf("y")
        assertTrue(g.left[y] - g.right[t] < 20f, "T and Y are neighbours again: ${g.right[t]} ${g.left[y]}")
    }

    // ---- flicks, backspace, long press, space bar ----

    @Test fun flickUpWordsWorkOnBothHalvesAndOnBothCopiesOfAKey() {
        val r = rig(swipe = false)
        r.view.setFlickWords(listOf(FlickWord("g", "good"), FlickWord("t", "the"), FlickWord("o", "of")))
        r.dragAt(r.key("t"), 0f, -1.2f, 100)
        r.dragAt(r.key("o"), 0f, -1.2f, 100)
        r.dragAt(r.key("g", 0), 0f, -1.2f, 100)
        r.dragAt(r.key("g", 1), 0f, -1.2f, 100)
        assertEquals(listOf("word:the", "word:of", "word:good", "word:good"), r.events.gestures())
    }

    @Test fun theLongFlickWorksFromTheRightHalfWithSwipeTypingOn() {
        val r = rig(config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))
        r.view.setFlickWords(listOf(FlickWord("n", "not")))
        r.view.settleHintsForTest()
        r.dragAt(r.key("n"), 0f, -3.2f, 600)
        assertEquals(listOf("word:not"), r.events.log)
    }

    @Test fun aSwipeLeftDeletesTheWordFromEitherHalfEvenIntoTheGap() {
        for (swipe in listOf(true, false)) {
            val r = rig(swipe = swipe)
            val starts = listOf(r.key("q"), r.key("t"), r.key("g", 0), r.key("g", 1), r.key("h"), r.key("p"))
            for (i in starts) r.dragAt(i, -1.5f, 0f, 120)
            assertEquals(List(starts.size) { "deleteWord" }, r.events.log, "swipe typing $swipe")
        }
    }

    @Test fun theBackspaceSlideSelectsWordsAcrossTheRightHalf() {
        val r = rig(config = GestureRig.ALL_ON.copy(deleteSlide = true))
        val del = r.keyOf(KeyType.DELETE)
        val (x, y) = r.at(del)
        val pitch = r.at(r.key("m")).first - r.at(r.key("n")).first
        val f = GestureRig.Finger(0, x, y)
        r.send(50_000, 50_000, MotionEvent.ACTION_DOWN, listOf(f))
        var t = 50_000L
        for (s in 1..24) { t += 16; f.x = x - 3f * pitch * s / 24; r.send(50_000, t, MotionEvent.ACTION_MOVE, listOf(f)) }
        r.send(50_000, t + 16, MotionEvent.ACTION_UP, listOf(f))
        assertEquals("slideStart", r.events.log[1], r.events.log.toString())
        assertEquals(listOf(1, 2), r.events.slideUnits, "one word per key crossed, as on the whole keyboard")
        assertEquals("slideDelete:2", r.events.log.last())
    }

    @Test fun aLongPressOnTheRightHalfOpensItsMenuThere() {
        val r = rig(attach = true)
        r.view.longPressDelayMs = 300
        r.layoutView()
        val o = r.key("o")
        val (x, y) = r.at(o)
        val f = GestureRig.Finger(0, x, y)
        r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        r.send(0, 420, MotionEvent.ACTION_UP, listOf(f))
        val typed = r.events.texts.single()
        assertTrue(typed in r.shown.keys[o].popupsFor(false), "a letter of o's menu: $typed")
    }

    @Test fun theSpaceBarTrackpadWorksOnEitherPiece() {
        for (piece in 0..1) {
            val r = rig()
            r.dragAt(r.keyOf(KeyType.SPACE, piece), if (piece == 0) 3f else -3f, 0f, 600)
            assertEquals("trackStart", r.events.log.first(), "piece $piece")
            assertEquals("trackEnd", r.events.log.last())
            assertTrue(r.events.log.none { it == "space" })
            val total = r.events.moves.sumOf { it.first }
            assertTrue(if (piece == 0) total > 3 else total < -3, "piece $piece moved $total")
        }
    }

    @Test fun offIsTheWholeKeyboardOf018() {
        val split = rig()
        split.view.setSplit(false); split.layoutView()
        val whole = rig(split = false)
        for (i in whole.layout.keys.indices) assertEquals(whole.rect(i), split.rect(i), "key $i")
        assertFalse(split.view.isSplit)
    }
}
