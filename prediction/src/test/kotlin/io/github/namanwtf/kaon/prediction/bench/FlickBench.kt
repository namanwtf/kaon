package io.github.namanwtf.kaon.prediction.bench

import io.github.namanwtf.kaon.prediction.FlickEvaluation
import io.github.namanwtf.kaon.prediction.FlickReplay
import io.github.namanwtf.kaon.prediction.TestDicts
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Kaon Bench, flick-up part (docs/BENCHMARK.md, "Flick-up words on the keys"): the existing measures of [FlickEvaluation]
 * and [FlickReplay] with the shipped rule (contextual, the default), on their held-out text only. Runs only with
 * `./gradlew kaonBench` (system property kaon.bench=run); the numbers and their definitions are those of the two tests.
 */
class FlickBench {
    @Test fun flick() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run")
        val dict = TestDicts.load("en")
        val engine = TestDicts.engine("en")
        val out = LinkedHashMap<String, Double>()
        val held = listOf("play" to FlickEvaluation.playTest(), "chat" to FlickEvaluation.chatTest(), "chat2" to FlickEvaluation.chat2Test())
        for ((id, c) in held) {
            val rows = FlickEvaluation.run(engine, dict, c, fillEveryKey = false)
            for ((k, n) in rows.withIndex()) {
                val row = listOf("start", "after", "typed1", "typed2")[k]
                out["flick.en.$id.$row.hit"] = n.hitRate
                out["flick.en.$id.$row.keys"] = n.keysPerPosition
                out["flick.en.$id.$row.wrong"] = n.wrongRate
                out["flick.en.$id.$row.positions"] = n.positions.toDouble()
            }
        }
        val mass = FlickReplay.PrefixMass(dict)
        for (r in FlickReplay.corpora().filter { it.name in REPLAY }.map { FlickReplay.run(engine, dict, it, mass) }) {
            val id = REPLAY.getValue(r.corpus.name)
            out["flick.en.replay.$id.saved"] = r.savedShare
            out["flick.en.replay.$id.keystrokes"] = r.keystrokes.toDouble()
        }
        val dir = File(System.getProperty("kaon.benchOut") ?: "build/kaon-bench").also { it.mkdirs() }
        File(dir, "prediction.tsv").writeText(out.entries.joinToString("") { "${it.key}\t${it.value}\n" })
        println(out.entries.joinToString("\n") { "FLICK-BENCH ${it.key} ${"%.2f".format(it.value)}" })
    }

    private companion object {
        /** FlickReplay's held-out corpora (none used for tuning) and their ids in the bench. */
        val REPLAY = mapOf("replay chat" to "chat", "replay prose" to "prose", "lower-case chat" to "lower")
    }
}
