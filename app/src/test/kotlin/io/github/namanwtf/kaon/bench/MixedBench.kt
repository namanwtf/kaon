package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.prediction.MixConfig

/**
 * The mixed-language part of Kaon Bench (docs/BENCHMARK.md, "Several languages at once"): messages that mix two languages,
 * typed with both switched on, with "Type in several languages at once" off (exactly 0.1.13: the layout's language is typed,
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
            pair(set, "bench/mixed_fr_$set.txt", "fr", "fr_azerty", "fr-FR", "French")

    val tuning: List<Setup> get() = setups("tune")
    val evaluation: List<Setup> get() = setups("eval")

    /** English only, typed with another language switched on: what the mix costs a person writing one language. */
    val englishAlone: List<Setup> = listOf(
        Setup("en.kaon+hi", "English (Kaon text), Hinglish also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "hi_latn_qwerty")),
        Setup("en.kaon+fr", "English (Kaon text), French also on", "", "en_qwerty", "en-US", listOf("en_qwerty", "fr_azerty")),
    )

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
        val nextTop3: Double, val complete2Top3: Double, val ksr: Double,
        val cleanFalse: Double, val n1Wer: Double, val n1Fixed: Double, val n1False: Double, val n2Wer: Double, val n2False: Double,
        val n3Wer: Double, val p95us: Double, val words: Int,
    )

    /** Types [s] with the mix [on] or off; [quick] leaves out the next-word, completion and n3 parts (for tuning). */
    fun run(s: Setup, on: Boolean, config: MixConfig = MixConfig(), quick: Boolean = false): Result {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val typist = Typist(dictionaries, PredictionTestSupport.tempDir(), mix = on, mixConfig = config)
        val c = corpus(s)
        var next = Double.NaN
        var comp = Double.NaN
        var p95 = Double.NaN
        if (!quick) {
            typist.suggestNanos.clear()
            typist.timing = true
            val p = typist.predict(c)
            typist.timing = false
            val times = typist.suggestNanos.drop(300).sorted()
            if (times.isNotEmpty()) p95 = times[(times.size * 95) / 100] / 1000.0
            next = pct(p.nextTop3, p.nextPositions)
            comp = pct(p.completionTop3[2], p.completionPositions[2])
        }
        val ksr = typist.savings(c).ksr
        val clean = typist.correct(c, null, 0)
        val seed = 20261208L + s.id.hashCode()
        val n1 = typist.correct(c, TouchModel.LEVELS[0], seed)
        val n2 = typist.correct(c, TouchModel.LEVELS[1], seed + 1)
        val n3 = if (quick) null else typist.correct(c, TouchModel.LEVELS[2], seed + 2)
        return Result(
            next, comp, ksr, clean.falseCorrection, n1.werAfter, n1.fixedShare, n1.falseCorrection, n2.werAfter, n2.falseCorrection,
            n3?.werAfter ?: Double.NaN, p95, n1.words,
        )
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
