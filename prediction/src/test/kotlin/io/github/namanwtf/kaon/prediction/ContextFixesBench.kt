package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test

/**
 * Measures "Fix it's/its-like pairs by the sentence" ([ContextPairs]) and "Light grammar fixes" ([LightGrammar],
 * [SentenceCheck]) on the hand-written evaluation sentences (`bench/context_pairs_en.txt`, `bench/grammar_en.txt`, each
 * with a tune and a test part) and on every English sentence of the repository's other corpora ([CORPORA], all written as
 * they should be). Prints a report (and writes it to KAON_CONTEXT_BENCH_OUT if set); docs/AUTOCORRECT.md quotes it.
 * [ContextFixesTest] pins what was shipped.
 *
 * Pairs: for every word of a pair with a word right before it (spaces only between), what the rule asks for after that word:
 * the word written (right), its other word (wrong) or nothing. Grammar: each mistake fixed or not, and every change made to a
 * sentence that is right as written (broken).
 */
class ContextFixesBench {

    private val en = TestDicts.load("en")

    companion object {
        /** The repository's English sentences, as they should be written: (name, file, lower case on purpose). */
        val CORPORA = listOf(
            Triple("cv_en", "src/test/resources/bench/cv_en.txt", false),
            Triple("tune_cv_en", "src/test/resources/bench/tune_cv_en.txt", false),
            Triple("replay_chat", "src/test/resources/replay_chat_en.txt", false),
            Triple("replay_prose", "src/test/resources/replay_prose_en.txt", false),
            Triple("replay_lower", "src/test/resources/replay_lower_en.txt", true),
            Triple("habits_eval", "src/test/resources/bench/habits_eval_en.txt", true),
            Triple("habits_tune", "src/test/resources/bench/habits_tune_en.txt", true),
            Triple("play", "src/test/resources/flick_eval_play_en.txt", false),
            Triple("its_context", "src/test/resources/bench/its_context_en.txt", false),
            Triple("chat_heldout", "../app/src/test/resources/emoji/chat_heldout_en.txt", true),
            Triple("h2h", "../app/src/androidTest/assets/bench/h2h_sentences_en.txt", true),
        )

        private val TOKEN = Regex("[\\p{L}][\\p{L}'’]*[\\p{L}]|[\\p{L}]")

        /** The words of [line] for [SentenceCheck], with [SentenceCheck.Word.joined] as the spell checker sets it. */
        fun words(line: String): List<SentenceCheck.Word> {
            val out = ArrayList<SentenceCheck.Word>()
            var last = -1
            for (m in TOKEN.findAll(line)) {
                val start = m.range.first
                val joined = last >= 0 && line.substring(last, start).all { it == ' ' } && start > last
                out += SentenceCheck.Word(m.value, start, m.range.last + 1, joined)
                last = m.range.last + 1
            }
            return out
        }

        /** [line] with [findings] applied. */
        fun apply(line: String, words: List<SentenceCheck.Word>, findings: List<SentenceCheck.Finding>): String {
            val sb = StringBuilder(line)
            for (f in findings.sortedByDescending { it.from }) sb.replace(words[f.from].start, words[f.to].end, f.replacement)
            return sb.toString()
        }

        /** The lines of a corpus file: comments dropped, an emoji list after a tab cut off. */
        fun lines(file: File): List<String> =
            file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t').trim() }

        /** The [part] ("tune" or "test") of an evaluation file. */
        fun part(file: File, part: String): List<String> {
            val out = ArrayList<String>()
            var cur = ""
            for (l in file.readLines()) {
                if (l.startsWith("#") || l.isBlank()) continue
                if (l.startsWith("[") && l.endsWith("]")) { cur = l.trim('[', ']'); continue }
                if (cur == part) out += l
            }
            return out
        }
    }

    /** Per pair word: (right, wrong, nothing) of the rule after the word before. */
    private class Tally { var n = 0; var right = 0; var wrong = 0; val wrongs = ArrayList<String>() }

    private fun pairs(lines: List<String>, into: MutableMap<String, Tally>) {
        for (line in lines) {
            val ws = words(line)
            for ((i, w) in ws.withIndex()) {
                val pair = ContextPairs.pairOf(w.text) ?: continue
                val word = ContextPairs.clean(w.text)
                val t = into.getOrPut(word) { Tally() }
                if (i == 0 || !w.joined) continue
                t.n++
                val want = ContextPairs.wanted(w.text, ws[i - 1].text) ?: continue
                if (want == word) t.right++ else { t.wrong++; t.wrongs += "${ws[i - 1].text} ${w.text} ($line)" }
                check(pair.other(word) != word)
            }
        }
    }

    private fun pairTable(title: String, lines: List<String>, sb: StringBuilder) {
        val tally = LinkedHashMap<String, Tally>()
        for (p in ContextPairs.PAIRS) { tally[p.first] = Tally(); tally[p.second] = Tally() }
        pairs(lines, tally)
        sb.appendLine("\n### $title\n")
        sb.appendLine("| word | after a word | rule picks it | rule picks the other word |")
        sb.appendLine("|---|---|---|---|")
        for ((w, t) in tally) if (t.n > 0) sb.appendLine("| $w | ${t.n} | ${t.right} | ${t.wrong} |")
        for ((w, t) in tally) for (x in t.wrongs) sb.appendLine("- wrong for \"$w\": $x")
    }

    /** Grammar on "wrong => right" lines and on right lines: fixed, missed, broken. */
    private fun grammarTable(title: String, lines: List<String>, sb: StringBuilder, pairs: Boolean, grammar: Boolean, skip: Set<String> = emptySet()) {
        var mistakes = 0
        var fixed = 0
        var right = 0
        var broken = 0
        val notes = ArrayList<String>()
        for (l in lines) {
            val (wrong, want) = if ("=>" in l) l.substringBefore("=>").trim() to l.substringAfter("=>").trim() else null to l
            if (wrong != null) {
                mistakes++
                val ws = words(wrong)
                val got = apply(wrong, ws, SentenceCheck.check(wrong, ws, { en.contains(it.lowercase()) }, pairs, grammar).filter { it.rule !in skip })
                if (got == want) fixed++ else notes += "missed: $wrong -> $got"
            }
            right++
            val ws = words(want)
            val f = SentenceCheck.check(want, ws, { en.contains(it.lowercase()) }, pairs, grammar).filter { it.rule !in skip }
            if (f.isNotEmpty()) { broken++; notes += "broken: $want -> ${apply(want, ws, f)}" }
        }
        sb.appendLine("\n### $title\n")
        sb.appendLine("mistakes fixed $fixed of $mistakes; right sentences changed $broken of $right")
        for (n in notes) sb.appendLine("- $n")
    }

    @Test
    fun report() {
        val sb = StringBuilder("# Pairs by the sentence and light grammar\n")
        val pairsFile = File("src/test/resources/bench/context_pairs_en.txt")
        val grammarFile = File("src/test/resources/bench/grammar_en.txt")
        pairTable("Pairs, hand-written, tune", part(pairsFile, "tune"), sb)
        pairTable("Pairs, hand-written, test", part(pairsFile, "test"), sb)
        pairTable("Pairs, written right, added after the review", part(pairsFile, "review"), sb)
        val corpus = ArrayList<String>()
        val corpusCased = ArrayList<String>()
        for ((_, path, lower) in CORPORA) {
            val ls = lines(File(path))
            corpus += ls
            if (!lower) corpusCased += ls
        }
        pairTable("Pairs, the repository's corpora (${corpus.size} sentences)", corpus, sb)
        grammarTable("Grammar, hand-written, tune", part(grammarFile, "tune"), sb, pairs = false, grammar = true)
        grammarTable("Grammar, hand-written, test", part(grammarFile, "test"), sb, pairs = false, grammar = true)
        grammarTable("Grammar and pairs, written right, added after the review", part(grammarFile, "review") + part(pairsFile, "review"), sb, pairs = true, grammar = true)
        grammarTable("Grammar, corpora with their capitals (${corpusCased.size} sentences)", corpusCased, sb, pairs = false, grammar = true)
        grammarTable("Grammar, corpora in small letters on purpose (${corpus.size - corpusCased.size}), without the capital I rule", corpus - corpusCased.toSet(), sb, pairs = false, grammar = true, skip = setOf("capital-i"))
        // the spell checker's pairs: each pair word of the hand-written sentences swapped for its other word is a mistake
        for (p in listOf("tune", "test")) {
            val swapped = ArrayList<String>()
            for (l in part(pairsFile, p)) {
                val ws = words(l)
                swapped += l
                for (w in ws) {
                    val pair = ContextPairs.pairOf(w.text) ?: continue
                    val other = SentenceCheck.sameCase(w.text, MissingApostrophes.shown(pair.other(ContextPairs.clean(w.text))))
                    swapped += l.substring(0, w.start) + other + l.substring(w.end) + " => " + l
                }
            }
            grammarTable("Spell checker pairs, hand-written $p (each pair word swapped)", swapped, sb, pairs = true, grammar = false)
        }
        grammarTable("Spell checker pairs, corpora (${corpus.size})", corpus, sb, pairs = true, grammar = false)
        println(sb)
        System.getenv("KAON_CONTEXT_BENCH_OUT")?.let { File(it).writeText(sb.toString()) }
    }
}
