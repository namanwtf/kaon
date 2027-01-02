package io.github.namanwtf.kaon.prediction

import java.text.Normalizer
import java.util.Locale

/** What a suggestion is. */
enum class SuggestionKind { COMPLETION, CORRECTION, NEXT_WORD }

/**
 * One entry for the suggestion strip.
 *
 * @property text what to insert, already in the right case ("Paris", "I'm", "THE" for typed "TEH").
 * @property score internal ranking score (higher is better); only meaningful for comparing within one result.
 * @property fromUser true when the word comes from (or was boosted by) the user's learned dictionary.
 */
data class Suggestion(
    val text: String,
    val score: Float,
    val kind: SuggestionKind,
    val fromUser: Boolean = false,
)

/**
 * Result of [PredictionEngine.predict].
 *
 * @property typed the word as typed.
 * @property suggestions best first, never contains [typed] itself. If [autoCorrect] is not null it is `suggestions[0]`.
 * @property autoCorrect the replacement to apply automatically when the user ends the word (space, punctuation), or
 *   null if the typed word should be left alone.
 * @property typedIsValid true if the typed word is a word of an active dictionary or the user dictionary.
 */
data class Prediction(
    val typed: String,
    val suggestions: List<Suggestion>,
    val autoCorrect: Suggestion?,
    val typedIsValid: Boolean,
)

/** Tuning of the ranking and of the auto-correct rule. The defaults are what ships. */
data class PredictionConfig(
    val costs: EditCosts = EditCosts(),
    /** Zipf-scale points lost per unit of edit cost (1.0 = one clear mistake = roughly a 80x less likely word). */
    val costWeight: Float = 2.4f,
    /** Zipf points lost per letter a completion adds beyond what was typed. */
    val completionPenalty: Float = 0.15f,
    /** Zipf points lost by words of the 2nd, 3rd... active dictionary relative to the first. */
    val secondaryDictionaryPenalty: Float = 0.25f,
    /** Never suggest words flagged offensive (they are still accepted when typed in full). */
    val suppressOffensive: Boolean = true,
    val candidatesPerDictionary: Int = 24,
    /** Master switch for [Prediction.autoCorrect]. */
    val autoCorrect: Boolean = true,
    /** A typed word that is in a dictionary with at least this Zipf frequency is never auto-corrected. */
    val validWordProtectZipf: Float = 3.4f,
    /** Auto-correct only into words at least this frequent. */
    val autoCorrectMinZipf: Float = 3.8f,
    /** Auto-correct only if the best candidate beats the runner-up by this many score points. */
    val autoCorrectMargin: Float = 1.0f,
    /** A rare valid typed word is only replaced by a word at least this much more frequent. */
    val rareValidMargin: Float = 3.0f,
    /** Re-capitalise typed words the dictionary spells with capitals ("i" -> "I", "paris" -> "Paris", "ok" -> "OK"). */
    val fixKnownCapitalisation: Boolean = true,
    /** Bonus scale for words that follow the previous word in the bigram table. */
    val bigramBonus: Float = 2.0f,
    /**
     * With a next-word model ("Better suggestions", [KdlmModel]): the share of the model in the probability of a word after the
     * words before it, the rest being the dictionary's word pairs (or sentence starters), which also know chat.
     */
    val modelWeight: Float = 0.8f,
    /** With a next-word model: the bonus of a word as likely as 1 in 1 ([bigramBonus] for the model's probability). */
    val modelBonus: Float = 2.0f,
    /** With a next-word model: the bonus per halving of the probability ([bigramBonus]'s 0.3). */
    val modelSlope: Float = 0.3f,
    /** With a next-word model: [modelWeight] for completions and corrections (the words being typed). */
    val modelCompletionWeight: Float = 0.8f,
    /**
     * With a next-word model: a word being typed keeps the bonus its built-in pair gave without the model when that is larger
     * (the model's text is formal; the built-in pairs also know chat). On by default: without it English chat completions
     * after two letters lost half a point with a model (docs/PREDICTION_PACKS.md); the tuning text gains or ties in every language.
     */
    val modelKeepsPairBonus: Boolean = true,
    /** Score bonus for a contraction whose only difference from the typed word is the apostrophe ("im" -> "I'm"). */
    val contractionBonus: Float = 1.5f,
    /**
     * The guards added in 0.1.6 (see [Slips]): in a short word only a likely slip is fixed automatically, and a correction that
     * is not a likely slip needs a clearer lead. False gives the behaviour of 0.1.5 (the corpus test compares both). They need
     * the key neighbours of the layout; without them ([KeyNeighbours.NONE]) they do nothing.
     */
    val slipGuards: Boolean = true,
    /** Typed words of up to this many letters are "short" for the guard above. */
    val shortWordMaxLetters: Int = 4,
    /** A short word is only auto-corrected into a word at least this frequent (Zipf scale). */
    val shortWordMinZipf: Float = 4.5f,
    /** Lead over the runner-up that an automatic correction needs when it is a likely slip. */
    val slipMargin: Float = 0.7f,
    /** Lead needed when the correction is not a likely slip (a missing or extra letter, a far-away key): longer words only. */
    val unlikelySlipMargin: Float = 1.0f,
    /** Honour the corrections the user undid ([UserDictionary.isReverted]). False: they are made again, as in 0.1.5. */
    val honourReverted: Boolean = true,
    /** Lead needed when the only difference is the apostrophe of a contraction in [PredictionEngine.CONTRACTION_FORMS] and the typed word is not a word ("dont"). */
    val contractionMargin: Float = 0.3f,
    /**
     * A typed word that is a word of one of the user's other languages is only auto-corrected into a word that is more frequent
     * than it by more than this (Zipf scale): "teh" (a rare word elsewhere) still becomes "the", a frequent foreign word does not.
     */
    val otherLanguageMargin: Float = 0.5f,
    /**
     * Contextual flick-up words ([PredictionEngine.flickWords]): the share of the next-word estimate given to the dictionary's
     * word pairs (or sentence starters) when it has some for the context; the rest goes to the user's own pairs and to plain
     * word frequency. Calibrated on the development half of the evaluation text (see `FlickEvaluationTest`).
     */
    val flickPairWeight: Float = 0.6f,
    /** The user's own pairs get `weight / (weight + this)` of the estimate (at most [flickUserPairMax]): two uses already count. */
    val flickUserPairPrior: Float = 2f,
    val flickUserPairMax: Float = 0.7f,
    /**
     * With nothing typed after a word, a key shows a word only if the estimated probability that it is the next word is at
     * least this. Set low, so most keys that the word pairs speak for get a word and the keys help build the sentence (the
     * owner's wish): on the development text a shown word in the 0.56-1 % band is still right 29 % of the times the user goes
     * to its key (33 % for 1.8-3.2 %), while the keys without pair evidence stay empty whatever this is (FlickEvaluationTest,
     * FlickTuning). 0.1.7 before this: 1.8 %, about 5.4 keys after a word instead of 8.1, with 3 points fewer hits.
     */
    val flickMinNext: Float = 0.006f,
    /**
     * The same at the start of a sentence, where nothing narrows the choice and the first words of messages are spread thinly:
     * with [flickPairWeight] 0.6 a starter shows if its share of the starters' weight is at least 0.67 %: the first 26 of the
     * hand-ordered list of 64 (weighted 0.5 x 0.9^rank, at least 0.01, see tools/dicts), about 16 keys with one word per
     * letter, so a letter without a common first word stays empty.
     */
    val flickMinStart: Float = 0.004f,
    /**
     * With nothing typed and the keys topped up ([PredictionEngine.flickWords] with `topUp`: the languages whose tables are
     * built from news, Wikipedia and parliament text, with the setting on), a word of the dictionary's pairs or sentence
     * starters goes on a key only if the table gives it at least this probability (its own count over all the words seen after
     * the previous word, as stored), so a pair seen a few times in the text of one subject does not own a key; the key then
     * shows that letter's frequent word, as in 0.1.16. 0 = every pair, as before. On the held-out Common Voice samples of
     * the 29 languages (keys after a word): 0 hits 26.0 % of next words, 2 % 24.5, 5 % 22.4, 10 % 20.7; 2 % costs 1.4 points
     * and leaves out the long tail (a word that follows the previous one less than once in 50).
     */
    val flickMinTablePair: Float = 0.02f,
    /**
     * With 1 letter typed, a key shows a word only if the estimated probability that it is the word being typed (its share of
     * all the ways the prefix can go on, given the previous word: [contextualFlickWords]) is at least this. The keys are for
     * likely completions, not for every word the letter could start (the owner on 0.1.7: "not that relevant while I am
     * typing"): fewer, surer words. Chosen on the development text (the first 40 % of the play and the first chat set) from
     * 0.1 % to 8 %; on the held-out text (FlickReplayTest, tools/dicts/README.md) 4 % halves the keys that show a different
     * word than the one being typed (play: 49.6 % to 25.1 %) for 7 points of hits (47.9 % to 40.5 %), and about 2 keys
     * show a word instead of 7. 0.1.7: 0.1 % for any number of letters.
     */
    val flickMinTyped: Float = 0.04f,
    /** [flickMinTyped] with 2 or more letters typed: the choice is narrower, a word needs a little less. */
    val flickMinTypedMore: Float = 0.03f,
    /**
     * A language without any word pairs or sentence starters fills the keys with nothing typed from its most frequent words
     * (one per letter), but only words at least this frequent on the Zipf scale (about the 100 most frequent words of a
     * language: its function words), so not the long tail 0.1.6 showed.
     */
    val flickFallbackZipf: Float = 6.2f,
    /** Largest total edit cost searched for a typed word of 3-5 letters. */
    val budgetShort: Float = 1.55f,
    /** ... 6-8 letters. */
    val budgetMedium: Float = 2.05f,
    /** ... 9 or more letters. */
    val budgetLong: Float = 2.05f,
    /**
     * Spatial auto-correct ([TouchEvidence]): how much a tap's likelihood ratio between two keys counts against a ratio of word
     * frequencies (1 = exactly as much, as Bayes has it). Chosen on the bench's tuning split (`docs/AUTOCORRECT.md`).
     */
    val spatialWeight: Float = 1.0f,
    /** The least a letter typed by a known tap costs when read as another letter ([SpatialCosts.minCost]). */
    val spatialMinCost: Float = 0.05f,
    /** The most it costs ([SpatialCosts.maxCost]): no more than any wrong letter costs without a tap. */
    val spatialMaxCost: Float = 1.2f,
    /** [EditCosts.firstLetterFactor] for a first letter whose tap is known. */
    val spatialFirstLetterFactor: Float = 1.5f,
    /**
     * A correction whose changed letters were all tapped close to the keys they become costs at most this (spatial costs
     * summed): then a two-letter word may be corrected, the word may be as rare as [spatialSureMinZipf], and the careful guards
     * count it as a likely slip. Never for a word of any enabled language. 0.1 is a tap within about a tenth of a key of the
     * edge it shares with that key (with the default spread); 0 turns this off.
     */
    val spatialSureCost: Float = 0.1f,
    /** The least frequent word (Zipf scale) such a sure correction may give; others keep [autoCorrectMinZipf]. */
    val spatialSureMinZipf: Float = 2.5f,
    /** "Catch slips when typing quickly" ([predict] with strong = true): how sure a correction must be. */
    val strong: StrongCorrection = StrongCorrection(),
    /** "More slips caught when typing in a hurry" ([predict] with hurried = true): how sure a correction must be. */
    val hurried: HurriedCorrection = HurriedCorrection(),
) {
    /** The costs of [TrieSearch.fuzzy] for letters with a known tap, made once per configuration. */
    val spatialCosts: SpatialCosts = SpatialCosts(
        spatialWeight / (Math.log(10.0).toFloat() * costWeight), spatialMinCost, spatialMaxCost, spatialFirstLetterFactor,
    )

    /** Largest total edit cost allowed for a typed word of [length] letters. */
    fun fuzzyBudget(length: Int): Float = when {
        length <= 1 -> 0f
        length == 2 -> 0.65f
        length == 3 -> minOf(1.05f, budgetShort)
        length <= 5 -> budgetShort
        length <= 8 -> budgetMedium
        else -> budgetLong
    }

    /** Largest edit cost for which a correction may be applied automatically. */
    fun autoCorrectBudget(length: Int): Float = when {
        length <= 2 -> 0f
        length == 3 -> 0.75f
        length <= 7 -> 1.25f
        else -> 1.6f
    }
}

/**
 * The prediction and auto-correct engine: completions, typo correction, next-word prediction, capitalisation and
 * contractions across the user's active languages, plus what the [UserDictionary] has learned.
 *
 * The first dictionary is the primary language. A typed word that is valid in ANY active dictionary or learned by the
 * user is never auto-corrected, so bilingual typing is not "fixed" into the other language.
 *
 * The engine keeps no state between calls (dictionaries are immutable and [UserDictionary] is synchronized), so one
 * instance can be used from several threads. A call takes about 0.3 ms typically and about 1 ms at the 95th
 * percentile on a desktop JVM (see `SpeedTest`).
 *
 * @param neighbours key neighbours of the current layout ([neighbours] builds them from key centres); with
 *   [KeyNeighbours.NONE] every substitution costs the same.
 */
class PredictionEngine(
    private val dictionaries: List<KdicDictionary>,
    private val user: UserDictionary? = null,
    private val neighbours: KeyNeighbours = KeyNeighbours.NONE,
    val config: PredictionConfig = PredictionConfig(),
    /** Words typed lately (memory only); null for none. See [SessionBoost]. */
    private val session: SessionBoost? = null,
    /**
     * Dictionaries of the user's other enabled languages. They are never searched and never suggest anything: they only say
     * that a typed word is a real word somewhere, so it is not "corrected" into the main language ([isValidWord], and the
     * auto-correct rule). Looking a word up costs a few microseconds each.
     */
    private val otherLanguages: List<KdicDictionary> = emptyList(),
    /**
     * Dictionaries of the user's other enabled languages that are consulted for one thing only: a word that is real in one of
     * them is never corrected because its taps look sure ([PredictionConfig.spatialSureCost]). Nothing else changes with
     * them (the engine of plain auto-correct keeps its 0.1.5 rules); [otherLanguages] count for this too.
     */
    private val spatialGuards: List<KdicDictionary> = emptyList(),
    /**
     * The "Better suggestions" download of the main dictionary's language ([KdlmModel]), or null: without it everything is as
     * before. With it the words between words and the bonus of a completion after the words before it come from the model
     * mixed with the dictionary's pairs ([PredictionConfig.modelWeight]); the words before are given as `context`.
     */
    private val model: KdlmModel? = null,
) : Predictor {

    init {
        require(dictionaries.isNotEmpty()) { "at least one dictionary is required" }
    }

    private val englishDictionary: KdicDictionary? = dictionaries.firstOrNull { it.language.startsWith("en") }

    /** [model] when it is of the main dictionary's language. */
    private val lm: KdlmModel? = model?.takeIf { it.language == dictionaries[0].language }

    /** True when a next-word model is in use ([model]). */
    val hasModel: Boolean get() = lm != null

    /**
     * The model's context: the words before in the sentence ([context], oldest first, as typed) when the caller knows them;
     * else [previous] alone, whose own word before is unknown (null: the start of a sentence).
     */
    private fun modelContext(m: KdlmModel, previous: String?, context: List<String>?): KdlmModel.Context {
        val locale = dictionaries[0].locale
        if (context != null) {
            val words = context.takeLast(2).map { normalisePrevious(nfc(it)).lowercase(locale) }.filter { it.isNotEmpty() }
            return m.context(words)
        }
        return if (previous == null) m.context(emptyList()) else m.context(listOf(previous.lowercase(locale)), knownStart = false)
    }

    /** The probability of [word] after the words before it, the model mixed with the dictionary's pair (or starter) [pair]. */
    private fun mixed(m: KdlmModel, ctx: KdlmModel.Context, word: String, pair: Float): Float =
        config.modelWeight * m.probability(ctx, word) + (1f - config.modelWeight) * pair

    private fun modelBonus(p: Float): Float = if (p <= 0f) 0f else maxOf(0f, config.modelBonus + config.modelSlope * log2(p))

    /** True if [word] is valid in any active dictionary or has been learned by the user. */
    fun isValidWord(word: String): Boolean {
        if (word.isEmpty()) return false
        val w = nfc(word)
        for (d in dictionaries) if (d.contains(w.lowercase(d.locale))) return true
        for (d in otherLanguages) if (d.contains(w.lowercase(d.locale))) return true
        return user?.isLearnedWord(w) == true
    }

    override fun suggest(prefix: String, previousWord: String?, max: Int): List<String> =
        predict(prefix, previousWord, max).suggestions.map { it.text }

    /**
     * Suggestions and the auto-correct decision for [typed].
     *
     * @param typed the word being typed (letters and apostrophes; anything else yields no suggestions)
     * @param previousWord the previous word in the sentence, or null at the start of a sentence
     * @param max number of suggestions wanted
     * @param atSentenceStart true if [typed] starts a sentence: allows auto-correcting capitalised words, which are
     *   otherwise assumed to be names and left alone
     */
    fun predict(typed: String, previousWord: String? = null, max: Int = 3, atSentenceStart: Boolean = false): Prediction =
        predict(typed, previousWord, max, atSentenceStart, null, 0)

    /**
     * [predict] with where each letter was tapped: [taps] from index [tapOffset] on covers [typed] letter by letter (the part of
     * a word after an elided article starts later). Letters with a known tap are judged by where the finger landed
     * ([TouchEvidence]); evidence that does not spell [typed] is not used at all. Null is exactly [predict] without it.
     */
    fun predict(
        typed: String, previousWord: String?, max: Int, atSentenceStart: Boolean, taps: TouchEvidence?, tapOffset: Int,
        context: List<String>? = null,
        strong: Boolean = false, strongSpace: Boolean = false, hurried: Boolean = false,
    ): Prediction {
        // dictionaries hold composed (NFC) text: "e" + combining acute must find "\u00e9"
        val composed = nfc(typed)
        // the dictionaries spell "don't" with the straight apostrophe; a word typed with the curly one (from the symbols page, or
        // by the app's own keyboard layer) is the same word: look it up straight, give the answers back curly
        val curly = composed.indexOf('\u2019') >= 0 && composed.indexOf('\'') < 0
        val lookedUp = if (curly) composed.replace('\u2019', '\'') else composed
        var p = predictComposed(lookedUp, previousWord?.let { nfc(it) }, max, atSentenceStart, taps, tapOffset, context, strong, strongSpace, hurried)
        if (curly) p = p.withCurlyApostrophes()
        return if (composed == typed) p else p.copy(typed = typed)
    }

    private fun Prediction.withCurlyApostrophes(): Prediction {
        fun Suggestion.curly() = if (text.indexOf('\'') < 0) this else copy(text = text.replace('\'', '\u2019'))
        return copy(suggestions = suggestions.map { it.curly() }, autoCorrect = autoCorrect?.curly())
    }

    private fun predictComposed(
        typed: String, previousWord: String?, max: Int, atSentenceStart: Boolean, taps: TouchEvidence? = null, tapOffset: Int = 0,
        context: List<String>? = null,
        strong: Boolean = false, strongSpace: Boolean = false, hurried: Boolean = false,
    ): Prediction {
        if (max <= 0) return Prediction(typed, emptyList(), null, isValidWord(typed))
        if (typed.isEmpty()) return Prediction(typed, nextWords(previousWord, max, context = context), null, true)
        if (!isWordLike(typed)) return Prediction(typed, emptyList(), null, false)

        val style = CaseStyle.of(typed)
        val prevKey = previousWord?.takeIf { it.isNotBlank() }?.let { normalisePrevious(it) }

        // ---- candidates from every dictionary --------------------------------------------------------------------
        val cands = HashMap<String, Cand>()
        var typedValid = false
        var typedZipf = -1f
        val lowers = Array(dictionaries.size) { typed.lowercase(dictionaries[it].locale) }
        for ((i, dict) in dictionaries.withIndex()) {
            val lower = lowers[i]
            val sink = TopK(config.candidatesPerDictionary, dict, config, if (i == 0) 0f else config.secondaryDictionaryPenalty * i)
            val arr = lower.toCharArray()
            TrieSearch.completions(dict, arr, config.costs, sink)
            val budget = config.fuzzyBudget(arr.size)
            val where = if (taps != null && spells(taps, tapOffset, lower)) taps else null
            if (budget > 0f) TrieSearch.fuzzy(dict, arr, budget, config.costs, neighbours, sink, where, tapOffset, config.spatialCosts)
            val node = dict.find(lower)
            if (node >= 0) {
                typedValid = true
                typedZipf = maxOf(typedZipf, dict.freqAt(node) / 32f)
            }
            addEszettVariant(cands, dict, lower, i)
            for (k in 0 until sink.size) {
                val word = sink.words[k]!!
                val c = Cand(word, sink.scores[k], sink.costs[k], sink.extras[k], dict, sink.nodes[k], null, false)
                merge(cands, c)
            }
        }

        // a word of one of the user's other languages is a real word too, so bilingual typing is not "fixed" into this language.
        // It is kept apart from the main language's words: it only stops an automatic correction into a word that is not clearly
        // more frequent (see decideAutoCorrect), it never changes the suggestions, and an apostrophe-only contraction ("im" ->
        // "I'm") does not care about it
        var otherZipf = -1f
        for (d in otherLanguages) {
            val node = d.find(typed.lowercase(d.locale))
            if (node >= 0) otherZipf = maxOf(otherZipf, d.freqAt(node) / 32f)
        }

        for (c in cands.values) {
            if (c.dict != null && c.word.indexOf('\'') >= 0 && c.word.replace("'", "") == lowers[0].replace("'", "") &&
                lowers[0].indexOf('\'') < 0
            ) {
                c.score += config.contractionBonus
                c.apostropheOnly = true
            }
        }

        // ---- the user's own words ------------------------------------------------------------------------------------
        val primaryLower = lowers[0]
        if (user != null) {
            val lowerForUser = primaryLower
            if (user.isLearnedWord(lowerForUser)) {
                typedValid = true
                typedZipf = maxOf(typedZipf, 6f)
            }
            for (w in user.completions(lowerForUser)) {
                if (w.inDictionary) continue
                val extra = maxOf(0, w.word.length - lowerForUser.length)
                merge(cands, Cand(w.word, w.zipf - config.completionPenalty * extra, 0f, extra, null, -1, w.form, true))
            }
            val budget = config.fuzzyBudget(lowerForUser.length)
            if (budget > 0f) {
                // the same taps as the dictionary words get, so a learned word is judged by them too
                val where = if (taps != null && spells(taps, tapOffset, lowerForUser)) taps else null
                for ((w, cost) in user.nearWords(lowerForUser, budget, config.costs, neighbours, where, tapOffset, config.spatialCosts)) {
                    if (w.word == lowerForUser) continue
                    merge(cands, Cand(w.word, w.zipf - config.costWeight * cost, cost, 0, null, -1, w.form, true))
                }
            }
        }

        // ---- boosts: user picks, bigrams -----------------------------------------------------------------------------
        if (user != null) {
            for (c in cands.values) if (c.dict != null) {
                val b = user.boostFor(c.word)
                if (b > 0f) {
                    c.score += b
                    c.fromUser = true
                }
            }
        }
        if (session != null) for (c in cands.values) if (c.dict != null) c.score += session.boostFor(c.word)
        val m = lm
        if (m != null) addModelEvidence(m, cands, prevKey, lowers, context)
        else if (prevKey != null) addBigramEvidence(cands, prevKey, lowers, typed)

        // ---- rank -----------------------------------------------------------------------------------------------------
        val typedKey = lowers[0]
        val ranked = cands.values.filter { it.word != typedKey }.sortedByDescending { it.score }

        // ---- auto-correct --------------------------------------------------------------------------------------------
        // taps that may make a correction sure: only for a word that is no word in any enabled language
        val sureTaps = if (taps != null && otherZipf < 0f && spells(taps, tapOffset, typedKey) && !inSpatialGuards(typed)) taps else null
        var auto = if (config.autoCorrect) decideAutoCorrect(typed, typedKey, style, typedValid, typedZipf, otherZipf, ranked, atSentenceStart, sureTaps, tapOffset) else null
        // "Catch slips when typing quickly": only where the rules above make no correction, so it never takes one away
        if (auto == null && strong && config.autoCorrect) {
            val strongTaps = if (taps != null && spells(taps, tapOffset, typedKey)) taps else null
            auto = decideStrong(typed, typedKey, style, typedValid, typedZipf, otherZipf, ranked, atSentenceStart, strongTaps, tapOffset, prevKey, strongSpace)
        }
        // "More slips caught when typing in a hurry": again only where every rule above makes no correction
        if (auto == null && hurried && config.autoCorrect && taps != null && spells(taps, tapOffset, typedKey)) {
            auto = decideHurried(typed, typedKey, style, typedValid, otherZipf, ranked, atSentenceStart, taps, tapOffset, cands[typedKey]?.score, prevKey)?.let { it to null }
        }
        // "wont" is a word too ("as was his wont"): after a possessive or "the" it is that word; "won't" stays first on the bar
        if (auto != null && auto.first.forced && typedKey == "wont" && prevKey != null && prevKey.lowercase(Locale.ROOT) in MissingApostrophes.WONT_AS_NOUN_AFTER) auto = null
        // the user undid exactly this correction before and kept their spelling: it stays a suggestion, it is not applied again
        if (auto != null && user != null && config.honourReverted && user.isReverted(typedKey, auto.first.toSuggestion(style, auto.second).text)) auto = null

        val out = ArrayList<Suggestion>(max)
        if (auto != null) out.add(auto.first.toSuggestion(style, auto.second))
        for (c in ranked) {
            if (out.size >= max) break
            if (auto != null && c === auto.first) continue
            val s = c.toSuggestion(style, null)
            if (out.any { it.text == s.text }) continue
            out.add(s)
        }
        val autoSuggestion = if (auto != null) out[0] else null
        return Prediction(typed, out.take(max), autoSuggestion, typedValid || otherZipf >= 0f)
    }

    /**
     * [p] (a [predict] result for the word it was asked about) with the user's typing habits:
     *
     *  * [ownCorrections] ("Learn from your corrections"): a pair the user taught by fixing the word by hand
     *    ([UserDictionary.correctionFor]) is shown first. It becomes the auto-correction, ahead of every other rule, only when
     *    the typed word is no word of this language's dictionary: a real word ("abrigado" in Spanish) the user once fixed into
     *    another is only offered. Pairs are kept per language, so a word of another enabled language ("nad" while writing
     *    English with Spanish on) is corrected as taught. Kept in the case it was typed in ("Teh" gives "The"); not for a learned
     *    name, nor for a word in all capitals or mixed case.
     *  * [fullForms] ("Leave chat shorthand as you type it"; null: the word is not shorthand, or the setting is off): the word
     *    is never auto-corrected into another word (only the user's own pair may change it), and its full forms are offered,
     *    never as an auto-correction: first when the bar's best word is not a completion of it; when it is (or the word is one
     *    letter), only in the last of the [visible] slots and only if that slot is free or holds no completion, so typing "u"
     *    for "under" keeps the completions it had. A full form the engine suggests already keeps its place.
     *
     * Both off (or nothing learned and no shorthand) returns [p] itself.
     */
    fun withHabits(
        p: Prediction, fullForms: List<String>?, ownCorrections: Boolean, visible: Int,
    ): Prediction {
        val typed = p.typed
        if (typed.isEmpty() || visible <= 0) return p
        // nothing learned and no shorthand: a keystroke allocates nothing more
        val ownPossible = ownCorrections && user != null && user.correctionCount > 0
        if (fullForms == null && !ownPossible) return p
        val style = CaseStyle.of(typed)
        val locale = dictionaries[0].locale
        val curly = typed.indexOf('\u2019') >= 0
        val key = nfc(typed).replace('\u2019', '\'').lowercase(locale)
        var auto = p.autoCorrect
        val out = ArrayList(p.suggestions)
        var own: Suggestion? = null
        if (ownPossible && user != null && style != CaseStyle.UPPER && style != CaseStyle.MIXED && !user.isLearnedName(key)) {
            val meant = user.correctionFor(key)
            if (meant != null) {
                var text = style.apply(shownForm(meant), meant, locale)
                if (curly) text = text.replace('\'', '\u2019')
                own = Suggestion(text, Float.MAX_VALUE, SuggestionKind.CORRECTION, fromUser = true)
                out.removeAll { it.text.equals(text, ignoreCase = true) }
                out.add(0, own)
                // a word of this language's dictionary is only offered the user's pair, never changed by it
                auto = if (inThisLanguage(typed)) null else own
            }
        }
        if (fullForms != null) {
            if (own == null && auto != null) auto = null // shorthand is left as typed
            if (fullForms.isNotEmpty()) {
                val forms = fullForms.map { f ->
                    val cased = when (style) {
                        CaseStyle.UPPER -> f.uppercase(locale)
                        CaseStyle.CAPITALISED -> f.replaceFirstChar { it.titlecase(locale) }
                        else -> f
                    }
                    Suggestion(if (curly) cased.replace('\'', '\u2019') else cased, 0f, SuggestionKind.CORRECTION)
                }
                // a full form the engine already suggests keeps its place
                val missing = forms.filter { f -> out.none { it.text.equals(f.text, ignoreCase = true) } }
                val first = out.firstOrNull { it !== own }
                if (typed.codePointCount(0, typed.length) <= 1 || first?.kind == SuggestionKind.COMPLETION) {
                    // the start of longer words ("u", "ur", "tho"): their completions keep the bar, a full form only takes
                    // a free slot or one that held no completion
                    var at = maxOf(if (own != null) 1 else 0, visible - 1)
                    for (f in missing) {
                        if (at >= visible) break
                        if (at < out.size && out[at].kind == SuggestionKind.COMPLETION) break
                        out.add(at.coerceAtMost(out.size), f)
                        at++
                    }
                } else {
                    val shown = out.take(visible).filter { it.kind == SuggestionKind.COMPLETION }
                    out.addAll((if (own != null) 1 else 0).coerceAtMost(out.size), missing)
                    // the full forms take the place of corrections ("wat": "what" before "way"), never of a completion the bar
                    // showed ("water")
                    for (c in shown) {
                        if (out.indexOf(c) < visible) continue
                        val drop = (visible - 1 downTo 0).firstOrNull { j ->
                            out[j].kind != SuggestionKind.COMPLETION && out[j] !== own && missing.none { it === out[j] }
                        } ?: break
                        out.removeAt(drop)
                    }
                }
            }
        }
        if (auto === p.autoCorrect && out == p.suggestions) return p
        return p.copy(suggestions = out, autoCorrect = auto)
    }

    /**
     * [p] (a [predict] result for the word it was asked about, or the bar of several languages merged) with "Fix missing
     * apostrophes" ([MissingApostrophes]), for an engine whose language is English or Hinglish; any other returns [p] itself.
     * [previousWords]: the words of the sentence before the word, oldest first (empty at its start).
     *
     *  * A form that always means a contraction ("dont", "im", "cant"; "lets" at the start of a sentence or after "ok") becomes the
     *    auto-correction, ahead of what the dictionary decided: on Hinglish too, whose dictionary has these forms as words. Not
     *    when [force] is false (the caller found a reason: a word the user taught a language of the mix), not when the user
     *    taught the typed form as a word of their own, nor (with [PredictionConfig.honourReverted]) when they undid exactly
     *    this correction before: then it is only offered first.
     *  * A form that is a common word as typed ("its", "were", "well", "ill") is never replaced: its contraction is offered first
     *    ("id" not where [hinglish], nor on a Hinglish engine: "email id").
     *
     * Words in capitals or in mixed case are left alone, as is a word the bar already corrects into something else (except by
     * the first rule). Call it before [withHabits]: the user's own corrections and chat shorthand come after it and win.
     */
    fun withMissingApostrophes(p: Prediction, previousWords: List<String>, force: Boolean = true, hinglish: Boolean = false): Prediction {
        val language = dictionaries.first().language
        if (!MissingApostrophes.applies(language)) return p
        val typed = p.typed
        if (typed.isEmpty() || typed.any { !Character.isLetter(it) }) return p
        val style = CaseStyle.of(typed)
        if (style != CaseStyle.LOWER && style != CaseStyle.CAPITALISED) return p
        val key = typed.lowercase(Locale.ROOT)
        val automatic = MissingApostrophes.automatic(key, previousWords)
        val target = automatic ?: MissingApostrophes.offered(key, hinglish || language == MissingApostrophes.HINGLISH) ?: return p
        var text = MissingApostrophes.shown(target)
        if (style == CaseStyle.CAPITALISED) text = text.replaceFirstChar { it.uppercaseChar() }
        val makeAuto = automatic != null && force && user?.isLearnedWord(key) != true &&
            !(config.honourReverted && user?.isReverted(key, text) == true)
        if (!makeAuto && p.autoCorrect != null) return p
        val first = if (makeAuto) {
            Suggestion(text, FORCED_SCORE, SuggestionKind.CORRECTION)
        } else {
            p.suggestions.firstOrNull { it.text == text } ?: Suggestion(text, p.suggestions.firstOrNull()?.score ?: 0f, SuggestionKind.CORRECTION)
        }
        val out = ArrayList<Suggestion>(p.suggestions.size + 1)
        out += first
        for (s in p.suggestions) if (s.text != text) out += s
        return p.copy(suggestions = out, autoCorrect = if (makeAuto) first else null)
    }

    /**
     * "Pick its or it's by the sentence" ([ApostropheTwins]): true if the plain word [plain] ("its", lower case) is the one the
     * word right before ([previous], as written; null at the start of a sentence) asks for, by this engine's dictionary and the
     * user's own word pairs (where they wrote the contraction after it more often, false). False for a language other than
     * English.
     */
    fun plainWanted(plain: String, previous: String?): Boolean {
        val dict = dictionaries.firstOrNull() ?: return false
        if (!ApostropheTwins.applies(dict.language)) return false
        return ApostropheTwins.plainWanted(plain, previous, dict, user?.let { u -> { w: String -> u.followerWeights(w) } }, userMin())
    }

    /** [ApostropheTwins.userMinWeight] by the user dictionary's own learn threshold. */
    private fun userMin(): Float =
        ApostropheTwins.userMinWeight(user?.config?.learnThreshold ?: UserDictionary.Config().learnThreshold)

    /**
     * "Pick its or it's by the sentence" for a swiped word: [words] (best first, as they are to be shown) with the plain word
     * first where the best is its contraction, the plain word is among them and [plainWanted] says so after [previous] (the word
     * right before, null at the start of a sentence or after a mark). Otherwise [words] itself.
     */
    fun swipeTwins(words: List<String>, previous: String?): List<String> {
        val dict = dictionaries.firstOrNull() ?: return words
        if (!ApostropheTwins.applies(dict.language)) return words
        return ApostropheTwins.reorder(words, previous, dict, user?.let { u -> { w: String -> u.followerWeights(w) } }, userMin())
    }

    /**
     * "Pick its or it's by the sentence" for a typed word, where the bar's first word (the middle slot) is a contraction of
     * [ApostropheTwins] and [plainWanted] says the plain word fits after [previous] ("the dog changed its"):
     *
     *  * typed as the plain word ("its", which is never replaced): the contraction moves to the second place, so the middle slot
     *    does not invite a tap that puts in the wrong word; what a space puts in does not change;
     *  * typed as neither ("itz", a slip), with the plain word on the bar too: the plain word goes first, and becomes the
     *    auto-correction where the contraction was one.
     *
     * Call it after [withMissingApostrophes], with [previous] the word right before the one typed when only spaces part them
     * (null after a comma or any other mark). Otherwise, and for a word typed with an apostrophe ("it'", "it's"), [p] itself.
     */
    fun withTwinsBySentence(p: Prediction, previous: String?): Prediction {
        val first = p.suggestions.firstOrNull() ?: return p
        // cheap: only "it's" (or "It's", "IT'S", with either apostrophe) may be first here
        val head = first.text
        if (head.length !in 3..4 || (head[0] != 'i' && head[0] != 'I')) return p
        if (p.typed.indexOf('\'') >= 0 || p.typed.indexOf('’') >= 0) return p
        val plain = ApostropheTwins.plainOf(ApostropheTwins.clean(head)) ?: return p
        val typed = ApostropheTwins.clean(p.typed)
        if (typed == plain) {
            if (p.autoCorrect != null || p.suggestions.size < 2 || !plainWanted(plain, previous)) return p
            val out = ArrayList<Suggestion>(p.suggestions.size)
            out += p.suggestions[1]
            out += first
            for (i in 2 until p.suggestions.size) out += p.suggestions[i]
            return p.copy(suggestions = out)
        }
        val at = p.suggestions.indexOfFirst { ApostropheTwins.clean(it.text) == plain }
        if (at <= 0 || !plainWanted(plain, previous)) return p
        val wasAuto = p.autoCorrect != null && p.autoCorrect.text == first.text
        val moved = p.suggestions[at].let { if (wasAuto) it.copy(score = maxOf(it.score, p.autoCorrect!!.score), kind = SuggestionKind.CORRECTION) else it }
        val out = ArrayList<Suggestion>(p.suggestions.size)
        out += moved
        for ((i, s) in p.suggestions.withIndex()) if (i != at) out += s
        return p.copy(suggestions = out, autoCorrect = if (wasAuto) moved else p.autoCorrect)
    }

    /**
     * "Fix it's/its-like pairs by the sentence" ([ContextPairs]) for a swiped word: [words] (best first, as they are to be shown)
     * with the word of the best one's pair that the word right before ([previous], null at the start of a sentence or after a
     * mark) asks for first, where the decoder found it too. Otherwise, and for a language other than English, [words] itself.
     */
    fun swipePairs(words: List<String>, previous: String?): List<String> = swipePairs(words, previous, more = false, glued = false)

    /**
     * [swipePairs], and with [more] ("Also das/dass, a/à and the like") the same for German and French ([ContextPairs.PAIRS_DE],
     * [ContextPairs.PAIRS_FR]), unless [glued] (the word before is joined to the one before it by a hyphen: "dit-il"). English
     * reads neither [more] nor [glued].
     */
    fun swipePairs(words: List<String>, previous: String?, more: Boolean, glued: Boolean): List<String> {
        val dict = dictionaries.firstOrNull() ?: return words
        if (ContextPairs.applies(dict.language)) return ContextPairs.reorder(words, previous)
        if (!more || glued || !ContextPairs.appliesMore(dict.language)) return words
        return ContextPairs.reorder(words, previous, dict.language)
    }

    /**
     * "Fix it's/its-like pairs by the sentence" ([ContextPairs]) for a typed word, by the word right before it ([previous], only
     * spaces between; null after a comma or any other mark):
     *
     *  * typed as the word the sentence asks for ("you were"): its other word ("we're", which [withMissingApostrophes] offers
     *    first) leaves the middle slot; what a space puts in does not change;
     *  * typed as the other word of the pair ("rather then", "I think were"): the word asked for is offered first, in the
     *    middle slot; a typed word is never replaced by it;
     *  * typed as neither (a slip): where the bar's first word is of a pair and its other word, the one asked for, is on the bar
     *    too, that one goes first, and becomes the auto-correction where the first was one.
     *
     * English only; words in capitals or in mixed case and words typed with an apostrophe are left alone. Call it after
     * [withTwinsBySentence].
     */
    fun withSentencePairs(p: Prediction, previous: String?): Prediction = withSentencePairs(p, previous, more = false, glued = false)

    /**
     * [withSentencePairs], and with [more] ("Also das/dass, a/à and the like") the same for German and French, by their own lists
     * ([ContextPairs.PAIRS_DE], [ContextPairs.PAIRS_FR]): never after a word joined to the one before it by a hyphen ([glued]:
     * "dit-il à"), nor for a word typed in capitals or capitalised (only a word after a word is judged, so a capital there is
     * a name or a title: "On Et tous"). A word offered with an apostrophe ("m'a") takes the curly one where the word before
     * has it ("qu’il m’a"). English reads neither [more] nor [glued].
     */
    fun withSentencePairs(p: Prediction, previous: String?, more: Boolean, glued: Boolean): Prediction {
        val dict = dictionaries.firstOrNull() ?: return p
        if (ContextPairs.applies(dict.language)) return englishSentencePairs(p, previous)
        if (!more || glued || previous == null || !ContextPairs.appliesMore(dict.language)) return p
        val out = moreSentencePairs(p, previous, dict.language)
        // only the word this put first: the other words are as the bar had them
        val first = out.suggestions.firstOrNull()
        if (out === p || first == null || previous.indexOf('\u2019') < 0 || first.text.indexOf('\'') < 0) return out
        val curly = first.copy(text = first.text.replace('\'', '\u2019'))
        val auto = out.autoCorrect?.let { if (it.text == first.text) it.copy(text = curly.text) else it }
        return out.copy(suggestions = listOf(curly) + out.suggestions.drop(1), autoCorrect = auto)
    }

    /** [withSentencePairs] for German and French, with the straight apostrophe of the dictionaries. */
    private fun moreSentencePairs(p: Prediction, previous: String, language: String): Prediction {
        val typed = p.typed
        if (typed.isEmpty() || typed.indexOf('\'') >= 0 || typed.indexOf('’') >= 0) return p
        if (CaseStyle.of(typed) != CaseStyle.LOWER) return p
        val key = typed.lowercase(Locale.ROOT)
        val own = ContextPairs.pairOf(key, language)
        if (own != null) {
            val want = ContextPairs.wanted(key, previous, language) ?: return p
            val other = own.other(key)
            val first = p.suggestions.firstOrNull()
            if (want == key) {
                // the other word leaves the middle slot (only if nothing is put in instead: a word typed is a word)
                if (first == null || p.autoCorrect != null || p.suggestions.size < 2 || ContextPairs.clean(first.text) != other) return p
                val out = ArrayList<Suggestion>(p.suggestions.size)
                out += p.suggestions[1]
                out += first
                for (i in 2 until p.suggestions.size) out += p.suggestions[i]
                return p.copy(suggestions = out)
            }
            // the other word is asked for: first on the bar (as the dictionary writes it, if on the bar), never put in by itself
            if (p.autoCorrect != null && ContextPairs.clean(p.autoCorrect.text) != want) return p
            if (first != null && ContextPairs.clean(first.text) == want) return p
            val offered = p.suggestions.firstOrNull { ContextPairs.clean(it.text) == want } ?: Suggestion(want, first?.score ?: 0f, SuggestionKind.CORRECTION)
            val out = ArrayList<Suggestion>(p.suggestions.size + 1)
            out += offered
            for (s in p.suggestions) if (s !== offered) out += s
            return p.copy(suggestions = out)
        }
        // a slip: the bar's first word, of a pair, and its other word asked for and on the bar
        val first = p.suggestions.firstOrNull() ?: return p
        if (CaseStyle.of(first.text) != CaseStyle.LOWER) return p
        val pair = ContextPairs.pairOf(first.text, language) ?: return p
        val want = ContextPairs.wanted(first.text, previous, language) ?: return p
        if (want == ContextPairs.clean(first.text) || want != pair.other(ContextPairs.clean(first.text))) return p
        val at = p.suggestions.indexOfFirst { ContextPairs.clean(it.text) == want }
        if (at <= 0) return p
        val wasAuto = p.autoCorrect != null && p.autoCorrect.text == first.text
        val moved = p.suggestions[at].let { if (wasAuto) it.copy(score = maxOf(it.score, p.autoCorrect!!.score), kind = SuggestionKind.CORRECTION) else it }
        val out = ArrayList<Suggestion>(p.suggestions.size)
        out += moved
        for ((i, s) in p.suggestions.withIndex()) if (i != at) out += s
        return p.copy(suggestions = out, autoCorrect = if (wasAuto) moved else p.autoCorrect)
    }

    /** [withSentencePairs] for English: as in 0.1.33. */
    private fun englishSentencePairs(p: Prediction, previous: String?): Prediction {
        if (previous == null) return p
        val typed = p.typed
        if (typed.isEmpty() || typed.indexOf('\'') >= 0 || typed.indexOf('’') >= 0) return p
        val style = CaseStyle.of(typed)
        if (style != CaseStyle.LOWER && style != CaseStyle.CAPITALISED) return p
        val key = typed.lowercase(Locale.ROOT)
        val own = ContextPairs.pairOf(key)
        if (own != null) {
            val want = ContextPairs.wanted(key, previous) ?: return p
            val other = own.other(key)
            val first = p.suggestions.firstOrNull()
            if (want == key) {
                // the other word leaves the middle slot (only if nothing is put in instead: a word typed is a word)
                if (first == null || p.autoCorrect != null || p.suggestions.size < 2 || ContextPairs.clean(first.text) != other) return p
                val out = ArrayList<Suggestion>(p.suggestions.size)
                out += p.suggestions[1]
                out += first
                for (i in 2 until p.suggestions.size) out += p.suggestions[i]
                return p.copy(suggestions = out)
            }
            // the other word is asked for: first on the bar, never put in by itself
            if (p.autoCorrect != null && ContextPairs.clean(p.autoCorrect.text) != want) return p
            var text = MissingApostrophes.shown(want)
            if (style == CaseStyle.CAPITALISED) text = text.replaceFirstChar { it.uppercaseChar() }
            if (first != null && first.text == text) return p
            val offered = p.suggestions.firstOrNull { it.text == text } ?: Suggestion(text, first?.score ?: 0f, SuggestionKind.CORRECTION)
            val out = ArrayList<Suggestion>(p.suggestions.size + 1)
            out += offered
            for (s in p.suggestions) if (s.text != text) out += s
            return p.copy(suggestions = out)
        }
        // a slip: the bar's first word, of a pair, and its other word asked for and on the bar
        val first = p.suggestions.firstOrNull() ?: return p
        val pair = ContextPairs.pairOf(first.text) ?: return p
        if (CaseStyle.of(first.text) == CaseStyle.UPPER) return p
        val want = ContextPairs.wanted(first.text, previous) ?: return p
        if (want == ContextPairs.clean(first.text) || want != pair.other(ContextPairs.clean(first.text))) return p
        val at = p.suggestions.indexOfFirst { ContextPairs.clean(it.text) == want }
        if (at <= 0) return p
        val wasAuto = p.autoCorrect != null && p.autoCorrect.text == first.text
        val moved = p.suggestions[at].let { if (wasAuto) it.copy(score = maxOf(it.score, p.autoCorrect!!.score), kind = SuggestionKind.CORRECTION) else it }
        val out = ArrayList<Suggestion>(p.suggestions.size)
        out += moved
        for ((i, s) in p.suggestions.withIndex()) if (i != at) out += s
        return p.copy(suggestions = out, autoCorrect = if (wasAuto) moved else p.autoCorrect)
    }

    /**
     * "Light grammar fixes" ([LightGrammar]) for a typed word, by the word right before it ([previous], only spaces between):
     * "alot" becomes "a lot" on space (offered only, where the user taught "alot" as a word of their own or undid this fix
     * before), and an "of" typed after "should", "could", "would", "must" or "might" has "have" offered first (never put in by
     * itself: "I could of course"). English only; anything else returns [p] itself.
     */
    fun withLightGrammar(p: Prediction, previous: String?): Prediction {
        val dict = dictionaries.firstOrNull() ?: return p
        if (!ContextPairs.applies(dict.language)) return p
        val typed = p.typed
        if (typed.length !in 2..4) return p
        val style = CaseStyle.of(typed)
        if (style != CaseStyle.LOWER && style != CaseStyle.CAPITALISED) return p
        val key = typed.lowercase(Locale.ROOT)
        if (key == "alot") {
            val text = LightGrammar.aLot(typed)
            val makeAuto = user?.isLearnedWord(key) != true && !(config.honourReverted && user?.isReverted(key, text) == true)
            if (!makeAuto && p.autoCorrect != null) return p
            val first = if (makeAuto) Suggestion(text, FORCED_SCORE, SuggestionKind.CORRECTION) else Suggestion(text, p.suggestions.firstOrNull()?.score ?: 0f, SuggestionKind.CORRECTION)
            val out = ArrayList<Suggestion>(p.suggestions.size + 1)
            out += first
            for (s in p.suggestions) if (s.text != text) out += s
            return p.copy(suggestions = out, autoCorrect = if (makeAuto) first else null)
        }
        if (key == "of" && LightGrammar.haveAfter(previous)) {
            if (p.autoCorrect != null) return p
            val text = if (style == CaseStyle.CAPITALISED) "Have" else "have"
            val offered = p.suggestions.firstOrNull { it.text == text } ?: Suggestion(text, p.suggestions.firstOrNull()?.score ?: 0f, SuggestionKind.CORRECTION)
            val out = ArrayList<Suggestion>(p.suggestions.size + 1)
            out += offered
            for (s in p.suggestions) if (s.text != text) out += s
            return p.copy(suggestions = out)
        }
        return p
    }

    /**
     * True if [word] is a word of this language's dictionary (not of [otherLanguages]: the user's pairs are kept per language);
     * learned words do not count.
     */
    private fun inThisLanguage(word: String): Boolean {
        val w = nfc(word).replace('\u2019', '\'')
        return dictionaries.any { it.contains(w.lowercase(it.locale)) }
    }

    /**
     * How [word] (lower case) is shown: the dictionary's spelling ("I'm"), another enabled language's (a pair may be taught into
     * one of its words), the user's learned one, or as it is.
     */
    private fun shownForm(word: String): String {
        for (d in dictionaries) {
            val node = d.find(word)
            if (node >= 0) return d.displayFormAt(node, word)
        }
        for (d in otherLanguages) {
            val node = d.find(word)
            if (node >= 0) return d.displayFormAt(node, word)
        }
        return user?.learnedForm(word) ?: word
    }

    /**
     * Likely next words after [previousWord] (null or empty at the start of a sentence), from the dictionary bigram
     * tables and the user's own pairs. Empty if nothing is known. A dictionary pair whose next word is on the never-unprompted
     * list ([UnpromptedWords]) is not used, also when an older dictionary still has it. At the start of a sentence the words are
     * capitalised when [capitalise] is true (the field and the settings capitalise sentences), as by [fillerWords].
     *
     * With [names] the user's names (learned words written with a capital) also come after a word that names often follow in
     * the user's typing ("hi", "with": [UserDictionary.namesAfter]), scored like a dictionary pair of the same probability, and
     * taking at most all but one place. Off (the default) is 0.1.8.
     */
    fun nextWords(
        previousWord: String?, max: Int = 3, capitalise: Boolean = true, names: Boolean = false, context: List<String>? = null,
    ): List<Suggestion> {
        val prev = previousWord?.takeIf { it.isNotBlank() }?.let { normalisePrevious(nfc(it)) }
        val atStart = prev == null
        val scores = HashMap<String, Cand>()
        for ((i, dict) in dictionaries.withIndex()) {
            val penalty = if (i == 0) 0f else config.secondaryDictionaryPenalty * i
            val list = if (atStart) dict.sentenceStarters() else dict.followersOf(prev!!.lowercase(dict.locale))
            val m = lm
            if (i == 0 && m != null) {
                modelNextWords(m, dict, list, prev, context, max, scores)
                continue
            }
            for (f in list) {
                if (UnpromptedWords.blocked(f.word)) continue // never offered unprompted (the user's own pairs may still)
                val node = dict.find(f.word)
                if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) continue
                val s = 2.2f + 0.3f * log2(f.probability) - penalty
                merge(scores, Cand(f.word, s, 0f, 0, dict, node, null, false))
            }
        }
        if (user != null) {
            for ((w, weight) in user.followersOf(prev ?: "")) {
                val s = 2.2f + 0.6f * log2(1f + weight)
                val existing = scores[w]
                if (existing != null) {
                    existing.score += s - 1.5f
                    existing.fromUser = true
                } else {
                    var found: Cand? = null
                    for (dict in dictionaries) {
                        val node = dict.find(w)
                        if (node >= 0) {
                            found = Cand(w, s, 0f, 0, dict, node, null, true)
                            break
                        }
                    }
                    scores[w] = found ?: Cand(w, s, 0f, 0, null, -1, user.completions(w, 1).firstOrNull()?.form ?: w, true)
                }
            }
            if (names && prev != null) {
                for ((form, probability) in user.namesAfter(prev, max - 1)) {
                    val w = form.lowercase(dictionaries.firstOrNull()?.locale ?: Locale.ROOT)
                    val s = 2.2f + 0.3f * log2(probability) // as a dictionary pair of that probability
                    val existing = scores[w]
                    if (existing != null) existing.score = maxOf(existing.score, s) else scores[w] = Cand(w, s, 0f, 0, null, -1, form, true)
                }
            }
        }
        val style = if (atStart && capitalise) CaseStyle.CAPITALISED else CaseStyle.LOWER
        return scores.values.sortedByDescending { it.score }.take(max).map {
            Suggestion(it.display(style), it.score, SuggestionKind.NEXT_WORD, it.fromUser)
        }
    }

    /**
     * [nextWords] for the main dictionary with a next-word model: the model's likeliest words after the words before (two, when
     * the caller gives [context]) and the dictionary's own pairs (or sentence starters) [pairs], each scored by the mixed
     * probability ([mixed]) as a dictionary pair of that probability is scored, with the same words left out.
     */
    private fun modelNextWords(
        m: KdlmModel, dict: KdicDictionary, pairs: List<BigramFollower>, prev: String?, context: List<String>?, max: Int,
        scores: HashMap<String, Cand>,
    ) {
        val ctx = modelContext(m, prev, context)
        val own = HashMap<String, Float>(pairs.size * 2)
        for (f in pairs) own[f.word] = f.probability
        val done = HashSet<String>()
        fun consider(word: String, p: Float) {
            if (!done.add(word) || p <= 0f) return
            if (UnpromptedWords.blocked(word)) return
            val node = dict.find(word)
            if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) return
            merge(scores, Cand(word, 2.2f + 0.3f * log2(p), 0f, 0, dict, node, null, false))
        }
        for (s in m.best(ctx, max + MODEL_EXTRA)) {
            consider(s.word, config.modelWeight * s.probability + (1f - config.modelWeight) * (own[s.word] ?: 0f))
        }
        for (f in pairs) if (f.word !in done) consider(f.word, mixed(m, ctx, f.word, f.probability))
    }

    /**
     * The words before as evidence for the word being typed, with a next-word model ([model]) in place of [addBigramEvidence]'s
     * dictionary pairs: every candidate gets the bonus of its mixed probability after the words before ([mixed], [modelBonus];
     * also at the start of a sentence, which the model knows), and the model's likeliest words that the typed letters start
     * (accents ignored) come in as candidates, as the dictionary's pairs do. The user's own pairs count as in
     * [addBigramEvidence].
     */
    private fun addModelEvidence(
        m: KdlmModel, cands: HashMap<String, Cand>, prevKey: String?, lowers: Array<String>, context: List<String>?,
    ) {
        val dict = dictionaries[0]
        val typedFold = foldString(lowers[0])
        val ctx = modelContext(m, prevKey, context)
        val prevLower = prevKey?.lowercase(dict.locale)
        // the dictionary's pairs after the word before (at most ten), or its sentence starters: read once per key
        val followers = if (prevLower == null) emptyList() else dict.followersOf(prevLower)
        val pairs: Map<String, Float> = if (prevLower == null) starters else followers.associate { it.word to it.probability }
        val w = config.modelCompletionWeight
        fun bonus(word: String, pModel: Float): Float {
            val pair = pairs[word] ?: 0f
            val b = modelBonus(w * pModel + (1f - w) * pair)
            // the bonus the built-in pair gave without a model, kept when it is the larger one (after a word only, as before)
            return if (config.modelKeepsPairBonus && prevLower != null && pair > 0f) maxOf(b, bigramBonus(pair)) else b
        }
        for (c in cands.values) {
            if (c.bigramApplied) continue
            c.score += bonus(c.word, m.probability(ctx, c.word))
            c.bigramApplied = true
        }
        val extra = ArrayList<Pair<String, Float>>()
        for (sc in m.best(ctx, MODEL_NEW, typedFold)) extra += sc.word to sc.probability
        for (f in followers) if (foldString(f.word).startsWith(typedFold)) extra += f.word to -1f
        for ((word, pm) in extra) {
            if (cands.containsKey(word)) continue
            val node = dict.find(word)
            if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) continue
            val more = word.length - typedFold.length
            val b = bonus(word, if (pm < 0f) m.probability(ctx, word) else pm)
            val c = Cand(word, dict.freqAt(node) / 32f - config.completionPenalty * more + b, 0f, more, dict, node, null, false)
            c.bigramApplied = true
            cands[word] = c
        }
        if (prevKey != null) addBigramEvidence(cands, prevKey, lowers, lowers[0], mainPairsFromModel = true)
    }

    /** The main dictionary's sentence starters by word (read once, with a model only). */
    private val starters: Map<String, Float> by lazy { dictionaries[0].sentenceStarters().associate { it.word to it.probability } }

    /**
     * The words behind a "flick up on a key" gesture: for each letter that can come next after [typed] (nothing typed =
     * the first letter of the next word), at most one word that continues [typed] with that letter, best first, never the
     * same word twice. Case follows [typed] ("Th" gives "That"); at the start of a sentence the words are capitalised when
     * [capitalise] is true (the field and the settings capitalise sentences).
     *
     * The default rule (contextual) ranks by how likely each word is HERE: an estimate of P(word | previous word, sentence
     * start, typed letters) that mixes the dictionary's word pairs (or its sentence starters), the user's own pairs, and the
     * plain word frequency, the last one weighted down where pairs are known ([PredictionConfig.flickPairWeight]). A key shows
     * a word only when that estimate reaches a calibrated threshold, and with nothing typed only words that the pairs, the
     * starters or the user's pairs speak for can appear at all: a key without such evidence stays empty (a flick there types
     * the key). So after "thank" the y key has "you" and a key with no plausible next word has nothing, instead of the most
     * frequent word of its letter. Words the user picked before weigh more, and the user's learned words take part like
     * dictionary words. With nothing typed, a dictionary pair whose next word is on the never-unprompted list
     * ([UnpromptedWords]) does not count; the user's own pairs do. With letters typed the keys show only likely completions
     * (an estimate of at least 4 % with 1 letter, 3 % with more: [PredictionConfig.flickMinTyped]): about 2 keys with a
     * word instead of 7. Which words may appear is as in 0.1.7: the typed letters are evidence of their own, so a name
     * ("January", "I'm"), an abbreviation or a word of that list typed so far is an ordinary word.
     *
     * A dictionary with no word pairs and no sentence starters at all (Malay, Filipino; until 0.1.15 all but English and
     * Hinglish) has nothing to rank by with nothing typed; there the keys a context does not fill show that language's most
     * frequent words, one per letter, if they are frequent enough ([PredictionConfig.flickFallbackZipf]): the function words
     * ("der", "und", "ich"), as 0.1.6 did, but not its long tail.
     *
     * [topUp] (with nothing typed) fills the keys the context leaves empty in the same way in a language that has word pairs:
     * its most frequent words, one per letter, below every word the context speaks for, so the keys are never left empty
     * after a word the pairs know nothing about. With it a pair of the dictionary takes a key only if the table gives it at
     * least [PredictionConfig.flickMinTablePair]. [dictionaryPairs] = false reads none of the dictionaries' pairs and sentence
     * starters (the user's own pairs still count), as for a language that has none: the rule of a language whose table is
     * newer than the person's setting ("Next-word suggestions from the new language data" off, see KdicFlickPredictor).
     *
     * [fillEveryKey] = true is the 0.1.6 rule (the "Fill every key with a word" setting): the best word of every letter, with
     * the pairs and the user's evidence as a bonus and plain frequency everywhere else, so most keys have a word; rare words
     * far below the best word of the prefix are still left out (see the floor in it).
     *
     * Costs about as much as one [predict] call (one walk over the subtree of [typed]); with nothing typed the contextual rule
     * reads only the pair lists, and the 0.1.6 rule (and the languages without pairs) use a table of the best words per
     * first letter that is built once per engine (see [warmUp]). Words that are not letters-only continuations (an apostrophe
     * next, the typed word itself, offensive words) are left out. A vowel sign or virama counts as a letter (typing "क"
     * offers "का", "के"). May be called from any thread (the working buffers are per thread).
     *
     * @param typed the word being typed, possibly empty
     * @param previousWord the word before it, or null at the start of a sentence
     * @param atSentenceStart with nothing typed: use the sentence starters (and capitalise, see [capitalise])
     * @param fillEveryKey the 0.1.6 rule instead of the contextual one
     * @param capitalise with nothing typed at the start of a sentence: capitalise the words (false where the field or the
     *   settings do not capitalise sentences)
     * @param dictionaryPairs false: the dictionaries' word pairs and sentence starters are not read (with either rule)
     * @param topUp with the contextual rule and nothing typed: the most frequent words fill the keys the context leaves empty
     *   even where the dictionary has word pairs
     */
    fun flickWords(
        typed: String,
        previousWord: String? = null,
        atSentenceStart: Boolean = false,
        fillEveryKey: Boolean = false,
        capitalise: Boolean = true,
        dictionaryPairs: Boolean = true,
        topUp: Boolean = false,
    ): List<Suggestion> =
        if (fillEveryKey) flickWordsEveryKey(typed, previousWord, atSentenceStart, capitalise, dictionaryPairs)
        else contextualFlickWords(typed, previousWord, atSentenceStart, capitalise, dictionaryPairs, topUp)

    /**
     * Words to fill the rest of the strip between words when the word pairs ([nextWords]) know fewer than it has slots: the
     * 0.1.6 flick-up words for an empty word (the best word of each first letter, with the pairs, the sentence starters and
     * the user's evidence as a bonus and plain word frequency everywhere else), best first, at most [max]. Words that are
     * never offered unprompted ([UnpromptedWords]) are not among them, unless the user's own pairs bring them. Unlike the
     * flick-up keys this always has words, so the strip is never half empty. The first call builds the table of the best
     * words per first letter (a few milliseconds, once per engine; [warmUp] with `fillEveryKey = true` builds it ahead).
     */
    fun fillerWords(previousWord: String?, atSentenceStart: Boolean, max: Int = 3, capitalise: Boolean = true): List<Suggestion> {
        if (max <= 0) return emptyList()
        val all = flickWordsEveryKey("", previousWord, atSentenceStart, capitalise)
        val out = ArrayList<Suggestion>(minOf(max, all.size))
        for (s in all) {
            if (out.size >= max) break
            out += s.copy(kind = SuggestionKind.NEXT_WORD)
        }
        return out
    }

    /** A candidate of [contextualFlickWords]; [fold] is the word without case and accents, computed once. */
    private class FlickCand(val word: String, val fold: String, val dict: KdicDictionary?, val node: Int, val form: String?, val zipf: Float) {
        var dictPair = 0f
        var userPair = 0f
        var boost = 0f
        var fromUser = false
        var p = 0f
    }

    /** The working buffers of [contextualFlickWords], one set per thread, so a call allocates little and threads never share. */
    private class FlickScratch(dictionaries: List<KdicDictionary>, config: PredictionConfig) {
        val cands = HashMap<String, FlickCand>(64)
        val bestOfLetter = HashMap<Char, FlickCand>(48)
        val order = ArrayList<FlickCand>(48)
        val shown = HashSet<String>(48)
        val sinks = Array(dictionaries.size) { i ->
            LetterBest(dictionaries[i], 0, config, if (i == 0) 0f else config.secondaryDictionaryPenalty * i)
        }

        fun clear() {
            cands.clear(); bestOfLetter.clear(); order.clear(); shown.clear()
        }
    }

    private val flickScratch = ThreadLocal.withInitial { FlickScratch(dictionaries, config) }

    /** The contextual rule of [flickWords]. */
    private fun contextualFlickWords(
        typed: String,
        previousWord: String?,
        atSentenceStart: Boolean,
        capitalise: Boolean,
        dictionaryPairs: Boolean = true,
        topUp: Boolean = false,
    ): List<Suggestion> {
        val composed = nfc(typed)
        if (composed.isNotEmpty() && (!isWordLike(composed) || composed.length > TrieSearch.MAX_DEPTH - 2)) return emptyList()
        val n = composed.length
        val style = if (n == 0) (if (atSentenceStart && capitalise) CaseStyle.CAPITALISED else CaseStyle.LOWER) else CaseStyle.of(composed)
        val prevKey = previousWord?.takeIf { it.isNotBlank() }?.let { normalisePrevious(nfc(it)) }?.takeIf { it.isNotEmpty() }
        // what the pairs are about: the previous word, or "" for the start of a sentence; null when neither is known
        val context: String? = prevKey ?: if (atSentenceStart) "" else null
        // a language without any pairs or starters (or whose pairs are not read, or topped up): its most frequent words fill
        // the keys a context leaves empty
        val fallback = n == 0 && (!dictionaryPairs || !dictionaries[0].hasBigrams || topUp)
        if (n == 0 && context == null && !fallback) return emptyList()
        val lowers = Array(dictionaries.size) { composed.lowercase(dictionaries[it].locale) }
        val typedFold = foldString(lowers[0])
        val scratch = flickScratch.get()
        scratch.clear()
        val cands = scratch.cands

        fun continuation(w: String) = w.length > n && isWordChar(w[n])

        // ---- the dictionaries' pairs for this context (or their sentence starters) ----------------------------------
        var dictMass = 0f
        var dictPrefix = 0f
        if (context != null && dictionaryPairs) for ((i, dict) in dictionaries.withIndex()) {
            val list = if (context.isEmpty()) dict.sentenceStarters() else dict.followersOf(context.lowercase(dict.locale))
            val scale = if (i == 0) 1f else pow10(-config.secondaryDictionaryPenalty * i)
            for (f in list) {
                val p = f.probability * scale
                dictMass += p
                val fold = foldString(f.word)
                if (!fold.startsWith(typedFold)) continue
                dictPrefix += p
                if (topUp && n == 0 && f.probability < config.flickMinTablePair) continue // the letter's frequent word instead
                if (!continuation(f.word) || n == 0 && UnpromptedWords.blocked(f.word)) continue
                val node = dict.find(f.word)
                if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) continue
                val c = cands.getOrPut(f.word) { FlickCand(f.word, fold, dict, node, null, dict.freqAt(node) / 32f) }
                c.dictPair = maxOf(c.dictPair, p)
            }
        }

        // ---- the user's own pairs ---------------------------------------------------------------------------------------
        var userMass = 0f
        var userPrefix = 0f
        if (user != null && context != null) {
            for ((w, weight) in user.followersOf(context)) {
                userMass += weight
                val fold = foldString(w)
                if (!fold.startsWith(typedFold)) continue
                userPrefix += weight
                if (!continuation(w)) continue
                var c = cands[w]
                if (c == null) {
                    var offensive = false
                    for (dict in dictionaries) {
                        val node = dict.find(w)
                        if (node < 0) continue
                        if (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0) offensive = true
                        else c = FlickCand(w, fold, dict, node, null, dict.freqAt(node) / 32f)
                        break
                    }
                    if (offensive) continue
                    if (c == null) {
                        val learned = user.completions(w, 1).firstOrNull { it.word == w } ?: continue
                        c = FlickCand(w, fold, null, -1, learned.form, learned.zipf)
                    }
                    cands[w] = c
                }
                c.userPair = weight
                c.fromUser = true
            }
        }

        // ---- plain frequency: the best words of each next letter, and how much all words of the prefix weigh -------------
        var uniMass = 0f
        if (n > 0) {
            for ((i, dict) in dictionaries.withIndex()) {
                val sink = scratch.sinks[i]
                sink.reset(n)
                TrieSearch.completions(dict, lowers[i].toCharArray(), config.costs, sink)
                uniMass += sink.mass * pow10(-sink.penalty)
                sink.forEachSlot { k ->
                    val w = sink.words[k]!!
                    if (w !in cands) cands[w] = FlickCand(w, foldString(w), dict, sink.nodes[k], null, dict.freqAt(sink.nodes[k]) / 32f - sink.penalty)
                }
            }
            if (user != null) {
                for (w in user.completions(lowers[0])) {
                    if (w.inDictionary) continue
                    uniMass += pow10(w.zipf - 9f)
                    if (!continuation(w.word)) continue
                    if (w.word !in cands) cands[w.word] = FlickCand(w.word, foldString(w.word), null, -1, w.form, w.zipf).also { it.fromUser = true }
                }
            }
        }

        // ---- the estimate: P(word | context, typed) ------------------------------------------------------------------------
        val bestOfLetter = scratch.bestOfLetter
        if (cands.isNotEmpty()) {
            val lu = if (userMass > 0f) minOf(config.flickUserPairMax, userMass / (userMass + config.flickUserPairPrior)) else 0f
            val ld = if (dictMass > 0f) (1f - lu) * config.flickPairWeight else 0f
            val l0 = 1f - lu - ld
            val z = if (n == 0) 1f else {
                (if (userMass > 0f) lu * userPrefix / userMass else 0f) + (if (dictMass > 0f) ld * dictPrefix / dictMass else 0f) + l0 * uniMass
            }
            val minimum = when {
                n >= 2 -> config.flickMinTypedMore
                n == 1 -> config.flickMinTyped
                context == "" -> config.flickMinStart
                else -> config.flickMinNext
            }
            if (z > 0f) for (c in cands.values) {
                if (!c.fold.startsWith(typedFold)) continue
                if (user != null && c.dict != null) {
                    c.boost = user.boostFor(c.word)
                    if (c.boost > 0f) c.fromUser = true
                }
                val pair = (if (userMass > 0f) lu * c.userPair / userMass else 0f) + (if (dictMass > 0f) ld * c.dictPair / dictMass else 0f)
                if (n == 0 && pair <= 0f) continue // with nothing typed, only words the context speaks for
                c.p = minOf(1f, (pair + l0 * pow10(c.zipf - 9f + c.boost)) / z)
                if (c.p < minimum) continue
                val key = Character.toLowerCase(c.word[n])
                val old = bestOfLetter[key]
                if (old == null || c.p > old.p) bestOfLetter[key] = c
            }
        }

        // ---- a language without pairs (or topped up): its most frequent words on the keys still empty --------------------
        if (fallback) {
            val dict = dictionaries[0]
            for (b in firstLetterBest[0]) {
                val zipf = dict.freqAt(b.node) / 32f
                if (zipf < config.flickFallbackZipf || UnpromptedWords.blocked(b.word) || !continuation(b.word)) continue
                if (dict.flagsAt(b.node) and (WordFlags.PROPER or WordFlags.ACRONYM) != 0) continue
                val key = Character.toLowerCase(b.word[0])
                // below every contextual word (those are at least the threshold), in the order of frequency
                val p = pow10(zipf - 9f) * FALLBACK_SCALE
                if (bestOfLetter[key] == null) bestOfLetter[key] = FlickCand(b.word, b.word, dict, b.node, null, zipf).also { it.p = p }
            }
        }
        if (bestOfLetter.isEmpty()) return emptyList()

        val order = scratch.order
        order.addAll(bestOfLetter.values)
        order.sortByDescending { it.p }
        val out = ArrayList<Suggestion>(order.size)
        for (c in order) {
            val shown = when {
                c.dict != null && c.node >= 0 -> c.dict.displayFormAt(c.node, c.word)
                c.form != null -> c.form
                else -> c.word
            }
            val text = style.apply(shown, c.word, c.dict?.locale ?: Locale.ROOT)
            if (scratch.shown.add(text.lowercase())) out += Suggestion(text, c.p, SuggestionKind.COMPLETION, c.fromUser)
        }
        scratch.clear() // no candidate outlives the call
        return out
    }

    /** The 0.1.6 rule (the "Fill every key with a word" setting): the best word per letter, frequency where nothing else speaks. */
    private fun flickWordsEveryKey(
        typed: String,
        previousWord: String?,
        atSentenceStart: Boolean,
        capitalise: Boolean,
        dictionaryPairs: Boolean = true,
    ): List<Suggestion> {
        val composed = nfc(typed)
        if (composed.isNotEmpty() && (!isWordLike(composed) || composed.length > TrieSearch.MAX_DEPTH - 2)) return emptyList()
        val n = composed.length
        val style = if (n == 0) (if (atSentenceStart && capitalise) CaseStyle.CAPITALISED else CaseStyle.LOWER) else CaseStyle.of(composed)
        val prevKey = previousWord?.takeIf { it.isNotBlank() }?.let { normalisePrevious(nfc(it)) }?.takeIf { it.isNotEmpty() }

        val cands = HashMap<String, Cand>()
        val lowers = Array(dictionaries.size) { composed.lowercase(dictionaries[it].locale) }
        for ((i, dict) in dictionaries.withIndex()) {
            val penalty = if (i == 0) 0f else config.secondaryDictionaryPenalty * i
            if (n == 0) {
                for (b in firstLetterBest[i]) {
                    if (UnpromptedWords.blocked(b.word)) continue // never unprompted; the user's own pairs may still bring it
                    merge(cands, Cand(b.word, b.score - penalty, 0f, b.extra, dict, b.node, null, false))
                }
            } else {
                val sink = LetterBest(dict, n, config, penalty)
                TrieSearch.completions(dict, lowers[i].toCharArray(), config.costs, sink)
                sink.forEachSlot { k ->
                    merge(cands, Cand(sink.words[k]!!, sink.scores[k], sink.costs[k], sink.extras[k], dict, sink.nodes[k], null, false))
                }
            }
        }
        if (user != null) {
            if (n > 0) {
                for (w in user.completions(lowers[0])) {
                    if (w.inDictionary || w.word.length <= n || !isWordChar(w.word[n])) continue
                    val extra = w.word.length - n
                    merge(cands, Cand(w.word, w.zipf - config.completionPenalty * extra, 0f, extra, null, -1, w.form, true))
                }
            }
            for (c in cands.values) if (c.dict != null) {
                val b = user.boostFor(c.word)
                if (b > 0f) {
                    c.score += b
                    c.fromUser = true
                }
            }
        }
        if (session != null) for (c in cands.values) if (c.dict != null) c.score += session.boostFor(c.word)
        if (prevKey != null) addBigramEvidence(cands, prevKey, lowers, composed, dictionaryPairs)
        else if (n == 0 && atSentenceStart && dictionaryPairs) addStarterEvidence(cands)

        // the best word of each next letter. Words that only have their frequency to recommend them must not be far below
        // the best such word of this prefix (the rare abbreviations and names that fill the long tail of a letter), nor
        // below an absolute floor; words the user's own picks, words or pairs, or the bigram tables, speak for are exempt.
        val typedFold = foldString(lowers[0])
        val pool = ArrayList<Cand>()
        var best = Float.NEGATIVE_INFINITY
        for (c in cands.values) {
            val w = c.word
            if (w.length <= n || !isWordChar(w[n]) || !foldString(w).startsWith(typedFold)) continue
            pool += c
            if (!c.fromUser && !c.bigramApplied && c.score > best) best = c.score
        }
        val floor = maxOf(best - FLICK_DROP, FLICK_MIN_SCORE)
        val bestOfLetter = HashMap<Char, Cand>()
        for (c in pool) {
            if (!c.fromUser && !c.bigramApplied && c.score < floor) continue
            val key = Character.toLowerCase(c.word[n])
            val old = bestOfLetter[key]
            if (old == null || c.score > old.score) bestOfLetter[key] = c
        }
        return bestOfLetter.values.sortedByDescending { it.score }.map { it.toSuggestion(style, null).copy(kind = SuggestionKind.COMPLETION) }
    }

    /** True if [word] continues [typed] letter for letter, ignoring case and accents ("ec" continues "école"). */
    fun continues(typed: String, word: String): Boolean {
        val t = foldString(nfc(typed).lowercase())
        val w = foldString(nfc(word).lowercase())
        return w.length > t.length && w.startsWith(t)
    }

    /**
     * Builds ahead what [flickWords] needs for an empty word, so the first flick does not: the table of the best words per
     * first letter (a few milliseconds, once per engine) when the 0.1.6 rule is wanted ([fillEveryKey], also [fillerWords])
     * or the dictionary has no word pairs, or its keys are topped up ([frequentFill]: [flickWords] with `topUp` or without
     * `dictionaryPairs`), as the keys are filled from that table; and the dictionaries' sentence starters.
     */
    fun warmUp(fillEveryKey: Boolean = true, frequentFill: Boolean = false) {
        for (d in dictionaries) d.sentenceStarters()
        if (fillEveryKey || frequentFill || !dictionaries[0].hasBigrams) firstLetterBest
    }

    private fun addStarterEvidence(cands: HashMap<String, Cand>) {
        for ((i, dict) in dictionaries.withIndex()) {
            val penalty = if (i == 0) 0f else config.secondaryDictionaryPenalty * i
            for (f in dict.sentenceStarters()) {
                if (UnpromptedWords.blocked(f.word)) continue
                val bonus = bigramBonus(f.probability)
                val existing = cands[f.word]
                if (existing != null) {
                    if (!existing.bigramApplied) {
                        existing.score += bonus
                        existing.bigramApplied = true
                    }
                } else {
                    val node = dict.find(f.word)
                    if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) continue
                    val c = Cand(f.word, dict.freqAt(node) / 32f - config.completionPenalty * f.word.length - penalty + bonus, 0f, f.word.length, dict, node, null, false)
                    c.bigramApplied = true
                    cands[f.word] = c
                }
            }
        }
    }

    /** The best word per first letter of each dictionary, in the scale of [predict]'s scores; built once, on first use. */
    private val firstLetterBest: List<List<LetterWord>> by lazy {
        dictionaries.map { dict ->
            val sink = LetterBest(dict, 0, config, 0f)
            TrieSearch.allWords(dict, sink)
            val out = ArrayList<LetterWord>()
            sink.forEachSlot { k -> out += LetterWord(sink.words[k]!!, sink.nodes[k], sink.scores[k], sink.extras[k]) }
            out
        }
    }

    private class LetterWord(val word: String, val node: Int, val score: Float, val extra: Int)

    /**
     * Keeps the [PER_LETTER] best-scoring words for each letter at position [n], so one walk over a subtree answers all
     * letters, and a word of a letter that is not its best by frequency can still win once the user's evidence is added.
     */
    private class LetterBest(val dict: KdicDictionary, var n: Int, val config: PredictionConfig, val penalty: Float) : CandidateSink {
        private val symbols = dict.alphabetChars.size
        val words = arrayOfNulls<String>(symbols * PER_LETTER)
        val scores = FloatArray(words.size)
        val nodes = IntArray(words.size)
        val costs = FloatArray(words.size)
        val extras = IntArray(words.size)
        val sizes = IntArray(symbols)

        /** The summed frequency (as a probability, see [pow10]) of every word offered, the typed word itself included. */
        var mass = 0f

        /** Empties the sink for another walk, the next letter being at [n] (the buffers are reused, see FlickScratch). */
        fun reset(n: Int) {
            this.n = n
            mass = 0f
            sizes.fill(0)
            words.fill(null)
        }

        override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
            mass += WORD_PROBABILITY[freq]
            if (len <= n || config.suppressOffensive && flags and WordFlags.OFFENSIVE != 0) return
            val c = buf[n]
            if (!isWordChar(c)) return
            val sym = dict.symbolOfChar(c)
            if (sym < 0 || sym >= symbols) return
            val score = freq / 32f - config.costWeight * cost - config.completionPenalty * extra - penalty
            val base = sym * PER_LETTER
            var size = sizes[sym]
            for (i in 0 until size) {
                if (nodes[base + i] == node) {
                    if (score <= scores[base + i]) return
                    for (j in i until size - 1) move(base + j + 1, base + j)
                    size--
                    break
                }
            }
            if (size == PER_LETTER && score <= scores[base + size - 1]) return
            var pos = size
            while (pos > 0 && scores[base + pos - 1] < score) pos--
            if (size == PER_LETTER) size--
            for (j in size downTo pos + 1) move(base + j - 1, base + j)
            words[base + pos] = String(buf, 0, len)
            scores[base + pos] = score; nodes[base + pos] = node; costs[base + pos] = cost; extras[base + pos] = extra
            sizes[sym] = size + 1
        }

        private fun move(from: Int, to: Int) {
            words[to] = words[from]; scores[to] = scores[from]; nodes[to] = nodes[from]; costs[to] = costs[from]; extras[to] = extras[from]
        }

        /** The slots in use, as indices into the arrays. */
        inline fun forEachSlot(action: (Int) -> Unit) {
            for (sym in 0 until symbols) for (k in 0 until sizes[sym]) action(sym * PER_LETTER + k)
        }
    }

    // ---------------------------------------------------------------------------------------------------------------

    /**
     * "weiss" for "wei\u00df": Swiss spelling and plain keyboards write ss for \u00df. A dictionary word that differs from the typed
     * one only by that is offered cheaply, but never applied automatically (it is correct in Switzerland).
     */
    private fun addEszettVariant(cands: HashMap<String, Cand>, dict: KdicDictionary, lower: String, index: Int) {
        if (lower.indexOf("ss") < 0 || dict.symbolOfChar('\u00df') < 0) return
        val variant = lower.replace("ss", "\u00df")
        val node = dict.find(variant)
        if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) return
        val cost = ESZETT_COST
        val penalty = if (index == 0) 0f else config.secondaryDictionaryPenalty * index
        val c = Cand(variant, dict.freqAt(node) / 32f - config.costWeight * cost - penalty, cost, 0, dict, node, null, false)
        c.eszettVariant = true
        merge(cands, c)
    }

    private fun merge(map: HashMap<String, Cand>, c: Cand) {
        val old = map[c.word]
        if (old == null || c.score > old.score) {
            if (old != null && old.fromUser) c.fromUser = true
            map[c.word] = c
        }
    }

    private fun addBigramEvidence(
        cands: HashMap<String, Cand>, prevKey: String, lowers: Array<String>, typed: String, dictionaryPairs: Boolean = true,
        /** True with a next-word model ([addModelEvidence]): the main dictionary's pairs are the model's to use, the others' still count. */
        mainPairsFromModel: Boolean = false,
    ) {
        val typedFold = foldString(lowers[0])
        // dictionary bigrams
        for ((i, dict) in dictionaries.withIndex()) {
            if (!dict.hasBigrams || !dictionaryPairs || (mainPairsFromModel && i == 0)) continue
            val penalty = if (i == 0) 0f else config.secondaryDictionaryPenalty * i
            for (f in dict.followersOf(prevKey.lowercase(dict.locale))) {
                if (typedFold.isEmpty() && UnpromptedWords.blocked(f.word)) continue // with nothing typed: never unprompted
                val bonus = bigramBonus(f.probability)
                val existing = cands[f.word]
                if (existing != null) {
                    if (!existing.bigramApplied) {
                        existing.score += bonus
                        existing.bigramApplied = true
                    }
                } else if (foldString(f.word).startsWith(typedFold)) {
                    val node = dict.find(f.word)
                    if (node < 0 || (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0)) continue
                    val extra = f.word.length - typedFold.length
                    val c = Cand(f.word, dict.freqAt(node) / 32f - config.completionPenalty * extra - penalty + bonus, 0f, extra, dict, node, null, false)
                    c.bigramApplied = true
                    cands[f.word] = c
                }
            }
        }
        // the user's own pairs
        if (user != null) {
            for ((w, weight) in user.followersOf(prevKey)) {
                val bonus = minOf(2.5f, 0.8f + 0.5f * log2(1f + weight))
                val existing = cands[w]
                if (existing != null) {
                    existing.score += bonus
                    existing.fromUser = true
                } else if (foldString(w).startsWith(typedFold)) {
                    for (dict in dictionaries) {
                        val node = dict.find(w)
                        if (node >= 0) {
                            if (config.suppressOffensive && dict.flagsAt(node) and WordFlags.OFFENSIVE != 0) break
                            val extra = w.length - typedFold.length
                            cands[w] = Cand(w, dict.freqAt(node) / 32f - config.completionPenalty * extra + bonus, 0f, extra, dict, node, null, true)
                            break
                        }
                    }
                }
            }
        }
    }

    private fun bigramBonus(p: Float): Float = maxOf(0f, config.bigramBonus + 0.3f * log2(p))

    /** Returns the winning candidate and, for case-only fixes, the exact text to use. */
    private fun decideAutoCorrect(
        typed: String, typedKey: String, style: CaseStyle, typedValid: Boolean, typedZipf: Float, otherZipf: Float,
        ranked: List<Cand>, atSentenceStart: Boolean, taps: TouchEvidence? = null, tapOffset: Int = 0,
    ): Pair<Cand, String?>? {
        val n = typedKey.length

        // 1. contractions that are also words ("cant", "wont") and capitalisation of known spellings
        val en = englishDictionary
        if (en != null && style != CaseStyle.UPPER) {
            val target = FORCED_CONTRACTIONS[typedKey]
            // an English rule: only when English is the primary language, or no other active dictionary has the word
            // ("cant" or "wont" may be ordinary words of another language the user writes in)
            val englishRules = en === dictionaries.first() || dictionaries.none { it !== en && it.contains(typedKey.lowercase(it.locale)) }
            if (target != null && englishRules) {
                val node = en.find(target)
                if (node >= 0 && user?.isLearnedWord(typedKey) != true) {
                    return Cand(target, 100f, 0f, 0, en, node, null, false).also { it.forced = true } to null
                }
            }
        }
        if (config.fixKnownCapitalisation && style == CaseStyle.LOWER && typedValid) {
            for (dict in dictionaries) {
                val lower = typed.lowercase(dict.locale)
                val node = dict.find(lower)
                if (node < 0) continue
                val shown = dict.displayFormAt(node, lower)
                if (shown != typed && dict.flagsAt(node) and WordFlags.OFFENSIVE == 0) {
                    return Cand(lower, 100f, 0f, 0, dict, node, shown, false).also { it.forced = true } to shown
                }
                break
            }
        }

        // 2. real corrections
        if (typedKey.endsWith('\'') || typedKey.endsWith('\u2019')) return null // "parents'": possessive plural, not a typo
        if (n < 3 && typedValid) return null
        if (style == CaseStyle.UPPER || style == CaseStyle.MIXED) return null
        if (style == CaseStyle.CAPITALISED && !atSentenceStart) return null
        if (typedValid && typedZipf >= config.validWordProtectZipf) return null
        var budget = config.autoCorrectBudget(n)

        var best: Cand? = null
        var second = -Float.MAX_VALUE
        var sure = false
        for (c in ranked) {
            val isCorrection = c.extra == 0 && c.cost > 0f
            if (best == null) {
                if (isCorrection && c.apostropheOnly && !typedValid) {
                    best = c // "im" -> "I'm": adding the apostrophe is the whole difference (never for a real word: "brides" stays)
                } else if (isCorrection) {
                    // every letter it changes was tapped near the key of the letter it becomes: a slip the taps themselves show,
                    // so a two-letter word ("od" -> "of") and a less frequent word may be fixed too
                    // ([taps] is null for a word of another enabled language)
                    sure = taps != null && !typedValid && spatiallySure(taps, tapOffset, typedKey, c.word)
                    val minZipf = if (sure) minOf(config.autoCorrectMinZipf, config.spatialSureMinZipf) else config.autoCorrectMinZipf
                    if (sure && n == 2) budget = config.spatialSureCost
                    if (budget <= 0f || c.cost > budget || c.zipf() < minZipf) return null
                    if (typedValid && c.zipf() - typedZipf < config.rareValidMargin) return null
                    if (c.cost > 0.75f && typedValid) return null
                    best = c
                } else {
                    // the best-scoring candidate is not a correction: do not auto-correct
                    return null
                }
            } else {
                second = c.score
                break
            }
        }
        val b = best ?: return null
        var margin = config.autoCorrectMargin
        if (config.slipGuards && neighbours.letters.isNotEmpty() && !b.forced) {
            // a letter the taps show was slipped is a likely slip, the first letter too
            val likely = sure || Slips.classify(typedKey, b.word, neighbours).likely
            if (n <= config.shortWordMaxLetters && (!likely || b.zipf() < config.shortWordMinZipf)) return null
            margin = if (likely) config.slipMargin else config.unlikelySlipMargin
        }
        // a real contraction without its apostrophe ("dont", "thatd") needs only a small lead; the other words that differ by an
        // apostrophe alone ("andreas" -> "andrea's", "havnt") keep the normal margin
        if (config.slipGuards && b.apostropheOnly && !typedValid) {
            margin = if (b.word in CONTRACTION_FORMS) minOf(margin, config.contractionMargin) else config.autoCorrectMargin
        }
        if (b.score - second < margin) return null
        // a word of another enabled language is left alone unless the correction is clearly more frequent than it; a contraction
        // without its apostrophe is an English-only matter and not stopped by it
        if (otherZipf >= 0f && !b.forced && !(b.apostropheOnly && !typedValid && b.word in CONTRACTION_FORMS) && otherZipf >= b.zipf() - config.otherLanguageMargin) return null
        if (b.eszettVariant) return null
        // dropping a typed apostrophe is never the fix ("ma'am" -> "mama", "kids'" -> "kids")
        if (b.word.count { it == '\'' } < typedKey.count { it == '\'' || it == '\u2019' }) return null
        return b to null
    }

    /**
     * "Catch slips when typing quickly" (docs/AUTOCORRECT.md): a correction the rules of [decideAutoCorrect] did not make,
     * for a typed word that is no word of another enabled language nor learned. Noisy channel: the candidates are already
     * ranked by frequency, sentence and how likely the slips are ([TopK]: Zipf - costWeight x edit cost, with each substituted
     * letter costed by where it was tapped), so what is decided here is only how sure that ranking must be to act on it.
     *
     *  * A slip the taps support ([strongSlip]): a smaller lead, a larger budget and a rarer word than [decideAutoCorrect]
     *    asks, never in a two-letter word; only into a word that is a known pair after the word before it.
     *  * A rare real word for a much more frequent one the taps support ([strongRealWord]), the same way.
     *  * A missed space ([splitSpace]), only when the caller allows it ([strongSpace]: the languages in
     *    [StrongCorrection.SPACE_LANGUAGES] alone).
     *
     * A one-letter word and a capitalised word inside a sentence (a name, mostly) are left exactly as 0.1.33 leaves them; a
     * capitalised word at the start of a sentence gets no slip correction here either.
     */
    private fun decideStrong(
        typed: String, typedKey: String, style: CaseStyle, typedValid: Boolean, typedZipf: Float, otherZipf: Float, ranked: List<Cand>,
        atSentenceStart: Boolean, taps: TouchEvidence?, tapOffset: Int, prevKey: String?, strongSpace: Boolean,
    ): Pair<Cand, String?>? {
        val n = typedKey.length
        if (otherZipf >= 0f || n < 2) return null
        if (style == CaseStyle.UPPER || style == CaseStyle.MIXED) return null
        if (typedKey.endsWith('\'') || typedKey.endsWith('\u2019')) return null
        if (inSpatialGuards(typed)) return null
        // a capital inside a sentence is a name, mostly: as in 0.1.33, never corrected
        if (style == CaseStyle.CAPITALISED && !atSentenceStart) return null
        if (typedValid) return if (user?.isLearnedWord(typedKey) == true) null else strongRealWord(typedKey, n, typedZipf, ranked, taps, tapOffset, prevKey)?.let { it to null }
        if (style != CaseStyle.CAPITALISED) strongSlip(typedKey, n, ranked, taps, tapOffset, prevKey)?.let { return it to null }
        if (!strongSpace || dictionaries.first().language !in StrongCorrection.SPACE_LANGUAGES) return null
        return splitSpace(typedKey, style, ranked, taps, tapOffset, prevKey)
    }

    /**
     * A slip in a word that is no word: the best candidate is a correction of the same length whose every changed letter the
     * taps support ([tapSupport]). It needs a lead of [StrongCorrection.margin], may cost [StrongCorrection.budgetScale] times
     * the budget and be as rare as [StrongCorrection.slipMinZipf]; never a two-letter word (Hinglish "ke" is no "me"),
     * and only into a word the dictionary's word pairs know after the word before it ([StrongCorrection.needsPair]). Never a
     * capitalised word, even at the start of a sentence: a name typed right is often no word ("Kaja" is no "Naja").
     */
    private fun strongSlip(typedKey: String, n: Int, ranked: List<Cand>, taps: TouchEvidence?, tapOffset: Int, prevKey: String?): Cand? {
        val best = ranked.firstOrNull() ?: return null
        if (best.extra != 0 || best.cost <= 0f || best.apostropheOnly || best.eszettVariant || best.forced) return null
        if (best.word.indexOf(' ') >= 0) return null
        if (best.word.count { it == '\'' } < typedKey.count { it == '\'' || it == '\u2019' }) return null
        val second = ranked.getOrNull(1)?.score ?: -Float.MAX_VALUE
        val z = best.zipf()
        val spatial = tapSupport(best.word, typedKey, taps, tapOffset)
        // without the taps' support the rules of 0.1.33 already said no
        if (spatial.isNaN()) return null
        if (best.score - second < config.strong.margin) return null
        // a two-letter word that is no word is left to the rules of 0.1.33: it is often a word of another language ("alert ke
        // kiye" is no "alert me kiye")
        if (n == 2) return null
        if (best.cost > config.autoCorrectBudget(n) * config.strong.budgetScale + 1e-4f) return null
        if (z < config.strong.slipMinZipf) return null
        if (!pairOk(prevKey, best.word)) return null
        return best
    }

    /**
     * How [word] is supported by where the letters of [typedKey] were tapped: the summed spatial cost of the letters it changes,
     * when it has the same length, changes at least one letter, every changed letter has a tap and each costs at most [StrongCorrection.tapMax]
     * (tapped near the key it becomes) and no letter only gains or loses an accent; NaN otherwise.
     */
    private fun tapSupport(word: String, typedKey: String, taps: TouchEvidence?, tapOffset: Int): Float {
        if (taps == null || word.length != typedKey.length) return Float.NaN
        var spatial = 0f
        var changed = 0
        for (j in typedKey.indices) {
            if (word[j] == typedKey[j]) continue
            // an accent put in or taken out is no slip a tap explains ("dallé" is not "dalle")
            if (Folding.fold(word[j]) == Folding.fold(typedKey[j])) return Float.NaN
            changed++
            val p = taps.penalty(tapOffset + j, word[j])
            if (p.isNaN()) return Float.NaN
            val cost = config.spatialCosts.cost(p)
            if (cost > config.strong.tapMax + 1e-4f) return Float.NaN
            spatial += cost
        }
        return if (changed > 0) spatial else Float.NaN
    }

    /**
     * A slip that spelled a rare real word ("og" for "of"): the typed word is rarer than [StrongCorrection.realMaxZipf], the
     * correction at least [StrongCorrection.realGap] more frequent, every letter it changes was tapped near its key (a
     * two-letter word as near as [StrongCorrection.shortSure]), and the correction is a known pair after the word before it
     * ([StrongCorrection.needsPair]). Never when the dictionary knows the typed word after the word before it.
     */
    private fun strongRealWord(typedKey: String, n: Int, typedZipf: Float, ranked: List<Cand>, taps: TouchEvidence?, tapOffset: Int, prevKey: String?): Cand? {
        if (taps == null || typedZipf > config.strong.realMaxZipf) return null
        if (knownPair(prevKey, typedKey)) return null
        val best = ranked.firstOrNull() ?: return null
        if (best.extra != 0 || best.cost <= 0f || best.apostropheOnly || best.eszettVariant || best.forced || best.dict == null) return null
        val spatial = tapSupport(best.word, typedKey, taps, tapOffset)
        if (spatial.isNaN() || (n == 2 && spatial > config.strong.shortSure + 1e-4f)) return null
        val z = best.zipf()
        if (z - typedZipf < config.strong.realGap || z < config.shortWordMinZipf) return null
        val second = ranked.getOrNull(1)?.score ?: -Float.MAX_VALUE
        if (best.score - maxOf(second, typedZipf) < config.strong.margin) return null
        if (!pairOk(prevKey, best.word)) return null
        return best
    }

    /**
     * "More slips caught when typing in a hurry" (docs/AUTOCORRECT.md, "Hurried typing"): a word that is no word of any enabled
     * language nor learned, of three letters or more, whose best candidate changes only letters the taps support
     * ([HurriedCorrection.tapMax] each) and scores at least [HurriedCorrection.minScore] with a lead of
     * [HurriedCorrection.margin]. A capitalised word inside a sentence only when the first enabled language capitalises its
     * nouns ([HurriedCorrection.NOUN_LANGUAGES]), with [HurriedCorrection.nounMinScore].
     */
    private fun decideHurried(
        typed: String, typedKey: String, style: CaseStyle, typedValid: Boolean, otherZipf: Float, ranked: List<Cand>,
        atSentenceStart: Boolean, taps: TouchEvidence, tapOffset: Int, typedScore: Float?, prevKey: String?,
    ): Cand? {
        val h = config.hurried
        val n = typedKey.length
        if (otherZipf >= 0f || n < 3) return null
        if (typedValid) return hurriedRealWord(typed, typedKey, style, ranked, atSentenceStart, taps, tapOffset, typedScore, prevKey)
        if (style == CaseStyle.UPPER || style == CaseStyle.MIXED) return null
        if (typedKey.endsWith('\'') || typedKey.endsWith('\u2019')) return null
        if (inSpatialGuards(typed)) return null
        if (user?.isLearnedWord(typedKey) == true) return null
        val best = ranked.firstOrNull() ?: return null
        if (best.extra != 0 || best.cost <= 0f || best.apostropheOnly || best.eszettVariant || best.forced || best.dict == null) return null
        if (best.word.indexOf(' ') >= 0) return null
        if (best.word.count { it == '\'' } < typedKey.count { it == '\'' || it == '\u2019' }) return null
        var minScore = h.minScore
        var tapMax = h.tapMax
        var noun = false
        if (style == CaseStyle.CAPITALISED && !atSentenceStart) {
            // a capital inside a sentence is a name, mostly; a noun where nouns take one (the dictionaries of those languages
            // hold their nouns in lower case, so the capital itself cannot tell a noun from a name)
            if (!h.nouns || dictionaries.first().language !in HurriedCorrection.NOUN_LANGUAGES) return null
            minScore = h.nounMinScore
            tapMax = h.nounTapMax
            noun = true
        } else if (style == CaseStyle.CAPITALISED && !h.capitalisedAtStart) return null
        if (n < h.minLength) return null
        if (hurriedSupport(best.word, typedKey, taps, tapOffset, tapMax).isNaN()) return null
        // two slips in a short word are rare; a short word of another language one or two keys from a word is not ("vous": "boys")
        if (n < h.oneSlipUnder && changedLetters(best.word, typedKey) > 1) return null
        if (best.zipf() < h.minZipf || best.score < minScore) return null
        // a name, as often as a noun: below [HurriedCorrection.nounPairUnder] only a noun the pairs know after the word before
        if (noun && best.score < h.nounPairUnder && !knownPair(prevKey, best.word)) return null
        val second = ranked.getOrNull(1)?.score ?: -Float.MAX_VALUE
        if (best.score - second < h.margin) return null
        return best
    }

    /**
     * A slip that spelled a real word: the best candidate changes only letters tapped towards its keys
     * ([HurriedCorrection.realTapMax] each) and beats the typed word, with its frequency and its fit after the word before it,
     * by [HurriedCorrection.realGap].
     */
    private fun hurriedRealWord(
        typed: String, typedKey: String, style: CaseStyle, ranked: List<Cand>, atSentenceStart: Boolean, taps: TouchEvidence,
        tapOffset: Int, typedScore: Float?, prevKey: String?,
    ): Cand? {
        val h = config.hurried
        if (!h.realWords || typedKey.length < h.realMinLength) return null
        if (style != CaseStyle.LOWER && !(style == CaseStyle.CAPITALISED && atSentenceStart)) return null
        if (typedKey.indexOf('\'') >= 0 || typedKey.indexOf('\u2019') >= 0) return null
        if (inSpatialGuards(typed) || user?.isLearnedWord(typedKey) == true) return null
        val t = typedScore ?: return null
        val best = ranked.firstOrNull() ?: return null
        if (best.extra != 0 || best.cost <= 0f || best.apostropheOnly || best.eszettVariant || best.forced || best.dict == null) return null
        if (best.word.indexOf(' ') >= 0 || best.word.indexOf('\'') >= 0) return null
        val spatial = hurriedSupport(best.word, typedKey, taps, tapOffset, h.realTapMax)
        if (spatial.isNaN()) return null
        if (best.zipf() < h.realMinZipf || best.score - t < h.realGap) return null
        if (h.realNeedsPair && (!knownPair(prevKey, best.word) || knownPair(prevKey, typedKey))) return null
        val second = ranked.getOrNull(1)?.score ?: -Float.MAX_VALUE
        if (best.score - second < h.margin) return null
        return best
    }

    /** How many letters [word] has that [typedKey] has not, place by place (the same length). */
    private fun changedLetters(word: String, typedKey: String): Int {
        var c = 0
        for (j in typedKey.indices) if (j < word.length && word[j] != typedKey[j]) c++
        return c
    }

    /** [tapSupport] with [HurriedCorrection.tapMax]: the summed spatial cost of the changed letters, or NaN. */
    private fun hurriedSupport(word: String, typedKey: String, taps: TouchEvidence, tapOffset: Int, tapMax: Float = config.hurried.tapMax): Float {
        if (word.length != typedKey.length) return Float.NaN
        var spatial = 0f
        var changed = 0
        for (j in typedKey.indices) {
            if (word[j] == typedKey[j]) continue
            if (Folding.fold(word[j]) == Folding.fold(typedKey[j])) return Float.NaN
            changed++
            val p = taps.penalty(tapOffset + j, word[j])
            if (p.isNaN()) return Float.NaN
            val cost = config.spatialCosts.cost(p)
            if (cost > tapMax + 1e-4f) return Float.NaN
            spatial += cost
        }
        return if (changed > 0) spatial else Float.NaN
    }

    /** Whether [word] may be the correction after [prevKey]: always, or with [StrongCorrection.needsPair] only a [knownPair]. */
    private fun pairOk(prevKey: String?, word: String): Boolean = !config.strong.needsPair || knownPair(prevKey, word)

    /** Whether a dictionary's word pairs know [word] after [prevKey] (never at the start of a text: there is no word before). */
    private fun knownPair(prevKey: String?, word: String): Boolean {
        if (prevKey == null) return false
        for (d in dictionaries) if (d.hasBigrams && d.pairProbability(prevKey.lowercase(d.locale), word) > 0f) return true
        return false
    }

    /**
     * A missed space: [typedKey] is two words of the layout's language run together ("ofthe"), or two words with the letter
     * between them tapped low on the bottom row, where the finger meant the space bar ("ofvthe"). Both words must be frequent
     * ([StrongCorrection.spaceMinZipf]) and a pair the dictionary's word pairs know, and the pair, with the missed space
     * costed as a missed letter (or a slip onto the space bar), must beat the best single word by [StrongCorrection.spaceMargin]
     * (log10). A word of a language that writes compounds ("Hausboot") is no known pair, so it is left alone. Only with the
     * taps of the word (none for a hardware keyboard or a word reopened after a cursor move).
     */
    private fun splitSpace(typedKey: String, style: CaseStyle, ranked: List<Cand>, taps: TouchEvidence?, tapOffset: Int, prevKey: String?): Pair<Cand, String?>? {
        val dict = dictionaries.first()
        val n = typedKey.length
        // from taps only, as the rest of this setting: not for a hardware keyboard nor a word reopened after a cursor move
        if (taps == null || !dict.hasBigrams || n < 3 || typedKey.indexOf('\'') >= 0 || typedKey.indexOf('\u2019') >= 0) return null
        var bestLog = -Float.MAX_VALUE
        var bestA = ""
        var bestB = ""
        var bestNodeA = -1
        var bestNodeB = -1
        fun consider(a: String, b: String, cost: Float) {
            val na = dict.find(a)
            if (na < 0) return
            val nb = dict.find(b)
            if (nb < 0) return
            if (dict.flagsAt(na) and WordFlags.OFFENSIVE != 0 || dict.flagsAt(nb) and WordFlags.OFFENSIVE != 0) return
            val za = dict.freqAt(na) / 32f
            val zb = dict.freqAt(nb) / 32f
            if (minOf(za, zb) < config.strong.spaceMinZipf) return
            // a space simply not there: one of the words must be among the most frequent ("ofthe", "tothe"), so an unknown
            // compound of two ordinary words ("dataset") is left as typed
            if (cost == config.costs.missingLetter && maxOf(za, zb) < config.strong.spaceCommonZipf) return
            if ((a.length == 1 && za < STRONG_SPACE_SINGLE_ZIPF) || (b.length == 1 && zb < STRONG_SPACE_SINGLE_ZIPF)) return
            val p = dict.pairProbability(a, b)
            if (p <= 0f) return
            // and the first word must go with the word before it ("disfrutaron muchas" is no "disfrutaron much as"), so
            // never at the start of a text ("Muchas de" is no "Much as de")
            if (config.strong.spaceNeedsPrevious && !knownPair(prevKey, a)) return
            val log = (za - 9f) + log10(p) - config.costWeight * cost
            if (log > bestLog) {
                bestLog = log
                bestA = a
                bestB = b
                bestNodeA = na
                bestNodeB = nb
            }
        }
        for (i in 1 until n) consider(typedKey.substring(0, i), typedKey.substring(i), config.costs.missingLetter)
        if (taps != null) {
            for (i in 1 until n - 1) {
                val low = taps.lowInBottomRow(tapOffset + i)
                if (low.isNaN() || low < config.strong.spaceLow) continue
                consider(typedKey.substring(0, i), typedKey.substring(i + 1), config.costs.adjacentSubstitution)
            }
        }
        if (bestNodeA < 0) return null
        val single = ranked.firstOrNull { it.extra == 0 && it.word.indexOf(' ') < 0 }
        if (single != null) {
            val singleLog = (single.zipf() - 9f) - config.costWeight * single.cost
            if (bestLog - singleLog < config.strong.spaceMargin) return null
        }
        val text = style.apply(dict.displayFormAt(bestNodeA, bestA), bestA, dict.locale) + " " + dict.displayFormAt(bestNodeB, bestB)
        val c = Cand("$bestA $bestB", FORCED_SCORE, config.costs.missingLetter, 0, dict, bestNodeA, null, false).also { it.forced = true }
        return c to text
    }

    private fun log10(x: Float): Float = Math.log10(x.toDouble()).toFloat()

    private fun inSpatialGuards(typed: String): Boolean {
        for (d in spatialGuards) if (d.contains(typed.lowercase(d.locale))) return true
        return false
    }

    /**
     * [word] differs from [typed] (same length) only in letters whose taps make the change cheap: together they cost at most
     * [PredictionConfig.spatialSureCost], every one of them judged by where it was tapped.
     */
    private fun spatiallySure(taps: TouchEvidence, offset: Int, typed: String, word: String): Boolean {
        if (word.length != typed.length || config.spatialSureCost <= 0f) return false
        var total = 0f
        var changed = 0
        for (j in typed.indices) {
            if (Folding.fold(word[j]) == Folding.fold(typed[j])) continue
            val p = taps.penalty(offset + j, word[j])
            if (p.isNaN()) return false
            total += config.spatialCosts.cost(p)
            changed++
        }
        return changed > 0 && total <= config.spatialSureCost + 1e-4f
    }

    /** [taps] from [offset] on are the letters of [lower], one for one (accents, case and the apostrophe's shape aside). */
    private fun spells(taps: TouchEvidence, offset: Int, lower: String): Boolean {
        if (offset < 0 || taps.length - offset != lower.length) return false
        for (j in lower.indices) {
            val a = taps.letterAt(offset + j).let { if (it == '\u2019') '\'' else it }
            if (Folding.fold(a.lowercaseChar()) != Folding.fold(lower[j])) return false
        }
        return true
    }

    private fun isWordLike(s: String): Boolean {
        var letters = 0
        for (c in s) {
            if (Character.isLetter(c)) letters++
            else if (c == '\'' || c == '’' || c == '\u00b7') continue // apostrophes and the Catalan middle dot (col·legi)
            else {
                val t = Character.getType(c)
                if (t != Character.NON_SPACING_MARK.toInt() && t != Character.COMBINING_SPACING_MARK.toInt()) return false
            }
        }
        return letters > 0
    }

    private fun nfc(s: String): String = if (Normalizer.isNormalized(s, Normalizer.Form.NFC)) s else Normalizer.normalize(s, Normalizer.Form.NFC)

    private fun normalisePrevious(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':')

    private fun foldString(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(Folding.fold(c))
        return sb.toString()
    }

    private fun log2(x: Float): Float = (Math.log(x.toDouble()) / LN2).toFloat()

    private fun pow10(x: Float): Float = Math.pow(10.0, x.toDouble()).toFloat()

    // ---------------------------------------------------------------------------------------------------------------

    private class Cand(
        val word: String,
        var score: Float,
        val cost: Float,
        val extra: Int,
        val dict: KdicDictionary?,
        val node: Int,
        val userForm: String?,
        var fromUser: Boolean,
    ) {
        var bigramApplied = false
        var apostropheOnly = false

        /** Differs from the typed word only by "ss" for "\u00df". */
        var eszettVariant = false

        /** Set for replacements that are corrections even though they cost nothing (contractions, capital letters). */
        var forced = false

        fun zipf(): Float = if (dict != null && node >= 0) dict.freqAt(node) / 32f else 4f

        fun display(style: CaseStyle): String {
            val shown = when {
                dict != null && node >= 0 -> dict.displayFormAt(node, word)
                userForm != null -> userForm
                else -> word
            }
            return style.apply(shown, word, dict?.locale ?: Locale.ROOT)
        }

        fun toSuggestion(style: CaseStyle, exact: String?): Suggestion {
            val text = exact ?: display(style)
            val kind = if (extra == 0 && (cost > 0f || forced)) SuggestionKind.CORRECTION else SuggestionKind.COMPLETION
            return Suggestion(text, score, kind, fromUser)
        }
    }

    private class TopK(
        val k: Int, val dict: KdicDictionary, val config: PredictionConfig, val penalty: Float,
    ) : CandidateSink {
        val scores = FloatArray(maxOf(k, 0))
        val nodes = IntArray(maxOf(k, 0))
        val costs = FloatArray(maxOf(k, 0))
        val extras = IntArray(maxOf(k, 0))
        val words = arrayOfNulls<String>(maxOf(k, 0))
        var size = 0

        override fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int) {
            if (k <= 0 || config.suppressOffensive && flags and WordFlags.OFFENSIVE != 0) return
            val score = freq / 32f - config.costWeight * cost - config.completionPenalty * extra - penalty
            if (size == k && score <= scores[size - 1]) return
            for (i in 0 until size) {
                if (nodes[i] == node) {
                    if (score <= scores[i]) return
                    remove(i)
                    break
                }
            }
            var pos = size
            while (pos > 0 && scores[pos - 1] < score) pos--
            if (size == k) {
                if (pos >= k) return
                size--
            }
            for (i in size downTo pos + 1) {
                scores[i] = scores[i - 1]; nodes[i] = nodes[i - 1]; costs[i] = costs[i - 1]
                extras[i] = extras[i - 1]; words[i] = words[i - 1]
            }
            scores[pos] = score; nodes[pos] = node; costs[pos] = cost; extras[pos] = extra
            words[pos] = String(buf, 0, len)
            size++
        }

        private fun remove(i: Int) {
            for (j in i until size - 1) {
                scores[j] = scores[j + 1]; nodes[j] = nodes[j + 1]; costs[j] = costs[j + 1]
                extras[j] = extras[j + 1]; words[j] = words[j + 1]
            }
            size--
        }
    }

    companion object {
        private val LN2 = Math.log(2.0)

        /** [nextWords] with a next-word model asks it for this many words more than wanted (some are left out). */
        private const val MODEL_EXTRA = 8

        /** With a next-word model, its likeliest completions of the typed letters that join the candidates. */
        private const val MODEL_NEW = 6

        /** The score of a correction made by a rule rather than by the ranking (as the forced contractions above have). */
        private const val FORCED_SCORE = 100f

        /** A frequency byte of the dictionary (32 x Zipf) as the share of all words: 10^(zipf - 9). */
        private val WORD_PROBABILITY = FloatArray(256) { Math.pow(10.0, it / 32.0 - 9.0).toFloat() }

        /** How many words of each next letter [flickWords] keeps, so evidence about the second best can lift it. */
        private const val PER_LETTER = 3

        /** [flickWords] drops words more than this many score points below the best word of the prefix (rare names, codes). */
        private const val FLICK_DROP = 3.5f

        /** ... and words below this score at all, so a key with only such words shows nothing. */
        private const val FLICK_MIN_SCORE = 2.5f

        /** The most frequent words of a language without pairs rank below every contextual flick-up word: their share times this. */
        private const val FALLBACK_SCALE = 0.01f

        /** A letter, or a mark that belongs to one (a Devanagari vowel sign or virama is a letter of its own on the keyboard). */
        private fun isWordChar(c: Char): Boolean {
            if (Character.isLetter(c)) return true
            val t = Character.getType(c)
            return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()
        }

        /** "Catch slips when typing quickly": a one-letter word of a missed space ("a", "I") must be at least this frequent (Zipf). */
        private const val STRONG_SPACE_SINGLE_ZIPF = 6f

        /** Edit cost of writing "ss" for the German eszett. */
        private const val ESZETT_COST = 0.3f

        /**
         * English words that are also valid words but are far more often a missing-apostrophe contraction.
         * (Other apostrophe-less forms such as "dont" or "im" are not in the dictionary and are corrected by the
         * normal rule at a tiny cost.)
         */
        private val FORCED_CONTRACTIONS = mapOf("cant" to "can't", "wont" to "won't", "whats" to "what's")

        /**
         * The English contractions that get the small [PredictionConfig.contractionMargin] when typed without the apostrophe.
         * A closed list on purpose: the dictionary also holds possessives and noise forms ("andrea's", "havn't"), which must
         * not be produced by a typo-sized lead.
         */
        val CONTRACTION_FORMS: Set<String> = buildSet {
            addAll(listOf("don't", "doesn't", "didn't", "isn't", "aren't", "wasn't", "weren't", "hasn't", "haven't", "hadn't", "won't", "wouldn't",
                "shouldn't", "couldn't", "can't", "mustn't", "needn't", "i'm"))
            for (p in listOf("i", "you", "we", "they")) { add("$p've") }
            for (p in listOf("you", "we", "they")) add("$p're")
            for (p in listOf("would", "could", "should", "might", "must", "who")) add("$p've")
            for (p in listOf("i", "you", "he", "she", "it", "we", "they", "that", "there", "what", "who")) { add("$p'll"); add("$p'd") }
            for (p in listOf("it", "he", "she", "that", "what", "who", "there", "here", "where", "how", "when", "why", "let")) add("$p's")
        }
    }
}

/** The capitalisation pattern of a typed word, re-applied to suggestions. */
internal enum class CaseStyle {
    LOWER, CAPITALISED, UPPER, MIXED;

    /** [shown] is the dictionary spelling of [word] ("Paris", "iPhone", "the"). */
    fun apply(shown: String, word: String, locale: Locale): String = when (this) {
        LOWER, MIXED -> shown
        CAPITALISED -> if (shown == word) KdicDictionary.capitalise(shown, locale) else shown
        UPPER -> shown.uppercase(locale)
    }

    companion object {
        fun of(typed: String): CaseStyle {
            var upper = 0
            var lower = 0
            var firstUpper = false
            var seen = 0
            for (c in typed) {
                if (!Character.isLetter(c)) continue
                if (Character.isUpperCase(c)) {
                    upper++
                    if (seen == 0) firstUpper = true
                } else if (Character.isLowerCase(c)) lower++
                seen++
            }
            return when {
                upper == 0 -> LOWER
                lower == 0 -> if (upper == 1) CAPITALISED else UPPER
                firstUpper && upper == 1 -> CAPITALISED
                else -> MIXED
            }
        }
    }
}
