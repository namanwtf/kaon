package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.TouchEvidence

enum class CandidateKind {
    /** Exactly what the user typed. */
    TYPED,

    /** A longer word that starts with what was typed. */
    COMPLETION,

    /** A correction of what was typed. */
    CORRECTION,

    /** A prediction of the next word (nothing typed yet). */
    NEXT_WORD,

    /** A learned email address, phone number or postal address ([PersonalChips]); never from the provider. */
    PERSONAL,

    /** The expansion of one of the user's text shortcuts ([ShortcutOffers]); never from the provider. */
    SHORTCUT,
}

/**
 * One entry of the suggestion strip.
 *
 * @property autoCorrect true if this is the word that replaces the typed one when the user types a space or punctuation.
 *   At most one candidate of a result should have it; it is drawn emphasised.
 */
data class Candidate(
    val text: String,
    val kind: CandidateKind = CandidateKind.COMPLETION,
    val autoCorrect: Boolean = false,
    /**
     * On a converting layout (Japanese, Chinese: docs/CJK.md), how many characters of the reading being typed [text] replaces
     * (the rest stays to be converted on); -1, everywhere else: the whole word.
     */
    val covers: Int = -1,
)

/**
 * What the keyboard asks the prediction engine.
 *
 * @property composing the word being typed (empty between words: then next-word predictions are wanted)
 * @property previousWords the words typed before in the same sentence, oldest first, lower or mixed case as typed: up to two,
 *   or up to six with [mixLanguages] (they tell which language the sentence is in); never part of a word cut off by the
 *   text the field gave
 * @property languageId layout id such as "en_qwerty", so the provider can pick a dictionary
 * @property locale BCP-47 tag such as "en-US"
 * @property maxResults how many candidates fit in the strip (3)
 * @property incognito the field must not be learned from; the provider must not store anything for it
 * @property allowAutoCorrect false in fields (URL, email...) and for users who switched correction off
 * @property careful the 0.1.6 safeguards are on (the user's "Careful auto-correct" setting); false asks for exactly the earlier behaviour
 * @property capitaliseSentenceStart false where the field or the settings do not capitalise the start of a sentence: the
 *   words offered there with nothing typed (the strip's next words and their top-up, and the flick-up words) stay lower case
 * @property taps where each letter of [composing] was tapped, for spatial auto-correct; null (letters only) is 0.1.9
 * @property spatial "Use where you tap to correct words" is on: the provider also holds the other enabled languages'
 *   dictionaries, so that a word of one of them is never corrected because of its taps. False is 0.1.9
 * @property shorthand "Leave chat shorthand as you type it" is on: chat shorthand ("gng", "rn") is never auto-corrected into
 *   another word and its full forms are offered. False is 0.1.10
 * @property learnCorrections "Learn from your corrections" is on (and the field is not one for names or personal details): the
 *   corrections the user taught by fixing words by hand are made, and undone corrections are remembered. False is 0.1.10
 * @property mixLanguages "Type in several languages at once" is on: the words of the other enabled languages of the same
 *   alphabet are suggested, corrected and predicted as well, chosen per word from the sentence (docs/MULTILANGUAGE.md).
 *   False is 0.1.13
 * @property fixApostrophes "Fix missing apostrophes" is on: on an English or Hinglish layout, "dont", "im" and the other forms
 *   that always mean a contraction become it on space (also where the layout's dictionary has them as words, as Hinglish
 *   does), "lets" becomes "let's" where the sentence says so, and "its", "were", "well" and the other words that are common as
 *   typed have their contraction offered first ([io.github.namanwtf.kaon.prediction.MissingApostrophes]). False is 0.1.24
 * @property twinsBySentence "Pick its or it's by the sentence" is on: on an English layout, where the word before asks for
 *   "its" ("the dog changed its"), "it's" leaves the bar's middle slot for a typed "its", and a slip the bar would correct
 *   into "it's" is corrected into "its" ([io.github.namanwtf.kaon.prediction.ApostropheTwins]). False is 0.1.28
 * @property adjacentWord with [twinsBySentence], [pairsBySentence] or [lightGrammar]: the word right before the one typed when
 *   only spaces part them, as written; null at the start of the text, after a comma, a full stop or any other mark (unlike
 *   [previousWords], which reads past them)
 * @property pairsBySentence "Fix it's/its-like pairs by the sentence" is on: on an English layout, where the word right before
 *   asks for one word of a pair ("you were", "I think we're", "rather than"), the other leaves the middle slot or the one
 *   asked for is offered there ([io.github.namanwtf.kaon.prediction.ContextPairs]). False is 0.1.30
 * @property lightGrammar "Light grammar fixes" is on: on an English layout "alot" becomes "a lot" and "have" is offered for an
 *   "of" after "should" ([io.github.namanwtf.kaon.prediction.LightGrammar]). False is 0.1.30
 * @property pairsDeFr with [pairsBySentence], "Also das/dass, a/à and the like" is on: the same on German and French layouts, by
 *   their own lists ([io.github.namanwtf.kaon.prediction.ContextPairs.PAIRS_DE], `PAIRS_FR`). False is 0.1.33
 * @property adjacentGlued [adjacentWord] is joined to the word before it by a hyphen ("dit-il "): German and French take no
 *   pair from it (English reads it as before)
 * @property strongCorrection "Catch slips when typing quickly" is on: the engine's [io.github.namanwtf.kaon.prediction.StrongCorrection]
 *   rules (several slips judged by their taps, a missed space). False is 0.1.33
 * @property hurriedCorrection "More slips caught when typing in a hurry" is on: the engine's
 *   [io.github.namanwtf.kaon.prediction.HurriedCorrection] rules (a word that is no word corrected when its taps make the
 *   correction likely). False is 0.1.39
 */
data class SuggestionRequest(
    val composing: String,
    val previousWords: List<String>,
    val languageId: String,
    val locale: String,
    val maxResults: Int = 3,
    val incognito: Boolean = false,
    val allowAutoCorrect: Boolean = true,
    val careful: Boolean = false,
    val capitaliseSentenceStart: Boolean = true,
    val taps: TouchEvidence? = null,
    val spatial: Boolean = false,
    val shorthand: Boolean = false,
    val learnCorrections: Boolean = false,
    val mixLanguages: Boolean = false,
    val fixApostrophes: Boolean = false,
    val twinsBySentence: Boolean = false,
    val adjacentWord: String? = null,
    val pairsBySentence: Boolean = false,
    val lightGrammar: Boolean = false,
    val pairsDeFr: Boolean = false,
    val adjacentGlued: Boolean = false,
    val strongCorrection: Boolean = false,
    val hurriedCorrection: Boolean = false,
    /** Japanese and Chinese: the conversions the user picked come first ("Learn the words you convert"; off: as in 0.1.37). */
    val conversionsLearned: Boolean = true,
    /** Chinese: a reading of consonants alone is read as initials ("Pinyin initials and syllable breaks"; off: as in 0.1.37). */
    val conversionShortcuts: Boolean = true,
)

/**
 * The prediction engine as the keyboard sees it. [KdicSuggestionProvider] is the real implementation;
 * [StubSuggestionProvider] stands in for tests and tools.
 *
 * All calls come on the main thread while the user types, so implementations must answer within a few milliseconds.
 */
interface SuggestionProvider {
    /** Candidates for the strip, best first, at most [SuggestionRequest.maxResults]. */
    fun suggest(request: SuggestionRequest): List<Candidate>

    /**
     * The user finished [word] (typed it, or picked it from the strip). Only called outside incognito fields.
     * [previousWord] is the word before it, if any. Providers learn here.
     */
    fun onWordCommitted(word: String, previousWord: String?, languageId: String) {}

    /**
     * The user undid an auto-correction with backspace and then finished the word as typed: [typed] was what they wanted,
     * [corrected] was wrongly applied. Not called at the undo itself (the user may still be fixing the word by hand), and
     * only outside incognito fields.
     */
    fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {}

    /**
     * The user fixed a word by hand: [typed] (as it was committed or typed) became [meant] by backspacing into it and typing
     * it again, by deleting it and typing another word in its place, or ([viaBar]) by picking [meant] on the strip instead.
     * [previousWord] is the word before it in the sentence (null at its start). Only called with "Learn from your corrections"
     * on, outside incognito, password, no-suggestion fields and fields for names, email addresses, phone numbers, web or postal
     * addresses, after [onWordCommitted] for [meant]. [committed]: [typed] was itself committed (and told to [onWordCommitted])
     * before it was fixed, so that sighting of it may be taken back. Providers decide what is worth learning.
     */
    fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean = false) {}

    /**
     * The user tapped [word] on the strip (after [onWordCommitted]). Only called outside incognito fields. A tapped word
     * is an explicit choice, so providers may learn it faster than one that was merely typed.
     */
    fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {}

    /**
     * On a converting layout (Japanese, Chinese: docs/CJK.md), [text] was committed for [reading], the part of the reading it
     * covers: tapped on the strip, or the first conversion ([first]: what a space takes, or a tap on it). Only called where the
     * keyboard may learn (not incognito, not a password or no-suggestion field). Providers decide what is worth learning.
     */
    fun onConversionTaken(reading: String, text: String, first: Boolean, languageId: String) {}

    /**
     * The user swiped [word] (after [onWordCommitted] for it): a word they mean, as a picked one is, but without the pick's boost.
     */
    fun onWordSwiped(word: String, languageId: String) {}

    /**
     * A swiped word [word] (the swipe's best, or an alternative tapped in its place) is committed after [previousWord]: learned
     * as [onWordCommitted] then [onWordSwiped] learn it. A provider that learns records what that changes, so that
     * [onSwipeWordReplaced] can take it back.
     */
    fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) {
        onWordCommitted(word, previousWord, languageId)
        onWordSwiped(word, languageId)
    }

    /**
     * The swiped word [swiped], which followed [previousWord], was replaced from the strip by another (the swipe picked the
     * wrong one): what [onSwipeWordCommitted] learned for it is taken back exactly (its use, its word pair, whether it was
     * confirmed), so a mistake does not teach the next swipe. The replacement is learned through [onSwipeWordCommitted]. Only
     * called where words are learned.
     */
    fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) {}

    /**
     * The words a swipe made ([words], best first, as the swipe lexicon spells them) as this layout writes them, best first. The
     * same words on every layout but "Hindi (Latin to Devanagari)" ([Transliteration]), where the Latin spellings become Devanagari
     * words ([TransliteratingSuggestionProvider.swipeWords]). Never reads a file.
     */
    fun swipeWords(words: List<String>, languageId: String): List<String> = words

    /**
     * "Fix missing apostrophes" for a swiped word (its "Also for swiped words" switch): [words] (a swipe's, best first, already
     * cased) as they are to be committed and shown, by the rules of [SuggestionRequest.fixApostrophes] for a typed word. When
     * the best is a form that always means a contraction ("im", "dont"; "lets" where the sentence says so) and
     * [SuggestionRequest.allowAutoCorrect], the contraction ("I'm", "don't") comes first and the word as swiped second; for a
     * word that is common as swiped ("its", "were"), the contraction is put second, after it. Where the rule acts, the user's
     * own corrections and chat shorthand count as for a typed word (they may offer or put in their word instead, or leave the
     * word as swiped). Otherwise [words] unchanged.
     * [request] gives the sentence ([SuggestionRequest.previousWords], as for [suggest]), the layout and the switches, with the
     * swiped word as [SuggestionRequest.composing]. Never reads a file and learns nothing.
     */
    fun swipeApostrophes(words: List<String>, request: SuggestionRequest): List<String> = words

    /**
     * "Pick its or it's by the sentence" for a swiped word: [words] (a swipe's, best first, already cased) with "its" first where
     * the best is "it's", "its" is among them, and [previous], the word right before the swipe (null at the start of a sentence
     * or field, or after a comma or another mark), takes a noun after it ("of", "for", "changed":
     * [io.github.namanwtf.kaon.prediction.ApostropheTwins]). English layouts only; otherwise [words] unchanged. Never reads a
     * file and learns nothing.
     */
    fun swipeTwins(words: List<String>, previous: String?, languageId: String): List<String> = words

    /**
     * "Fix it's/its-like pairs by the sentence" for a swiped word: [words] (best first) with the word of the best one's pair that
     * [previous] (the word right before, only spaces between; null otherwise) asks for first, where it is among [words]
     * ("I think we're", "to lose"; [io.github.namanwtf.kaon.prediction.ContextPairs]). English layouts only, and with several
     * languages mixed ([mix]) only while the words before ([sentence], last last) make the layout's language the likeliest;
     * never where the user took this change back before (a reverted fix of the best word into that one). With [more] ("Also
     * das/dass, a/à and the like") German and French layouts too, by their own lists, unless [glued] (the word before is joined to the
     * one before it by a hyphen: "dit-il"). Otherwise [words] unchanged. Never reads a file or waits.
     */
    fun swipePairs(
        words: List<String>, previous: String?, languageId: String, sentence: List<String> = emptyList(), mix: Boolean = false,
        more: Boolean = false, glued: Boolean = false,
    ): List<String> = words

    /**
     * The user asked to forget [word] (a long press on it in the strip): drops it from what was learned, a word the user
     * taught and the pairs it is part of. Returns whether there was anything to forget (a word of the dictionary that was
     * never picked has nothing to forget).
     */
    fun forgetWord(word: String, languageId: String): Boolean = false

    /**
     * A field was attached (or the language changed). [incognito] is true when nothing typed in it may be learned, also in
     * fields where no suggestions are asked for (password fields). Providers load their dictionary in the background here.
     */
    fun onInputStarted(languageId: String, incognito: Boolean) {}

    /**
     * The layouts the user has switched on (layout ids such as "de_qwertz", in the user's order, the current one included).
     * Providers use them to know the user's other languages: a word that is a real word of one of them is not "corrected"
     * into the current language. Called when input starts; may be called again with the same list.
     */
    fun onEnabledLanguages(languageIds: List<String>) {}

    /**
     * The user's "Careful auto-correct" setting, told when input starts (the requests carry it too). Off is the behaviour of
     * 0.1.5: a provider then reads no dictionary of another language and counts no recently typed words.
     */
    fun onCarefulCorrection(on: Boolean) {}

    /**
     * Whether the strip shows words at all ("Suggestions" on), told when input starts. Providers may skip work that only the
     * words between words need (the table of best words per letter) while it is off.
     */
    fun onWordsWanted(wanted: Boolean) {}

    /**
     * The user's "Learn names and places" setting. On: a capital that only the start of a sentence gave does not make a word a
     * name, and learned names are offered after the words names follow in the user's typing. Off is 0.1.8.
     */
    fun onLearnNames(on: Boolean) {}

    /**
     * The user's "Learn how you type" setting. A swiped learned word is noted as one the user means ([onWordSwiped]) only while
     * this or "Learn names and places" is on; both off is 0.1.8, where a swipe changed nothing that was learned.
     */
    fun onLearnTouch(on: Boolean) {}

    /**
     * The user's "Next-word suggestions from the new language data" setting (on by default). Off: the words between words and
     * the ranking of suggestions are those of 0.1.16. The languages that got word pairs and sentence starters after 0.1.15 read
     * none of them, Hinglish reads its pairs of 0.1.16, English its own either way ([KdicDictionaries.forNextWordData]).
     */
    fun onNextWordData(on: Boolean) {}

    /**
     * Whether [word] is a real word of [languageId]'s language: in its dictionary or learned. False when not known or not loaded
     * yet. "Learn how you type" learns only from such words, so a slip left in the text teaches nothing.
     */
    fun knowsWord(word: String, languageId: String): Boolean = false

    /**
     * Telex (the Vietnamese layout, `VietnameseTelex`): whether the word ends as the keys typed for it ([keys]) instead of what
     * Telex made of them ([word]), because [keys] is a word of another language in use, clearly more frequent there than [word]
     * is in the layout's language ([previous], the word before it, lowers the bar when it is a word of that other language). Asked on the main thread when a word Telex changed ends: never reads a file.
     */
    fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String? = null): Boolean = false

    /**
     * With "Type in several languages at once" ([SuggestionRequest.mixLanguages]): the language (a dictionary code such as
     * "fr") the sentence is in at the cursor, as the last request judged it from the words before it. Null when only one
     * language is typed (the setting off, or no other language to mix): the layout's.
     */
    fun currentLanguage(): String? = null

    /**
     * With "Type in several languages at once": true when [word] (after [previousWords] in its sentence) is judged a word of
     * another language than the layout's ([languageId]), so that what only the layout's language knows (its emoji words) is not
     * offered for it. A word not [finished] yet is in the sentence's language ([currentLanguage]); a finished one is judged by
     * itself too. Always false when the setting is off.
     */
    fun isOtherLanguageWord(word: String, previousWords: List<String>, languageId: String, finished: Boolean = true): Boolean = false

    /**
     * The languages (dictionary codes) typed at once with [languageId]'s now, in the user's order: empty unless "Type in
     * several languages at once" is on and their dictionaries are in. What the space bar names.
     */
    fun mixPartners(languageId: String): List<String> = emptyList()

    /** "Type in several languages at once" for the field that starts ([SuggestionRequest.mixLanguages] says it per request). */
    fun onMixLanguages(on: Boolean) {}

    /** The letter keys of the layout on screen changed; providers use their positions to tell likely slips from unlikely ones. */
    fun onLetterKeys(geometry: LetterKeyGeometry) {}

    /**
     * On the main thread, after the [ReadyNotifier] listener said a background load is done: what waited for it (words typed
     * while it loaded) is learned now, also when nothing asks for suggestions (suggestions and auto-correct off).
     */
    fun onLoadDone() {}

    /**
     * The keyboard window is hidden: save what was learned. What is held in memory stays for the next time the keyboard is
     * shown (loading it again is the slow part), until [release] is called. The default frees everything, like [release].
     */
    fun onHidden() = release()

    /** Save what was learned and free the dictionaries and background threads (the service ends, or memory is short). */
    fun release() {}
}

/**
 * A stand-in that completes a handful of very common English words, so the strip and candidate handling can be seen
 * working before the real prediction module exists. It never corrects (no candidate is flagged [Candidate.autoCorrect]).
 */
class StubSuggestionProvider : SuggestionProvider {
    override fun suggest(request: SuggestionRequest): List<Candidate> {
        val typed = request.composing
        if (typed.isEmpty()) {
            val last = request.previousWords.lastOrNull()?.lowercase() ?: return emptyList()
            return NEXT[last]?.map { Candidate(it, CandidateKind.NEXT_WORD) }?.take(request.maxResults) ?: emptyList()
        }
        val lower = typed.lowercase()
        val out = ArrayList<Candidate>(request.maxResults)
        out += Candidate(typed, CandidateKind.TYPED)
        for (w in WORDS) {
            if (out.size >= request.maxResults) break
            if (w.length > lower.length && w.startsWith(lower)) out += Candidate(matchCase(typed, w), CandidateKind.COMPLETION)
        }
        return out
    }

    private fun matchCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> word.uppercase()
        typed.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    private companion object {
        val WORDS = listOf(
            "the", "be", "to", "of", "and", "have", "that", "for", "you", "with", "not", "this", "but", "his", "they",
            "from", "say", "her", "she", "will", "one", "all", "would", "there", "their", "what", "about", "which",
            "when", "make", "can", "like", "time", "just", "know", "take", "people", "into", "year", "your", "good",
            "some", "could", "them", "see", "other", "than", "then", "now", "look", "only", "come", "its", "over",
            "think", "also", "back", "after", "use", "two", "how", "our", "work", "first", "well", "way", "even",
            "new", "want", "because", "any", "these", "give", "day", "most", "thanks", "hello", "please", "today",
        )
        val NEXT = mapOf(
            "i" to listOf("am", "will", "have"),
            "thank" to listOf("you", "you!", "u"),
            "how" to listOf("are", "is", "do"),
            "see" to listOf("you", "the", "if"),
            "good" to listOf("morning", "night", "luck"),
        )
    }
}
