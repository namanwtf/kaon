package io.github.namanwtf.kaon.bench

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The mixed-language part of Kaon Bench ([MixedBench]): each evaluation text typed with both languages switched on, with
 * "Type in several languages at once" off (0.1.13) and on, and English alone with a second language on. Writes
 * build/kaon-bench/mixed.md; docs/BENCHMARK.md ("Several languages at once") quotes it. Runs with `./gradlew kaonBench` (or
 * KAON_MIXED_BENCH=1 for this part only).
 */
class MixedBenchTest {
    private companion object {
        /** The other languages whose words the English typo sweep tries. */
        val SWEPT = listOf("hi_latn_qwerty", "es_qwerty", "fr_azerty", "de_qwertz", "it_qwerty")

        /**
         * The most English one-key fixes the mix may cost per language (fixed with it off less fixed with it on): one above
         * what it costs today (4, 3, 4, 26, 4); German's short words are often one key from English ones ("wege", "auch").
         */
        val SWEEP_LIMITS = mapOf("hi_latn_qwerty" to 5, "es_qwerty" to 4, "fr_azerty" to 5, "de_qwertz" to 27, "it_qwerty" to 5)
    }

    @Test fun mixed() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run" || System.getenv("KAON_MIXED_BENCH") == "1")
        val results = LinkedHashMap<String, MixedBench.Result>()
        val md = buildString {
            append("| text | words | mix | next word top 3 | completion after 2 letters, top 3 | keystrokes saved | false corrections, clean typing | WER after n1 | n1 fixed | n1 false | WER after n2 | n2 false | WER after n3 | suggest p95 | whole key p95 |\n")
            append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n")
            for (s in MixedBench.evaluation + MixedBench.englishAlone) {
                for (on in listOf(false, true)) {
                    val r = MixedBench.run(s, on)
                    results["${s.id}.$on"] = r
                    append(
                        "| %s | %d | %s | %.1f %% | %.1f %% | %.1f %% | %.2f %% | %.2f %% | %.1f %% | %.2f %% | %.2f %% | %.2f %% | %.2f %% | %.0f µs | %.0f µs |\n".format(
                            s.title, r.words, if (on) "on" else "off (0.1.13)", r.nextTop3, r.complete2Top3, r.ksr, r.cleanFalse, r.n1Wer,
                            r.n1Fixed, r.n1False, r.n2Wer, r.n2False, r.n3Wer, r.p95us, r.keyP95us,
                        ),
                    )
                }
            }
        }
        val heap = buildString {
            append("\n| keyboard | heap held, mix off (0.1.13) | heap held, mix on |\n|---|---|---|\n")
            for ((title, enabled) in listOf(
                "English alone" to listOf("en_qwerty"),
                "English + Hinglish" to listOf("en_qwerty", "hi_latn_qwerty"),
                "English + Spanish + French" to listOf("en_qwerty", "es_qwerty", "fr_azerty"),
            )) {
                append("| %s | %.1f MB | %.1f MB |\n".format(title, MixedBench.heap("en_qwerty", enabled, false) / 1e6, MixedBench.heap("en_qwerty", enabled, true) / 1e6))
            }
        }
        val perKey = buildString {
            append("\n| keyboard | suggest, mix off (0.1.13) | suggest, mix on | emoji question, mix on |\n|---|---|---|---|\n")
            for ((title, enabled) in listOf(
                "English + Hinglish" to listOf("en_qwerty", "hi_latn_qwerty"),
                "English + Spanish + French" to listOf("en_qwerty", "es_qwerty", "fr_azerty"),
            )) {
                val k = MixedBench.perKey(enabled)
                append("| %s | %.0f µs | %.0f µs | %.1f µs |\n".format(title, k.suggestOff, k.suggestOn, k.emojiOn))
            }
        }
        // English one-key typos that are words of the other language (evaluation text, never used for tuning): the mix must
        // not cost the English fixes the keyboard makes with it off
        val sweeps = SWEPT.map { MixedBench.typoSweep(it, "bench/cv_en.txt") }
        val sweep = buildString {
            append("\n| other language on | English one-key typos that are its words | fixed, mix off (0.1.13) | fixed, mix on | lost | gained |\n|---|---|---|---|---|---|\n")
            for (w in sweeps) append("| %s | %d | %d | %d | %d | %d |\n".format(w.partner, w.tried, w.offFixed, w.onFixed, w.lost.size, w.gained.size))
            for (w in sweeps) if (w.lost.isNotEmpty()) append("\n%s lost: %s\n".format(w.partner, w.lost.joinToString("; ")))
        }
        val all = md + heap + perKey + sweep
        println(all)
        val out = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(out, "mixed.md").writeText(all)
        for (w in sweeps) {
            // a typo that is also a common word of the other language (Hinglish "ise", Spanish "hace", German "auch") is left as
            // typed when it is about as likely as the fix. Each language's limit is just above what the mix loses on this text
            // (docs/MULTILANGUAGE.md), so a change that loses more fixes fails here
            val limit = SWEEP_LIMITS.getValue(w.partner)
            assertTrue(w.offFixed - w.onFixed <= limit, "${w.partner}: the mix loses at most $limit English one-key fixes (${w.lost})")
        }
        for (s in MixedBench.evaluation) {
            val off = results.getValue("${s.id}.false")
            val on = results.getValue("${s.id}.true")
            assertTrue(on.ksr >= off.ksr, "${s.id}: keystroke savings not worse with the mix on")
            assertTrue(on.n1Wer <= off.n1Wer + 0.05, "${s.id}: WER after n1 not worse with the mix on")
            assertTrue(on.cleanFalse <= off.cleanFalse, "${s.id}: no more false corrections with the mix on")
        }
        for (s in MixedBench.englishAlone) {
            val off = results.getValue("${s.id}.false")
            val on = results.getValue("${s.id}.true")
            assertTrue(on.ksr >= off.ksr - 1.5, "${s.id}: English alone loses at most 1.5 points of keystroke savings")
            assertTrue(on.n1Wer <= off.n1Wer + 0.3, "${s.id}: English alone, WER after n1 at most 0.3 points worse")
        }
    }
}
