package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.EmissionModel
import io.github.namanwtf.kaon.swipe.Emissions
import io.github.namanwtf.kaon.swipe.GeometricEmissionModel
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeFeaturizer
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the swipe engine costs per keyboard show: built once, kept for a grace period after hiding, freed by one timer. */
class SwipeGraceTest {

    /** A timer that only runs a task when the test says that the time has come. */
    private class FakeTimer : SwipeTypingController.SwipeReleaseTimer {
        val tasks = ArrayList<Pair<Long, Runnable>>()
        override fun postDelayed(delayMs: Long, task: Runnable) { tasks += delayMs to task }
        override fun cancel(task: Runnable) { tasks.removeAll { it.second === task } }
        fun fire() {
            val due = tasks.toList()
            tasks.clear()
            due.forEach { it.second.run() }
        }
    }

    /** A model that behaves like the geometric one and counts how often it was closed. */
    private class CountingModel(private val closed: AtomicInteger) : EmissionModel, Closeable {
        private val inner = GeometricEmissionModel()
        override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions =
            inner.emit(features, paddedLayout)
        override fun close() { closed.incrementAndGet() }
    }

    /** The real single-thread executor, counting every task submitted to it. */
    private class CountingExecutor(private val inner: ExecutorService, private val submitted: AtomicInteger) : ExecutorService by inner {
        override fun execute(command: Runnable) {
            submitted.incrementAndGet()
            inner.execute(command)
        }
    }

    private val loads = AtomicInteger()
    private val jobs = AtomicInteger()
    private val engines = AtomicInteger()
    private val closed = AtomicInteger()
    private val executors = ArrayList<ExecutorService>()
    private val timer = FakeTimer()
    private val source = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = languageId.startsWith("en_")
        override fun load(languageId: String): List<Pair<String, Int>> {
            loads.incrementAndGet()
            return SwipeTestSupport.englishWords
        }
    }
    private var received: List<String>? = null
    private var latch = CountDownLatch(1)

    private val ctl = SwipeTypingController(
        words = source,
        deliver = { it.run() },
        guard = OpenNeuralGuard,
        engineFactory = { engines.incrementAndGet(); SwipeEngine(CountingModel(closed)) },
        executorFactory = { SwipeTypingController.singleThread().also { executors += it }.let { CountingExecutor(it, jobs) } },
        timer = timer,
    ).also {
        it.output = SwipeTypingController.Output { w -> received = w; latch.countDown() }
    }

    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry().first

    @AfterTest
    fun tearDown() {
        ctl.release()
        executors.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    private fun enable() {
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
    }

    /** Waits until everything queued on the current worker has run. */
    private fun drain() {
        val done = CountDownLatch(1)
        executors.last().execute { done.countDown() }
        assertTrue(done.await(10, TimeUnit.SECONDS))
    }

    private fun swipe(word: String): List<String>? {
        val pts = SwipeTestSupport.trace(geo, word)
        latch = CountDownLatch(1)
        received = null
        ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
        for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
        val last = pts.last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false))
        latch.await(10, TimeUnit.SECONDS)
        return received
    }

    @Test
    fun warmingUpTwiceForTheSameKeyboardSubmitsOneJob() {
        enable() // onLetterKeys warms up
        ctl.warmUp() // onStartInputView warms up too
        ctl.warmUp()
        assertEquals(1, jobs.get(), "warm-ups for the same keyboard must not queue more work")
        drain()
        assertEquals(1, jobs.get())
        assertEquals(1, engines.get())
        assertEquals(1, loads.get())
        assertEquals(1, executors.size)
    }

    @Test
    fun aLanguageChangeWarmsUpAgain() {
        enable()
        drain()
        ctl.languageId = "en_dvorak"
        ctl.warmUp()
        drain()
        assertEquals(2, loads.get(), "the lexicon of the new language is built")
        assertEquals(1, engines.get(), "the model is reused")
    }

    @Test
    fun nothingIsBuiltWhenSwipeTypingIsOffOrTheFieldForbidsIt() {
        ctl.allowed = false
        ctl.onLetterKeys(geo)
        ctl.warmUp()
        assertTrue(executors.isEmpty())
        assertEquals(0, engines.get())
        assertEquals(0, loads.get())
    }

    @Test
    fun hidingKeepsTheEngineUntilTheTimerFires() {
        enable()
        drain()
        ctl.hide()
        assertEquals(1, timer.tasks.size)
        assertEquals(SwipeTypingController.GRACE_MS, timer.tasks[0].first)
        assertFalse(executors[0].isShutdown, "still alive during the grace period")
        assertEquals(0, closed.get())

        timer.fire()
        assertTrue(executors[0].isShutdown)
        assertTrue(executors[0].awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, closed.get(), "the model is closed when the grace period is over")
    }

    @Test
    fun theGracePeriodIsBetween30And60Seconds() {
        assertTrue(SwipeTypingController.GRACE_MS in 30_000L..60_000L)
    }

    @Test
    fun aQuickReshowReusesTheEngineAndCancelsTheRelease() {
        enable()
        drain()
        ctl.hide()
        ctl.warmUp() // the keyboard is shown again
        assertTrue(timer.tasks.isEmpty(), "the pending release is cancelled")
        drain()
        assertEquals(1, engines.get())
        assertEquals(1, loads.get())
        assertEquals(1, executors.size)
        assertFalse(executors[0].isShutdown)
        assertNotNull(swipe("hello"))
        assertEquals(1, engines.get(), "the first swipe after the re-show builds nothing")
    }

    @Test
    fun aLateReshowAfterTheReleaseBuildsAgain() {
        enable()
        drain()
        ctl.hide()
        timer.fire()
        ctl.warmUp()
        drain()
        assertEquals(2, engines.get())
        assertEquals(2, loads.get())
        assertEquals(2, executors.size)
        assertEquals(1, closed.get())
    }

    @Test
    fun hidingTwiceArmsOnlyOneTimer() {
        enable()
        drain()
        ctl.hide()
        ctl.hide()
        assertEquals(1, timer.tasks.size)
    }

    @Test
    fun hidingWithNothingBuiltArmsNoTimer() {
        ctl.hide()
        assertTrue(timer.tasks.isEmpty())
    }

    @Test
    fun destroyFreesEverythingAtOnceAndCancelsTheTimer() {
        enable()
        drain()
        ctl.hide()
        ctl.release()
        assertTrue(timer.tasks.isEmpty())
        assertTrue(executors[0].isShutdown)
        assertTrue(executors[0].awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, closed.get())
    }

    @Test
    fun switchingSwipeTypingOffFreesTheEngine() {
        enable()
        drain()
        ctl.allowed = false
        assertTrue(executors[0].isShutdown)
        assertTrue(executors[0].awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, closed.get())
        assertNull(timer.tasks.firstOrNull())
    }

    @Test
    fun withoutATimerHidingFreesAtOnce() {
        val plain = SwipeTypingController(
            words = source,
            deliver = { it.run() },
            guard = OpenNeuralGuard,
            engineFactory = { engines.incrementAndGet(); SwipeEngine.geometricOnly() },
            executorFactory = { SwipeTypingController.singleThread().also { executors += it } },
        )
        plain.allowed = true
        plain.languageId = "en_qwerty"
        plain.onLetterKeys(geo)
        drain()
        plain.hide()
        assertTrue(executors.last().isShutdown)
    }
}
