package io.github.namanwtf.kaon.gesture

import android.os.Looper
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.swipe.SwipeEngine
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Touch handling of the keyboard view that is not a gesture: strokes that are not swipes, stuck fingers, a resting finger, a page change. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewTouchFixesTest {

    private val executors = ArrayList<ExecutorService>()
    private val controllers = ArrayList<SwipeTypingController>()

    @After
    fun tearDown() {
        controllers.forEach { it.release() }
        executors.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    // ---- a stroke that is neither a tap nor a swipe still types ----

    @Test
    fun aSlideToTheNeighbourKeyTypesThatKeyEvenWhenTheStrokeIsPastTheViewsSlop() {
        val r = GestureRig(swipeTyping = true)
        val g = r.centre(r.indexOfLetter("g"))
        val h = r.centre(r.indexOfLetter("h"))
        // from near the right edge of g to the middle of h: about 60 px, past the 47 px at which the view starts a swipe
        r.drag(g.first + 45f, g.second, h.first - g.first - 45f + 10f, 0f, durationMs = 160)
        assertEquals(1, r.events.strokeEnds, "it was reported as a stroke")
        assertEquals(listOf("text:h"), r.events.log)
    }

    @Test
    fun aStrokeThatEndsOnAKeyWithAnActionOfItsOwnTypesTheKeyItStartedOn() {
        val r = GestureRig(swipeTyping = true)
        val m = r.centre(r.indexOfLetter("m"))
        val del = r.centre(r.indexOfType(KeyType.DELETE))
        r.drag(m.first + 45f, m.second, del.first - m.first - 45f, 0f, durationMs = 160)
        assertEquals(listOf("text:m"), r.events.log, "not a delete, not nothing")
    }

    @Test
    fun withTheRealControllerAShortSlideOnAWideKeyboardTypesTheKeyUnderTheFinger() {
        val r = GestureRig(swipeTyping = true)
        val ctl = realController(r)
        // the rig's keys are 108 px wide and 47 px tall: the view starts a swipe at 47 px, the decoder wants 1.2 key widths
        val g = r.centre(r.indexOfLetter("g"))
        val h = r.centre(r.indexOfLetter("h"))
        r.drag(g.first + 45f, g.second, h.first - g.first - 45f + 10f, 0f, durationMs = 160)
        assertEquals(listOf("text:h"), r.events.log)
        assertTrue(ctl.isEnabled())
    }

    private fun realController(r: GestureRig): SwipeTypingController {
        val ctl = SwipeTypingController(
            words = object : io.github.namanwtf.kaon.ime.swipe.SwipeWordSource {
                override fun isAvailable(languageId: String) = true
                override fun load(languageId: String) = SwipeTestSupport.englishWords
            },
            deliver = { it.run() },
            engineFactory = { SwipeEngine.geometricOnly() },
            guard = io.github.namanwtf.kaon.ime.swipe.OpenNeuralGuard,
            executorFactory = { SwipeTypingController.singleThread().also { executors += it } },
        )
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        controllers += ctl
        r.view.swipeHost = ctl // hears the letter keys at once
        return ctl
    }

    // ---- a lost UP or CANCEL ----

    @Test
    fun aTouchSequenceThatNeverEndedDoesNotTurnTheNextFirstFingerIntoASecondOne() {
        val r = GestureRig(swipeTyping = true)
        val a = GestureRig.Finger(0, r.centre(r.indexOfLetter("g")).first, r.centre(r.indexOfLetter("g")).second)
        r.send(1_000, 1_000, MotionEvent.ACTION_DOWN, listOf(a)) // and no UP, no CANCEL ever
        assertEquals(1, r.events.strokeStarts)
        val b = GestureRig.Finger(0, r.centre(r.indexOfLetter("h")).first, r.centre(r.indexOfLetter("h")).second)
        r.send(5_000, 5_000, MotionEvent.ACTION_DOWN, listOf(b)) // a new sequence
        assertEquals(2, r.events.strokeStarts, "the second touch started its own stroke")
        r.send(5_000, 5_040, MotionEvent.ACTION_UP, listOf(b))
        assertEquals(listOf("text:h"), r.events.log)
    }

    @Test
    fun gesturesWorkAgainAfterALostUp() {
        val r = GestureRig(swipeTyping = false)
        r.view.setFlickWords(listOf(io.github.namanwtf.kaon.gesture.FlickWord("g", "good")))
        val g = r.centre(r.indexOfLetter("g"))
        r.send(1_000, 1_000, MotionEvent.ACTION_DOWN, listOf(GestureRig.Finger(0, g.first, g.second))) // never lifted
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertTrue("word:good" in r.events.log, r.events.log.toString())
    }

    // ---- a resting second finger ----

    @Test
    fun aFingerThatLandsDuringASwipeIsIgnoredAndTheSwipeWordIsKept() {
        val r = GestureRig(swipeTyping = true)
        r.events.swipeWordFound = true
        // finger one glides left for 700 ms (three key heights, past the swipe slop after a third of it); finger two lands on "a" at 400 ms
        r.dragWithSecondFinger(r.indexOfLetter("g"), -3f, 0f, durationMs = 700, second = r.indexOfLetter("a"), secondDownMs = 400, secondHoldMs = 50)
        assertEquals(listOf("swipeWord"), r.events.log, "the word arrives and the resting finger types nothing")
        assertEquals(1, r.events.strokeEnds)
        assertEquals(0, r.events.strokeCancels)
    }

    @Test
    fun aFingerThatLandsBeforeTheFirstOneLeftItsKeyIsRollingTypingAsBefore() {
        val r = GestureRig(swipeTyping = true)
        r.rollingTap(r.indexOfLetter("t"), r.indexOfLetter("h"))
        assertEquals(listOf("text:t", "text:h"), r.events.log)
    }

    @Test
    fun theIgnoredFingerCanLiftFirstOrLastWithoutBreakingAnything() {
        val r = GestureRig(swipeTyping = true)
        r.events.swipeWordFound = true
        // the second finger stays down past the end of the first finger's swipe: dragWithSecondFinger lifts it before the first
        r.dragWithSecondFinger(r.indexOfLetter("g"), -3f, 0f, durationMs = 700, second = r.indexOfType(KeyType.SPACE), secondDownMs = 300, secondHoldMs = 1000)
        assertEquals(listOf("swipeWord"), r.events.log)
        // and the next touch is a normal one
        r.tap(r.indexOfLetter("e"))
        assertEquals(listOf("swipeWord", "text:e"), r.events.log)
    }

    // ---- the page changes under the finger ----

    @Test
    fun aTouchRightAfterSetLayoutToASmallerPageCannotIndexPastItsKeys() {
        val r = GestureRig()
        val big = r.layout
        val small = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false)
        assertTrue(small.keys.size < big.keys.size, "the test needs a page with fewer keys")
        val last = r.centre(big.keys.lastIndex) // where the old page had its last key
        r.view.setLayout(small) // not measured yet: the geometry still describes the old page
        val f = GestureRig.Finger(0, last.first, last.second)
        r.send(1_000, 1_000, MotionEvent.ACTION_DOWN, listOf(f))
        r.send(1_000, 1_040, MotionEvent.ACTION_UP, listOf(f))
        // no exception, and nothing from the old page is typed
        assertTrue(r.events.texts.isEmpty(), r.events.log.toString())
    }

    // ---- the back gesture ----

    @Test
    fun theEdgesOfTheKeysAreExcludedFromTheSystemBackGesture() {
        val r = GestureRig()
        val rects = ViewCompat.getSystemGestureExclusionRects(r.view)
        assertEquals(2, rects.size)
        val density = r.context.resources.displayMetrics.density
        val left = rects.first { it.left == 0 }
        val right = rects.first { it.right == r.view.width }
        assertEquals((32 * density).toInt(), left.width())
        assertEquals((32 * density).toInt(), right.width())
        assertTrue(left.height() > 0 && left.height() <= (200 * density).toInt(), "within the 200 dp the system honours")
        assertEquals(left.top, right.top)
        assertEquals(left.bottom, right.bottom)
    }

    @Test
    fun aTallKeyboardKeepsToTheSystemLimitAndKeepsTheBottomRows() {
        val r = GestureRig()
        val density = r.context.resources.displayMetrics.density
        r.view.heightPercent = 150
        r.view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        )
        r.view.layout(0, 0, r.view.measuredWidth, r.view.measuredHeight)
        val rects = ViewCompat.getSystemGestureExclusionRects(r.view)
        assertTrue(r.view.height > 200 * density, "the keyboard is taller than the limit: ${r.view.height}")
        for (rc in rects) assertTrue(rc.height() <= (200 * density).toInt() + 1, rc.toString())
        assertTrue(rects.all { it.bottom >= r.view.height - 8 * density }, "anchored to the bottom rows")
    }

    @Test
    fun theExclusionIsGivenAgainWhenTheViewIsAttached() {
        val r = GestureRig(attach = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        assertEquals(2, ViewCompat.getSystemGestureExclusionRects(r.view).size)
    }
}
