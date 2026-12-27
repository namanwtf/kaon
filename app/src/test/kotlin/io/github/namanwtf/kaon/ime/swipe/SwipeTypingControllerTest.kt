package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.SwipeEngine
import java.util.concurrent.AbstractExecutorService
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

/** Drives the controller the way the keyboard view does, with synthetic strokes through the key centres of real words. */
class SwipeTypingControllerTest {

    private val seedWords by lazy { SwipeTestSupport.englishWords }
    private val loads = AtomicInteger()
    private val engines = AtomicInteger()
    private val executors = ArrayList<ExecutorService>()

    /** Jobs handed to the controller's worker thread (the warm-up, each decode). */
    private val tasks = AtomicInteger()

    /** The controller's executor, counting what it is given. */
    private class Counting(private val d: ExecutorService, private val n: AtomicInteger) : AbstractExecutorService() {
        override fun execute(command: Runnable) {
            n.incrementAndGet()
            d.execute(command)
        }
        override fun shutdown() = d.shutdown()
        override fun shutdownNow(): MutableList<Runnable> = d.shutdownNow()
        override fun isShutdown() = d.isShutdown
        override fun isTerminated() = d.isTerminated
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = d.awaitTermination(timeout, unit)
    }

    /** Waits until the worker thread has done everything it was given so far (it runs one job at a time, in order). */
    private fun awaitWorker() {
        val e = executors.single()
        val done = CountDownLatch(1)
        e.execute { done.countDown() }
        assertTrue(done.await(30, TimeUnit.SECONDS), "the worker finished its jobs")
    }

    @Volatile private var wordsVersion = 0L

    /** Set: a load waits for it (a rebuild that takes long). */
    @Volatile private var loadGate: CountDownLatch? = null

    private val source = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = languageId.startsWith("en_")
        override fun version(languageId: String) = wordsVersion
        override fun load(languageId: String): List<Pair<String, Int>> {
            loads.incrementAndGet()
            loadGate?.await(30, TimeUnit.SECONDS)
            return seedWords
        }
    }

    /** The one-off threads the controller built lexicons on again. */
    private val rebuilds = java.util.Collections.synchronizedList(ArrayList<ExecutorService>())

    /** Waits until every rebuild so far is done and swapped in. */
    private fun awaitRebuilds() {
        for (e in synchronized(rebuilds) { rebuilds.toList() }) assertTrue(e.awaitTermination(30, TimeUnit.SECONDS), "the rebuild ended")
        awaitWorker()
    }

    private var latch = CountDownLatch(1)
    private var received: List<String>? = null
    @Volatile
    private var lastEngine: SwipeEngine? = null
    private val deliveries = ArrayList<Runnable>()
    private var holdDeliveries = false

    private val ctl = SwipeTypingController(
        words = source,
        guard = OpenNeuralGuard,
        deliver = { r -> if (holdDeliveries) synchronized(deliveries) { deliveries += r } else r.run() },
        engineFactory = { engines.incrementAndGet(); SwipeEngine.geometricOnly().also { lastEngine = it } },
        executorFactory = { Counting(SwipeTypingController.singleThread(), tasks).also { executors += it } },
        rebuildExecutorFactory = { SwipeTypingController.rebuildThread().also { rebuilds += it } },
    ).also {
        it.output = SwipeTypingController.Output { w ->
            received = w
            latch.countDown()
        }
    }

    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry().first

    @AfterTest
    fun tearDown() {
        loadGate?.countDown()
        ctl.release()
        executors.forEach { it.awaitTermination(5, TimeUnit.SECONDS) }
    }

    private fun swipe(word: String, shifted: Boolean = false, endEarly: Int = 0): Boolean {
        val pts = SwipeTestSupport.trace(geo, word)
        latch = CountDownLatch(1)
        received = null
        val (x0, y0, t0) = pts.first()
        ctl.onStrokeStart(x0, y0, t0)
        for (p in pts.subList(1, pts.size - 1 - endEarly)) ctl.onStrokePoint(p.first, p.second, p.third)
        val last = pts[pts.size - 1 - endEarly]
        return ctl.onStrokeEnd(last.first, last.second, last.third, shifted)
    }

    private fun await(): List<String>? {
        latch.await(10, TimeUnit.SECONDS)
        return received
    }

    private fun enable() {
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
    }

    @Test
    fun aSwipeThroughTheKeysOfAWordProducesThatWord() {
        enable()
        for (w in listOf("hello", "world", "this", "from", "people")) {
            assertTrue(swipe(w), w)
            val result = assertNotNull(await(), "no result for $w")
            assertTrue(w in result, "$w not in $result")
            assertTrue(result.size <= 3)
        }
    }

    @Test
    fun theBestWordIsFirstForClearSwipes() {
        enable()
        swipe("hello")
        assertEquals("hello", await()?.first())
    }

    @Test
    fun shiftCapitalisesTheResults() {
        enable()
        swipe("hello", shifted = true)
        assertTrue(await()!!.all { it.first().isUpperCase() })
    }

    @Test
    fun nothingHappensWhileDisallowed() {
        ctl.allowed = false
        ctl.onLetterKeys(geo)
        assertFalse(ctl.isEnabled())
        assertFalse(swipe("hello"))
        assertEquals(0, engines.get())
        assertTrue(executors.isEmpty(), "no thread when switched off")
    }

    @Test
    fun languagesWithoutAWordListAreNotEnabled() {
        enable()
        ctl.languageId = "de_qwertz"
        assertFalse(ctl.isEnabled())
        assertFalse(swipe("hello"))
    }

    @Test
    fun withoutLetterKeysThereIsNothingToDecode() {
        ctl.allowed = true
        assertFalse(ctl.isEnabled())
        ctl.onLetterKeys(SwipeTestSupport.geometry(layer = io.github.namanwtf.kaon.keyboard.LayerKind.SYMBOLS1).first)
        assertFalse(ctl.isEnabled())
    }

    @Test
    fun aStrokeWithTooFewPointsIsHandedBackAsATap() {
        enable()
        ctl.onStrokeStart(10f, 10f, 0)
        assertFalse(ctl.onStrokeEnd(12f, 10f, 5, false))
        assertEquals(null, received)
    }

    @Test
    fun aManyPointStrokeShorterThanTheEngineTapLengthIsHandedBack() {
        enable()
        // a slide from one key to its neighbour: plenty of points, but under 1.2 key widths of path (the engine answers nothing)
        val (x0, y0) = SwipeTestSupport.centre(geo, 'g')
        val (x1, y1) = SwipeTestSupport.centre(geo, 'h')
        // the warm-up that enable() started (it builds the engine in the background) is over before the stroke, so what is
        // counted below is the stroke's doing alone, whatever the machine's load
        awaitWorker()
        val jobsBefore = tasks.get()
        val enginesBefore = engines.get()
        ctl.onStrokeStart(x0, y0, 0)
        for (i in 1..9) ctl.onStrokePoint(x0 + (x1 - x0) * i / 10f, y0 + (y1 - y0) * i / 10f, i * 10L)
        assertFalse(ctl.onStrokeEnd(x1, y1, 100, false), "the view must type the key under the finger")
        awaitWorker()
        assertEquals(null, received)
        assertEquals(jobsBefore + 1, tasks.get(), "nothing was decoded: the only job after the stroke is this test's own wait")
        assertEquals(enginesBefore, engines.get(), "and no engine was built for it")
    }

    @Test
    fun aTwoLetterPathBetweenNeighbouringKeysIsATapButALongerPathIsASwipe() {
        enable()
        assertFalse(swipe("as"), "neighbouring keys: one key width of path")
        assertTrue(swipe("is"), "two keys apart or more is a swipe")
        assertNotNull(await())
    }

    @Test
    fun aWordThatArrivesAfterOtherTextWasTypedIsDropped() {
        enable()
        holdDeliveries = true
        assertTrue(swipe("hello"))
        // the user taps a key before the decoder is done
        ctl.onTyping()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (synchronized(deliveries) { deliveries.isEmpty() } && System.nanoTime() < deadline) Thread.sleep(10) // the delivery is parked
        assertTrue(synchronized(deliveries) { deliveries.isNotEmpty() }, "the worker finished")
        synchronized(deliveries) { deliveries.forEach { it.run() } }
        assertEquals(null, received, "the word would have landed after the new text")
        // the next swipe is delivered normally
        holdDeliveries = false
        assertTrue(swipe("world"))
        assertTrue("world" in await().orEmpty())
    }

    @Test
    fun typingWhileAStrokeIsInProgressDoesNotSpoilTheStroke() {
        enable()
        val pts = SwipeTestSupport.trace(geo, "hello")
        latch = CountDownLatch(1)
        received = null
        ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
        ctl.onTyping() // a second finger typed while this one is still down
        for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
        val last = pts.last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false))
        assertTrue("hello" in await().orEmpty())
    }

    @Test
    fun aCancelledStrokeLeavesNothingBehind() {
        enable()
        val pts = SwipeTestSupport.trace(geo, "hello")
        ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
        for (p in pts.subList(1, 20)) ctl.onStrokePoint(p.first, p.second, p.third)
        ctl.onStrokeCancel()
        // the next stroke starts clean: a lone point afterwards is a tap, not the tail of the cancelled stroke
        ctl.onStrokeStart(5f, 5f, 99_000)
        assertFalse(ctl.onStrokeEnd(6f, 5f, 99_010, false))
    }

    @Test
    fun consecutiveSwipesDoNotMixPoints() {
        enable()
        swipe("hello")
        assertEquals("hello", await()?.first())
        swipe("world")
        assertEquals("world", await()?.first())
    }

    @Test
    fun theEngineAndLexiconAreBuiltOnceAndReused() {
        enable() // warms up
        swipe("hello")
        await()
        swipe("world")
        await()
        assertEquals(1, engines.get())
        assertEquals(1, loads.get())
        assertEquals(1, executors.size)
    }

    @Test
    fun theLexiconIsBuiltAgainWhenTheWordsChange() {
        enable()
        swipe("hello")
        await()
        assertEquals(1, loads.get())
        wordsVersion = 1 // a learned word was forgotten
        swipe("world")
        await()
        awaitRebuilds()
        assertEquals(2, loads.get(), "the next swipe reads the words again (in the background)")
        swipe("hello")
        await()
        awaitRebuilds()
        assertEquals(2, loads.get(), "and then keeps them")
        assertEquals(1, engines.get(), "the model is not loaded again")
    }

    @Test
    fun aSwipeRightAfterAWordIsLearnedDoesNotWaitForTheLexicon() {
        enable()
        swipe("hello")
        assertNotNull(await())
        val gate = CountDownLatch(1)
        loadGate = gate // building the lexicon again takes as long as the test likes
        wordsVersion = 1 // a word was learned
        val t0 = System.nanoTime()
        assertTrue(swipe("world"))
        val result = await()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(result.orEmpty().contains("world"), "decoded with the lexicon it had, while the new one is built: $result")
        gate.countDown()
        awaitRebuilds()
        assertEquals(2, loads.get())
        println("== swipe right after a word is learned: %d ms (the rebuild runs beside it)".format(ms))
    }

    @Test
    fun wordsLearnedInARowAndWhileALexiconIsBuiltCauseOneBuildEach() {
        enable()
        swipe("hello")
        await()
        assertEquals(1, loads.get())
        // three words learned in a row, then swipes: one build
        wordsVersion = 1; wordsVersion = 2; wordsVersion = 3
        for (w in listOf("world", "hello", "people")) { swipe(w); await() }
        awaitRebuilds()
        assertEquals(2, loads.get(), "one build for three words")
        // three more learned while a build takes long, each followed by a swipe: still one build under way
        val gate = CountDownLatch(1)
        loadGate = gate
        for ((i, w) in listOf("world", "hello", "people").withIndex()) {
            wordsVersion = 4L + i
            swipe(w)
            assertNotNull(await(), w)
            if (i == 0) {
                // the build runs on its own thread: wait until it has started reading the words before the next two are
                // learned (on a slow machine it may not have yet, and would then read all three at once)
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (loads.get() < 3 && System.nanoTime() < until) Thread.sleep(5)
                assertEquals(3, loads.get(), "the build has started")
            }
        }
        assertEquals(3, loads.get(), "one build under way, not three")
        gate.countDown()
        loadGate = null
        awaitRebuilds()
        // it read the words at its start: the next swipe brings in the last two words with one more build
        swipe("hello"); await(); awaitRebuilds()
        swipe("world"); await(); awaitRebuilds()
        assertEquals(4, loads.get())
    }

    @Test
    fun hidingDropsARebuildAndTheNextUseStartsIt() {
        enable()
        swipe("hello")
        await()
        val gate = CountDownLatch(1)
        loadGate = gate
        wordsVersion = 1
        swipe("world")
        await()
        ctl.hide() // no timer here: frees everything at once
        gate.countDown()
        loadGate = null
        for (e in synchronized(rebuilds) { rebuilds.toList() }) assertTrue(e.awaitTermination(30, TimeUnit.SECONDS), "the rebuild thread ended")
        assertTrue(rebuilds.all { it.isTerminated }, "no thread left once hidden")
    }

    @Test
    fun warmUpPreparesBeforeTheFirstSwipe() {
        enable()
        ctl.release() // queues the teardown behind the warm-up job
        executors[0].awaitTermination(10, TimeUnit.SECONDS)
        assertEquals(1, engines.get())
        assertEquals(1, loads.get())
    }

    @Test
    fun noThreadAndNoModelUntilKeyboardIsUsed() {
        assertEquals(0, engines.get())
        assertTrue(executors.isEmpty())
        ctl.allowed = true
        assertTrue(executors.isEmpty(), "enabling alone starts nothing")
    }

    @Test
    fun releaseStopsTheThreadAndASwipeAfterwardsStartsANewOne() {
        enable()
        swipe("hello")
        await()
        ctl.release()
        assertTrue(executors[0].isShutdown)
        assertTrue(executors[0].awaitTermination(5, TimeUnit.SECONDS), "worker thread ended")
        swipe("world")
        assertEquals("world", await()?.first())
        assertEquals(2, executors.size)
        assertEquals(2, engines.get(), "the model is loaded again after the keyboard was hidden")
    }

    @Test
    fun resultsOfAnInvalidatedSwipeAreDropped() {
        enable()
        holdDeliveries = true
        swipe("hello")
        // wait for the worker to finish: the delivery is queued but not yet run
        val t0 = System.nanoTime()
        while (synchronized(deliveries) { deliveries.isEmpty() } && System.nanoTime() - t0 < 10e9) Thread.sleep(5)
        assertEquals(1, deliveries.size)
        ctl.invalidate() // e.g. the field changed meanwhile
        deliveries.forEach { it.run() }
        assertEquals(null, received)
    }

    @Test
    fun resultsOfASwipeStillCurrentAreDelivered() {
        enable()
        holdDeliveries = true
        swipe("hello")
        val t0 = System.nanoTime()
        while (synchronized(deliveries) { deliveries.isEmpty() } && System.nanoTime() - t0 < 10e9) Thread.sleep(5)
        deliveries.forEach { it.run() }
        assertEquals("hello", received?.first())
    }

    @Test
    fun aLongSlowStrokeStillDecodes() {
        enable()
        // stretch the trace to far more points than the buffer holds
        val pts = SwipeTestSupport.trace(geo, "hello")
        latch = CountDownLatch(1)
        received = null
        ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
        var t = pts[0].third
        for (i in 1 until pts.size) {
            val (ax, ay) = pts[i - 1].first to pts[i - 1].second
            val (bx, by) = pts[i].first to pts[i].second
            for (k in 1..60) {
                t += 2
                ctl.onStrokePoint(ax + (bx - ax) * k / 60f, ay + (by - ay) * k / 60f, t)
            }
        }
        val last = pts.last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, t + 2, false))
        assertTrue("hello" in await().orEmpty())
    }

    /** "Sharper swipe matching" off decodes as in 0.1.22: the setting reaches the engine before each stroke. */
    @Test
    fun theSharperMatchingSettingReachesTheEngine() {
        enable()
        swipe("hello")
        assertTrue("hello" in await().orEmpty())
        val engine = assertNotNull(lastEngine)
        assertEquals(false, engine.classic, "sharper matching is the default")
        ctl.classicMatching = true
        swipe("world")
        assertTrue("world" in await().orEmpty())
        assertEquals(true, engine.classic)
        ctl.classicMatching = false
        swipe("people")
        assertTrue("people" in await().orEmpty())
        assertEquals(false, engine.classic)
    }

    /** "Better short words" off decodes as in 0.1.26: the setting reaches the engine before each stroke, apart from the other. */
    @Test
    fun theShortWordsSettingReachesTheEngine() {
        enable()
        swipe("hello")
        assertTrue("hello" in await().orEmpty())
        val engine = assertNotNull(lastEngine)
        assertEquals(true, engine.shortWords, "better short words is the default")
        ctl.shortWords = false
        swipe("world")
        assertTrue("world" in await().orEmpty())
        assertEquals(false, engine.shortWords)
        assertEquals(false, engine.classic, "sharper matching is its own switch")
        ctl.shortWords = true
        swipe("people")
        assertTrue("people" in await().orEmpty())
        assertEquals(true, engine.shortWords)
    }

    /** "Better long words" off decodes as in 0.1.27: the setting reaches the engine before each stroke, apart from the others. */
    @Test
    fun theLongWordsSettingReachesTheEngine() {
        enable()
        swipe("hello")
        assertTrue("hello" in await().orEmpty())
        val engine = assertNotNull(lastEngine)
        assertEquals(true, engine.longWords, "better long words is the default")
        ctl.longWords = false
        swipe("world")
        assertTrue("world" in await().orEmpty())
        assertEquals(false, engine.longWords)
        assertEquals(true, engine.shortWords, "better short words is its own switch")
        assertEquals(false, engine.classic, "sharper matching is its own switch")
        ctl.longWords = true
        swipe("people")
        assertTrue("people" in await().orEmpty())
        assertEquals(true, engine.longWords)
    }

    /** "Sharper word choice" off decodes as in 0.1.37: the setting reaches the engine before each stroke, apart from the others. */
    @Test
    fun theWordChoiceSettingReachesTheEngine() {
        enable()
        swipe("hello")
        assertTrue("hello" in await().orEmpty())
        val engine = assertNotNull(lastEngine)
        assertEquals(true, engine.rerank, "sharper word choice is the default")
        ctl.rerank = false
        swipe("world")
        assertTrue("world" in await().orEmpty())
        assertEquals(false, engine.rerank)
        assertEquals(true, engine.longWords, "better long words is its own switch")
        assertEquals(false, engine.classic, "sharper matching is its own switch")
        ctl.rerank = true
        swipe("people")
        assertTrue("people" in await().orEmpty())
        assertEquals(true, engine.rerank)
    }

    /**
     * "Learn where you swipe": the offset is asked once a stroke, and the stroke is decoded moved back by it (a stroke drawn a
     * third of a row low reads as drawn on the keys); with no source or no answer the stroke is decoded as drawn.
     */
    @Test
    fun theLearnedOffsetMovesTheStrokeBackBeforeItIsDecoded() {
        enable()
        swipe("hello")
        val plain = await()
        assertEquals("hello", plain?.first())
        var asked = 0
        ctl.offsetSource = { asked++; null }
        swipe("hello")
        assertEquals(plain, await(), "no answer: decoded as drawn")
        assertEquals(1, asked, "asked once a stroke")
        // the same stroke, drawn far off to the right and below: moved back by what was learned, it reads as before
        val pitch = SwipeTestSupport.centre(geo, 'a').second - SwipeTestSupport.centre(geo, 'q').second
        val keyW = SwipeTestSupport.centre(geo, 'w').first - SwipeTestSupport.centre(geo, 'q').first
        val pts = SwipeTestSupport.trace(geo, "hello").map { Triple(it.first + 0.4f * keyW, it.second + 0.4f * pitch, it.third) }
        fun draw() {
            latch = CountDownLatch(1)
            received = null
            ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
            for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
            ctl.onStrokeEnd(pts.last().first, pts.last().second, pts.last().third, false)
        }
        ctl.offsetSource = { floatArrayOf(0.4f, 0.4f) }
        draw()
        assertEquals("hello", await()?.first(), "moved back onto the keys")
        ctl.offsetSource = { throw IllegalStateException("broken") }
        draw()
        assertNotNull(await(), "a failing source never loses the swipe")
    }
}
