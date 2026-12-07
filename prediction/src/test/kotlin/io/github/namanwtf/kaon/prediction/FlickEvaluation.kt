package io.github.namanwtf.kaon.prediction

import java.io.File

/**
 * Offline measure of the flick-up words on real sentences: for every word of a text, with 0, 1 and 2 of its letters typed,
 * the words the keys would show are asked for, the way the keyboard asks (the previous word of the sentence, or the start
 * of a sentence; the typed letters in the case the text has them).
 *
 *  - hit: the actual word is on its key (the key of its next letter), so a flick there inserts it;
 *  - keys: how many keys show a word;
 *  - no evidence: keys whose word has no pair evidence for the context (it is not a follower of the previous word in the
 *    dictionary's pair table, nor a sentence starter at the start of a sentence): with nothing typed these are the
 *    "random words"; with letters typed the letters themselves are evidence, so there it is only informational;
 *  - wrong: the key the user goes to next (the actual next letter) shows a different word: a hint that misleads;
 *  - strip top on key: the strip's best word (the engine's first next word or first completion) is on its key as the
 *    engine answers. The keyboard then puts it there in any case (KdicFlickPredictor), and so does this measure for the
 *    contextual rule before counting the hits, so the hit and wrong numbers are what the user sees;
 *  - strip right: the strip's best word is the actual word (the same for both rules: a check on the word-pair data).
 */
object FlickEvaluation {
    class Corpus(val name: String, val sentences: List<List<String>>)

    /** The sentences of a test resource (one per line, '#' lines are comments), cut into words (letters and apostrophes). */
    fun load(resource: String): List<List<String>> {
        val text = FlickEvaluation::class.java.classLoader.getResource(resource)?.readText()
            ?: File("src/test/resources/$resource").readText()
        val word = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")
        return text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line -> word.findAll(line).map { it.value }.toList() }
            .filter { it.isNotEmpty() }
    }

    fun play(): List<List<String>> = load("flick_eval_play_en.txt")
    fun chat(): List<List<String>> = load("flick_eval_chat_en.txt")
    fun chat2(): List<List<String>> = load("flick_eval_chat2_en.txt")

    /** The development part of the play (the first 40 % of the lines) and the test part (the rest). */
    fun playDev(): Corpus = play().let { Corpus("play, development part", it.subList(0, it.size * 2 / 5)) }
    fun playTest(): Corpus = play().let { Corpus("play, test part", it.subList(it.size * 2 / 5, it.size)) }
    fun chatTest(): Corpus = Corpus("chat messages", chat())

    /** Written before the curated chat pairs (tools/dicts/curated/en_chat_pairs.txt), by the same authors: not independent. */
    fun chat2Test(): Corpus = Corpus("chat messages, second set", chat2())

    class Numbers {
        var positions = 0
        var hits = 0
        var keys = 0L
        var noEvidence = 0L
        var wrong = 0
        var stripTops = 0
        var stripTopOnKey = 0
        var stripRight = 0
        var sameWordTwice = 0

        val hitRate get() = 100.0 * hits / maxOf(1, positions)
        val keysPerPosition get() = keys.toDouble() / maxOf(1, positions)
        val noEvidencePerPosition get() = noEvidence.toDouble() / maxOf(1, positions)
        val noEvidenceShare get() = 100.0 * noEvidence / maxOf(1L, keys)
        val wrongRate get() = 100.0 * wrong / maxOf(1, positions)
        val stripRate get() = 100.0 * stripTopOnKey / maxOf(1, stripTops)
        val stripRightRate get() = 100.0 * stripRight / maxOf(1, positions)

        override fun toString() = "%5d positions  hit %5.1f %%  keys %4.1f  no evidence %4.1f (%5.1f %% of keys)  wrong %5.1f %%  strip top on key %5.1f %%  strip right %5.1f %%%s".format(
            positions, hitRate, keysPerPosition, noEvidencePerPosition, noEvidenceShare, wrongRate, stripRate, stripRightRate,
            if (sameWordTwice > 0) "  SAME WORD TWICE $sameWordTwice" else "",
        )
    }

    /** The rows of [run]. */
    val ROWS = listOf("nothing typed, sentence start", "nothing typed, after a word", "1 letter typed", "2 letters typed")

    /** Numbers per row of [ROWS]. */
    fun run(engine: PredictionEngine, dict: KdicDictionary, corpus: Corpus, fillEveryKey: Boolean, maxTyped: Int = 2): Array<Numbers> {
        val out = Array(maxTyped + 2) { Numbers() }
        val starters = dict.sentenceStarters().map { it.word }.toHashSet()
        val followers = HashMap<String, Set<String>>()
        for (sentence in corpus.sentences) {
            for ((i, original) in sentence.withIndex()) {
                val word = original.lowercase()
                val previous = if (i == 0) null else sentence[i - 1]
                val evidence = if (previous == null) starters else followers.getOrPut(previous.lowercase()) {
                    dict.followersOf(previous.lowercase()).map { it.word }.toHashSet()
                }
                for (k in 0..maxTyped) {
                    if (word.length <= k || !word[k].isLetter()) continue
                    val typed = original.substring(0, k)
                    val shown = engine.flickWords(typed, previous, atSentenceStart = previous == null, fillEveryKey = fillEveryKey)
                    val n = out[if (k == 0 && previous == null) 0 else k + 1]
                    n.positions++
                    val top = if (k == 0) engine.nextWords(previous, 1).firstOrNull()?.text
                    else engine.predict(typed, previous, 3, atSentenceStart = previous == null).suggestions.firstOrNull { engine.continues(typed, it.text) }?.text
                    val texts = shown.map { it.text.lowercase().replace('\u2019', '\'') }.toMutableList()
                    if (top != null) {
                        n.stripTops++
                        val t = top.lowercase().replace('\u2019', '\'')
                        if (t in texts) n.stripTopOnKey++
                        if (t == word) n.stripRight++
                        // what the keyboard does with the contextual rule: the strip's best word takes its key
                        if (!fillEveryKey && t.length > k && t[k].isLetter() && t !in texts) {
                            texts.removeAll { it[k] == t[k] }
                            texts.add(0, t)
                        }
                    }
                    n.keys += texts.size
                    if (texts.toSet().size != texts.size) n.sameWordTwice++
                    if (word in texts) n.hits++
                    val onLetter = texts.firstOrNull { it.length > k && it[k] == word[k] }
                    if (onLetter != null && onLetter != word) n.wrong++
                    n.noEvidence += texts.count { it !in evidence }
                }
            }
        }
        return out
    }

    /** The numbers of [run] for each corpus: (corpus, 0.1.6 rule, contextual rule). */
    fun format(results: List<Triple<Corpus, Array<Numbers>, Array<Numbers>>>): String {
        val sb = StringBuilder()
        for ((c, old, ctx) in results) {
            sb.append("== ${c.name}: ${c.sentences.size} sentences, ${c.sentences.sumOf { it.size }} words\n")
            for ((label, numbers) in listOf("0.1.6 (fill every key)" to old, "contextual (default)" to ctx)) {
                for ((k, n) in numbers.withIndex()) sb.append("  %-24s %-30s %s\n".format(label, ROWS[k], n))
            }
        }
        return sb.toString()
    }
}
