package io.github.namanwtf.kaon.prediction

import java.util.Random

/**
 * Typing replay of the flick-up words and the suggestion strip: held-out text is typed letter by letter as a user would
 * type it, and after every letter the keys are asked for their words the way the keyboard asks (the real previous word of
 * the sentence and whether a sentence starts; the strip's best word takes its key, as KdicFlickPredictor does). English.
 *
 * Per number of letters typed (1, 2, 3, 4 or more):
 *  - hit: the key of the next letter shows the word being typed (a flick there inserts it);
 *  - keys: how many keys show a word;
 *  - relevant: a shown word is the word being typed, one of the strip's 3 best words for this prefix, or has a sound share
 *    of the prefix: at least [UNIGRAM_SHARE] of the frequency of all dictionary words that start with the typed letters, or
 *    at least [PAIR_SHARE] of the pair probability of the previous word's dictionary followers that start with them;
 *  - noise: shown words that are none of these (per position);
 *  - wrong: the key of the next letter shows a different word (the hint the user meets misleads);
 *  - saved: the keystrokes a flick would have saved: for each word, at the first moment its key shows it (nothing typed
 *    counts too), the letters still to type and the space (the flick is one gesture in place of the letter it is on);
 *    as a share of all keystrokes (letters and spaces), split by the number of letters typed at that moment.
 *
 * And the strip: the word being typed among its first 1 and 3 words after each letter, and the next word among them with
 * nothing typed after a word or at the start of a sentence.
 */
object FlickReplay {
    const val UNIGRAM_SHARE = 0.05
    const val PAIR_SHARE = 0.10

    class Corpus(val name: String, val kind: String, val sentences: List<List<String>>)

    fun corpora(): List<Corpus> = listOf(
        Corpus("play, test part", "prose (play, 1895)", FlickEvaluation.playTest().sentences),
        Corpus("chat messages", "chat", FlickEvaluation.chat()),
        Corpus("chat messages, second set", "chat", FlickEvaluation.chat2()),
        Corpus("replay chat", "chat", FlickEvaluation.load("replay_chat_en.txt")),
        Corpus("replay prose", "prose", FlickEvaluation.load("replay_prose_en.txt")),
        // typed without capitals, as many people chat: days, months, names and "i'm" typed in lower case
        Corpus("lower-case chat", "lower-case chat", FlickEvaluation.load("replay_lower_en.txt")),
        Corpus("replay chat, in lower case", "lower-case chat", FlickEvaluation.load("replay_chat_en.txt").map { s -> s.map { it.lowercase() } }),
    )

    val BUCKETS = listOf("1 letter", "2 letters", "3 letters", "4+ letters")

    class Row {
        var positions = 0
        var hits = 0
        var keys = 0L
        var relevant = 0L
        var wrong = 0
        var savedKeystrokes = 0L
        var stripTop1 = 0
        var stripTop3 = 0
        val hitRate get() = 100.0 * hits / maxOf(1, positions)
        val keysPer get() = keys.toDouble() / maxOf(1, positions)
        val relevantShare get() = 100.0 * relevant / maxOf(1L, keys)
        val noisePer get() = (keys - relevant).toDouble() / maxOf(1, positions)
        val wrongRate get() = 100.0 * wrong / maxOf(1, positions)
        val top1 get() = 100.0 * stripTop1 / maxOf(1, positions)
        val top3 get() = 100.0 * stripTop3 / maxOf(1, positions)

        fun add(o: Row) {
            positions += o.positions; hits += o.hits; keys += o.keys; relevant += o.relevant; wrong += o.wrong
            savedKeystrokes += o.savedKeystrokes; stripTop1 += o.stripTop1; stripTop3 += o.stripTop3
        }
    }

    /** [rows]: 0 = nothing typed (after a word or at a sentence start, for the strip and the saving only), 1..4 = [BUCKETS]. */
    class Result(val corpus: Corpus, val rows: Array<Row>, var keystrokes: Long = 0) {
        val savedShare get() = 100.0 * rows.sumOf { it.savedKeystrokes } / maxOf(1L, keystrokes)
        val savedTypedShare get() = 100.0 * rows.drop(1).sumOf { it.savedKeystrokes } / maxOf(1L, keystrokes)
    }

    /** One moment of the replay, for [screens]. */
    class Moment(val before: String, val typed: String, val target: String, val previous: String?)

    /** The share of the frequency of all words with a prefix (folded, lower case), from the dictionary's word list. */
    class PrefixMass(dict: KdicDictionary) {
        private val words: Array<String>
        private val cumulative: DoubleArray
        private val weight = HashMap<String, Double>()

        init {
            val all = HashMap<String, Double>()
            dict.forEachEntry { w, _, f, _ -> all.merge(fold(w), Math.pow(10.0, f / 32.0), Double::plus) }
            words = all.keys.sorted().toTypedArray()
            cumulative = DoubleArray(words.size + 1)
            for ((i, w) in words.withIndex()) cumulative[i + 1] = cumulative[i] + all[w]!!
            weight.putAll(all)
        }

        private fun lower(prefix: String): Int {
            var lo = 0; var hi = words.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (words[m] < prefix) lo = m + 1 else hi = m }
            return lo
        }

        fun mass(prefix: String): Double = cumulative[lower(prefix + '￿')] - cumulative[lower(prefix)]
        fun share(word: String, prefix: String): Double = (weight[fold(word)] ?: 0.0) / maxOf(1e-12, mass(fold(prefix)))
    }

    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s.lowercase().replace('’', '\'')) sb.append(Folding.fold(c))
        return sb.toString()
    }

    /**
     * What the keys show after [typed]: the engine's words, then the strip's words on their keys, as KdicFlickPredictor
     * does: the strip's best word always, and with [stripWords] 2 also its second word (the strip shows the typed word and
     * two others), which then replaces a different word on its key but never takes a key the engine left empty.
     */
    fun keys(engine: PredictionEngine, typed: String, previous: String?, strip: List<Suggestion>, stripWords: Int = STRIP_WORDS): List<String> {
        val texts = engine.flickWords(typed, previous, atSentenceStart = previous == null, fillEveryKey = false)
            .map { it.text.lowercase().replace('\u2019', '\'') }.toMutableList()
        val k = typed.length
        val taken = HashSet<Char>()
        for ((i, s) in strip.take(stripWords).withIndex()) {
            val top = s.text.lowercase().replace('\u2019', '\'')
            if (!engine.continues(typed, top) || !top[k].isLetter()) continue
            val letter = fold(top)[k]
            if (!taken.add(letter)) continue
            val at = texts.indexOfFirst { it.length > k && fold(it)[k] == letter }
            if (i > 0 && at < 0) continue
            if (at >= 0) texts.removeAt(at)
            texts.add(minOf(i, texts.size), top)
        }
        return texts
    }

    /** How many of the strip's words take their keys (KdicFlickPredictor.STRIP_WORDS). */
    var STRIP_WORDS = 1

    fun run(engine: PredictionEngine, dict: KdicDictionary, corpus: Corpus, mass: PrefixMass): Result {
        val rows = Array(5) { Row() }
        val result = Result(corpus, rows)
        val followers = HashMap<String, List<BigramFollower>>()
        for (sentence in corpus.sentences) {
            for ((i, original) in sentence.withIndex()) {
                val word = original.lowercase()
                val previous = if (i == 0) null else sentence[i - 1]
                val pairs = previous?.let { p -> followers.getOrPut(p.lowercase()) { dict.followersOf(p.lowercase()) } }
                result.keystrokes += word.length + 1
                var saved = false
                // nothing typed: the strip's next words, and a flick that would already insert the word
                run {
                    val r = rows[0]
                    r.positions++
                    val next = engine.nextWords(previous, 3).map { it.text.lowercase() }
                    if (next.firstOrNull() == word) r.stripTop1++
                    if (word in next) r.stripTop3++
                    val shown = engine.flickWords("", previous, atSentenceStart = previous == null, fillEveryKey = false).map { it.text.lowercase() }
                    if (word in shown) { r.savedKeystrokes += word.length + 1 - 1; saved = true }
                }
                for (k in 1 until word.length) {
                    if (!word[k].isLetter()) continue
                    val typed = original.substring(0, k)
                    val r = rows[minOf(k, 4)]
                    r.positions++
                    val strip = engine.predict(typed, previous, 3, atSentenceStart = previous == null).suggestions
                    val stripTexts = strip.map { it.text.lowercase().replace('’', '\'') }
                    if (stripTexts.firstOrNull() == word) r.stripTop1++
                    if (word in stripTexts) r.stripTop3++
                    val texts = keys(engine, typed, previous, strip)
                    r.keys += texts.size
                    if (word in texts) {
                        r.hits++
                        // the flick replaces the letter it is on, the letters after it and the space
                        if (!saved) { r.savedKeystrokes += word.length - k; saved = true }
                    }
                    val onLetter = texts.firstOrNull { it.length > k && it[k] == word[k] }
                    if (onLetter != null && onLetter != word) r.wrong++
                    val typedFold = fold(typed)
                    val pairMass = pairs?.filter { fold(it.word).startsWith(typedFold) }?.sumOf { it.probability.toDouble() } ?: 0.0
                    for (t in texts) {
                        val pairShare = if (pairMass > 0) (pairs!!.firstOrNull { it.word.lowercase() == t }?.probability ?: 0f) / pairMass else 0.0
                        if (t == word || t in stripTexts || mass.share(t, typed) >= UNIGRAM_SHARE || pairShare >= PAIR_SHARE) r.relevant++
                    }
                }
            }
        }
        return result
    }

    /** [count] moments at random (fixed seed) over the corpora, with letters typed. */
    fun moments(corpora: List<Corpus>, count: Int, seed: Long = 17): List<Moment> {
        val all = ArrayList<Moment>()
        for (c in corpora) for (s in c.sentences) for ((i, w) in s.withIndex()) {
            for (k in 1 until w.length) if (w[k].isLetter()) {
                all += Moment(s.subList(0, i).joinToString(" "), w.substring(0, k), w, if (i == 0) null else s[i - 1])
            }
        }
        val rnd = Random(seed)
        return List(count) { all[rnd.nextInt(all.size)] }
    }

    /** The moments as small text screens, the keys of [before] and [after] side by side. */
    fun screens(moments: List<Moment>, before: PredictionEngine, after: PredictionEngine): String {
        val sb = StringBuilder()
        for ((i, m) in moments.withIndex()) {
            val strip = before.predict(m.typed, m.previous, 3, atSentenceStart = m.previous == null).suggestions
            val stripAfter = after.predict(m.typed, m.previous, 3, atSentenceStart = m.previous == null).suggestions
            val b = keys(before, m.typed, m.previous, strip)
            val a = keys(after, m.typed, m.previous, stripAfter)
            val k = m.typed.length
            fun line(list: List<String>) = list.sortedBy { it[k] }.joinToString("  ") { "${it[k]} -> $it" }.ifEmpty { "(no words)" }
            sb.append("### ${i + 1}. \"${m.before}${if (m.before.isEmpty()) "" else " "}${m.typed}|\"  (typing \"${m.target}\")\n\n")
            sb.append("    strip:  ${strip.joinToString(" | ") { it.text }}\n")
            sb.append("    before: ${line(b)}\n")
            sb.append("    after:  ${line(a)}\n\n")
        }
        return sb.toString()
    }

    fun format(label: String, results: List<Result>): String {
        val sb = StringBuilder()
        sb.append("== $label\n")
        sb.append("  %-28s %-11s %6s %6s %6s %8s %6s %6s %7s %7s\n".format("text", "typed", "pos", "hit%", "keys", "relevant%", "noise", "wrong%", "strip1%", "strip3%"))
        fun rowLine(name: String, b: String, r: Row) =
            "  %-28s %-11s %6d %6.1f %6.1f %8.1f %6.2f %6.1f %7.1f %7.1f\n".format(name, b, r.positions, r.hitRate, r.keysPer, r.relevantShare, r.noisePer, r.wrongRate, r.top1, r.top3)
        for (res in results) {
            sb.append("  %-28s %-11s %6d   strip: next word first %.1f %%, among the first 3 %.1f %%\n".format(res.corpus.name, "nothing", res.rows[0].positions, res.rows[0].top1, res.rows[0].top3))
            for (b in 1..4) sb.append(rowLine(res.corpus.name, BUCKETS[b - 1], res.rows[b]))
            sb.append("  %-28s saved keystrokes %.1f %% of %d (letters typed first: %.1f %%)\n".format(res.corpus.name, res.savedShare, res.keystrokes, res.savedTypedShare))
        }
        // per text type
        for (kind in results.map { it.corpus.kind }.distinct()) {
            val sum = Array(5) { Row() }
            var keystrokes = 0L
            for (res in results.filter { it.corpus.kind == kind }) { for (b in 0..4) sum[b].add(res.rows[b]); keystrokes += res.keystrokes }
            val all = Result(Corpus("all $kind", kind, emptyList()), sum, keystrokes)
            for (b in 1..4) sb.append(rowLine("ALL $kind", BUCKETS[b - 1], sum[b]))
            sb.append("  %-28s saved keystrokes %.1f %% of %d (letters typed first: %.1f %%)\n".format("ALL $kind", all.savedShare, keystrokes, all.savedTypedShare))
        }
        return sb.toString()
    }
}
