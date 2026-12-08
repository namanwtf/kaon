package io.github.namanwtf.kaon.keyboard.touch

import android.view.MotionEvent
import io.github.namanwtf.kaon.gesture.GestureRig
import io.github.namanwtf.kaon.ime.swipe.OpenNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.SplitGap
import io.github.namanwtf.kaon.keyboard.SplitLayouts
import io.github.namanwtf.kaon.swipe.SwipeEngine
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Learn how you type" on the split keyboard, through the real keyboard view on an unfolded screen (840 dp): each key on
 * screen learns for its own thumb (the two copies of G apart), the split and the whole keyboard keep their own profiles
 * through folds, no learned edge reaches into the gap, and swipe typing across the gap is not changed by what was learned.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w840dp-h700dp")
class TouchKeysSplitTest {
    private val executors = ArrayList<ExecutorService>()
    private val controllers = ArrayList<SwipeTypingController>()

    @After
    fun tearDown() {
        controllers.forEach { it.release() }
        executors.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    private fun rig(split: Boolean = true, widthPx: Int = 840, swipe: Boolean = false, gap: SplitGap = SplitGap.DEFAULT) =
        GestureRig(swipeTyping = swipe, widthPx = widthPx).also {
            if (split) {
                it.view.splitGap = gap
                it.view.setSplit(true)
                it.layoutView()
            }
        }

    private val GestureRig.shown: KeyboardLayout get() = view.currentLayout!!

    /** Index of the [copy]th letter key showing [text] on the page as shown (0 left, 1 right for a repeated key). */
    private fun GestureRig.key(text: String, copy: Int = 0): Int =
        shown.keys.indices.filter { shown.keys[it].type == KeyType.LETTER && shown.keys[it].text == text }[copy]

    private fun GestureRig.onRight(i: Int): Boolean = rect(i).exactCenterX() > view.width / 2f

    private var time = 100_000L

    /** A plain tap: down at ([x], [y]) and up there 40 ms later. */
    private fun GestureRig.tapAt(x: Float, y: Float) {
        val f = GestureRig.Finger(0, x, y)
        send(time, time, MotionEvent.ACTION_DOWN, listOf(f))
        send(time, time + 40, MotionEvent.ACTION_UP, listOf(f))
        time += 500
    }

    /**
     * Taps [word] on the keys of the page as shown (the first copy of a repeated key), [dx] key widths right of each centre;
     * with [end] the typing logic then says the word ended as typed.
     */
    private fun GestureRig.typeWord(t: TouchKeys, word: String, dx: Float = 0.15f, end: Boolean = true) {
        for (c in word) {
            val r = rect(key(c.toString()))
            tapAt(r.exactCenterX() + dx * r.width(), r.exactCenterY())
        }
        if (end) t.onWordEnded(word, asTyped = true, known = true)
    }

    private fun learning(r: GestureRig, model: TouchModel = TouchModel { 20000L }): TouchKeys =
        TouchKeys(model).also {
            it.recording = true
            r.view.touchKeys = it
        }

    /** The profile name the view's keys should learn under now. */
    private fun GestureRig.expectedProfile(widthDp: Float = 840f) = TouchKeys.profileNameFor(shown.id, widthDp, view.geometryVariant)

    /** Teaches [model], for every letter key on screen, taps [towardsGap] key widths towards the middle and [dy] key heights down. */
    private fun GestureRig.teach(t: TouchKeys, model: TouchModel, towardsGap: Float, dy: Float) {
        val p = model.profile(assertNotNull(t.currentProfile))
        for (i in shown.keys.indices) {
            if (shown.keys[i].type != KeyType.LETTER) continue
            val slot = TouchKeys.slotNameFor(shown, i) { view.touchKeyId(it) }
            repeat(200) { model.learn(p, slot, if (onRight(i)) -towardsGap else towardsGap, dy) }
        }
    }

    /**
     * "Space between the halves" changes the size of the keys, not which keys there are or their order: the geometry variant
     * and the profile stay the same (667 dp, where the three choices differ), so what was learned carries over. It is kept
     * in key widths, so a learned edge moves with the key, and no learned edge reaches into the middle of the gap at any size.
     */
    @Test
    fun everySpaceBetweenTheHalvesLearnsUnderOneProfileAndNoEdgeReachesIntoTheGap() {
        // upright and sideways (at 765 dp Narrow's halves pass 300 dp and its gap is the narrowest, 92 dp)
        for (width in listOf(667, 765)) {
        val model = TouchModel { 20000L }
        val profiles = HashSet<String>()
        var taught = false
        for (gap in SplitGap.entries) {
            val r = rig(widthPx = width, gap = gap)
            val t = learning(r, model)
            profiles += assertNotNull(t.currentProfile)
            assertEquals(r.expectedProfile(width.toFloat()), t.currentProfile, "$gap at $width")
            if (!taught) { r.teach(t, model, towardsGap = 0.4f, dy = 0f); taught = true }
            // learned under Narrow, used under every choice: the last keys of the halves still reach no further into the gap
            val tk = r.rect(r.key("t"))
            val yk = r.rect(r.key("y"))
            val row = tk.exactCenterY()
            val middle = (tk.right + yk.left) / 2f
            assertEquals(-1, t.keyAt(middle, row), "$gap: the middle of the gap stays empty")
            assertEquals(r.key("t"), t.keyAt(tk.exactCenterX() + 0.45f * tk.width(), row), "$gap: t keeps its own edge")
            assertEquals(r.key("y"), t.keyAt(yk.exactCenterX() - 0.45f * yk.width(), row), "$gap: y keeps its own edge")
        }
        assertEquals(1, profiles.size, "one profile for the three at $width: $profiles")
        }
    }

    @Test
    fun theLeftAndTheRightGLearnApart() {
        val r = rig()
        val model = TouchModel { 20000L }
        val t = learning(r, model)
        assertEquals(r.expectedProfile(), t.currentProfile)
        assertTrue(t.currentProfile!!.contains("|${SplitLayouts.VARIANT_SPLIT_REPEAT}."), t.currentProfile)
        val gl = r.key("g", 0)
        val gr = r.key("g", 1)
        val left = r.rect(gl)
        val right = r.rect(gr)
        // the left thumb lands right of the left G's centre, the right thumb left of the right G's
        repeat(30) {
            r.tapAt(left.exactCenterX() + 0.3f * left.width(), left.exactCenterY())
            t.onWordEnded("g", asTyped = true, known = true)
            r.tapAt(right.exactCenterX() - 0.3f * right.width(), right.exactCenterY())
            t.onWordEnded("g", asTyped = true, known = true)
        }
        t.onInputFinished()
        assertEquals(List(60) { "g" }, r.events.texts)
        val p = assertNotNull(model.find(t.currentProfile!!))
        val sl = p.slotOf("g")
        val sr = p.slotOf("g#${r.view.touchKeyId(gr)}")
        assertTrue(sl >= 0 && sr >= 0 && sl != sr, "each copy has its own numbers: $sl $sr")
        assertEquals(30f, p.weightOf(sl), 0.01f)
        assertEquals(30f, p.weightOf(sr), 0.01f)
        assertTrue(p.offset(sl, true) > 0.1f, "the left G learned the right-hand lean: ${p.offset(sl, true)}")
        assertTrue(p.offset(sr, true) < -0.1f, "the right G learned the left-hand lean: ${p.offset(sr, true)}")
        // the two pieces of the space bar are not letter keys: they learn nothing (and so nothing shared)
        val taps = model.totalTaps
        for (s in r.shown.keys.indices.filter { r.shown.keys[it].type == KeyType.SPACE }) r.tap(s)
        t.onInputFinished()
        assertEquals(taps, model.totalTaps)
    }

    @Test
    fun theSplitAndTheWholeKeyboardKeepTheirOwnProfilesThroughAFold() {
        val r = rig()
        val model = TouchModel { 20000L }
        val t = learning(r, model)
        val split = assertNotNull(t.currentProfile)
        r.typeWord(t, "hello")
        t.onInputFinished()
        assertEquals(5L, assertNotNull(model.find(split)).taps)

        // folded: the same page whole (here on the same width, so only the variant differs)
        r.view.setSplit(false); r.layoutView()
        val whole = assertNotNull(t.currentProfile)
        assertEquals(r.expectedProfile(), whole)
        assertNotEquals(split, whole)
        assertTrue(whole.contains("|${SplitLayouts.VARIANT_FULL}."), whole)
        assertNull(model.find(whole), "nothing the split keyboard learned is in the whole keyboard's profile")
        r.typeWord(t, "world")
        t.onInputFinished()
        assertEquals(5L, assertNotNull(model.find(whole)).taps)
        assertEquals(5L, model.find(split)!!.taps, "learning on the whole keyboard does not change the split one")

        // unfolded again: back to the split profile as it was
        r.view.setSplit(true); r.layoutView()
        assertEquals(split, t.currentProfile)
        r.typeWord(t, "world")
        t.onInputFinished()
        assertEquals(10L, model.find(split)!!.taps)
        assertEquals(5L, model.find(whole)!!.taps, "learning on the split keyboard does not change the whole one")
        r.view.setSplit(false); r.layoutView()
        assertEquals(whole, t.currentProfile)

        // a word begun split and finished whole is not learned
        r.view.setSplit(true); r.layoutView()
        r.typeWord(t, "wor", end = false)
        r.view.setSplit(false); r.layoutView()
        r.typeWord(t, "ld", end = false)
        t.onWordEnded("world", asTyped = true, known = true)
        t.onInputFinished()
        assertEquals(10L, model.find(split)!!.taps)
        assertEquals(5L, model.find(whole)!!.taps)
    }

    @Test
    fun aNewViewAfterAFoldReadsEachProfileAgain() {
        val model = TouchModel { 20000L }
        val unfolded = rig()
        val t = learning(unfolded, model)
        unfolded.teach(t, model, towardsGap = 0f, dy = 0.4f)
        val split = t.currentProfile!!
        val splitTaps = model.find(split)!!.taps
        // the cover screen: a new view, whole and narrower
        val cover = rig(split = false, widthPx = 411)
        cover.view.touchKeys = t
        val outer = assertNotNull(t.currentProfile)
        assertEquals(cover.expectedProfile(411f), outer)
        cover.teach(t, model, towardsGap = 0f, dy = -0.4f)
        // unfolded again: a new view, split, on the profile it had
        val again = rig()
        val plain = learning(again)
        again.view.touchKeys = t
        assertEquals(split, t.currentProfile)
        assertEquals(splitTaps, model.find(split)!!.taps)
        // and its learned edges are used: taps land low, so the first point below "e" that is the next row's on the keyboard
        // itself is still "e"
        val e = again.key("e")
        val x = again.rect(e).exactCenterX()
        var y = again.rect(e).exactCenterY()
        while (plain.keyAt(x, y) == e) y += 1f
        assertEquals(e, t.keyAt(x, y), "the learned row edge of the split profile")
    }

    @Test
    fun theProfileFollowsEveryChangeOfTheKeys() {
        val r = rig(split = false)
        val t = learning(r)
        val repo = SwipeTestSupport.repo
        val names = LinkedHashSet<String>()
        fun check(what: String) {
            assertEquals(r.expectedProfile(), t.currentProfile, what)
            names += t.currentProfile!!
        }
        check("whole")
        r.view.setSplit(true); r.layoutView(); check("split")
        r.showLayout(repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true)); check("split, number row")
        r.view.setSplit(false); r.layoutView(); check("whole, number row")
        r.showLayout(repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.EMAIL, false)); check("whole, an email field")
        r.view.setSplit(true); r.layoutView(); check("split, an email field")
        r.view.splitRepeatMiddle = false; r.layoutView(); check("split without repeated keys, an email field")
        assertEquals(7, names.size, "one profile per arrangement: $names")
        r.showLayer(LayerKind.SYMBOLS1)
        assertNull(t.currentProfile, "a symbols page learns nothing")
    }

    /**
     * Trained hard towards the gap (and up or down), on [widthPx]: every point the keyboard gives no key gets none, every
     * point keeps its half, and a key gets a point only at a distance from the middle where its own row reaches.
     */
    private fun edgesStayOutOfTheGap(widthPx: Int) {
        for (dy in listOf(0.4f, -0.4f)) {
            val r = rig(widthPx = widthPx)
            val plain = learning(r) // nothing learned: the keyboard's own answer
            val model = TouchModel { 20000L }
            val t = learning(r, model)
            r.teach(t, model, towardsGap = 0.4f, dy = dy)
            val bottom = r.shown.keys.indices.maxOf { r.rect(it).bottom } + 10
            var changed = 0
            var dead = 0
            var y = -5f
            while (y < bottom) {
                var x = 0f
                while (x < widthPx) {
                    val k0 = plain.keyAt(x, y)
                    val k = t.keyAt(x, y)
                    if (k0 < 0) {
                        assertEquals(-1, k, "($x, $y) is no key's")
                        dead++
                    } else {
                        assertTrue(k >= 0, "($x, $y)")
                        if (k != k0) changed++
                        assertEquals(r.onRight(k0), r.onRight(k), "($x, $y): ${r.shown.keys[k0].text} became ${r.shown.keys[k].text} on the other half")
                        val own = plain.keyAt(x, r.rect(k).exactCenterY())
                        assertTrue(own >= 0 && r.onRight(own) == r.onRight(k), "($x, $y): ${r.shown.keys[k].text} reaches further into the gap than its row")
                    }
                    x += 2f
                }
                y += 2f
            }
            assertTrue(dead > 0, "the gap is there")
            assertTrue(changed > 0, "the learned edges are used")
        }
    }

    @Test
    fun aLearnedEdgeNeverReachesIntoTheGap() = edgesStayOutOfTheGap(840)

    @Test
    @Config(sdk = [35], qualifiers = "w600dp-h700dp")
    fun aLearnedEdgeNeverReachesIntoTheNarrowGapOfASmallerScreen() = edgesStayOutOfTheGap(600)

    @Test
    fun switchedOffOrNotRecordingTheSplitKeyboardIsAsBefore() {
        val r = rig()
        val plain = learning(r)
        val model = TouchModel { 20000L }
        val t = learning(r, model)
        r.teach(t, model, towardsGap = 0.4f, dy = 0.4f)
        t.enabled = false
        var y = 0f
        while (y < 400f) {
            var x = 0f
            while (x < 840f) {
                assertEquals(plain.keyAt(x, y), t.keyAt(x, y), "off: the keyboard's own key at ($x, $y)")
                x += 3f
            }
            y += 3f
        }
        val taps = model.totalTaps
        r.typeWord(t, "hello")
        r.typeWord(t, "world")
        t.onInputFinished()
        assertEquals(taps, model.totalTaps, "off: nothing learned")
        // a password or incognito field: learned edges may be used, nothing is recorded
        t.enabled = true
        t.recording = false
        r.typeWord(t, "hello")
        r.typeWord(t, "world")
        t.onInputFinished()
        assertEquals(taps, model.totalTaps, "not recording: nothing learned")
    }

    // ---- swipe typing across the gap, with a learned model ----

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
            val copies = r.shown.keys.indices.filter { r.shown.keys[it].text == c.toString() && r.shown.keys[it].type == KeyType.LETTER }
                .map { r.rect(it).exactCenterX() to r.rect(it).exactCenterY() }
            val prev = centres.lastOrNull()
            val best = if (prev == null) copies.first() else copies.minBy { kotlin.math.abs(it.first - prev.first) + kotlin.math.abs(it.second - prev.second) }
            if (best != prev) centres += best
        }
        val pts = ArrayList<Pair<Float, Float>>()
        pts += centres[0]
        for (s in 1 until centres.size) for (k in 1..8) {
            val (ax, ay) = centres[s - 1]
            val (bx, by) = centres[s]
            pts += (ax + (bx - ax) * k / 8f) to (ay + (by - ay) * k / 8f)
        }
        r.path(pts)
        latch.await(20, TimeUnit.SECONDS)
        return got?.firstOrNull()
    }

    @Test
    fun aSwipeAcrossTheGapDecodesTheSameWordsWithALearnedModel() {
        for (w in listOf("the", "hello", "world", "great", "they", "people")) {
            val whole = swipeWord(rig(split = false, swipe = true), w)
            val r = rig(swipe = true)
            val model = TouchModel { 20000L }
            val t = learning(r, model)
            r.teach(t, model, towardsGap = 0.4f, dy = 0.4f)
            assertEquals(w, whole, "the whole keyboard decodes $w")
            assertEquals(whole, swipeWord(r, w), "the split keyboard with a learned model decodes $w as the whole one does")
        }
    }
}
