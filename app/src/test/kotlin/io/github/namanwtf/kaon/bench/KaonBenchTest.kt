package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.EmojiReplayTest
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.neighbours
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Assume.assumeTrue
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.fail

/**
 * Kaon Bench (docs/BENCHMARK.md): `./gradlew kaonBench`. This is the app's part (prediction, completion, keystroke savings,
 * auto-correct under simulated taps, emoji, cost); it then collects the parts of `:prediction` (flick-up words) and `:swipe`
 * from build/kaon-bench/, writes docs/benchmark/kaon-bench.json and the generated tables of docs/BENCHMARK.md, and fails if a
 * headline number is worse than docs/benchmark/baseline.json by more than its margin ([BenchReport.HEADLINE]).
 * `-Pkaon.benchBaseline=update` makes the new numbers the baseline.
 *
 * Skipped unless the system property kaon.bench is "run" (the kaonBench task sets it), so `./gradlew test` does not run it.
 */
class KaonBenchTest {
    private val m = LinkedHashMap<String, Double>()
    private val root = File("..").canonicalFile
    private val benchOut = File(System.getProperty("kaon.benchOut") ?: File(root, "build/kaon-bench").path)

    @Test fun bench() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run")
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val typist = Typist(dictionaries, PredictionTestSupport.tempDir())
        if (System.getProperty("kaon.benchLanguages") == "only") return languagesOnly(typist)
        for (c in BenchText.corpora()) {
            val t0 = System.nanoTime()
            typing(typist, c)
            println("KAON-BENCH ${c.id}: ${c.sentences.size} sentences in %.1f s".format((System.nanoTime() - t0) / 1e9))
        }
        for (c in BenchText.languageCorpora()) {
            val t0 = System.nanoTime()
            language(typist, c)
            println("KAON-BENCH ${c.id}: ${c.sentences.size} sentences in %.1f s".format((System.nanoTime() - t0) / 1e9))
        }
        emoji()
        loading()
        touchSpreads()

        benchOut.mkdirs()
        File(benchOut, "app.tsv").writeText(m.entries.joinToString("") { "${it.key}\t${it.value}\n" })
        val all = LinkedHashMap<String, Double>()
        for (part in listOf("app", "prediction", "swipe")) {
            val f = File(benchOut, "$part.tsv")
            if (!f.isFile) fail("missing ${f.path}: run ./gradlew kaonBench (it runs the :prediction and :swipe parts first)")
            for (line in f.readLines()) if (line.isNotBlank()) line.split('\t').let { all[it[0]] = it[1].toDouble() }
        }
        val meta = BenchReport.meta(root)
        val json = BenchReport.json(meta, all)
        File(benchOut, "kaon-bench.json").writeText(json)
        val docs = File(root, "docs/benchmark").also { it.mkdirs() }
        File(docs, "kaon-bench.json").writeText(json)
        val md = File(root, "docs/BENCHMARK.md")
        md.writeText(BenchReport.splice(if (md.isFile) md.readText() else BenchReport.SKELETON, BenchReport.markdown(meta, all)))

        val baselineFile = File(docs, "baseline.json")
        if (!baselineFile.isFile || System.getProperty("kaon.benchBaseline") == "update") {
            baselineFile.writeText(json)
            println("KAON-BENCH baseline written: ${baselineFile.path}")
        }
        val worse = BenchReport.regressions(BenchReport.parse(baselineFile.readText()), all)
        println(BenchReport.markdown(meta, all))
        if (worse.isNotEmpty()) fail("Kaon Bench: worse than the baseline (docs/benchmark/baseline.json):\n" + worse.joinToString("\n"))
    }

    private fun typing(typist: Typist, c: BenchCorpus) {
        val id = c.id
        // prediction and completion, timing the bar's question on every key (the first sentences warm the JIT)
        typist.suggestNanos.clear()
        typist.timing = true
        val p = typist.predict(c)
        typist.timing = false
        val times = typist.suggestNanos.drop(500).sorted()
        m["cost.$id.suggest_us_p50"] = times[times.size / 2] / 1000.0
        m["cost.$id.suggest_us_p95"] = times[(times.size * 95) / 100] / 1000.0
        m["cost.$id.suggest_calls"] = times.size.toDouble()
        m["nextword.$id.n"] = p.nextPositions.toDouble()
        m["nextword.$id.top1"] = pct(p.nextTop1, p.nextPositions)
        m["nextword.$id.top3"] = pct(p.nextTop3, p.nextPositions)
        m["nextword.$id.after.n"] = p.nextAfterWordPositions.toDouble()
        m["nextword.$id.after.top1"] = pct(p.nextAfterWordTop1, p.nextAfterWordPositions)
        m["nextword.$id.after.top3"] = pct(p.nextAfterWordTop3, p.nextAfterWordPositions)
        for (k in 1..3) {
            m["complete.$id.k$k.n"] = p.completionPositions[k].toDouble()
            m["complete.$id.k$k.top1"] = pct(p.completionTop1[k], p.completionPositions[k])
            m["complete.$id.k$k.top3"] = pct(p.completionTop3[k], p.completionPositions[k])
        }
        val s = typist.savings(c)
        m["ksr.$id"] = s.ksr
        m["ksr.$id.keystrokes_full"] = s.keystrokesFull.toDouble()
        m["ksr.$id.picks"] = s.picks.toDouble()
        m["ksr.$id.text_differs"] = s.textDiffers.toDouble()
        m["corpus.$id.sentences"] = c.sentences.size.toDouble()
        m["corpus.$id.words"] = c.sentences.sumOf { BenchText.words(it).size }.toDouble()

        val clean = typist.correct(c, null, 0)
        m["ac.$id.clean.false_corr"] = clean.falseCorrection
        m["ac.$id.clean.wer_after"] = clean.werAfter
        m["ac.$id.clean.valid_kept"] = clean.validKept
        for ((li, level) in TouchModel.LEVELS.withIndex()) {
            val r = typist.correct(c, level, 20261207L + 7919L * li + id.hashCode())
            val k = "ac.$id.${level.id}"
            m["$k.wer_before"] = r.werBefore
            m["$k.wer_after"] = r.werAfter
            m["$k.fixed"] = r.fixedShare
            m["$k.false_corr"] = r.falseCorrection
            m["$k.valid_kept"] = r.validKept
            m["$k.real_word_errors"] = 100.0 * r.realWordErrors / r.words.coerceAtLeast(1)
            m["$k.other_wrong"] = 100.0 * r.changedToOtherWrong / r.words.coerceAtLeast(1)
            m["$k.unaligned"] = r.unaligned.toDouble()
            m["$k.words"] = r.words.toDouble()
        }
    }

    /**
     * `-Pkaon.benchLanguages=only`: only the held-out samples of [BenchText.languageCorpora] and [BenchText.packCorpora] (and German and French), written to
     * build/kaon-bench/languages.tsv and printed; nothing else is measured or written (for comparing dictionaries quickly).
     */
    private fun languagesOnly(typist: Typist) {
        for (c in BenchText.corpora().filter { it.id == "de.cv" || it.id == "fr.cv" } + BenchText.languageCorpora() + BenchText.packCorpora()) language(typist, c)
        benchOut.mkdirs()
        File(benchOut, "languages.tsv").writeText(m.entries.joinToString("") { "${it.key}\t${it.value}\n" })
        println(m.entries.joinToString("\n") { "KAON-BENCH ${it.key} = %.2f".format(it.value) })
    }

    /**
     * The other languages (docs/BENCHMARK.md, "Every language"): next word, completion after 2 letters, keystroke savings and
     * auto-correct at n1, with the same definitions and metric names as [typing] (fewer of them, to keep the run short).
     */
    private fun language(typist: Typist, c: BenchCorpus) {
        val id = c.id
        val p = typist.predict(c)
        m["corpus.$id.sentences"] = c.sentences.size.toDouble()
        m["corpus.$id.words"] = c.sentences.sumOf { BenchText.words(it).size }.toDouble()
        m["nextword.$id.top1"] = pct(p.nextTop1, p.nextPositions)
        m["nextword.$id.top3"] = pct(p.nextTop3, p.nextPositions)
        m["nextword.$id.after.top3"] = pct(p.nextAfterWordTop3, p.nextAfterWordPositions)
        m["complete.$id.k2.top3"] = pct(p.completionTop3[2], p.completionPositions[2])
        m["ksr.$id"] = typist.savings(c).ksr
        val level = TouchModel.LEVELS.first { it.id == "n1" }
        val r = typist.correct(c, level, 20261207L + id.hashCode())
        m["ac.$id.n1.wer_before"] = r.werBefore
        m["ac.$id.n1.wer_after"] = r.werAfter
        m["ac.$id.n1.fixed"] = r.fixedShare
        m["ac.$id.n1.false_corr"] = r.falseCorrection
    }

    private fun emoji() {
        val messages = File("src/test/resources/emoji/chat_heldout_en.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map { line ->
                val tab = line.indexOf('\t')
                if (tab < 0) EmojiReplayTest.Message(line.trim(), emptySet())
                else EmojiReplayTest.Message(line.substring(0, tab).trim(), line.substring(tab + 1).split(' ').filter { it.isNotBlank() }.map { it.replace("️", "") }.toSet())
            }
        val r = EmojiReplayTest().replay(fewer = false, messages = messages)
        m["emoji.en.messages"] = r.messages.toDouble()
        m["emoji.en.hit"] = r.hitRate
        m["emoji.en.fit_share"] = r.fitShare
        m["emoji.en.false_per100"] = r.falsePer100
        m["emoji.en.offers_per100"] = r.offersPer100
        m["emoji.en.plain_per100"] = r.plainOffers * 100.0 / r.plainWords.coerceAtLeast(1)
    }

    /** Loading time of every shipped dictionary and the memory of the prediction engine of the bench's languages (JVM proxies). */
    private fun loading() {
        val cpu = ManagementFactory.getThreadMXBean()
        fun now() = if (cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else System.nanoTime()
        val dir = File("src/main/assets/dicts")
        val parse = ArrayList<Double>()
        val ready = ArrayList<Double>()
        val benchLangs = BenchText.corpora().map { KdicDictionaries.languageOf(it.layoutId) }.toSet()
        for (f in dir.listFiles { x -> x.extension == "kdic" }!!.sortedBy { it.name }) {
            val bytes = f.readBytes()
            repeat(3) { PredictionEngine(listOf(KdicDictionary.read(bytes))).warmUp(false) } // warm the JIT
            val p = ArrayList<Double>()
            val r = ArrayList<Double>()
            repeat(5) {
                val t0 = now()
                val d = KdicDictionary.read(bytes)
                val t1 = now()
                PredictionEngine(listOf(d)).warmUp(false)
                val t2 = now()
                p += (t1 - t0) / 1e6
                r += (t2 - t0) / 1e6
            }
            val lang = f.nameWithoutExtension
            val pm = p.sorted()[2]
            val rm = r.sorted()[2]
            parse += pm
            ready += rm
            if (lang in benchLangs) {
                m["cost.load.$lang.parse_ms"] = pm
                m["cost.load.$lang.ready_ms"] = rm
                m["cost.load.$lang.file_kb"] = bytes.size / 1024.0
            }
        }
        m["cost.load.all.count"] = parse.size.toDouble()
        m["cost.load.all.parse_ms_median"] = parse.sorted()[parse.size / 2]
        m["cost.load.all.parse_ms_max"] = parse.max()
        m["cost.load.all.ready_ms_median"] = ready.sorted()[ready.size / 2]
        m["cost.load.all.ready_ms_max"] = ready.max()

        // retained heap of one language's engine as the keyboard holds it (dictionary, key neighbours, the table of best
        // words per letter), measured as the heap growth after full collections: a JVM figure, ART lays objects out differently
        val rt = Runtime.getRuntime()
        fun used(): Long {
            repeat(4) { System.gc(); Thread.sleep(60) }
            return rt.totalMemory() - rt.freeMemory()
        }
        for (lang in benchLangs.sorted()) {
            val layout = BenchText.corpora().first { KdicDictionaries.languageOf(it.layoutId) == lang }.layoutId
            val geo = SwipeTestSupport.geometry(layout).first
            val samples = ArrayList<Double>()
            repeat(3) {
                val before = used()
                // the keyboard reads the asset into one array that the dictionary keeps: counted with it
                val d = KdicDictionary.read(File(dir, "$lang.kdic").readBytes())
                val keys = geo.letters.indices.filter { geo.letters[it].length == 1 }
                val nb = neighbours(keys.map { geo.letters[it][0] }, keys.map { KeyCentre((geo.left[it] + geo.right[it]) / 2, (geo.top[it] + geo.bottom[it]) / 2) })
                val e = PredictionEngine(listOf(d), null, nb)
                e.warmUp(false)
                val after = used()
                samples += (after - before) / 1e6
                check(e.nextWords(null, 1).size >= 0) // keeps the engine alive until here
            }
            m["cost.mem.$lang.engine_mb"] = samples.sorted()[1]
        }
    }

    /** The touch spreads in key units, for the report. */
    private fun touchSpreads() {
        val board = TouchModel.Board("en_qwerty")
        for (level in TouchModel.LEVELS) {
            val (sx, sy) = level.spreadInKeys(board)
            m["touch.${level.id}.sd_x_keys"] = sx
            m["touch.${level.id}.sd_y_keys"] = sy
        }
    }

    private fun pct(a: Int, b: Int) = 100.0 * a / b.coerceAtLeast(1)
}
