package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.SwipeEngine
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
        engineFactory = { SwipeEngine.geometricOnly() },
        executorFactory = { SwipeTypingController.singleThread().also { executor = it } },
    )

    private val outputs = ArrayList<List<String>>()

    /** What the view was told to show, in order (null: hide). */
    private val shown = ArrayList<String?>()

    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry().first

    init {
        ctl.output = SwipeTypingController.Output { outputs += it }
        ctl.preview = { shown += it }
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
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
        assertTrue(stroke("something"))
        assertEquals(0, asked)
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
