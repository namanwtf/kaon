package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeHandOffset
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipePrior
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Swipe typing for the keyboard view: captures the stroke on the main thread (no allocation per point), decodes it on one
 * background thread and hands the words back on the main thread.
 *
 *  - The worker thread, the neural session and the lexicon exist only while the keyboard is shown, and only when swipe
 *    typing is on for the field: [warmUp] (or the first swipe) creates them, [release] closes everything and stops the
 *    thread. [warmUp] does nothing when everything is ready already, so calling it on every show is free.
 *  - When the keyboard hides, [hide] keeps them for [GRACE_MS] by arming ONE one-shot timer (no polling, no repeating
 *    work) so that showing it again soon, which is what happens when switching between fields, does not rebuild the model
 *    and the lexicon. When the timer fires, or [release] is called (the service is destroyed, swipe typing is switched
 *    off), everything is freed. Without a timer, [hide] frees at once.
 *  - Everything that touches the engine and the lexicon runs on the worker, one job at a time, so they need no locking.
 *  - When the words change ([SwipeWordSource.version]: a word learned or forgotten), a swipe never waits for the lexicon to be
 *    built again: it is decoded with the lexicon it has, a removed word is filtered out of its results at once
 *    ([SwipeWordSource.offers]), and the new lexicon is built on a one-off low-priority thread ([rebuildExecutorFactory]) and
 *    swapped in on the worker when it is ready. Changes that come while it is built cause one more build at most, at the
 *    next swipe; [hide] drops a build in progress and the next swipe starts it again. Only a lexicon for other
 *    letters or another language (none to keep using) is built before the swipe is decoded.
 *  - A result is delivered only if the field, language or keyboard visibility did not change since the swipe ([invalidate],
 *    [release]) and nothing else was typed in between ([onTyping]); stale words are dropped.
 *  - The view only reports a stroke that left its first key, and a stroke that is too short for the engine
 *    ([SwipeEngine.isTap]) is handed back (return false) so the view types the key under the finger.
 *  - With [previewEnabled] ("Show the word as you swipe") the stroke so far is decoded while the finger moves, at most every
 *    [PREVIEW_INTERVAL_MS] and never more than one at a time, and the best word goes to [preview]; a preview never delays the
 *    word of the finished stroke by more than the one decode in flight. Nothing runs between swipes.
 *  - [priorSource] ("Pick swiped words by the sentence") is asked once per stroke, on the main thread, for what the sentence
 *    says about the next word ([SwipePrior]); null decodes as 0.1.13 did.
 *
 * Main-thread API: everything except the internals of [decodeJob]. [deliver] must post to the main thread.
 */
class SwipeTypingController(
    private val words: SwipeWordSource,
    private val deliver: (Runnable) -> Unit,
    private val engineFactory: () -> SwipeEngine = { SwipeEngine.withBundledModel() },
    private val geometricFactory: () -> SwipeEngine = { SwipeEngine.geometricOnly() },
    private val guard: NeuralGuard,
    private val executorFactory: () -> ExecutorService = { singleThread() },
    private val topWords: Int = 3,
    private val timer: SwipeReleaseTimer? = null,
    private val graceMs: Long = GRACE_MS,
    /** A thread for one rebuild of the lexicon; shut down after it (see the class comment). */
    private val rebuildExecutorFactory: () -> ExecutorService = { rebuildThread() },
) : SwipeTypingHost {

    /** A one-shot timer on the main thread; a fake in the tests. */
    interface SwipeReleaseTimer {
        fun postDelayed(delayMs: Long, task: Runnable)
        fun cancel(task: Runnable)
    }

    /** Receives the decoded words, best first, already cased. Called on the main thread. */
    fun interface Output {
        fun onSwipeWords(words: List<String>)
    }

    var output: Output? = null

    /**
     * Told about a finished stroke right before its words go to [output], on the main thread: the stroke (the copy made for the
     * decode, not to be changed), the letter keys it was drawn on, the layout id and the words. For "Record my swipes to
     * improve swipe typing" ([SwipeRecorder]); null = nobody (the default).
     */
    fun interface StrokeOutput {
        fun onSwipeStroke(stroke: Stroke, layout: SwipeLayout, languageId: String, words: List<String>)
    }

    var strokeOutput: StrokeOutput? = null

    /** The word a swipe in progress would type, for the view to show above the finger; null hides it. Main thread. */
    var preview: ((String?) -> Unit)? = null

    /** "Show the word as you swipe". Main thread. */
    var previewEnabled = false

    /**
     * The sentence context of the next swiped word for a layout id, asked on the main thread once per stroke (when its first
     * preview or its end needs it), only while [contextAllowed]; null or a null answer decodes without context.
     */
    var priorSource: ((languageId: String) -> SwipePrior?)? = null

    /**
     * "Sharper swipe matching" is off: strokes are decoded as in 0.1.22 ([SwipeEngine.classic]). Set by the service; read on the
     * worker for each decode.
     */
    @Volatile
    var classicMatching = false

    /**
     * "Better short words" is on ([SwipeEngine.shortWords]); off, strokes are decoded as in 0.1.26. Set by the service; read on
     * the worker for each decode.
     */
    @Volatile
    var shortWords = true

    /**
     * "Better long words" is on ([SwipeEngine.longWords]); off, strokes are decoded as in 0.1.27. Set by the service; read on
     * the worker for each decode.
     */
    @Volatile
    var longWords = true

    /**
     * "Sharper word choice" is on ([SwipeEngine.rerank]); off, strokes are decoded as in 0.1.37. Set by the service; read on the
     * worker for each decode.
     */
    @Volatile
    var rerank = true

    /**
     * "Learn where you swipe": how far this user's strokes lie from the keys (`[key widths, row pitches]`,
     * [io.github.namanwtf.kaon.swipe.SwipeHandOffset]), asked on the main thread when a stroke is decoded; the stroke is moved
     * back by it before decoding (a copy: the stroke handed to [strokeOutput] stays as drawn). Null, or a null answer, decodes
     * the stroke as drawn, as in 0.1.37.
     */
    var offsetSource: (() -> FloatArray?)? = null

    /**
     * "Pick swiped words by the sentence" is on and the field may use what was learned (not incognito, not a field that asks
     * for no suggestions or no personalised learning). Set by the service with the field; main thread.
     */
    var contextAllowed = false

    /**
     * Switched by the service from the swipe preference and the field type; the view asks through [isEnabled]. Turning it
     * off frees the model and the lexicon at once.
     */
    @Volatile
    var allowed = false
        set(value) {
            val was = field
            field = value
            if (was && !value) release()
        }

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
        /** The language and letters [lexicon] was built for, without the words' version. */
        var lexiconLetters: String? = null

        // the rebuild in the background: guarded by this worker's monitor (the worker thread and hide on the main thread)
        var rebuilding = false
        var rebuildToken = 0
        var rebuilder: ExecutorService? = null

        /** Drops a rebuild in progress: its lexicon is not swapped in, and its thread ends after it. */
        fun cancelRebuild() = synchronized(this) {
            rebuildToken++
            rebuilding = false
            rebuilder?.shutdownNow()
            rebuilder = null
        }
    }

    // ---- main thread state ----
    private val buffer = StrokeBuffer()
    private var layout: SwipeLayout? = null
    private var worker: Worker? = null

    /** What [worker] has been asked to prepare (language and letters), so that [warmUp] can tell when nothing is left to do. */
    private var warmKey: String? = null
    private val releaseTask = Runnable { release() }
    private var releasePending = false

    @Volatile
    private var generation = 0

    // ---- the stroke in progress (main thread) ----
    private var strokeId = 0
    private var strokeShifted = false
    private var strokeCapsLock = false
    private var strokePrior: SwipePrior? = null
    private var strokePriorAsked = false
    private var lastPreviewAt = Long.MIN_VALUE
    private var previewBusy = false
    private var previewShown = false

    /** Finished strokes handed to the worker, and those whose word has come back (main thread). */
    private var finalsSent = 0
    private var finalsBack = 0

    /** [strokeId] as the worker may read it: a preview that has not started when its stroke ended is skipped. */
    @Volatile
    private var liveStroke = 0

    override fun isEnabled(): Boolean = allowed && layout != null && words.isAvailable(languageId)

    /** The letter keys the view published last, so that [everyKey] can be applied to them again. */
    private var geometry: LetterKeyGeometry? = null

    /**
     * "Swipe through every key" on the Indian-script layouts ([SwipeLayouts.fromGeometry]); off, their keys are those of 0.1.39.
     * Every other layout is the same either way. Set by the service; main thread.
     */
    var everyKey = true
        set(value) {
            if (field == value) return
            field = value
            geometry?.let { layout = SwipeLayouts.fromGeometry(it, value) }
        }

    override fun onLetterKeys(geometry: LetterKeyGeometry) {
        this.geometry = geometry
        layout = SwipeLayouts.fromGeometry(geometry, everyKey)
        // the view lays out when the keyboard appears: that is the moment to get the model ready (idempotent)
        warmUp()
    }

    override fun onStrokeStart(x: Float, y: Float, timeMs: Long) = onStrokeStart(x, y, timeMs, false, false)

    override fun onStrokeStart(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean) {
        endStroke()
        strokeShifted = shifted
        strokeCapsLock = capsLock && shifted
        lastPreviewAt = timeMs
        buffer.clear()
        buffer.add(x, y, timeMs)
    }

    override fun onStrokePoint(x: Float, y: Float, timeMs: Long) {
        buffer.add(x, y, timeMs)
        // the interval counts from the last preview (or the start of the stroke): a stroke that becomes long enough to be a
        // swipe gets its first word at once
        if (previewEnabled && !previewBusy && timeMs - lastPreviewAt >= PREVIEW_INTERVAL_MS) {
            val l = layout ?: return
            if (!buffer.mayBeSwipe(l)) return
            lastPreviewAt = timeMs
            previewNow(l)
        }
    }

    override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean =
        onStrokeEnd(x, y, timeMs, shifted, strokeCapsLock)

    override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean): Boolean {
        buffer.addFinal(x, y, timeMs)
        val asked = strokePriorAsked // a preview may have read the context already: the stroke reads it once
        val known = strokePrior
        endStroke()
        val l = layout
        if (!isEnabled() || l == null || buffer.size < SwipeEngine.MIN_POINTS) {
            buffer.clear()
            return false
        }
        val stroke = buffer.snapshot()
        buffer.clear()
        // too short for the decoder (the view starts a stroke after about one key height, the decoder wants 1.2 key widths,
        // which is further on a wide keyboard): the touch is typing, the view types the key under the finger
        if (SwipeEngine.isTap(stroke.xs, stroke.ys, stroke.size, l)) return false
        val prior = if (asked) known else askPrior()
        val offset = askOffset()
        val lang = languageId
        val gen = generation
        val allCaps = capsLock && shifted
        // counted only where the next stroke may read the context (see askPrior); otherwise an empty result posts nothing
        val track = contextAllowed
        val n = if (track) ++finalsSent else 0
        val ok = submit { w ->
            var result: List<String> = emptyList()
            try {
                result = decodeJob(w, stroke, l, lang, shifted, allCaps, prior, offset = offset)
            } finally {
                val words = result
                if (track || words.isNotEmpty()) deliver(Runnable {
                    if (n > finalsBack) finalsBack = n
                    if (words.isNotEmpty() && gen == generation) {
                        strokeOutput?.let { so -> runCatching { so.onSwipeStroke(stroke, l, lang, words) } }
                        output?.onSwipeWords(words)
                    }
                })
            }
        }
        if (!ok && track) finalsBack = finalsSent
        return ok
    }

    override fun onStrokeCancel() {
        endStroke()
        buffer.clear()
    }

    /** What "Learn where you swipe" knows of this user's strokes, or null (main thread). */
    private fun askOffset(): FloatArray? = try {
        offsetSource?.invoke()
    } catch (_: RuntimeException) {
        null // a help, never a reason to lose the swipe
    }

    /** The prior of the stroke in progress, asked for once (main thread). */
    private fun priorOfStroke(): SwipePrior? {
        if (!strokePriorAsked && finalsBack >= finalsSent) {
            strokePriorAsked = true
            strokePrior = askPrior()
        }
        return strokePrior
    }

    /**
     * What the sentence says about the stroke's word, or null. Nothing while the word of an earlier stroke is still being
     * decoded: that word is not in the text yet, so the word before the cursor is not the word this one follows.
     */
    private fun askPrior(): SwipePrior? {
        if (!contextAllowed || finalsBack < finalsSent) return null
        return try {
            priorSource?.invoke(languageId)
        } catch (_: RuntimeException) {
            null // the context is a help, never a reason to lose the swipe
        }
    }

    /** The stroke is over (or a new one starts): its previews are stale, the word above the finger goes. */
    private fun endStroke() {
        strokeId++
        liveStroke = strokeId
        previewBusy = false
        strokePrior = null
        strokePriorAsked = false
        if (previewShown) {
            previewShown = false
            preview?.invoke(null)
        }
    }

    /**
     * Decodes the stroke so far in the background and shows its best word above the finger (one decode at a time). Nothing is
     * copied or allocated until the stroke is long enough to be a swipe: a key held down costs nothing.
     */
    private fun previewNow(l: SwipeLayout) {
        val show = preview ?: return
        if (!isEnabled()) return
        val stroke = buffer.snapshot()
        val prior = priorOfStroke()
        val offset = askOffset()
        val lang = languageId
        val id = strokeId
        val shifted = strokeShifted
        val allCaps = strokeCapsLock
        previewBusy = true
        val ok = submit { w ->
            var word: String? = null
            try {
                // the finger lifted before this preview started: its word would be thrown away, and the stroke's own decode
                // must not wait for it
                if (id == liveStroke) word = decodeJob(w, stroke, l, lang, shifted, allCaps, prior, top = 1, offset = offset).firstOrNull()
            } finally {
                val found = word
                deliver(Runnable {
                    if (id != strokeId) return@Runnable // the stroke ended or another began: nothing to show
                    previewBusy = false
                    if (found != null) {
                        previewShown = true
                        show(found)
                    }
                })
            }
        }
        if (!ok) previewBusy = false
    }

    /**
     * Other text was typed after a stroke ended: a word that is still being decoded would land after that text, in the wrong
     * place. It is dropped (the swipe is lost, which is better than a word inserted out of order). A stroke that is in
     * progress is not touched.
     */
    override fun onTyping() {
        generation++
    }

    /**
     * Starts loading the model and the lexicon in the background so the first swipe is not slow. No-op when disabled and
     * when this language and layout are prepared (or being prepared) already. Cancels the release armed by [hide].
     */
    fun warmUp() {
        val l = layout ?: return
        if (!isEnabled()) return
        cancelPendingRelease()
        val lang = languageId
        val key = keyOf(l, lang)
        if (worker != null && warmKey == key) return
        if (submit { w -> prepare(w, l, lang) }) warmKey = key
    }

    /** Drops results of swipes that are still being decoded, e.g. when the field or the language changed. */
    fun invalidate() {
        generation++
        finalsBack = finalsSent
        endStroke()
        buffer.clear()
    }

    /**
     * The keyboard is hidden: drop what is in flight and free everything after [GRACE_MS] (at once without a timer).
     * A [warmUp] or a swipe before that keeps what is already built.
     */
    fun hide() {
        invalidate()
        // no work while hidden: a rebuild of the lexicon in progress is dropped, the next swipe or warm-up starts it again
        worker?.cancelRebuild()
        val t = timer
        if (t == null) {
            release()
            return
        }
        if (worker == null) return
        cancelPendingRelease()
        releasePending = true
        t.postDelayed(graceMs, releaseTask)
    }

    private fun cancelPendingRelease() {
        if (!releasePending) return
        releasePending = false
        timer?.cancel(releaseTask)
    }

    /** The service ends, swipe typing is off, or the grace period is over: stop the thread and free the model and the lexicon. */
    fun release() {
        invalidate()
        cancelPendingRelease()
        warmKey = null
        val w = worker ?: return
        worker = null
        w.cancelRebuild()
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
        cancelPendingRelease()
        val w = worker ?: Worker(executorFactory()).also { worker = it }
        return try {
            w.executor.execute {
                try {
                    job(w)
                } catch (_: Throwable) {
                    // A failed swipe types nothing. Swipe typing is optional: nothing it does, an Error included (a missing
                    // native library, an out of memory), may end the process that is also the keyboard.
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    // ---- worker thread ----

    private fun prepare(w: Worker, layout: SwipeLayout, lang: String) {
        val lex = lexiconFor(w, layout, lang)
        // Until the neural model has run once on this device, it is not built when the keyboard shows (see [NeuralGuard]):
        // the first swipe builds it. Opening the keyboard only ever loads words.
        if (w.engine == null && !guard.proven) return
        val fresh = w.engine == null
        val eng = engineOf(w)
        if (fresh) {
            // one throw-away decode creates the native session now instead of during the first real swipe
            val n = WARM_POINTS
            val xs = FloatArray(n) { layout.originX + layout.width * (0.1f + 0.8f * it / (n - 1)) }
            val ys = FloatArray(n) { layout.originY + layout.height * 0.5f }
            val ts = LongArray(n) { it * 10L }
            decodeGuarded(eng, xs, ys, ts, n, layout, lex, 1)
        }
    }

    /** The worker's engine: the neural one, or the model-free one where the guard says the model must not be used. */
    private fun engineOf(w: Worker): SwipeEngine = w.engine ?: run {
        val e = if (guard.mayUseNeural()) engineFactory() else geometricFactory()
        w.engine = e
        e
    }

    /** The first decode creates the native session: bracketed by the guard's sentinel until the model is proven. */
    private fun decodeGuarded(
        eng: SwipeEngine, xs: FloatArray, ys: FloatArray, ts: LongArray, n: Int,
        layout: SwipeLayout, lex: SwipeLexicon, topK: Int = SwipeEngine.DEFAULT_TOP_K, prior: SwipePrior? = null,
    ): List<io.github.namanwtf.kaon.swipe.SwipeCandidate> {
        eng.classic = classicMatching
        eng.shortWords = shortWords
        eng.longWords = longWords
        eng.rerank = rerank
        val first = eng.usesNeuralModel && !guard.proven
        if (first) guard.beginFirstUse()
        try {
            return eng.decode(xs, ys, ts, n, layout, lex, topK, prior)
        } finally {
            if (first) guard.endFirstUse(eng.neuralHasRun)
        }
    }

    private fun decodeJob(
        w: Worker, stroke: Stroke, layout: SwipeLayout, lang: String, shifted: Boolean, allCaps: Boolean = false,
        prior: SwipePrior? = null, top: Int = topWords, offset: FloatArray? = null,
    ): List<String> {
        val eng = engineOf(w)
        val lex = lexiconFor(w, layout, lang)
        val (xs, ys) = if (offset == null) stroke.xs to stroke.ys else SwipeHandOffset.shifted(stroke.xs, stroke.ys, stroke.size, layout, offset[0], offset[1])
        val candidates = decodeGuarded(eng, xs, ys, stroke.ts, stroke.size, layout, lex, prior = prior)
        // a word removed since the lexicon was built is never offered, also before the new one is ready
        val offered = if (candidates.all { words.offers(lang, it.surface) }) candidates else candidates.filter { words.offers(lang, it.surface) }
        return SwipeResults.format(offered, shifted, top, CaseText.localeOf(KdicDictionaries.languageOf(lang)), allCaps)
    }

    private fun keyOf(layout: SwipeLayout, lang: String) =
        lang + "|" + String(layout.letters) + if (layout.folds.isEmpty()) "" else "|" + layout.folds.entries.joinToString("") { "${it.key}${it.value}" }

    /**
     * The lexicon for [layout] and [lang]. The one built for these letters is used as it is, also when the words changed since:
     * a new one is then built in the background ([rebuildLater]). Only for other letters or another language is one built now.
     */
    private fun lexiconFor(w: Worker, layout: SwipeLayout, lang: String): SwipeLexicon {
        val letters = keyOf(layout, lang)
        val key = letters + "|" + words.version(lang)
        val cached = w.lexicon
        if (cached != null && key == w.lexiconKey) return cached
        if (cached != null && letters == w.lexiconLetters) {
            rebuildLater(w, layout, lang, letters)
            return cached
        }
        w.cancelRebuild() // built for other letters: of no use now
        val built = SwipeLexiconBuilder.build(layout.letters, words.load(lang), layout.folds)
        w.lexicon = built
        w.lexiconKey = key
        w.lexiconLetters = letters
        return built
    }

    /** Builds the lexicon of [letters] again on a one-off thread, unless that is under way, and swaps it in on the worker. */
    private fun rebuildLater(w: Worker, layout: SwipeLayout, lang: String, letters: String) {
        val token: Int
        val ex: ExecutorService
        synchronized(w) {
            if (w.rebuilding) return
            ex = try {
                rebuildExecutorFactory()
            } catch (_: Throwable) {
                return
            }
            w.rebuilding = true
            token = w.rebuildToken
            w.rebuilder = ex
        }
        val job = Runnable {
            try {
                // the version as the words are read: a change during the build makes the next swipe build once more
                val key = letters + "|" + words.version(lang)
                val list = words.load(lang)
                if (synchronized(w) { token != w.rebuildToken }) return@Runnable // hidden meanwhile: no build while hidden
                val built = SwipeLexiconBuilder.build(layout.letters, list, layout.folds)
                w.executor.execute {
                    synchronized(w) {
                        if (token != w.rebuildToken) return@execute // dropped (hidden, released, other letters)
                        w.rebuilding = false
                        w.rebuilder = null
                    }
                    if (w.lexiconLetters == letters) {
                        w.lexicon = built
                        w.lexiconKey = key
                    }
                }
            } catch (_: Throwable) {
                // the worker is gone, or the build failed: the lexicon in use stays; a later swipe tries again
                synchronized(w) {
                    if (token == w.rebuildToken) {
                        w.rebuilding = false
                        w.rebuilder = null
                    }
                }
            }
        }
        try {
            ex.execute(job)
        } catch (_: RejectedExecutionException) {
            synchronized(w) {
                if (token == w.rebuildToken) {
                    w.rebuilding = false
                    w.rebuilder = null
                }
            }
        }
        ex.shutdown() // the thread ends after this one build
    }

    companion object {
        private const val WARM_POINTS = 24

        /** The fewest milliseconds between two decodes of a stroke in progress for the word above the finger. */
        const val PREVIEW_INTERVAL_MS = 90L

        /** How long the model and the lexicon are kept after the keyboard hides, so a quick re-show does not rebuild them. */
        const val GRACE_MS = 45_000L

        /** A daemon thread at the lowest priority for one rebuild of the lexicon; it ends after it. */
        fun rebuildThread(): ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kaon-swipe-words").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }

        /** A daemon thread at slightly below normal priority; it exists only while the keyboard is shown. */
        fun singleThread(): ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kaon-swipe").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }
    }
}
