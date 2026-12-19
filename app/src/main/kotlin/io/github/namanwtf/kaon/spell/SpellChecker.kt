package io.github.namanwtf.kaon.spell

import io.github.namanwtf.kaon.ime.Elision
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.SentenceCheck
import io.github.namanwtf.kaon.prediction.SuggestionKind

/**
 * One language's words for the spell checker: the dictionary shipped with the app for the language ([main]), and the other
 * switched-on languages of the same alphabet ([others]; they only make a word known, see [SpellLanguages.plan]).
 *
 * Any app may ask a spell checker about any word, without a permission, so nothing the user taught Kaon may come out of it.
 * The engine here is made without the user's learned data (it has no way to reach it): suggestions are only words of the
 * shipped dictionaries, only corrections (never completions of what was typed), never a learned word, own word, taught
 * correction or habit. [learned] (only with "Spell checker: accept my learned words" on) makes a word known and nothing else.
 */
class SpellLexicon(
    val language: String,
    private val main: KdicDictionary,
    others: List<KdicDictionary> = emptyList(),
    neighbours: KeyNeighbours = KeyNeighbours.NONE,
    /**
     * With "Spell checker: accept my learned words" on: true for a word the user taught Kaon in this language (learned, or one
     * of their own words). It only stops the word being marked; null (the setting off) leaves learned words out entirely.
     */
    private val learned: ((String) -> Boolean)? = null,
) {
    // no UserDictionary is given (nor any session of words typed lately): nothing it says can come from what the user typed
    private val engine = PredictionEngine(listOf(main), user = null, neighbours = neighbours, config = PredictionConfig(), session = null, otherLanguages = others)

    /** Whether learned words count ([learned] given): the lexicon is made again when the setting changes. */
    val acceptsLearned: Boolean get() = learned != null

    /**
     * True if [word] is a word: in the dictionary (any case: "Paris" and "paris"), a word of another switched-on language, or,
     * with [learned], a word the user taught Kaon. Also "l'homme" when "homme" is (elision, see [Elision]) and "John's" when
     * "John" is.
     */
    fun isKnown(word: String): Boolean {
        val w = word.replace('’', '\'')
        if (forms(w).any { engine.isValidWord(it) }) return true
        val l = learned ?: return false
        return forms(w).any { runCatching { l(it) }.getOrDefault(false) }
    }

    /** True if [word] (any case) is a word of the shipped dictionary of [language] itself: never a learned word. */
    fun isDictionaryWord(word: String): Boolean {
        val w = word.replace('’', '\'')
        return main.contains(w.lowercase(main.locale)) || main.contains(w)
    }

    /** [w], then the word after an elided article ("homme" in "l'homme"), then the name before a possessive ("John"). */
    private fun forms(w: String): Sequence<String> = sequence {
        yield(w)
        Elision.split(w, language)?.let { if (it.tail.isNotEmpty()) yield(it.tail) }
        if (w.length > 3 && (w.endsWith("'s") || w.endsWith("'S"))) yield(w.dropLast(2))
    }

    /**
     * Corrections for [word] (not known, see [isKnown]) from the shipped dictionaries: at most [max], in the case it was typed
     * in, and whether the first would be applied by auto-correct while typing ([Answer.recommended]). [previous] is the word
     * before it in the sentence. Completions of the word typed are never offered (a spelling fix is not a guess of what comes
     * next).
     */
    fun suggest(word: String, previous: String?, max: Int, atSentenceStart: Boolean): Answer {
        val parts = Elision.split(word, language)?.takeIf { it.tail.isNotEmpty() }
        val typed = parts?.tail ?: word
        val head = parts?.head.orEmpty()
        // more than wanted: the completions among them are dropped
        val p = engine.predict(typed, previous, maxOf(max, 1) + CANDIDATES_EXTRA, atSentenceStart)
        if (p.typedIsValid) return Answer(known = true, suggestions = emptyList(), recommended = false)
        val out = ArrayList<String>(max)
        for (s in p.suggestions) {
            if (out.size >= max) break
            if (s.kind != SuggestionKind.CORRECTION) continue
            val text = head + s.text
            if (text == word || text in out) continue
            out += text
        }
        val auto = p.autoCorrect
        val recommended = auto != null && auto.kind == SuggestionKind.CORRECTION && out.isNotEmpty() && out[0] == head + auto.text
        return Answer(known = false, suggestions = out, recommended = recommended)
    }

    /** What [suggest] found: the word is [known] after all (a word of another language), or its [suggestions]. */
    class Answer(val known: Boolean, val suggestions: List<String>, val recommended: Boolean)

    private companion object {
        const val CANDIDATES_EXTRA = 10
    }
}

/** Where the spell checker gets its words; the app's is [SpellResources], tests give their own. */
interface SpellLexicons {
    /** The user's switched-on languages that have a dictionary, as dictionary languages, in their order ([SpellLanguages.enabledLanguages]). */
    fun enabledLanguages(): List<String>

    /**
     * The words of [plan]: may read dictionaries (on the caller's thread, never the main one); null if the main language's
     * dictionary cannot be read.
     */
    fun lexicon(plan: SpellLanguages.Plan): SpellLexicon?

    /**
     * Which sentence checks are on: "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" ([SentenceCheck]).
     * Neither (the default, and both settings off) is the spell checker of 0.1.30.
     */
    fun sentenceChecks(): SentenceChecks = SentenceChecks.NONE
}

/**
 * The sentence checks the spell checker makes ([SentenceCheck]): the pairs by the sentence, the light grammar, and with
 * [deFr] ("Also das/dass, a/à and the like", only with [pairs]) the pairs of German and French text.
 */
data class SentenceChecks(val pairs: Boolean, val grammar: Boolean, val deFr: Boolean = false) {
    val any: Boolean get() = pairs || grammar

    companion object {
        val NONE = SentenceChecks(pairs = false, grammar = false)
    }
}

/**
 * The spell checker itself: what Android's spell checker service asks, answered with Kaon's dictionaries and auto-correct
 * engine, without Android types (the service turns the answers into Android's `SuggestionsInfo`).
 *
 * Nothing is learned, logged or kept from the text: it is looked at word by word, in memory, for the call only. Suggestions
 * come only from the shipped dictionaries ([SpellLexicon]). While Kaon is the keyboard and its current field is one where it
 * learns nothing (incognito, password, Kaon's own incognito switch; [isPrivate], see [SpellCheckGate] for its limits) there
 * is no answer at all. The work per call is capped ([Limits]) so a long text cannot keep the phone busy: words past the cap
 * get no answer.
 */
class KaonSpellChecker(
    private val lexicons: SpellLexicons,
    /** True while the field being typed in must not be looked at (see [SpellCheckGate]). */
    private val isPrivate: () -> Boolean = { SpellCheckGate.privateField },
    private val limits: Limits = Limits(),
    /** A clock in nanoseconds, for [Limits.timeBudgetMs]. */
    private val nanoTime: () -> Long = System::nanoTime,
    /**
     * Whether the app side can show a grammar mistake (Android 12 and later: `RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR`). False:
     * the sentence checks are never made, whatever the settings, and the answers are those of 0.1.30.
     */
    private val grammarShown: Boolean = false,
) {
    /** The caps on one call. */
    class Limits(
        /** Words looked at per call (all texts of the call together); the rest get no answer. */
        val maxWords: Int = 400,
        /** Typos given suggestions per call; later typos are still marked, without suggestions. */
        val maxSuggested: Int = 40,
        /** Suggestions per word, whatever the app asks for. */
        val maxSuggestions: Int = 5,
        /** Characters of a text looked at; the rest of a longer text gets no answer. */
        val maxTextLength: Int = 4000,
        /**
         * Time per call after which typos get no more suggestions, and after twice that no more words are looked at. Small:
         * Android's calls of one session come one after the other, so a long call delays the next text and cannot be cancelled.
         */
        val timeBudgetMs: Long = 150,
    )

    /**
     * The answer for one word: [Verdict.UNKNOWN] (not checked), [Verdict.KNOWN], [Verdict.TYPO] with [suggestions], or
     * [Verdict.GRAMMAR] with what should stand there ([suggestions], one, recommended).
     */
    class Answer(val verdict: Verdict, val suggestions: List<String> = emptyList(), val recommended: Boolean = false) {
        override fun toString(): String = "$verdict$suggestions${if (recommended) "!" else ""}"
    }

    enum class Verdict { UNKNOWN, KNOWN, TYPO, GRAMMAR }

    /** One word of a sentence and its answer: the characters [start] to [start] + [length] of the text. */
    class Placed(val start: Int, val length: Int, val answer: Answer)

    /** One call's budget: words, suggestions and time. [cancelled] stops it early (for callers that can cancel; tests). */
    private inner class Budget(private val cancelled: () -> Boolean) {
        private val startNs = nanoTime()
        var words = 0
        var suggested = 0

        private fun elapsedMs() = (nanoTime() - startNs) / 1_000_000L

        fun mayLook(): Boolean = !cancelled() && words < limits.maxWords && elapsedMs() < limits.timeBudgetMs * 2

        fun maySuggest(): Boolean = suggested < limits.maxSuggested && elapsedMs() < limits.timeBudgetMs
    }

    /**
     * Answers for single words ([words], one per entry of Android's word-level call), in the language [locale] (the session's,
     * see [SpellLanguages.ofLocale]), at most [max] suggestions each. [sequential]: the words follow each other in the text, so
     * each is read after the one before. Null entries: no answer (a private field, or past the cap). Never throws.
     */
    fun checkWords(words: List<String>, locale: String?, max: Int, sequential: Boolean, cancelled: () -> Boolean = { false }): List<Answer?> {
        if (isPrivate()) return words.map { null }
        val budget = Budget(cancelled)
        val enabled = lexicons.enabledLanguages()
        val session = SpellLanguages.sessionOf(locale, enabled)
        var previous: String? = null
        return words.map { raw ->
            if (!budget.mayLook()) return@map null
            val tokens = SpellText.tokens(raw.take(SpellText.MAX_WORD * 2), max = 4)
            val checked = tokens.filter { it.checked }
            val before = if (sequential) previous else null
            val answer = when {
                checked.isEmpty() -> Answer(Verdict.UNKNOWN)
                // one word, perhaps with punctuation around it: its own answer
                tokens.size == 1 -> answer(checked[0].text, before, before == null, session, enabled, max, budget)
                // several ("well-known"): a typo if one of them is, without suggestions for the whole
                else -> {
                    val parts = checked.map { answer(it.text, null, false, session, enabled, 0, budget) }
                    when {
                        parts.any { it.verdict == Verdict.TYPO } -> Answer(Verdict.TYPO)
                        parts.all { it.verdict == Verdict.KNOWN } -> Answer(Verdict.KNOWN)
                        else -> Answer(Verdict.UNKNOWN)
                    }
                }
            }
            previous = tokens.lastOrNull()?.text
            answer
        }
    }

    /**
     * Answers for the words of each of [texts] (Android's sentence-level call), with their places in the text. A private field
     * gives an empty list for every text; words past the cap are left out. Never throws.
     */
    fun checkSentences(texts: List<String>, locale: String?, max: Int, cancelled: () -> Boolean = { false }): List<List<Placed>> {
        if (isPrivate()) return texts.map { emptyList() }
        val budget = Budget(cancelled)
        val enabled = lexicons.enabledLanguages()
        val checks = if (grammarShown) lexicons.sentenceChecks() else SentenceChecks.NONE
        val session = SpellLanguages.sessionOf(locale, enabled)
        return texts.map { full ->
            val text = if (full.length > limits.maxTextLength) full.substring(0, limits.maxTextLength) else full
            val out = ArrayList<Placed>()
            val tokens = ArrayList<SpellToken>()
            var previous: SpellToken? = null
            for (t in SpellText.tokens(text, max = limits.maxWords)) {
                if (!budget.mayLook()) break
                val sentenceStart = previous == null || endsSentence(text, previous.end, t.start)
                val before = previous?.takeIf { !sentenceStart && it.checked }?.text
                val answer = if (!t.checked) Answer(Verdict.UNKNOWN) else answer(t.text, before, sentenceStart, session, enabled, max, budget)
                out += Placed(t.start, t.end - t.start, answer)
                tokens += t
                previous = t
            }
            if (checks.any && !cancelled()) withSentenceChecks(text, tokens, out, session, enabled, checks) else out
        }
    }

    /**
     * [placed] (the answers for [tokens] of [text], one each) with the mistakes of [SentenceCheck] marked as grammar: an English
     * text only (the session's language for the Latin alphabet), and only words that are not typos already. A small word typed
     * twice is one answer for both words ("the the" -> "the"). Reads the shipped English dictionary, never anything learned.
     */
    private fun withSentenceChecks(
        text: String, tokens: List<SpellToken>, placed: List<Placed>, session: String?, enabled: List<String>, checks: SentenceChecks,
    ): List<Placed> {
        val plan = SpellLanguages.plan(session, LATIN, enabled) ?: return placed
        val english = PredictionApplies.english(plan.main)
        // German and French text: the pairs by their own lists, with "Also das/dass, a/à and the like" (no grammar rules)
        val more = !english && checks.pairs && checks.deFr && PredictionApplies.more(plan.main)
        if (!english && !more) return placed
        val lexicon = lexicons.lexicon(plan) ?: return placed
        val words = ArrayList<SentenceCheck.Word>(tokens.size)
        for ((i, t) in tokens.withIndex()) {
            val joined = i > 0 && t.start > tokens[i - 1].end && (tokens[i - 1].end until t.start).all { text[it] == ' ' }
            words += SentenceCheck.Word(t.text, t.start, t.end, joined)
        }
        val found = if (more) SentenceCheck.checkPairs(text, words, plan.main) else SentenceCheck.check(text, words, lexicon::isDictionaryWord, checks.pairs, checks.grammar)
        if (found.isEmpty()) return placed
        val out = ArrayList<Placed>(placed.size)
        var k = 0
        for (f in found) {
            // a typo stays a typo: a word not in the dictionary is not judged as grammar
            if ((f.from..f.to).any { placed[it].answer.verdict == Verdict.TYPO }) continue
            while (k < f.from) out += placed[k++]
            val start = tokens[f.from].start
            out += Placed(start, tokens[f.to].end - start, Answer(Verdict.GRAMMAR, listOf(f.replacement), recommended = true))
            k = f.to + 1
        }
        while (k < placed.size) out += placed[k++]
        return out
    }

    private fun answer(
        word: String, previous: String?, atSentenceStart: Boolean, session: String?, enabled: List<String>, max: Int, budget: Budget,
    ): Answer {
        budget.words++
        val script = SpellLanguages.scriptOfWord(word) ?: return Answer(Verdict.UNKNOWN)
        val plan = SpellLanguages.plan(session, script, enabled) ?: return Answer(Verdict.UNKNOWN)
        val lexicon = lexicons.lexicon(plan) ?: return Answer(Verdict.UNKNOWN)
        if (lexicon.isKnown(word)) return Answer(Verdict.KNOWN)
        val wanted = max.coerceIn(0, limits.maxSuggestions)
        if (wanted == 0 || !budget.maySuggest()) return Answer(Verdict.TYPO)
        budget.suggested++
        val s = lexicon.suggest(word, previous, wanted, atSentenceStart)
        if (s.known) return Answer(Verdict.KNOWN)
        return Answer(Verdict.TYPO, s.suggestions, s.recommended)
    }

    /** True if the text between two words ([from] to [to]) ends a sentence: a full stop, question or exclamation mark. */
    private fun endsSentence(text: String, from: Int, to: Int): Boolean {
        for (k in from until minOf(to, text.length)) if (text[k] in SENTENCE_END) return true
        return false
    }

    private companion object {
        const val SENTENCE_END = ".!?…।؟。"
        const val LATIN = "latn"
    }

    /** The languages the sentence checks are for. */
    private object PredictionApplies {
        fun english(language: String): Boolean = io.github.namanwtf.kaon.prediction.ContextPairs.applies(language)
        fun more(language: String): Boolean = io.github.namanwtf.kaon.prediction.ContextPairs.appliesMore(language)
    }
}
