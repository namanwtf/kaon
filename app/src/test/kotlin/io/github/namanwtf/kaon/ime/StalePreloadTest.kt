package io.github.namanwtf.kaon.ime

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The background load a field start queues ([KdicSuggestionProvider.onInputStarted]) for a layout that is no longer the one in
 * use (a quick switch) does nothing when it finally runs: it would replace the dictionary in use with its own, and the
 * keyboard's questions (which read only the dictionary in memory) would find no word of the layout typed in. A provider that
 * loads on the calling thread (tests, tools) queues nothing at all.
 */
class StalePreloadTest {
    private val queue = ArrayList<Runnable>()

    /** Runs nothing by itself: the test decides when (and in which order) each queued load runs. */
    private val executor = object : AbstractExecutorService() {
        private var down = false
        override fun execute(command: Runnable) {
            queue += command
        }
        override fun shutdown() {
            down = true
        }
        override fun shutdownNow(): MutableList<Runnable> = ArrayList(queue).also { down = true }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private fun keyboardProvider() = KdicSuggestionProvider(
        KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.store(), loadOnCaller = false, executorFactory = { executor },
    )

    @Test
    fun aLateLoadOfTheLayoutBeforeDoesNotReplaceTheOneInUse() {
        val p = keyboardProvider()
        p.onInputStarted("en_qwerty", incognito = false)
        p.onInputStarted("de_qwertz", incognito = false)
        assertEquals(2, queue.size)
        // German's load runs first, English's (queued earlier, on a slow thread) after it
        val english = queue.removeAt(0)
        queue.removeAt(0).run()
        assertTrue(p.knowsWord("danke", "de_qwertz"))
        english.run()
        assertTrue(p.knowsWord("danke", "de_qwertz"), "the stale English load left German in place")
        assertFalse(p.knowsWord("thanks", "en_qwerty"), "and read nothing")
    }

    @Test
    fun theLoadOfTheLayoutInUseStillRuns() {
        val p = keyboardProvider()
        p.onInputStarted("de_qwertz", incognito = false)
        queue.removeAt(0).run()
        assertTrue(p.knowsWord("danke", "de_qwertz"))
    }

    @Test
    fun aProviderThatLoadsOnTheCallingThreadQueuesNothing() {
        val p = KdicSuggestionProvider(
            KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.store(), loadOnCaller = true,
            executorFactory = { error("nothing is loaded in the background") },
        )
        p.onInputStarted("en_qwerty", incognito = false)
        p.onInputStarted("de_qwertz", incognito = false)
        p.suggest(SuggestionRequest("dank", emptyList(), "de_qwertz", "de", 3, false, true))
        assertTrue(p.knowsWord("danke", "de_qwertz"))
    }
}
