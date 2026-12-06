package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.NoFlickWords
import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import java.io.InputStream
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The keyboard must never read the dictionary or the learned words on the typing thread: until the background load is
 * done it answers with what was typed and nothing else, then it says it is ready.
 */
class BackgroundLoadingTest {
    /** Runs tasks only when the test says so, on the calling thread. */
    private class ManualExecutor : AbstractExecutorService() {
        val queue = ArrayList<Runnable>()
        var down = false
        override fun execute(command: Runnable) {
            queue += command
        }

        fun runAll() {
            while (queue.isNotEmpty()) queue.removeAt(0).run()
        }

        override fun shutdown() {
            down = true
        }

        override fun shutdownNow(): MutableList<Runnable> {
            down = true
            return queue.toMutableList().also { queue.clear() }
        }

        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private class CountingSource : DictionarySource {
        val opened = AtomicInteger()
        override fun has(language: String) = PredictionTestSupport.source.has(language)
        override fun open(language: String): InputStream {
            opened.incrementAndGet()
            return PredictionTestSupport.source.open(language)
        }
    }

    private val source = CountingSource()
    private val dicts = KdicDictionaries(source)
    private val dir = PredictionTestSupport.tempDir()
    private val scheduler = PredictionTestSupport.ManualScheduler()
    private val store = PredictionTestSupport.store(dir, scheduler)
    private val executor = ManualExecutor()
    private val provider = KdicSuggestionProvider(dicts, store, loadOnCaller = false) { executor }

    @AfterTest
    fun tearDown() = provider.release()

    @Test
    fun suggestDoesNotReadAnythingOnTheCallingThreadAndAnswersWithTheTypedWord() {
        val out = provider.suggest(request("teh"))
        assertEquals(listOf("teh"), out.map { it.text }, "only what was typed while the dictionary loads")
        assertTrue(out.none { it.autoCorrect })
        assertEquals(0, source.opened.get(), "no file was opened by the question")
        assertNull(dicts.peek("en_qwerty"))
        assertEquals(emptyList(), provider.suggest(request("")), "and no next words yet")
    }

    @Test
    fun theLoadIsQueuedOnceNoMatterHowManyKeysAreTyped() {
        repeat(20) { provider.suggest(request("te")) }
        assertEquals(1, executor.queue.size)
    }

    @Test
    fun whenTheBackgroundLoadIsDoneTheListenerIsToldAndSuggestionsAppear() {
        var told = 0
        provider.setReadyListener { told++ }
        provider.suggest(request("teh"))
        executor.runAll()
        assertEquals(1, told)
        val out = provider.suggest(request("teh"))
        assertEquals("the", out[1].text)
        assertTrue(out[1].autoCorrect)
        assertEquals(1, source.opened.get())
        assertEquals(1, told, "a ready keyboard does not announce itself again")
    }

    @Test
    fun aLanguageWithoutADictionaryNeverQueuesAnything() {
        val out = provider.suggest(request("abc", language = "xx_nothing"))
        assertEquals(listOf("abc"), out.map { it.text })
        assertTrue(executor.queue.isEmpty())
    }

    @Test
    fun aDamagedDictionaryIsTriedOnceAndThenLeftAlone() {
        val broken = KdicDictionaries(object : DictionarySource {
            override fun has(language: String) = true
            override fun open(language: String): InputStream = "not a dictionary".byteInputStream()
        })
        val p = KdicSuggestionProvider(broken, store, loadOnCaller = false) { executor }
        var told = 0
        p.setReadyListener { told++ }
        p.suggest(request("teh"))
        executor.runAll()
        assertEquals(0, told, "nothing to announce")
        p.suggest(request("teh"))
        assertTrue(executor.queue.isEmpty(), "no endless retries on every key")
    }

    @Test
    fun hidingTheKeyboardSavesButKeepsTheDictionaryInMemory() {
        provider.suggest(request("x"))
        executor.runAll()
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        provider.onHidden()
        scheduler.runAll()
        assertTrue(java.io.File(dir, "userdict_en.txt").isFile, "what was learned is written")
        assertNotNull(dicts.peek("en_qwerty"), "the dictionary stays for the next time the keyboard is shown")
        assertEquals("the", provider.suggest(request("teh"))[1].text, "and the next question is answered at once")
        assertEquals(1, source.opened.get(), "without reading the file again")
    }

    @Test
    fun releaseStillFreesEverything() {
        provider.suggest(request("x"))
        executor.runAll()
        provider.release()
        assertNull(dicts.peek("en_qwerty"))
        assertEquals(listOf("teh"), provider.suggest(request("teh")).map { it.text })
    }

    @Test
    fun peekNeverWaitsForAFileThatIsBeingRead() {
        val reading = CountDownLatch(1)
        val letGo = CountDownLatch(1)
        val slow = KdicDictionaries(object : DictionarySource {
            override fun has(language: String) = true
            override fun open(language: String): InputStream {
                reading.countDown()
                letGo.await(10, TimeUnit.SECONDS)
                return PredictionTestSupport.source.open("en")
            }
        })
        val loader = thread { slow.get("en_qwerty") }
        assertTrue(reading.await(10, TimeUnit.SECONDS))
        val started = System.nanoTime()
        assertNull(slow.peek("en_qwerty"))
        assertFalse(slow.isLoaded("en_qwerty"))
        assertTrue((System.nanoTime() - started) < TimeUnit.SECONDS.toNanos(2), "peek returned while the file was still being read")
        letGo.countDown()
        loader.join(10_000)
        assertNotNull(slow.peek("en_qwerty"))
        assertTrue(slow.isLoaded("en_qwerty"))
    }

    // ---- the flick-up words ----

    @Test
    fun flickWordsDoNotBuildTheEngineOnTheCallingThread() {
        val ex = ManualExecutor()
        val flick = KdicFlickPredictor(dicts, store, NoFlickWords, loadOnCaller = false) { ex }
        var told = 0
        flick.setReadyListener { told++ }
        assertEquals(emptyList(), flick.predict(request("th"), emptyList()))
        assertEquals(0, source.opened.get())

        flick.prepare("en_qwerty")
        ex.runAll()
        assertEquals(1, told)
        assertTrue(flick.predict(request("th"), emptyList()).isNotEmpty(), "ready: the words are there")
        assertEquals(1, source.opened.get())
    }

    @Test
    fun flickWordsAskTheFallbackWhereThereIsNoDictionary() {
        val flick = KdicFlickPredictor(dicts, store, object : io.github.namanwtf.kaon.gesture.FlickPredictor {
            override fun predict(request: SuggestionRequest, candidates: List<Candidate>) =
                listOf(io.github.namanwtf.kaon.gesture.FlickWord("q", "quokka"))
        }, loadOnCaller = false) { ManualExecutor() }
        assertEquals("quokka", flick.predict(request("q", language = "xx_nothing"), emptyList()).single().word)
    }
}
