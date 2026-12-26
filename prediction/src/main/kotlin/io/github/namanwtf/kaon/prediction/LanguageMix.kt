package io.github.namanwtf.kaon.prediction

import java.util.Locale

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
     * more than this, both judged with the sentence's language so far (log10 scale, as Zipf points); the correction counts
     * one slip ([slipCost]) less than its frequency.
     */
    val guardMargin: Float = 0.5f,
    /** An automatic correction needs this lead (log10) over the best word another language offers; else both are shown. */
    val leadMargin: Float = 0.5f,
    /**
     * What a slip costs a correction in rules 1 and 2 (log10 per unit of [EditCosts]): the correction counts as its frequency
     * and its language's share less this times the fixed cost of the slip that separates it from the typed word (a
     * neighbouring key 0.5, the first letter 1.5 times that, another key 1.2, a letter left out 0.85, ...), the typed word of
     * another language as its frequency and share; so both sides are on one scale, and a likely slip ("jis" for "his") is
     * cheaper than an unlikely one ("yaar" for "year": A is nowhere near E).
     */
    val slipCost: Float = 1.5f,
    /**
     * Rules 1 and 2 also weigh the word pairs: a side whose language has the pair with the previous word ("they were") counts
     * as [emission] does, `(1 - w) * P(word) + w * P(word | previous)`, with this `w`; 0 leaves the pairs out.
     */
    val guardPairWeight: Float = 0.5f,
    /**
     * Languages that join the mix as another language only once the user has typed them (on their own layout): until then
     * they are kept as 0.1.13 kept every other language, their words left alone and nothing more. German: its short words are
     * so often one key from English ones ("auch", "habe", "wird") that mixing it costs an English typist about 6 % of the
     * English one-key fixes (docs/MULTILANGUAGE.md); every other language costs under 2 %.
     */
    val typedFirst: Set<String> = setOf("de"),
    /** How much of [typedFirst]'s typing shows the user writes it: words and word pairs learned in it. */
    val typedEvidence: Int = 10,
    /** Once joined, a [typedFirst] language stays with this much (less than [typedEvidence]: forgetting a word or two keeps it). */
    val typedKeep: Int = 5,
)

/**
 * Typing in several languages at once: the per-language engines' answers merged into one bar, with the language of each word
 * judged from the word itself, the words before it and the languages' next-word pairs (`docs/MULTILANGUAGE.md`).
 *
 * The model is a small hidden Markov model over the languages: a word keeps the language of the word before it with
 * probability [MixConfig.stay] ([MixConfig.leadStay] for the layout's own language); each language gives a word the
 * probability its dictionary gives it (frequency, and the word pair with the previous word where the language has one).
 * [context] runs it over the words before the cursor and says how likely the next word is to be in each language. Every
 * language's suggestions are then put on one scale: the engine's score (Zipf points, edits and pairs included) minus the
 * dictionary's own calibration ([Lang.calibration]: the log10 of all its words' probabilities summed, so a dictionary that
 * counts more than the whole is not favoured) plus the log10 of the language's share. A word several languages offer adds
 * their probabilities. So a frequent word of either language wins, and in a Hinglish sentence the Hinglish words lead.
 *
 * Auto-correct is merged with rules ([merge]), each comparing like with like: the frequency of a word plus the log10 of its
 * language's share in the sentence and what its pair with the word before adds ([MixConfig.guardPairWeight]), a correction
 * counting one slip ([MixConfig.slipCost]) less. Rule 1: a typed word that is a
 * word of another language is not turned into this language's word unless the correction is more likely by
 * [MixConfig.guardMargin]. Rule 2: a correction is only made when no other language offers a word within
 * [MixConfig.leadMargin] of it; else both are shown. A word the user taught any language of the mix is never corrected, except
 * by a correction the user taught. English contractions typed without their apostrophe ("dont", "im") are left to the
 * English rule only on an English layout; on another layout ("dont" in French, "im" in German) they are that layout's words.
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
    fun languageOf(word: String, previous: List<String>, start: FloatArray? = null): Int =
        languageOf(word, previous.lastOrNull(), context(previous, start))

    /** [languageOf] with the shares [pi] the words before it give ([context]) already worked out, and [previous] the last of them. */
    fun languageOf(word: String, previous: String?, pi: FloatArray): Int {
        val w = clean(word)
        val prev = previous?.let { clean(it) }?.takeIf { it.isNotEmpty() && it.any { c -> c.isLetter() } }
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
     * @param neighbours the keys next to each other on the layout typed on (which slips are likely); [KeyNeighbours.NONE]: every
     *   other key counts as far
     * @param previous the word before as each language reads it (French "l'homme" -> "homme"), for the word pairs of rules 1
     *   and 2; empty, or null for a language, at the start of a sentence
     */
    fun merge(
        typed: String, results: List<Prediction?>, words: List<String>, heads: List<String>, pi: FloatArray, max: Int,
        neighbours: KeyNeighbours = KeyNeighbours.NONE, previous: List<String?> = emptyList(),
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
        if (results.none { it?.autoCorrect != null }) return bar(typed, merged, null, null, results, max)
        val typedZipf = FloatArray(n) { i -> zipfOf(i, words[i]) }
        val typedScore = FloatArray(n) { i -> if (typedZipf[i] < 0f) Float.NaN else typedZipf[i] + off[i] }

        // the word before, in each language's case ([pairBoost]), and rule 1's view of the typed word: as above, with its pair
        // with the word before ([MixConfig.guardPairWeight]); only worked out when some language proposes a correction
        val prev = Array(n) { i ->
            previous.getOrNull(i)?.let { clean(it) }?.takeIf { it.isNotEmpty() && it.any { c -> c.isLetter() } }
                ?.let { if (config.guardPairWeight > 0f && languages[i].dictionary.hasBigrams) it.lowercase(languages[i].dictionary.locale) else null }
        }
        val typedGuard = FloatArray(n) { i -> if (typedScore[i].isNaN()) Float.NaN else typedScore[i] + pairBoost(i, words[i], typedZipf[i], prev[i]) }

        // a word the user taught any language of the mix is theirs: only their own correction pairs change it (as one engine does)
        val learned = learnedByAny(words)

        // which language's correction, if any, is made
        val typedKey = key(typed)
        var auto: Suggestion? = null
        var autoScore = Float.NEGATIVE_INFINITY
        var autoKey: String? = null
        var contested = false
        for (i in 0 until n) {
            val a = results.getOrNull(i)?.autoCorrect ?: continue
            // (only the pair the user taught: [Suggestion.fromUser] alone also marks a dictionary word the user picked or typed,
            // which the engine boosts; that is no reason to change a word the user taught)
            if (learned && !isUsersOwnPair(a)) continue
            val text = heads[i] + a.text
            val key = key(text)
            val target = a.text
            // English contractions ("dont" -> "don't") are the layout's own rule when English is the layout, as with one language;
            // on another layout English's "dont" is a word like any other (French "dont", German "im")
            val contraction = isContraction(target, words[i])
            val englishRule = i == 0 && contraction
            // ... and is never made of a word of the layout's language or another one of the mix (0.1.13 left it alone there)
            if (contraction && i != 0 && (0 until n).any { m -> m != i && !typedScore[m].isNaN() }) continue
            val caseOnly = key(target) == key(words[i])
            // 0. an accent the user typed stays when the word as typed is a word of another language of the mix: with Spanish
            //    and French on, "qué", "sí", "tú" are not French "que", "si", "tu" (the accent took a long press, it is no slip)
            if (!caseOnly && dropsTypedAccent(words[i], target, languages[i].dictionary.locale) &&
                (0 until n).any { m -> m != i && !typedScore[m].isNaN() }
            ) continue
            val targetPrior = (if (caseOnly) zipfOrDefault(i, words[i]) else zipfOrDefault(i, target)) + off[i]
            // the correction on the typed word's scale: its frequency and share, less the slip that makes the typed word of it
            val targetScore = if (caseOnly) targetPrior else targetPrior - config.slipCost * slipUnits(i, words[i], target, neighbours)
            val targetGuard = if (caseOnly) targetScore else targetScore + pairBoost(i, target, zipfOf(i, target), prev[i])
            // 1. a word of another language is not turned into this language's word unless that is clearly more likely
            var blocked = false
            if (!englishRule) for (m in 0 until n) {
                if (m == i || typedScore[m].isNaN()) continue
                if (caseOnly) {
                    // "hand" stays "hand" in an English sentence, though German writes "Hand"
                    if (displayOf(m, words[m]) == a.text) continue
                    if (typedScore[m] >= targetScore) blocked = true
                } else if (typedGuard[m] >= targetGuard - config.guardMargin) blocked = true
            }
            if (blocked) continue
            // 2. no other language offers a word close to it (a close call is shown, not made), on the scale of rule 1: the
            //    other language's words as its engine scored them (their own edits and pairs count) against the correction's
            //    frequency, share and pair with the word before, less one slip ("they wege": "were", not German "wegen").
            //    Forced fixes ("cant", "i") are the language's own rules
            val mine = merged[key]?.score ?: targetPrior
            if (a.score < PINNED) {
                var lost = false
                for ((k, e) in merged) {
                    if (k == key || k == typedKey) continue
                    if (e.source != i && e.score > targetGuard - config.leadMargin) {
                        lost = true
                        break
                    }
                }
                if (lost) continue
            }
            if (auto != null && autoKey != key) {
                if (Math.abs(targetGuard - autoScore) < config.leadMargin) contested = true
                if (targetGuard <= autoScore) continue
            }
            auto = a.copy(text = text, score = mine)
            autoScore = targetGuard
            autoKey = key
        }
        if (contested) auto = null
        return bar(typed, merged, auto, autoKey, results, max)
    }

    /** The bar: the correction made ([auto], if any) first, then the merged words best first, the typed word left out. */
    private fun bar(
        typed: String, merged: LinkedHashMap<String, Entry>, auto: Suggestion?, autoKey: String?, results: List<Prediction?>, max: Int,
    ): Prediction {
        val typedKey = key(typed)
        val out = ArrayList<Suggestion>(max)
        if (auto != null) out += auto
        for (e in merged.values.sortedByDescending { it.score }) {
            if (out.size >= max) break
            if (e.key == typedKey || e.key == autoKey) continue
            out += e.suggestion.copy(score = e.score)
        }
        val valid = results.any { it?.typedIsValid == true }
        return Prediction(typed, out, auto, valid)
    }

    /**
     * What the pair of [word] (its frequency [z], [zipfOf]) with [previous] (already in the language's lower case; null when
     * the language has no pairs or there is no word before) adds to its log10 probability in language [i]
     * ([MixConfig.guardPairWeight]): 0 without a pair, never below 0.
     */
    private fun pairBoost(i: Int, word: String, z: Float, previous: String?): Float {
        val w = config.guardPairWeight
        if (previous == null || z < 0f) return 0f
        val d = languages[i].dictionary
        val pair = d.pairProbability(previous, clean(word).lowercase(d.locale))
        if (pair <= 0f) return 0f
        val uni = Math.pow(10.0, (z - 9f).toDouble())
        return (Math.log10((1 - w) * uni + w * pair) - Math.log10(uni)).toFloat().coerceAtLeast(0f)
    }

    /**
     * The fixed cost ([EditCosts], the units of the engine's edit costs) of the slip that turns [target] into [typed] in
     * language [i]: one edit by its kind, two or more as two likely slips. The taps and the engine's score do not count.
     */
    private fun slipUnits(i: Int, typed: String, target: String, neighbours: KeyNeighbours): Float {
        val locale = languages[i].dictionary.locale
        val t = typed.lowercase(locale)
        val w = target.lowercase(locale)
        return when (Slips.classify(t, w, neighbours)) {
            SlipKind.SAME_WORD -> SLIP_COSTS.accent
            SlipKind.APOSTROPHE -> SLIP_COSTS.apostropheMissing
            SlipKind.TRANSPOSITION -> SLIP_COSTS.transposition
            SlipKind.ADJACENT_KEY -> SLIP_COSTS.adjacentSubstitution
            SlipKind.DOUBLED -> SLIP_COSTS.doubledLetter
            SlipKind.MISSING_LETTER -> SLIP_COSTS.missingLetter
            SlipKind.EXTRA_LETTER -> SLIP_COSTS.extraLetter
            SlipKind.SUBSTITUTION -> if (t.isNotEmpty() && w.isNotEmpty() && t[0] != w[0]) {
                (if (neighbours.areNeighbours(t[0], w[0])) SLIP_COSTS.adjacentSubstitution else SLIP_COSTS.substitution) * SLIP_COSTS.firstLetterFactor
            } else {
                SLIP_COSTS.substitution
            }
            SlipKind.OTHER -> 2 * SLIP_COSTS.adjacentSubstitution
        }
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
        val pair = d.pairProbability(prev.lowercase(d.locale), w.lowercase(d.locale))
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

    /**
     * True if the user taught some language of the mix its word of [words] (each language's form of the typed word, as for
     * [merge]) as a word of their own: [merge] then makes no correction but the user's own pairs.
     */
    fun learnedByAny(words: List<String>): Boolean =
        languages.indices.any { i -> languages[i].user?.let { u -> isLearned(u, languages[i].dictionary, words.getOrElse(i) { "" }) } == true }

    /** True if [word] is a word of language [i]'s dictionary (learned words do not count). */
    fun inDictionary(i: Int, word: String): Boolean {
        val d = languages[i].dictionary
        val w = clean(word).lowercase(d.locale)
        return w.isNotEmpty() && d.find(w) >= 0
    }

    /** Whether [word] is one the user taught [user] (and not a word of [dictionary]), as one engine asks. */
    private fun isLearned(user: UserDictionary, dictionary: KdicDictionary, word: String): Boolean {
        val w = clean(word).lowercase(dictionary.locale)
        return w.isNotEmpty() && !dictionary.contains(w) && user.isLearnedWord(w)
    }

    private fun zipfOrDefault(i: Int, word: String): Float = zipfOf(i, word).let { if (it < 0f) LEARNED_ZIPF else it }

    private fun displayOf(i: Int, word: String): String? {
        val d = languages[i].dictionary
        val w = clean(word).lowercase(d.locale)
        val node = d.find(w)
        return if (node >= 0) d.displayFormAt(node, w) else null
    }

    companion object {
        /**
         * True for a correction the user taught (their own pair: [PredictionEngine.withHabits] scores it above everything), not
         * for a dictionary word they once picked, which the engine also marks [Suggestion.fromUser].
         */
        fun isUsersOwnPair(s: Suggestion): Boolean = s.fromUser && s.score == Float.MAX_VALUE

        private val APOSTROPHES = charArrayOf('\'', '\u2019')

        /** The fixed cost of each kind of slip: the engine's own table ([EditCosts]), without the taps. */
        private val SLIP_COSTS = EditCosts()
        /**
         * Scores at or above this are the engines' rules (a contraction, a known capital, the user's own correction: the engine
         * gives them 100 or more), not frequencies; such an entry is put on the common scale by its word's frequency instead.
         * Not tuned: any value between the highest frequency score (about 8) and 100 gives the same answers.
         */
        private const val PINNED = 50f

        /**
         * How a word the user taught is counted when no dictionary has it: Zipf 4, a word of moderate use (about one in 100 000
         * words), the level a learned word is offered at by one engine. Not tuned on the bench (its text has no learned words).
         */
        private const val LEARNED_ZIPF = 4f

        /** By dictionary file (language, word count, size), so a dictionary read again after a release is not walked again. */
        private val calibrations = HashMap<String, Float>()

        /** log10 of the summed probability of [dictionary]'s words, worked out once per dictionary file and version (a walk over its words). */
        fun calibrationOf(dictionary: KdicDictionary): Float {
            // the same file read again (after a release) has the same id; another version of it, another checksum
            val id = dictionary.language + "/" + dictionary.byteSize + "/" + dictionary.checksum
            synchronized(calibrations) { calibrations[id]?.let { return it } }
            var mass = 0.0
            TrieSearch.allWords(dictionary, object : CandidateSink {
                override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
                    mass += Math.pow(10.0, freq / 32.0 - 9.0)
                }
            })
            val c = if (mass > 0.0) Math.log10(mass).toFloat() else 0f
            synchronized(calibrations) { calibrations[id] = c }
            return c
        }

        /** The word as the dictionaries spell it: straight apostrophe, no punctuation around it. */
        internal fun clean(word: String): String =
            word.trim().replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' }.trimEnd('\'')

        private fun key(text: String): String = text.replace('’', '\'').lowercase(Locale.ROOT)

        /**
         * True if [target] is [typed] with an accent the user typed taken away or changed ("qué" -> "que", "è" -> "é"), and
         * nothing else changed: the same letters once accents are folded.
         */
        internal fun dropsTypedAccent(typed: String, target: String, locale: Locale): Boolean {
            val t = typed.lowercase(locale)
            val w = target.lowercase(locale)
            if (t.length != w.length || t == w) return false
            var dropped = false
            for (k in t.indices) {
                val a = t[k]
                val b = w[k]
                if (a == b) continue
                if (Folding.fold(a) != Folding.fold(b)) return false
                if (a != Folding.fold(a)) dropped = true
            }
            return dropped
        }

        /** "dont" -> "don't": a contraction of [PredictionEngine.CONTRACTION_FORMS] typed without its apostrophe. */
        private fun isContraction(target: String, typed: String): Boolean {
            val t = key(target)
            return t.indexOf('\'') >= 0 && t.replace("'", "") == key(typed).replace("'", "") && t in PredictionEngine.CONTRACTION_FORMS
        }
    }
}
