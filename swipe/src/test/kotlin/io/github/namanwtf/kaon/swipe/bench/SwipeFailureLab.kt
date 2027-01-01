/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.ApostropheTwins
import io.github.namanwtf.kaon.prediction.ContextPairs
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.Emissions
import io.github.namanwtf.kaon.swipe.HumanSwipes
import io.github.namanwtf.kaon.swipe.KeyScale
import io.github.namanwtf.kaon.swipe.LongWords
import io.github.namanwtf.kaon.swipe.OnnxEmissionModel
import io.github.namanwtf.kaon.swipe.ShapeRescoring
import io.github.namanwtf.kaon.swipe.SwipeBeamDecoder
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeFeaturizer
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipePrior
import io.github.namanwtf.kaon.swipe.SwipeScoringParams
import io.github.namanwtf.kaon.swipe.SwipeShapeRescorer
import io.github.namanwtf.kaon.swipe.SwipeTestData
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.WordFolding
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.util.zip.GZIPInputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Where swipe still loses, by category, and what a change to the decoding does there. Run by hand only:
 *
 *     KAON_SWIPE_FAIL=report KAON_SWIPE_FUTO_VAL=... KAON_SWIPE_FUTO_TEST=... ./gradlew :swipe:test --tests '*SwipeFailureLab*' -i
 *
 * Sets (KAON_SWIPE_FAIL_SETS picks some, comma separated): the synthetic strokes of the Kaon Bench ([SyntheticSwipes],
 * `syn-std` sd 0.18 key and `syn-sloppy` sd 0.30 key with overshoot, the 10 000 most frequent English words each once), the
 * same words with the more human-like strokes of [HumanSwipes] (`human`), the held-out English sentences swiped word by word
 * with the sentence context (`sent-std`, `sent-human`), the words of the pairs sentences (`pairs`), Hinglish (`hi-human`:
 * 2 000 words; `mixed-hi`: the mixed Hinglish-English evaluation messages on the Hinglish layout; `mixed-es`: English-Spanish
 * on the English layout) and the FUTO swipe-1 strokes drawn by people (`futo-val`, `futo-test`: files written by
 * tools/bench/fetch_real_swipes.py; validation is where changes are chosen, test is only reported).
 *
 * Every stroke is decoded once by the encoder; the variants ([variants]) then rerun the beam, the shape check, the context
 * and the pairs on the same emissions. "v0.1.33" is the keyboard as released (checked against [SwipeEngine.decode]). Each
 * category's top-1 / top-3 is printed for every variant, with the swipes it fixes and breaks against v0.1.33.
 *
 * Modes (KAON_SWIPE_FAIL): `report` (the tables), `calib` (start, end and speed measurements of people's strokes and of the
 * synthetic models), `misses` (the misses of v0.1.33 by kind, with examples). Output: stdout and KAON_SWIPE_FAIL_OUT.
 */
class SwipeFailureLab {
    private val dictDir = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).first { it.isDirectory }
    private val corpusDir = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    private val qwerty: SwipeLayout by lazy {
        val g = SwipeTestData.goldenLayout
        SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
    }

    private val report = StringBuilder()
    private fun say(s: String = "") { println(s); report.appendLine(s) }

    private val cpu = ManagementFactory.getThreadMXBean()
    private fun now() = if (cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else System.nanoTime()

    // ------------------------------------------------------------------ data

    class Lang(val id: String, val dict: KdicDictionary, val lex: SwipeLexicon, val layout: SwipeLayout, val rank: Map<String, Int>, val words: List<Pair<String, Int>> = emptyList()) {
        /** The lexicon with "Elided words in one swipe" ([io.github.namanwtf.kaon.swipe.SwipeElisions]): [lex] in a language without elision. */
        val elided: SwipeLexicon by lazy { elidedFrom(-1) }

        private val floors = java.util.concurrent.ConcurrentHashMap<Int, SwipeLexicon>()

        /** [elided] with the glued forms of words of frequency [minBase] or more only (-1: as the keyboard makes them). */
        fun elidedFrom(minBase: Int): SwipeLexicon = floors.getOrPut(minBase) {
            if (!io.github.namanwtf.kaon.swipe.SwipeElisions.applies(id)) lex
            else SwipeLexiconBuilder.build(
                layout.letters,
                if (minBase < 0) io.github.namanwtf.kaon.swipe.SwipeElisions.words(id, words) else io.github.namanwtf.kaon.swipe.SwipeElisions.words(id, words, minBase),
            ).also {
                println("LAB-ELIDED $id from $minBase: ${lex.wordCount} -> ${it.wordCount} words, ${lex.approxMemoryBytes() / 1024} -> ${it.approxMemoryBytes() / 1024} KiB")
            }
        }
    }

    private fun lang(id: String, layout: SwipeLayout): Lang {
        val dict = KdicDictionary.read(File(dictDir, "$id.kdic").readBytes())
        val list = ArrayList<Pair<String, Int>>(dict.wordCount)
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) list += display to f }
        list.sortByDescending { it.second }
        val rank = HashMap<String, Int>()
        list.forEachIndexed { i, (w, _) -> rank.putIfAbsent(SwipeContextPrior.key(w), i) }
        return Lang(id, dict, SwipeLexiconBuilder.build(layout.letters, list), layout, rank, list)
    }

    /** One stroke to decode: the word meant, the word before (context) and the word right before (rules), the stroke in px. */
    class Case(
        val set: String, val word: String, val previous: String?, val hasContext: Boolean, val adjacent: String?,
        val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val fast: Boolean = false, val loop: Boolean = false,
        /** The words before in the sentence, oldest first, at most two (empty at its start), as a next-word model reads them. */
        val before: List<String> = emptyList(),
        /** The swipe's place in its writer's history: [session] names the writer (null: unknown), in order of writing. */
        val session: String? = null,
    )

    private fun top(lang: Lang, n: Int): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        lang.lex.forEachWord { _, _ -> }
        val list = ArrayList<Pair<String, Int>>()
        lang.dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) list += display to f }
        list.sortByDescending { it.second }
        for ((w, _) in list) {
            if (out.size >= n) break
            val path = WordFolding.fold(w, lang.lex::columnOf) ?: continue
            if (path.toSet().size < 2 || !seen.add(w)) continue
            out += w
        }
        return out
    }

    private fun syntheticWords(set: String, lang: Lang, words: List<String>, seed: Long, gen: String): List<Case> {
        val old = when (gen) {
            "std" -> SyntheticSwipes(lang.layout, seed, 0.18)
            "sloppy" -> SyntheticSwipes(lang.layout, seed, 0.30, 0.35)
            else -> null
        }
        val human = if (gen == "human") HumanSwipes(lang.layout, seed) else null
        val out = ArrayList<Case>()
        for (w in words) {
            val path = WordFolding.fold(w, lang.lex::columnOf) ?: continue
            if (path.toSet().size < 2) continue
            if (old != null) {
                val t = old.generate(path) ?: continue
                out += Case(set, w, null, false, null, t.xs, t.ys, t.ts)
            } else {
                val t = human!!.generate(path) ?: continue
                out += Case(set, w, null, false, null, t.xs, t.ys, t.ts, t.fast, t.loop)
            }
        }
        return out
    }

    /**
     * Strokes through the key centres ([io.github.namanwtf.kaon.swipe.RankingEval.idealStroke], as the emulator test draws them)
     * of [words], at the sample steps [steps] (all of them, or one in turn when [cycle]).
     */
    private fun perfectWords(set: String, lang: Lang, words: List<String>, steps: List<Double>, cycle: Boolean): List<Case> {
        val out = ArrayList<Case>()
        for ((i, w) in words.withIndex()) {
            val path = WordFolding.fold(w, lang.lex::columnOf) ?: continue
            if (path.toSet().size < 2 || path.any { lang.layout.indexOf(it) < 0 }) continue
            for (st in if (cycle) listOf(steps[i % steps.size]) else steps) {
                val t = io.github.namanwtf.kaon.swipe.RankingEval.idealStroke(path, lang.layout, st)
                out += Case(set, w, null, false, null, t.xs, t.ys, t.ts)
            }
        }
        return out
    }

    private val token = Regex("[\\p{L}][\\p{L}'’]*[\\p{L}]|[\\p{L}]")

    /** Every word of [lines] that is a swipe on [lang], with the word before it, in order (as [PairsSwipeBench] reads them). */
    private fun sentenceCases(set: String, lang: Lang, lines: List<String>, seed: Long, gen: String, onlyPairs: Boolean = false, draws: Int = 1): List<Case> {
        val old = if (gen == "std") SyntheticSwipes(lang.layout, seed, 0.18) else if (gen == "sloppy") SyntheticSwipes(lang.layout, seed, 0.30, 0.35) else null
        val human = if (gen == "human") HumanSwipes(lang.layout, seed) else null
        val out = ArrayList<Case>()
        for (line in lines) {
            var prev: String? = null
            var prev2: String? = null
            var last = -1
            for (m in token.findAll(line)) {
                val between = if (last < 0) "" else line.substring(last, m.range.first)
                if (between.any { it in ".!?" }) { prev = null; prev2 = null }
                val adjacent = if (last >= 0 && between.isNotEmpty() && between.all { it == ' ' }) prev else null
                val w = m.value
                val previous = prev
                val before = listOfNotNull(prev2, prev)
                prev2 = prev
                prev = w
                last = m.range.last + 1
                if (onlyPairs && ContextPairs.pairOf(w) == null && SwipeContextPrior.key(w) !in setOf("its", "it's")) continue
                val path = WordFolding.fold(w, lang.lex::columnOf) ?: continue
                if (path.toSet().size < 2) continue
                repeat(draws) {
                    if (old != null) {
                        val t = old.generate(path) ?: return@repeat
                        out += Case(set, w, previous, true, adjacent, t.xs, t.ys, t.ts, before = before, session = set)
                    } else {
                        val t = human!!.generate(path) ?: return@repeat
                        out += Case(set, w, previous, true, adjacent, t.xs, t.ys, t.ts, t.fast, t.loop, before, set)
                    }
                }
            }
        }
        return out
    }

    private fun lines(name: String): List<String> = SentenceSwipes.lines(File(corpusDir, name))

    private fun pairsLines(): List<String> =
        File(corpusDir, "bench/context_pairs_en.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("[") }

    /**
     * True when the next-word models ("Better suggestions") never counted [sentence]: it, or one of its sentences, falls in the
     * held-out or tuning bucket of tools/dicts/fetch_ngrams.py (SHA-256 of the loose form, mod 20, bucket 0 or 1). Nearly every
     * FUTO sentence is a Common Voice sentence too (Wikipedia text), so only these measure the models fairly.
     */
    fun heldOutOfModels(sentence: String): Boolean {
        val n = java.text.Normalizer.normalize(sentence, java.text.Normalizer.Form.NFC).replace('’', '\'').trim().split(Regex("\\s+")).joinToString(" ")
        fun bucket(t: String): Int {
            val loose = Regex("[^\\p{L}\\p{M}\\p{N}\\s]").replace(java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFC).lowercase(java.util.Locale.ROOT), " ")
                .trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            val d = java.security.MessageDigest.getInstance("SHA-256").digest(loose.toByteArray(Charsets.UTF_8))
            val v = ((d[0].toLong() and 0xFF) shl 24) or ((d[1].toLong() and 0xFF) shl 16) or ((d[2].toLong() and 0xFF) shl 8) or (d[3].toLong() and 0xFF)
            return (v % 20).toInt()
        }
        if (bucket(n) <= 1) return true
        val parts = n.split(Regex("(?<=[.!?…。।؟])\\s+"))
        return parts.size > 1 && parts.any { it.isNotBlank() && bucket(it) <= 1 }
    }

    private fun futo(set: String, path: String?, max: Int, heldOut: Boolean = false): List<Case> {
        if (path.isNullOrBlank()) return emptyList()
        val file = File(path)
        if (!file.isFile) return emptyList()
        val out = ArrayList<Case>()
        val ok = Regex("[a-zA-Z][a-zA-Z'’]*")
        GZIPInputStream(file.inputStream()).bufferedReader().useLines { lines ->
            for (line in lines) {
                if (out.size >= max) break
                if (line.isBlank()) continue
                val o = Json.parseToJsonElement(line).jsonObject.let { (it["row"] as? JsonObject) ?: it }
                if (o["potentially_invalid_sentence"]?.jsonPrimitive?.booleanOrNull == true) continue
                val word = o["word"]?.jsonPrimitive?.content?.trim() ?: continue
                if (!ok.matches(word)) continue
                val pts = o["data"]?.jsonArray ?: continue
                if (pts.size < 3) continue
                val xs = FloatArray(pts.size); val ys = FloatArray(pts.size); val ts = LongArray(pts.size)
                var bad = false
                for ((i, p) in pts.withIndex()) {
                    val q = p.jsonObject
                    val x = q["x"]?.jsonPrimitive?.doubleOrNull; val y = q["y"]?.jsonPrimitive?.doubleOrNull; val t = q["t"]?.jsonPrimitive?.doubleOrNull
                    if (x == null || y == null || t == null) { bad = true; break }
                    xs[i] = (x * 1080).toFloat(); ys[i] = (y * 480).toFloat(); ts[i] = t.toLong()
                }
                if (bad) continue
                val sentence = (o["sentence"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
                if (heldOut && (sentence == null || !heldOutOfModels(sentence))) continue
                val idx = (o["word_idx"] as? JsonPrimitive)?.intOrNull
                val known = sentence != null && idx != null
                var prev: String? = null
                var adjacent: String? = null
                var before = emptyList<String>()
                if (known && idx!! > 0) {
                    val tok = sentence!!.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    val p = tok.getOrNull(idx - 1)
                    if (p != null && p.last() !in ".!?") prev = p.trim { !it.isLetter() && it != '\'' && it != '’' }.ifEmpty { null }
                    if (p != null && p.all { it.isLetter() || it == '\'' || it == '’' || it == '-' }) adjacent = p
                    val p2 = tok.getOrNull(idx - 2)
                    val prev2 = if (prev != null && p2 != null && p2.last() !in ".!?") p2.trim { !it.isLetter() && it != '\'' && it != '’' }.ifEmpty { null } else null
                    before = listOfNotNull(prev2, prev)
                }
                val session = (o["session"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                out += Case(set, word, prev, known, adjacent, xs, ys, ts, before = before, session = session)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ categories

    private val edgeKeys = setOf('q', 'a', 'z', 'p', 'l', 'm')

    /** The categories of a case (beyond its set); [prep] is what the decode measured of the stroke. */
    private fun categories(c: Case, lang: Lang, prep: Prep, scale: Pair<Double, Double>): List<String> {
        val out = ArrayList<String>()
        val w = c.word
        val letters = w.count { it.isLetter() }
        out += when { letters <= 2 -> "len 1-2"; letters == 3 -> "len 3"; letters == 4 -> "len 4"; letters <= 7 -> "len 5-7"; else -> "len 8+" }
        val low = w.lowercase()
        if (low.zipWithNext().any { (a, b) -> a == b && a.isLetter() }) out += "double letter"
        val path = WordFolding.fold(w, lang.lex::columnOf)
        val keys = path?.let { collapse(it) }
        if (keys != null && keys.length != keys.toSet().size) out += "repeated key"
        if (keys != null && keys.isNotEmpty() && (keys.first() in edgeKeys || keys.last() in edgeKeys)) out += "starts/ends at an edge key"
        if ('\'' in w || '’' in w) out += "apostrophe"
        if (w.any { it.isUpperCase() }) out += "capitalised"
        val known = lang.dict.contains(SwipeContextPrior.key(w))
        if (w.any { it.isUpperCase() } && known) out += "capitalised, in dictionary"
        if (keys != null && known && otherWordAlong(keys, lang, scale)) out += "another word along the path (a key more/fewer)"
        if (!lang.dict.contains(SwipeContextPrior.key(w)) && lang.lex.lookup(path ?: w).none { SwipeContextPrior.key(it.first) == SwipeContextPrior.key(w) }) out += "not in dictionary"
        if (keys != null && keys.length >= 2) {
            val (kw, rh) = scale
            val first = lang.layout.indexOf(keys.first()); val last = lang.layout.indexOf(keys.last())
            if (first >= 0 && last >= 0) {
                val ds = hypot((prep.nx[0] - lang.layout.centersX[first]) / kw, (prep.ny[0] - lang.layout.centersY[first]) / rh)
                val de = hypot((prep.nx[prep.m - 1] - lang.layout.centersX[last]) / kw, (prep.ny[prep.m - 1] - lang.layout.centersY[last]) / rh)
                if (ds > 0.5 || de > 0.5) out += "sloppy start/end (>0.5 key)"
            }
            val ms = (c.ts[c.ts.size - 1] - c.ts[0]).toDouble() / keys.length
            if (ms < 120.0) out += "fast (<120 ms per key)"
        }
        if (c.loop) out += "loop on a doubled letter"
        return out
    }

    /** True when deleting an inner key of [keys], or adding a key the straight path passes over, spells another word. */
    private fun otherWordAlong(keys: String, lang: Lang, scale: Pair<Double, Double>): Boolean {
        fun isWord(p: String): Boolean { val node = lang.lex.nodeOf(p); return node > 0 && lang.lex.lookup(p).isNotEmpty() }
        for (i in 1 until keys.length - 1) {
            val p = keys.removeRange(i, i + 1)
            if (collapse(p) == p && isWord(p)) return true
        }
        val (kw, rh) = scale
        val layout = lang.layout
        for (i in 0 until keys.length - 1) {
            val a = layout.indexOf(keys[i]); val b = layout.indexOf(keys[i + 1])
            if (a < 0 || b < 0) continue
            val ax = layout.centersX[a] / kw; val ay = layout.centersY[a] / rh
            val dx = layout.centersX[b] / kw - ax; val dy = layout.centersY[b] / rh - ay
            val len2 = dx * dx + dy * dy
            for (k in 0 until layout.size) {
                if (k == a || k == b) continue
                val px = layout.centersX[k] / kw; val py = layout.centersY[k] / rh
                val f = ((px - ax) * dx + (py - ay) * dy) / len2
                if (f <= 0.1 || f >= 0.9 || hypot(ax + f * dx - px, ay + f * dy - py) >= 0.35) continue
                if (isWord(keys.substring(0, i + 1) + layout.letters[k] + keys.substring(i + 1))) return true
            }
        }
        return false
    }

    private fun collapse(p: String): String { val sb = StringBuilder(); for (ch in p) if (sb.isEmpty() || sb.last() != ch) sb.append(ch); return sb.toString() }

    // ------------------------------------------------------------------ decoding

    /** A stroke as the engine prepares it: the emissions mapped to the lexicon, the normalised points. */
    class Prep(val em: Emissions?, val nx: DoubleArray, val ny: DoubleArray, val m: Int, val encodeMs: Double, val offset: Pair<Double, Double> = 0.0 to 0.0)

    private val model by lazy { OnnxEmissionModel(SwipeTestData.modelBytes) }

    // ------------------------------------------------------------------ a writer's own offset (KAON_SWIPE_FAIL_SHIFT, _ADAPT)

    /** KAON_SWIPE_FAIL_SHIFT=dx,dy: every stroke moved by dx key widths and dy row pitches (a writer who swipes off the keys). */
    private val shift: Pair<Double, Double>? = System.getenv("KAON_SWIPE_FAIL_SHIFT")?.split(',')?.let { it[0].toDouble() to it[1].toDouble() }

    /** KAON_SWIPE_FAIL_ADAPT=n0/decay/cap: learn each writer's offset from the words they keep and take it off their strokes. */
    private val adapt: DoubleArray? = System.getenv("KAON_SWIPE_FAIL_ADAPT")?.split('/')?.map { it.toDouble() }?.toDoubleArray()
    private var adaptSession: String? = null
    private var sumX = 0.0; private var sumY = 0.0; private var sumN = 0.0

    /** The offset learned so far (normalised units), shrunk toward 0 by adapt[0] pseudo-swipes and capped at adapt[2] keys. */
    private fun learnedOffset(lang: Lang): Pair<Double, Double> {
        val a = adapt ?: return 0.0 to 0.0
        val (kw, rh) = KeyScale.estimate(lang.layout.padded.keys, lang.layout.padded.numLetters)
        val ox = (sumX / (sumN + a[0])).coerceIn(-a[2], a[2]); val oy = (sumY / (sumN + a[0])).coerceIn(-a[2], a[2])
        return ox * kw to oy * rh
    }

    /** After a swipe: the mean offset of the stroke from the kept word's keys (32 points by arc length, in key units). */
    private fun learnOffset(c: Case, lang: Lang, p: Prep) {
        val a = adapt ?: return
        if (c.session != adaptSession) { adaptSession = c.session; sumX = 0.0; sumY = 0.0; sumN = 0.0 }
        val path = WordFolding.fold(c.word, lang.lex::columnOf) ?: return
        val cols = collapse(path).map { lang.layout.indexOf(it) }
        if (cols.size < 2 || cols.any { it < 0 } || p.em == null) return
        val (kw, rh) = KeyScale.estimate(lang.layout.padded.keys, lang.layout.padded.numLetters)
        fun resample(xs: DoubleArray, ys: DoubleArray): Pair<DoubleArray, DoubleArray> {
            val n = xs.size; var total = 0.0
            for (i in 1 until n) total += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            val ox = DoubleArray(32); val oy = DoubleArray(32)
            var seg = 0; var start = 0.0
            for (j in 0 until 32) {
                val target = total * j / 31
                while (seg < n - 2 && start + hypot(xs[seg + 1] - xs[seg], ys[seg + 1] - ys[seg]) < target) { start += hypot(xs[seg + 1] - xs[seg], ys[seg + 1] - ys[seg]); seg++ }
                val len = hypot(xs[seg + 1] - xs[seg], ys[seg + 1] - ys[seg])
                val f = if (len > 1e-12) ((target - start) / len).coerceIn(0.0, 1.0) else 0.0
                ox[j] = xs[seg] + f * (xs[seg + 1] - xs[seg]); oy[j] = ys[seg] + f * (ys[seg + 1] - ys[seg])
            }
            return ox to oy
        }
        // the stroke as drawn (before the learned offset was taken off)
        val (o0x, o0y) = p.offset
        val sx = DoubleArray(p.m) { (p.nx[it] + o0x) / kw }; val sy = DoubleArray(p.m) { (p.ny[it] + o0y) / rh }
        val wx = DoubleArray(cols.size) { lang.layout.centersX[cols[it]] / kw }; val wy = DoubleArray(cols.size) { lang.layout.centersY[cols[it]] / rh }
        val (ax, ay) = resample(sx, sy); val (bx, by) = resample(wx, wy)
        var dx = 0.0; var dy = 0.0
        for (j in 0 until 32) { dx += ax[j] - bx[j]; dy += ay[j] - by[j] }
        sumX = sumX * a[1] + dx / 32; sumY = sumY * a[1] + dy / 32; sumN = sumN * a[1] + 1
    }

    private fun prepare(c: Case, lang: Lang): Prep? {
        val layout = lang.layout
        val n = c.xs.size
        val nx = DoubleArray(n); val ny = DoubleArray(n); val nt = DoubleArray(n)
        var last = 0.0
        var length = 0.0
        val (kw0, rh0) = if (shift != null) KeyScale.estimate(layout.padded.keys, layout.padded.numLetters) else (0.0 to 0.0)
        val shX = if (shift != null) shift.first * kw0 else 0.0; val shY = if (shift != null) shift.second * rh0 else 0.0
        if (adapt != null && c.session != adaptSession) { adaptSession = c.session; sumX = 0.0; sumY = 0.0; sumN = 0.0 }
        val (offX, offY) = learnedOffset(lang)
        for (i in 0 until n) {
            if (i > 0) length += hypot((c.xs[i] - c.xs[i - 1]).toDouble(), (c.ys[i] - c.ys[i - 1]).toDouble())
            nx[i] = ((c.xs[i] - layout.originX) / layout.width).toDouble() + shX - offX
            ny[i] = ((c.ys[i] - layout.originY) / layout.height).toDouble() + shY - offY
            val t = (c.ts[i] - c.ts[0]).toDouble()
            last = if (t < last) last else t
            nt[i] = last
        }
        if (n < SwipeEngine.MIN_POINTS || length < SwipeEngine.MIN_LENGTH_KEY_WIDTHS * layout.keyWidth) return Prep(null, nx, ny, n, 0.0, offX to offY)
        val t0 = now()
        val f = SwipeFeaturizer.featurize(nx, ny, nt, n)
        val em = model.emit(f, layout.padded)
        val map = IntArray(lang.lex.alphabet.size) { layout.indexOf(lang.lex.alphabet[it]) }
        return Prep(em.remap(map), nx, ny, n, (now() - t0) / 1e6, offX to offY)
    }

    /**
     * A way of turning the emissions into the bar's words. [decode] gives the engine's candidates (with the prior); [rules]
     * says whether "its or it's" and the pairs apply after it, as on the keyboard.
     */
    abstract class Variant(val name: String) {
        abstract fun decode(lab: SwipeFailureLab, c: Case, lang: Lang, p: Prep, prior: SwipePrior?): List<SwipeCandidate>
        open val rules: Boolean = true
    }

    /** The engine's pipeline as in v0.1.33 with replaceable parts. */
    open class Pipeline(
        name: String,
        val params: SwipeScoringParams = SwipeScoringParams.tunedV4(),
        val shape: ShapeRescoring = ShapeRescoring(),
        val shortShape: ShapeRescoring? = ShapeRescoring().withBetterShortWords(),
        val long: LongWords? = LongWords(),
        val pool: Int = SwipeEngine.PRIOR_POOL,
        val ctx: SwipeContextPrior.Params = SwipeContextPrior.Params.SHARPER,
        val post: ((List<SwipeCandidate>, Case, Lang, Prep) -> List<SwipeCandidate>)? = null,
        /** The prior in place of the keyboard's (the built-in pairs and the user's): given the case and the keyboard's prior. */
        val priorFn: ((SwipeFailureLab, Case, Lang, SwipePrior?) -> SwipePrior?)? = null,
    ) : Variant(name) {
        private val decoder = SwipeBeamDecoder(params)
        private val rescorer = SwipeShapeRescorer(shape)
        private val shortRescorer = shortShape?.let { SwipeShapeRescorer(it) }
        override fun decode(lab: SwipeFailureLab, c: Case, lang: Lang, p: Prep, prior: SwipePrior?): List<SwipeCandidate> {
            val em = p.em ?: return emptyList()
            val r = shortRescorer ?: rescorer
            val k = max(SwipeEngine.DEFAULT_TOP_K, max(r.config.pool, pool))
            var cands = decoder.decode(em, lang.lex, k, long)
            cands = r.rescore(cands, p.nx, p.ny, p.m, lang.layout, lang.lex, k)
            post?.let { cands = it(cands, c, lang, p) }
            return if (prior == null) cands.take(SwipeEngine.DEFAULT_TOP_K.coerceAtLeast(lab.keep)) else SwipeEngine.withPrior(cands, prior, lab.keep)
        }
    }

    /**
     * The pipeline of [Pipeline] with "Sharper word choice" ([io.github.namanwtf.kaon.swipe.SwipeReranker]) after the prior,
     * as [SwipeEngine] runs it; [weights] null is the shipped weights.
     */
    class Reranked(
        name: String, private val weights: DoubleArray? = null,
        /** "Elided words in one swipe": the lexicon with the glued forms, the context read without elision heads. */
        val elision: Boolean = false,
        /** With [elision]: only words of this frequency or more get glued forms. */
        private val minBase: Int = -1,
        priorFn: ((SwipeFailureLab, Case, Lang, SwipePrior?) -> SwipePrior?)? = null,
    ) : Pipeline(name, priorFn = priorFn) {
        private val decoder = SwipeBeamDecoder(params)
        private val rescorer = SwipeShapeRescorer(shortShape!!)
        private val rr = io.github.namanwtf.kaon.swipe.SwipeReranker(weights ?: io.github.namanwtf.kaon.swipe.SwipeReranker.WEIGHTS)
        override fun decode(lab: SwipeFailureLab, c: Case, lang: Lang, p: Prep, prior: SwipePrior?): List<SwipeCandidate> {
            val em = p.em ?: return emptyList()
            val k = SwipeEngine.PRIOR_POOL
            val lex = if (elision) lang.elidedFrom(minBase) else lang.lex
            val dec = decoder.decode(em, lex, k, long)
            val shaped = rescorer.rescore(dec, p.nx, p.ny, p.m, lang.layout, lex, k)
            val ctx = if (prior == null) shaped else SwipeEngine.withPrior(shaped, prior, k)
            val nt = DoubleArray(p.m) { (c.ts[it] - c.ts[0]).toDouble() }
            for (i in 1 until p.m) if (nt[i] < nt[i - 1]) nt[i] = nt[i - 1]
            val s = rr.stroke(p.nx, p.ny, nt, p.m, lang.layout)
            return rr.rerank(ctx, dec.associate { it.surface to it.score }, shaped.associate { it.surface to it.score }, s, lang.layout, lex, lab.keep)
        }
    }

    /** How many candidates a variant keeps (the bar shows 3; the rules look at up to 12). */
    val keep = SwipeEngine.PRIOR_POOL

    private fun variants(): List<Variant> {
        val v4 = SwipeScoringParams.tunedV4()
        fun dur(w: Double, perKey: Double = 177.0) = Pipeline("dur$w", post = { cands, c, lang, _ ->
            val ms = (c.ts[c.ts.size - 1] - c.ts[0]).toDouble().coerceAtLeast(1.0)
            cands.map { cand ->
                val k = WordFolding.fold(cand.surface, lang.lex::columnOf)?.let { collapse(it).length } ?: return@map cand
                cand.copy(score = cand.score - w * kotlin.math.abs(kotlin.math.ln(ms / (k * perKey))))
            }.sortedByDescending { it.score }
        })
        // what was tried on people's strokes (futo-val) and left out: each within noise (swipe/docs/swipe-accuracy.md,
        // "Where swipe still loses (after 0.1.33)")
        val all = listOf<Variant>(
            Pipeline("v0.1.33"),
            Pipeline("cap1.5", ctx = SwipeContextPrior.Params.SHARPER.copy(cap = 1.5)),
            Pipeline("cap1.5-pool20", ctx = SwipeContextPrior.Params.SHARPER.copy(cap = 1.5), pool = 20),
            Pipeline("lambda3.5", params = v4.copy(lambda = 3.5)),
            Pipeline("shape2.5", shape = ShapeRescoring(weight = 2.5), shortShape = ShapeRescoring(weight = 2.5).withBetterShortWords()),
            dur(0.25), dur(0.5), dur(1.0),
            // shipped after 0.1.36: "Read the words before with Better suggestions" ([SwipeModelPrior] over the download)
            Pipeline("two-words", priorFn = { lab, c, lang, base -> lab.twoWords(c, lang, base) }),
        )
        // KAON_SWIPE_FAIL_LM=form/weight/scale/cap/mix/neg/keep,...: priors with the next-word model
        val lmVs = System.getenv("KAON_SWIPE_FAIL_LM")?.split(',')?.filter { it.isNotBlank() }.orEmpty().map { g ->
            val a = g.split('/')
            fun d(i: Int, def: Double) = a.getOrNull(i)?.toDoubleOrNull() ?: def
            val form = d(0, 1.0).toInt()
            Pipeline("lm$g", priorFn = { lab, c, lang, base -> lab.lm(c, lang, base, form, d(1, 1.0), d(2, 30.0), d(3, 1.0), d(4, 0.8), d(5, 0.0), a.getOrNull(6) != "0", a.getOrNull(7) == "u") })
        }
        // KAON_SWIPE_FAIL_BOOST=weight/cap,...: the writer's picked words (UserDictionary.boostFor, Zipf units) as a bonus
        val boostVs = System.getenv("KAON_SWIPE_FAIL_BOOST")?.split(',')?.filter { it.isNotBlank() }.orEmpty().map { g ->
            val a = g.split('/')
            val w = a[0].toDouble(); val cap = a.getOrNull(1)?.toDoubleOrNull() ?: 9.0
            Pipeline("boost$g", priorFn = { lab, _, _, base ->
                val h = lab.history
                if (h == null) base else SwipePrior { surface, freq -> (base?.bonus(surface, freq) ?: 0.0) + kotlin.math.min(cap, w * h.boostFor(surface)) }
            })
        }
        val beamVs = System.getenv("KAON_SWIPE_FAIL_BEAM")?.split(',')?.filter { it.isNotBlank() }.orEmpty().map { b ->
            Pipeline("beam$b", params = v4.copy(beamWidth = b.toInt()))
        }
        // KAON_SWIPE_FAIL_RR=name:w1/w2/...;name2:...: "Sharper word choice" with other weights ("shipped": the code's), each
        // with the built-in prior and with the two words before ("+model")
        val rrVs = System.getenv("KAON_SWIPE_FAIL_RR")?.split(';')?.filter { it.isNotBlank() }.orEmpty().flatMap { g ->
            val name = g.substringBefore(':')
            val w = if (name == "shipped") null else g.substringAfter(':').split('/').map { it.toDouble() }.toDoubleArray()
            listOf(Reranked("rr-$name", w), Reranked("rr-$name+model", w) { lab, c, lang, base -> lab.twoWords(c, lang, base) })
        }
        // KAON_SWIPE_FAIL_ELISION: "Elided words in one swipe" after the shipped word choice, without and with the download
        val elVs = if (System.getenv("KAON_SWIPE_FAIL_ELISION") == null) emptyList() else listOf(
            Reranked("elision", elision = true),
            Reranked("elision+model", priorFn = { lab, c, lang, base -> lab.twoWords(c, lang, base, elision = true) }, elision = true),
        ) + (System.getenv("KAON_SWIPE_FAIL_ELISION_FLOORS")?.split(',')?.map { it.trim().toInt() }.orEmpty()).map {
            Reranked("elision-from-$it", elision = true, minBase = it)
        }
        val only = System.getenv("KAON_SWIPE_FAIL_VARIANTS")?.split(',')
        return all.filter { only == null || it.name == "v0.1.33" || it.name in only } + lmVs + boostVs + beamVs + rrVs + elVs
    }

    private val priors = HashMap<String, SwipeContextPrior?>()

    /** KAON_SWIPE_FAIL_DUMP: every swipe of v0.1.33 (set, word, words before, rank, top 5, categories), tab separated. */
    private val dump: StringBuilder? = System.getenv("KAON_SWIPE_FAIL_DUMP")?.let { StringBuilder() }

    private fun priorOf(c: Case, lang: Lang, params: SwipeContextPrior.Params): SwipePrior? {
        if (!c.hasContext) return null
        val h = history
        if (h != null) {
            // the writer's own pairs count, as on the keyboard (every learned follower of the word before)
            val prev = c.previous?.let { SwipeContextPrior.key(it.trimEnd('.', ',', '!', '?', ';', ':'), lang.dict.locale) }
            return SentenceSwipes.prior(lang.dict, c.previous, params, h.followerWeights(prev.orEmpty()))
        }
        val key = lang.id + "|" + params + "|" + c.previous?.lowercase()
        return if (priors.containsKey(key)) priors[key] else SentenceSwipes.prior(lang.dict, c.previous, params).also { priors[key] = it }
    }

    // ------------------------------------------------------------------ the writer's history (KAON_SWIPE_FAIL_HISTORY)

    /** What the keyboard has learned of the writer so far (one per [Case.session]), or null when history is not simulated. */
    var history: io.github.namanwtf.kaon.prediction.UserDictionary? = null
    private var historySession: String? = null

    private val simulateHistory = System.getenv("KAON_SWIPE_FAIL_HISTORY") != null

    /** KAON_SWIPE_FAIL_PRIORTIME: time the prior of "Read the words before with Better suggestions" on its own. */
    private val priorTime = System.getenv("KAON_SWIPE_FAIL_PRIORTIME") != null

    private fun historyBefore(c: Case, lang: Lang) {
        if (!simulateHistory) return
        if (c.session != historySession || history == null) {
            historySession = c.session
            history = io.github.namanwtf.kaon.prediction.UserDictionary(locale = lang.dict.locale, clock = { 20_000L })
        }
    }

    /** The writer ends up with the word meant (a miss is fixed from the bar or typed again): learned as the keyboard learns it. */
    private fun historyAfter(c: Case, lang: Lang) {
        val h = history ?: return
        val w = c.word
        val known = lang.dict.contains(SwipeContextPrior.key(w, lang.dict.locale))
        h.learnTypedWord(w, known)
        if (System.getenv("KAON_SWIPE_FAIL_HISTORY") == "picks") h.learnPick(w, known)
        val prev = c.previous?.trimEnd('.', ',', '!', '?', ';', ':')
        if (prev != null && c.hasContext) h.learnBigram(prev, w, previousKnown = lang.dict.contains(SwipeContextPrior.key(prev, lang.dict.locale)), nextKnown = known)
    }

    // ------------------------------------------------------------------ next-word models ("Better suggestions" downloads)

    private val models = HashMap<String, io.github.namanwtf.kaon.prediction.KdlmModel?>()

    /** Where the next-word models are: KAON_SWIPE_FAIL_PREDPACKS (a folder of `<lang>.kdlm.gz`, as a newer release's), else tools/dicts/predpacks. */
    private val modelDirs = listOfNotNull(System.getenv("KAON_SWIPE_FAIL_PREDPACKS"), "../tools/dicts/predpacks", "tools/dicts/predpacks")

    /** Any model, for form 3 (which reads none) where the language has no model. */
    private val EMPTY_MODEL by lazy { models.values.firstOrNull { it != null } ?: io.github.namanwtf.kaon.prediction.KdlmModel.read(GZIPInputStream(File(modelDirs.map(::File).first { it.isDirectory }, "pt.kdlm.gz").inputStream()).use { it.readBytes() }) }

    fun modelOf(lang: Lang): io.github.namanwtf.kaon.prediction.KdlmModel? = models.getOrPut(lang.id) {
        val gz = modelDirs.map { File(it, "${lang.id}.kdlm.gz") }.firstOrNull { it.isFile }
        gz?.let { f -> io.github.namanwtf.kaon.prediction.KdlmModel.read(GZIPInputStream(f.inputStream()).use { it.readBytes() }) }
    }

    /**
     * A prior with the next-word model: the probability of a word after the two words before is the model's mixed with the
     * built-in pair's ([mix] of the model), as the bar mixes them. [form] 1: the bonus of [SwipeContextPrior] on it (weight,
     * scale, cap), at least the built-in prior's; 2: the model's log ratio of the word after the context to the word after an
     * unknown word (weight per nat, between -[neg] and cap), at least the built-in prior's when [keep]; 3: the built-in pairs'
     * probability against the dictionary frequency, the same way. (Also tried: 2 against the word's own probability, with an
     * offset of 0.5 to 3 nats: 0.2 to 0.5 points below 2 on sent-human, the same on futo-val-held.)
     */
    class LmPrior(
        private val model: io.github.namanwtf.kaon.prediction.KdlmModel, private val before: List<String>, private val base: SwipePrior?,
        private val form: Int, private val w: Double, private val s: Double, private val cap: Double, private val mix: Double,
        private val neg: Double, private val keep: Boolean, private val locale: java.util.Locale, private val skipUnknown: Boolean = false,
    ) : SwipePrior {
        private val unknown by lazy { before.isNotEmpty() && model.id(SwipeContextPrior.key(before.last().trimEnd('.', ',', '!', '?', ';', ':'), locale)) < 0 }
        private val ctx by lazy { model.context(before.map { SwipeContextPrior.key(it.trimEnd('.', ',', '!', '?', ';', ':'), locale) }) }
        private val any by lazy { model.context(listOf("\u0001"), knownStart = false) }
        override fun bonus(surface: String, freq: Int): Double {
            val k = SwipeContextPrior.key(surface, locale)
            val b0 = base?.bonus(surface, freq) ?: 0.0
            if (skipUnknown && unknown) return b0
            val pb = (base as? SwipeContextPrior)?.probability(surface) ?: 0.0
            val pm = model.probability(ctx, k).toDouble()
            val p = mix * pm + (1 - mix) * pb
            return when (form) {
                1 -> maxOf(b0, if (p > 0) kotlin.math.min(cap, w * kotlin.math.ln(1 + s * p)) else 0.0)
                3 -> {
                    // the built-in pairs alone, against the word's dictionary frequency (Zipf * 32: P = 10^(f/32 - 9))
                    val pu = Math.pow(10.0, freq / 32.0 - 9.0)
                    if (pb <= 0 || freq <= 0) b0 else {
                        val r = (w * kotlin.math.ln(pb / pu)).coerceIn(-neg, cap)
                        if (keep) maxOf(b0, r) else r
                    }
                }
                else -> {
                    val pu = model.probability(any, k).toDouble()
                    if (p <= 0 || pu <= 0) b0 else {
                        val r = (w * kotlin.math.ln(p / pu)).coerceIn(-neg, cap)
                        if (keep) maxOf(b0, r) else r
                    }
                }
            }
        }
    }

    /** As the keyboard's KdlmSwipeModel (app module): the download of [lang] after the words before [c]. */
    class LabModel(private val model: io.github.namanwtf.kaon.prediction.KdlmModel, private val previous: List<String>) : io.github.namanwtf.kaon.swipe.SwipeNextWordModel {
        private val context by lazy { model.context(previous) }
        private val anyWord by lazy { model.context(listOf(""), knownStart = false) }
        override val knowsPrevious: Boolean by lazy { previous.isEmpty() || model.knows(previous.last()) }
        override fun probability(key: String): Double = model.probability(context, key).toDouble()
        override fun probabilityAfterAnyWord(key: String): Double = model.probability(anyWord, key).toDouble()
    }

    /** The prior of "Read the words before with Better suggestions", as the keyboard builds it (SwipeContextSource). */
    fun twoWords(
        c: Case, lang: Lang, base: SwipePrior?, params: io.github.namanwtf.kaon.swipe.SwipeModelPrior.Params = io.github.namanwtf.kaon.swipe.SwipeModelPrior.Params(),
        elision: Boolean = false,
    ): SwipePrior? {
        if (!c.hasContext) return base
        val m = modelOf(lang) ?: return base
        val prev = c.before.takeLast(2).map { SwipeContextPrior.key(it.trim().trimEnd('.', ',', '!', '?', ';', ':'), lang.dict.locale) }
            .map { if (elision) io.github.namanwtf.kaon.swipe.SwipeElisions.content(it, lang.id) else it }
        return io.github.namanwtf.kaon.swipe.SwipeModelPrior(LabModel(m, prev), base as? SwipeContextPrior, params, lang.dict.locale)
    }

    fun lm(c: Case, lang: Lang, base: SwipePrior?, form: Int, w: Double, s: Double, cap: Double, mix: Double = 0.8, neg: Double = 0.0, keep: Boolean = true, skipUnknown: Boolean = false): SwipePrior? {
        if (!c.hasContext) return base
        val m = modelOf(lang) ?: return if (form == 3) LmPrior(EMPTY_MODEL, c.before, base, form, w, s, cap, mix, neg, keep, lang.dict.locale, false) else base
        return LmPrior(m, c.before, base, form, w, s, cap, mix, neg, keep, lang.dict.locale, skipUnknown)
    }

    /** The bar's words after the decode, as the keyboard orders them (the "its" rule and the pairs on English layouts). */
    private fun ranked(v: Variant, c: Case, lang: Lang, p: Prep): List<String> {
        val ctx = (v as? Pipeline)?.ctx ?: SwipeContextPrior.Params.SHARPER
        val elision = (v as? Reranked)?.elision == true && io.github.namanwtf.kaon.swipe.SwipeElisions.applies(lang.id)
        // "Elided words in one swipe": the word before read without its elision head, as the strip reads it
        val cc = if (elision && c.previous != null) {
            Case(c.set, c.word, io.github.namanwtf.kaon.swipe.SwipeElisions.content(c.previous, lang.id), c.hasContext, c.adjacent, c.xs, c.ys, c.ts, c.fast, c.loop, c.before, c.session)
        } else c
        val base = priorOf(cc, lang, ctx)
        val fn = (v as? Pipeline)?.priorFn
        val made = if (fn != null) fn(this, c, lang, base) else base
        val cands = v.decode(this, c, lang, p, if (elision) io.github.namanwtf.kaon.swipe.SwipeElisions.prior(made, lang.id) else made)
        var words = cands.map { it.surface }
        if (v.rules && c.hasContext && lang.id == "en" && words.isNotEmpty()) {
            words = ApostropheTwins.reorder(words, c.adjacent, lang.dict)
            words = ContextPairs.reorder(words, c.adjacent)
        }
        return words
    }

    private fun rank(words: List<String>, word: String) = words.indexOfFirst { SwipeContextPrior.key(it) == SwipeContextPrior.key(word) }

    // ------------------------------------------------------------------ tallies

    class Tally { var n = 0; var t1 = 0; var t3 = 0
        fun add(r: Int) { n++; if (r == 0) t1++; if (r in 0..2) t3++ }
        fun cell() = if (n == 0) "-" else "%.1f / %.1f".format(100.0 * t1 / n, 100.0 * t3 / n)
    }

    class SetResult(val set: String, val variants: List<String>) {
        val cats = LinkedHashMap<String, Array<Tally>>()
        val fixed = IntArray(variants.size)
        val broken = IntArray(variants.size)
        val times = Array(variants.size) { ArrayList<Double>() }
        val encode = ArrayList<Double>()
        val priorTimes = ArrayList<Double>()
        val changes = Array(variants.size) { ArrayList<String>() }
        var pool12 = 0
        var noDecode = 0
        val misses = LinkedHashMap<String, Int>()
        val missExamples = LinkedHashMap<String, MutableList<String>>()
        fun tally(cat: String) = cats.getOrPut(cat) { Array(variants.size) { Tally() } }
    }

    private fun q(list: List<Double>, p: Int): Double = if (list.isEmpty()) 0.0 else list.sorted()[(list.size * p / 100).coerceAtMost(list.size - 1)]

    private fun run(set: String, cases: List<Case>, lang: Lang, vs: List<Variant>): SetResult {
        val res = SetResult(set, vs.map { it.name })
        val scale = KeyScale.estimate(lang.layout.padded.keys, lang.layout.padded.numLetters)
        var checked = 0
        val engine = SwipeEngine.withBundledModel().also { it.rerank = false } // the lab's v0.1.33 is checked against the engine of 0.1.37
        try {
            for (c in cases) {
                historyBefore(c, lang)
                val p = prepare(c, lang) ?: continue
                res.encode += p.encodeMs
                val cats = listOf("all") + categories(c, lang, p, scale)
                var base = -2
                val ranks = IntArray(vs.size)
                val tops = arrayOfNulls<String>(vs.size)
                for ((i, v) in vs.withIndex()) {
                    val t0 = now()
                    val words = ranked(v, c, lang, p)
                    res.times[i] += (now() - t0) / 1e6
                    val r = rank(words, c.word)
                    for (cat in cats) res.tally(cat)[i].add(r)
                    if (i == 0) {
                        base = r
                        if (p.em == null) res.noDecode++
                        if (r >= 0) res.pool12++
                        if (r != 0) miss(res, c, words, lang, p.em == null)
                        if (priorTime && c.hasContext && modelOf(lang) != null) {
                            // what "Read the words before with Better suggestions" costs per stroke: the prior made and asked
                            // for the 12 candidates the engine gives it (a new model context each time, as on the keyboard)
                            val cands = v.decode(this, c, lang, p, null)
                            val t1 = now()
                            val pr = twoWords(c, lang, priorOf(c, lang, SwipeContextPrior.Params.SHARPER))
                            if (pr != null) for (cand in cands) pr.bonus(cand.surface, cand.freq)
                            res.priorTimes += (now() - t1) / 1e6
                        }
                        dump?.appendLine(listOf(set, c.word, c.before.joinToString(" "), r.toString(), words.take(5).joinToString(","), cats.joinToString(",")).joinToString("\t"))
                        if (feat != null) featureRows(set, featIdx++, c, lang, p, cats)
                        // v0.1.33 here is the engine as released: check it now and then
                        if (shift == null && adapt == null && checked < 300 && p.em != null && checked++ >= 0) {
                            val direct = engine.decode(c.xs, c.ys, c.ts, c.xs.size, lang.layout, lang.lex, keep, priorOf(c, lang, SwipeContextPrior.Params.SHARPER)).map { it.surface }
                            val mine = v.decode(this, c, lang, p, priorOf(c, lang, SwipeContextPrior.Params.SHARPER)).map { it.surface }
                            check(direct == mine) { "the lab's v0.1.33 differs from the engine for ${c.word}: $direct / $mine" }
                        }
                    }
                    ranks[i] = r
                    tops[i] = words.firstOrNull()
                }
                // fixed / broken against v0.1.33, or against the variant KAON_SWIPE_FAIL_BASE names
                val b = vs.indexOfFirst { it.name == System.getenv("KAON_SWIPE_FAIL_BASE") }.coerceAtLeast(0)
                for (i in vs.indices) {
                    if (i == b) continue
                    val r = ranks[i]
                    if (r == 0 && ranks[b] != 0) { res.fixed[i]++; if (res.changes[i].size < 40) res.changes[i] += "+ ${c.word} (was ${tops[b]}) after ${c.previous}" }
                    if (r != 0 && ranks[b] == 0) { res.broken[i]++; if (res.changes[i].size < 80) res.changes[i] += "- ${c.word} (now ${tops[i]}) after ${c.previous}" }
                }
                historyAfter(c, lang)
                learnOffset(c, lang, p)
            }
        } finally {
            engine.close()
        }
        return res
    }

    // ------------------------------------------------------------------ features of the learned word choice (KAON_SWIPE_FAIL_FEAT)

    /** KAON_SWIPE_FAIL_FEAT: the 12 candidates of every swipe with the features of [SwipeReranker], for tools/bench/swipe_rerank.py. */
    private val feat: java.io.Writer? = System.getenv("KAON_SWIPE_FAIL_FEAT")?.let { File(it).bufferedWriter() }
    private var featIdx = 0
    private val featDecoder by lazy { SwipeBeamDecoder(SwipeScoringParams.tunedV4()) }
    private val featShape by lazy { SwipeShapeRescorer(ShapeRescoring().withBetterShortWords()) }
    private val reranker by lazy { io.github.namanwtf.kaon.swipe.SwipeReranker() }

    /**
     * One line `#` per swipe (set, index, word, language, categories) and one per candidate: whether it is the word meant, the
     * word, its score after the shape check, the built-in prior's bonus, the model prior's bonus ("Better suggestions"; the
     * built-in one where there is no model) and the features with the built-in prior.
     */
    private fun featureRows(set: String, idx: Int, c: Case, lang: Lang, p: Prep, cats: List<String>) {
        val w = feat ?: return
        w.write("#\t$set\t$idx\t${c.word}\t${lang.id}\t${c.session ?: ""}\t${cats.joinToString(",")}\n")
        val em = p.em ?: return
        val dec = featDecoder.decode(em, lang.lex, SwipeEngine.PRIOR_POOL, LongWords())
        val shaped = featShape.rescore(dec, p.nx, p.ny, p.m, lang.layout, lang.lex, SwipeEngine.PRIOR_POOL)
        val decScore = dec.associate { it.surface to it.score }
        val base = priorOf(c, lang, SwipeContextPrior.Params.SHARPER)
        val model = twoWords(c, lang, base)
        val nt = DoubleArray(p.m) { (c.ts[it] - c.ts[0]).toDouble() }
        for (i in 1 until p.m) if (nt[i] < nt[i - 1]) nt[i] = nt[i - 1]
        val s = reranker.stroke(p.nx, p.ny, nt, p.m, lang.layout)
        val f = DoubleArray(io.github.namanwtf.kaon.swipe.SwipeReranker.OWN_FEATURES)
        for (cand in shaped) {
            val b0 = base?.bonus(cand.surface, cand.freq)?.takeIf { it.isFinite() } ?: 0.0
            val b1 = model?.bonus(cand.surface, cand.freq)?.takeIf { it.isFinite() } ?: 0.0
            val d = decScore[cand.surface] ?: cand.score
            val ok = reranker.features(cand.surface, cand.freq, d, d - cand.score, b0, s, lang.layout, lang.lex, f, 0)
            val label = if (SwipeContextPrior.key(cand.surface) == SwipeContextPrior.key(c.word)) 1 else 0
            w.write("$label\t${cand.surface}\t${cand.score}\t$b0\t$b1\t${if (ok) 1 else 0}\t" + f.joinToString("\t") { "%.5f".format(it) } + "\n")
        }
    }

    private fun miss(res: SetResult, c: Case, words: List<String>, lang: Lang, noDecode: Boolean) {
        val kind = when {
            noDecode -> "too short to decode"
            !lang.dict.contains(SwipeContextPrior.key(c.word)) -> "not in dictionary"
            words.isEmpty() -> "nothing decoded"
            else -> {
                val want = WordFolding.fold(c.word, lang.lex::columnOf)?.let { collapse(it) } ?: ""
                val got = WordFolding.fold(words[0], lang.lex::columnOf)?.let { collapse(it) } ?: ""
                when {
                    want == got -> "same keys (spelling, apostrophe, double letter)"
                    want.length != got.length && (want.startsWith(got) || got.startsWith(want)) -> "a key more/fewer at the end"
                    want.length != got.length && (want.endsWith(got) || got.endsWith(want)) -> "a key more/fewer at the start"
                    want.length != got.length -> "a key more/fewer in the middle"
                    want.first() != got.first() && want.drop(1) == got.drop(1) -> "another first key"
                    want.last() != got.last() && want.dropLast(1) == got.dropLast(1) -> "another last key"
                    want.zip(got).count { (a, b) -> a != b } == 1 -> "another key in the middle"
                    else -> "other"
                }
            }
        }
        res.misses[kind] = (res.misses[kind] ?: 0) + 1
        val ex = res.missExamples.getOrPut(kind) { ArrayList() }
        if (ex.size < 12) ex += "${c.word}→${words.firstOrNull()}"
    }

    private fun print(res: SetResult) {
        say()
        say("## ${res.set}")
        say()
        say("| category | n | " + res.variants.joinToString(" | ") { "$it top-1 / top-3 %" } + " |")
        say("|---|---|" + res.variants.joinToString("") { "---|" })
        for ((cat, t) in res.cats) say("| $cat | ${t[0].n} | " + t.joinToString(" | ") { it.cell() } + " |")
        if (res.variants.size > 1) say("| fixed / broken against ${System.getenv("KAON_SWIPE_FAIL_BASE") ?: "v0.1.33"} | | - | " + (1 until res.variants.size).joinToString(" | ") { "${res.fixed[it]} / ${res.broken[it]}" } + " |")
        say("| decode after the encoder, CPU p50 / p95 ms | | " + res.times.joinToString(" | ") { "%.2f / %.2f".format(q(it, 50), q(it, 95)) } + " |")
        val all = res.cats["all"]?.get(0)?.n ?: 0
        say()
        if (res.priorTimes.isNotEmpty()) say("The two words before read by the model (prior made, 12 candidates asked), CPU p50 / p95 / max: %.3f / %.3f / %.3f ms over %d strokes.".format(q(res.priorTimes, 50), q(res.priorTimes, 95), res.priorTimes.maxOrNull() ?: 0.0, res.priorTimes.size))
        say("Encoder CPU p50 / p95: %.2f / %.2f ms. In the 12 candidates: %.1f %%. Too short to decode: %d.".format(q(res.encode, 50), q(res.encode, 95), 100.0 * res.pool12 / all.coerceAtLeast(1), res.noDecode))
        val missN = res.misses.values.sum()
        say("Misses of v0.1.33 (%d, %.1f %% of the set): ".format(missN, 100.0 * missN / all.coerceAtLeast(1)) +
            res.misses.entries.sortedByDescending { it.value }.joinToString("; ") { (k, v) -> "$k %.1f %% (%s)".format(100.0 * v / all.coerceAtLeast(1), res.missExamples[k]!!.take(6).joinToString(", ")) })
        if (System.getenv("KAON_SWIPE_FAIL_CHANGES") != null) for (i in 1 until res.variants.size) {
            say("Changes of ${res.variants[i]}:")
            for (l in res.changes[i]) say("  $l")
        }
    }

    // ------------------------------------------------------------------ calibration

    private fun calib(set: String, cases: List<Case>, lang: Lang) {
        val (kw, rh) = KeyScale.estimate(lang.layout.padded.keys, lang.layout.padded.numLetters)
        val sx = ArrayList<Double>(); val sy = ArrayList<Double>(); val exA = ArrayList<Double>(); val eyA = ArrayList<Double>()
        val over = ArrayList<Double>(); val msPerKey = ArrayList<Double>(); val ratio = ArrayList<Double>()
        for (c in cases) {
            val path = WordFolding.fold(c.word, lang.lex::columnOf) ?: continue
            val keys = collapse(path)
            if (keys.length < 2) continue
            val cols = keys.map { lang.layout.indexOf(it) }
            if (cols.any { it < 0 }) continue
            fun x(i: Int) = ((c.xs[i] - lang.layout.originX) / lang.layout.width) / kw
            fun y(i: Int) = ((c.ys[i] - lang.layout.originY) / lang.layout.height) / rh
            val n = c.xs.size
            val k0x = lang.layout.centersX[cols[0]] / kw; val k0y = lang.layout.centersY[cols[0]] / rh
            val k1x = lang.layout.centersX[cols.last()] / kw; val k1y = lang.layout.centersY[cols.last()] / rh
            val kpx = lang.layout.centersX[cols[cols.size - 2]] / kw; val kpy = lang.layout.centersY[cols[cols.size - 2]] / rh
            sx += x(0) - k0x; sy += y(0) - k0y
            // the end along and across the last segment
            val dx = k1x - kpx; val dy = k1y - kpy; val d = hypot(dx, dy).coerceAtLeast(1e-6)
            val ex = x(n - 1) - k1x; val ey = y(n - 1) - k1y
            over += (ex * dx + ey * dy) / d
            exA += (-ex * dy + ey * dx) / d
            eyA += ey
            msPerKey += (c.ts[n - 1] - c.ts[0]).toDouble() / keys.length
            var len = 0.0
            for (i in 1 until n) len += hypot(x(i) - x(i - 1), y(i) - y(i - 1))
            var ideal = 0.0
            for (i in 1 until cols.size) ideal += hypot((lang.layout.centersX[cols[i]] - lang.layout.centersX[cols[i - 1]]) / kw, (lang.layout.centersY[cols[i]] - lang.layout.centersY[cols[i - 1]]) / rh)
            if (ideal > 0.5) ratio += len / ideal
        }
        fun sd(l: List<Double>): Double { val m = l.average(); return kotlin.math.sqrt(l.sumOf { (it - m) * (it - m) } / l.size.coerceAtLeast(1)) }
        say("| $set | ${cases.size} | %.2f / %.2f | %.2f / %.2f | %.2f | %.2f | %.2f | %.0f / %.0f / %.0f | %.2f |".format(
            sx.average(), sd(sx), sy.average(), sd(sy), q(over, 50), sd(exA), eyA.average(), q(msPerKey, 25), q(msPerKey, 50), q(msPerKey, 75), q(ratio, 50)))
    }

    // ------------------------------------------------------------------ the run

    @Test fun lab() {
        val mode = System.getenv("KAON_SWIPE_FAIL")
        assumeTrue("set KAON_SWIPE_FAIL (see the class comment)", !mode.isNullOrBlank())
        val only = System.getenv("KAON_SWIPE_FAIL_SETS")?.split(',')
        fun want(s: String) = only == null || s in only
        val n = System.getenv("KAON_SWIPE_FAIL_N")?.toIntOrNull() ?: 10_000
        val futoMax = System.getenv("KAON_SWIPE_FUTO_MAX")?.toIntOrNull() ?: 20_000
        val en = lang("en", qwerty)
        val hi by lazy { lang("hi-latn", qwerty) }
        val sets = ArrayList<Pair<String, () -> Pair<Lang, List<Case>>>>()
        val enTop by lazy { top(en, n) }
        sets += "syn-std" to { en to syntheticWords("syn-std", en, enTop, 1L, "std") }
        sets += "syn-sloppy" to { en to syntheticWords("syn-sloppy", en, enTop, 2L, "sloppy") }
        sets += "human" to { en to syntheticWords("human", en, enTop, 3L, "human") }
        val held by lazy { lines("bench/cv_en.txt") + lines("replay_chat_en.txt") + lines("replay_prose_en.txt") + lines("replay_lower_en.txt") }
        sets += "sent-std" to { en to sentenceCases("sent-std", en, held, 4L, "std") }
        sets += "sent-human" to { en to sentenceCases("sent-human", en, held, 5L, "human") }
        sets += "pairs" to { en to (sentenceCases("pairs", en, pairsLines(), 6L, "std", onlyPairs = true, draws = 5) + sentenceCases("pairs", en, pairsLines(), 7L, "human", onlyPairs = true, draws = 5)) }
        sets += "hi-human" to { hi to syntheticWords("hi-human", hi, top(hi, 2000), 8L, "human") }
        sets += "mixed-hi" to { hi to sentenceCases("mixed-hi", hi, lines("bench/mixed_hinglish_eval.txt"), 9L, "human") }
        sets += "mixed-es" to { en to sentenceCases("mixed-es", en, lines("bench/mixed_es_eval.txt"), 10L, "human") }
        // perfect strokes through the key centres (what the emulator test draws): `perfect` the ranking test's words at five
        // speeds, on the lab's keyboard and the test's 1080 x 480 one; `perfect-top` and `tune-perfect` common words in turn
        val steps = listOf(0.04, 0.08, 0.16, 0.32, 0.64)
        val wide by lazy { lang("en", io.github.namanwtf.kaon.swipe.RankingEval.layouts.getValue("1080x480")) }
        sets += "perfect" to { en to perfectWords("perfect", en, io.github.namanwtf.kaon.swipe.RankingEval.allWords, steps, cycle = false) }
        sets += "perfect-wide" to { wide to perfectWords("perfect-wide", wide, io.github.namanwtf.kaon.swipe.RankingEval.allWords, steps, cycle = false) }
        sets += "perfect-top" to { en to perfectWords("perfect-top", en, top(en, 6000).drop(3000), steps, cycle = true) }
        sets += "tune-perfect" to { en to perfectWords("tune-perfect", en, top(en, 3000), steps, cycle = true) }
        sets += "tune-perfect-wide" to { wide to perfectWords("tune-perfect-wide", wide, top(wide, 3000), steps.reversed(), cycle = true) }
        sets += "futo-val" to { en to futo("futo-val", System.getenv("KAON_SWIPE_FUTO_VAL"), futoMax) }
        sets += "futo-test" to { en to futo("futo-test", System.getenv("KAON_SWIPE_FUTO_TEST"), futoMax) }
        // the held-out Common Voice sentences of the languages with a "Better suggestions" download, human-like strokes, on the
        // language's layout: `tune-xx` (the tuning bucket) is where changes are chosen, `cv-xx` (the bench's) is only reported
        for ((id, layoutName) in listOf("en" to null, "de" to "de_qwertz", "fr" to "fr_azerty", "es" to "es_qwerty", "it" to "it_qwerty", "pt" to "pt_qwerty")) {
            val l by lazy { if (layoutName == null) en else lang(id, BenchLayouts.load(layoutName)!!) }
            for ((prefix, file) in listOf("tune" to "bench/tune_cv_$id.txt", "cv" to "bench/cv_$id.txt")) {
                sets += "$prefix-$id" to { l to sentenceCases("$prefix-$id", l, lines(file).take(1500), 11L + id.hashCode() + prefix.hashCode(), "human") }
            }
        }
        // KAON_SWIPE_FAIL_ALLLANGS: the same for every other language with a letter layout and Common Voice sentences
        if (System.getenv("KAON_SWIPE_FAIL_ALLLANGS") != null) {
            val done = setOf("en", "de", "fr", "es", "it", "pt")
            val byLang = LinkedHashMap<String, String>()
            for (name in BenchLayouts.letterLayouts()) {
                if ("translit" in name) continue
                val id = BenchLayouts.languageOf(name)
                if (id in done || id in byLang) continue
                if (!File(dictDir, "$id.kdic").isFile || !File(corpusDir, "bench/cv_$id.txt").isFile) continue
                byLang[id] = name
            }
            for ((id, layoutName) in byLang) {
                val l by lazy { lang(id, BenchLayouts.load(layoutName)!!) }
                for ((prefix, file) in listOf("tune" to "bench/tune_cv_$id.txt", "cv" to "bench/cv_$id.txt")) {
                    if (!File(corpusDir, file).isFile) continue
                    sets += "$prefix-$id" to { l to sentenceCases("$prefix-$id", l, lines(file).take(600), 11L + id.hashCode() + prefix.hashCode(), "human") }
                }
            }
            sets += "tune-hi-human" to { hi to syntheticWords("tune-hi-human", hi, top(hi, 4000).drop(2000), 12L, "human") }
            sets += "tune-mixed-hi" to { hi to sentenceCases("tune-mixed-hi", hi, lines("bench/mixed_hinglish_tune.txt"), 13L, "human") }
        }
        // only the sentences the next-word models never counted (see heldOutOfModels)
        sets += "futo-val-held" to { en to futo("futo-val-held", System.getenv("KAON_SWIPE_FUTO_VAL"), futoMax, heldOut = true) }
        sets += "futo-test-held" to { en to futo("futo-test-held", System.getenv("KAON_SWIPE_FUTO_TEST"), futoMax, heldOut = true) }

        if (mode.contains("calib")) {
            say("| set | strokes | start dx mean / sd (keys) | start dy mean / sd (rows) | end past the last key, median | end across sd | end dy mean | ms per key p25 / p50 / p75 | drawn / ideal length, median |")
            say("|---|---|---|---|---|---|---|---|---|")
            for ((name, make) in sets) if (want(name)) { val (l, cs) = make(); if (cs.isNotEmpty()) calib(name, cs, l) }
        }
        if (mode.contains("report")) {
            val vs = variants()
            for ((name, make) in sets) if (want(name)) {
                val (l, cs) = make()
                if (cs.isEmpty()) continue
                print(run(name, cs, l, vs))
                System.getenv("KAON_SWIPE_FAIL_OUT")?.let { File(it).writeText(report.toString()) }
            }
            say()
            say("Lexicon memory: en %.2f MB, %d words.".format(en.lex.approxMemoryBytes() / 1e6, en.dict.wordCount))
        }
        System.getenv("KAON_SWIPE_FAIL_OUT")?.let { File(it).writeText(report.toString()) }
        System.getenv("KAON_SWIPE_FAIL_DUMP")?.let { File(it).writeText(dump.toString()) }
        feat?.close()
    }
}
