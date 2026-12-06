package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.GeometricEmissionModel
import io.github.namanwtf.kaon.swipe.SwipeEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The controller with the native-crash guard: what is built when the keyboard shows, what only at the first swipe. */
class SwipeTypingGuardTest {

    private val words = SwipeTestSupport.englishWords
    private val executors = ArrayList<ExecutorService>()
    private val neuralBuilt = AtomicInteger()
    private val geometricBuilt = AtomicInteger()
    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry().first

    private class FakeGuard(var allow: Boolean = true, override var proven: Boolean = false) : NeuralGuard {
        val calls = ArrayList<String>()
        override fun mayUseNeural() = allow
        override fun beginFirstUse() { calls += "begin" }
        override fun endFirstUse(ran: Boolean) { calls += "end:$ran"; if (ran) proven = true }
    }

    private val source = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = true
        override fun load(languageId: String) = words
    }

    // an engine whose "neural" slot holds a model that never touches native code, so usesNeuralModel is true
    private fun neuralLooking() = SwipeEngine(GeometricEmissionModel()).also { neuralBuilt.incrementAndGet() }

    private fun controller(guard: NeuralGuard, wordSource: SwipeWordSource = source, onWords: (List<String>) -> Unit = {}) =
        SwipeTypingController(
            words = wordSource,
            deliver = { it.run() },
            engineFactory = ::neuralLooking,
            geometricFactory = { geometricBuilt.incrementAndGet(); SwipeEngine.geometricOnly() },
            executorFactory = { SwipeTypingController.singleThread().also { executors += it } },
            guard = guard,
        ).also {
            it.output = SwipeTypingController.Output(onWords)
            it.allowed = true
            it.languageId = "en_qwerty"
        }

    @AfterTest
    fun tearDown() {
        executors.forEach { it.shutdown(); it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    private fun swipe(c: SwipeTypingController, word: String) {
        val pts = SwipeTestSupport.trace(geo, word)
        c.onStrokeStart(pts.first().first, pts.first().second, pts.first().third)
        for (p in pts.subList(1, pts.size - 1)) c.onStrokePoint(p.first, p.second, p.third)
        c.onStrokeEnd(pts.last().first, pts.last().second, pts.last().third, false)
    }

    /** Waits until the worker has run everything queued so far. */
    private fun drain(c: SwipeTypingController) {
        val done = CountDownLatch(1)
        c.release() // queues the teardown behind the pending jobs, then stops the worker
        executors.forEach { it.awaitTermination(10, TimeUnit.SECONDS) }
        done.countDown()
    }

    @Test
    fun showingTheKeyboardDoesNotBuildTheModelUntilItIsProven() {
        val guard = FakeGuard(proven = false)
        val c = controller(guard)
        c.onLetterKeys(geo) // the keyboard lays out: warm-up
        drain(c)
        assertEquals(0, neuralBuilt.get(), "no model at show")
        assertEquals(0, geometricBuilt.get())
        assertTrue(guard.calls.isEmpty())
    }

    @Test
    fun theFirstSwipeBuildsTheModelInsideTheSentinelAndProvesIt() {
        val guard = FakeGuard(proven = false)
        val got = CountDownLatch(1)
        val c = controller(guard) { got.countDown() }
        c.onLetterKeys(geo)
        swipe(c, "hello")
        assertTrue(got.await(10, TimeUnit.SECONDS), "the swipe was decoded")
        assertEquals(1, neuralBuilt.get())
        assertEquals(listOf("begin", "end:true"), guard.calls)
        assertTrue(guard.proven)
        c.release()
    }

    @Test
    fun onceProvenShowingTheKeyboardWarmsTheModelUp() {
        val guard = FakeGuard(proven = true)
        val c = controller(guard)
        c.onLetterKeys(geo)
        drain(c)
        assertEquals(1, neuralBuilt.get())
        assertTrue(guard.calls.isEmpty(), "a proven model is not bracketed any more")
    }

    @Test
    fun withSwipeTypingOffNoEngineIsEverBuilt() {
        val guard = FakeGuard(proven = true)
        val c = controller(guard)
        c.allowed = false // the shipped default
        c.onLetterKeys(geo)
        c.warmUp()
        swipe(c, "hello") // the view does not collect strokes when it is off, but even if one arrived
        drain(c)
        assertEquals(0, neuralBuilt.get())
        assertEquals(0, geometricBuilt.get())
        assertTrue(guard.calls.isEmpty())
    }

    @Test
    fun switchingSwipeTypingOnAtRuntimeBuildsTheModelAtTheFirstSwipe() {
        val guard = FakeGuard(proven = false)
        val got = CountDownLatch(1)
        val c = controller(guard) { got.countDown() }
        c.allowed = false
        c.onLetterKeys(geo)
        assertEquals(0, neuralBuilt.get())
        // the settings switch is flipped: the service sets `allowed` and asks for the warm-up, as it does when a field starts
        c.allowed = true
        c.warmUp()
        swipe(c, "hello")
        assertTrue(got.await(10, TimeUnit.SECONDS), "the swipe was decoded")
        assertEquals(1, neuralBuilt.get(), "built once, at the first swipe, inside the guard")
        assertEquals(listOf("begin", "end:true"), guard.calls)
        c.release()
    }

    @Test
    fun whereTheGuardForbidsTheModelTheModelFreeEngineIsUsed() {
        val guard = FakeGuard(allow = false)
        val got = CountDownLatch(1)
        var result: List<String>? = null
        val c = controller(guard) { result = it; got.countDown() }
        c.onLetterKeys(geo)
        swipe(c, "hello")
        assertTrue(got.await(10, TimeUnit.SECONDS))
        assertEquals(0, neuralBuilt.get())
        assertEquals(1, geometricBuilt.get())
        assertNotNull(result)
        assertTrue(guard.calls.isEmpty())
        c.release()
    }

    @Test
    fun anErrorOnTheWorkerDoesNotEscapeIt() {
        val uncaught = ArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(uncaught) { uncaught += e } }
        try {
            val broken = object : SwipeWordSource {
                override fun isAvailable(languageId: String) = true
                override fun load(languageId: String): List<Pair<String, Int>> = throw NoClassDefFoundError("optional library")
            }
            val c = controller(FakeGuard(proven = true), broken)
            c.onLetterKeys(geo)
            swipe(c, "hello")
            drain(c)
            assertFalse(uncaught.isNotEmpty(), "uncaught: $uncaught")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }
}
