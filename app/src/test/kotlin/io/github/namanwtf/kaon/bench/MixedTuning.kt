package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.prediction.MixConfig
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/**
 * How [MixConfig] was chosen: the mixed bench's TUNING sets only, typed with the mix off and with the configurations listed in
 * KAON_MIX_GRID (";" between configurations, "name=value,..." each, e.g. "stay=0.8,guardMargin=0.5;stay=0.9"), or the shipped
 * one. Prints a line per text and configuration. Not part of the bench: run with KAON_MIXED_TUNE=1.
 */
class MixedTuning {
    @Test fun tune() {
        assumeTrue("run with KAON_MIXED_TUNE=1", System.getenv("KAON_MIXED_TUNE") == "1")
        val grid = (System.getenv("KAON_MIX_GRID") ?: "").split(';').map { parse(it.trim()) }
        val only = System.getenv("KAON_MIX_ONLY")
        if (System.getenv("KAON_MIX_SWEEP") == "1") {
            // English one-key typos that are words of the partner, from the English tuning text
            for (partner in listOf("hi_latn_qwerty", "es_qwerty", "fr_azerty", "de_qwertz", "it_qwerty")) for (g in grid) {
                val r = MixedBench.typoSweep(partner, "bench/tune_cv_en.txt", g)
                println("MIXSWEEP %-15s %-48s tried %d fixed off %d on %d lost %d gained %d %s".format(
                    partner, label(g), r.tried, r.offFixed, r.onFixed, r.lost.size, r.gained.size, r.lost.take(6),
                ))
            }
        }
        for (s in MixedBench.tuning + MixedBench.englishTuning.take(if (System.getenv("KAON_MIX_EN") == "1") 2 else 0)) {
            if (only != null && only !in s.id) continue
            val off = MixedBench.run(s, false, quick = true)
            println("MIXTUNE %-14s %-48s %s".format(s.id, "off", line(off)))
            for (g in grid) {
                val r = MixedBench.run(s, true, g, quick = true)
                println("MIXTUNE %-14s %-48s %s".format(s.id, label(g), line(r)))
            }
        }
    }

    /** The fields of [g] that differ from the shipped tuning ("shipped" if none). */
    private fun label(g: MixConfig): String {
        val shipped = MixedBench.mixedFromTheStart.toString().removePrefix("MixConfig(").removeSuffix(")").split(", ").toSet()
        return g.toString().removePrefix("MixConfig(").removeSuffix(")").split(", ").filter { it !in shipped }.joinToString(",").ifEmpty { "shipped" }.take(48)
    }

    private fun line(r: MixedBench.Result) = "ksr %.1f  clean-false %.2f  n1 wer %.2f fixed %.1f false %.2f  n2 wer %.2f false %.2f".format(
        r.ksr, r.cleanFalse, r.n1Wer, r.n1Fixed, r.n1False, r.n2Wer, r.n2False,
    )

    private fun parse(s: String): MixConfig {
        var c = MixedBench.mixedFromTheStart // every language mixed, as for a user who types them all
        if (s.isEmpty()) return c
        for (kv in s.split(',')) {
            val (k, v) = kv.split('=').map { it.trim() }
            val f = v.toFloat()
            c = when (k) {
                "stay" -> c.copy(stay = f)
                "leadPrior" -> c.copy(leadPrior = f)
                "leadStay" -> c.copy(leadStay = f)
                "slipCost" -> c.copy(slipCost = f)
                "unknownZipf" -> c.copy(unknownZipf = f)
                "pairWeight" -> c.copy(pairWeight = f)
                "guardMargin" -> c.copy(guardMargin = f)
                "leadMargin" -> c.copy(leadMargin = f)
                "guardPairWeight" -> c.copy(guardPairWeight = f)
                else -> error("unknown $k")
            }
        }
        return c
    }
}
