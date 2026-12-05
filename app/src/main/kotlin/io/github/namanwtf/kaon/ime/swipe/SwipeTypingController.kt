package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Swipe typing for the keyboard view: captures the stroke on the main thread (no allocation per point), decodes it on one
 * background thread and hands the words back on the main thread.
 *
 *  - The worker thread, the neural session and the lexicon exist only while the keyboard is shown: [warmUp] (or the first
 *    swipe) creates them, [release] closes everything and stops the thread. Nothing runs or polls in between.
 *  - Everything that touches the engine and the lexicon runs on the worker, one job at a time, so they need no locking.
 *  - A result is delivered only if the field, language or keyboard visibility did not change since the swipe ([invalidate],
 *    [release]); stale words are dropped.
 *  - The view only reports a stroke that left its first key, and a stroke that is too short for the engine is handed back
 *    (return false) so the view types the key under the finger.
 *
 * Main-thread API: everything except the internals of [decodeJob]. [deliver] must post to the main thread.
 */
class SwipeTypingController(
    private val words: SwipeWordSource,
    private val deliver: (Runnable) -> Unit,
    private val engineFactory: () -> SwipeEngine = { SwipeEngine.withBundledModel() },
    private val executorFactory: () -> ExecutorService = { singleThread() },
    private val topWords: Int = 3,
) : SwipeTypingHost {

    /** Receives the decoded words, best first, already cased. Called on the main thread. */
    fun interface Output {
        fun onSwipeWords(words: List<String>)
    }

    var output: Output? = null

    /** Switched by the service from the swipe preference and the field type; the view asks through [isEnabled]. */
    @Volatile
    var allowed = false

    /** Layout id of the keyboard, selects the word list. */
    @Volatile
    var languageId = "en_qwerty"

    /**
     * One worker thread and the state only it touches. A new one is made after [release], so the teardown job of the old
     * worker can never close what the new worker built.
     */
    private class Worker(val executor: ExecutorService) {
        var engine: SwipeEngine? = null
        var lexicon: SwipeLexicon? = null
        var lexiconKey: String? = null
    }

    // ---- main thread state ----
    private val buffer = StrokeBuffer()
    private var layout: SwipeLayout? = null
    private var worker: Worker? = null

    @Volatile
    private var generation = 0

    override fun isEnabled(): Boolean = allowed && layout != null && words.isAvailable(languageId)

    override fun onLetterKeys(geometry: LetterKeyGeometry) {
        layout = SwipeLayouts.fromGeometry(geometry)
        // the view lays out when the keyboard appears: that is the moment to get the model ready (idempotent)
        warmUp()
    }

    override fun onStrokeStart(x: Float, y: Float, timeMs: Long) {
        buffer.clear()
        buffer.add(x, y, timeMs)
    }

    override fun onStrokePoint(x: Float, y: Float, timeMs: Long) {
        buffer.add(x, y, timeMs)
    }

    override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean {
        buffer.addFinal(x, y, timeMs)
        val l = layout
        if (!isEnabled() || l == null || buffer.size < SwipeEngine.MIN_POINTS) {
            buffer.clear()
            return false
        }
        val stroke = buffer.snapshot()
        buffer.clear()
        val lang = languageId
        val gen = generation
        val ok = submit { w ->
            val result = decodeJob(w, stroke, l, lang, shifted)
            if (result.isNotEmpty()) deliver(Runnable { if (gen == generation) output?.onSwipeWords(result) })
        }
        return ok
    }

    override fun onStrokeCancel() {
        buffer.clear()
    }

    /** Starts loading the model and the lexicon in the background so the first swipe is not slow. No-op when disabled. */
    fun warmUp() {
        val l = layout ?: return
        if (!isEnabled()) return
        val lang = languageId
        submit { w -> prepare(w, l, lang) }
    }

    /** Drops results of swipes that are still being decoded, e.g. when the field or the language changed. */
    fun invalidate() {
        generation++
        buffer.clear()
    }

    /** The keyboard is hidden or the service ends: stop the thread and free the model and the lexicon. */
    fun release() {
        invalidate()
        val w = worker ?: return
        worker = null
        try {
            w.executor.execute {
                w.engine?.close()
                w.engine = null
                w.lexicon = null
                w.lexiconKey = null
            }
        } catch (_: RejectedExecutionException) {
            // already shut down
        }
        w.executor.shutdown()
    }

    private fun submit(job: (Worker) -> Unit): Boolean {
        val w = worker ?: Worker(executorFactory()).also { worker = it }
        return try {
            w.executor.execute {
                try {
                    job(w)
                } catch (_: Exception) {
                    // a failed swipe types nothing; the engine never throws, a word source might
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    // ---- worker thread ----

    private fun prepare(w: Worker, layout: SwipeLayout, lang: String) {
        val fresh = w.engine == null
        val eng = w.engine ?: engineFactory().also { w.engine = it }
        val lex = lexiconFor(w, layout, lang)
        if (fresh) {
            // one throw-away decode creates the native session now instead of during the first real swipe
            val n = WARM_POINTS
            val xs = FloatArray(n) { layout.originX + layout.width * (0.1f + 0.8f * it / (n - 1)) }
            val ys = FloatArray(n) { layout.originY + layout.height * 0.5f }
            val ts = LongArray(n) { it * 10L }
            eng.decode(xs, ys, ts, n, layout, lex, 1)
        }
    }

    private fun decodeJob(w: Worker, stroke: Stroke, layout: SwipeLayout, lang: String, shifted: Boolean): List<String> {
        val eng = w.engine ?: engineFactory().also { w.engine = it }
        val lex = lexiconFor(w, layout, lang)
        val candidates = eng.decode(stroke.xs, stroke.ys, stroke.ts, stroke.size, layout, lex)
        return SwipeResults.format(candidates, shifted, topWords, CaseText.localeOf(KdicDictionaries.languageOf(lang)))
    }

    private fun lexiconFor(w: Worker, layout: SwipeLayout, lang: String): SwipeLexicon {
        val key = lang + "|" + String(layout.letters)
        val cached = w.lexicon
        if (cached != null && key == w.lexiconKey) return cached
        val built = SwipeLexiconBuilder.build(layout.letters, words.load(lang))
        w.lexicon = built
        w.lexiconKey = key
        return built
    }

    companion object {
        private const val WARM_POINTS = 24

        /** A daemon thread at slightly below normal priority; it exists only while the keyboard is shown. */
        fun singleThread(): ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kaon-swipe").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }
    }
}
