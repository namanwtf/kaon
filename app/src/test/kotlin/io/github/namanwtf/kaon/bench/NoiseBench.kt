package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.HurriedCorrection
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.StrongCorrection
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.Random
import kotlin.test.Test

/**
 * Auto-correct under heavy typing noise, off against on, per language and noise level, with the false corrections counted as
 * carefully as the fixes. KAON_NOISE_FEATURE names the setting: `hurried` (the default; "More slips caught when typing in
 * a hurry", docs/AUTOCORRECT.md "Hurried typing": off is exactly 0.1.39) or `strong` ("Catch slips when typing quickly",
 * the section of that name: off is exactly 0.1.33, both settings off). Measurement only; skipped unless
 * KAON_NOISE_BENCH names an output directory:
 *
 *     KAON_NOISE_BENCH=out KAON_NOISE_SET=tune ./gradlew :app:testDebugUnitTest --tests 'io.github.namanwtf.kaon.bench.NoiseBench'
 *
 * KAON_NOISE_SET: `tune` (the tuning split, used to choose every parameter), `heldout` (the bench's held-out text, measured
 * only) or `cross` (KAON_NOISE_LANGS then names held-out texts of any language, typed on its first layout, or "en<es": Spanish
 * text typed with the English layout and dictionary, whose words are all right and none English; "en<hinglish" and
 * "en<htop": Hinglish chat and Hinglish-TOP text typed with English only; "en+hi-latn<hinglish": with Hinglish enabled too). KAON_NOISE_LANGS (en,de,fr,es,it,pt), KAON_NOISE_MODES (off,on), KAON_NOISE_LEVELS (clean,n1,n2,n3,x),
 * KAON_NOISE_LIMIT (sentences per corpus, 0 = all), KAON_NOISE_EXAMPLES (words printed per kind of miss), KAON_NOISE_GRID (a
 * file of `name key=value ...` lines: each is an "on" mode with those [PredictionConfig] values, see [configFrom]).
 *
 * The levels are the bench's taps ([TouchModel]: n1, n2, n3, where a slip puts a neighbouring letter in) and `x`: n2 plus the
 * slips a tap model alone does not make, each per letter or per space (rates below): a letter left out, an extra tap on the
 * same key (a doubled letter or a neighbour), two letters swapped, a space not registered ("ofthe"), a space tapped high that
 * types the letter above the space bar ("ofvthe"), and a letter of the bottom row tapped low that types a space ("o n").
 * Where the words no longer line up one for one (a space gained or lost), the word error rate is the word-level edit distance.
 */
class NoiseBench {
    private fun env(k: String, d: String) = System.getenv(k)?.takeIf { it.isNotBlank() } ?: d

    @Test fun run() {
        val outDir = System.getenv("KAON_NOISE_BENCH")
        assumeTrue("set KAON_NOISE_BENCH to an output directory", outDir != null)
        val out = File(outDir!!).also { it.mkdirs() }
        val set = env("KAON_NOISE_SET", "tune")
        val langs = env("KAON_NOISE_LANGS", "en,de,fr,es,it,pt").split(',')
        val levels = env("KAON_NOISE_LEVELS", "clean,n1,n2,n3,x").split(',')
        val limit = env("KAON_NOISE_LIMIT", "0").toInt()
        val examples = env("KAON_NOISE_EXAMPLES", "0").toInt()
        val feature = env("KAON_NOISE_FEATURE", "hurried")
        val grid = System.getenv("KAON_NOISE_GRID")?.let(::File)?.takeIf { it.isFile }
        val modes: List<Pair<String, PredictionConfig?>> = if (grid != null) {
            listOf("off" to null) + grid.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
                val parts = line.split(Regex("\\s+"))
                parts[0] to configFrom(parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=').toFloat() })
            }
        } else env("KAON_NOISE_MODES", "off,on").split(',').map { it to (if (it == "off") null else PredictionConfig()) }

        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val corpora = corpora(set, langs).map { if (limit > 0) it.copy(sentences = it.sentences.take(limit)) else it }
        val tsv = StringBuilder()
        val report = StringBuilder()
        val sums = LinkedHashMap<String, DoubleArray>() // mode -> wer sum, fc sum
        for ((name, config) in modes) {
            val on = config != null
            val typist = if (feature == "strong") Typist(dictionaries, PredictionTestSupport.tempDir(), strong = on, hurried = false, config = config ?: PredictionConfig())
            else Typist(dictionaries, PredictionTestSupport.tempDir(), strong = true, hurried = on, config = config ?: PredictionConfig())
            for (c in corpora) {
                for ((li, level) in levels.withIndex()) {
                    val seed = (if (set == "tune") 777L else 20261208L) + 31L * li + c.id.hashCode()
                    val timed = level == "n2"
                    if (timed) {
                        typist.suggestNanos.clear()
                        wordNanos.clear()
                        typist.timing = true
                    }
                    val r = measure(typist, dictionaries, c, level, seed, examples, "$name ${c.id} $level")
                    typist.timing = false
                    val line = "%-10s %-8s %-5s wer %.2f -> %.2f fixed %.1f fc %.2f (%d/%d) realword %.2f nonword-left %.2f miscorr %.2f oov-fc %.1f (%d/%d) caps-fc %.1f short-wrong-left %.2f words %d"
                        .format(name, c.id, level, r.werBefore, r.werAfter, r.fixedShare, r.fc, r.broken, r.typedRight,
                            r.pct(r.realWordLeft), r.pct(r.nonWordLeft), r.pct(r.miscorrected), r.pctOf(r.oovBroken, r.oovRight), r.oovBroken, r.oovRight,
                            r.pctOf(r.capsBroken, r.capsRight), r.pct(r.shortLeft), r.words)
                    println("NOISE $line")
                    report.append(line).append('\n')
                    tsv.append(listOf(name, c.id, level, r.words, r.werBefore, r.werAfter, r.fixedShare, r.fc, r.broken, r.typedRight,
                        r.pct(r.realWordLeft), r.pct(r.nonWordLeft), r.pct(r.miscorrected), r.oovBroken, r.oovRight, r.capsBroken, r.capsRight).joinToString("\t")).append('\n')
                    if (timed && typist.suggestNanos.size > 600) {
                        val ns = typist.suggestNanos.drop(500).sorted()
                        val t = "%-10s %-8s per-key suggest CPU p50 %.0f us p95 %.0f us (%d calls)".format(name, c.id, ns[ns.size / 2] / 1e3, ns[(ns.size * 95) / 100] / 1e3, ns.size)
                        println("NOISE $t")
                        report.append(t).append('\n')
                        // every question asked while one word was typed and put in (its letters, its space and the bar after it)
                        val w = wordNanos.drop(100).sorted()
                        if (w.size > 100) {
                            val tw = "%-10s %-8s per-word suggest CPU p50 %.0f us p95 %.0f us (%d words)".format(name, c.id, w[w.size / 2] / 1e3, w[(w.size * 95) / 100] / 1e3, w.size)
                            println("NOISE $tw")
                            report.append(tw).append('\n')
                        }
                    }
                    val s = sums.getOrPut(name) { DoubleArray(2) }
                    if (level != "clean") s[0] += r.werAfter
                    s[1] += r.fc
                }
            }
            val s = sums[name]!!
            val t = "%-10s SUM wer %.2f fc %.2f".format(name, s[0], s[1])
            println("NOISE $t")
            report.append(t).append('\n')
        }
        File(out, "noise-$set.tsv").writeText(tsv.toString())
        File(out, "noise-$set.txt").writeText(report.toString())
    }

    /** A grid line's values on top of the shipped tuning. */
    private fun configFrom(p: Map<String, Float>): PredictionConfig {
        val b = StrongCorrection()
        val h = HurriedCorrection()
        return PredictionConfig(hurried = h.copy(
            minScore = p["h.score"] ?: h.minScore,
            minZipf = p["h.zipf"] ?: h.minZipf,
            margin = p["h.margin"] ?: h.margin,
            tapMax = p["h.tapmax"] ?: h.tapMax,
            nouns = p["h.nouns"]?.let { it > 0f } ?: h.nouns,
            nounMinScore = p["h.nounscore"] ?: h.nounMinScore,
            nounTapMax = p["h.nountap"] ?: h.nounTapMax,
            minLength = p["h.len"]?.toInt() ?: h.minLength,
            oneSlipUnder = p["h.one"]?.toInt() ?: h.oneSlipUnder,
            capitalisedAtStart = p["h.start"]?.let { it > 0f } ?: h.capitalisedAtStart,
            nounPairUnder = p["h.nounpair"] ?: h.nounPairUnder,
            realWords = p["h.real"]?.let { it > 0f } ?: h.realWords,
            realMinLength = p["h.reallen"]?.toInt() ?: h.realMinLength,
            realTapMax = p["h.realtap"] ?: h.realTapMax,
            realMinZipf = p["h.realzipf"] ?: h.realMinZipf,
            realGap = p["h.realgap"] ?: h.realGap,
            realNeedsPair = p["h.realpair"]?.let { it > 0f } ?: h.realNeedsPair,
        ), strong = b.copy(
            slipMinZipf = p["minzipf"] ?: b.slipMinZipf,
            margin = p["margin"] ?: b.margin,
            budgetScale = p["budget"] ?: b.budgetScale,
            tapMax = p["tapmax"] ?: b.tapMax,
            shortSure = p["shortsure"] ?: b.shortSure,
            realMaxZipf = p["realmax"] ?: b.realMaxZipf,
            realGap = p["realgap"] ?: b.realGap,
            spaceMinZipf = p["spacezipf"] ?: b.spaceMinZipf,
            spaceCommonZipf = p["spacecommon"] ?: b.spaceCommonZipf,
            spaceMargin = p["spacemargin"] ?: b.spaceMargin,
            spaceLow = p["spacelow"] ?: b.spaceLow,
            needsPair = p["pair"]?.let { it > 0f } ?: b.needsPair,
            spaceNeedsPrevious = p["spaceprev"]?.let { it > 0f } ?: b.spaceNeedsPrevious,
        ))
    }

    private fun corpora(set: String, langs: List<String>): List<BenchCorpus> {
        val layouts = mapOf("en" to "en_qwerty", "de" to "de_qwertz", "fr" to "fr_azerty", "es" to "es_qwerty", "it" to "it_qwerty", "pt" to "pt_qwerty", "hi-latn" to "hi_latn_qwerty")
        val locales = mapOf("en" to "en-US", "de" to "de-DE", "fr" to "fr-FR", "es" to "es-ES", "it" to "it-IT", "pt" to "pt-PT")
        val out = ArrayList<BenchCorpus>()
        if (set == "cross") {
            // other languages' held-out text on their own layouts ("ca"), and one language's text typed with another's layout and
            // dictionary ("en<es": Spanish words are no English words), to count what changes words that are right
            fun layoutOf(l: String) = layouts[l] ?: File("src/main/assets/layouts").list()!!.filter { it.startsWith("${l}_") && it.endsWith(".layout") }
                .minOrNull()?.removeSuffix(".layout")
            // "hinglish" and "htop" are Hinglish texts (the mixed chat's held-out messages, the Hinglish-TOP sample); "en+hi-latn"
            // types on the first layout with the second language also enabled
            val texts = mapOf("hinglish" to "bench/mixed_hinglish_eval.txt", "htop" to "bench/htop_hi-latn.txt")
            for (id in langs) {
                val on = id.substringBefore('<').split('+')
                val text = id.substringAfter('<')
                val enabled = on.map { layoutOf(it) ?: "" }
                if ("" in enabled) continue
                out += BenchCorpus(id, enabled[0], locales[on[0]] ?: on[0], "$text text on $enabled", BenchText.lines(texts[text] ?: "bench/cv_$text.txt"), enabled)
            }
            return out
        }
        for (l in langs) {
            val layout = layouts[l] ?: continue
            if (set == "tune") {
                out += BenchCorpus("$l.tune", layout, locales[l]!!, "$l tuning split", BenchText.lines("bench/tune_cv_$l.txt"))
            } else {
                if (l == "en") out += BenchText.corpora().first { it.id == "en.kaon" }
                out += BenchCorpus("$l.cv", layout, locales[l]!!, "$l held-out", BenchText.lines("bench/cv_$l.txt"))
            }
        }
        return out
    }

    class Result {
        var words = 0
        var typedWrongWords = 0
        var committedWrongWords = 0
        var fixed = 0
        var broken = 0
        var typedRight = 0
        var realWordLeft = 0
        var nonWordLeft = 0
        var miscorrected = 0
        var shortLeft = 0
        var oovRight = 0
        var oovBroken = 0
        var capsRight = 0
        var capsBroken = 0
        var aligned = 0
        val werBefore get() = 100.0 * typedWrongWords / words.coerceAtLeast(1)
        val werAfter get() = 100.0 * committedWrongWords / words.coerceAtLeast(1)
        val fixedShare get() = 100.0 * fixed / typedWrongWords.coerceAtLeast(1)
        val fc get() = 100.0 * broken / typedRight.coerceAtLeast(1)
        fun pct(n: Int) = 100.0 * n / words.coerceAtLeast(1)
        fun pctOf(n: Int, of: Int) = 100.0 * n / of.coerceAtLeast(1)
    }

    private val shown = HashMap<String, Int>()

    /** CPU time of all the questions of each word while the typist times them (the n2 pass), in nanoseconds. */
    private val wordNanos = ArrayList<Long>()

    private fun measure(typist: Typist, dictionaries: KdicDictionaries, c: BenchCorpus, level: String, seed: Long, examples: Int, tag: String): Result {
        val r = Result()
        val board = typist.board(c.layoutId)
        val dict: KdicDictionary = dictionaries.get(c.layoutId) ?: error("no dictionary for ${c.layoutId}")
        val rnd = Random(seed)
        fun show(kind: String, line: String) {
            if (examples <= 0) return
            val k = "$tag $kind"
            val n = shown.getOrDefault(k, 0)
            if (n < examples) {
                println("NOISE-EX $k: $line")
                shown[k] = n + 1
            }
        }
        for (s in c.sentences) {
            val f = typist.Field(c)
            val bars = ArrayList<String>()
            var mark = typist.suggestNanos.size
            val typed = NoiseTyping.type(f, board, s, level, rnd) {
                if (typist.timing) {
                    var sum = 0L
                    for (i in mark until typist.suggestNanos.size) sum += typist.suggestNanos[i]
                    wordNanos += sum
                    mark = typist.suggestNanos.size
                }
                if (examples > 0) bars += f.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text + ":" + it.kind.name.take(3) }
            }
            val want = BenchText.words(s).map { it.text }
            val got = BenchText.words(typed.toString()).map { it.text }
            val outW = BenchText.words(f.text).map { it.text }
            r.words += want.size
            if (got.size != want.size || outW.size != want.size) {
                r.typedWrongWords += wordDistance(want, got)
                r.committedWrongWords += wordDistance(want, outW)
                show("unaligned", "[$s] typed [$typed] -> [${f.text}]")
                // a word typed right that the output no longer has (a missed space put back inside it, "muchas" -> "much as")
                // is a right word changed too: matched by the longest common subsequence of the words, typed and put in
                val typedOk = matched(want, got)
                val outOk = matched(want, outW)
                for (j in want.indices) if (typedOk[j]) {
                    r.typedRight++
                    val oov = !dict.contains(want[j].lowercase(dict.locale))
                    if (oov) r.oovRight++
                    if (!outOk[j]) {
                        r.broken++
                        if (oov) r.oovBroken++
                        show("broken", "${want[j]} -> (unaligned)  in [$s] -> [${f.text}]")
                    }
                }
                continue
            }
            r.aligned++
            for (j in want.indices) {
                val okTyped = BenchText.same(got[j], want[j])
                val okOut = BenchText.same(out(outW, j), want[j])
                val typedValid = dict.contains(got[j].lowercase(dict.locale))
                if (okTyped) {
                    r.typedRight++
                    val oov = !dict.contains(want[j].lowercase(dict.locale))
                    val caps = j > 0 && want[j][0].isUpperCase()
                    if (oov) r.oovRight++
                    if (caps) r.capsRight++
                    if (!okOut) {
                        r.broken++
                        if (oov) r.oovBroken++
                        if (caps) r.capsBroken++
                        show("broken", "${want[j]} -> ${outW[j]}  in [$s]  bar ${bars.getOrNull(j)}")
                    }
                } else {
                    r.typedWrongWords++
                    if (okOut) r.fixed++ else {
                        r.committedWrongWords++
                        if (want[j].length <= 3) r.shortLeft++
                        when {
                            !BenchText.same(outW[j], got[j]) -> { r.miscorrected++; show("miscorrected", "${want[j]} typed ${got[j]} -> ${outW[j]}  bar ${bars.getOrNull(j)}") }
                            typedValid -> { r.realWordLeft++; show("realword", "${want[j]} (%.2f) typed ${got[j]} (%.2f) bar ${bars.getOrNull(j)}".format(dict.frequency(want[j].lowercase(dict.locale)) / 32f, dict.frequency(got[j].lowercase(dict.locale)) / 32f)) }
                            else -> { r.nonWordLeft++; show("nonword", "${want[j]} typed ${got[j]}  prev ${want.getOrNull(j - 1)}  bar ${bars.getOrNull(j)}") }
                        }
                    }
                    continue
                }
                if (!okOut) r.committedWrongWords++
            }
        }
        return r
    }

    private fun out(words: List<String>, j: Int) = words[j]

    /** Which words of [a] a longest common subsequence with [b] keeps (case aside). */
    private fun matched(a: List<String>, b: List<String>): BooleanArray {
        val l = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            l[i][j] = if (BenchText.same(a[i], b[j])) l[i + 1][j + 1] + 1 else maxOf(l[i + 1][j], l[i][j + 1])
        }
        val out = BooleanArray(a.size)
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            when {
                BenchText.same(a[i], b[j]) -> { out[i] = true; i++; j++ }
                l[i + 1][j] >= l[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }

    /** Word-level edit distance, case aside. */
    private fun wordDistance(a: List<String>, b: List<String>): Int {
        var prev = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val cur = IntArray(b.size + 1)
            cur[0] = i
            for (j in 1..b.size) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (BenchText.same(a[i - 1], b[j - 1])) 0 else 1)
            }
            prev = cur
        }
        return prev[b.size]
    }
}
