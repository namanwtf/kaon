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
    @Test fun mixed() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run" || System.getenv("KAON_MIXED_BENCH") == "1")
        val results = LinkedHashMap<String, MixedBench.Result>()
        val md = buildString {
            append("| text | words | mix | next word top 3 | completion after 2 letters, top 3 | keystrokes saved | false corrections, clean typing | WER after n1 | n1 fixed | n1 false | WER after n2 | n2 false | WER after n3 | per-key p95 |\n")
            append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n")
            for (s in MixedBench.evaluation + MixedBench.englishAlone) {
                for (on in listOf(false, true)) {
                    val r = MixedBench.run(s, on)
                    results["${s.id}.$on"] = r
                    append(
                        "| %s | %d | %s | %.1f %% | %.1f %% | %.1f %% | %.2f %% | %.2f %% | %.1f %% | %.2f %% | %.2f %% | %.2f %% | %.2f %% | %.0f µs |\n".format(
                            s.title, r.words, if (on) "on" else "off (0.1.13)", r.nextTop3, r.complete2Top3, r.ksr, r.cleanFalse, r.n1Wer,
                            r.n1Fixed, r.n1False, r.n2Wer, r.n2False, r.n3Wer, r.p95us,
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
        println(md + heap)
        val out = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(out, "mixed.md").writeText(md + heap)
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
