package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The flick-up words measured on held-out text ([FlickEvaluation]) for both rules, printed and written to
 * `build/reports/prediction/flick-eval.txt`, with guards on what the contextual rule must keep doing; and their speed.
 */
class FlickEvaluationTest {
    private val dict = TestDicts.load("en")
    private val engine = TestDicts.engine("en")

    private fun reportDir() = File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }

    @Test fun evaluation() {
        val corpora = listOf(FlickEvaluation.playDev(), FlickEvaluation.playTest(), FlickEvaluation.chatTest(), FlickEvaluation.chat2Test())
        val results = corpora.map { c -> Triple(c, FlickEvaluation.run(engine, dict, c, fillEveryKey = true), FlickEvaluation.run(engine, dict, c, fillEveryKey = false)) }
        val text = FlickEvaluation.format(results)
        println(text)
        reportDir().resolve("flick-eval.txt").writeText(text)

        for ((c, old, ctx) in results.drop(1)) { // the held-out parts
            for (row in ctx.indices) {
                val what = "${c.name}, ${FlickEvaluation.ROWS[row]}"
                assertEquals(0, ctx[row].sameWordTwice, "$what: a word on two keys")
                assertEquals(0, old[row].sameWordTwice, "$what (0.1.6): a word on two keys")
                // most of the hits of the 0.1.6 rule (or more), with far fewer keys; with letters typed only the likely
                // completions are shown (fewer, surer words: FlickReplayTest), so at least 80 % of its hits there
                assertTrue(ctx[row].hitRate >= old[row].hitRate * (if (row >= 2) 0.8 else 0.9), "$what: ${ctx[row]} vs ${old[row]}")
                assertTrue(ctx[row].keysPerPosition < old[row].keysPerPosition * 0.7, "$what: ${ctx[row]}")
                if (row == 0) {
                    // at the start of a sentence both rules offer the common first words; the contextual one leaves the
                    // other keys empty, so it misleads about as often (within 3 points) on far fewer keys
                    assertTrue(ctx[row].wrongRate <= old[row].wrongRate + 3.0, "$what: ${ctx[row]} vs ${old[row]}")
                } else {
                    assertTrue(ctx[row].wrongRate < old[row].wrongRate, "$what: ${ctx[row]} vs ${old[row]}")
                }
            }
            // with nothing typed every word has pair evidence (the "random words" are gone)
            assertEquals(0L, ctx[0].noEvidence, c.name)
            assertEquals(0L, ctx[1].noEvidence, c.name)
            assertTrue(ctx[0].keysPerPosition <= 18.0 && ctx[1].keysPerPosition <= 12.0, "${c.name}: ${ctx[0]} / ${ctx[1]}")
        }
    }

    /** CPU time of one question, as the keyboard asks them while a sentence is typed (after the engine is built). */
    @Test fun speed() {
        val now = { java.lang.management.ManagementFactory.getThreadMXBean().let { if (it.isCurrentThreadCpuTimeSupported) it.currentThreadCpuTime else System.nanoTime() } }
        val queries = ArrayList<Triple<String, String?, Boolean>>()
        for (sentence in FlickEvaluation.playTest().sentences) for ((i, w) in sentence.withIndex()) {
            val previous = if (i == 0) null else sentence[i - 1]
            for (k in 0..minOf(3, w.length - 1)) queries += Triple(w.substring(0, k), previous, previous == null)
        }
        val sb = StringBuilder()
        for ((label, every) in listOf("contextual" to false, "0.1.6" to true)) {
            engine.warmUp(fillEveryKey = every)
            repeat(2) { for (q in queries.take(4000)) engine.flickWords(q.first, q.second, q.third, every) } // warm the JIT
            val times = LongArray(queries.size)
            for ((i, q) in queries.withIndex()) {
                val t0 = now()
                engine.flickWords(q.first, q.second, q.third, every)
                times[i] = now() - t0
            }
            times.sort()
            fun us(p: Double) = times[((times.size - 1) * p).toInt()] / 1000.0
            val line = "flickWords %-10s %d questions: p50 %.0f us  p95 %.0f us  p99 %.0f us  max %.0f us".format(label, times.size, us(0.5), us(0.95), us(0.99), times.last() / 1000.0)
            println(line)
            sb.append(line).append('\n')
            if (!every) {
                assertTrue(us(0.95) < 1000.0, line)
                assertTrue(us(0.5) < 300.0, line)
            }
        }
        reportDir().resolve("flick-speed.txt").writeText(sb.toString())
    }
}
