package io.github.namanwtf.kaon.bench

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import io.github.namanwtf.kaon.gesture.NoFlickWords
import io.github.namanwtf.kaon.ime.KdicFlickPredictor
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.prediction.MixConfig
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Random

/**
 * Types the bench's sentences into Kaon's real typing brain ([InputLogic]) with the real prediction ([KdicSuggestionProvider],
 * the shipped dictionaries) and default settings, one sentence per fresh text field, and watches the suggestion bar (3 slots)
 * after every key. Each sentence starts with a fresh provider and nothing learned, so the numbers are those of a new install
 * and do not depend on the order of the sentences (Kaon learns a word after it was typed twice; within one sentence that
 * hardly happens).
 */
class Typist(
    private val dictionaries: KdicDictionaries,
    private val learnedDir: File,
    /** "Use where you tap to correct words" (on by default): off measures exactly the letters-only correction of 0.1.9. */
    private val spatial: Boolean = KaonPrefs.Defaults.SPATIAL_CORRECTION,
    /** "Catch slips when typing quickly" (on by default): off measures exactly the correction of 0.1.33. */
    private val strong: Boolean = KaonPrefs.Defaults.STRONG_CORRECTION,
    /** "More slips caught when typing in a hurry" (on by default): off measures exactly the correction of 0.1.39. */
    private val hurried: Boolean = KaonPrefs.Defaults.HURRIED_CORRECTION,
    /** The engine's tuning (the shipped one by default; [SpatialTuning] tries others). */
    private val config: PredictionConfig = PredictionConfig(),
    /** The scoring spread of a key, across and down (key units); null: as shipped. */
    private val spread: Pair<Float, Float>? = null,
    /** "Leave chat shorthand as you type it" (on by default). */
    private val shorthand: Boolean = KaonPrefs.Defaults.CHAT_SHORTHAND,
    /** "Learn from your corrections" (on by default; each sentence starts with nothing learned, so only undone corrections count). */
    private val corrections: Boolean = KaonPrefs.Defaults.LEARN_CORRECTIONS,
    /** "Type in several languages at once" (only matters for a corpus with more than one language switched on). */
    private val mix: Boolean = KaonPrefs.Defaults.MIX_LANGUAGES,
    /** The tuning of the language mix (as shipped by default; the mixed bench's tuning tries others). */
    private val mixConfig: MixConfig = MixConfig(),
    /**
     * Also ask what the keyboard asks on every key besides the bar: the flick-up words (with the sentence's language) and the
     * emoji question ([SuggestionProvider.isOtherLanguageWord]), and time each key whole ([keyNanos]). The bar is the same.
     */
    private val wholeKey: Boolean = false,
    /** "Fix missing apostrophes (dont → don't)" (on by default): off measures exactly the corrections of 0.1.24. */
    private val fixApostrophes: Boolean = KaonPrefs.Defaults.FIX_APOSTROPHES,
    /** "Pick its or it's by the sentence" (on by default): off measures exactly the corrections of 0.1.28. */
    private val twinsBySentence: Boolean = KaonPrefs.Defaults.ITS_BY_SENTENCE,
    /** "Fix it's/its-like pairs by the sentence" (on by default): off measures exactly the corrections of 0.1.30. */
    private val pairsBySentence: Boolean = KaonPrefs.Defaults.PAIRS_BY_SENTENCE,
    /** "Light grammar fixes" (on by default): off measures exactly the corrections of 0.1.30. */
    private val lightGrammar: Boolean = KaonPrefs.Defaults.LIGHT_GRAMMAR,
    /** The "Better suggestions" downloads on the phone ([KdicSuggestionProvider]'s models): none by default, as a new install. */
    private val models: (String) -> KdlmModel? = { null },
    /**
     * One provider for every field, so what was typed in one sentence is learned for the next (a person who typed the
     * sentences before, in order: [NextWordBench]); false, the default, is a new install per sentence.
     */
    private val learnAcross: Boolean = false,
) {
    /** CPU time of each key while [timing] is on and [wholeKey] asked for it: the typing logic, the bar, flick words, emoji. */
    val keyNanos = ArrayList<Long>()

    /** The flick-up words, kept from field to field as the keyboard keeps them (its engines are built once). */
    private val flick: KdicFlickPredictor? by lazy {
        if (wholeKey) KdicFlickPredictor(dictionaries, UserDictionaryStore(learnedDir, PredictionTestSupport.ManualScheduler(), 30_000L), NoFlickWords) else null
    }

    /** The keyboard each layout is typed on, laid out once. */
    private val boards = HashMap<String, TouchModel.Board>()
    fun board(layoutId: String): TouchModel.Board = boards.getOrPut(layoutId) { TouchModel.Board(layoutId) }

    private val cpu = ManagementFactory.getThreadMXBean()
    private fun now() = if (cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else System.nanoTime()

    /** CPU time of every [SuggestionProvider.suggest] call while [timing] is on, in nanoseconds. */
    val suggestNanos = ArrayList<Long>()

    /** Bytes allocated on the heap by every [SuggestionProvider.suggest] call while [timing] is on (HotSpot only, else 0). */
    val suggestBytes = ArrayList<Long>()
    private val allocation = cpu as? com.sun.management.ThreadMXBean
    private fun allocated(): Long = allocation?.currentThreadAllocatedBytes ?: 0L
    var timing = false

    /** A provider that times the questions the keyboard asks on every key. */
    private inner class Timed(val d: KdicSuggestionProvider) : SuggestionProvider by d {
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            if (!timing) return d.suggest(request)
            val a0 = allocated()
            val t0 = now()
            val r = d.suggest(request)
            suggestNanos += now() - t0
            suggestBytes += allocated() - a0
            return r
        }
    }

    private fun newProvider() = Timed(KdicSuggestionProvider(dictionaries, UserDictionaryStore(learnedDir, PredictionTestSupport.ManualScheduler(), 30_000L), config = config, mixConfig = mixConfig, models = models))

    /** The provider of every field with [learnAcross]. */
    private val shared: Timed by lazy { newProvider() }

    private var clockMs = 1_000_000L
    private val debug = System.getProperty("kaon.benchDebug") == "true"

    /** A field with the keyboard up on [layoutId], as the service sets it up for a plain text field with sentence capitals. */
    inner class Field(layoutId: String, locale: String, enabled: List<String> = listOf(layoutId)) {
        constructor(corpus: BenchCorpus) : this(corpus.layoutId, corpus.locale, corpus.enabled)

        val editor = FakeTextEditor()
        private val provider = if (learnAcross) shared else newProvider()
        private val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
            override fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String>) {
                // what the service asks before it looks up emoji for the word
                if (word.isNotEmpty()) provider.isOtherLanguageWord(word, sentence, layoutId, completed)
            }
        }
        val logic = InputLogic(provider, listener) { clockMs }

        /** The keys as the keyboard view lays them out, and where each letter of the word was tapped (as the view reports it). */
        private val board = board(layoutId)
        private val taps = WordTaps().also { t ->
            spread?.let { t.setDefaultSpread(it.first, it.second) }
            t.bind(board.layout, board.g, "full", { i -> i })
        }

        init {
            logic.wordTaps = taps
            logic.config.spatialCorrection = spatial
            logic.config.strongCorrection = strong
            logic.config.hurriedCorrection = hurried
            logic.config.chatShorthand = shorthand
            logic.config.learnCorrections = corrections
            logic.config.mixLanguages = mix
            logic.config.fixApostrophes = fixApostrophes
            logic.config.twinsBySentence = twinsBySentence
            logic.config.pairsBySentence = pairsBySentence
            logic.config.lightGrammar = lightGrammar
            flick?.let { f ->
                f.setLanguageHint { provider.currentLanguage() }
                logic.flickPredictor = f
                logic.config.flickWords = true
                logic.config.emojiContext = true
            }
            logic.languageId = layoutId
            logic.locale = locale
            logic.enabledLanguages = enabled
            provider.onEnabledLanguages(enabled)
            provider.onCarefulCorrection(false)
            provider.onWordsWanted(true)
            provider.onLetterKeys(SwipeTestSupport.geometry(layoutId).first)
            provider.onInputStarted(layoutId, false)
            val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0)
            logic.startInput(editor, profile)
        }

        /** One key: a space or one character; a letter with a key of its own is a tap on that key's centre. */
        fun key(c: Char) {
            val k = if (c.isLetter()) board.keyOf(c.lowercaseChar().toString()) else -1
            if (k >= 0) tap(c, k, board.g.centerX(k), board.g.centerY(k)) else {
                clockMs += 180
                timed { if (c == ' ') logic.onSpace() else logic.onText(c.toString()) }
            }
        }

        /** A plain tap at ([x], [y]) on key [k], which types [c] (its letter, in the case the shift gives). */
        fun tap(c: Char, k: Int, x: Float, y: Float) {
            clockMs += 180
            taps.onTap(k, x, y, board.g, board.layout)
            timed { logic.onText(c.toString()) }
        }

        /** The first key of a field builds its engines (the keyboard does that when the field starts): not counted. */
        private var keys = 0

        private inline fun timed(key: () -> Unit) {
            if (!timing || !wholeKey || keys++ == 0) return key()
            val t0 = now()
            key()
            keyNanos += now() - t0
        }

        val bar: List<Candidate> get() = logic.currentCandidates
        val text: String get() = editor.text.toString()

        /** Slot of the bar that shows [word] (not the slot that repeats what is typed), or -1. */
        fun slotOf(word: String): Int = bar.indexOfFirst { it.kind != CandidateKind.TYPED && BenchText.same(it.text, word) }
    }

    // ---------------------------------------------------------------------------------------------------------------------
    // Prediction: what the bar shows before each word (next word) and after its first letters (completion)

    class Prediction {
        var nextPositions = 0
        var nextTop1 = 0
        var nextTop3 = 0
        var nextAfterWordPositions = 0
        var nextAfterWordTop1 = 0
        var nextAfterWordTop3 = 0
        /** Positions after a word where the bar offered that same word again (and how often it was the next word). */
        var repeatOffered = 0
        var repeatWanted = 0
        val completionPositions = IntArray(4)
        val completionTop1 = IntArray(4)
        val completionTop3 = IntArray(4)
    }

    fun predict(corpus: BenchCorpus): Prediction {
        val p = Prediction()
        for (s in corpus.sentences) {
            val f = Field(corpus)
            val words = BenchText.words(s).associateBy { it.start }
            var current: BenchText.Word? = null
            var first = true
            var before: BenchText.Word? = null
            for ((i, c) in s.withIndex()) {
                words[i]?.let { w ->
                    before?.let { b ->
                        if (s.substring(b.end, w.start).isBlank() && f.slotOf(b.text) >= 0) {
                            p.repeatOffered++
                            if (BenchText.same(b.text, w.text)) p.repeatWanted++
                        }
                    }
                    before = w
                    current = w
                    val slot = f.slotOf(w.text)
                    p.nextPositions++
                    if (slot == 0) p.nextTop1++
                    if (slot in 0..2) p.nextTop3++
                    if (!first) {
                        p.nextAfterWordPositions++
                        if (slot == 0) p.nextAfterWordTop1++
                        if (slot in 0..2) p.nextAfterWordTop3++
                    }
                    first = false
                }
                f.key(c)
                val w = current
                if (w != null && i < w.end - 1) {
                    val k = i + 1 - w.start
                    if (k in 1..3) {
                        val slot = f.slotOf(w.text)
                        // the first slot that is not the typed letters themselves
                        val firstOffer = f.bar.indexOfFirst { it.kind != CandidateKind.TYPED }
                        p.completionPositions[k]++
                        if (slot >= 0 && slot == firstOffer) p.completionTop1[k]++
                        if (slot >= 0) p.completionTop3[k]++
                    }
                }
                if (w != null && i >= w.end - 1) current = null
            }
        }
        return p
    }

    // ---------------------------------------------------------------------------------------------------------------------
    // Keystroke savings: an ideal user taps the word in the bar as soon as it shows it

    class Savings {
        var keystrokesFull = 0L
        var keystrokesUsed = 0L
        var picks = 0
        var sentences = 0
        var textDiffers = 0
        val ksr get() = 100.0 * (keystrokesFull - keystrokesUsed) / keystrokesFull.coerceAtLeast(1)
    }

    fun savings(corpus: BenchCorpus): Savings {
        val r = Savings()
        for (s in corpus.sentences) {
            val f = Field(corpus)
            val words = BenchText.words(s)
            r.sentences++
            r.keystrokesFull += s.length
            var i = 0
            var wi = 0
            while (i < s.length) {
                while (wi < words.size && words[wi].end <= i) wi++
                val w = words.getOrNull(wi)?.takeIf { i >= it.start && i < it.end }
                // a tapped word comes with a space after it: the user taps only where the text goes on with a space or
                // with punctuation the keyboard pulls back to the word (not before a hyphen or another word character)
                val tappable = w != null && s.getOrNull(w.end).let { it == null || it == ' ' || it in ".,!?;:" }
                if (w != null && tappable) {
                    val slot = f.slotOf(w.text)
                    if (slot >= 0) {
                        f.logic.onCandidate(slot)
                        r.keystrokesUsed++
                        r.picks++
                        i = w.end
                        // the tapped word comes with a space: the text's own space after it is not typed
                        if (i < s.length && s[i] == ' ' && f.text.endsWith(" ")) i++
                        continue
                    }
                }
                f.key(s[i])
                r.keystrokesUsed++
                i++
            }
            if (loose(f.text) != loose(s)) {
                r.textDiffers++
                if (debug) println("KSR-DIFF [$s] -> [${f.text}]")
            }
        }
        return r
    }

    private val unkept = HashMap<String, KdicDictionary?>()

    /** The dictionary of another switched-on layout, read for the bench's own checks only. */
    private fun other(layoutId: String): KdicDictionary? = unkept.getOrPut(KdicDictionaries.languageOf(layoutId)) { dictionaries.readUnkept(layoutId) }

    /** Text compared without case and without the spaces before punctuation (French spacing, the auto space at the end). */
    private fun loose(t: String) = t.lowercase().replace(Regex("\\s+([.,!?;:])"), "$1").replace(Regex("\\s+"), " ").trim()

    // ---------------------------------------------------------------------------------------------------------------------
    // Auto-correct: the sentences typed with simulated taps, then what the field holds

    class Correction {
        var words = 0
        var typedWrong = 0
        var committedWrong = 0
        var fixed = 0
        var broken = 0
        var typedRight = 0
        var changedToOtherWrong = 0
        var typedValid = 0
        var typedValidKept = 0
        var realWordErrors = 0
        var unaligned = 0
        val werBefore get() = 100.0 * typedWrong / words.coerceAtLeast(1)
        val werAfter get() = 100.0 * committedWrong / words.coerceAtLeast(1)
        val falseCorrection get() = 100.0 * broken / typedRight.coerceAtLeast(1)
        val validKept get() = 100.0 * typedValidKept / typedValid.coerceAtLeast(1)
        val fixedShare get() = 100.0 * fixed / typedWrong.coerceAtLeast(1)
    }

    /** [touch] null: every letter typed exactly (clean typing). */
    fun correct(corpus: BenchCorpus, touch: TouchModel?, seed: Long): Correction {
        val r = Correction()
        val board = board(corpus.layoutId)
        val dict = dictionaries.get(corpus.layoutId) ?: error("no dictionary for ${corpus.layoutId}")
        // a typed word is valid when it is a word of any language switched on (read apart, so what the keyboard holds stays)
        val valid = listOf(dict) + corpus.enabled.drop(1).mapNotNull { other(it) }
        val rnd = Random(seed)
        for (s in corpus.sentences) {
            val f = Field(corpus)
            val typed = StringBuilder(s.length)
            for (c in s) {
                var t = c
                if (touch != null && c.isLetter()) {
                    val lower = c.lowercaseChar().toString()
                    val k = board.keyOf(lower)
                    if (k >= 0) {
                        val hitKey = touch.tap(board, k, rnd)
                        val hit = board.layout.keys[hitKey].text
                        t = if (c.isUpperCase()) hit.uppercase()[0] else hit[0]
                        typed.append(t)
                        f.tap(t, hitKey, board.lastX, board.lastY)
                        continue
                    }
                }
                typed.append(t)
                f.key(t)
            }
            val want = BenchText.words(s).map { it.text }
            val got = BenchText.words(typed.toString()).map { it.text }
            val out = BenchText.words(f.text).map { it.text }
            if (got.size != want.size || out.size != want.size) {
                r.unaligned++
                r.words += want.size
                r.committedWrong += want.size
                r.typedWrong += want.size
                continue
            }
            for (j in want.indices) {
                r.words++
                val okTyped = BenchText.same(got[j], want[j])
                val okOut = BenchText.same(out[j], want[j])
                if (okTyped) r.typedRight++ else r.typedWrong++
                if (!okOut) r.committedWrong++
                if (!okTyped && okOut) r.fixed++
                if (okTyped && !okOut) r.broken++
                if (!okTyped && !okOut && !BenchText.same(out[j], got[j])) r.changedToOtherWrong++
                if (valid.any { d -> d.contains(got[j].lowercase(d.locale)) }) {
                    r.typedValid++
                    if (BenchText.same(out[j], got[j])) r.typedValidKept++
                    if (!okTyped) r.realWordErrors++
                }
            }
        }
        return r
    }
}
