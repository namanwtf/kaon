package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.EmissionModel
import io.github.namanwtf.kaon.swipe.Emissions
import io.github.namanwtf.kaon.swipe.GeometricEmissionModel
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeFeaturizer
import io.github.namanwtf.kaon.swipe.SwipePrior
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The word shown above the finger while swiping ("Show the word as you swipe"), the sentence context ("Pick swiped words by
 * the sentence") and caps lock, driven like the keyboard view drives the controller. What the worker hands back is run here,
 * on the test thread, as the main thread would run it.
 */
class SwipePreviewAndContextTest {

    /** Decodes the engine ran (each runs the emission model once). */
    private val decodes = AtomicInteger()
    private var executor: ExecutorService? = null
    private val deliveries = ArrayList<Runnable>()

    private val source = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = languageId.startsWith("en_")
        override fun version(languageId: String) = 0L
        override fun load(languageId: String): List<Pair<String, Int>> = SwipeTestSupport.englishWords
    }

    private val ctl = SwipeTypingController(
        words = source,
        guard = OpenNeuralGuard,
        deliver = { r -> synchronized(deliveries) { deliveries += r } },
        engineFactory = { countingEngine() },
        executorFactory = { SwipeTypingController.singleThread().also { executor = it } },
    )

    private fun countingEngine(): SwipeEngine {
        val inner = GeometricEmissionModel()
        return SwipeEngine(null, object : EmissionModel {
            override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions {
                decodes.incrementAndGet()
                return inner.emit(features, paddedLayout)
            }
        })
    }

    private val outputs = ArrayList<List<String>>()

    /** What the view was told to show, in order (null: hide). */
    private val shown = ArrayList<String?>()

    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry().first

    init {
        ctl.output = SwipeTypingController.Output { outputs += it }
        ctl.preview = { shown += it }
        ctl.allowed = true
        ctl.contextAllowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
        settle() // the warm-up
    }

    @AfterTest
    fun tearDown() {
        ctl.release()
        executor?.awaitTermination(5, TimeUnit.SECONDS)
    }

    /** Lets the worker finish what it was given, then runs what it handed back (the main thread's part). */
    private fun settle() {
        val e = executor ?: return
        val done = CountDownLatch(1)
        e.execute { done.countDown() }
        assertTrue(done.await(30, TimeUnit.SECONDS))
        val run = synchronized(deliveries) { deliveries.toList().also { deliveries.clear() } }
        run.forEach { it.run() }
    }

    private fun stroke(
        word: String, shifted: Boolean = false, capsLock: Boolean = false, settleEachPoint: Boolean = true, end: Boolean = true,
    ): Boolean {
        val pts = SwipeTestSupport.trace(geo, word)
        val (x0, y0, t0) = pts.first()
        ctl.onStrokeStart(x0, y0, t0, shifted, capsLock)
        for (p in pts.subList(1, pts.size - 1)) {
            ctl.onStrokePoint(p.first, p.second, p.third)
            if (settleEachPoint) settle()
        }
        if (!end) return false
        val last = pts.last()
        return ctl.onStrokeEnd(last.first, last.second, last.third, shifted, capsLock).also { settle() }
    }

    @Test
    fun theWordSoFarIsShownWhileSwipingAndHiddenWhenTheFingerLifts() {
        ctl.previewEnabled = true
        assertTrue(stroke("something"))
        val words = shown.filterNotNull()
        assertTrue(words.isNotEmpty(), "a word was shown while swiping: $shown")
        assertEquals(null, shown.last(), "the word goes when the finger lifts")
        assertEquals("something", outputs.single().first())
        // the last word shown is what the stroke drew so far, and the typed word is the one of the whole stroke
        assertTrue(words.size <= SwipeTestSupport.trace(geo, "something").size)
    }

    @Test
    fun withThePreviewOffNothingIsDecodedWhileSwiping() {
        ctl.previewEnabled = false
        var asked = 0
        ctl.preview = { asked++ }
        val before = decodes.get()
        stroke("something", end = false)
        assertEquals(before, decodes.get(), "no decode while the finger moves")
        val last = SwipeTestSupport.trace(geo, "something").last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false, false))
        settle()
        assertEquals(before + 1, decodes.get(), "one decode when the finger lifts")
        assertEquals(0, asked)
        assertEquals("something", outputs.single().first())
    }

    @Test
    fun withThePreviewOnTheStrokeIsDecodedWhileSwiping() {
        ctl.previewEnabled = true
        val before = decodes.get()
        stroke("something", end = false)
        assertTrue(decodes.get() > before)
    }

    @Test
    fun theFirstWordShowsAsSoonAsTheStrokeIsLongEnough() {
        ctl.previewEnabled = true
        val (x0, y0) = SwipeTestSupport.centre(geo, 'g')
        val (x1, _) = SwipeTestSupport.centre(geo, 'k')
        ctl.onStrokeStart(x0, y0, 0, false, false)
        // the finger rests for 200 ms (a tap so far: nothing decoded), then moves three keys in 50 ms
        for (i in 1..20) ctl.onStrokePoint(x0, y0, i * 10L)
        settle()
        val before = decodes.get()
        for (i in 1..10) ctl.onStrokePoint(x0 + (x1 - x0) * i / 10f, y0, 200 + i * 5L)
        settle()
        assertTrue(decodes.get() > before, "the stroke so far is decoded once it is a swipe, without waiting another interval")
        assertTrue(shown.any { it != null })
        ctl.onStrokeCancel()
    }

    @Test
    fun aPreviewThatHasNotStartedWhenTheFingerLiftsIsSkipped() {
        ctl.previewEnabled = true
        // the worker is busy: the previews of this stroke wait behind it
        val gate = CountDownLatch(1)
        executor!!.execute { gate.await(30, TimeUnit.SECONDS) }
        val before = decodes.get()
        stroke("something", settleEachPoint = false, end = false)
        val last = SwipeTestSupport.trace(geo, "something").last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false, false))
        gate.countDown()
        settle()
        assertEquals(before + 1, decodes.get(), "only the finished stroke is decoded, its queued preview is not")
        assertEquals("something", outputs.single().first())
    }

    @Test
    fun aPreviewThatArrivesAfterTheStrokeEndedIsDropped() {
        ctl.previewEnabled = true
        // the previews are decoded but not handed back before the finger lifts
        stroke("something", settleEachPoint = false)
        assertTrue(shown.none { it != null }, "a stale preview must not be shown after the stroke: $shown")
        assertEquals("something", outputs.single().first())
    }

    @Test
    fun anAbandonedStrokeHidesItsWord() {
        ctl.previewEnabled = true
        stroke("something", end = false)
        assertTrue(shown.any { it != null })
        ctl.onStrokeCancel()
        settle()
        assertNull(shown.last())
        assertTrue(outputs.isEmpty())
    }

    @Test
    fun goingAwayHidesTheWord() {
        ctl.previewEnabled = true
        stroke("something", end = false)
        ctl.invalidate()
        settle()
        assertNull(shown.last())
    }

    @Test
    fun capsLockTypesTheWholeWordInCapitals() {
        assertTrue(stroke("hello", shifted = true, capsLock = true))
        assertEquals("HELLO", outputs.single().first())
        outputs.clear()
        assertTrue(stroke("hello", shifted = true, capsLock = false))
        assertEquals("Hello", outputs.single().first())
    }

    @Test
    fun theSentenceContextDecidesBetweenCandidates() {
        assertTrue(stroke("there"))
        val plain = outputs.single()
        val second = plain[1]
        assertNotEquals(second, plain[0])
        outputs.clear()
        var asked = 0
        ctl.priorSource = { lang ->
            asked++
            assertEquals("en_qwerty", lang)
            SwipePrior { s, _ -> if (s == second) 50.0 else 0.0 }
        }
        ctl.previewEnabled = true
        assertTrue(stroke("there"))
        assertEquals(second, outputs.single().first())
        assertEquals(1, asked, "the context is read once per stroke, previews included")
    }

    @Test
    fun theContextIsNotReadWhereItIsNotAllowed() {
        assertTrue(stroke("there"))
        val plain = outputs.single()
        outputs.clear()
        var asked = 0
        ctl.priorSource = { asked++; SwipePrior { s, _ -> if (s == plain[1]) 50.0 else 0.0 } }
        ctl.contextAllowed = false // off, incognito, or a field that asks for no learning
        ctl.previewEnabled = true
        assertTrue(stroke("there"))
        assertEquals(0, asked)
        assertEquals(plain, outputs.single())
    }

    @Test
    fun whileTheLastSwipedWordIsStillBeingDecodedTheNextStrokeHasNoContext() {
        var asked = 0
        ctl.priorSource = { asked++; null }
        // the first word is decoded but not yet typed (its word has not come back to the main thread)
        stroke("hello", settleEachPoint = false, end = false)
        val a = SwipeTestSupport.trace(geo, "hello").last()
        assertTrue(ctl.onStrokeEnd(a.first, a.second, a.third, false, false))
        assertEquals(1, asked, "the first stroke reads the context")
        asked = 0
        ctl.previewEnabled = true
        // the second stroke follows at once: the word before the cursor is not the word it follows
        val pts = SwipeTestSupport.trace(geo, "there")
        ctl.onStrokeStart(pts.first().first, pts.first().second, 1_000, false, false)
        for ((i, p) in pts.subList(1, pts.size - 1).withIndex()) ctl.onStrokePoint(p.first, p.second, 1_000 + (i + 1) * 100L)
        val b = pts.last()
        assertTrue(ctl.onStrokeEnd(b.first, b.second, 1_000 + pts.size * 100L, false, false))
        assertEquals(0, asked, "no context while a word is in flight")
        settle()
        assertEquals(2, outputs.size)
        // once the word is in, the next stroke reads the context again
        assertTrue(stroke("hello"))
        assertEquals(1, asked, "read once for the stroke, previews included")
    }

    @Test
    fun aKeyHeldDownWithThePreviewOnAllocatesNothing() {
        ctl.previewEnabled = true
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        val (x, y) = SwipeTestSupport.centre(geo, 'g')
        fun hold(t0: Long) {
            ctl.onStrokeStart(x, y, t0, false, false)
            // a finger held still: the stroke never gets long enough to be a swipe
            for (i in 1..400) ctl.onStrokePoint(x, y, t0 + i * 16L)
        }
        repeat(5) { hold(it * 100_000L); ctl.onStrokeCancel() } // warm up the code paths
        val start = bean.getThreadAllocatedBytes(id)
        hold(1_000_000L)
        val used = bean.getThreadAllocatedBytes(id) - start
        ctl.onStrokeCancel()
        assertEquals(0L, used, "bytes allocated while a key is held with the preview on")
        assertTrue(shown.isEmpty())
    }

    @Test
    fun noContextDecodesAsBefore() {
        assertTrue(stroke("there"))
        val plain = outputs.single()
        outputs.clear()
        ctl.priorSource = { null }
        assertTrue(stroke("there"))
        assertEquals(plain, outputs.single())
    }

    @Test
    fun aStrokeHandedBackAsATapDoesNotReadTheContext() {
        var asked = 0
        ctl.priorSource = { asked++; null }
        val (x0, y0) = SwipeTestSupport.centre(geo, 'g')
        val (x1, y1) = SwipeTestSupport.centre(geo, 'h')
        ctl.onStrokeStart(x0, y0, 0, false, false)
        for (i in 1..9) ctl.onStrokePoint(x0 + (x1 - x0) * i / 10f, y0 + (y1 - y0) * i / 10f, i * 10L)
        assertEquals(false, ctl.onStrokeEnd(x1, y1, 100, false, false))
        settle()
        assertEquals(0, asked)
        assertTrue(outputs.isEmpty())
    }

    @Test
    fun aFailingContextNeverLosesTheSwipe() {
        ctl.priorSource = { throw IllegalStateException("broken") }
        assertTrue(stroke("hello"))
        assertEquals("hello", outputs.single().first())
    }
}
