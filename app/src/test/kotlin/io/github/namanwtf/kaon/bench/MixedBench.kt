package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.prediction.MixConfig

/**
 * The mixed-language part of Kaon Bench (docs/BENCHMARK.md, "Several languages at once"): messages that mix two languages,
 * typed with both switched on, with "Type in several languages at once" off (exactly as before: the layout's language is typed,
 * the other only keeps its words from being corrected) and on. The same [Typist] as the main tables: prediction, completion,
 * keystroke savings and auto-correct under the simulated taps.
 *
 * The text: a tuning set per language pair, on which [MixConfig] was chosen, and an evaluation set written separately and
 * never used for that (`prediction/src/test/resources/bench/mixed_*`, CC0). English alone (Kaon's held-out text) is typed with
 * a second language switched on too, to see what the mix costs a person who writes one language at a time.
 */
object MixedBench {
    /** One way of typing a text: on [layout] with [enabled] switched on. */
    class Setup(val id: String, val title: String, val file: String, val layout: String, val locale: String, val enabled: List<String>)

    private fun pair(set: String, file: String, lang: String, otherLayout: String, otherLocale: String, otherName: String) = listOf(
        Setup("$lang.$set.en", "$otherName + English, on English (QWERTY)", file, "en_qwerty", "en-US", listOf("en_qwerty", otherLayout)),
        Setup("$lang.$set.own", "$otherName + English, on $otherName", file, otherLayout, otherLocale, listOf(otherLayout, "en_qwerty")),
    )

    private fun setups(set: String) =
        pair(set, "bench/mixed_hinglish_$set.txt", "hi", "hi_latn_qwerty", "hi-Latn-IN", "Hinglish") +
            pair(set, "bench/mixed_es_$set.txt", "es", "es_qwerty", "es-ES", "Spanish") +
            pair(set, "bench/mixed_fr_$set.txt", "fr", "fr_azerty", "fr-FR", "French") +
            pair(set, "bench/mixed_de_$set.txt", "de", "de_qwertz", "de-DE", "German") +
            // three languages switched on, two of them in the text: what a third language costs a mixed message
            Setup("es.$set.en3", "Spanish + English, on English (QWERTY), French also on", "bench/mixed_es_$set.txt", "en_qwerty", "en-US", listOf("en_qwerty", "es_qwerty", "fr_azerty"))

    val tuning: List<Setup> get() = setups("tune")
    val evaluation: List<Setup> get() = setups("eval")

    /** English only, typed with another language switched on: what the mix costs a person writing one language. */
    val englishAlone: List<Setup> = listOf(
        Setup("en.kaon+hi", "English (Kaon text), Hinglish also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "hi_latn_qwerty")),
        Setup("en.kaon+fr", "English (Kaon text), French also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "fr_azerty")),
        Setup("en.kaon+es", "English (Kaon text), Spanish also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "es_qwerty")),
        Setup("en.kaon+de", "English (Kaon text), German also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "de_qwertz")),
        Setup("en.kaon+it", "English (Kaon text), Italian also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "it_qwerty")),
    )

    /** The tuning with every language mixed from the start ([MixConfig.typedFirst] empty): as for a user who has typed German. */
    val mixedFromTheStart: MixConfig = MixConfig(typedFirst = emptySet())

    /** English only, the Common Voice tuning split, with another language switched on: the cost of the mix, for tuning. */
    val englishTuning: List<Setup> = listOf(
        Setup("en.tune+hi", "English (Common Voice tuning split), Hinglish also on", "bench/tune_cv_en.txt", "en_qwerty", "en-US", listOf("en_qwerty", "hi_latn_qwerty")),
        Setup("en.tune+fr", "English (Common Voice tuning split), French also on", "bench/tune_cv_en.txt", "en_qwerty", "en-US", listOf("en_qwerty", "fr_azerty")),
    )

    fun corpus(s: Setup): BenchCorpus {
        val sentences = if (s.file.isEmpty()) BenchText.corpora().first { it.id == "en.kaon" }.sentences else BenchText.lines(s.file)
        return BenchCorpus(s.id, s.layout, s.locale, s.title, sentences, s.enabled)
    }

    class Result(
        val nextTop1: Double, val nextTop3: Double, val complete2Top1: Double, val complete2Top3: Double, val ksr: Double,
        val cleanFalse: Double, val n1Wer: Double, val n1Fixed: Double, val n1False: Double, val n2Wer: Double, val n2False: Double,
        val n3Wer: Double, val p95us: Double, val words: Int,
        /** The p95 CPU time of a whole key (typing logic, bar, flick-up words and the emoji question), typing the text. */
        val keyP95us: Double = Double.NaN,
    )

    /** Types [s] with the mix [on] or off; [quick] leaves out the next-word, completion and n3 parts (for tuning). */
    fun run(s: Setup, on: Boolean, config: MixConfig = MixConfig(), quick: Boolean = false): Result {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val typist = Typist(dictionaries, PredictionTestSupport.tempDir(), mix = on, mixConfig = config)
        val c = corpus(s)
        var next1 = Double.NaN
        var next = Double.NaN
        var comp1 = Double.NaN
        var comp = Double.NaN
        var p95 = Double.NaN
        if (!quick) {
            typist.suggestNanos.clear()
            typist.timing = true
            val p = typist.predict(c)
            typist.timing = false
            val times = typist.suggestNanos.drop(300).sorted()
            if (times.isNotEmpty()) p95 = times[(times.size * 95) / 100] / 1000.0
            next1 = pct(p.nextTop1, p.nextPositions)
            next = pct(p.nextTop3, p.nextPositions)
            comp1 = pct(p.completionTop1[2], p.completionPositions[2])
            comp = pct(p.completionTop3[2], p.completionPositions[2])
        }
        var keyP95 = Double.NaN
        if (!quick) {
            // the whole key, as the keyboard runs it: flick-up words and the emoji question too (a typist of its own, so the
            // tables above are untouched)
            val whole = Typist(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.tempDir(), mix = on, mixConfig = config, wholeKey = true)
            whole.timing = true
            whole.correct(c, null, 0)
            whole.timing = false
            val times = whole.keyNanos.drop(300).sorted()
            if (times.isNotEmpty()) keyP95 = times[(times.size * 95) / 100] / 1000.0
        }
        val ksr = typist.savings(c).ksr
        val clean = typist.correct(c, null, 0)
        val seed = 20261208L + s.id.hashCode()
        val n1 = typist.correct(c, TouchModel.LEVELS[0], seed)
        val n2 = typist.correct(c, TouchModel.LEVELS[1], seed + 1)
        val n3 = if (quick) null else typist.correct(c, TouchModel.LEVELS[2], seed + 2)
        return Result(
            next1, next, comp1, comp, ksr, clean.falseCorrection, n1.werAfter, n1.fixedShare, n1.falseCorrection, n2.werAfter, n2.falseCorrection,
            n3?.werAfter ?: Double.NaN, p95, n1.words, keyP95,
        )
    }

    /** What [typoSweep] found for one partner language. */
    class Sweep(val partner: String, val tried: Int, val offFixed: Int, val onFixed: Int, val lost: List<String>, val gained: List<String>)

    /**
     * English one-key typos that happen to be words of [partner] (a neighbouring key on QWERTY in place of one letter of a
     * word of [file], three letters or more), typed in their English sentence (up to six words before) on the English layout
     * with [partner] also on: how many the keyboard turns back into the meant word with the mix off (as before) and on. The words
     * of the other language must not cost the English fixes: the mix should lose none.
     */
    fun typoSweep(partner: String, file: String, config: MixConfig = MixConfig(), lines: Int = 1500): Sweep {
        fun provider(mixConfig: MixConfig) = KdicSuggestionProvider(
            KdicDictionaries(PredictionTestSupport.source),
            UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L),
            mixConfig = mixConfig,
        ).also {
            it.onEnabledLanguages(listOf("en_qwerty", partner))
            it.onCarefulCorrection(false)
            it.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
        }
        val off = provider(config)
        val on = provider(config)
        fun auto(p: KdicSuggestionProvider, typed: String, previous: List<String>, mix: Boolean) = p.suggest(
            SuggestionRequest(typed, previous, "en_qwerty", "en-US", 3, spatial = true, shorthand = true, learnCorrections = true, mixLanguages = mix),
        ).firstOrNull { it.autoCorrect }?.text?.lowercase()
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val en = dictionaries.get("en_qwerty")!!
        val other = dictionaries.readUnkept(partner)!!
        var tried = 0
        var offFixed = 0
        var onFixed = 0
        val lost = ArrayList<String>()
        val gained = ArrayList<String>()
        val seen = HashSet<String>()
        for (line in BenchText.lines(file).take(lines)) {
            val words = line.lowercase().split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
            for ((j, w) in words.withIndex()) {
                if (w.length < 3 || w.contains('\'')) continue
                val previous = words.subList(maxOf(0, j - 6), j)
                for (i in w.indices) for (n in QWERTY_NEIGHBOURS[w[i]].orEmpty()) {
                    val t = w.substring(0, i) + n + w.substring(i + 1)
                    if (en.contains(t) || !other.contains(t)) continue
                    if (!seen.add(t + "|" + w + "|" + previous.lastOrNull())) continue
                    tried++
                    val a = auto(off, t, previous, false)
                    val b = auto(on, t, previous, true)
                    if (a == w) offFixed++
                    if (b == w) onFixed++
                    if (a == w && b != w) lost += "$t->$w after '${previous.takeLast(2).joinToString(" ")}' (on: $b)"
                    if (a != w && b == w) gained += "$t->$w"
                }
            }
        }
        off.release()
        on.release()
        return Sweep(partner, tried, offFixed, onFixed, lost, gained)
    }

    /** What [perKey] measured: the mean CPU time of one call, in microseconds. */
    class PerKey(val suggestOff: Double, val suggestOn: Double, val emojiOn: Double)

    /**
     * The cost of one key with [enabled] switched on, typed on English after six English words: the mean of [SuggestionRequest]s
     * for each prefix of a word, the mix off and on, and the emoji question with the mix on (the same measure as the review
     * that found the mix four times slower; a fresh list of previous words each key, as the keyboard makes one each key).
     */
    fun perKey(enabled: List<String>, rounds: Int = 400): PerKey {
        fun provider() = KdicSuggestionProvider(
            KdicDictionaries(PredictionTestSupport.source),
            UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L),
        ).also {
            it.onEnabledLanguages(enabled)
            it.onCarefulCorrection(false)
            it.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
        }
        val off = provider()
        val on = provider()
        val previous = listOf("so", "I", "think", "that", "the", "meeting")
        val prefixes = listOf("t", "to", "tom", "tomo", "tomor", "tomorr", "tomorro", "tomorrow")
        fun req(typed: String, mix: Boolean) = SuggestionRequest(
            typed, ArrayList(previous), "en_qwerty", "en-US", 3, spatial = true, shorthand = true, learnCorrections = true, mixLanguages = mix,
        )
        val bean = java.lang.management.ManagementFactory.getThreadMXBean()
        fun now() = if (bean.isCurrentThreadCpuTimeSupported) bean.currentThreadCpuTime else System.nanoTime()
        fun mean(block: (String) -> Unit): Double {
            repeat(rounds / 4) { for (t in prefixes) block(t) } // warm-up
            val t0 = now()
            repeat(rounds) { for (t in prefixes) block(t) }
            return (now() - t0) / 1000.0 / (rounds * prefixes.size)
        }
        val sOff = mean { off.suggest(req(it, false)) }
        val sOn = mean { on.suggest(req(it, true)) }
        val emoji = mean { on.isOtherLanguageWord(it, ArrayList(previous), "en_qwerty") }
        off.release()
        on.release()
        return PerKey(sOff, sOn, emoji)
    }

    /** The keys next to each letter on QWERTY (same row or the rows above and below, one column either way). */
    private val QWERTY_NEIGHBOURS: Map<Char, List<Char>> by lazy {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val at = HashMap<Char, Pair<Int, Int>>()
        rows.forEachIndexed { r, row -> row.forEachIndexed { c, k -> at[k] = r to c } }
        at.keys.associateWith { k ->
            val (r, c) = at.getValue(k)
            at.filter { (o, p) -> o != k && Math.abs(p.first - r) <= 1 && Math.abs(p.second - c) <= 1 }.keys.sorted()
        }
    }

    /**
     * The heap a keyboard with [enabled] switched on holds after typing a few words on [layout] (dictionaries, engines and their
     * caches, learned words), with the mix [on] or off: the median of three fresh starts, in bytes.
     */
    fun heap(layout: String, enabled: List<String>, on: Boolean): Long {
        val words = listOf("kal" to emptyList(), "mee" to listOf("kal"), "hai" to listOf("kal", "meeting"), "yaa" to listOf("late"), "" to listOf("be", "late"))
        val sizes = (1..3).map {
            val before = usedHeap()
            val dictionaries = KdicDictionaries(PredictionTestSupport.source)
            val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
            val provider = KdicSuggestionProvider(dictionaries, store)
            provider.onEnabledLanguages(enabled)
            provider.onCarefulCorrection(false)
            for ((typed, previous) in words) {
                provider.suggest(SuggestionRequest(typed, previous, layout, "en-US", 3, spatial = true, shorthand = true, learnCorrections = true, mixLanguages = on))
            }
            val after = usedHeap()
            provider.release()
            after - before
        }
        return sizes.sorted()[1]
    }

    private fun usedHeap(): Long {
        val rt = Runtime.getRuntime()
        repeat(4) { System.gc(); Thread.sleep(40) }
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun pct(a: Int, b: Int) = 100.0 * a / b.coerceAtLeast(1)
}
