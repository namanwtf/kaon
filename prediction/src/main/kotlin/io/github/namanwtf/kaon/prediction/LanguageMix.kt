package io.github.namanwtf.kaon.prediction

import java.util.Locale
import java.util.WeakHashMap

/**
 * Tuning of [LanguageMix]. The defaults are what ships; they were chosen on the tuning half of the mixed-language bench
 * (`MixedBench`, docs/MULTILANGUAGE.md), never on its evaluation half.
 */
data class MixConfig(
    /** The chance that a word is in the same language as the word before it (the rest is shared by the other languages). */
    val stay: Float = 0.8f,
    /**
     * The same after a word of the layout's own language, which a person with that layout on screen is most likely to go on
     * writing in. Higher than [stay]: typing one language alone with another switched on then costs almost nothing.
     */
    val leadStay: Float = 0.95f,
    /** At the start of a sentence, the share of the layout's own language (the rest is shared by the others). */
    val leadPrior: Float = 0.75f,
    /** A word a language does not know is scored as a word of this Zipf frequency there (a name, a typo, a number). */
    val unknownZipf: Float = 1.5f,
    /**
     * How much the next-word pairs of a language count when telling which language a word is in: the word's likelihood is
     * `(1 - w) * P(word) + w * P(word | previous word)` where the language has the pair.
     */
    val pairWeight: Float = 0.5f,
    /**
     * A typed word that is a word of another language is only corrected when the correction is more likely than that word by
     * more than this, both judged with the sentence's language so far (log10 scale, as Zipf points); the correction counts as
     * the engine scored it (its edits and the taps), at most as its own frequency.
     */
    val guardMargin: Float = 0.5f,
    /** An automatic correction needs this lead (log10) over the best word another language offers; else both are shown. */
    val leadMargin: Float = 0.5f,
)

/**
 * Typing in several languages at once: the per-language engines' answers merged into one bar, with the language of each word
 * judged from the word itself, the words before it and the languages' next-word pairs (`docs/MULTILANGUAGE.md`).
 *
 * The model is a small hidden Markov model over the languages: a word keeps the language of the word before it with
 * probability [MixConfig.stay] ([MixConfig.leadStay] for the layout's own language); each language gives a word the
 * probability its dictionary gives it (frequency, and the word pair with the previous word where the language has one). [context] runs it over the words before the cursor and says how
 * likely the next word is to be in each language. Every language's suggestions are then put on one scale: the engine's
 * score (Zipf points, edits and pairs included) minus the dictionary's own calibration ([Lang.calibration]: the log10 of all
 * its words' probabilities summed, so a dictionary that counts more than the whole is not favoured) plus the log10 of the
 * language's share. A word several languages offer adds their probabilities. So a frequent word of either language wins,
 * and in a Hinglish sentence the Hinglish words lead.
 *
 * Auto-correct is merged with two rules ([merge]): a typed word that is a word of another language is not turned into this
 * language's word unless the correction is clearly more likely given the sentence ([MixConfig.guardMargin]); and a correction
 * is only made when no other language offers a word close to it ([MixConfig.leadMargin]). English contractions typed without
 * their apostrophe ("dont", "im") are English matters and are not stopped by another language.
 *
 * Immutable and stateless: may be used from any thread. Costs a dictionary lookup or two per language and word.
 */
class LanguageMix(val languages: List<Lang>, val config: MixConfig = MixConfig()) {

    /** One language of the mix: its dictionary and the words the user taught it. The first of [languages] is the layout's. */
    class Lang(val language: String, val dictionary: KdicDictionary, val user: UserDictionary? = null) {
        /** log10 of the summed probability of the dictionary's words (about 0 for a normalised one; Hinglish 0.15). */
        val calibration: Float = calibrationOf(dictionary)
    }

    init {
        require(languages.isNotEmpty()) { "at least one language" }
    }

    val size: Int get() = languages.size

    /**
     * How likely the next word is to be in each language (sums to 1), given [previous] (the words of the sentence before it,
     * oldest first, as typed). [start] is the share at the beginning of the sentence; null gives the layout's language
     * [MixConfig.leadPrior].
     */
    fun context(previous: List<String>, start: FloatArray? = null): FloatArray {
        val n = languages.size
        var alpha = DoubleArray(n) { (start?.getOrNull(it) ?: prior(it)).toDouble() }
        var prev: String? = null
        for (raw in previous) {
            val w = clean(raw)
            if (w.isEmpty() || w.none { it.isLetter() }) {
                prev = null
                continue
            }
            alpha = step(alpha)
            var sum = 0.0
            for (i in 0 until n) {
                alpha[i] *= Math.pow(10.0, emission(i, w, prev).toDouble())
                sum += alpha[i]
            }
            if (sum <= 0.0 || sum.isNaN()) alpha = DoubleArray(n) { prior(it).toDouble() } else for (i in 0 until n) alpha[i] /= sum
            prev = w
        }
        alpha = step(alpha)
        return FloatArray(n) { alpha[it].toFloat() }
    }

    /**
     * The language [word] most likely belongs to (an index into [languages]) after [previous]: the word's own probability in
     * each language weighed by [context]. A word no language knows goes with the sentence.
     */
    fun languageOf(word: String, previous: List<String>, start: FloatArray? = null): Int {
        val pi = context(previous, start)
        val w = clean(word)
        val prev = previous.lastOrNull()?.let { clean(it) }?.takeIf { it.isNotEmpty() }
        var best = 0
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in languages.indices) {
            val s = Math.log10(pi[i].toDouble().coerceAtLeast(1e-9)) + emission(i, w, prev)
            if (s > bestScore + 1e-9) {
                best = i
                bestScore = s
            }
        }
        return best
    }

    /** The index of the most likely language of [pi] (the layout's on a tie). */
    fun likeliest(pi: FloatArray): Int {
        var best = 0
        for (i in 1 until pi.size) if (pi[i] > pi[best] + 1e-6f) best = i
        return best
    }

    /** What is added to a score of language `i` to put it on the common scale, for the shares [pi]. */
    fun offsets(pi: FloatArray): FloatArray =
        FloatArray(languages.size) { (Math.log10(pi[it].toDouble().coerceAtLeast(1e-9)) - languages[it].calibration).toFloat() }

    /**
     * One bar from the languages' [results] for the word typed ([typed], as the user typed it), best first, at most [max].
     *
     * @param results the [PredictionEngine.predict] answer of each language (same order as [languages]); null where a
     *   language had nothing to say. Their texts are without [heads].
     * @param words the word each language was asked about (the typed word without an elided article, "l'h" -> "h" in French)
     * @param heads what goes before each language's words (the elided article: "l'"), usually ""
     * @param pi [context] for this word
     */
    fun merge(
        typed: String, results: List<Prediction?>, words: List<String>, heads: List<String>, pi: FloatArray, max: Int,
    ): Prediction {
        val n = languages.size
        val off = offsets(pi)
        val merged = LinkedHashMap<String, Entry>()
        for (i in 0 until n) {
            val p = results.getOrNull(i) ?: continue
            for (s in p.suggestions) {
                val text = heads[i] + s.text
                val base = if (s.score >= PINNED) zipfOrDefault(i, s.text) else s.score
                add(merged, text, base + off[i], i, s.copy(text = text))
            }
        }

        // the typed word as a word of each language, on the common scale (NaN: not a word there)
        val typedScore = FloatArray(n) { i ->
            val z = zipfOf(i, words[i])
            if (z < 0f) Float.NaN else z + off[i]
        }

        // which language's correction, if any, is made
        var auto: Suggestion? = null
        var autoScore = Float.NEGATIVE_INFINITY
        var autoKey: String? = null
        var contested = false
        for (i in 0 until n) {
            val a = results.getOrNull(i)?.autoCorrect ?: continue
            val text = heads[i] + a.text
            val key = key(text)
            val target = a.text
            val englishRule = isContraction(target, words[i])
            val caseOnly = key(target) == key(words[i])
            val targetPrior = (if (caseOnly) zipfOrDefault(i, words[i]) else zipfOrDefault(i, target)) + off[i]
            // the correction as likely as the engine found it (its edits and the taps count), at most as likely as the word itself
            val targetScore = if (a.score < PINNED) minOf(targetPrior, merged[key]?.score ?: targetPrior) else targetPrior
            // 1. a word of another language is not turned into this language's word unless that is clearly more likely
            var blocked = false
            if (!englishRule) for (m in 0 until n) {
                if (m == i || typedScore[m].isNaN()) continue
                if (caseOnly) {
                    // "hand" stays "hand" in an English sentence, though German writes "Hand"
                    if (displayOf(m, words[m]) == a.text) continue
                    if (typedScore[m] >= targetScore) blocked = true
                } else if (typedScore[m] >= targetScore - config.guardMargin) blocked = true
            }
            if (blocked) continue
            // 2. no other language offers a word close to it (a close call is shown, not made); forced fixes ("cant", "i")
            //    are the language's own rules
            val mine = merged[key]?.score ?: targetPrior
            if (a.score < PINNED) {
                var lost = false
                for ((k, e) in merged) {
                    if (k == key || k == key(typed)) continue
                    if (e.score >= mine || (e.source != i && e.score > mine - config.leadMargin)) {
                        lost = true
                        break
                    }
                }
                if (lost) continue
            }
            if (auto != null && autoKey != key) {
                if (Math.abs(mine - autoScore) < config.leadMargin) contested = true
                if (mine <= autoScore) continue
            }
            auto = a.copy(text = text, score = mine)
            autoScore = mine
            autoKey = key
        }
        if (contested) auto = null

        val out = ArrayList<Suggestion>(max)
        if (auto != null) out += auto
        val typedKey = key(typed)
        for (e in merged.values.sortedByDescending { it.score }) {
            if (out.size >= max) break
            if (e.key == typedKey || e.key == autoKey) continue
            out += e.suggestion.copy(score = e.score)
        }
        val valid = results.any { it?.typedIsValid == true }
        return Prediction(typed, out, auto, valid)
    }

    /** The languages' next-word [results] (or any other list of words for the same place) on one scale, best first, at most [max]. */
    fun mergeWords(results: List<List<Suggestion>>, pi: FloatArray, max: Int): List<Suggestion> {
        val off = offsets(pi)
        val merged = LinkedHashMap<String, Entry>()
        for (i in results.indices) for (s in results[i]) add(merged, s.text, s.score + off[i], i, s)
        return merged.values.sortedByDescending { it.score }.take(max).map { it.suggestion.copy(score = it.score) }
    }

    // ---------------------------------------------------------------------------------------------------------------

    private class Entry(val key: String, var score: Float, var source: Int, var best: Float, var suggestion: Suggestion)

    private fun add(map: LinkedHashMap<String, Entry>, text: String, score: Float, source: Int, s: Suggestion) {
        val k = key(text)
        val e = map[k]
        if (e == null) {
            map[k] = Entry(k, score, source, score, s)
            return
        }
        // a word two languages offer: their probabilities add
        val hi = maxOf(e.score, score)
        val lo = minOf(e.score, score)
        e.score = hi + Math.log10(1.0 + Math.pow(10.0, (lo - hi).toDouble())).toFloat()
        if (score > e.best) {
            e.best = score
            e.source = source
            e.suggestion = s
        }
    }

    private fun prior(i: Int): Float {
        val n = languages.size
        if (n == 1) return 1f
        return if (i == 0) config.leadPrior else (1f - config.leadPrior) / (n - 1)
    }

    private fun step(alpha: DoubleArray): DoubleArray {
        val n = alpha.size
        if (n == 1) return alpha
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val stay = (if (i == 0) config.leadStay else config.stay).toDouble()
            val move = (1.0 - stay) / (n - 1)
            for (j in 0 until n) out[j] += alpha[i] * if (i == j) stay else move
        }
        return out
    }

    /** log10 of the probability language [i] gives the word [w] (lower case) after [prev]. */
    private fun emission(i: Int, w: String, prev: String?): Float {
        val lang = languages[i]
        val z = zipfOf(i, w)
        val uni = if (z >= 0f) z - 9f - lang.calibration else config.unknownZipf - 9f
        if (prev == null || config.pairWeight <= 0f || !lang.dictionary.hasBigrams) return uni
        val d = lang.dictionary
        var pair = 0f
        for (f in d.followersOf(prev.lowercase(d.locale))) if (f.word == w) {
            pair = f.probability
            break
        }
        if (pair <= 0f) return uni
        val mix = (1f - config.pairWeight) * Math.pow(10.0, uni.toDouble()) + config.pairWeight * pair
        return Math.log10(mix).toFloat()
    }

    /** The Zipf frequency of [word] in language [i]'s dictionary, 4 for a word the user taught it, -1 for neither. */
    fun zipfOf(i: Int, word: String): Float {
        val lang = languages[i]
        val d = lang.dictionary
        val w = clean(word).lowercase(d.locale)
        if (w.isEmpty()) return -1f
        val node = d.find(w)
        if (node >= 0) return d.freqAt(node) / 32f
        if (lang.user?.isLearnedWord(w) == true) return LEARNED_ZIPF
        // An elided article or pronoun ("l'homme", "j'ai", "dell'acqua") counts by the word after it.
        val cut = w.indexOfAny(APOSTROPHES)
        if (cut in 1 until w.length - 2) {
            val tail = d.find(w.substring(cut + 1))
            if (tail >= 0) return d.freqAt(tail) / 32f
        }
        return -1f
    }

    private fun zipfOrDefault(i: Int, word: String): Float = zipfOf(i, word).let { if (it < 0f) LEARNED_ZIPF else it }

    private fun displayOf(i: Int, word: String): String? {
        val d = languages[i].dictionary
        val w = clean(word).lowercase(d.locale)
        val node = d.find(w)
        return if (node >= 0) d.displayFormAt(node, w) else null
    }

    companion object {
        private val APOSTROPHES = charArrayOf('\'', '\u2019')
        /** Scores at or above this are the engines' rules (a contraction, a known capital, the user's own correction), not frequencies. */
        private const val PINNED = 50f

        /** How a word the user taught is counted when no dictionary has it. */
        private const val LEARNED_ZIPF = 4f

        private val calibrations = WeakHashMap<KdicDictionary, Float>()

        /** log10 of the summed probability of [dictionary]'s words, worked out once per dictionary (a walk over its words). */
        fun calibrationOf(dictionary: KdicDictionary): Float {
            synchronized(calibrations) { calibrations[dictionary]?.let { return it } }
            var mass = 0.0
            TrieSearch.allWords(dictionary, object : CandidateSink {
                override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
                    mass += Math.pow(10.0, freq / 32.0 - 9.0)
                }
            })
            val c = if (mass > 0.0) Math.log10(mass).toFloat() else 0f
            synchronized(calibrations) { calibrations[dictionary] = c }
            return c
        }

        /** The word as the dictionaries spell it: straight apostrophe, no punctuation around it. */
        internal fun clean(word: String): String =
            word.trim().replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' }.trimEnd('\'')

        private fun key(text: String): String = text.replace('’', '\'').lowercase(Locale.ROOT)

        /** "dont" -> "don't": a contraction of [PredictionEngine.CONTRACTION_FORMS] typed without its apostrophe. */
        private fun isContraction(target: String, typed: String): Boolean {
            val t = key(target)
            return t.indexOf('\'') >= 0 && t.replace("'", "") == key(typed).replace("'", "") && t in PredictionEngine.CONTRACTION_FORMS
        }
    }
}
