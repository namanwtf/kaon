/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeElisions
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeEngineTest
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipeTestData
import io.github.namanwtf.kaon.swipe.SwipeTestData.doubles
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.WordFolding
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale
import kotlin.math.pow

/**
 * Kaon Bench, swipe part (docs/BENCHMARK.md, "Swipe"). Runs only with `./gradlew kaonBench` (system property kaon.bench=run).
 *
 * The lexicon is built from the shipped dictionary exactly as the keyboard builds it (`KdicSwipeWordSource.words` in the app:
 * every word that is not flagged offensive, most frequent first), on the QWERTY layout of the existing synthetic benchmark
 * (1080 x 480 px). Strokes come from [SyntheticSwipes] at two noise levels; recorded strokes are the six the repository has.
 * A word is right when the engine's first (top-1) or one of its first three (top-3) words is the word, case ignored (and a
 * curly apostrophe in the text counts as the straight one the dictionary spells: "don’t" is "don't").
 *
 * The held-out sentences are also swiped word by word in order, so that the sentence context ("Pick swiped words by the
 * sentence", [SwipeContextPrior] with its default parameters, built from the dictionary's word pairs as the keyboard builds it,
 * without learned pairs) can be compared with no context (Kaon 0.1.13) on the same strokes. The parameters were chosen on
 * other text ([SwipeContextTuning]).
 *
 * Every stroke is decoded twice: with the matching the keyboard uses now ("Sharper swipe matching" on: a doubled letter counts
 * once in the length terms, [SwipeScoringParams.tunedV4], and the context's cap [SwipeContextPrior.Params.SHARPER]) and with
 * the matching of Kaon 0.1.22 (the setting off: [SwipeEngine.classic], the context's default parameters; "Better short words",
 * [SwipeEngine.shortWords], and "Better long words", [SwipeEngine.longWords], which came after it, off as well). The matching now
 * has both on. The ids of the
 * second carry `.classic` (`classic_base`, `classic_ctx` for the sentences). [languages] does the same for every language that
 * has a letter layout, on that layout's own key geometry ([BenchLayouts]).
 */
class SwipeBench {
    private val out = BenchOut("swipe")

    private val layout: SwipeLayout by lazy {
        val g = SwipeTestData.goldenLayout
        SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
    }

    private val dictDir = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).first { it.isDirectory }
    private val corpusDir = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    /** What `KdicSwipeWordSource.words` gives the keyboard (kept equal by hand: six lines). */
    private fun words(dict: KdicDictionary): List<Pair<String, Int>> {
        val list = ArrayList<Pair<String, Int>>(dict.wordCount)
        dict.forEachEntry { _, display, frequency, flags -> if (flags and WordFlags.OFFENSIVE == 0 && frequency > 0) list += display to frequency }
        list.sortByDescending { it.second }
        return list
    }

    class Level(val id: String, val landingSd: Double, val overshoot: Double)

    private val levels = listOf(Level("std", 0.18, 0.0), Level("sloppy", 0.30, 0.35))

    private val cpu = ManagementFactory.getThreadMXBean()
    private fun now() = if (cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else System.nanoTime()

    class Score {
        var n = 0
        var top1 = 0
        var top3 = 0
        var w = 0.0
        var w1 = 0.0
        var w3 = 0.0
        fun add(rank: Int, weight: Double = 1.0) {
            n++; w += weight
            if (rank == 0) { top1++; w1 += weight }
            if (rank in 0..2) { top3++; w3 += weight }
        }
    }

    private fun rank(engine: SwipeEngine, t: SyntheticSwipes.Trace, lex: SwipeLexicon, word: String, layout: SwipeLayout = this.layout, classic: Boolean = false): Int {
        engine.classic = classic
        engine.shortWords = !classic
        engine.longWords = !classic
        try {
            return engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 5).indexOfFirst { same(it.surface, word) }
        } finally {
            engine.classic = false
            engine.shortWords = true
            engine.longWords = true
        }
    }

    /** The same word: case ignored, a curly apostrophe is a straight one. */
    private fun same(a: String, b: String) = SwipeContextPrior.key(a) == SwipeContextPrior.key(b)

    @Test fun swipe() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run")
        val neural = SwipeEngine.withBundledModel()
        val geometric = SwipeEngine.geometricOnly()
        try {
            check(neural.usesNeuralModel) { "the bundled model did not load: ${neural.neuralFailure}" }
            for (lang in listOf("en", "hi-latn")) run(lang, neural, geometric)
            recorded(neural)
            languages(neural)
            indic(neural, geometric)
        } finally {
            neural.close()
            geometric.close()
        }
        out.write()
    }

    private fun run(lang: String, neural: SwipeEngine, geometric: SwipeEngine) {
        val dict = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
        val list = words(dict)
        val t0 = System.nanoTime()
        val lex = SwipeLexiconBuilder.build(layout.letters, list)
        val buildMs = (System.nanoTime() - t0) / 1e6
        out.put("swipe.$lang.lexicon_build_ms", buildMs)
        out.put("swipe.$lang.lexicon_mb", lex.approxMemoryBytes() / 1e6)
        out.put("swipe.$lang.lexicon_words", list.size.toDouble())

        // the 10 000 most frequent words that are a swipe (two keys or more), each once
        val top = ArrayList<Pair<String, String>>() // word, key path
        val freq = HashMap<String, Int>()
        for ((w, f) in list) {
            if (top.size >= 10_000) break
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            top += w to path
            freq[w] = f
        }
        // the words of the held-out sentences, as they come
        val sentences = heldOut(lang)
        val running = ArrayList<Pair<String, String>>()
        var oneKey = 0
        var oov = 0
        for (s in sentences) for (w in s) {
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) { oneKey++; continue }
            if (!dict.contains(w.lowercase(Locale.ROOT).replace('’', '\''))) oov++
            running += w to path
        }
        out.put("swipe.$lang.heldout_words", running.size.toDouble())
        out.put("swipe.$lang.heldout_oov_pct", 100.0 * oov / running.size.coerceAtLeast(1))
        out.put("swipe.$lang.heldout_one_key_words", oneKey.toDouble())

        for ((engineId, engine) in listOf("neural" to neural, "geometric" to geometric)) {
            if (engineId == "geometric" && lang != "en") continue
            for ((li, level) in levels.withIndex()) {
                val gen = SyntheticSwipes(layout, 20261207L + li * 101 + lang.hashCode(), level.landingSd, level.overshoot)
                // now (sharper matching) and 0.1.22 ("Sharper swipe matching" off) decode the same strokes
                val s = Score()
                val sc = Score()
                val times = ArrayList<Double>()
                val timesClassic = ArrayList<Double>()
                // warm up (JIT, native session)
                for ((w, p) in top.take(30)) gen.generate(p)?.let { rank(engine, it, lex, w); rank(engine, it, lex, w, classic = true) }
                for ((w, p) in top) {
                    val t = gen.generate(p) ?: continue
                    val weight = 10.0.pow(freq[w]!! / 32.0)
                    var c0 = now()
                    s.add(rank(engine, t, lex, w), weight)
                    times += (now() - c0) / 1e6
                    c0 = now()
                    sc.add(rank(engine, t, lex, w, classic = true), weight)
                    timesClassic += (now() - c0) / 1e6
                }
                val key = "swipe.$lang.$engineId.$level.top10k".replace("$level", level.id)
                for ((k, sco) in listOf(key to s, "$key.classic" to sc)) {
                    out.put("$k.top1", 100.0 * sco.top1 / sco.n)
                    out.put("$k.top3", 100.0 * sco.top3 / sco.n)
                    out.put("$k.usage_top1", 100.0 * sco.w1 / sco.w)
                    out.put("$k.usage_top3", 100.0 * sco.w3 / sco.w)
                    out.put("$k.n", sco.n.toDouble())
                }
                times.sort()
                timesClassic.sort()
                val tk = if (level.id == "std") "swipe.$lang.$engineId" else "swipe.$lang.$engineId.${level.id}"
                out.put("${tk}.decode_cpu_ms_p50", times[times.size / 2])
                out.put("${tk}.decode_cpu_ms_p95", times[(times.size * 95) / 100])
                out.put("${tk}.classic.decode_cpu_ms_p50", timesClassic[timesClassic.size / 2])
                out.put("${tk}.classic.decode_cpu_ms_p95", timesClassic[(timesClassic.size * 95) / 100])
                val h = Score()
                val hc = Score()
                for ((w, p) in running) {
                    val t = gen.generate(p) ?: continue
                    h.add(rank(engine, t, lex, w))
                    hc.add(rank(engine, t, lex, w, classic = true))
                }
                val hk = "swipe.$lang.$engineId.${level.id}.heldout"
                for ((k, sco) in listOf(hk to h, "$hk.classic" to hc)) {
                    out.put("$k.top1", 100.0 * sco.top1 / sco.n.coerceAtLeast(1))
                    out.put("$k.top3", 100.0 * sco.top3 / sco.n.coerceAtLeast(1))
                    out.put("$k.n", sco.n.toDouble())
                }
                println("SWIPE-BENCH $lang $engineId ${level.id}: top10k ${s.top1}/${s.top3} (0.1.22 ${sc.top1}/${sc.top3}) of ${s.n}, held-out ${h.top1}/${h.top3} (0.1.22 ${hc.top1}/${hc.top3}) of ${h.n}")
            }
        }
        sentences(lang, dict, lex, neural)
        previewLatency(lang, lex, neural)
        if (lang == "en") userPairs(dict, lex, neural)
    }

    /** The held-out sentences swiped word by word: no context (0.1.13) against the sentence context, and what the context costs. */
    private fun sentences(lang: String, dict: KdicDictionary, lex: SwipeLexicon, engine: SwipeEngine) {
        val pairs = SentenceSwipes.pairs(heldOutLines(lang))
        val params = SwipeContextPrior.Params.SHARPER
        for ((li, level) in levels.withIndex()) {
            val seed = 20261208L + li * 101 + lang.hashCode()
            val cases = SentenceSwipes.decode(pairs, engine, layout, lex, SyntheticSwipes(layout, seed, level.landingSd, level.overshoot))
            // 0.1.22: the same strokes (same seed), its matching and the context's cap of 0.1.16
            engine.classic = true
            engine.shortWords = false
            engine.longWords = false
            val classicCases = try {
                SentenceSwipes.decode(pairs, engine, layout, lex, SyntheticSwipes(layout, seed, level.landingSd, level.overshoot))
            } finally {
                engine.classic = false
                engine.shortWords = true
                engine.longWords = true
            }
            val base = SentenceSwipes.score(cases, dict, null)
            val ctx = SentenceSwipes.score(cases, dict, params)
            val classicBase = SentenceSwipes.score(classicCases, dict, null)
            val classicCtx = SentenceSwipes.score(classicCases, dict, SwipeContextPrior.Params())
            val k = "swipe.$lang.neural.${level.id}.sentences"
            out.put("$k.n", base.n.toDouble())
            for ((v, r) in listOf("base" to base, "ctx" to ctx, "classic_base" to classicBase, "classic_ctx" to classicCtx)) {
                out.put("$k.$v.top1", r.pct(r.top1))
                out.put("$k.$v.top3", r.pct(r.top3))
            }
            out.put("$k.ctx.fixed", ctx.fixed.toDouble())
            out.put("$k.ctx.broken", ctx.broken.toDouble())
            out.put("$k.classic_ctx.fixed", classicCtx.fixed.toDouble())
            out.put("$k.classic_ctx.broken", classicCtx.broken.toDouble())
            println("SWIPE-BENCH $lang sentences ${level.id}: none $base / context $ctx; 0.1.22 none $classicBase / context $classicCtx")
        }
        // cost, standard noise: building the context once per stroke (the main thread) and decoding with it (the swipe thread)
        val gen = SyntheticSwipes(layout, 20261209L + lang.hashCode(), levels[0].landingSd, levels[0].overshoot)
        val build = ArrayList<Double>()
        val plain = ArrayList<Double>()
        val withCtx = ArrayList<Double>()
        for ((prev, w) in pairs.take(30)) WordFolding.fold(w, lex::columnOf)?.let { gen.generate(it) }?.let { t ->
            engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3, SentenceSwipes.prior(dict, prev, params))
        }
        for ((prev, w) in pairs.take(2000)) {
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            val t = gen.generate(path) ?: continue
            var c0 = now()
            val prior = SentenceSwipes.prior(dict, prev, params)
            build += (now() - c0) / 1e6
            c0 = now()
            engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3)
            plain += (now() - c0) / 1e6
            c0 = now()
            engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3, prior)
            withCtx += (now() - c0) / 1e6
        }
        fun p(list: ArrayList<Double>, q: Int) = list.sorted().let { it[(it.size * q / 100).coerceAtMost(it.size - 1)] }
        out.put("swipe.$lang.neural.decode_nocontext_cpu_ms_p50", p(plain, 50))
        out.put("swipe.$lang.neural.decode_nocontext_cpu_ms_p95", p(plain, 95))
        out.put("swipe.$lang.neural.decode_context_cpu_ms_p50", p(withCtx, 50))
        out.put("swipe.$lang.neural.decode_context_cpu_ms_p95", p(withCtx, 95))
        out.put("swipe.$lang.context_build_cpu_ms_p50", p(build, 50))
        out.put("swipe.$lang.context_build_cpu_ms_p95", p(build, 95))
    }

    /**
     * Two words with one stroke ("to" / "too", "of" / "off") after a word the user's own pairs know, and one case the dictionary
     * alone decides: of 40 strokes of the shared path, how often the expected word comes first without and with the context.
     * The user's pairs are given with the weights the user dictionary would hold (one use each, no decay).
     */
    private fun userPairs(dict: KdicDictionary, lex: SwipeLexicon, engine: SwipeEngine) {
        class PairCase(val id: String, val previous: String, val user: List<Pair<String, Float>>, val path: String, val expect: String)
        val cases = listOf(
            PairCase("going_to6_too1", "going", listOf("to" to 6f, "too" to 1f), "to", "to"),
            PairCase("one_of5_off1", "one", listOf("of" to 5f, "off" to 1f), "of", "of"),
            PairCase("going_too6_to1", "going", listOf("too" to 6f, "to" to 1f), "to", "too"),
            PairCase("dict_turn_off", "turn", emptyList(), "of", "off"),
        )
        val params = SwipeContextPrior.Params.SHARPER
        for ((i, c) in cases.withIndex()) {
            val gen = SyntheticSwipes(layout, 20261210L + i, levels[0].landingSd, levels[0].overshoot)
            val prior = SentenceSwipes.prior(dict, c.previous, params, c.user)
            var base = 0
            var ctx = 0
            repeat(40) {
                val t = gen.generate(c.path) ?: return@repeat
                val cands = engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, SentenceSwipes.POOL)
                if (cands.firstOrNull()?.let { same(it.surface, c.expect) } == true) base++
                if (SentenceSwipes.withPrior(cands, prior).firstOrNull()?.let { same(it.surface, c.expect) } == true) ctx++
            }
            out.put("swipe.en.userpairs.${c.id}.base", base.toDouble())
            out.put("swipe.en.userpairs.${c.id}.ctx", ctx.toDouble())
            println("SWIPE-BENCH user pairs ${c.id}: '${c.expect}' first $base/40 without context, $ctx/40 with")
        }
    }

    /**
     * What showing the word above the finger costs at the lift. The stroke is replayed in its own time (the trace's
     * timestamps): as in `SwipeTypingController`, every 90 ms, when no preview is being decoded and the stroke is long enough,
     * the stroke so far is decoded (its real CPU time measured), one at a time on the one worker. At the lift the stroke's own
     * decode starts when the worker is free: the wait is what the preview adds. Standard noise, the held-out words.
     */
    private fun previewLatency(lang: String, lex: SwipeLexicon, engine: SwipeEngine) {
        val gen = SyntheticSwipes(layout, 20261211L + lang.hashCode(), levels[0].landingSd, levels[0].overshoot)
        val off = ArrayList<Double>()
        val on = ArrayList<Double>()
        val waits = ArrayList<Double>()
        var waited = 0
        for ((_, w) in SentenceSwipes.pairs(heldOutLines(lang)).take(1500)) {
            val path = WordFolding.fold(w, lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            val t = gen.generate(path) ?: continue
            val t0 = t.ts[0]
            var last = t0
            var busyUntil = Double.NEGATIVE_INFINITY // ms since the stroke began
            for (k in 1 until t.size - 1) {
                val at = (t.ts[k] - t0).toDouble()
                if (at < busyUntil || t.ts[k] - last < 90) continue
                last = t.ts[k]
                if (SwipeEngine.isTap(t.xs, t.ys, k + 1, layout)) continue
                val c0 = now()
                engine.decode(t.xs, t.ys, t.ts, k + 1, layout, lex, 1)
                busyUntil = at + (now() - c0) / 1e6
            }
            val lift = (t.ts[t.size - 1] - t0).toDouble()
            val c0 = now()
            engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3)
            val d = (now() - c0) / 1e6
            val wait = maxOf(0.0, busyUntil - lift)
            if (wait > 0.0) waited++
            off += d
            on += wait + d
            waits += wait
        }
        fun p(list: ArrayList<Double>, q: Int) = list.sorted().let { it[(it.size * q / 100).coerceAtMost(it.size - 1)] }
        out.put("swipe.$lang.neural.lift_preview_off_ms_p50", p(off, 50))
        out.put("swipe.$lang.neural.lift_preview_off_ms_p95", p(off, 95))
        out.put("swipe.$lang.neural.lift_preview_on_ms_p50", p(on, 50))
        out.put("swipe.$lang.neural.lift_preview_on_ms_p95", p(on, 95))
        out.put("swipe.$lang.neural.lift_preview_wait_share", 100.0 * waited / off.size.coerceAtLeast(1))
        out.put("swipe.$lang.neural.lift_preview_wait_ms_max", waits.maxOrNull() ?: 0.0)
    }

    /**
     * Swipe in every language with a letter layout ([BenchLayouts]): the 2 000 most frequent words of its dictionary that are a
     * swipe, each once (standard noise), and up to 1 500 words of its held-out sentences in order with the sentence context
     * (both noise levels), now and with the matching of 0.1.22 (and the context's cap of 0.1.16), on the same strokes.
     */
    private fun languages(engine: SwipeEngine) {
        for (name in BenchLayouts.letterLayouts()) {
            val lang = BenchLayouts.languageOf(name)
            if (name == "en_dvorak" || !File(dictDir, "$lang.kdic").isFile) continue
            TranslitSwipes.languageOf(name)?.let { translitRow(name, it, engine); continue }
            // "Swipe through every key" (the default): on an InScript layout its vowel signs are keys and its shifted letters fold
            // onto their keys; every other layout loads exactly as without it
            val l = BenchLayouts.load(name, indicKeys = true) ?: continue
            val dict = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
            val list = words(dict)
            // "Elided words in one swipe" (on by default): French, Italian and Catalan swipe the glued forms too; the lexicon
            // of 0.1.39 is kept for the numbers before it, on the same strokes
            val elisions = SwipeElisions.applies(lang)
            val before = SwipeLexiconBuilder.build(l.letters, list, l.folds)
            val lex = if (elisions) SwipeLexiconBuilder.build(l.letters, SwipeElisions.words(lang, list), l.folds) else before
            val top = ArrayList<String>()
            for ((w, _) in list) {
                if (top.size >= 2000) break
                val path = lex.pathOf(w) ?: continue
                if (path.toSet().size >= 2) top += w
            }
            val gen = SyntheticSwipes(l, 20261212L + name.hashCode(), levels[0].landingSd, levels[0].overshoot)
            val now = Score()
            val old = Score()
            val was = Score()
            for (w in top) {
                val t = gen.generate(lex.pathOf(w)!!) ?: continue
                now.add(rank(engine, t, lex, w, l))
                old.add(rank(engine, t, before, w, l, classic = true))
                if (elisions) was.add(rank(engine, t, before, w, l))
            }
            val k = "swipe.lang.$name"
            out.put("$k.top2000.top1", 100.0 * now.top1 / now.n.coerceAtLeast(1))
            out.put("$k.top2000.top3", 100.0 * now.top3 / now.n.coerceAtLeast(1))
            out.put("$k.top2000.classic.top1", 100.0 * old.top1 / old.n.coerceAtLeast(1))
            out.put("$k.top2000.classic.top3", 100.0 * old.top3 / old.n.coerceAtLeast(1))
            if (elisions) {
                out.put("$k.top2000.before_elisions.top1", 100.0 * was.top1 / was.n.coerceAtLeast(1))
                out.put("$k.top2000.before_elisions.top3", 100.0 * was.top3 / was.n.coerceAtLeast(1))
            }
            val file = File(corpusDir, if (lang == "hi-latn") "hinglish_corpus.txt" else "bench/cv_$lang.txt")
            if (file.isFile) {
                val pairs = SentenceSwipes.pairs(SentenceSwipes.lines(file)).take(1500)
                for ((li, level) in levels.withIndex()) {
                    val seed = 20261213L + li * 101 + name.hashCode()
                    val cases = SentenceSwipes.decode(pairs, engine, l, lex, SyntheticSwipes(l, seed, level.landingSd, level.overshoot))
                    engine.classic = true
                    engine.shortWords = false
                    engine.longWords = false
                    val classicCases = try {
                        SentenceSwipes.decode(pairs, engine, l, before, SyntheticSwipes(l, seed, level.landingSd, level.overshoot))
                    } finally {
                        engine.classic = false
                        engine.shortWords = true
                        engine.longWords = true
                    }
                    val r = SentenceSwipes.score(cases, dict, SwipeContextPrior.Params.SHARPER, elisions = lang.takeIf { elisions })
                    val rc = SentenceSwipes.score(classicCases, dict, SwipeContextPrior.Params())
                    if (elisions) {
                        val wasCases = SentenceSwipes.decode(pairs, engine, l, before, SyntheticSwipes(l, seed, level.landingSd, level.overshoot))
                        val rw = SentenceSwipes.score(wasCases, dict, SwipeContextPrior.Params.SHARPER)
                        out.put("$k.${level.id}.sentences.before_elisions.top1", rw.pct(rw.top1))
                        out.put("$k.${level.id}.sentences.before_elisions.top3", rw.pct(rw.top3))
                    }
                    out.put("$k.${level.id}.sentences.n", r.n.toDouble())
                    out.put("$k.${level.id}.sentences.top1", r.pct(r.top1))
                    out.put("$k.${level.id}.sentences.top3", r.pct(r.top3))
                    out.put("$k.${level.id}.sentences.classic.top1", rc.pct(rc.top1))
                    out.put("$k.${level.id}.sentences.classic.top3", rc.pct(rc.top3))
                }
            }
            println("SWIPE-BENCH language $name: top2000 ${now.top1}/${now.n} (0.1.22 ${old.top1})")
        }
    }

    /** Where the swiped Latin spelling's written word is [native]: 0 first, 1 or 2 among the first three, -1 not. */
    private fun translitRank(engine: SwipeEngine, t: SyntheticSwipes.Trace, l: SwipeLayout, tl: TranslitSwipes.Language, native: String, classic: Boolean): Int {
        engine.classic = classic
        engine.shortWords = !classic
        engine.longWords = !classic
        try {
            val cands = engine.decode(t.xs, t.ys, t.ts, t.size, l, tl.lexicon, 3).map { it.surface }
            return TranslitSwipes.written(cands, tl.transliterator).take(3).indexOf(native)
        } finally {
            engine.classic = false
            engine.shortWords = true
            engine.longWords = true
        }
    }

    /**
     * A layout that types Latin letters and writes an Indian script ([TranslitSwipes]): the 2 000 most frequent Latin spellings
     * of its table, right when the word written is the best word of the spelling swiped (another spelling of the same word is
     * right too); and up to 1 500 words of the held-out sentences people wrote in Latin letters ([TranslitSwipes.heldOut]), each
     * right when the word written is the word of the native-script sentence. The native-script sentence context does not reach
     * these Latin swipes (the pairs are of native words), so the sentence columns have none; now and the matching of 0.1.22.
     */
    private fun translitRow(name: String, lang: String, engine: SwipeEngine) {
        val l = BenchLayouts.load(name) ?: return
        val tl = TranslitSwipes.load(lang, l)
        val top = tl.spellings.asSequence().map { it.first }.filter { it.toSet().size >= 2 }.take(2000).toList()
        val gen = SyntheticSwipes(l, 20261212L + name.hashCode(), levels[0].landingSd, levels[0].overshoot)
        val now = Score()
        val old = Score()
        for (sp in top) {
            val native = tl.table.lookup(sp).firstOrNull()?.word ?: continue
            val t = gen.generate(sp) ?: continue
            now.add(translitRank(engine, t, l, tl, native, classic = false))
            old.add(translitRank(engine, t, l, tl, native, classic = true))
        }
        val k = "swipe.lang.$name"
        out.put("$k.top2000.top1", 100.0 * now.top1 / now.n.coerceAtLeast(1))
        out.put("$k.top2000.top3", 100.0 * now.top3 / now.n.coerceAtLeast(1))
        out.put("$k.top2000.classic.top1", 100.0 * old.top1 / old.n.coerceAtLeast(1))
        out.put("$k.top2000.classic.top3", 100.0 * old.top3 / old.n.coerceAtLeast(1))
        val pairs = TranslitSwipes.heldOut(lang).flatten().filter { (_, lat) -> TranslitSwipes.path(lat)?.let { it.toSet().size >= 2 } == true }.take(1500)
        for ((li, level) in levels.withIndex()) {
            val g = SyntheticSwipes(l, 20261213L + li * 101 + name.hashCode(), level.landingSd, level.overshoot)
            val r = Score()
            val rc = Score()
            for ((native, lat) in pairs) {
                val t = g.generate(TranslitSwipes.path(lat)!!) ?: continue
                r.add(translitRank(engine, t, l, tl, native, classic = false))
                rc.add(translitRank(engine, t, l, tl, native, classic = true))
            }
            out.put("$k.${level.id}.sentences.n", r.n.toDouble())
            out.put("$k.${level.id}.sentences.top1", 100.0 * r.top1 / r.n.coerceAtLeast(1))
            out.put("$k.${level.id}.sentences.top3", 100.0 * r.top3 / r.n.coerceAtLeast(1))
            out.put("$k.${level.id}.sentences.classic.top1", 100.0 * rc.top1 / rc.n.coerceAtLeast(1))
            out.put("$k.${level.id}.sentences.classic.top3", 100.0 * rc.top3 / rc.n.coerceAtLeast(1))
        }
        println("SWIPE-BENCH language $name (Latin letters): top2000 ${now.top1}/${now.n} (0.1.22 ${old.top1})")
    }

    /** The dictionary of [lang] with its language pack's next-word table where there is one, as on a phone with the pack. */
    private fun dictWithPack(lang: String): KdicDictionary {
        val d = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
        val kdp = File(dictDir, "$lang.kdp")
        return if (kdp.isFile) d.withPairsFrom(kdp.readBytes()) else d
    }

    private fun pct(k: Int, n: Int) = 100.0 * k / n.coerceAtLeast(1)

    private fun q(list: List<Double>, p: Int) = list.sorted().let { if (it.isEmpty()) 0.0 else it[(it.size * p / 100).coerceAtMost(it.size - 1)] }

    /**
     * Swipe on the Indian-script layouts, every word of each language's held-out sentences in order (standard noise, the
     * sentence context with the pack's word pairs, as on a phone with the language pack); a word that cannot be swiped counts
     * as a miss. InScript: the strokes a finger draws through every key the word is typed with, read with the keys of 0.1.39
     * (the consonant keys only) and with "Swipe through every key" (the default), and the strokes drawn through 0.1.39's keys
     * alone read as 0.1.39 reads them; the model-free decoder on the same strokes. Latin letters ([TranslitSwipes]): the Latin
     * words people wrote for the sentence, the word written against the word of the native-script sentence, and what tapping
     * the same Latin word and a space writes.
     */
    private fun indic(engine: SwipeEngine, geometric: SwipeEngine) {
        for (name in BenchLayouts.letterLayouts().filter { BenchLayouts.isIndic(it) }) {
            val lang = BenchLayouts.languageOf(name)
            val oldL = BenchLayouts.load(name)!!
            val newL = BenchLayouts.load(name, indicKeys = true)!!
            val dict = dictWithPack(lang)
            val list = words(dict)
            var c0 = System.nanoTime()
            val oldLex = SwipeLexiconBuilder.build(oldL.letters, list)
            val oldBuild = (System.nanoTime() - c0) / 1e6
            c0 = System.nanoTime()
            val newLex = SwipeLexiconBuilder.build(newL.letters, list, newL.folds)
            val newBuild = (System.nanoTime() - c0) / 1e6
            val pairs = SentenceSwipes.pairs(SentenceSwipes.lines(File(corpusDir, "bench/cv_$lang.txt")))
            val genNew = SyntheticSwipes(newL, 20261214L + name.hashCode(), levels[0].landingSd, levels[0].overshoot)
            val genOld = SyntheticSwipes(oldL, 20261215L + name.hashCode(), levels[0].landingSd, levels[0].overshoot)
            val params = SwipeContextPrior.Params.SHARPER
            var n = 0; var swOld = 0; var swNew = 0; var now1 = 0; var now3 = 0; var oldEvery = 0; var oldCons = 0; var geo1 = 0
            val tNow = ArrayList<Double>(); val tOld = ArrayList<Double>()
            fun ranked(cands: List<io.github.namanwtf.kaon.swipe.SwipeCandidate>, prev: String?, w: String) =
                SentenceSwipes.withPrior(cands, SentenceSwipes.prior(dict, prev, params)).indexOfFirst { same(it.surface, w) }
            for ((i, pw) in pairs.withIndex()) {
                val (prev, w) = pw
                n++
                val pOld = oldLex.pathOf(w)?.takeIf { it.toSet().size >= 2 }
                val pNew = newLex.pathOf(w)?.takeIf { it.toSet().size >= 2 }
                if (pOld != null) swOld++
                if (pOld != null) genOld.generate(pOld)?.let { t ->
                    if (ranked(engine.decode(t.xs, t.ys, t.ts, t.size, oldL, oldLex, SentenceSwipes.POOL), prev, w) == 0) oldCons++
                }
                if (pNew == null) continue
                swNew++
                val t = genNew.generate(pNew) ?: continue
                var c = now()
                val a = engine.decode(t.xs, t.ys, t.ts, t.size, newL, newLex, SentenceSwipes.POOL)
                if (i >= 30) tNow += (now() - c) / 1e6
                val r = ranked(a, prev, w)
                if (r == 0) now1++
                if (r in 0..2) now3++
                c = now()
                val b = engine.decode(t.xs, t.ys, t.ts, t.size, oldL, oldLex, SentenceSwipes.POOL)
                if (i >= 30) tOld += (now() - c) / 1e6
                if (ranked(b, prev, w) == 0) oldEvery++
                if (ranked(geometric.decode(t.xs, t.ys, t.ts, t.size, newL, newLex, SentenceSwipes.POOL), prev, w) == 0) geo1++
            }
            val k = "swipe.indic.$name"
            out.put("$k.words", n.toDouble())
            out.put("$k.in_dictionary", pct(pairs.count { dict.contains(it.second.lowercase(dict.locale)) }, n))
            out.put("$k.swipeable_0139", pct(swOld, n))
            out.put("$k.swipeable_now", pct(swNew, n))
            out.put("$k.top1_now", pct(now1, n))
            out.put("$k.top3_now", pct(now3, n))
            out.put("$k.top1_0139_every_key", pct(oldEvery, n))
            out.put("$k.top1_0139_consonants", pct(oldCons, n))
            out.put("$k.top1_geometric", pct(geo1, n))
            out.put("$k.decode_cpu_ms_p50", q(tNow, 50))
            out.put("$k.decode_cpu_ms_p95", q(tNow, 95))
            out.put("$k.decode_cpu_ms_p50_0139", q(tOld, 50))
            out.put("$k.decode_cpu_ms_p95_0139", q(tOld, 95))
            out.put("$k.lexicon_words", newLex.wordCount.toDouble())
            out.put("$k.lexicon_words_0139", oldLex.wordCount.toDouble())
            out.put("$k.lexicon_mb", newLex.approxMemoryBytes() / 1e6)
            out.put("$k.lexicon_mb_0139", oldLex.approxMemoryBytes() / 1e6)
            out.put("$k.lexicon_build_ms", newBuild)
            out.put("$k.lexicon_build_ms_0139", oldBuild)
            println("SWIPE-BENCH indic $name: $n words, now ${pct(now1, n)} (0.1.39 every-key strokes ${pct(oldEvery, n)}, consonant strokes ${pct(oldCons, n)})")
        }
        for (name in BenchLayouts.letterLayouts().filter { TranslitSwipes.languageOf(it) != null }) {
            val lang = TranslitSwipes.languageOf(name)!!
            val l = BenchLayouts.load(name) ?: continue
            val tl = TranslitSwipes.load(lang, l)
            val gen = SyntheticSwipes(l, 20261216L + name.hashCode(), levels[0].landingSd, levels[0].overshoot)
            var n = 0; var sw = 0; var typed = 0; var latin = 0; var w1 = 0; var w3 = 0
            val times = ArrayList<Double>()
            for ((native, lat0) in TranslitSwipes.heldOut(lang).flatten()) {
                n++
                val lat = TranslitSwipes.path(lat0) ?: continue
                if (tl.transliterator.choices(lat, 3).best == native) typed++
                if (lat.toSet().size < 2) continue
                sw++
                val t = gen.generate(lat) ?: continue
                val c = now()
                val cands = engine.decode(t.xs, t.ys, t.ts, t.size, l, tl.lexicon, 3).map { it.surface }
                if (n > 30) times += (now() - c) / 1e6
                if (cands.firstOrNull() == lat) latin++
                val written = TranslitSwipes.written(cands, tl.transliterator)
                if (written.firstOrNull() == native) w1++
                if (native in written.take(3)) w3++
            }
            val k = "swipe.indic.$name"
            out.put("$k.words", n.toDouble())
            out.put("$k.swipeable_now", pct(sw, n))
            out.put("$k.typed_top1", pct(typed, n))
            out.put("$k.latin_top1", pct(latin, n))
            out.put("$k.top1_now", pct(w1, n))
            out.put("$k.top3_now", pct(w3, n))
            out.put("$k.decode_cpu_ms_p50", q(times, 50))
            out.put("$k.decode_cpu_ms_p95", q(times, 95))
            out.put("$k.lexicon_words", tl.lexicon.wordCount.toDouble())
            out.put("$k.lexicon_mb", tl.lexicon.approxMemoryBytes() / 1e6)
            println("SWIPE-BENCH indic $name: $n words, the swipe writes the word ${pct(w1, n)}, typing it ${pct(typed, n)}")
        }
    }

    private fun heldOutFiles(lang: String) = when (lang) {
        "en" -> listOf("replay_chat_en.txt", "replay_prose_en.txt", "replay_lower_en.txt", "bench/cv_en.txt")
        "hi-latn" -> listOf("hinglish_corpus.txt")
        else -> error(lang)
    }

    private fun heldOutLines(lang: String): List<String> = heldOutFiles(lang).flatMap { SentenceSwipes.lines(File(corpusDir, it)) }

    /** The held-out sentences of the bench for [lang] (docs/BENCHMARK.md, "Text"), as words. */
    private fun heldOut(lang: String): List<List<String>> {
        val files = heldOutFiles(lang)
        val word = Regex("[\\p{L}][\\p{L}'’]*")
        return files.flatMap { f ->
            File(corpusDir, f).readLines()
                .takeWhile { !it.startsWith("## ") } // the Hinglish file's typo pairs follow its messages
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line -> word.findAll(line).map { it.value.trimEnd('\'', '’') }.toList() }
        }
    }

    /** The recorded strokes of the repository: two of swipes.jsonl and the four beam cases of ctc_golden.json. */
    private fun recorded(engine: SwipeEngine) {
        val dict = KdicDictionary.read(File(dictDir, "en.kdic").readBytes())
        val list = words(dict)
        var n = 0
        var top1 = 0
        var top3 = 0
        val grid = SwipeEngineTest.gridLayout()
        val gridLex = SwipeLexiconBuilder.build(grid.letters, list)
        for (line in SwipeTestData.resource("swipes.jsonl").lines().filter { it.isNotBlank() }) {
            val o = Json.parseToJsonElement(line).jsonObject
            val word = o["word"]!!.jsonPrimitive.content
            val c = o["curve"]!!.jsonObject
            val x = c["x"]!!.jsonArray.doubles(); val y = c["y"]!!.jsonArray.doubles(); val t = c["t"]!!.jsonArray.doubles()
            val r = engine.decode(FloatArray(x.size) { x[it].toFloat() }, FloatArray(x.size) { y[it].toFloat() }, LongArray(x.size) { t[it].toLong() }, x.size, grid, gridLex, 5)
                .indexOfFirst { same(it.surface, word) }
            n++; if (r == 0) top1++; if (r in 0..2) top3++
        }
        val goldenLex = SwipeLexiconBuilder.build(SwipeTestData.goldenLayout.letters, list)
        for (case in SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }.filter { it["kind"]!!.jsonPrimitive.content == "beam" }) {
            val word = case["name"]!!.jsonPrimitive.content.removePrefix("model_")
            val p = case["points"]!!.jsonObject
            val x = p["x"]!!.jsonArray.doubles(); val y = p["y"]!!.jsonArray.doubles(); val t = p["t"]!!.jsonArray.doubles()
            val r = engine.decode(FloatArray(x.size) { x[it].toFloat() }, FloatArray(x.size) { y[it].toFloat() }, LongArray(x.size) { t[it].toLong() }, x.size, SwipeTestData.goldenLayout, goldenLex, 5)
                .indexOfFirst { same(it.surface, word) }
            n++; if (r == 0) top1++; if (r in 0..2) top3++
        }
        out.put("swipe.en.recorded.n", n.toDouble())
        out.put("swipe.en.recorded.top1", top1.toDouble())
        out.put("swipe.en.recorded.top3", top3.toDouble())
    }
}

/** The numbers of one module's part of the bench, written as `id<TAB>value` lines for the app's part to collect. */
class BenchOut(private val part: String) {
    private val values = LinkedHashMap<String, Double>()
    fun put(id: String, value: Double) { values[id] = value }
    fun write() {
        val dir = File(System.getProperty("kaon.benchOut") ?: "build/kaon-bench").also { it.mkdirs() }
        File(dir, "$part.tsv").writeText(values.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    }
}
