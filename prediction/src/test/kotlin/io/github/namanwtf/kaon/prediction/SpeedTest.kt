package io.github.namanwtf.kaon.prediction

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** suggest() latency on the JVM for the 60k-word English dictionary (the Android ART numbers will be somewhat higher). */
class SpeedTest {
    /**
     * Time spent by this thread on the CPU, in nanoseconds. Wall-clock time would also count the moments when the test
     * machine runs something else (a parallel build, other tests), which says nothing about the engine.
     */
    private fun now(): Long {
        val mx = java.lang.management.ManagementFactory.getThreadMXBean()
        return if (mx.isCurrentThreadCpuTimeSupported) mx.currentThreadCpuTime else System.nanoTime()
    }

    private fun percentile(sorted: LongArray, p: Double) = sorted[((sorted.size - 1) * p).toInt()] / 1000.0 // microseconds

    @Test fun suggestLatency() {
        val en = TestDicts.load("en")
        val engine = TestDicts.engine("en")
        val words = en.words().filter { it.all { c -> c in 'a'..'z' } }.sortedByDescending { en.frequency(it) }.take(20000)
        val rnd = Random(3)
        val letters = "abcdefghijklmnopqrstuvwxyz"
        // realistic mix: every prefix of a word while typing it, typo'd full words, and empty prefix (next word)
        val queries = ArrayList<Pair<String, String?>>()
        for (i in 0 until 1500) {
            val w = words[rnd.nextInt(words.size)]
            val prev = words[rnd.nextInt(300)]
            for (len in 1..w.length) queries.add(w.substring(0, len) to prev)
            if (w.length >= 3) {
                val pos = rnd.nextInt(w.length)
                queries.add((w.substring(0, pos) + letters[rnd.nextInt(26)] + w.substring(pos + 1)) to prev)
                queries.add((w.substring(0, pos) + w.substring(minOf(w.length, pos + 1))) to prev)
            }
            queries.add("" to prev)
        }
        repeat(2) { for ((q, p) in queries.take(3000)) engine.predict(q, p, 3) } // warm up the JIT
        val times = LongArray(queries.size)
        for ((i, qp) in queries.withIndex()) {
            val t0 = now()
            engine.predict(qp.first, qp.second, 3)
            times[i] = now() - t0
        }
        times.sort()
        // the hardest case: long typo'd words
        val long = words.filter { it.length >= 9 }.take(2000).map { it.substring(0, 3) + "x" + it.substring(4) }
        val lt = LongArray(long.size)
        for ((i, q) in long.withIndex()) { val t0 = now(); engine.predict(q, null, 3); lt[i] = now() - t0 }
        lt.sort()
        val report = "suggest() CPU time on the 60k-word English dictionary, %d queries (prefixes, typos, next-word): p50=%.0f us p95=%.0f us p99=%.0f us max=%.0f us; long typo'd words (9+ letters): p50=%.0f us p95=%.0f us p99=%.0f us".format(
            queries.size, percentile(times, 0.5), percentile(times, 0.95), percentile(times, 0.99), times.last() / 1000.0,
            percentile(lt, 0.5), percentile(lt, 0.95), percentile(lt, 0.99),
        )
        println(report)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("speed.txt").writeText(report + "\n")
        assertTrue(percentile(times, 0.95) < 3000.0, "p95 ${percentile(times, 0.95)} us")
        assertTrue(percentile(lt, 0.95) < 5000.0, "long-word p95 ${percentile(lt, 0.95)} us")
    }

    @Test fun loadTimeAndMemory() {
        val bytes = File(TestDicts.dir, "en.kdic").readBytes()
        repeat(3) { KdicDictionary.read(bytes) }
        val t0 = System.nanoTime()
        repeat(10) { KdicDictionary.read(bytes) }
        val ms = (System.nanoTime() - t0) / 1e6 / 10
        println("KDIC load (parse + checksum + index) of en.kdic (${bytes.size / 1024} KB): %.1f ms".format(ms))
        assertTrue(ms < 300.0, "load took $ms ms")
    }
}
