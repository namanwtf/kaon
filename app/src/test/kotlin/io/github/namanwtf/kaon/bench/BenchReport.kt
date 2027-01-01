package io.github.namanwtf.kaon.bench

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The bench's outputs: the JSON (one flat map of metric ids), the generated tables of docs/BENCHMARK.md, the baseline check. */
object BenchReport {
    const val BEGIN = "<!-- kaon-bench:generated:begin -->"
    const val END = "<!-- kaon-bench:generated:end -->"
    const val SKELETON = "# Kaon Bench\n\n$BEGIN\n$END\n"

    /**
     * The headline numbers the baseline check guards: id, whether higher is better, and the margin (in the metric's own unit,
     * percentage points for rates) by which a later run may be worse before the check fails. Only deterministic numbers (the
     * text, the seeds and the code fix them); timings and memory vary between machines and are not checked.
     */
    class Headline(val id: String, val higherIsBetter: Boolean, val margin: Double)

    val HEADLINE: List<Headline> = buildList {
        for (c in listOf("en.kaon", "en.cv", "hi-latn", "de.cv", "fr.cv")) {
            add(Headline("nextword.$c.top1", true, 1.0))
            add(Headline("nextword.$c.top3", true, 1.0))
            add(Headline("complete.$c.k2.top3", true, 1.0))
            add(Headline("ksr.$c", true, 1.0))
            add(Headline("ac.$c.n1.wer_after", false, 0.5))
            add(Headline("ac.$c.n1.false_corr", false, 0.3))
            add(Headline("ac.$c.clean.false_corr", false, 0.3))
        }
        for (lang in listOf("en", "hi-latn")) {
            add(Headline("swipe.$lang.neural.std.top10k.top1", true, 1.0))
            add(Headline("swipe.$lang.neural.std.heldout.top1", true, 1.0))
        }
        for ((lang, _) in BenchText.LANGUAGE_LAYOUTS) {
            val c = if (lang == "hi-latn") "hi-latn.htop" else "$lang.cv"
            add(Headline("nextword.$c.top3", true, 1.0))
            add(Headline("ksr.$c", true, 1.0))
            add(Headline("ac.$c.n1.wer_after", false, 0.5))
        }
        add(Headline("emoji.en.hit", true, 2.0))
        add(Headline("emoji.en.false_per100", false, 0.5))
        add(Headline("flick.en.chat.typed1.hit", true, 1.0))
        add(Headline("flick.en.play.after.hit", true, 1.0))
    }

    fun regressions(baseline: Map<String, Double>, now: Map<String, Double>): List<String> = HEADLINE.mapNotNull { h ->
        val b = baseline[h.id] ?: return@mapNotNull null
        val n = now[h.id] ?: return@mapNotNull "${h.id}: missing (baseline %.2f)".format(Locale.ROOT, b)
        val worse = if (h.higherIsBetter) b - n else n - b
        if (worse > h.margin) "${h.id}: %.2f, baseline %.2f (allowed %.2f worse)".format(Locale.ROOT, n, b, h.margin) else null
    }

    // ---- meta and JSON ------------------------------------------------------------------------------------------------

    /**
     * The commit comes from the kaonBench task (app/build.gradle.kts asks git and passes kaon.benchGit and
     * kaon.benchGitStatus): test code runs no processes (NetworkIsolationTest).
     */
    @Suppress("UNUSED_PARAMETER")
    fun meta(root: File): Map<String, String> {
        val sha = System.getProperty("kaon.benchGit")?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown"
        // the bench's own outputs do not count as local changes
        val dirty = System.getProperty("kaon.benchGitStatus").orEmpty().lines()
            .any { it.isNotBlank() && !it.contains("docs/BENCHMARK.md") && !it.contains("docs/benchmark/") }
        return linkedMapOf(
            "bench" to "Kaon Bench",
            "format" to "1",
            "git" to sha + if (dirty) "+local-changes" else "",
            "date" to DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.now().atOffset(ZoneOffset.UTC)),
            "jvm" to "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}",
            "os" to "${System.getProperty("os.name")} ${System.getProperty("os.arch")}, ${Runtime.getRuntime().availableProcessors()} CPUs",
        )
    }

    fun json(meta: Map<String, String>, metrics: Map<String, Double>): String = buildString {
        append("{\n")
        for ((k, v) in meta) append("  \"$k\": \"${v.replace("\"", "'")}\",\n")
        append("  \"metrics\": {\n")
        val sorted = metrics.toSortedMap()
        for ((i, e) in sorted.entries.withIndex()) {
            append("    \"${e.key}\": ${"%.4f".format(Locale.ROOT, e.value)}")
            append(if (i == sorted.size - 1) "\n" else ",\n")
        }
        append("  }\n}\n")
    }

    /** The metrics of a file written by [json]. */
    fun parse(json: String): Map<String, Double> {
        val body = json.substringAfter("\"metrics\"").substringAfter('{').substringBefore('}')
        val re = Regex("\"([^\"]+)\"\\s*:\\s*(-?[0-9.]+(?:[eE][-+]?[0-9]+)?)")
        return re.findAll(body).associate { it.groupValues[1] to it.groupValues[2].toDouble() }
    }

    fun metaOf(json: String): Map<String, String> =
        Regex("\"(\\w+)\"\\s*:\\s*\"([^\"]*)\"").findAll(json.substringBefore("\"metrics\"")).associate { it.groupValues[1] to it.groupValues[2] }

    /** [doc] with the text between the markers replaced by [generated]. */
    fun splice(doc: String, generated: String): String {
        val a = doc.indexOf(BEGIN)
        val b = doc.indexOf(END)
        require(a >= 0 && b > a) { "docs/BENCHMARK.md lacks the markers $BEGIN / $END" }
        return doc.substring(0, a + BEGIN.length) + "\n" + generated.trimEnd() + "\n" + doc.substring(b)
    }

    // ---- markdown -------------------------------------------------------------------------------------------------------

    private val CORPORA = listOf("en.kaon" to "en (Kaon text)", "en.cv" to "en (Common Voice)", "hi-latn" to "Hinglish", "de.cv" to "de (Common Voice)", "fr.cv" to "fr (Common Voice)")

    fun markdown(meta: Map<String, String>, m: Map<String, Double>): String = buildString {
        fun f(id: String, digits: Int = 1): String = m[id]?.let { "%.${digits}f".format(Locale.ROOT, it) } ?: "-"
        fun p(id: String) = m[id]?.let { "%.1f %%".format(Locale.ROOT, it) } ?: "-"
        fun row(label: String, cells: List<String>) = append("| $label | ${cells.joinToString(" | ")} |\n")
        fun header(first: String, cols: List<String>) {
            append("| $first | ${cols.joinToString(" | ")} |\n")
            append("|---|${cols.joinToString("") { "---|" }}\n")
        }
        val ids = CORPORA.map { it.first }

        append("_Generated by `./gradlew kaonBench` on ${meta["date"]} at commit `${meta["git"]}` (${meta["jvm"]}, ${meta["os"]}). ")
        append("Do not edit between the markers; the JSON is [docs/benchmark/kaon-bench.json](benchmark/kaon-bench.json)._\n\n")

        append("### Text\n\n")
        header("corpus", listOf("layout", "sentences", "words"))
        for ((id, label) in CORPORA) {
            val c = BenchText.corpora().first { it.id == id }
            row(label, listOf("`${c.layoutId}`", f("corpus.$id.sentences", 0), f("corpus.$id.words", 0)))
        }

        append("\n### Prediction and completion (suggestion bar, 3 slots)\n\n")
        header("metric", CORPORA.map { it.second })
        row("next word top-1 (every word)", ids.map { p("nextword.$it.top1") })
        row("next word top-3 (every word)", ids.map { p("nextword.$it.top3") })
        row("next word top-1 (after a word)", ids.map { p("nextword.$it.after.top1") })
        row("next word top-3 (after a word)", ids.map { p("nextword.$it.after.top3") })
        for (k in 1..3) row("completion top-3 after $k letter${if (k > 1) "s" else ""}", ids.map { p("complete.$it.k$k.top3") })
        for (k in 1..3) row("completion top-1 after $k letter${if (k > 1) "s" else ""}", ids.map { p("complete.$it.k$k.top1") })
        row("**keystroke savings (KSR)**", ids.map { "**${p("ksr.$it")}**" })
        row("sentences whose text came out different (KSR replay)", ids.map { "${f("ksr.$it.text_differs", 0)} of ${f("corpus.$it.sentences", 0)}" })

        append("\n### Every language (held-out samples, 3 slots, n1 taps)\n\n")
        append("The languages without a column above, each on its own held-out sample (tools/bench/make_heldout.py), with German and French ")
        append("repeated from the tables above. Next-word top-3 counts every word, sentence starts included.\n\n")
        header("language", listOf("sentences / words", "next word top-1", "next word top-3", "top-3 after a word", "completion top-3, 2 letters", "KSR", "n1 WER before / after", "n1 false corrections"))
        val langIds = listOf("de.cv", "fr.cv") + BenchText.LANGUAGE_LAYOUTS.map { (lang, _) -> if (lang == "hi-latn") "hi-latn.htop" else "$lang.cv" }
        for (id in langIds) {
            row(if (id == "hi-latn.htop") "hi-latn (Hinglish-TOP)" else id.substringBefore('.'), listOf(
                "${f("corpus.$id.sentences", 0)} / ${f("corpus.$id.words", 0)}", p("nextword.$id.top1"), p("nextword.$id.top3"),
                p("nextword.$id.after.top3"), p("complete.$id.k2.top3"), p("ksr.$id"),
                "${p("ac.$id.n1.wer_before")} / ${p("ac.$id.n1.wer_after")}", p("ac.$id.n1.false_corr"),
            ))
        }

        append("\n### Auto-correct under simulated taps\n\n")
        append("Touch model: ")
        append(TouchModel.LEVELS.joinToString("; ") { "${it.id} = ${it.title} (sd ${f("touch.${it.id}.sd_x_keys", 2)} key widths across, ${f("touch.${it.id}.sd_y_keys", 2)} row heights down)" })
        append(". Clean = every letter typed exactly.\n\n")
        header("metric", CORPORA.map { it.second })
        row("clean: correct words changed (false corrections)", ids.map { p("ac.$it.clean.false_corr") })
        for (l in TouchModel.LEVELS) {
            row("${l.id}: word error rate before correction", ids.map { p("ac.$it.${l.id}.wer_before") })
            row("**${l.id}: word error rate after auto-correct**", ids.map { "**${p("ac.$it.${l.id}.wer_after")}**" })
            row("${l.id}: mistyped words fixed", ids.map { p("ac.$it.${l.id}.fixed") })
            row("${l.id}: false-correction rate (right words changed)", ids.map { p("ac.$it.${l.id}.false_corr") })
            row("${l.id}: typed valid words kept as typed", ids.map { p("ac.$it.${l.id}.valid_kept") })
            row("${l.id}: real-word errors (slip gave another valid word), of all words", ids.map { p("ac.$it.${l.id}.real_word_errors") })
        }

        append("\n### Swipe (synthetic strokes, neural decoder as shipped; QWERTY 1080 x 480 px)\n\n")
        append("Each cell: now (\"Sharper swipe matching\", \"Better short words\" and \"Better long words\" on, the defaults), and in brackets the same strokes matched as in Kaon 0.1.22 (all three off).\n\n")
        // now, then the same strokes with the matching of 0.1.22 (key [id] with ".classic" before the last part, or [old])
        fun pc(id: String, old: String = id.substringBeforeLast('.') + ".classic." + id.substringAfterLast('.')) = "${p(id)} (${p(old)})"
        header("set", listOf("en top-1", "en top-3", "Hinglish top-1", "Hinglish top-3"))
        for ((lvl, name) in listOf("std" to "standard noise (sd 0.18 key)", "sloppy" to "sloppy (sd 0.30 key, overshoot)")) {
            row("10k most frequent words, each once, $name", listOf("en", "hi-latn").flatMap { l -> listOf(pc("swipe.$l.neural.$lvl.top10k.top1"), pc("swipe.$l.neural.$lvl.top10k.top3")) })
            row("same, weighted by word frequency, $name", listOf("en", "hi-latn").flatMap { l -> listOf(pc("swipe.$l.neural.$lvl.top10k.usage_top1"), pc("swipe.$l.neural.$lvl.top10k.usage_top3")) })
            row("words of the held-out sentences, $name", listOf("en", "hi-latn").flatMap { l -> listOf(pc("swipe.$l.neural.$lvl.heldout.top1"), pc("swipe.$l.neural.$lvl.heldout.top3")) })
            for ((v, what) in listOf("base" to "held-out sentences in order, no sentence context (0.1.13)", "ctx" to "same strokes, with sentence context (default)")) {
                row("$what, $name", listOf("en", "hi-latn").flatMap { l ->
                    listOf("top1", "top3").map { r -> pc("swipe.$l.neural.$lvl.sentences.$v.$r", "swipe.$l.neural.$lvl.sentences.classic_$v.$r") }
                })
            }
        }
        row("model-free fallback, 10k words, standard noise", listOf(pc("swipe.en.geometric.std.top10k.top1"), pc("swipe.en.geometric.std.top10k.top3"), "-", "-"))
        row("recorded strokes in the repository (count right of ${f("swipe.en.recorded.n", 0)})", listOf(f("swipe.en.recorded.top1", 0), f("swipe.en.recorded.top3", 0), "-", "-"))
        append("\nHeld-out swipe words: en ${f("swipe.en.heldout_words", 0)} (${f("swipe.en.heldout_oov_pct")} % not in the dictionary), Hinglish ${f("swipe.hi-latn.heldout_words", 0)}.\n")
        append("\nSentence context, words it put first that were wrong without it / words it took from first place (standard, sloppy), now and as in 0.1.22: ")
        append(listOf("en", "hi-latn").joinToString("; ") { l ->
            "$l " + listOf("std", "sloppy").joinToString(", ") { lvl ->
                "${f("swipe.$l.neural.$lvl.sentences.ctx.fixed", 0)} / ${f("swipe.$l.neural.$lvl.sentences.ctx.broken", 0)} " +
                    "(${f("swipe.$l.neural.$lvl.sentences.classic_ctx.fixed", 0)} / ${f("swipe.$l.neural.$lvl.sentences.classic_ctx.broken", 0)})"
            }
        })
        append(" (of ${f("swipe.en.neural.std.sentences.n", 0)} en and ${f("swipe.hi-latn.neural.std.sentences.n", 0)} Hinglish swiped words).\n")

        val langs = m.keys.mapNotNull { Regex("swipe\\.lang\\.(.+)\\.top2000\\.top1").matchEntire(it)?.groupValues?.get(1) }.sorted()
        if (langs.isNotEmpty()) {
            append("\n### Swipe in every language with a letter layout (synthetic strokes, neural decoder)\n\n")
            append("The layout's own key geometry; the 2 000 most frequent words of the language's dictionary that are a swipe, each once, standard noise; ")
            append("and up to 1 500 words of its held-out sentences in order, with the sentence context. Now (in brackets: as in 0.1.22). ")
            append("The InScript layouts (`*_inscript`) with \"Swipe through every key\" (the default after 0.1.39): every word is a swipe there, drawn through ")
            append("the keys it is typed with. The Latin-letters layouts (`*_translit_qwerty`): the 2 000 most frequent Latin spellings of the ")
            append("language's table, right when the word written is the spelling's word, and the held-out sentences people wrote in Latin letters ")
            append("(without a sentence context: the pairs are of native-script words).\n\n")
            header("layout", listOf("2 000 words top-1", "2 000 words top-3", "sentences, standard: top-1", "sentences, sloppy: top-1", "sentence words"))
            for (n in langs) {
                val k = "swipe.lang.$n"
                row("`$n`", listOf(pc("$k.top2000.top1"), pc("$k.top2000.top3"), pc("$k.std.sentences.top1"), pc("$k.sloppy.sentences.top1"), f("$k.std.sentences.n", 0)))
            }
        }
        append("\nSentence context with the user's own word pairs, English, 40 strokes of one path each (standard noise), times the expected word came first without / with the context: ")
        append(listOf(
            "going_to6_too1" to "\"to\" after \"going\" (user wrote \"going to\" 6 times, \"going too\" once)",
            "one_of5_off1" to "\"of\" after \"one\" (\"one of\" 5, \"one off\" 1)",
            "going_too6_to1" to "\"too\" after \"going\" (\"going too\" 6, \"going to\" 1)",
            "dict_turn_off" to "\"off\" after \"turn\" (no user pairs, the dictionary's alone)",
        ).joinToString("; ") { (id, what) -> "$what ${f("swipe.en.userpairs.$id.base", 0)} / ${f("swipe.en.userpairs.$id.ctx", 0)}" })
        append(".\n")

        val indic = m.keys.mapNotNull { Regex("swipe\\.indic\\.(.+_inscript)\\.words").matchEntire(it)?.groupValues?.get(1) }.sorted()
        if (indic.isNotEmpty()) {
            append("\n### Swipe on the Indian-script layouts (held-out sentences, every word)\n\n")
            append("Every word of each language's held-out sentences in order, standard noise, with the sentence context (the language pack's word pairs, ")
            append("as on a phone with the pack); a word that cannot be swiped is a miss. InScript: the stroke a finger draws through every key the word is ")
            append("typed with (किताब through क ि त ा ब, भारत through ब ा र त), read with \"Swipe through every key\" (now) and with the keys of 0.1.39 ")
            append("(the consonant keys only); and the stroke through 0.1.39's keys alone (क त ब; a word with a letter on shift or a long press has none), ")
            append("read as 0.1.39 reads it. The model-free decoder on the now strokes.\n\n")
            header("layout", listOf("words", "in the dictionary", "a swipe: 0.1.39 / now", "top-1 now", "top-3 now", "0.1.39, stroke through every key", "0.1.39, stroke through its keys", "model-free now", "decode CPU p50 / p95 (ms), now (0.1.39)", "lexicon words, MB: now (0.1.39)"))
            for (n in indic) {
                val k = "swipe.indic.$n"
                row("`$n`", listOf(f("$k.words", 0), p("$k.in_dictionary"), "${p("$k.swipeable_0139")} / ${p("$k.swipeable_now")}", "**${p("$k.top1_now")}**", p("$k.top3_now"),
                    p("$k.top1_0139_every_key"), p("$k.top1_0139_consonants"), p("$k.top1_geometric"),
                    "${f("$k.decode_cpu_ms_p50", 2)} / ${f("$k.decode_cpu_ms_p95", 2)} (${f("$k.decode_cpu_ms_p50_0139", 2)} / ${f("$k.decode_cpu_ms_p95_0139", 2)})",
                    "${f("$k.lexicon_words", 0)}, ${f("$k.lexicon_mb")} (${f("$k.lexicon_words_0139", 0)}, ${f("$k.lexicon_mb_0139")})"))
            }
            val latin = m.keys.mapNotNull { Regex("swipe\\.indic\\.(.+_translit_qwerty)\\.words").matchEntire(it)?.groupValues?.get(1) }.sorted()
            if (latin.isNotEmpty()) {
                append("\nThe Latin-letters layouts, on the held-out sentences people wrote in Latin letters (Dakshina's romanised test split; Hindi: Kaon's ")
                append("chat sentences, tools/voice/hinglish/heldout.tsv), each Latin word swiped as written, right when the word written is the word of ")
                append("the native-script sentence. Unchanged since 0.1.39 (measured for the first time); \"tapped\" is the same Latin word typed and a space.\n\n")
                header("layout", listOf("words", "a swipe", "the swipe writes the word", "among the first three", "tapped and a space", "Latin spelling read back", "decode CPU p50 / p95 (ms)", "lexicon spellings, MB"))
                for (n in latin) {
                    val k = "swipe.indic.$n"
                    row("`$n`", listOf(f("$k.words", 0), p("$k.swipeable_now"), "**${p("$k.top1_now")}**", p("$k.top3_now"), p("$k.typed_top1"), p("$k.latin_top1"),
                        "${f("$k.decode_cpu_ms_p50", 2)} / ${f("$k.decode_cpu_ms_p95", 2)}", "${f("$k.lexicon_words", 0)}, ${f("$k.lexicon_mb")}"))
                }
            }
        }
        append("\n### Flick-up words on the keys (English, contextual rule as shipped)\n\n")
        header("held-out text", listOf("start of sentence: hit / keys / wrong", "after a word", "1 letter typed", "2 letters typed"))
        for ((id, name) in listOf("play" to "play (1895), test part", "chat" to "chat messages", "chat2" to "chat messages, second set")) {
            row(name, listOf("start", "after", "typed1", "typed2").map { r -> "${p("flick.en.$id.$r.hit")} / ${f("flick.en.$id.$r.keys")} / ${p("flick.en.$id.$r.wrong")}" })
        }
        row("keystrokes a flick saves (FlickReplay): chat / prose / lower-case chat", listOf(p("flick.en.replay.chat.saved"), p("flick.en.replay.prose.saved"), p("flick.en.replay.lower.saved"), ""))

        append("\n### Emoji suggestions (English held-out chat, ${f("emoji.en.messages", 0)} messages)\n\n")
        header("hit rate", listOf("offers that fit", "false offers per 100 words", "offers per 100 words", "offers per 100 words in messages that call for none"))
        row(p("emoji.en.hit"), listOf(p("emoji.en.fit_share"), f("emoji.en.false_per100"), f("emoji.en.offers_per100"), f("emoji.en.plain_per100")))

        append("\n### Cost (desktop JVM: a proxy, a phone is slower)\n\n")
        header("language", listOf("bar question per key, CPU p50 / p95", "load: parse / ready (ms)", "file (KB)", "engine heap (MB)", "swipe decode CPU p50 / p95 (ms)", "swipe lexicon build (ms) / size (MB)"))
        for ((id, lang) in listOf("en.kaon" to "en", "hi-latn" to "hi-latn", "de.cv" to "de", "fr.cv" to "fr")) {
            row(lang, listOf(
                "${f("cost.$id.suggest_us_p50", 0)} / ${f("cost.$id.suggest_us_p95", 0)} µs",
                "${f("cost.load.$lang.parse_ms")} / ${f("cost.load.$lang.ready_ms")}",
                f("cost.load.$lang.file_kb", 0),
                f("cost.mem.$lang.engine_mb"),
                if (m.containsKey("swipe.$lang.neural.decode_cpu_ms_p50")) {
                    "${f("swipe.$lang.neural.decode_cpu_ms_p50", 2)} / ${f("swipe.$lang.neural.decode_cpu_ms_p95", 2)} " +
                        "(0.1.22: ${f("swipe.$lang.neural.classic.decode_cpu_ms_p50", 2)} / ${f("swipe.$lang.neural.classic.decode_cpu_ms_p95", 2)})"
                } else {
                    "-"
                },
                if (m.containsKey("swipe.$lang.lexicon_build_ms")) "${f("swipe.$lang.lexicon_build_ms", 0)} / ${f("swipe.$lang.lexicon_mb")}" else "-",
            ))
        }
        append("\nSwipe decode CPU p50 / p95 on the sloppy strokes, now / as in 0.1.22: ")
        append(listOf("en", "hi-latn").joinToString("; ") { l ->
            "$l ${f("swipe.$l.neural.sloppy.decode_cpu_ms_p50", 2)} / ${f("swipe.$l.neural.sloppy.decode_cpu_ms_p95", 2)} ms, " +
                "${f("swipe.$l.neural.sloppy.classic.decode_cpu_ms_p50", 2)} / ${f("swipe.$l.neural.sloppy.classic.decode_cpu_ms_p95", 2)} ms"
        })
        append(".\n")
        append("\nSwipe decode CPU p50 / p95 on the strokes of the held-out sentences (another set of strokes than the table's) without / with the sentence context: ")
        append(listOf("en", "hi-latn").joinToString("; ") { l ->
            "$l ${f("swipe.$l.neural.decode_nocontext_cpu_ms_p50", 2)} / ${f("swipe.$l.neural.decode_nocontext_cpu_ms_p95", 2)} ms, " +
                "${f("swipe.$l.neural.decode_context_cpu_ms_p50", 2)} / ${f("swipe.$l.neural.decode_context_cpu_ms_p95", 2)} ms, " +
                "building the context once per stroke ${f("swipe.$l.context_build_cpu_ms_p50", 3)} / ${f("swipe.$l.context_build_cpu_ms_p95", 3)} ms"
        })
        append(".\n")
        append("\nShowing the word above the finger, time from the lift to the swiped word (the stroke's own decode, plus the wait for a preview still being decoded), p50 / p95 with the preview off and on: ")
        append(listOf("en", "hi-latn").joinToString("; ") { l ->
            "$l ${f("swipe.$l.neural.lift_preview_off_ms_p50", 2)} / ${f("swipe.$l.neural.lift_preview_off_ms_p95", 2)} ms off, " +
                "${f("swipe.$l.neural.lift_preview_on_ms_p50", 2)} / ${f("swipe.$l.neural.lift_preview_on_ms_p95", 2)} ms on " +
                "(${f("swipe.$l.neural.lift_preview_wait_share", 1)} % of strokes wait, at most ${f("swipe.$l.neural.lift_preview_wait_ms_max", 2)} ms)"
        })
        append(".\n")
        append("\nAll ${f("cost.load.all.count", 0)} shipped dictionaries: parse median ${f("cost.load.all.parse_ms_median")} ms (max ${f("cost.load.all.parse_ms_max")}), ")
        append("ready (parse, engine, table of best words per letter) median ${f("cost.load.all.ready_ms_median")} ms (max ${f("cost.load.all.ready_ms_max")}).\n")
    }
}
