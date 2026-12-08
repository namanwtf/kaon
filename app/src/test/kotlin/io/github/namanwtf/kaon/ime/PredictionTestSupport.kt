package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/** Shared helpers for the prediction integration tests: the shipped dictionaries and a store that saves on demand. */
object PredictionTestSupport {
    private val dictDir = File("src/main/assets/dicts")

    val source = object : DictionarySource {
        override fun has(language: String) = File(dictDir, "$language.kdic").isFile
        override fun open(language: String): InputStream = File(dictDir, "$language.kdic").inputStream()
        override fun openShorthand(): InputStream = File("src/main/assets/shorthand/shorthand.txt").inputStream()
    }

    /** A scheduler that keeps scheduled tasks until the test runs them. */
    class ManualScheduler : SaveScheduler {
        val scheduled = ArrayList<Pair<Long, Runnable>>()
        var cancelled = 0
        var shutdowns = 0
        private val queued = ArrayList<Runnable>()

        override fun schedule(delayMs: Long, task: Runnable): Runnable {
            val entry = delayMs to task
            scheduled += entry
            return Runnable {
                if (scheduled.remove(entry)) cancelled++
            }
        }

        override fun run(task: Runnable) {
            queued += task
        }

        override fun shutdown() {
            shutdowns++
        }

        /** How many tasks [run] was given that have not run yet. */
        fun pending(): Int = queued.size

        /** Runs only what [run] was given (at once, in the background), not what waits for a delay. */
        fun runQueued() {
            while (queued.isNotEmpty()) queued.removeAt(0).run()
        }

        /** Runs what [run] was given, then the scheduled tasks. */
        fun runAll() {
            while (queued.isNotEmpty()) queued.removeAt(0).run()
            while (scheduled.isNotEmpty()) scheduled.removeAt(0).second.run()
        }
    }

    fun tempDir(): File = Files.createTempDirectory("kaon-learned").toFile().also { it.deleteOnExit() }

    fun store(dir: File = tempDir(), scheduler: SaveScheduler = ManualScheduler()) = UserDictionaryStore(dir, scheduler, 30_000L)

    fun provider(store: UserDictionaryStore = store(), dictionaries: KdicDictionaries = KdicDictionaries(source)) =
        KdicSuggestionProvider(dictionaries, store)

    /** The letter keys of a real shipped layout laid out on a phone-sized view. */
    fun keys(languageId: String = "en_qwerty"): LetterKeyGeometry = SwipeTestSupport.geometry(languageId).first

    fun request(
        composing: String,
        previous: List<String> = emptyList(),
        language: String = "en_qwerty",
        incognito: Boolean = false,
        autoCorrect: Boolean = true,
    ) = SuggestionRequest(composing, previous, language, "en-US", 3, incognito, autoCorrect)
}
