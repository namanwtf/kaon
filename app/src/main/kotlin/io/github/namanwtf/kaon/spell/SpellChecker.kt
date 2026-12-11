package io.github.namanwtf.kaon.spell

import io.github.namanwtf.kaon.ime.Elision
import io.github.namanwtf.kaon.prediction.PredictionEngine

/**
 * One language's words for the spell checker: Kaon's prediction engine over the language's dictionary, the user's learned
 * words and own words of that language ([user], read only: nothing is ever learned here), and the other switched-on
 * languages of the same alphabet (they only make a word known, see [SpellLanguages.plan]).
 */
class SpellLexicon(
    val language: String,
    private val engine: PredictionEngine,
    /** Whether the user's own corrections ("Learn from your corrections") are offered first, as on the suggestion bar. */
    private val ownCorrections: Boolean = false,
) {
    /**
     * True if [word] is a word: in the dictionary (any case: "Paris" and "paris"), learned, one of the user's own words, or a
     * word of another switched-on language. Also "l'homme" when "homme" is (elision, see [Elision]) and "John's" when "John" is.
     */
    fun isKnown(word: String): Boolean {
        val w = word.replace('’', '\'')
        if (engine.isValidWord(w)) return true
        Elision.split(w, language)?.let { if (it.tail.isNotEmpty() && engine.isValidWord(it.tail)) return true }
        if (w.length > 3 && (w.endsWith("'s") || w.endsWith("'S")) && engine.isValidWord(w.dropLast(2))) return true
        return false
    }

    /**
     * Kaon's suggestions for [word] (not known, see [isKnown]): at most [max], in the case it was typed in, and whether the first
     * would be applied by auto-correct while typing ([Answer.recommended]). [previous] is the word before it in the sentence.
     */
    fun suggest(word: String, previous: String?, max: Int, atSentenceStart: Boolean): Answer {
        val parts = Elision.split(word, language)?.takeIf { it.tail.isNotEmpty() }
        val typed = parts?.tail ?: word
        val head = parts?.head.orEmpty()
        var p = engine.predict(typed, previous, maxOf(max, 1), atSentenceStart)
        if (ownCorrections) p = engine.withHabits(p, fullForms = null, ownCorrections = true, visible = maxOf(max, 1))
        if (p.typedIsValid) return Answer(known = true, suggestions = emptyList(), recommended = false)
        val out = ArrayList<String>(max)
        for (s in p.suggestions) {
            if (out.size >= max) break
            val text = head + s.text
            if (text == word || text in out) continue
            out += text
        }
        val recommended = p.autoCorrect != null && out.isNotEmpty() && out[0] == head + p.autoCorrect!!.text
        return Answer(known = false, suggestions = out, recommended = recommended)
    }

    /** What [suggest] found: the word is [known] after all (a word of another language), or its [suggestions]. */
    class Answer(val known: Boolean, val suggestions: List<String>, val recommended: Boolean)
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
}

/**
 * The spell checker itself: what Android's spell checker service asks, answered with Kaon's dictionaries and auto-correct
 * engine, without Android types (the service turns the answers into Android's `SuggestionsInfo`).
 *
 * Nothing is learned, logged or kept from the text: it is looked at word by word, in memory, for the call only. In a field
 * where the keyboard learns nothing (incognito, password, and Kaon's own incognito switch; [isPrivate]) there is no answer
 * at all. The work per call is capped ([Limits]) so a long text cannot keep the phone busy: words past the cap get no answer.
 */
class KaonSpellChecker(
    private val lexicons: SpellLexicons,
    /** True while the field being typed in must not be looked at (see [SpellCheckGate]). */
    private val isPrivate: () -> Boolean = { SpellCheckGate.privateField },
    private val limits: Limits = Limits(),
    /** A clock in nanoseconds, for [Limits.timeBudgetMs]. */
    private val nanoTime: () -> Long = System::nanoTime,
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
        /** Time per call after which typos get no more suggestions, and after twice that no more words are looked at. */
        val timeBudgetMs: Long = 250,
    )

    /** The answer for one word: [Verdict.UNKNOWN] (not checked), [Verdict.KNOWN], or [Verdict.TYPO] with [suggestions]. */
    class Answer(val verdict: Verdict, val suggestions: List<String> = emptyList(), val recommended: Boolean = false) {
        override fun toString(): String = "$verdict$suggestions${if (recommended) "!" else ""}"
    }

    enum class Verdict { UNKNOWN, KNOWN, TYPO }

    /** One word of a sentence and its answer: the characters [start] to [start] + [length] of the text. */
    class Placed(val start: Int, val length: Int, val answer: Answer)

    /** One call's budget: words, suggestions and time. [cancelled] stops it early (Android's cancel). */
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
        val session = SpellLanguages.ofLocale(locale)
        val enabled = lexicons.enabledLanguages()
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
        val session = SpellLanguages.ofLocale(locale)
        val enabled = lexicons.enabledLanguages()
        return texts.map { full ->
            val text = if (full.length > limits.maxTextLength) full.substring(0, limits.maxTextLength) else full
            val out = ArrayList<Placed>()
            var previous: SpellToken? = null
            for (t in SpellText.tokens(text, max = limits.maxWords)) {
                if (!budget.mayLook()) break
                val sentenceStart = previous == null || endsSentence(text, previous.end, t.start)
                val before = previous?.takeIf { !sentenceStart && it.checked }?.text
                val answer = if (!t.checked) Answer(Verdict.UNKNOWN) else answer(t.text, before, sentenceStart, session, enabled, max, budget)
                out += Placed(t.start, t.end - t.start, answer)
                previous = t
            }
            out
        }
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
    }
}
