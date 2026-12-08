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
import io.github.namanwtf.kaon.keyboard.SplitGap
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

    private fun rig(
        swipe: Boolean = true, split: Boolean = true, attach: Boolean = false, config: GestureConfig = GestureRig.ALL_ON, widthPx: Int = 840,
        gap: SplitGap = SplitGap.DEFAULT,
    ) =
        GestureRig(swipeTyping = swipe, widthPx = widthPx, attach = attach, config = config).also {
            if (split) {
                it.view.splitGap = gap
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
        assertTrue(r.view.geometryVariant.startsWith(SplitLayouts.VARIANT_SPLIT_REPEAT + "."))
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
        assertTrue(r.view.geometryVariant.startsWith(SplitLayouts.VARIANT_FULL + "."))
        for (i in whole.keys.indices) assertEquals(i, r.view.stableKeyId(i))
        r.view.splitRepeatMiddle = false
        r.view.setSplit(true); r.layoutView()
        assertTrue(r.view.geometryVariant.startsWith(SplitLayouts.VARIANT_SPLIT + "."))
    }

    private fun GestureRig.touchIds() = shown.keys.indices.map { view.touchKeyId(it) }

    @Test fun touchIdsAreOnePerKeyOnScreenAndStableAcrossRebuilds() {
        val r = rig()
        val ids = r.touchIds()
        assertEquals(ids.size, ids.toSet().size, "every key on screen has its own touch id: $ids")
        assertTrue(r.view.touchKeyId(r.key("g", 0)) != r.view.touchKeyId(r.key("g", 1)), "the two copies of G")
        assertTrue(r.view.touchKeyId(r.key("v", 0)) != r.view.touchKeyId(r.key("v", 1)), "the two copies of V")
        assertTrue(r.view.touchKeyId(r.keyOf(KeyType.SPACE, 0)) != r.view.touchKeyId(r.keyOf(KeyType.SPACE, 1)), "the two space pieces")
        assertEquals(r.view.stableKeyId(r.key("g", 0)), r.view.touchKeyId(r.key("g", 0)), "the left copy has the key's own id")
        assertEquals(r.layout.keys.size + r.view.stableKeyId(r.key("g", 1)), r.view.touchKeyId(r.key("g", 1)))
        val variant = r.view.geometryVariant
        // the same page built again: in this view (whole and back), and in a new view
        r.view.setSplit(false); r.layoutView()
        assertEquals(r.layout.keys.indices.toList(), r.touchIds(), "whole: the touch id is the key's index")
        r.view.setSplit(true); r.layoutView()
        assertEquals(ids, r.touchIds()); assertEquals(variant, r.view.geometryVariant)
        val again = rig()
        assertEquals(ids, again.touchIds()); assertEquals(variant, again.view.geometryVariant)
    }

    @Test fun theVariantChangesWheneverTheKeysOrTheirArrangementChange() {
        val repo = SwipeTestSupport.repo
        val tf = io.github.namanwtf.kaon.keyboard.FieldVariant.TEXT
        fun variant(page: KeyboardLayout, split: Boolean, repeat: Boolean = true): String {
            val r = rig(split = false)
            r.showLayout(page)
            r.view.splitRepeatMiddle = repeat
            r.view.setSplit(split); r.layoutView()
            return r.view.geometryVariant
        }
        val plain = repo.resolve("en_qwerty", LayerKind.LETTERS, tf, false)
        val numberRow = repo.resolve("en_qwerty", LayerKind.LETTERS, tf, true)
        val pages = listOf(
            plain,
            numberRow,
            repo.resolve("en_qwerty", LayerKind.LETTERS, io.github.namanwtf.kaon.keyboard.FieldVariant.EMAIL, false),
            repo.resolve("en_qwerty", LayerKind.LETTERS, tf, false, voiceKey = true),
        )
        // the number row adds a row in front: index 0 is q without it and 1 with it, so the variants must differ
        assertEquals(plain.id, numberRow.id)
        assertEquals("q", plain.keys[0].text); assertEquals("q", numberRow.keys[10].text)
        // a password field adds the number row: the same keys as the number row's page, so the same variant, other than plain
        val password = repo.resolve("en_qwerty", LayerKind.LETTERS, io.github.namanwtf.kaon.keyboard.FieldVariant.PASSWORD, false)
        for (split in listOf(false, true)) {
            assertEquals(variant(numberRow, split), variant(password, split))
            assertTrue(variant(plain, split) != variant(password, split))
        }
        val all = ArrayList<String>()
        for (p in pages) {
            all += variant(p, false); all += variant(p, true, repeat = true); all += variant(p, true, repeat = false)
        }
        assertEquals(all.size, all.toSet().size, "a variant per key set and arrangement: $all")
        assertEquals(variant(plain, true), variant(plain, true), "the same page and geometry: the same variant")
        val r = rig(split = false)
        val full = r.view.geometryVariant
        r.view.oneHanded = OneHandedMode.RIGHT; r.layoutView()
        assertEquals(full, r.view.geometryVariant, "the keyboard's place on screen is not part of the variant")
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

    /**
     * Every space between the halves on the unfolded screen held upright (667 dp, where the three differ): taps on both
     * halves, an overshoot into the gap still types the last key of the half, the middle of the gap types nothing, and a
     * swipe across the gap decodes the word as on the whole keyboard. The geometry variant (and so what "Learn how you type"
     * learned) is the same for the three: only the size of the keys changes, not which keys there are or their order.
     */
    @Test fun everySpaceBetweenTheHalvesTypesReachesIntoTheGapAndSwipesAcrossIt() {
        val variants = HashSet<String>()
        // upright and sideways: at 765 dp Medium is at its 300 dp cap and Narrow, capped at 340 dp, has the narrowest gap (92 dp)
        for (width in listOf(667, 765)) {
        val halves = ArrayList<Float>()
        for (gap in SplitGap.entries) {
            val r = rig(widthPx = width, gap = gap)
            assertTrue(r.view.isSplit, "$gap at $width")
            variants += r.view.geometryVariant
            val t = Rect().also { r.view.keyRect(r.key("t"), it) }
            val yRect = Rect().also { r.view.keyRect(r.key("y"), it) }
            val q = Rect().also { r.view.keyRect(r.key("q"), it) }
            halves += (t.right - q.left).toFloat()
            for (k in listOf("q", "t", "y", "p")) r.tap(r.key(k))
            assertEquals(listOf("q", "t", "y", "p"), r.events.texts, "$gap: taps on both halves")
            // a thumb that overshoots t by a quarter of a key, and y by a quarter from the other side
            val row = t.exactCenterY()
            var time = 100_000_000L // after the rig's own taps
            fun tapAt(x: Float) {
                val f = GestureRig.Finger(0, x, row)
                r.send(time, time, MotionEvent.ACTION_DOWN, listOf(f)); r.send(time, time + 40, MotionEvent.ACTION_UP, listOf(f))
                time += 1_000
            }
            tapAt(t.right + t.width() * 0.25f)
            tapAt(yRect.left - yRect.width() * 0.25f)
            assertEquals(listOf("q", "t", "y", "p", "t", "y"), r.events.texts, "$gap: an overshoot into the gap types the nearest key")
            tapAt((t.right + yRect.left) / 2f)
            assertEquals(6, r.events.texts.size, "$gap: the middle of the gap types nothing")
            for (w in listOf("the", "hello", "world", "great")) assertEquals(w, swipeWord(rig(widthPx = width, gap = gap), w), "$gap at $width: a swipe across the gap decodes $w")
        }
        assertTrue(halves[0] > halves[1] && halves[1] > halves[2], "Narrow, Medium, Wide at $width: smaller halves each time ($halves)")
        }
        assertEquals(1, variants.size, "one geometry variant for every space between the halves: $variants")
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

    /** What a short swipe down on key [i] does (the symbol alternate when symbol swipes are on). */
    private fun GestureRig.swipeDownOn(i: Int): String {
        events.log.clear()
        dragAt(i, 0f, 1.2f, 100)
        return events.log.joinToString()
    }

    @Test fun swipeDownTypesTheWholeKeyboardsSymbolOnEveryLetterKeyAndBothCopies() {
        val whole = rig(swipe = false, split = false)
        val letters = whole.layout.keys.filter { it.type == KeyType.LETTER }.map { it.text }
        val expected = letters.associateWith { whole.swipeDownOn(whole.key(it)) }
        assertTrue(expected.values.count { it.isNotEmpty() } >= 16, "the whole keyboard has symbols to compare: $expected")
        for (repeat in listOf(true, false)) {
            val r = rig(swipe = false, split = false).also {
                it.view.splitRepeatMiddle = repeat
                it.view.setSplit(true); it.layoutView()
            }
            var copies = 0
            for (t in letters) {
                val n = r.shown.keys.count { it.text == t && it.type == KeyType.LETTER }
                for (c in 0 until n) {
                    assertEquals(expected.getValue(t), r.swipeDownOn(r.key(t, c)), "repeat $repeat, $t copy $c")
                    if (c > 0) copies++
                }
            }
            assertEquals(if (repeat) 2 else 0, copies, "repeat $repeat: G and V twice, or once each")
        }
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
        // the menu rises from o on the right half; o's menu is wider than the half, so it reaches into the gap but never
        // over the left half's keys
        val menu = android.graphics.RectF()
        assertTrue(r.view.openPopupBounds(menu), "the menu is open")
        val key = r.rect(o)
        val leftHalfEnd = r.rect(r.key("t")).right
        assertTrue(menu.left > leftHalfEnd, "the menu stays off the left half: $menu, the left half ends at $leftHalfEnd")
        assertTrue(menu.right <= r.view.width + 1f)
        assertTrue(menu.left <= key.exactCenterX() && menu.right >= key.exactCenterX(), "the menu spans the key: $menu over $key")
        // o is on the top row: there is no room above, so the menu sits over the key's row (as on the whole keyboard)
        assertTrue(menu.top <= key.top && menu.bottom > key.top, "the menu is at the key's row: $menu over $key")
        r.send(0, 420, MotionEvent.ACTION_UP, listOf(f))
        val typed = r.events.texts.single()
        assertTrue(typed in r.shown.keys[o].popupsFor(false), "a letter of o's menu: $typed")
    }

    // the window must be as wide as the view: an attached view is laid out again at the window's width
    @Test fun everyLongPressMenuStaysOnItsHalfAndTheGapAt840Dp() = menusStayOnTheirHalf(840)

    @Test @Config(sdk = [35], qualifiers = "w600dp-h700dp")
    fun everyLongPressMenuStaysOnItsHalfAndTheGapAt600Dp() = menusStayOnTheirHalf(600)

    private fun menusStayOnTheirHalf(width: Int) {
        run {
            val r = rig(attach = true, widthPx = width)
            r.view.longPressDelayMs = 300
            r.layoutView()
            val rects = r.shown.keys.indices.map { r.rect(it) }
            val leftEnd = rects.filter { it.right <= width / 2 }.maxOf { it.right }
            val rightStart = rects.filter { it.left >= width / 2 }.minOf { it.left }
            var checked = 0
            for (i in r.shown.keys.indices) {
                val key = r.shown.keys[i]
                if (key.type != KeyType.LETTER || key.popupsFor(false).isEmpty()) continue
                val (x, y) = r.at(i)
                val f = GestureRig.Finger(0, x, y)
                r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
                val menu = android.graphics.RectF()
                assertTrue(r.view.openPopupBounds(menu), "$width: ${key.text}'s menu is open")
                r.send(0, 420, MotionEvent.ACTION_UP, listOf(f))
                r.events.log.clear()
                val right = rects[i].left >= width / 2
                val where = "$width dp, ${key.text} (${if (right) "right" else "left"} half): menu $menu, left half ends $leftEnd, right starts $rightStart"
                if (right) assertTrue(menu.left >= leftEnd - 0.5f && menu.right <= width + 0.5f, where)
                else assertTrue(menu.left >= -0.5f && menu.right <= rightStart + 0.5f, where)
                // still over the key, so the finger only slides up to it
                assertTrue(menu.left < rects[i].right && menu.right > rects[i].left, "over the key: $where")
                checked++
            }
            assertTrue(checked >= 10, "$width: letters with menus on both halves ($checked)")
        }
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

    @Test fun theLanguageNameIsOnTheLargerSpacePiece() {
        for (lang in listOf("en_qwerty", "ar_standard")) {
            val r = rig()
            r.showLayout(r.repo.resolve(lang, LayerKind.LETTERS, io.github.namanwtf.kaon.keyboard.FieldVariant.EMAIL, false, voiceKey = true))
            val pieces = r.shown.keys.indices.filter { r.shown.keys[it].type == KeyType.SPACE }
            assertEquals(2, pieces.size)
            val larger = pieces.maxBy { r.rect(it).width() }
            assertTrue(r.rect(pieces[0]).width() != r.rect(pieces[1]).width(), "$lang: pieces of different widths")
            assertEquals(larger, r.view.labelledSpaceKey(), lang)
        }
    }

    @Test fun talkBackReadsEachKeyOnceAndTheRightHandCopiesSaySo() {
        val r = rig()
        val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(r.view)!!.getAccessibilityNodeProvider(r.view)!!
        fun said(i: Int) = provider.createAccessibilityNodeInfo(i)!!.contentDescription.toString()
        val all = r.shown.keys.indices.map(::said)
        assertEquals(all.size, all.toSet().size, "no two keys on screen are read the same: $all")
        val right = r.context.getString(io.github.namanwtf.kaon.R.string.key_right_half, said(r.key("g", 0)))
        assertEquals(right, said(r.key("g", 1)))
        assertTrue(said(r.key("v", 1)).startsWith(said(r.key("v", 0))) && said(r.key("v", 1)) != said(r.key("v", 0)))
        assertTrue(said(r.keyOf(KeyType.SPACE, 1)) != said(r.keyOf(KeyType.SPACE, 0)))
        // both copies are in the reading order and found under the finger (explore by touch)
        val bounds = Rect()
        for (i in listOf(r.key("g", 0), r.key("g", 1), r.keyOf(KeyType.SPACE, 1))) {
            provider.createAccessibilityNodeInfo(i)!!.getBoundsInParent(bounds)
            val (cx, cy) = r.at(i)
            assertTrue(bounds.contains(cx.toInt(), cy.toInt()), "key $i where it is drawn: $bounds")
        }
        val whole = rig(split = false)
        val wholeProvider = androidx.core.view.ViewCompat.getAccessibilityDelegate(whole.view)!!.getAccessibilityNodeProvider(whole.view)!!
        assertEquals(said(r.key("g", 0)), wholeProvider.createAccessibilityNodeInfo(whole.key("g"))!!.contentDescription.toString(), "the left copy reads as on the whole keyboard")
    }

    // the same view split and then whole again lays out as a view never split (against the recorded keyboard of before the
    // split keyboard: Off018BaselineTest)
    @Test fun turningTheSplitOffGivesBackTheWholeKeyboard() {
        val split = rig()
        split.view.setSplit(false); split.layoutView()
        val whole = rig(split = false)
        for (i in whole.layout.keys.indices) assertEquals(whole.rect(i), split.rect(i), "key $i")
        assertFalse(split.view.isSplit)
    }
}
