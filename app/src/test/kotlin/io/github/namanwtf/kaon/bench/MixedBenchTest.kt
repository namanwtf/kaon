package io.github.namanwtf.kaon.bench

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The mixed-language part of Kaon Bench ([MixedBench]): each evaluation text typed with both languages switched on, with
 * "Type in several languages at once" off (as before) and on, and English alone with a second language on. Writes
 * build/kaon-bench/mixed.md; docs/BENCHMARK.md ("Several languages at once") quotes it. Runs with `./gradlew kaonBench` (or
 * KAON_MIXED_BENCH=1 for this part only).
 */
class MixedBenchTest {
    private companion object {
        /** The other languages whose words the English typo sweep tries. */
        val SWEPT = listOf("hi_latn_qwerty", "es_qwerty", "fr_azerty", "de_qwertz", "it_qwerty")

        /**
         * The most English one-key fixes the mix may cost per language once it is mixed (fixed with it off less fixed with it
         * on, and lost, gains aside): one above what it costs today (lost 4, 3, 4, 28, 4); German's short words are often one
         * key from English ones ("habe", "auch"). As shipped, German is not mixed before the user types it and costs none.
         */
        val SWEEP_LIMITS = mapOf("hi_latn_qwerty" to 5, "es_qwerty" to 4, "fr_azerty" to 5, "de_qwertz" to 29, "it_qwerty" to 5)

        /** The languages that join the mix only once typed, as shipped. */
        val TYPED_FIRST = io.github.namanwtf.kaon.prediction.MixConfig().typedFirst
    }

    @Test fun mixed() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run" || System.getenv("KAON_MIXED_BENCH") == "1")
        val results = LinkedHashMap<String, MixedBench.Result>()
        val md = buildString {
            append("| text | words | mix | next word top 1 | next word top 3 | completion after 2 letters, top 1 | top 3 | keystrokes saved | false corrections, clean typing | WER after n1 | n1 fixed | n1 false | WER after n2 | n2 false | WER after n3 | suggest p95 | whole key p95 |\n")
            append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n")
            for (s in MixedBench.evaluation + MixedBench.englishAlone) {
                // a language that joins the mix only once typed: also as for a user who has typed it
                val typedFirst = s.enabled.drop(1).any { io.github.namanwtf.kaon.ime.KdicDictionaries.languageOf(it) in TYPED_FIRST }
                for (mode in if (typedFirst) listOf("off", "on", "typed") else listOf("off", "on")) {
                    val r = if (mode == "typed") MixedBench.run(s, true, MixedBench.mixedFromTheStart) else MixedBench.run(s, mode == "on")
                    results["${s.id}.$mode"] = r
                    val label = when (mode) {
                        "off" -> "off (as before)"
                        "on" -> if (typedFirst) "on (not typed yet: not mixed)" else "on"
                        else -> "on, once typed"
                    }
                    append(
                        "| %s | %d | %s | %.1f %% | %.1f %% | %.1f %% | %.1f %% | %.1f %% | %.2f %% | %.2f %% | %.1f %% | %.2f %% | %.2f %% | %.2f %% | %.2f %% | %.0f µs | %.0f µs |\n".format(
                            s.title, r.words, label, r.nextTop1, r.nextTop3, r.complete2Top1, r.complete2Top3, r.ksr, r.cleanFalse, r.n1Wer,
                            r.n1Fixed, r.n1False, r.n2Wer, r.n2False, r.n3Wer, r.p95us, r.keyP95us,
                        ),
                    )
                }
            }
        }
        val heap = buildString {
            append("\n| keyboard | heap held, mix off (as before) | heap held, mix on |\n|---|---|---|\n")
            for ((title, enabled) in listOf(
                "English alone" to listOf("en_qwerty"),
                "English + Hinglish" to listOf("en_qwerty", "hi_latn_qwerty"),
                "English + Spanish + French" to listOf("en_qwerty", "es_qwerty", "fr_azerty"),
            )) {
                append("| %s | %.1f MB | %.1f MB |\n".format(title, MixedBench.heap("en_qwerty", enabled, false) / 1e6, MixedBench.heap("en_qwerty", enabled, true) / 1e6))
            }
        }
        val perKey = buildString {
            append("\n| keyboard | suggest, mix off (as before) | suggest, mix on | emoji question, mix on |\n|---|---|---|---|\n")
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
        // (every language mixed, as for a user who types it; and as shipped, where a language typed first is not mixed yet)
        val sweeps = SWEPT.map { MixedBench.typoSweep(it, "bench/cv_en.txt", MixedBench.mixedFromTheStart) }
        val shipped = SWEPT.filter { io.github.namanwtf.kaon.ime.KdicDictionaries.languageOf(it) in TYPED_FIRST }
            .map { MixedBench.typoSweep(it, "bench/cv_en.txt") }
        val sweep = buildString {
            append("\n| other language on | English one-key typos that are its words | fixed, mix off (as before) | fixed, mix on | lost | gained |\n|---|---|---|---|---|---|\n")
            for (w in sweeps) append("| %s | %d | %d | %d | %d | %d |\n".format(w.partner, w.tried, w.offFixed, w.onFixed, w.lost.size, w.gained.size))
            for (w in shipped) append("| %s, not typed yet (as shipped) | %d | %d | %d | %d | %d |\n".format(w.partner, w.tried, w.offFixed, w.onFixed, w.lost.size, w.gained.size))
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
            assertTrue(w.lost.size <= limit, "${w.partner}: at most $limit English one-key fixes lost, gains aside (${w.lost})")
        }
        // a language not typed yet is not mixed: no English fix lost to it
        for (w in shipped) assertTrue(w.lost.isEmpty() && w.offFixed == w.onFixed, "${w.partner}, not typed yet: as before (${w.lost})")
        for (s in MixedBench.evaluation) {
            val off = results.getValue("${s.id}.off")
            val on = results.getValue("${s.id}.on")
            assertTrue(on.ksr >= off.ksr, "${s.id}: keystroke savings not worse with the mix on")
            assertTrue(on.n1Wer <= off.n1Wer + 0.05, "${s.id}: WER after n1 not worse with the mix on")
            assertTrue(on.cleanFalse <= off.cleanFalse, "${s.id}: no more false corrections with the mix on")
        }
        for (s in MixedBench.englishAlone) {
            val off = results.getValue("${s.id}.off")
            for (on in listOfNotNull(results["${s.id}.on"], results["${s.id}.typed"])) {
                assertTrue(on.ksr >= off.ksr - 1.5, "${s.id}: English alone loses at most 1.5 points of keystroke savings")
                assertTrue(on.n1Wer <= off.n1Wer + 0.3, "${s.id}: English alone, WER after n1 at most 0.3 points worse")
            }
        }
    }
}
