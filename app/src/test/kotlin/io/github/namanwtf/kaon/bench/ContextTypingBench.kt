package io.github.namanwtf.kaon.bench

import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.ContextPairs
import io.github.namanwtf.kaon.prediction.MissingApostrophes
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" on typed words, through the real typing logic and
 * prediction (exact taps): every word of a pair in the hand-written evaluation sentences (`context_pairs_en.txt`, tune and
 * test) and in the repository's English corpora is typed after the sentence before it, once as a person who leaves out the
 * apostrophe types it ("were" for "we're") and, for the words that are not contractions, once as the other word of its pair
 * ("then" for "than"); and each mistake of `grammar_en.txt` is typed as written. Counted with each setting off (0.1.30) and
 * on: the word a space puts in, and the bar's middle slot, right or not. Run with KAON_CONTEXT_TYPING_BENCH=1 (a few minutes);
 * writes build/kaon-bench/context_typing.md.
 */
class ContextTypingBench {

    /** A field that learns nothing (as incognito): every trial starts from the same keyboard, nothing carries over. */
    private fun HabitsKeyboard.fresh() = field(imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)

    private class Count { var n = 0; var committed = 0; var middle = 0 }

    private class Trial(val prefix: String, val typed: String, val want: String, val set: String, val pair: String)

    private val res = File("../prediction/src/test/resources")

    private fun part(file: File, part: String): List<String> {
        val out = ArrayList<String>()
        var cur = ""
        for (l in file.readLines()) {
            if (l.startsWith("#") || l.isBlank()) continue
            if (l.startsWith("[") && l.endsWith("]")) { cur = l.trim('[', ']'); continue }
            if (cur == part) out += l
        }
        return out
    }

    private val token = Regex("[\\p{L}][\\p{L}'’]*[\\p{L}]|[\\p{L}]")

    private fun trials(set: String, lines: List<String>): List<Trial> {
        val out = ArrayList<Trial>()
        for (line in lines) for (m in token.findAll(line)) {
            val w = m.value
            val pair = ContextPairs.pairOf(w) ?: continue
            if (w.count { it.isUpperCase() } > 1) continue
            val key = ContextPairs.clean(w)
            val prefix = line.substring(0, m.range.first)
            if (prefix.isEmpty()) continue // nothing before: no rule reads anything
            val name = "${pair.first}/${pair.second}"
            val plainForm = w.replace("'", "").replace("’", "")
            if (plainForm != w) {
                // a contraction typed without its apostrophe
                out += Trial(prefix, plainForm, w, set, name)
            } else {
                out += Trial(prefix, w, w, set, name)
                val other = pair.other(key)
                if ('\'' !in other) out += Trial(prefix, if (w[0].isUpperCase()) other.replaceFirstChar { it.uppercaseChar() } else other, w, set, name)
            }
        }
        return out
    }

    private fun run(trials: List<Trial>, pairs: Boolean, grammar: Boolean): Map<String, Count> {
        val out = LinkedHashMap<String, Count>()
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), shorthand = true, corrections = false)
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = pairs
        k.logic.config.lightGrammar = grammar
        for (t in trials) {
            k.fresh()
            k.type(t.prefix)
            k.type(t.typed)
            val middle = k.bar.getOrNull(1)?.text
            k.type(" ")
            val text = k.text
            val shown = MissingApostrophes.shown(t.want.replace('’', '\''))
            val c = out.getOrPut("${t.set} | ${t.pair} | ${if (t.typed == t.want) "typed right" else "typed as ${t.typed}"}") { Count() }
            c.n++
            if (text.endsWith(" $shown ") || text == "$shown ") c.committed++
            if (middle == shown || middle == shown.replaceFirstChar { it.uppercaseChar() }) c.middle++
        }
        return out
    }

    private fun grammarTrials(lines: List<String>, set: String): List<Pair<String, String>> =
        lines.filter { "=>" in it }.map { it.substringBefore("=>").trim() to it.substringAfter("=>").trim() }

    @Test
    fun typing() {
        assumeTrue("run with KAON_CONTEXT_TYPING_BENCH=1", System.getenv("KAON_CONTEXT_TYPING_BENCH") == "1" || System.getProperty("kaon.bench") == "run")
        val pairsFile = File(res, "bench/context_pairs_en.txt")
        val all = ArrayList<Trial>()
        all += trials("tune", part(pairsFile, "tune"))
        all += trials("test", part(pairsFile, "test"))
        all += trials("review", part(pairsFile, "review"))
        val corpus = ArrayList<String>()
        for (f in listOf("bench/cv_en.txt", "bench/tune_cv_en.txt", "replay_chat_en.txt", "replay_prose_en.txt", "flick_eval_play_en.txt", "bench/its_context_en.txt")) {
            corpus += File(res, f).readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        }
        all += trials("corpora", corpus)
        val off = run(all, pairs = false, grammar = false)
        val on = run(all, pairs = true, grammar = true)
        val md = StringBuilder("Pairs typed (exact taps): the word a space puts in right, and the middle slot right, 0.1.30 -> on\n\n")
        md.append("| set | pair | typed | n | committed right | middle slot right |\n|---|---|---|---|---|---|\n")
        for ((key, a) in off) {
            val b = on.getValue(key)
            val (set, pair, typed) = key.split(" | ")
            md.append("| $set | $pair | $typed | ${a.n} | ${a.committed} -> ${b.committed} | ${a.middle} -> ${b.middle} |\n")
        }
        // grammar: each mistake typed as written, word by word; right when the sentence comes out as meant
        md.append("\nGrammar mistakes typed as written (the whole sentence as meant, after the space that follows each word):\n\n")
        val gfile = File(res, "bench/grammar_en.txt")
        for (p in listOf("tune", "test", "review")) {
            val lines = part(gfile, p)
            for ((name, flag) in listOf("0.1.30" to false, "on" to true)) {
                var fixed = 0
                var broken = 0
                val trials = grammarTrials(lines, p)
                val k = HabitsKeyboard(store = PredictionTestSupport.store(), shorthand = true, corrections = false)
                k.logic.config.fixApostrophes = true
                k.logic.config.twinsBySentence = true
                k.logic.config.lightGrammar = flag
                k.logic.config.pairsBySentence = flag
                val notes = ArrayList<String>()
                for ((wrong, right) in trials) {
                    k.fresh()
                    k.type("$wrong ")
                    val got = k.text.trim()
                    if (got == right.trim()) fixed++
                }
                val k0 = HabitsKeyboard(store = PredictionTestSupport.store(), shorthand = true, corrections = false)
                k0.logic.config.fixApostrophes = true
                k0.logic.config.twinsBySentence = true
                for (right in lines.filter { "=>" !in it }) {
                    k.fresh()
                    k.type("$right ")
                    k0.fresh()
                    k0.type("$right ")
                    if (k.text != k0.text) { broken++; notes += "changed: $right -> ${k.text.trim()} (0.1.30: ${k0.text.trim()})" }
                }
                // "should of": "have" in the middle slot while "of" is typed
                var ofs = 0
                var have = 0
                for ((wrong, _) in trials) {
                    val m = Regex("\\b(should|could|would|must|might)( of)\\b", RegexOption.IGNORE_CASE).find(wrong) ?: continue
                    ofs++
                    k.fresh()
                    k.type(wrong.substring(0, m.groups[2]!!.range.last + 1))
                    if (k.bar.getOrNull(1)?.text == "have") have++
                }
                md.append("- $p, $name: sentences right after typing $fixed of ${trials.size}; \"have\" in the middle slot for $have of $ofs \"of\" after a modal; right sentences typed differently from 0.1.30 $broken\n")
                for (n in notes) md.append("  - $n\n")
            }
        }
        println(md)
        val dir = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(dir, "context_typing.md").writeText(md.toString())
    }
}
