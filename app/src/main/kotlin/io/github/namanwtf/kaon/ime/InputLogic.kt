package io.github.namanwtf.kaon.ime

import android.text.TextUtils
import io.github.namanwtf.kaon.dictation.DictationText
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gestures.CursorMove
import io.github.namanwtf.kaon.gestures.DeleteSlide
import io.github.namanwtf.kaon.gestures.DeleteWordLogic
import io.github.namanwtf.kaon.ime.cjk.Cjk
import io.github.namanwtf.kaon.ime.cjk.Hangul
import io.github.namanwtf.kaon.ime.cjk.Romaji
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import io.github.namanwtf.kaon.personal.PersonalField
import io.github.namanwtf.kaon.prediction.ContextPairs
import io.github.namanwtf.kaon.stats.TypingStats

/** What an Undo chip can take back. */
enum class UndoKind { WORD_DELETION, AUTO_CORRECTION }

/** One thing that can be undone now; [token] tells a new deletion or correction from the same one seen again. */
class UndoOffer internal constructor(val kind: UndoKind, internal val token: Any)

/** What automatic capitalisation wants the shift key to be. */
enum class AutoShift { NONE, ONCE, LOCK }

/**
 * The typing brain: turns key presses into edits of the text field. No Android classes beyond constants, so all of it is
 * unit tested with a fake [TextEditor].
 *
 *  - letters build an underlined composing word, suggestions come from the [SuggestionProvider]
 *  - space / punctuation finish the word, applying the auto-correction if there is one (backspace right after undoes it)
 *  - picking a suggestion commits it plus a space; punctuation or a hyphen typed right after that space replaces it (French
 *    keeps it before ! ? ; :)
 *  - two spaces in a row type ". "
 *  - sentence starts ask the keyboard for a capital via [Listener.onAutoShift]
 *  - nothing is ever shown to the provider's learning hooks in incognito fields or in fields that ask for no suggestions
 */
class InputLogic(
    private val provider: SuggestionProvider,
    private val listener: Listener,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Listener {
        /** New strip contents (empty list clears it). */
        fun onSuggestions(candidates: List<Candidate>)

        /** Automatic capitalisation advice after the text changed. */
        fun onAutoShift(shift: AutoShift)

        /**
         * The words a flick up on each letter key inserts now (see [FlickPredictor]); an empty list when there are none,
         * which includes every password, incognito and no-suggestion field. Called only when the list changed.
         */
        fun onFlickWords(words: List<FlickWord>) {}

        /**
         * The word emoji could be suggested for: [word] is being typed, or was just finished by a space when [completed]; it is
         * empty when there is none. [startsSentence]: no word comes before it in its sentence. Called only when it changed, and
         * only where [Config.emojiContext] is on and the field is an ordinary text field that is not incognito, not a password
         * field and not one that asked for no suggestions (an empty word is sent when it turns off).
         */
        fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean) {}

        /**
         * [onEmojiContext] with [sentence], the words before [word] in its sentence (oldest first, the last few), for phrases
         * such as "happy birthday". Listeners that do not need them get the call above.
         */
        fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String>) =
            onEmojiContext(word, completed, startsSentence)

        /**
         * A word typed letter by letter was finished: [typed] is what was typed; [asTyped] is false when something else went into
         * the field (an auto-correction, a suggestion, a flick word, an emoji's word). Only where words may be learned.
         * "Learn how you type" learns key positions from words that went in as typed; [known] says the word is a real one (a
         * dictionary word, or a learned word the user clearly means: [SuggestionProvider.knowsWord]), so a slip left in the text
         * is not learned.
         */
        fun onWordFinished(typed: String, asTyped: Boolean, known: Boolean) {}

        /** The text changed other than by typing a word: a backspace, an undo, or the cursor was moved by the user or the app. */
        fun onTextChangedElsewhere() {}

        /**
         * Enter or the field's action (Send, Search, Go) ended the text typed so far, after its last word was finished and before
         * the action runs (a chat app then clears the field, which reports as [onTextChangedElsewhere]). Only where words may be
         * learned.
         */
        fun onTextEnded() {}
    }

    class Config {
        var autoCapitalise = true
        var autoCorrect = true
        var suggestions = true
        var doubleSpacePeriod = true
        var smartPunctuation = true
        var incognitoForce = false

        /** Careful auto-correct (see `KaonPrefs.Keys.CAREFUL_CORRECTION`): off gives the behaviour of 0.1.5. */
        var carefulCorrection = false

        /** "Use where you tap to correct words" (`KaonPrefs.Keys.SPATIAL_CORRECTION`): off gives the behaviour of 0.1.9. */
        var spatialCorrection = true

        /**
         * "Catch slips when typing quickly" (`KaonPrefs.Keys.STRONG_CORRECTION`): a word typed with several slips, a missed
         * space and the like are corrected from where the letters were tapped ([SuggestionRequest.strongCorrection]); it acts
         * only while [spatialCorrection] is on too. Off gives the behaviour of 0.1.33.
         */
        var strongCorrection = false

        /**
         * "More slips caught when typing in a hurry" (`KaonPrefs.Keys.HURRIED_CORRECTION`): a word that is no word is corrected when
         * where its letters were tapped makes the correction likely, also into a rarer word, and in German a capitalised noun
         * ([SuggestionRequest.hurriedCorrection]); it acts only while [spatialCorrection] is on too. Off gives the behaviour of
         * 0.1.39.
         */
        var hurriedCorrection = false

        /** Ask [flickPredictor] for the words of the flick-up gesture (the service switches it from the preference). */
        var flickWords = false

        /** Tell the listener which word emoji could be suggested for ([Listener.onEmojiContext]); the service sets it from the preference. */
        var emojiContext = false

        /** "Leave chat shorthand as you type it" (`KaonPrefs.Keys.CHAT_SHORTHAND`): off gives the behaviour of 0.1.10. */
        var chatShorthand = false

        /** "Learn from your corrections" (`KaonPrefs.Keys.LEARN_CORRECTIONS`): off gives the behaviour of 0.1.10. */
        var learnCorrections = false

        /** "Type in several languages at once" (`KaonPrefs.Keys.MIX_LANGUAGES`): off gives the behaviour of 0.1.13. */
        var mixLanguages = false

        /** "Fix missing apostrophes" (`KaonPrefs.Keys.FIX_APOSTROPHES`): off gives the behaviour of 0.1.24. */
        var fixApostrophes = false

        /**
         * "Also for swiped words" (`KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE`), read only with [fixApostrophes]: a swiped word gets the
         * same fix as a typed one ([SuggestionProvider.swipeApostrophes]). Off gives the behaviour of 0.1.25: a swipe commits its
         * word as the swipe made it.
         */
        var fixApostrophesSwipe = false

        /**
         * "Pick its or it's by the sentence" (`KaonPrefs.Keys.ITS_BY_SENTENCE`): on an English layout, a swiped "it's" after a word
         * that takes a noun ("of", "for", "changed") goes in as "its" ([SuggestionProvider.swipeTwins]), "it's" leaves the bar's
         * middle slot for a typed "its" there, and a slip corrected into "it's" there becomes "its". Off gives the behaviour of
         * 0.1.28.
         */
        var twinsBySentence = false

        /**
         * "Fix it's/its-like pairs by the sentence" (`KaonPrefs.Keys.PAIRS_BY_SENTENCE`): on an English layout, a swiped word of a
         * pair goes in as the one the word right before asks for ("I think we're", "I hope I'll", "to lose";
         * [SuggestionProvider.swipePairs]), and for a typed one the bar follows the same rule. Off gives the behaviour of 0.1.30.
         */
        var pairsBySentence = false

        /**
         * "Let the next word fix a swiped pair" (`KaonPrefs.Keys.PAIRS_WORD_AFTER`), with [pairsBySentence]: a swiped word that
         * rule changed ("ill" put in as "I'll" after "think") goes back to the word as swiped when the word right after rules
         * the change out ("think I'll of me" becomes "think ill of me", "a loose-lose" becomes "a lose-lose";
         * [io.github.namanwtf.kaon.prediction.ContextPairs.plainMeantBefore]). Off gives the behaviour of 0.1.33.
         */
        var pairsWordAfter = false

        /**
         * "Light grammar fixes" (`KaonPrefs.Keys.LIGHT_GRAMMAR`): on an English layout "alot" becomes "a lot" on space, and an
         * "of" typed after "should", "could", "would" has "have" offered first. Off gives the behaviour of 0.1.30.
         */
        var lightGrammar = false

        /**
         * "Also das/dass, a/à and the like" (`KaonPrefs.Keys.PAIRS_DE_FR`), read with [pairsBySentence]: the same on German and French
         * layouts, by their own lists ("il a", "quant à", "ils sont", "für das", "ist seit"). Off gives the behaviour of
         * 0.1.33 on those layouts; English layouts never read it.
         */
        var pairsDeFr = false

        /**
         * On "Hindi (Latin to Devanagari)" ([Transliteration]) only: a space writes the Devanagari word of the Latin word typed
         * (`KaonPrefs.Keys.TRANSLIT_SPACE`), in place of [autoCorrect], which the layout does not read. Off: the Latin word stays
         * as typed and the Devanagari words are on the strip to tap. Every other layout ignores it.
         */
        var translitSpace = true

        /**
         * On "Hindi (Latin to Devanagari)" only: a swipe writes the Devanagari word of the Latin word swiped
         * (`KaonPrefs.Keys.TRANSLIT_SWIPE`). Off: the swiped Latin word, as on the other Latin layouts.
         */
        var translitSwipe = true

        /**
         * "Elided words in one swipe" (`KaonPrefs.Keys.SWIPE_ELISIONS`): on a French, Italian or Catalan layout a word swiped right
         * after a typed elision head ("l'", "qu'", "dell'") joins it with no space, and the head is kept as typed (no
         * correction). The swipe words themselves are the swipe word source's. Off: a space goes in between, as in 0.1.39.
         */
        var swipeElisions = false

        /**
         * On the Vietnamese layout only: Telex ([VietnameseTelex]: `aa` â, `dd` đ, `s` `f` `r` `x` `j` the tones, ...), from
         * `KaonPrefs.Keys.VIETNAMESE_TELEX`. Off (the default): every letter types as itself, as in 0.1.33.
         */
        var vietnameseTelex = false

        /**
         * The apostrophe that splits two syllables on the Chinese layouts (xi'an), `KaonPrefs.Keys.ZH_SHORTCUTS`. Off: an
         * apostrophe ends the reading and is typed, as in 0.1.37.
         */
        var zhShortcuts = true

        /**
         * Japanese and Chinese learn the conversion picked (`KaonPrefs.Keys.CJK_LEARN`). Off: no pick is reported and the
         * conversions are asked for without the learned ones, as in 0.1.37.
         */
        var cjkLearn = true
    }

    /** What Telex remembers of the word it changed last (the Vietnamese layout, [Config.vietnameseTelex]). */
    private val telex = VietnameseTelex()

    /** Where the flick-up words come from; null = none. */
    var flickPredictor: FlickPredictor? = null

    /** Where the letters of the word being typed were tapped (see [WordTaps]); null = nowhere known, as in 0.1.9. */
    var wordTaps: WordTaps? = null

    /** Where the typing stats are counted (totals only, see [TypingStats]); null = not counted. Only reached through [counter]. */
    var stats: TypingStats? = null

    /**
     * Told what becomes of each swiped word, for "Record my swipes to improve swipe typing" ([io.github.namanwtf.kaon.ime.swipe.SwipeRecorder]);
     * null = nobody is told (before the first unlock, and in the tests that do not record). Every call says whether the field
     * may be recorded at all ([swipeRecordable]); the recorder keeps nothing where it may not.
     */
    var swipeOutcomes: io.github.namanwtf.kaon.ime.swipe.SwipeOutcomes? = null

    /** Somebody records swipes now: only then is the field asked where a word starts (one more call to the field per word). */
    private val recordingSwipes: Boolean get() = swipeOutcomes?.listening == true

    /** Where what just went in ([length] characters, the word and what follows it) starts in the field; -1 if not known or not [needed]. */
    private fun startOf(ed: TextEditor, length: Int, needed: Boolean = recordingSwipes): Int =
        if (!needed) -1 else ed.caretPosition().let { if (it < 0) -1 else it - length }

    /** Learned email addresses, phone numbers and postal addresses: learned and offered in matching fields ([PersonalChips]); null = none. */
    var personal: PersonalChips? = null

    /** The user's text shortcuts, offered on the bar and (when asked) expanded on space ([ShortcutOffers]); null = none. */
    var shortcuts: ShortcutOffers? = null

    val config = Config()
    var languageId: String = "en_qwerty"
        set(value) {
            if (value != field) forgetPairs() // another language: the word after is not judged by this one's pairs
            field = value
        }
    var locale: String = "en-US"

    /** The layouts the user has switched on, current one included; the provider uses them to know the user's other languages. */
    var enabledLanguages: List<String> = emptyList()

    /**
     * The current language is written right to left. The trackpad then moves the caret towards the side the finger moves
     * (a drag to the right goes visually right, which is backwards in the text).
     */
    var rtl: Boolean = false

    private var editor: TextEditor? = null
    private var profile: InputProfile = InputProfile.NONE

    private val composing = StringBuilder()

    /**
     * Changes whenever [composing] is replaced or emptied ([replaceComposing]), not when a letter is added or removed: the
     * taps of spatial auto-correct ([wordTaps]) belong to one generation, so a word put back or typed anew never inherits them.
     */
    private var composingGeneration = 0
    private var candidates: List<Candidate> = emptyList()

    /** The last word the user auto-corrected (or [shortcut]: a shortcut expanded on space), while backspace can still undo it. */
    /**
     * [conversion]: the Latin word written in Devanagari by "Hindi (Latin to Devanagari)" ([Transliteration]), what that layout
     * does on every space, not a correction: no Undo chip and not counted as a correction (backspace still takes it back).
     */
    private class AutoCorrection(
        val typed: String, val corrected: String, val separator: String, val shortcut: Boolean = false, val conversion: Boolean = false,
    )
    private var lastAutoCorrect: AutoCorrection? = null

    /**
     * The last word committed by a swipe (with its trailing space), while backspace can still remove it and the strip can swap it.
     * [fix]: "Fix missing apostrophes" put another word in for the word as swiped ("I'm" for "im"); it stays with the strip's
     * swaps. [rejectIn]: [word] is the word as swiped, picked on the strip over that fix in a field that learns, on this layout:
     * once the swipe is over with the word still so ([swipeKept]), the fix counts as undone, as a typed word's fix taken back by
     * backspace counts once the word is finished as typed. Swapped again or deleted first, nothing is recorded.
     */
    private class SwipeCommit(val word: String, val fix: SwipeFix? = null, val rejectIn: String? = null)

    /** The word as swiped ([plain]) and the word "Fix missing apostrophes" put in for it ([fixed]). */
    private class SwipeFix(val plain: String, val fixed: String)

    private var swipeCommit: SwipeCommit? = null

    /**
     * The swiped word "Fix it's/its-like pairs by the sentence" changed ([fixed], from the decoder's [plain]), starting at [at] in
     * the field (-1: not known), while the word after it can still put [plain] back ([Config.pairsWordAfter],
     * [revertPairBefore]). Forgotten when the swipe is taken back or swapped on the strip, when the cursor moves or anything
     * else goes into the text ([forgetPairs]), and once the word after is in.
     */
    private class PairBack(val fixed: String, val plain: String, val at: Int)
    private var pairBack: PairBack? = null

    /**
     * A word [revertPairBefore] put back: the text now ends with [now] (the word as swiped, the word after and what followed
     * it) where it read [was]. The first backspace right after puts [was] back ([restorePair]).
     */
    private class PairRevert(
        val now: String, val was: String, val fixed: String, val plain: String, val sep: String, val next: String, val swiped: Boolean,
    )
    private var pairRevert: PairRevert? = null

    /** Forgets [pairBack] and [pairRevert]: the cursor moved, or something other than the word after went into the text. */
    private fun forgetPairs() {
        pairBack = null
        pairRevert = null
    }

    /**
     * Something other than a typed or swiped word goes into the text (a paste, an emoji, a shortcut, a personal detail, a
     * dictation, a new line): the word after a swiped pair word is not judged, and a swipe taken back is not followed by the word
     * meant ([io.github.namanwtf.kaon.ime.swipe.SwipeOutcomes.abandoned]).
     */
    private fun otherTextIn() {
        forgetPairs()
        swipeOutcomes?.abandoned()
    }

    /** [swipeCommit]; a commit replaced or dropped here leaves its word in the text as it is ([swipeKept]). */
    private var lastSwipe: SwipeCommit?
        get() = swipeCommit
        set(v) {
            val old = swipeCommit
            swipeCommit = v
            if (old != null && old !== v) {
                swipeKept(old)
                swipeOutcomes?.swipeKept()
            }
        }

    /** The swipe [sw] is over and its word stays: the fix the user took back on the strip is remembered as undone. */
    private fun swipeKept(sw: SwipeCommit) {
        val fix = sw.fix ?: return
        val language = sw.rejectIn ?: return
        if (sw.word == fix.plain) provider.onAutoCorrectRejected(fix.plain, fix.fixed, language)
    }

    /** Forgets the last swipe without counting its word as kept: the word is being deleted or swapped. */
    private fun dropSwipe() {
        if (swipeCommit != null) swipeOutcomes?.swipeDropped()
        swipeCommit = null
        pairBack = null
    }

    /**
     * "Let the next word fix a swiped pair": [next] has just gone into the text (followed by [tail], the space a swipe or a
     * pick puts), right after the swiped word [pairBack] holds, where it was put, joined by a space or a hyphen; if [next]
     * says the word as swiped was meant ([io.github.namanwtf.kaon.prediction.ContextPairs.plainMeantBefore]: words on fixed
     * lists only) that word is put back. What the swipe taught is taken back and nothing is learned for the word put back
     * (the caller learns [next] without the word before), so the next backspace can restore the contraction with nothing
     * wrong learned ([restorePair]). Returns true if it did. [pairBack] is used up either way.
     */
    private fun revertPairBefore(ed: TextEditor, next: String, tail: String, swiped: Boolean = false): Boolean {
        val pb = pairBack ?: return false
        pairBack = null
        pairRevert = null
        if (!config.pairsWordAfter || !config.pairsBySentence || next.isEmpty()) return false
        for (sep in listOf(" ", "-")) {
            val seg = pb.fixed + sep + next + tail
            val text = ed.textBefore(seg.length + 1).toString()
            if (!text.endsWith(seg)) continue
            // the swiped word stands alone: nothing of another word right before it
            if (text.length > seg.length && TextUtil.isWordCodePoint(text.codePointAt(0), false)) return false
            // and it is the swiped word itself, where it was put (not the same word typed elsewhere)
            val caret = ed.caretPosition()
            if (pb.at < 0 || caret < 0 || caret - seg.length != pb.at) return false
            if (!io.github.namanwtf.kaon.prediction.ContextPairs.plainMeantBefore(pb.fixed, pb.plain, next, hyphen = sep == "-")) return false
            val plain = if (pb.fixed.first().isUpperCase() && !pb.fixed.startsWith("I'") && !pb.fixed.startsWith("I’")) {
                pb.plain.replaceFirstChar { it.uppercaseChar() }
            } else {
                pb.plain
            }
            ed.deleteSurroundingText(seg.length, 0)
            val now = plain + sep + next + tail
            ed.commitText(now)
            if (learns) provider.onSwipeWordReplaced(pb.fixed, learnedPrevious(ed.textBefore(WORD_LOOKBACK), now.length), languageId)
            swipeOutcomes?.swipeRelabeled(pb.fixed, plain)
            pairRevert = PairRevert(now, seg, pb.fixed, plain, sep, next, swiped)
            previousWordsCache = null
            contextWords = null
            return true
        }
        return false
    }

    /**
     * Backspace right after [revertPairBefore] put a swiped word back: the contraction comes back instead of a character being
     * deleted, and learned again. True if it did. The text must still end with what the revert left (a space or a mark typed
     * after it allowed). When the word after was swiped and is still the swipe a backspace takes back, that word goes too, in
     * the same step. In an [TextEditor.batch]; the caller refreshes the strip.
     */
    private fun restorePair(ed: TextEditor): Boolean {
        val pr = pairRevert ?: return false
        pairRevert = null
        if (composing.isNotEmpty()) return false
        val text = ed.textBefore(pr.now.length + 1).toString()
        val after = when {
            text.endsWith(pr.now) -> ""
            text.length > pr.now.length && text.dropLast(1).endsWith(pr.now) && !TextUtil.isWordCodePoint(text.last().code, false) -> text.takeLast(1)
            else -> return false
        }
        val sw = swipeCommit
        if (pr.swiped && after.isEmpty() && sw != null && sw.word == pr.next) {
            // the word after was swiped and is still the swipe backspace takes back: it goes, as any swipe would, and the
            // contraction comes back in the same step ("do you think hell exists " to "do you think he'll ")
            ed.deleteSurroundingText(pr.now.length, 0)
            val back = pr.fixed + pr.sep
            ed.commitText(back)
            if (learns) provider.onSwipeWordCommitted(pr.fixed, learnedPrevious(ed.textBefore(WORD_LOOKBACK), back.length), languageId)
            swipeOutcomes?.swipeRelabeled(pr.plain, pr.fixed)
            swipeOutcomes?.swipeUndone(startOf(ed, 0)) // the word typed or swiped next in its place is the word meant
            dropSwipe()
            counter?.swipeUndone(sw.word)
            // and the word that comes next may judge the contraction again
            if (config.pairsWordAfter) pairBack = PairBack(pr.fixed, pr.plain, startOf(ed, back.length, needed = true))
            lastAutoCorrect = null
            lastDictation = null
            previousWordsCache = null
            contextWords = null
            return true
        }
        ed.deleteSurroundingText(pr.now.length + after.length, 0)
        ed.commitText(pr.was + after)
        // the contraction is learned again, as the swipe first taught it (the word after was learned without it)
        if (learns) provider.onSwipeWordCommitted(pr.fixed, learnedPrevious(ed.textBefore(WORD_LOOKBACK), pr.was.length + after.length), languageId)
        swipeOutcomes?.swipeRelabeled(pr.plain, pr.fixed)
        lastAutoCorrect = null
        lastSwipe = null
        lastDictation = null
        previousWordsCache = null
        contextWords = null
        return true
    }

    /** The text of the last dictation (with the spaces added around it), while backspace can still remove it in one step. */
    private class DictationCommit(val text: String, val replaced: String?)
    private var lastDictation: DictationCommit? = null

    /** A word whose auto-correction was undone: it is not auto-corrected again while it stays the composing word. */
    private var rejectedWord: String? = null

    /** What [rejectedWord] had been corrected to. */
    private var rejectedCorrection: String? = null

    /** The character before the cursor is a space this logic inserted after a picked suggestion. */
    private var spaceAutoInserted = false

    /** Punctuation typed right after an auto space; the next word gets its space back. Holds that punctuation char. */
    private var pendingSpaceAfter: Char? = null

    private var lastSpaceAt = NEVER

    /** The last word a swipe left deleted, while the text before the cursor is still what it left, so a swipe right can put it back. */
    private class WordDeletion(val text: String, val anchor: String)
    private var lastWordDeletion: WordDeletion? = null

    private var lastFlickWords: List<FlickWord> = emptyList()

    private var emojiWord = ""
    private var emojiCompleted = false
    private var emojiStarts = false
    private var emojiSentence: List<String> = emptyList()

    /**
     * A letter or digit follows the cursor right behind the word being typed ("birt|day"): the word is a piece of a longer one,
     * so no emoji is offered for it and none finishes it. Read once per word, with [previousWordsCache].
     */
    private var composingBeforeWord = false

    /**
     * The last few states (selection start/end, composing start/end) the field should have been in after our own edits,
     * newest first, so that [onSelectionUpdate] can tell the echo of our edits (the newest state, or an older one whose
     * update arrives late) from the user or the app moving the cursor. [supersededAt] is when each state stopped being the newest.
     */
    private val states = IntArray(STATE_HISTORY * 4)
    private val supersededAt = LongArray(STATE_HISTORY)
    private val stateBase = BooleanArray(STATE_HISTORY)
    private var stateCount = 0
    private val probe = IntArray(4)

    /** The words before the composing word, computed when the word starts and reused while it grows (saves a binder call per key). */
    private var previousWordsCache: List<String>? = null

    /**
     * The word right before the one being typed when only spaces part them ([adjacentWord]; null after a comma or any other
     * mark), for "Pick its or it's by the sentence"; read with [previousWordsCache] and valid while it is.
     */
    private var adjacentWordCache: String? = null

    /** [adjacentWordCache] is joined to the word before it by a hyphen ([adjacentGlued]); read only with "Also das/dass, a/à and the like". */
    private var adjacentGluedCache = false

    /** The words before the caret as the last suggestion refresh read them, with no word being typed, and where the caret was. */
    private var contextWords: List<String>? = null

    /**
     * Keep the words before the cursor of each suggestion refresh for [swipeContextWord] (set by the service while swipe typing
     * with the sentence context is on); off, a refresh does nothing for it.
     */
    var keepSwipeContext = false
    private var contextAt = -1

    /**
     * The composing word is a piece of a larger token (it follows a digit, "@", "#", "/", "." and the like directly, see
     * [TextUtil.gluedToToken]) so it is not auto-corrected. Computed with [previousWordsCache].
     */
    private var composingGlued = false

    /**
     * The text just before the composing word looks like source code or a command line (see [TextUtil.looksLikeCode]): it is
     * not auto-corrected there either. Computed with [previousWordsCache].
     */
    private var composingInCode = false

    /** The composing word continues a word that is already in the text (the "ing" typed after "work"): judged alone it means nothing. */
    private var composingFragment = false

    /**
     * A word was reopened with a composing region and the field has not reported back yet; [sawComposingReport]: this field
     * has reported a composing region before, so it is one that reports them. A report without one right after the reopen then
     * means it ignored the region (see [onSelectionUpdate]). Nothing is asked of the field for this.
     */
    private var regionPending = false
    private var sawComposingReport = false

    /**
     * A trackpad drag is under way ([beginCursorBurst] .. [endCursorBurst]): every step then only moves the caret, and what
     * depends on the caret position (strip, capitalisation) is worked out once at the end. [burstDirty]: a step was made
     * and that is still owed. The text around the caret is read once and followed from step to step ([win]).
     */
    private var cursorBurst = false

    /** The direction the columns of the current [moveCursor] are mirrored by (see [rtlAtCaret]). */
    private var moveRtl = false
    private var burstDirty = false
    private var win = ""
    private var winCaret = 0
    private var winMoreBefore = false
    private var winMoreAfter = false
    private var winValid = false
    private var winAt = 0L

    /**
     * Counts the edits this logic made to the field (typing, deleting, picking, pasting...). Only ever grows; the strip's
     * copied-text chip compares it with the count when the chip was offered to see whether the user has typed since.
     */
    var edits = 0L
        private set

    /**
     * Counts the edits of [edits] that may have changed the text (all but moves of the caret or the selection). Only ever
     * grows; the autofill chips use it to tell a caret that moved from text that changed.
     */
    var textEdits = 0L
        private set

    val isComposing: Boolean get() = composing.isNotEmpty()
    val composingText: String get() = composing.toString()
    /** The length of the word being typed, in chars (no allocation, unlike [composingText]). */
    val composingLength: Int get() = composing.length
    val currentCandidates: List<Candidate> get() = candidates

    /**
     * Whether the field holds text before the caret (or a selection), as far as the keyboard already knows without asking the
     * field: the word being typed, or where this logic expects the caret after its own edits, or else where the field last
     * [reported] it (the larger end of its selection; -1 for unknown). Nothing is read from the field and nothing allocated.
     */
    fun textBeforeCaret(reported: Int): Boolean {
        if (composing.isNotEmpty()) return true
        val ed = editor ?: return false
        return if (ed.expectedSelection(probe)) maxOf(probe[0], probe[1]) > 0 else reported > 0
    }
    val incognito: Boolean get() = profile.incognito || config.incognitoForce

    /**
     * Whether words typed, swiped, flicked or dictated in this field may be shown to the provider for learning. False in
     * incognito fields and in fields that ask for no suggestions (the app says its text is not prose). Every learning
     * hook goes through this one check.
     */
    private val learns: Boolean get() = learnsIn(profile, config.incognitoForce)

    /**
     * Whether a space (or punctuation) may put another word in place of the one typed: auto-correct, and on "Hindi (Latin to
     * Devanagari)" ([Transliteration]) its own switch instead, since writing the Devanagari word is what that layout is for.
     */
    private val spaceChangesWords: Boolean
        get() = if (Transliteration.isLayout(languageId)) config.translitSpace else config.autoCorrect

    /** Words the user fixes by hand ("Learn from your corrections"). */
    private val handFixes = HandFixes()

    /**
     * The user's own corrections are learned and made only in plain text fields: never in a password field, nor in an email,
     * phone, web address, postal address or person-name field (see [CorrectionRules]).
     */
    private val ownCorrections: Boolean
        get() = config.learnCorrections && profile.composing && !profile.isPassword && PersonalField.of(profile.inputType) == PersonalField.TEXT

    /**
     * A swipe here may be recorded by "Record my swipes to improve swipe typing": where the keyboard may learn ([learns]: not
     * incognito, not a field that asks for no suggestions or no personalised learning), whole words, never a password field,
     * only plain text (never an email, phone, web address, postal address or person-name field: [PersonalField.TEXT]), and not
     * on "Hindi (Latin to Devanagari)", whose words are not the letters swiped.
     */
    val swipeRecordable: Boolean
        get() = learns && profile.composing && !profile.isPassword && PersonalField.of(profile.inputType) == PersonalField.TEXT &&
            !Transliteration.isLayout(languageId)

    /** [stats], but only where words may be counted: where [learns], the keyboard handles whole words ([InputProfile.composing]), and never in a password field. */
    private val counter: TypingStats? get() = if (learns && profile.composing && !profile.isPassword) stats else null

    private val smartText: Boolean get() = profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT

    // ---- field lifecycle ----

    /**
     * A field starts. [sameField]: the same field goes on (the language changed inside it), so its personal-detail visit goes
     * on too: what it holds is not counted as a use until the field is left or its action pressed.
     */
    fun startInput(editor: TextEditor?, profile: InputProfile, sameField: Boolean = false) {
        endDictationPreview() // "Show words as I speak": the words shown are never left behind as text
        this.editor?.finishComposingText()
        if (!sameField) translationEnd = null
        if (!sameField) personal?.finish(edits)
        history = editor as? EditHistory
        // what Kaon itself writes is told to the personal-details learning, so that text from elsewhere stands out from it
        this.editor = personal?.let { p -> editor?.let { OwnInsertions(it, p) } } ?: editor
        this.profile = profile
        if (!sameField) personal?.start(profile, { learns }, edits)
        provider.onCarefulCorrection(config.carefulCorrection)
        provider.onMixLanguages(config.mixLanguages)
        provider.onWordsWanted(config.suggestions)
        provider.onEnabledLanguages(enabledLanguages)
        provider.onInputStarted(languageId, !learns)
        prepareFlickWords(languageId)
        resetTransientState()
        if (editor?.expectedSelection(probe) == true) pushState(probe[0], probe[1], probe[2], probe[3], base = true)
        refreshSuggestions()
        updateAutoShift()
    }

    fun finishInput() {
        endDictationPreview()
        personal?.finish(edits)
        editor?.takeIf { composing.isNotEmpty() }?.finishComposingText()
        editor = null
        history = null
        resetTransientState()
        publish(emptyList())
        publishFlickWords(null, emptyList())
    }

    /** Re-evaluates strip and capitalisation, e.g. after a setting changed. */
    fun refresh() {
        refreshSuggestions()
        updateAutoShift()
    }

    private fun resetTransientState() {
        replaceComposing()
        candidates = emptyList()
        lastAutoCorrect = null
        lastSwipe = null
        forgetPairs()
        swipeOutcomes?.fieldEnded() // a swipe taken back and not typed again is not recorded
        lastDictation = null
        lastWordDeletion = null
        rejectedWord = null
        handFixes.forget()
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
        previousWordsCache = null
        contextWords = null
        composingGlued = false
        composingInCode = false
        composingFragment = false
        regionPending = false
        sawComposingReport = false
        stateCount = 0
        cursorBurst = false
        burstDirty = false
        winValid = false
        clearDeleteSlide()
        lastDeleteUndo = DeleteUndo.NONE
        composingBeforeWord = false
        // no word of the field outlives it: the emoji suggestions are told there is no word, and forget the sentence too
        if (emojiWord.isNotEmpty() || emojiSentence.isNotEmpty()) {
            emojiWord = ""
            emojiCompleted = false
            emojiStarts = false
            emojiSentence = emptyList()
            listener.onEmojiContext("", false, false, emptyList())
        }
    }

    // ---- key input ----

    /** A character key or popup choice. [text] is already cased. */
    fun onText(text: String) {
        val ed = editor ?: return
        if (text.isEmpty()) return
        if (Cjk.isKanaKeys(languageId) && Romaji.isMark(text)) {
            // the 12-key layout's marks key: the last kana typed becomes voiced or small (が from か), in any field
            ed.batch { markKana(ed, text) }
            afterEdit()
            return
        }
        personal?.typed(text)
        if (converting()) {
            ed.batch { convertingText(ed, text) }
            afterEdit()
            return
        }
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            val inWord = composing.isNotEmpty()
            // the Korean keys compose syllables in every field (a password or address field too): composing is how Hangul is typed
            val hangul = Cjk.isKorean(languageId) && text.length == 1 && Hangul.isJamo(text[0])
            if ((profile.composing || hangul) && (TextUtil.isWordText(text, inWord) || inWord && TextUtil.isJoiner(text))) {
                typeWordChar(ed, text)
            } else if (!profile.composing && TextUtil.isWordText(text, false)) {
                wordTaps?.dropPending()
                restorePendingSpace(ed, text)
                ed.commitText(text)
                clearFlagsAfterPlainCommit()
            } else {
                typeSeparator(ed, text)
            }
        }
        afterEdit()
    }

    private fun typeWordChar(ed: TextEditor, text: String) {
        if (composing.isEmpty()) {
            pairRevert = null // a new word: the backspace no longer restores a contraction put back before it
            restorePendingSpace(ed, text)
            if (ed.hasSelection()) ed.commitText("") // typing over a selection replaces it
        }
        spaceAutoInserted = false
        lastSpaceAt = NEVER
        if (Cjk.isKorean(languageId) && text.length == 1 && Hangul.isJamo(text[0])) {
            // a key joins the syllable before it (가 + ㄴ = 간, 간 + ㅏ = 가나): the word's taps no longer match its letters
            val after = Hangul.type(composing, text)
            if (after != composing.toString() + text) wordTaps?.clear() else wordTaps?.onLetter(composingGeneration, composing, text)
            composing.setLength(0)
            composing.append(after)
            ed.setComposingText(composing)
            return
        }
        if (config.vietnameseTelex && VietnameseTelex.isLayout(languageId)) {
            val before = composing.toString()
            val after = telex.type(before, text)
            if (after != before + text) {
                // the key changed the word (a mark or a tone): its taps no longer match its letters
                wordTaps?.clear()
                composing.setLength(0)
                composing.append(after)
                ed.setComposingText(composing)
                return
            }
        }
        wordTaps?.onLetter(composingGeneration, composing, text)
        composing.append(text)
        ed.setComposingText(composing)
    }

    /** Anything that ends a word: punctuation, symbols, digits typed outside a word, multi-character keys. */
    private fun typeSeparator(ed: TextEditor, text: String) {
        wordTaps?.dropPending()
        var smartClosed = false
        if (composing.isNotEmpty()) {
            finishWord(ed, text, allowCorrection = isCorrectionTrigger(text))
        } else {
            val closes = text.length == 1 && TextUtil.SMART_CLOSERS.indexOf(text[0]) >= 0
            // a hyphen joins like a closer, but only Kaon's own space goes: "well-" after a tapped "well", " - " after a typed space
            val joins = closes || text == "-"
            if (config.smartPunctuation && smartText && spaceAutoInserted && joins && ed.textBefore(1).lastOrNull() == ' ') {
                // French keeps the space before ! ? ; : (as when the space was typed); the next word still gets one after it
                // (several languages typed at once: as the sentence's language, so "!" after an English word has no space)
                if (!TextUtil.keepsSpaceBefore(provider.currentLanguage() ?: locale, text[0])) ed.deleteSurroundingText(1, 0)
                smartClosed = true
            } else if (!closes || pendingSpaceAfter == null) {
                restorePendingSpace(ed, text)
            }
        }
        ed.commitText(text)
        spaceAutoInserted = false
        pendingSpaceAfter = if (smartClosed && text.length == 1 && TextUtil.SPACE_AFTER.indexOf(text[0]) >= 0) text[0] else null
        lastSpaceAt = NEVER
    }

    /** If punctuation was typed after an auto space and the next thing is a word or an opening bracket, put the space back. */
    private fun restorePendingSpace(ed: TextEditor, next: String) {
        val p = pendingSpaceAfter ?: return
        pendingSpaceAfter = null
        if (ed.textBefore(1).lastOrNull() != p) return
        val first = next.firstOrNull() ?: return
        if (first.isLetterOrDigit() || TextUtil.OPENERS.indexOf(first) >= 0) ed.commitText(" ")
    }

    private fun clearFlagsAfterPlainCommit() {
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
    }

    fun onSpace() {
        val ed = editor ?: return
        if (converting() && composing.isNotEmpty()) {
            // the best conversion of the reading (or of its start: the rest stays to go on with); no space after it
            ed.batch {
                if (Cjk.conversionLanguage(languageId) == "ja") setComposing(ed, Romaji.finish(composing))
                val best = conversionsOf(composing.toString()).firstOrNull()
                if (best != null) pickConversion(ed, best, first = true) else commitReading(ed)
            }
            afterEdit()
            return
        }
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            val now = clock()
            if (spaceAutoInserted && composing.isEmpty() && ed.textBefore(1).lastOrNull() == ' ') {
                // the word before the cursor already has the space this logic put there (after a swipe, a flick or a picked
                // suggestion): a habitual space tap only confirms it. It counts as the user's first space, so a second tap
                // still makes the full stop, but one tap never does.
                spaceAutoInserted = false
                pendingSpaceAfter = null
                lastSpaceAt = now
                return@batch
            }
            if (tryDoublePeriod(ed, now)) return@batch
            pendingSpaceAfter = null
            personal?.tokenEnds(ed)
            if (composing.isNotEmpty()) finishWord(ed, " ", allowCorrection = true)
            ed.commitText(" ")
            spaceAutoInserted = false
            lastSpaceAt = now
        }
        afterEdit()
    }

    /** What a double space turns into: a full stop and a space, or the Devanagari danda for Hindi. */
    private fun sentenceEnd(): String =
        if (locale.startsWith("hi", ignoreCase = true) && !locale.contains("-Latn", ignoreCase = true)) "\u0964 " else ". " // Hinglish: Latin letters, full stop

    private fun tryDoublePeriod(ed: TextEditor, now: Long): Boolean {
        if (!config.doubleSpacePeriod || !smartText || composing.isNotEmpty()) return false
        if (lastSpaceAt == NEVER || now - lastSpaceAt > DOUBLE_SPACE_MS) return false
        if (ed.hasSelection()) return false
        // a few characters back: the vowel signs that end Hindi words are marks that belong to the letter under them
        val before = ed.textBefore(DOUBLE_SPACE_LOOKBACK)
        val sp = before.length - 1
        if (sp < 1 || before[sp] != ' ') return false
        val c = before[sp - 1]
        if (!(c.isLetterOrDigit() || TextUtil.PERIOD_AFTER.indexOf(c) >= 0 || TextUtil.endsInWord(before, sp))) return false
        ed.deleteSurroundingText(1, 0)
        ed.commitText(sentenceEnd())
        lastSpaceAt = NEVER
        spaceAutoInserted = false
        pendingSpaceAfter = null
        return true
    }

    /** Backspace. [repeatCount] 0 for the first press, more while the key is held. */
    fun onDelete(repeatCount: Int) {
        listener.onTextChangedElsewhere()
        // the hold repeat fired: a slide can no longer start from this touch (as in 0.1.6, where there was none), so nothing
        // the repeat erased can ever be put back by one
        if (repeatCount > 0 && (slide == Slide.ARMED || slide == Slide.CLAIMED)) clearDeleteSlide()
        val ed = editor ?: return
        if (converting() && composing.isNotEmpty() && !ed.hasSelection()) {
            // one letter (or kana) of the reading
            lastDeleteUndo = DeleteUndo.NONE
            ed.batch {
                val cut = if (composing.length >= 2 && Character.isSurrogatePair(composing[composing.length - 2], composing[composing.length - 1])) 2 else 1
                setComposing(ed, composing.substring(0, composing.length - cut))
            }
            afterEdit()
            return
        }
        // a slide may start from this touch-down: note what this delete removes, from memory (the field is asked nothing more)
        val noting = repeatCount == 0 && slide == Slide.ARMED && !downDone
        lastDeleteUndo = DeleteUndo.NONE
        val swiped = lastSwipe?.word
        val dictation = lastDictation
        val autoCorrect = lastAutoCorrect
        var removed: String? = null
        var left = ""
        // "Let the next word fix a swiped pair": the first backspace after a word was put back restores the contraction
        if (repeatCount == 0 && pairRevert != null && !ed.hasSelection()) {
            var restored = false
            ed.batch { restored = restorePair(ed) }
            if (restored) {
                lastDeleteUndo = DeleteUndo.NONE
                if (noting) clearDeleteSlide()
                afterEdit()
                return
            }
        }
        pairRevert = null
        ed.batch {
            pendingSpaceAfter = null
            spaceAutoInserted = false
            lastSpaceAt = NEVER
            when {
                composing.isNotEmpty() -> {
                    dropSwipe()
                    lastDictation = null
                    // (a backspace in a Korean syllable takes back one key, not the syllable: nothing known to put back)
                    if (noting && !(Cjk.isKorean(languageId) && Hangul.composes(composing))) {
                        removed = String(Character.toChars(composing.codePointBefore(composing.length)))
                    }
                    deleteFromComposing(ed)
                }
                ed.hasSelection() -> {
                    lastAutoCorrect = null
                    dropSwipe()
                    swipeOutcomes?.edited()
                    lastDictation = null
                    ed.sendBackspace()
                    if (noting) clearDeleteSlide() // text was selected after all: the delete key keeps its old behaviour
                }
                repeatCount == 0 && undoDictation(ed) -> {
                    lastDeleteUndo = DeleteUndo.DICTATION
                    if (dictation != null) {
                        removed = dictation.text
                        left = dictation.replaced.orEmpty()
                    }
                }
                repeatCount == 0 && undoSwipe(ed) -> {
                    lastDeleteUndo = DeleteUndo.SWIPE
                    lastDeleteUndoWord = swiped.orEmpty()
                    removed = swiped.orEmpty() + " "
                }
                repeatCount == 0 && undoAutoCorrect(ed) -> {
                    lastDeleteUndo = if (autoCorrect?.conversion == true) DeleteUndo.CONVERSION else DeleteUndo.AUTO_CORRECT
                    if (autoCorrect != null) {
                        removed = autoCorrect.corrected + autoCorrect.separator
                        left = autoCorrect.typed
                    }
                }
                else -> {
                    lastAutoCorrect = null
                    dropSwipe()
                    // text before the cursor deleted (or a word reopened): what is typed next is not tied to a swipe
                    swipeOutcomes?.edited()
                    forgetPairs()
                    lastDictation = null
                    ed.sendBackspace()
                    if (repeatCount == 0) reopenWord(ed)
                }
            }
        }
        afterEdit()
        if (noting && slide == Slide.ARMED) {
            downDone = true
            downKnown = removed != null
            downRemoved = removed.orEmpty()
            downLeft = if (removed != null) left else ""
            downEdits = edits
        }
    }

    /**
     * The composing word becomes [word] (empty: none). The one place, with typing a letter and [deleteFromComposing], where
     * the composing word changes: a different word, so the taps of the one before are forgotten (a word put back has none).
     */
    private fun replaceComposing(word: CharSequence = "") {
        composing.setLength(0)
        composing.append(word)
        composingGeneration++
        wordTaps?.clear()
    }

    private fun deleteFromComposing(ed: TextEditor) {
        if (Cjk.isKorean(languageId) && Hangul.composes(composing)) {
            // the last key of the syllable goes (값 갑 가 ㄱ), as Korean keyboards do
            val after = Hangul.backspace(composing)
            composing.setLength(0)
            composing.append(after)
            wordTaps?.clear()
        } else {
            val last = composing.codePointBefore(composing.length)
            composing.setLength(composing.length - Character.charCount(last))
            wordTaps?.truncate(composing.length)
        }
        if (composing.isEmpty()) {
            ed.setComposingText("")
            ed.finishComposingText()
        } else {
            ed.setComposingText(composing)
        }
    }

    /** Backspace right after an auto-correction puts the originally typed word back as the composing word. */
    private fun undoAutoCorrect(ed: TextEditor): Boolean {
        val ac = lastAutoCorrect ?: return false
        lastAutoCorrect = null
        val tail = ac.corrected + ac.separator
        if (ed.textBefore(tail.length).toString() != tail) return false
        ed.deleteSurroundingText(tail.length, 0)
        replaceComposing(ac.typed)
        ed.setComposingText(composing)
        rejectedWord = ac.typed
        if (ac.shortcut) {
            // a shortcut taken back: nothing to learn from, nothing to count; it is left as typed while it stays the word
            rejectedCorrection = null
            return true
        }
        rejectedCorrection = ac.corrected
        handFixes.undone(ac.typed)
        if (ac.conversion) counter?.conversionUndone() else counter?.autocorrectUndone()
        // nothing is learned yet: the user may be about to fix the word by hand. It counts as chosen only if the word is
        // finished as it is (see finishWord)
        return true
    }

    /** Backspace right after a swiped word removes the word and its space. */
    private fun undoSwipe(ed: TextEditor): Boolean {
        val sw = lastSwipe ?: return false
        val tail = sw.word + " "
        val there = ed.textBefore(tail.length).toString() == tail
        // the recorder waits for the word typed or swiped in its place (told before the swipe is forgotten)
        if (there) swipeOutcomes?.swipeUndone(startOf(ed, tail.length))
        dropSwipe()
        lastDictation = null
        if (!there) return false
        ed.deleteSurroundingText(tail.length, 0)
        counter?.swipeUndone(sw.word)
        return true
    }

    /** True when a transcript may be written into the current field (see [InputProfile.allowsDictation]). */
    val dictationAllowed: Boolean get() = editor != null && profile.allowsDictation

    /**
     * Writes a dictated [raw] transcript into the field as one piece of text: the word being typed is finished first (as
     * typed, nothing is corrected), a space is added before it when it follows a word and one after it when the text goes
     * on, and a selection is replaced. Nothing is sent: no Enter, no editor action, whatever the text says.
     *
     * Not done (returns false) in password fields and everywhere [InputProfile.allowsDictation] is false. In an incognito
     * field, and in a field that asks for no suggestions, nothing is shown to the provider for learning; elsewhere the words are, like typed ones. One backspace
     * right after removes the whole insertion again ([undoDictation]). [learn] false: nothing is shown to the provider for
     * learning here either (the words of an interrupted dictation from a private field, see the service's HeldDictation).
     */
    fun insertDictation(raw: String, language: String? = null, learn: Boolean = true): Boolean {
        val ed = editor ?: return false
        if (!profile.allowsDictation) {
            endDictationPreview()
            return false
        }
        val text = DictationText.prepare(raw, language, profile.multiLine)
        if (text.isEmpty()) {
            endDictationPreview()
            return false
        }
        // "Show words as I speak": the words shown while speaking go, and the final text takes their place (what they replaced
        // was taken out when they first appeared, and the word being typed finished then)
        val shown = preview != null
        val took = previewReplaced
        preview = null
        previewReplaced = null
        previewSpace = false
        // a slide from delete is under way (its words may be selected): it is cancelled first, which puts the text back as it
        // was at its touch-down, so the transcript lands at the caret and never replaces the slide's selection
        cancelDeleteSlideForTap()
        var inserted = ""
        var replaced: String? = null
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            lastWordDeletion = null
            rejectedWord = null
            if (shown) {
                ed.setComposingText("")
                replaced = took
            } else if (composing.isNotEmpty()) finishWord(ed, " ", allowCorrection = false)
            else if (ed.hasSelection()) {
                // kept in memory only, until the next edit, so one backspace can bring the replaced text back
                replaced = ed.selectedText()?.toString()?.takeIf { it.length <= MAX_RESTORABLE_SELECTION }
                ed.commitText("")
            }
            otherTextIn()
            val sb = StringBuilder()
            val before = ed.textBefore(WORD_LOOKBACK)
            val last = before.lastOrNull()
            if (last != null && !last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') sb.append(' ')
            sb.append(text)
            val next = ed.textAfter(1)
            val spaceWanted = smartText && !text.last().isWhitespace() &&
                (next.isEmpty() || !(next[0].isWhitespace() || TextUtil.SMART_CLOSERS.indexOf(next[0]) >= 0))
            if (spaceWanted) sb.append(' ')
            inserted = sb.toString()
            ed.commitText(inserted)
            spaceAutoInserted = spaceWanted
            pendingSpaceAfter = null
            lastSpaceAt = NEVER
            if (learns && learn) learnFrom(text, learnedPrevious(before, 0))
        }
        afterEdit()
        lastDictation = DictationCommit(inserted, replaced) // after afterEdit(), which does not touch it
        return true
    }

    /** "Show words as I speak": what the field shows of the words heard so far (composing text, with its leading space), or null. */
    private var preview: String? = null

    /** The selection the words shown took the place of (memory only, at most [MAX_RESTORABLE_SELECTION] characters). */
    private var previewReplaced: String? = null

    /** Showing them finished the word being typed, which added the space after it. */
    private var previewSpace = false

    /** Words of a dictation are shown in the field while the user speaks ([showDictationPreview]). */
    val previewing: Boolean get() = preview != null

    /**
     * "Show words as I speak" (after 0.1.36): the words heard so far, [raw], are shown in the field as underlined composing text
     * where the final text will go, and replaced by it ([insertDictation]) or taken out again ([endDictationPreview]). The first
     * time, the field is made ready as [insertDictation] does: the word being typed is finished as typed, a selection is taken
     * out (and kept to be put back), and the words get a space before them where the final text would. Never learned. False
     * where dictation may not write ([InputProfile.allowsDictation]).
     */
    fun showDictationPreview(raw: String): Boolean {
        val ed = editor ?: return false
        if (!profile.allowsDictation) return false
        val text = DictationText.prepare(raw, null, profile.multiLine)
        if (text.isEmpty()) return false
        val now = preview
        if (now == null) cancelDeleteSlideForTap()
        ed.batch {
            if (now == null) {
                lastAutoCorrect = null
                lastSwipe = null
                lastDictation = null
                lastWordDeletion = null
                rejectedWord = null
                if (composing.isNotEmpty()) {
                    finishWord(ed, " ", allowCorrection = false)
                    previewSpace = true
                } else if (ed.hasSelection()) {
                    previewReplaced = ed.selectedText()?.toString()?.takeIf { it.length <= MAX_RESTORABLE_SELECTION }
                    ed.commitText("")
                }
            }
            val lead = if (now != null) now.takeWhile { it == ' ' } else {
                val last = ed.textBefore(WORD_LOOKBACK).lastOrNull()
                if (last != null && !last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') " " else ""
            }
            val next = lead + text
            preview = next
            ed.setComposingText(next)
        }
        return true
    }

    /**
     * Takes the words shown while speaking out of the field again (the dictation was cancelled, gave nothing, or is going on out
     * of sight), with the space showing them added after a finished word, and puts back a selection they replaced. Idempotent.
     */
    fun endDictationPreview() {
        if (preview == null) return
        val ed = editor
        val back = previewReplaced
        val space = previewSpace
        preview = null
        previewReplaced = null
        previewSpace = false
        if (ed == null) return
        ed.batch {
            ed.setComposingText("")
            ed.finishComposingText()
            if (space && ed.textBefore(1).toString() == " ") ed.deleteSurroundingText(1, 0)
            if (!back.isNullOrEmpty()) ed.commitText(back)
        }
        afterEdit()
    }

    /** Where the editor's caret is after Kaon's own edits (start, end), or null when that is not known. */
    fun expectedCaret(): IntArray? {
        val ed = editor ?: return null
        val out = IntArray(4)
        return if (ed.expectedSelection(out)) intArrayOf(out[0], out[1]) else null
    }

    /**
     * Shows the words of a dictated text to the provider, each with the word before it. Only called where [learns] (so never
     * in an incognito field or in a field that asks for no suggestions).
     */
    private fun learnFrom(text: String, wordBefore: String?) {
        var previous = wordBefore
        var count = 0
        var i = 0
        while (i < text.length && count < MAX_LEARNED_DICTATION_WORDS) {
            val cp = text.codePointAt(i)
            if (!TextUtil.isLetterOrMark(cp)) {
                i += Character.charCount(cp)
                continue
            }
            var j = i
            while (j < text.length && TextUtil.isWordCodePoint(text.codePointAt(j), true)) j += Character.charCount(text.codePointAt(j))
            val word = text.substring(i, j)
            provider.onWordCommitted(word, previous, languageId)
            previous = word
            count++
            i = j
        }
    }

    /** Backspace right after a dictation removes all of it (with the spaces added around it). */
    private fun undoDictation(ed: TextEditor): Boolean {
        val d = lastDictation ?: return false
        lastDictation = null
        if (ed.textBefore(d.text.length).toString() != d.text) return false
        ed.deleteSurroundingText(d.text.length, 0)
        if (!d.replaced.isNullOrEmpty()) ed.commitText(d.replaced) // the caller's batch makes this one step
        return true
    }

    /**
     * A swipe produced [words] (best first, already cased). The best one is committed followed by a space, after finishing
     * any word being typed; all of them go to the strip so a tap can swap the choice. Backspace right after removes the
     * word again. Learning happens only where [learns] (not in incognito or no-suggestion fields). Does nothing unless this is a plain text field.
     */
    fun onSwipeWords(swiped: List<String>) {
        val ed = editor ?: return
        // "Hindi (Latin to Devanagari)": the Latin spellings swiped become the Devanagari words they stand for
        var words = if (config.translitSwipe && Transliteration.isLayout(languageId)) provider.swipeWords(swiped, languageId) else swiped
        val best = words.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return
        if (!smartText) return
        // a swiped word is the user's own typing: the word as swiped, as for a typed word the letters typed, not what a fix
        // ("Fix missing apostrophes") puts in for it; what goes in is told by the editor wrapper ([PersonalChips.inserted])
        personal?.typed(best)
        ed.batch {
            lastSwipe = null // the swipe before is over, its word kept (before this one is looked at: a fix undone there counts)
            lastAutoCorrect = null
            pairRevert = null
            lastDictation = null
            lastWordDeletion = null
            rejectedWord = null
            previousWordsCache = null // the word before the next one typed is the swiped one
            contextWords = null
            if (ed.hasSelection() && composing.isEmpty()) ed.commitText("")
            // "Elided words in one swipe": after a typed "l'" the swiped word joins it ("l'" + "homme"), without a head of its own
            val head = if (config.swipeElisions) typedElisionHead(ed) else 0
            if (head > 0) {
                if (composing.isNotEmpty()) finishWord(ed, "", allowCorrection = false)
                words = words.map { Elision.content(it, KdicDictionaries.languageOf(languageId)) }.filter { it.isNotEmpty() }.distinct()
                if (words.isEmpty()) return@batch
            } else if (composing.isNotEmpty()) {
                finishWord(ed, " ", allowCorrection = true)
                ed.commitText(" ")
            } else {
                restorePendingSpace(ed, best)
                addSpaceBeforeWord(ed)
            }
            // the text before the word, read once: one character more for the language mix of the apostrophe fix
            val fixing = swipeFixes()
            val wide = ed.textBefore(if (fixing && config.mixLanguages) WORD_LOOKBACK + 1 else WORD_LOOKBACK)
            val before = if (wide.length > WORD_LOOKBACK) wide.subSequence(wide.length - WORD_LOOKBACK, wide.length) else wide
            // (after a typed head the word before is the one before the head: "l'homme" is learned as "homme" after it)
            val previous = learnedPrevious(before, head)
            // "Pick its or it's by the sentence": "it's" after "of" or "changed" goes in as "its", the decoder's choice on the strip
            val ordered = if (config.twinsBySentence && !Transliteration.isLayout(languageId)) {
                provider.swipeTwins(words, adjacentWord(before), languageId).ifEmpty { words }
            } else {
                words
            }
            // "Fix it's/its-like pairs by the sentence": "were" after "I think" goes in as "we're", the decoder's choice on the strip
            val paired = if (config.pairsBySentence && !Transliteration.isLayout(languageId)) {
                val sentence = if (config.mixLanguages) TextUtil.previousWords(wide, 0, MIX_CONTEXT_WORDS, cutAtStart = wide.length > WORD_LOOKBACK) else emptyList()
                val more = pairsDeFrHere()
                provider.swipePairs(ordered, adjacentWord(before), languageId, sentence, config.mixLanguages, more, more && adjacentGlued(before)).ifEmpty { ordered }
            } else {
                ordered
            }
            // the word as swiped, for a fix the strip can take back: the decoder's best (after "its or it's", as in 0.1.30), so a
            // pair's word swapped back is remembered as undone and not put in again ([swipeKept])
            val swipedBest = ordered.first()
            // "Fix missing apostrophes" for swiped words: "im" becomes "I'm" with "im" second on the strip, "its" stays with "it's"
            val shown = if (fixing) swipeApostrophes(wide, before, paired) else paired
            val word = shown.first()
            ed.commitText("$word ")
            // "Let the next word fix a swiped pair": this word may put the swiped word before it back, and may itself be put back
            // (after a word put back, this word is learned without the word before: the backspace may still restore it)
            val learnPrevious = if (revertPairBefore(ed, word, " ", swiped = true)) null else previous
            val pairChanged = config.pairsWordAfter && word == paired.first() && word != swipedBest
            val at = startOf(ed, word.length + 1, needed = pairChanged || recordingSwipes)
            pairBack = if (pairChanged) PairBack(word, swipedBest, at) else null
            lastSwipe = SwipeCommit(word, fix = if (word != swipedBest) SwipeFix(swipedBest, word) else null)
            swipeOutcomes?.swipeCommitted(word, swipeRecordable, at)
            spaceAutoInserted = true
            pendingSpaceAfter = null
            lastSpaceAt = NEVER // the space is ours, not the user's: it does not start a double space
            if (learns) provider.onSwipeWordCommitted(word, learnPrevious, languageId)
            counter?.wordSwiped(word)
            candidates = shown.take(SLOTS).mapIndexed { i, w ->
                Candidate(w, if (i == 0) CandidateKind.TYPED else CandidateKind.CORRECTION)
            }
            publish(if (config.suggestions) candidates else emptyList())
        }
        // the swiped word is now the word before the cursor: the emoji suggestions and the flick-up words follow it, while the
        // strip keeps the swipe's alternatives
        refreshSuggestions(keepStrip = true)
        updateAutoShift()
    }

    /**
     * The swipe's [words] (best first) as "Fix missing apostrophes" and its "Also for swiped words" make them, read where the
     * swiped word is about to go (the words of its sentence, as the bar asks the provider for a typed word); [words] unchanged
     * with either switch off, on "Hindi (Latin to Devanagari)", or where the provider has nothing to say.
     */
    private fun swipeApostrophes(wide: CharSequence, before: CharSequence, words: List<String>): List<String> {
        val word = words.first()
        val previous = if (config.mixLanguages) {
            TextUtil.previousWords(wide, 0, MIX_CONTEXT_WORDS, cutAtStart = wide.length > WORD_LOOKBACK)
        } else {
            TextUtil.previousWords(before, 0, 2)
        }
        // where a typed word is not corrected, a swiped one is not either: glued to the token before it ("x/im"), after text
        // that looks like code (with Careful auto-correct), or continuing a word
        val at = StringBuilder(before.length + word.length).append(before).append(word)
        val glued = TextUtil.gluedToToken(at, word.length)
        val inCode = config.carefulCorrection && TextUtil.looksLikeCode(at, word.length)
        val fragment = TextUtil.continuesWord(at, word.length)
        val request = SuggestionRequest(
            composing = word,
            previousWords = previous,
            languageId = languageId,
            locale = locale,
            maxResults = SLOTS,
            incognito = incognito,
            careful = config.carefulCorrection,
            // put in by itself only where a space would put it in for a typed word; otherwise it is offered on the strip
            allowAutoCorrect = spaceChangesWords && profile.autoCorrect && !(glued || inCode || fragment),
            shorthand = config.chatShorthand,
            learnCorrections = ownCorrections,
            mixLanguages = config.mixLanguages,
            fixApostrophes = true,
        )
        return provider.swipeApostrophes(words, request).ifEmpty { words }
    }

    /**
     * The word right before the cursor when only spaces part it from the cursor ("of " gives "of"), for "Pick its or it's by the
     * sentence"; null at the start of the text read, after a comma, a full stop, a line break or any other mark.
     */
    private fun adjacentWord(before: CharSequence): String? {
        var end = before.length
        while (end > 0 && (before[end - 1] == ' ' || before[end - 1] == '\u00A0')) end--
        if (end == 0 || !Character.isLetter(before[end - 1])) return null
        return TextUtil.previousWords(before.subSequence(0, end), 0, 1).lastOrNull()
    }

    /**
     * True if the word [adjacentWord] finds in [before] is joined to the word before it by a hyphen ("dit-il ", "va-t-on "): its
     * subject comes after its verb, so no word of the German and French pairs is asked for after it.
     */
    private fun adjacentGlued(before: CharSequence): Boolean {
        val word = adjacentWord(before) ?: return false
        var end = before.length
        while (end > 0 && (before[end - 1] == ' ' || before[end - 1] == '\u00A0')) end--
        val start = end - word.length
        return start > 0 && (before[start - 1] == '-' || before[start - 1] == '\u2010')
    }

    /** "Also das/dass, a/à and the like" is on and this is a German or French layout: no other layout reads the setting. */
    private fun pairsDeFrHere(): Boolean = config.pairsDeFr && ContextPairs.appliesMore(languageId)

    /** True if [text] is the "a lot" that "Light grammar fixes" puts in for "alot" (only with the setting on). */
    private fun isALot(text: String): Boolean = config.lightGrammar && (text == "a lot" || text == "A lot")

    /** Learns "a lot" ([isALot]) as the words "a" and "lot", the first after [previous], as if typed one by one. */
    private fun learnALot(text: String, previous: String?) {
        val a = text.substringBefore(' ')
        provider.onWordCommitted(a, previous, languageId)
        provider.onWordCommitted("lot", a, languageId)
    }

    /** "Catch slips when typing quickly" works from where the letters were tapped: off while *Use where you tap* is off. */
    private fun strongCorrection(): Boolean = config.strongCorrection && config.spatialCorrection

    /** "More slips caught when typing in a hurry" works from where the letters were tapped too: off while *Use where you tap* is off. */
    private fun hurriedCorrection(): Boolean = config.hurriedCorrection && config.spatialCorrection

    /**
     * True if [out] is two words that "Catch slips when typing quickly" put in for [typed]: the space was missed ("ofthe") or
     * landed on a letter of the bottom row ("germanbunity").
     */
    private fun isSplit(typed: String, out: String): Boolean {
        if (!strongCorrection() || typed.indexOf(' ') >= 0) return false
        val at = out.indexOf(' ')
        if (at <= 0 || at != out.lastIndexOf(' ') || at == out.length - 1) return false
        val joined = out.substring(0, at) + out.substring(at + 1)
        return when (out.length) {
            typed.length + 1 -> joined.equals(typed, ignoreCase = true)
            typed.length -> out.substring(0, at).equals(typed.substring(0, at), ignoreCase = true) &&
                out.substring(at + 1).equals(typed.substring(at + 1), ignoreCase = true)
            else -> false
        }
    }

    /** Learns a missed space's two words ([isSplit]) one by one, the first after [previous], as if typed so. */
    private fun learnSplit(text: String, previous: String?) {
        val a = text.substringBefore(' ')
        provider.onWordCommitted(a, previous, languageId)
        provider.onWordCommitted(text.substringAfter(' '), a, languageId)
    }

    /** A rule that reads the word right before the one typed is on: "its or it's", the pairs or the light grammar. */
    private fun byWordBefore(): Boolean = config.twinsBySentence || config.pairsBySentence || config.lightGrammar

    /** "Fix missing apostrophes" and its "Also for swiped words" are both on, and the layout is not "Hindi (Latin to Devanagari)". */
    private fun swipeFixes(): Boolean = config.fixApostrophes && config.fixApostrophesSwipe && !Transliteration.isLayout(languageId)

    /**
     * The word a swipe made now would follow (the word being typed, or the last word before the cursor), for "Pick swiped words
     * by the sentence"; null at the start of a sentence or of the field. Taken from what the last suggestion refresh read while
     * the caret is still where it was then, so a swipe does not ask the app for its text again; the field is read only when
     * nothing was read for this place (suggestions and auto-correct both off).
     */
    fun swipeContextWord(): String? {
        val ed = editor ?: return null
        if (composing.isNotEmpty()) return composing.toString()
        val cached = contextWords
        if (cached != null && contextAt >= 0 && ed.expectedSelection(probe) && probe[0] == contextAt && probe[1] == contextAt) {
            return cached.lastOrNull()
        }
        return TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), 0, 1).lastOrNull()
    }

    /**
     * The words before a swipe in its sentence, oldest first, at most two (the last is [swipeContextWord]), for a next-word model
     * ("Read the words before with Better suggestions"); empty at the start of a sentence or field. Read as [swipeContextWord]
     * reads the one: the word being typed, else the words the last refresh kept, else the text before the cursor.
     */
    fun swipeContextWords(): List<String> {
        val ed = editor ?: return emptyList()
        if (composing.isNotEmpty()) return listOf(composing.toString())
        val cached = contextWords
        if (cached != null && contextAt >= 0 && ed.expectedSelection(probe) && probe[0] == contextAt && probe[1] == contextAt) {
            return cached.takeLast(2)
        }
        return TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), 0, 2)
    }

    /** A strip tap right after a swipe replaces the swiped word by the tapped alternative. Returns true if it did. */
    private fun replaceSwipeWord(ed: TextEditor, cand: Candidate): Boolean {
        val sw = lastSwipe ?: return false
        if (composing.isNotEmpty()) return false
        if (cand.text == sw.word) return true // the swiped word itself: nothing to replace, nothing to learn again
        val tail = sw.word + " "
        if (ed.textBefore(tail.length).toString() != tail) {
            dropSwipe() // the word was changed: whether it was kept is not known
            lastDictation = null
            return false
        }
        forgetPairs() // the user chose the word: the word after does not change it
        ed.batch {
            ed.deleteSurroundingText(tail.length, 0)
            ed.commitText(cand.text + " ")
            counter?.swipeSwapped(sw.word, cand.text)
            // the swipe goes on with another word (not kept as it was): what a fix undone on the strip waits for goes with it,
            // and picking the word as swiped over the fix waits for the swipe to be over ([swipeKept])
            val fix = sw.fix
            swipeCommit = SwipeCommit(cand.text, fix, rejectIn = languageId.takeIf { fix != null && cand.text == fix.plain && learns })
            swipeOutcomes?.swipeSwapped(cand.text)
            spaceAutoInserted = true
            lastSpaceAt = NEVER
            if (learns) {
                val previous = learnedPrevious(ed.textBefore(WORD_LOOKBACK), cand.text.length + 1)
                provider.onSwipeWordReplaced(sw.word, previous, languageId) // what the swipe taught was not meant
                provider.onSwipeWordCommitted(cand.text, previous, languageId)
            }
        }
        previousWordsCache = null
        contextWords = null
        refreshSuggestions(keepStrip = true) // the emoji and flick-up words follow the word swapped in
        updateAutoShift()
        return true
    }

    /**
     * The length of the elision head just typed before the cursor ("l'", "qu’", "dell'": the word being typed, or the end of the
     * text when it is not composing), on a layout of a language with elision; 0 when there is none.
     */
    private fun typedElisionHead(ed: TextEditor): Int {
        val language = KdicDictionaries.languageOf(languageId)
        if (!Elision.applies(language)) return 0
        val word = if (composing.isNotEmpty()) composing.toString() else TextUtil.trailingWord(ed.textBefore(WORD_LOOKBACK))
        val parts = Elision.split(word, language) ?: return 0
        return if (parts.tail.isEmpty()) word.length else 0
    }

    private fun addSpaceBeforeWord(ed: TextEditor) {
        val last = ed.textBefore(1).lastOrNull() ?: return
        if (!last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') ed.commitText(" ")
    }

    /** After deleting into a word, make the rest of the word composing again so suggestions follow the edit. */
    private fun reopenWord(ed: TextEditor) {
        if (!profile.composing || !config.suggestions && !spaceChangesWords) return
        if (ed.hasSelection()) return
        val after = ed.textAfter(1)
        if (after.isNotEmpty() && TextUtil.isWordCodePoint(Character.codePointAt(after, 0), false)) return
        // on a layout added after 0.1.30 a joiner between two letters is inside the word (ক্‌ষ), on every other one as before
        val joiners = AddedLayouts.isAdded(languageId)
        if (joiners && TextUtil.isJoiner(after.toString())) return
        val word = TextUtil.trailingWord(ed.textBefore(WORD_LOOKBACK), joiners = joiners)
        if (word.isEmpty()) return
        // mark the word as composing where it stands: nothing is deleted and typed again, so the field keeps whatever it
        // attached to the text (spans, links) and sees no edit; where that is not possible, rewrite it
        val reopened = ed.setComposingRegionBefore(word)
        if (!reopened) ed.deleteSurroundingText(word.length, 0)
        regionPending = reopened
        replaceComposing(word)
        if (!reopened) ed.setComposingText(composing)
        handFixes.reopened(word)
    }

    /**
     * Deletes the word before the cursor (the swipe-left gesture), by the rules of [DeleteWordLogic]: trailing spaces and
     * the unit before them, or one line break, one emoji, one punctuation run. The word being typed counts like any other
     * (it is committed as it is first: nothing is corrected, shown to the provider or learned). One call to the field, so
     * the editor's own undo takes it back in one step, and [undoWordDeletion] puts it back. A selection is left alone (nothing happens).
     * [words] (1 to 3) is how many words one call takes, for a run of quick swipes; the result says whether anything was deleted.
     */
    fun deleteWord(words: Int = 1): Boolean {
        val ed = editor ?: return false
        // a selection is never deleted by a gesture: it could not be taken back by the swipe right
        if (ed.hasSelection()) return false
        var any = false
        var deleted: WordDeletion? = null
        forgetPairs()
        ed.batch {
            lastAutoCorrect = null
            dropSwipe() // the word goes: not kept
            lastDictation = null
            pendingSpaceAfter = null
            spaceAutoInserted = false
            lastSpaceAt = NEVER
            rejectedWord = null
            val wasComposing = composing.toString()
            if (composing.isNotEmpty()) {
                replaceComposing()
                ed.finishComposingText()
            }
            val before = ed.textBefore(DeleteWordLogic.MAX_LOOKBACK)
            val n = DeleteWordLogic.charsToDelete(before, words.coerceIn(1, 3))
            if (n <= 0 || words > 1) handFixes.forget()
            if (n > 0) {
                any = true
                val text = before.subSequence(before.length - n, before.length).toString()
                ed.deleteSurroundingText(n, 0)
                if (words <= 1) handFixes.deleted(text, wasComposing)
                // only plain text fields that learn take part in undo: nothing typed in a password or incognito field is kept
                if (profile.composing && learns) deleted = WordDeletion(text, ed.textBefore(ANCHOR_LENGTH).toString())
            }
        }
        afterEdit()
        lastWordDeletion = deleted // after afterEdit(), which forgets older ones
        return any
    }

    /**
     * Puts back the word the last [deleteWord] removed, if nothing else was typed or moved since (the text before the cursor
     * is exactly what the deletion left). Returns whether it did.
     */
    /** True while a word deleted by [deleteWord] is waiting to be put back (anything typed or moved since forgets it). */
    fun canUndoWordDeletion(): Boolean = lastWordDeletion != null

    fun undoWordDeletion(): Boolean {
        val ed = editor ?: return false
        val d = lastWordDeletion ?: return false
        lastWordDeletion = null
        forgetPairs()
        if (composing.isNotEmpty() || ed.hasSelection() || ed.textBefore(ANCHOR_LENGTH).toString() != d.anchor) return false
        ed.batch { ed.commitText(d.text) }
        afterEdit()
        return true
    }

    // ---- slide left from backspace (0.1.7): the words before the caret are selected while the finger slides, deleted on the lift ----
    //
    // The touch-down on delete deletes exactly as in 0.1.6, before anything else (a character, or a whole swiped word, an
    // auto-correction or a dictation). Arming ([armDeleteSlide]) asks the field nothing: it only notes what this logic already
    // holds in memory. The touch-down's [onDelete] then notes what it removed when that is known from memory (a swiped word, an
    // auto-correction, a dictation, the end of the word being typed); a plain backspace sent to the field is not known and stands.
    // The field is read only when the slide selects its first word: the known delete is put back then (if the field is still as
    // the delete left it), the slide works on the text as it was at touch-down, a cancel puts everything back, and the undo
    // record covers exactly what the slide deleted. Nothing read or noted outlives the touch ([clearDeleteSlide]).
    // A hold repeat that fired ends the arming for good: the slide can then never start, and nothing the repeat erased comes back.

    private enum class Slide { IDLE, ARMED, CLAIMED, ACTIVE, ABANDONED }
    private var slide = Slide.IDLE

    // at touch-down, from memory only: the state that the touch-down's delete may change
    private var armComposing = ""
    private var armAutoCorrect: AutoCorrection? = null
    private var armSwipe: SwipeCommit? = null
    private var armDictation: DictationCommit? = null
    private var armWordDeletion: WordDeletion? = null
    private var armRejectedWord: String? = null
    private var armRejectedCorrection: String? = null
    private var armSpaceAutoInserted = false
    private var armPendingSpaceAfter: Char? = null
    private var armLastSpaceAt = NEVER

    // what the touch-down's delete did, as known from memory: it replaced [downRemoved] (just before the caret) by [downLeft]
    private var downDone = false
    private var downKnown = false
    private var downRemoved = ""
    private var downLeft = ""
    private var downEdits = 0L

    /** The touch-down's delete was put back when the slide started (a cancel then restores the state of the touch-down too). */
    private var tookBack = false

    /** The word that is composing again after a cancel (the one at touch-down, or the one the tap's delete reopened). */
    private var slideWord = ""

    /** Which take-back the last first backspace did (it is given back to the stats when the slide undoes that backspace). */
    private enum class DeleteUndo { NONE, SWIPE, AUTO_CORRECT, CONVERSION, DICTATION }
    private var lastDeleteUndo = DeleteUndo.NONE
    private var lastDeleteUndoWord = ""

    // while the slide is active: the caret, how many chars the first k units before it take, the units there are, what is selected
    private var slideAnchor = -1
    private val slideChars = IntArray(DeleteSlide.MAX_UNITS + 1)
    private var slideUnits = 0
    private var slideSelected = 0
    private var slideText = ""

    /** Forgets the slide and everything it noted or read (the text of the field included). */
    private fun clearDeleteSlide() {
        slide = Slide.IDLE
        armComposing = ""
        armAutoCorrect = null
        armSwipe = null
        armDictation = null
        armWordDeletion = null
        armRejectedWord = null
        armRejectedCorrection = null
        downDone = false
        downKnown = false
        downRemoved = ""
        downLeft = ""
        tookBack = false
        slideWord = ""
        slideAnchor = -1
        slideSelected = 0
        slideUnits = 0
        slideText = ""
    }

    /** Characters of the field's text the slide holds right now (tests: nothing is kept once the touch is over). */
    @androidx.annotation.VisibleForTesting
    internal val deleteSlideHeldChars: Int
        get() = slideText.length + downRemoved.length + downLeft.length + armComposing.length + slideWord.length

    /**
     * The finger went down on the delete key and may slide (called before that touch deletes anything). Asks the field
     * nothing: it notes the state the delete may change, from memory. False when no slide can select here: no field, or text
     * that the editor already knows to be selected (the delete key keeps its old behaviour then; a selection the editor does
     * not know about yet is found by the touch-down's own delete, which then ends the arming).
     */
    fun armDeleteSlide(): Boolean {
        clearDeleteSlide()
        val ed = editor ?: return false
        if (ed.expectedSelection(probe) && probe[0] != probe[1]) return false
        armComposing = composing.toString()
        armAutoCorrect = lastAutoCorrect
        armSwipe = lastSwipe
        armDictation = lastDictation
        armWordDeletion = lastWordDeletion
        armRejectedWord = rejectedWord
        armRejectedCorrection = rejectedCorrection
        armSpaceAutoInserted = spaceAutoInserted
        armPendingSpaceAfter = pendingSpaceAfter
        armLastSpaceAt = lastSpaceAt
        slide = Slide.ARMED
        return true
    }

    /** The touch on delete ended without a slide (a tap or a hold): what the arming noted is forgotten. */
    fun disarmDeleteSlide() {
        if (slide == Slide.ARMED) clearDeleteSlide()
    }

    /** The finger slid left from the delete key past the slop (nothing is selected yet). False when it was not armed. */
    fun beginDeleteSlide(): Boolean {
        if (slide != Slide.ARMED || editor == null) {
            clearDeleteSlide()
            return false
        }
        slide = Slide.CLAIMED
        return true
    }

    /**
     * Selects the [units] words (characters in a password field) before the caret, so the user sees what a lift deletes; 0 puts
     * the caret back. The first time [units] is more than 0 the field is read and the touch-down's delete is taken back (when it
     * is known). Returns the number of chars selected (it stops growing at the start of the text); 0 once the slide was
     * abandoned (the text changed under it).
     */
    fun selectForDeleteSlide(units: Int): Int {
        val ed = editor ?: return 0
        if (slide == Slide.CLAIMED) {
            if (units <= 0) return 0
            slide = if (startSelecting(ed)) Slide.ACTIVE else Slide.ABANDONED
            if (slide == Slide.ABANDONED) slideText = ""
            // the word at the cursor is no longer being typed: no emoji is offered for it while words are selected (a cancel
            // brings the same offer back)
            else publishEmojiContext("", emptyList(), null)
        }
        if (slide != Slide.ACTIVE) return 0
        val n = slideChars[units.coerceIn(0, slideUnits)]
        if (n == slideSelected) return n
        var ok = false
        ed.batch(text = false) { ok = ed.setSelection(slideAnchor - n, slideAnchor) }
        if (ok) slideSelected = n
        return slideSelected
    }

    /**
     * Reads the text before the caret (the first time the field is read for this touch) and, when the touch-down's delete is
     * known, puts back what it removed, if the field is still exactly as that delete left it (no other edit since, the caret
     * where the delete left it, the text it left before the caret). A plain backspace is not known: it stands, and the slide
     * works on the text as it is. False when the slide cannot start: it is abandoned and nothing changes.
     */
    private fun startSelecting(ed: TextEditor): Boolean {
        val known = downDone && downKnown
        // what this logic expects, before the field is asked (asking it updates the expectation)
        val expectedCaret = if (ed.expectedSelection(probe) && probe[0] == probe[1]) probe[0] else -1
        val c1 = ed.caretPosition()
        if (c1 < 0) return false
        // another edit of this logic since the touch-down (a second finger, a dictation): the touch is no longer a plain slide
        if (downDone && edits != downEdits) return false
        if (known && expectedCaret >= 0 && expectedCaret != c1) return false
        val now = ed.textBefore(DELETE_SLIDE_LOOKBACK).toString()
        if (known) {
            if (!now.endsWith(downLeft) || (composing.isNotEmpty() && !now.endsWith(composing))) return false
        }
        val word = composing.toString()
        var ok = true
        // the field may still report the state the delete left: that report is ours, not a change by the app
        pushState(c1, c1, if (composing.isEmpty()) -1 else c1 - composing.length, if (composing.isEmpty()) -1 else c1, base = false)
        ed.batch {
            if (composing.isNotEmpty()) {
                replaceComposing()
                ed.finishComposingText()
            }
            if (known && (downRemoved.isNotEmpty() || downLeft.isNotEmpty())) {
                ok = if (downLeft.isNotEmpty()) ed.setSelection(c1 - downLeft.length, c1) else true
                if (ok) ed.commitText(downRemoved)
            }
        }
        if (!ok) return false
        val then: String
        val c0: Int
        if (known) {
            then = now.substring(0, now.length - downLeft.length) + downRemoved
            c0 = c1 - downLeft.length + downRemoved.length
            when (lastDeleteUndo) {
                DeleteUndo.SWIPE -> counter?.swipeRestored(lastDeleteUndoWord)
                DeleteUndo.AUTO_CORRECT -> counter?.autocorrectUndoTakenBack()
                DeleteUndo.CONVERSION -> counter?.conversionUndoTakenBack()
                else -> {}
            }
            lastDeleteUndo = DeleteUndo.NONE
            tookBack = true
            slideWord = armComposing
        } else {
            then = now
            c0 = c1
            tookBack = false
            slideWord = word // the word the tap's delete reopened, as a tap leaves it
        }
        downRemoved = ""
        downLeft = ""
        lastAutoCorrect = null
        dropSwipe() // the slide deletes: not kept (a cancelled slide puts the swipe back below)
        lastDictation = null
        rejectedWord = null
        previousWordsCache = null
        contextWords = null
        slideUnits = DeleteSlide.boundaries(then, byCharacter = profile.isPassword, out = slideChars).coerceAtLeast(0)
        slideText = then
        slideAnchor = c0
        slideSelected = 0
        return true
    }

    /**
     * The finger lifted ([delete]) or the slide was given up. A lift deletes the selection in one step, but only if the field's
     * selection is still exactly the one the slide made and holds the text it selected (otherwise nothing is deleted: the app or
     * another touch changed the text). The swipe right and the Undo chip can put it back (in fields that learn). Without a
     * delete, everything goes back as it was at touch-down when the touch-down's delete was taken back: the text, the word
     * being typed (with its suggestions) and what a backspace would take back; after a plain backspace (which stands, as a tap)
     * the caret goes back and the word is composing again. Returns whether anything was deleted. Everything the slide read or
     * noted is forgotten here.
     */
    fun endDeleteSlide(delete: Boolean): Boolean {
        forgetPairs()
        val state = slide
        val anchor = slideAnchor
        val n = slideSelected
        val text = slideText
        val word = slideWord
        val restore = tookBack
        val autoCorrect = armAutoCorrect
        val swipe = armSwipe
        val dictation = armDictation
        val wordDeletion = armWordDeletion
        val rejected = armRejectedWord
        val rejectedFix = armRejectedCorrection
        clearDeleteSlide()
        val ed = editor ?: return false
        // claimed but nothing ever selected: the touch-down's delete stands, as for a tap; abandoned: the text is not ours to touch
        if (state != Slide.ACTIVE || anchor < 0) return false
        if (delete && n > 0) {
            val expected = text.substring(text.length - n)
            if (!ed.confirmSelection(anchor - n, anchor) || ed.selectedText()?.toString() != expected) return false
            var deleted: WordDeletion? = null
            ed.batch {
                pendingSpaceAfter = null
                spaceAutoInserted = false
                lastSpaceAt = NEVER
                ed.commitText("")
                // only plain text fields that learn take part in undo: nothing typed in a password or incognito field is kept
                if (profile.composing && learns && !profile.isPassword) {
                    deleted = WordDeletion(expected, ed.textBefore(ANCHOR_LENGTH).toString())
                }
            }
            afterEdit()
            lastWordDeletion = deleted // after afterEdit(), which forgets older ones
            return true
        }
        // cancelled: the caret back where it was, then the word being typed (and, when the touch-down's delete was taken back,
        // the take-backs as they were at touch-down)
        var reopened = false
        ed.batch {
            ed.setSelection(anchor, anchor)
            if (word.isNotEmpty() && profile.composing && text.endsWith(word)) {
                reopened = ed.setComposingRegionBefore(word)
                if (!reopened) {
                    ed.deleteSurroundingText(word.length, 0)
                    ed.setComposingText(word)
                }
                replaceComposing(word)
            }
        }
        regionPending = reopened
        if (restore) {
            lastAutoCorrect = autoCorrect
            lastSwipe = swipe
            lastDictation = dictation
            rejectedWord = rejected
            rejectedCorrection = rejectedFix
            spaceAutoInserted = armSpaceAutoInserted
            pendingSpaceAfter = armPendingSpaceAfter
            lastSpaceAt = armLastSpaceAt
        }
        previousWordsCache = null
        contextWords = null
        afterEdit()
        if (restore) lastWordDeletion = wordDeletion // after afterEdit(), which forgets it
        return false
    }

    /**
     * A tap on the strip (a word, an emoji, the copied text) or a flick word while a slide from delete is under way (a second
     * finger): the slide is cancelled first, which puts the text back as it was at its touch-down, so the tap lands at the caret
     * and never replaces the words the slide selected (they would be gone with no undo). The same as for a dictation.
     */
    private fun cancelDeleteSlideForTap() {
        if (slide != Slide.IDLE) endDeleteSlide(delete = false)
    }

    /**
     * Whether what the user does in this field may be remembered (their recent emoji, for example): false in password and
     * incognito fields and in fields that ask for no suggestions, the same rule that stops words from being learned.
     */
    val learningAllowed: Boolean get() = learns

    /**
     * Inserts [text], an emoji sequence (surrogate pairs, variation selectors and joiners are kept as one piece), at the cursor,
     * replacing a selection. The word being typed is finished first, as typed (nothing is corrected, and it is shown to the
     * provider for learning only where [learningAllowed]). The emoji itself is never shown to the provider. With [suggestion] (an
     * emoji suggested for the word before the cursor) it is spaced like a picked suggestion: a space before it unless there is
     * one, and one after it unless text follows right behind (that space goes again when punctuation is typed next); otherwise no
     * space is added. With [completeTo] (the whole word an emoji suggested for a beginning was meant for: "birthday" for
     * "birthd") the word being typed is finished as that word, in the case it was typed in. Returns false when no field is attached.
     */
    fun insertEmoji(text: String, suggestion: Boolean = false, completeTo: String? = null): Boolean {
        val ed = editor ?: return false
        if (text.isEmpty()) return false
        cancelDeleteSlideForTap()
        personal?.pasted()
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            rejectedWord = null
            if (composing.isNotEmpty()) {
                // never finished as a longer word when letters follow the cursor ("happy birt|day" stays as it is)
                val whole = completeTo?.takeUnless { TextUtil.startsWithWordChar(ed.textAfter(1)) }?.let { TextUtil.completeAsTyped(composing, it) }
                finishWord(ed, "", allowCorrection = false, completion = whole)
                lastAutoCorrect = null // a completion is not a correction to undo
            }
            otherTextIn()
            if (suggestion) {
                // after the word it was suggested for, spaced like a picked suggestion: a space before it unless there is one (or an opener), and one after unless text follows closely
                val last = ed.textBefore(1).lastOrNull()
                if (last != null && !last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') ed.commitText(" ")
                val next = ed.textAfter(1)
                val spaceWanted = next.isEmpty() || !(next[0].isWhitespace() || TextUtil.SMART_CLOSERS.indexOf(next[0]) >= 0)
                ed.commitText(if (spaceWanted && smartText) "$text " else text)
                spaceAutoInserted = spaceWanted && smartText
            } else {
                ed.commitText(text)
                spaceAutoInserted = false
            }
            pendingSpaceAfter = null
            lastSpaceAt = NEVER
            previousWordsCache = null
            contextWords = null
        }
        afterEdit()
        return true
    }

    /**
     * A picture is about to go into the field (a sticker, docs/STICKERS.md): the word being typed is finished as it is (never
     * corrected), as before an emoji, so the picture lands after it. Nothing is inserted here; false when no field is attached.
     */
    fun finishForContent(): Boolean {
        val ed = editor ?: return false
        cancelDeleteSlideForTap()
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            rejectedWord = null
            if (composing.isNotEmpty()) {
                finishWord(ed, "", allowCorrection = false)
                lastAutoCorrect = null
            }
            otherTextIn()
            spaceAutoInserted = false
            pendingSpaceAfter = null
            lastSpaceAt = NEVER
            previousWordsCache = null
            contextWords = null
        }
        afterEdit()
        return true
    }

    /**
     * Pastes [text] (the copied text the strip offered) at the cursor, replacing a selection, as one edit. Nothing of it is
     * shown to the provider: pasted text is not typed text and is never learned. Returns false when no field is attached.
     */
    fun pasteText(text: String): Boolean {
        val ed = editor ?: return false
        if (text.isEmpty()) return false
        cancelDeleteSlideForTap()
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            rejectedWord = null
            if (composing.isNotEmpty()) finishWord(ed, "", allowCorrection = false)
            otherTextIn()
            ed.commitText(text)
            spaceAutoInserted = false
            pendingSpaceAfter = null
            lastSpaceAt = NEVER
            previousWordsCache = null
            contextWords = null
        }
        afterEdit()
        return true
    }

    /** What an Undo chip could take back now: the word the last gesture deleted, else the last auto-correction. Null when neither. */
    fun undoOffer(): UndoOffer? {
        lastWordDeletion?.let { return UndoOffer(UndoKind.WORD_DELETION, it) }
        val ac = lastAutoCorrect
        // (a Latin word written in Devanagari on the transliterating layout is what every space does there: no chip for it)
        if (ac != null && composing.isEmpty() && !ac.conversion) return UndoOffer(UndoKind.AUTO_CORRECTION, ac)
        return null
    }

    /** Takes back [offer] by the paths that already exist (the swipe right, the backspace after a correction). False when it is stale. */
    fun performUndo(offer: UndoOffer): Boolean {
        val ed = editor ?: return false
        val current: Any? = if (offer.kind == UndoKind.WORD_DELETION) lastWordDeletion else lastAutoCorrect
        if (current == null || offer.token !== current) return false
        val done = when (offer.kind) {
            UndoKind.WORD_DELETION -> undoWordDeletion()
            UndoKind.AUTO_CORRECTION -> {
                if (composing.isNotEmpty() || ed.hasSelection()) return false
                var undone = false
                ed.batch { undone = undoAutoCorrect(ed) }
                afterEdit()
                undone
            }
        }
        if (done) listener.onTextChangedElsewhere()
        return done
    }

    fun onEnter() {
        val ed = editor ?: return
        if (converting() && composing.isNotEmpty()) {
            // the reading as typed (kana, or the Latin letters), and no new line yet
            ed.batch { commitReading(ed) }
            afterEdit()
            return
        }
        personal?.beforeAction(ed, edits)
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            lastDictation = null
            pendingSpaceAfter = null
            spaceAutoInserted = false
            lastSpaceAt = NEVER
            if (composing.isNotEmpty()) finishWord(ed, "\n", allowCorrection = false)
            otherTextIn()
            // the words kept are recorded now, before the action: a chat app that empties its field after Send reports that as
            // an edit, which would drop them
            swipeOutcomes?.fieldEnded()
            if (learns) listener.onTextEnded()
            val action = profile.enter
            if (action.kind == EnterKind.NEWLINE || action.actionId == 0) {
                ed.sendEnter()
            } else if (!ed.performEditorAction(action.actionId)) {
                ed.sendEnter()
            }
        }
        afterEdit()
    }

    /** The user tapped suggestion [index] of the strip. */
    fun onCandidate(index: Int) {
        val ed = editor ?: return
        val cand = candidates.getOrNull(index) ?: return
        if (converting() && composing.isNotEmpty()) {
            ed.batch { pickConversion(ed, cand, first = index == 0) }
            afterEdit()
            return
        }
        personal?.pick(cand)?.let { offer ->
            ed.batch { insertPersonal(ed, offer) }
            afterEdit()
            return
        }
        cancelDeleteSlideForTap() // (the word tapped is the one shown: the cancel refreshes the strip)
        if (cand.kind == CandidateKind.SHORTCUT) {
            ed.batch { insertExpansion(ed, cand.text) }
            afterEdit()
            return
        }
        if (replaceSwipeWord(ed, cand)) return
        ed.batch { pickWord(ed, cand.text, picked = true) }
        afterEdit()
    }

    /**
     * The user long-pressed suggestion [index] of the strip: forget the word, if it is one the keyboard has learned (a word
     * the user taught it, or a word of the dictionary it was told to prefer). Returns the word that was forgotten, or null when
     * there was nothing to forget. The strip is refreshed so the word is gone from it.
     */
    fun onCandidateLongPress(index: Int): String? {
        val ed = editor ?: return null
        val cand = candidates.getOrNull(index) ?: return null
        if (cand.kind == CandidateKind.SHORTCUT) return null // the user's own shortcut: changed in the settings, not here
        personal?.forget(cand)?.let { refreshSuggestions(); return it } // a learned email address, phone number or address
        if (!provider.forgetWord(cand.text, languageId)) return null
        // the strip now shows what the field's text asks for, not the swipe's alternatives: a tap must not swap the swiped word
        lastSwipe = null
        refreshSuggestions()
        return cand.text
    }

    /**
     * A flick up on a letter key: [word] (already cased) is inserted the way a picked suggestion is: it replaces the word
     * being typed, gets a space after it and adds the missing space before it when it follows a word directly. It is shown
     * to the provider for learning as a typed word (with its word pair), not as a picked suggestion (no pick boost), and
     * never in an incognito or no-suggestion field, where the gesture is off anyway.
     */
    fun onFlickWord(word: String) {
        val ed = editor ?: return
        if (word.isEmpty()) return
        personal?.typed(word)
        cancelDeleteSlideForTap()
        ed.batch { pickWord(ed, word, picked = false) }
        afterEdit()
    }

    /** A learned email address, phone number or address replaces what was typed of it (never shown to the provider, never counted). */
    private fun insertPersonal(ed: TextEditor, offer: PersonalChips.Offer) {
        otherTextIn()
        lastAutoCorrect = null
        lastSwipe = null
        lastDictation = null
        rejectedWord = null
        var rest = offer.replace
        if (composing.isNotEmpty()) {
            rest -= composing.length
            replaceComposing()
            ed.setComposingText("")
        }
        if (rest > 0) ed.deleteSurroundingText(rest, 0)
        ed.commitText(offer.text)
        clearFlagsAfterPlainCommit()
        previousWordsCache = null
        contextWords = null
    }

    /**
     * The expansion of a text shortcut replaces the word being typed and gets a space after it, as a picked word does. It is the
     * user's own text, not a word they typed: nothing is shown to the provider's learning and nothing is counted.
     */
    private fun insertExpansion(ed: TextEditor, expansion: String) {
        val text = ShortcutOffers.forField(expansion, profile.multiLine)
        otherTextIn()
        lastAutoCorrect = null
        lastSwipe = null
        lastDictation = null
        rejectedWord = null
        handFixes.forget()
        val next = ed.textAfter(1)
        val spaceWanted = next.isEmpty() || !(next[0].isWhitespace() || TextUtil.SMART_CLOSERS.indexOf(next[0]) >= 0)
        replaceComposing()
        ed.commitText(if (spaceWanted && smartText) "$text " else text)
        spaceAutoInserted = spaceWanted && smartText
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
        previousWordsCache = null
        composingGlued = false
        composingInCode = false
        composingFragment = false
        composingBeforeWord = false
    }

    /**
     * The user's shortcut [typed] stands for here, or null: none, shortcuts off, a field where words are not composed, or a
     * word that is a piece of a token, of code or of a longer word ([ShortcutOffers]).
     */
    private fun shortcutFor(typed: String): io.github.namanwtf.kaon.shortcuts.TextShortcut? {
        val sc = shortcuts ?: return null
        if (typed.isEmpty() || !profile.composing || profile.isPassword || composingGlued || composingInCode || composingFragment) return null
        val s = sc.find(KdicDictionaries.languageOf(languageId), typed) ?: return null
        // where the word sits, read here too: with suggestions and auto-correct both off the bar never looked ("#omw", "x.omw",
        // code, the end of a longer word). Only for a word that is a shortcut, so it costs nothing on other keys.
        val before = editor?.textBefore(WORD_LOOKBACK) ?: return null
        if (TextUtil.gluedToToken(before, typed.length) || TextUtil.looksLikeCode(before, typed.length) || TextUtil.continuesWord(before, typed.length)) return null
        return s
    }

    private fun pickWord(ed: TextEditor, text: String, picked: Boolean) {
        pairRevert = null
        lastAutoCorrect = null
        lastSwipe = null
        lastDictation = null
        rejectedWord = null
        val before = composing.isEmpty()
        val typedChars = composing.codePointCount(0, composing.length)
        val sameAsTyped = composing.isNotEmpty() && text.contentEquals(composing) // the strip's own "as typed" slot
        val typedWord = composing.toString().takeIf { it.isNotEmpty() && !composingFragment && !composingGlued }
        if (learns && composing.isNotEmpty()) listener.onWordFinished(composing.toString(), asTyped = sameAsTyped, known = sameAsTyped && provider.knowsWord(composing.toString(), languageId))
        var previous = learnedPrevious(ed.textBefore(WORD_LOOKBACK), composing.length)
        if (before) restorePendingSpace(ed, text)
        val next = ed.textAfter(1)
        val spaceWanted = next.isEmpty() || !(next[0].isWhitespace() || TextUtil.SMART_CLOSERS.indexOf(next[0]) >= 0)
        // next-word suggestion right after a word without a space: add the missing space first
        if (before) {
            val last = ed.textBefore(1).lastOrNull()
            if (last != null && !last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') ed.commitText(" ")
        }
        replaceComposing()
        ed.commitText(if (spaceWanted && smartText) "$text " else text)
        // a word picked right after a swiped pair word is the word after as much as a typed one (learned without the word put back)
        val pickTail = if (spaceWanted && smartText) " " else ""
        if (pairBack != null && revertPairBefore(ed, text, pickTail)) previous = null
        val pickedAt = startOf(ed, text.length + pickTail.length)
        spaceAutoInserted = spaceWanted && smartText
        pendingSpaceAfter = null
        lastSpaceAt = NEVER // an auto space does not start a double space (see onSpace)
        if (learns && isALot(text)) {
            // "a lot" for "alot" ("Light grammar fixes"): its two words are learned, never a word with a space or a fix into one
            learnALot(text, previous)
            handFixes.take()
        } else if (learns) {
            provider.onWordCommitted(text, previous, languageId)
            if (picked) provider.onSuggestionPicked(text, previous, languageId)
            // a word of the bar in place of the typed one (or of the one being fixed) is a fix by hand
            val byHand = handFixes.take()
            val fixed = byHand ?: typedWord.takeIf { picked && !sameAsTyped }
            if (fixed != null && ownCorrections) {
                provider.onWordFixed(fixed, text, previous, picked && fixed == typedWord, languageId, committed = byHand != null && handFixes.takenCommitted)
            }
        }
        handFixes.finished(text)
        // choosing the word exactly as it was typed is still a typed word, not a suggestion
        if (sameAsTyped) counter?.wordTapped(text, corrected = false) else counter?.wordChosen(text, typedChars, byFlick = !picked)
        swipeOutcomes?.wordFinished(text, swipeRecordable, pickedAt)
    }

    /**
     * The editor reported a selection ([selStart]/[selEnd]) and composing region ([candStart]/[candEnd], -1 when there is
     * none). Three cases:
     *  - it is the state our own last edit produced, or an older state of ours whose report arrives late: ignored;
     *  - the cursor is where we left it and the report carries no composing region at all (web views): also our echo;
     *  - otherwise, including when the field never told us where the cursor was or an edit was unpredictable (an editor
     *    action such as Send, after which the app often clears the field), the user or the app moved the cursor or changed
     *    the text: the composing word is dropped unless the report still fits it, everything that depends on the text
     *    before the cursor (auto space, smart punctuation, undo of a correction or a swipe, the double space window) is
     *    forgotten, and capitalisation and suggestions are recomputed for the new position. The report becomes the
     *    editor's known state.
     */
    fun onSelectionUpdate(selStart: Int, selEnd: Int, candStart: Int, candEnd: Int) {
        val ed = editor ?: return
        val now = clock()
        val known = ed.expectedSelection(probe)
        if (candStart >= 0) sawComposingReport = true
        if (known) {
            if (matchesOwnState(selStart, selEnd, candStart, candEnd, now)) {
                if (candStart >= 0) regionPending = false
                return
            }
            // some editors (web views) never report a composing region: the cursor where we left it is still our echo, unless
            // this one does report them and has just been asked to reopen a word: it then ignored the region, and typing on
            // would insert the word again instead of replacing it, so the word is dropped from composing (it stays in the text)
            if (composing.isNotEmpty() && candStart < 0 && candEnd < 0 && selStart == probe[0] && selEnd == probe[1]) {
                val ignored = regionPending && sawComposingReport
                regionPending = false
                if (!ignored) return
            }
        }
        // a slide from delete that is selecting words stops here: the text or the caret is no longer what it selected
        if (slide == Slide.ACTIVE) slide = Slide.ABANDONED
        val fits = composing.isNotEmpty() && candStart >= 0 && candEnd >= 0 && selStart == candEnd && selEnd == candEnd &&
            candEnd - candStart == composing.length
        ed.syncSelection(selStart, selEnd, candStart, candEnd)
        personal?.outsideChange(ed) // text from elsewhere (paste menu, autofill) means no personal detail is learned here
        stateCount = 0
        pushState(selStart, selEnd, candStart, candEnd, base = true)
        if (fits) return // our expectation was off but the field agrees with the word being typed
        cursorMoved(ed)
    }

    /**
     * The text before the cursor is no longer what our edits left: drop the composing word, forget everything that
     * depends on the old position, and recompute capitalisation and suggestions for the new one.
     */
    private fun cursorMoved(ed: TextEditor) {
        listener.onTextChangedElsewhere()
        winValid = false
        forgetPosition(ed)
        burstDirty = false
        refreshSuggestions()
        updateAutoShift()
    }

    /** Drops the composing word and everything that depended on where the cursor was (but computes nothing for the new place). */
    private fun forgetPosition(ed: TextEditor) {
        if (composing.isNotEmpty()) {
            replaceComposing()
            ed.finishComposingText()
        }
        lastAutoCorrect = null
        // the swiped word may be edited where the cursor went: what was meant is not known (nothing recorded)
        swipeOutcomes?.edited()
        forgetPairs()
        lastSwipe = null
        lastDictation = null
        lastWordDeletion = null
        rejectedWord = null
        handFixes.forget()
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
        previousWordsCache = null
        contextWords = null
    }

    /**
     * The cursor is moved by us (the trackpad gesture): [columns] characters (negative = left; a character is a whole
     * cluster, so an emoji is one step) and [rows] lines (negative = up). The composing word ends, and the state that
     * depended on the old position is forgotten, as for any other move.
     *
     * Columns are worked out on the text around the caret ([CursorMove]) and applied with one `setSelection`; when the
     * field's caret position is not known (or text is selected) they are sent as arrow key presses instead. Rows are always
     * up/down key presses: only the field knows where soft-wrapped lines break. They are ignored in single-line fields (the key
     * press would move the focus to another view) and at the start or end of the text. In a right-to-left language the
     * columns follow the finger on the screen, not the order of the text.
     */
    fun moveCursor(columns: Int, rows: Int = 0, rtl: Boolean = this.rtl) {
        val ed = editor ?: return
        moveRtl = rtl
        // only a multi-line field has other lines: up and down key presses in a single-line field move the focus away
        val lines = if (rows != 0 && profile.multiLine) rowsWithinText(ed, rows) else 0
        if (columns == 0 && lines == 0) return
        lastWordDeletion = null
        ed.batch(text = false) {
            if (composing.isNotEmpty()) {
                replaceComposing()
                ed.finishComposingText()
            }
            if (lines != 0) {
                winValid = false
                ed.moveCursorLines(lines)
            }
            if (columns != 0) moveColumns(ed, columns)
        }
        if (cursorBurst) {
            // one more step of the drag: forget what depended on the old position, but leave strip and capitalisation to the end
            forgetPosition(ed)
            burstDirty = true
        } else {
            cursorMoved(ed)
        }
    }

    /** A trackpad drag starts: until [endCursorBurst] a step does not recompute the strip and the capitalisation. */
    fun beginCursorBurst() {
        cursorBurst = true
        burstDirty = false
        winValid = false
    }

    /** The trackpad drag is over: the strip and the capitalisation now follow the caret's final place. */
    fun endCursorBurst() {
        val owed = burstDirty
        cursorBurst = false
        burstDirty = false
        winValid = false
        if (owed && editor != null) {
            refreshSuggestions()
            updateAutoShift()
        }
    }

    /** [rows] without the ones that go past the start (up) or the end (down) of the text, where the key press would leave the field. */
    private fun rowsWithinText(ed: TextEditor, rows: Int): Int {
        val has = if (rows < 0) ed.textBefore(1).isNotEmpty() else ed.textAfter(1).isNotEmpty()
        return if (has) rows else 0
    }

    private fun moveColumns(ed: TextEditor, visualSteps: Int) {
        // the text runs the other way in right-to-left languages: the caret goes towards the finger on the screen
        val steps = if (moveRtl) -visualSteps else visualSteps
        val now = clock()
        val followed = cursorBurst && winValid && now - winAt <= WINDOW_MS &&
            !(winCaret < WINDOW_MARGIN && winMoreBefore) && !(win.length - winCaret < WINDOW_MARGIN && winMoreAfter)
        if (!followed) {
            winValid = false
            if (ed.hasSelection()) {
                // the arrow keys are resolved visually by the field, so the finger's direction is the right one
                ed.moveCursor(visualSteps, false)
                return
            }
            val before = ed.textBefore(MOVE_LOOKBACK)
            val after = ed.textAfter(MOVE_LOOKBACK)
            win = StringBuilder(before.length + after.length).append(before).append(after).toString()
            winCaret = before.length
            winMoreBefore = before.length >= MOVE_LOOKBACK
            winMoreAfter = after.length >= MOVE_LOOKBACK
        }
        val delta = CursorMove.moveChars(win, winCaret, steps) - winCaret
        if (delta == 0) {
            winValid = cursorBurst // at the start or the end of the text: the window is still right
            winAt = now
            return
        }
        if (ed.moveCursorBy(delta)) {
            winCaret += delta
            winValid = cursorBurst
            winAt = now
            return
        }
        winValid = false
        ed.moveCursor(visualSteps, false)
    }

    // ---- editing commands: undo and redo, the editing keys, selecting with the trackpad ----

    /** The field's undo history, when the keyboard keeps one for it (it is the editor given to [startInput]). */
    private var history: EditHistory? = null

    fun canUndo(): Boolean = history?.canUndo() == true
    fun canRedo(): Boolean = history?.canRedo() == true

    /**
     * Takes back the last typing step, word, correction, pick, paste or deletion. False when there is nothing it can take back.
     * An auto-correction taken back this way counts as one taken back with backspace or the Undo chip ([undoAutoCorrect]): the
     * word as typed is the composing word again, and it is not corrected again or learned until it is finished as it is.
     */
    fun undo(): Boolean {
        val h = history?.takeIf { it.canUndo() } ?: return false
        val ac = lastAutoCorrect?.takeIf { composing.isEmpty() }
        val done = edit { h.undo() }
        if (done && ac != null) correctionUndone(ac)
        return done
    }

    /** Undo took back the auto-correction [ac]: if the word as typed now ends the text before the caret, as backspace leaves it. */
    private fun correctionUndone(ac: AutoCorrection) {
        val ed = editor ?: return
        if (ed.hasSelection()) return
        val before = ed.textBefore(ac.typed.length + 2)
        if (!before.endsWith(ac.typed)) return
        val start = before.length - ac.typed.length
        // the word as typed, not the end of a longer one
        if (start > 0 && TextUtil.isWordCodePoint(Character.codePointBefore(before, start), false)) return
        val after = ed.textAfter(1)
        if (after.isNotEmpty() && TextUtil.isWordCodePoint(Character.codePointAt(after, 0), false)) return
        if (profile.composing) {
            ed.batch {
                val reopened = ed.setComposingRegionBefore(ac.typed)
                if (!reopened) ed.deleteSurroundingText(ac.typed.length, 0)
                regionPending = reopened
                replaceComposing(ac.typed)
                if (!reopened) ed.setComposingText(composing)
            }
        }
        rejectedWord = ac.typed
        rejectedCorrection = ac.corrected
        handFixes.undone(ac.typed)
        if (ac.conversion) counter?.conversionUndone() else counter?.autocorrectUndone()
        afterEdit()
    }

    // ---- the translation bar (docs/TRANSLATE.md) ----

    /**
     * What the translation bar translates: the selection, or the field's whole text around the caret ([before], [after] chars).
     * [selectionStart] is where the selection began when it was read, when the keyboard knew that (else -1).
     */
    class FieldText(val text: String, val selection: Boolean, val before: Int, val after: Int, val selectionStart: Int = -1)

    /**
     * A reading is being typed on the Japanese or Chinese keys (kana or pinyin not written as text yet): the translation bar's
     * "As I type" waits until it is.
     */
    val readingPending: Boolean get() = converting() && composing.isNotEmpty()

    /**
     * Before the translation bar translates on a tap: a reading of the Japanese or Chinese keys still being typed is written as
     * Space would write it (its best conversion, again for what is left, until all of it is text), so that the text is
     * translated, not kana or pinyin, and what Replace puts back is what was translated. Any other layout: nothing changes.
     */
    fun commitReadingForTranslation() {
        val ed = editor ?: return
        if (!readingPending) return
        ed.batch {
            if (Cjk.conversionLanguage(languageId) == "ja") setComposing(ed, Romaji.finish(composing))
            var steps = 0
            while (composing.isNotEmpty() && steps++ < MAX_CONVERSION_STEPS) {
                val left = composing.length
                val best = conversionsOf(composing.toString()).firstOrNull()
                if (best != null) pickConversion(ed, best, first = true) else commitReading(ed)
                if (composing.length >= left) break
            }
            if (composing.isNotEmpty()) commitReading(ed)
        }
        afterEdit()
    }

    /**
     * The field's text for the translation bar, read through the field's connection and nothing else, changing nothing (the
     * word being typed stays as it is): the selection when there is one, else the text before and after the caret, at most
     * [max] + 1 characters each way (so a longer text is seen to be longer). Null when no field is attached.
     */
    fun fieldText(max: Int): FieldText? {
        val ed = editor ?: return null
        val sel = ed.selectedText()?.toString()
        if (sel != null) {
            val at = IntArray(4)
            val start = if (ed.expectedSelection(at) && at[2] < 0 && at[1] - at[0] == sel.length) at[0] else -1
            return FieldText(sel, selection = true, before = 0, after = 0, selectionStart = start)
        }
        val before = ed.textBefore(max + 1).toString()
        val after = ed.textAfter(max + 1).toString()
        return FieldText(before + after, selection = false, before = before.length, after = after.length)
    }

    /**
     * Puts [translation] in place of what was translated ([source]) as one edit, which Undo takes back, when the field still
     * holds [source] where it was read; false otherwise (the text changed meanwhile) or with no field. Nothing of it is shown
     * to the prediction engine: no word of a translation is learned, and the first word typed after it is not learned with
     * the translation's last word as the word before it ([learnedPrevious]).
     */
    fun replaceWithTranslation(source: FieldText, translation: String): Boolean {
        var replaced = false
        edit { ed ->
            replaced = if (source.selection) {
                if (ed.selectedText()?.toString() == source.text) {
                    // the selection was made in the app, and the history writes down nothing of what is typed over such a
                    // selection: selecting the same text again through it makes it the keyboard's own, so Undo puts it back.
                    // Only where it was read (the same start and length), and where the field confirms it begins (as many
                    // characters before it as the keyboard counts); otherwise the selection is typed over as it is
                    val at = IntArray(4)
                    val same = source.selectionStart >= 0 && ed.expectedSelection(at) && at[2] < 0 &&
                        at[0] == source.selectionStart && at[1] - at[0] == source.text.length &&
                        at[0] <= SELECTION_START_LOOK && ed.textBefore(at[0] + 1).length == at[0]
                    if (same) ed.setSelection(at[0], at[1])
                    if (!same || ed.selectedText()?.toString() == source.text) {
                        ed.commitText(translation)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            } else {
                val b = ed.textBefore(source.before + 1).toString()
                val a = ed.textAfter(source.after + 1).toString()
                if (b.length == source.before && a.length == source.after && b + a == source.text) {
                    ed.deleteSurroundingText(b.length, a.length)
                    ed.commitText(translation)
                    true
                } else {
                    false
                }
            }
            replaced
        }
        if (replaced) {
            translationEnd = translation.trimEnd().takeLast(TRANSLATION_TAIL).ifEmpty { null }
            // the translation is not the user's typing: no personal detail (an address) is learned from this field visit
            personal?.pasted()
        }
        return replaced
    }

    /**
     * The end of the last translation the bar wrote into this field (null when none): a word typed right after it is learned
     * without it as the word before. Kept until the field changes; null for everyone who never used the bar, so the typing path
     * is the one of 0.1.30 then.
     */
    private var translationEnd: String? = null

    /** The word before the word being learned, from [before] without its last [skip] characters (see [translationEnd]). */
    private fun learnedPrevious(before: CharSequence, skip: Int): String? {
        val word = TextUtil.previousWords(before, skip, 1).lastOrNull() ?: return null
        val end = translationEnd ?: return word
        val upTo = (before.length - skip).coerceIn(0, before.length)
        return if (before.subSequence(0, upTo).toString().trimEnd().endsWith(end)) null else word
    }

    /**
     * Whether the text at the caret runs right to left (the nearest letter with a direction, before the caret, else after it;
     * the language's direction when there is none): the editing keys' arrows then move the caret the way they point.
     */
    fun rtlAtCaret(): Boolean {
        val ed = editor ?: return rtl
        strongRtl(ed.textBefore(DIRECTION_LOOK), fromEnd = true)?.let { return it }
        strongRtl(ed.textAfter(DIRECTION_LOOK), fromEnd = false)?.let { return it }
        return rtl
    }

    private fun strongRtl(t: CharSequence, fromEnd: Boolean): Boolean? {
        var i = if (fromEnd) t.length else 0
        while (if (fromEnd) i > 0 else i < t.length) {
            val cp = if (fromEnd) Character.codePointBefore(t, i) else Character.codePointAt(t, i)
            i += if (fromEnd) -Character.charCount(cp) else Character.charCount(cp)
            when (Character.getDirectionality(cp)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            }
        }
        return null
    }

    /** Puts back what [undo] took back. */
    fun redo(): Boolean = history?.takeIf { it.canRedo() }?.let { h -> edit { h.redo() } } ?: false

    /**
     * Runs an editing command ([action], given the field) as one edit: the word being typed is left as it stands (it is not
     * corrected), and afterwards everything that depended on the old caret is forgotten, as for any other move of the caret.
     * During a trackpad drag the strip and the capitals wait for its end, as for [moveCursor]. False when no field is attached.
     * [text] false: the command only moves the caret or selects (or copies), and leaves the text as it is ([textEdits]).
     */
    fun edit(text: Boolean = true, action: (TextEditor) -> Boolean): Boolean {
        val ed = editor ?: return false
        cancelDeleteSlideForTap()
        lastWordDeletion = null
        var done = false
        ed.batch(text) {
            if (composing.isNotEmpty()) {
                replaceComposing()
                ed.finishComposingText()
            }
            done = action(ed)
        }
        winValid = false
        if (cursorBurst) {
            forgetPosition(ed)
            burstDirty = true
        } else {
            cursorMoved(ed)
        }
        return done
    }

    private fun matchesOwnState(selStart: Int, selEnd: Int, candStart: Int, candEnd: Int, now: Long): Boolean {
        for (k in 0 until stateCount) {
            val i = k * 4
            if (states[i] != selStart || states[i + 1] != selEnd || states[i + 2] != candStart || states[i + 3] != candEnd) continue
            if (k == 0) return true
            // an older state: only a late report if it was superseded a moment ago
            val t = supersededAt[k]
            if (t != NEVER && now - t <= STALE_REPORT_MS) return true
        }
        return false
    }

    /** Remembers the state the editor expects after our own edits. */
    private fun recordOwnState() {
        val ed = editor ?: return
        if (!ed.expectedSelection(probe)) {
            stateCount = 0
            return
        }
        pushState(probe[0], probe[1], probe[2], probe[3], base = false)
    }

    /**
     * Pushes a state as the newest. A [base] state (the start of a field, or what the field itself reported) is never
     * taken for a late echo of ours once it has been superseded.
     */
    private fun pushState(a: Int, b: Int, c: Int, d: Int, base: Boolean) {
        if (stateCount > 0 && states[0] == a && states[1] == b && states[2] == c && states[3] == d) return
        if (stateCount > 0) supersededAt[0] = if (stateBase[0]) NEVER else clock()
        val keep = minOf(stateCount, STATE_HISTORY - 1)
        System.arraycopy(states, 0, states, 4, keep * 4)
        System.arraycopy(supersededAt, 0, supersededAt, 1, keep)
        System.arraycopy(stateBase, 0, stateBase, 1, keep)
        states[0] = a; states[1] = b; states[2] = c; states[3] = d
        stateBase[0] = base
        supersededAt[0] = NEVER
        stateCount = keep + 1
    }

    // ---- helpers ----

    /** What ends a word and lets its auto-correction run: a space, punctuation, and the characters that close a quote or a bracket. */
    private fun isCorrectionTrigger(sep: String): Boolean =
        sep == " " || (sep.length == 1 && ".,!?;:)]}\"\u201D\u2026".indexOf(sep[0]) >= 0)

    /** Commits the composing word, auto-correcting it if allowed and a correction exists. */
    private fun finishWord(ed: TextEditor, separator: String, allowCorrection: Boolean, completion: String? = null) {
        pairRevert = null // another word finished: the backspace no longer restores a contraction put back before
        val typed = composing.toString()
        // (only where a correction may be made: a space a swipe or the keyboard put, not one before dictation starts)
        if (allowCorrection && separator == " " && completion == null && typed != rejectedWord && shortcuts?.expandOnSpace == true) {
            val s = shortcutFor(typed)
            if (s != null) {
                expandOnSpace(ed, typed, ShortcutOffers.forField(ShortcutOffers.textFor(typed, s), profile.multiLine), separator)
                return
            }
        }
        // Telex changed a word of another language in use ("this" thí): it ends as typed, and backspace right after brings the
        // Telex word back, as after a correction. Only where a correction may be made: with auto-correct off, or on Enter, a
        // paste or dictation, the word shown is the word that goes in
        val telexKeys = if (completion == null && allowCorrection && spaceChangesWords && profile.autoCorrect && config.vietnameseTelex &&
            VietnameseTelex.isLayout(languageId) && typed != rejectedWord
        ) {
            telex.keysOf(typed)?.takeIf {
                it != typed && provider.telexKeepsKeys(it, typed, languageId,
                    TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), typed.length, 1, acrossSentences = true).lastOrNull())
            }
        } else {
            null
        }
        var out = completion ?: telexKeys ?: typed
        val rejected = rejectedWord
        val rejectedAs = rejectedCorrection
        // a word with a joiner (ক্‌ষ, only on the layouts added after 0.1.30) is spelled so on purpose: the dictionaries have
        // no joiners, so a correction would only take it out
        if (telexKeys == null && allowCorrection && spaceChangesWords && profile.autoCorrect && typed != rejectedWord && !TextUtil.hasJoiner(typed)) {
            // (an expansion goes in on a space only, above; a shortcut is never corrected into another word)
            val fix = candidates.firstOrNull { it.autoCorrect && it.kind != CandidateKind.SHORTCUT }
            // a lone "i" before a period is more likely the start of "i.e." than the pronoun at the end of a sentence, and before a
            // bracket it is a list marker ("i)")
            val loneI = (separator == "." || separator == ")") && typed.codePointCount(0, typed.length) == 1 && fix?.text.equals(typed, ignoreCase = true)
            if (fix != null && fix.text != typed && !loneI) out = fix.text
        }
        var previous = learnedPrevious(ed.textBefore(WORD_LOOKBACK), typed.length)
        replaceComposing()
        if (learns) listener.onWordFinished(typed, asTyped = out == typed, known = out == typed && provider.knowsWord(typed, languageId))
        ed.commitText(out)
        // "Let the next word fix a swiped pair": the word typed right after a swiped pair word may put the word as swiped back
        if (pairBack != null && revertPairBefore(ed, out, "")) previous = null // learned without the word put back
        val outAt = startOf(ed, out.length)
        val conversion = out != typed && Transliteration.isLatinWord(typed) && Transliteration.language(languageId).let { it != null && Transliteration.isNative(out, it) }
        lastAutoCorrect = if (out != typed) AutoCorrection(typed, out, separator, conversion = conversion) else null
        rejectedWord = null
        // a fragment of a word that is already in the text ("ing" after "work") is not a word of its own: nothing to learn
        if (learns && !composingFragment) {
            // the user undid a correction and then kept the word as typed: only now is it a word they chose
            if (rejected != null && out == rejected && rejectedAs != null) provider.onAutoCorrectRejected(rejected, rejectedAs, languageId)
            if (isALot(out)) learnALot(out, previous)
            else if (isSplit(typed, out)) learnSplit(out, previous)
            else provider.onWordCommitted(out, previous, languageId)
            // the word replaces one the user is fixing by hand (backspaced into, undone or deleted)
            val fixed = handFixes.take()
            if (fixed != null && fixed != out && ownCorrections && !composingGlued && !isALot(out) && !isSplit(typed, out)) {
                provider.onWordFixed(fixed, out, previous, viaBar = false, languageId, committed = handFixes.takenCommitted)
            }
            // a word an emoji finished ("birthd" to "birthday") counts as a picked suggestion, not as a correction
            if (completion != null && out == completion && out != typed) counter?.wordChosen(out, typed.codePointCount(0, typed.length), byFlick = false)
            else counter?.wordTapped(out, corrected = out != typed && !conversion)
        }
        swipeOutcomes?.wordFinished(out, swipeRecordable && !composingFragment, outAt)
        if (composingFragment || composingGlued) handFixes.forget() else handFixes.finished(out)
        composingGlued = false
        composingBeforeWord = false
        composingInCode = false
        composingFragment = false
    }

    /** A space put the expansion of [typed] in its place: backspace right after brings [typed] back. Nothing is learned or counted. */
    private fun expandOnSpace(ed: TextEditor, typed: String, text: String, separator: String) {
        otherTextIn()
        replaceComposing()
        ed.commitText(text)
        lastAutoCorrect = AutoCorrection(typed, text, separator, shortcut = true)
        rejectedWord = null
        handFixes.forget()
        composingGlued = false
        composingBeforeWord = false
        composingInCode = false
        composingFragment = false
    }

    // ---- Japanese and Chinese: a reading typed, then converted (docs/CJK.md) ----

    /** On the Japanese or Chinese layout where words are typed (not in a password, number or no-suggestion field). */
    private fun converting(): Boolean = profile.composing && Cjk.converts(languageId)

    private fun setComposing(ed: TextEditor, text: String) {
        composing.setLength(0)
        composing.append(text)
        if (text.isEmpty()) ed.commitText("") else ed.setComposingText(composing)
    }

    /**
     * A key on a converting layout: a letter goes into the reading (romaji turning into kana as it goes, for Japanese), and
     * anything else (a mark, a digit, an emoji) first commits the reading as typed, then is typed as it is.
     */
    private fun convertingText(ed: TextEditor, text: String) {
        lastAutoCorrect = null
        lastSwipe = null
        lastDictation = null
        pendingSpaceAfter = null
        spaceAutoInserted = false
        lastSpaceAt = NEVER
        val c = text.singleOrNull()
        val japanese = Cjk.conversionLanguage(languageId) == "ja"
        val letter = c != null && (c in 'a'..'z' || c in 'A'..'Z')
        // Chinese: an apostrophe splits two syllables of the reading (xi'an), once, after a letter
        val split = !japanese && config.zhShortcuts && (c == '\'' || c == '’') && composing.isNotEmpty() && composing.last() != '\''
        if (split) {
            setComposing(ed, "$composing'")
            return
        }
        if (letter || japanese && c != null && Romaji.isKana(text)) {
            if (composing.isEmpty() && ed.hasSelection()) ed.commitText("") // typing over a selection replaces it
            setComposing(ed, if (japanese && letter) Romaji.type(composing, text) else composing.toString() + text.lowercase())
            return
        }
        if (composing.isNotEmpty()) commitReading(ed)
        ed.commitText(text)
    }

    /** The 12-key marks key ([Romaji.marked]): the last kana of the reading, or else the one before the cursor, changed by [mark]. */
    private fun markKana(ed: TextEditor, mark: String) {
        if (composing.isNotEmpty()) {
            val c = Romaji.marked(composing.last(), mark) ?: return
            setComposing(ed, composing.substring(0, composing.length - 1) + c)
            return
        }
        if (ed.hasSelection()) return
        val before = ed.textBefore(1)
        val c = before.singleOrNull()?.let { Romaji.marked(it, mark) } ?: return
        ed.deleteSurroundingText(1, 0)
        ed.commitText(c.toString())
    }

    /** The reading as typed (a trailing n as ん in Japanese). */
    private fun commitReading(ed: TextEditor) {
        val t = if (Cjk.conversionLanguage(languageId) == "ja") Romaji.finish(composing) else composing.toString()
        composing.setLength(0)
        ed.commitText(t)
    }

    /**
     * Commits [cand] for the part of the reading it covers; the rest of the reading stays, to be converted on. The provider
     * hears of it where the keyboard may learn ([first]: the strip's first, what a space takes).
     */
    private fun pickConversion(ed: TextEditor, cand: Candidate, first: Boolean) {
        val covers = if (cand.covers in 1..composing.length) cand.covers else composing.length
        val rest = composing.substring(covers)
        if (learns && config.cjkLearn) provider.onConversionTaken(composing.substring(0, covers), cand.text, first, languageId)
        composing.setLength(0)
        ed.commitText(cand.text)
        if (rest.isNotEmpty()) setComposing(ed, rest)
    }

    private fun conversionsOf(reading: String): List<Candidate> =
        provider.suggest(
            SuggestionRequest(
                reading, emptyList(), languageId, locale, MAX_CONVERSIONS, incognito, false,
                conversionsLearned = config.cjkLearn, conversionShortcuts = config.zhShortcuts,
            ),
        )

    private fun afterEdit() {
        winValid = false
        burstDirty = false
        lastWordDeletion = null
        refreshSuggestions()
        updateAutoShift()
    }

    /**
     * Asks the provider for what the text at the cursor calls for and tells the strip, the flick-up words and the emoji
     * suggestions. With [keepStrip] the strip keeps its words (a swipe's alternatives, which a tap swaps in).
     */
    private fun refreshSuggestions(keepStrip: Boolean = false) {
        if (converting()) {
            // the conversions of the reading, on the strip whatever "Suggestions" says: they are how the words are chosen
            if (!keepStrip) {
                candidates = if (composing.isEmpty()) emptyList() else conversionsOf(composing.toString())
                publish(candidates)
            }
            return
        }
        val ed = editor
        if (contextWords != null) contextWords = null // whatever this refresh reads (or not), the old words are stale
        // learned email addresses, phone numbers and addresses where the field asks for one: they take the strip
        val mine = if (ed != null && !keepStrip) personal?.offers(ed) else null
        if (mine != null && config.suggestions) {
            noteBar("personal details: ${mine.size}")
            candidates = mine
            publish(mine)
            publishFlickWords(null, emptyList())
            publishEmojiContext("", emptyList(), null)
            return
        }
        if (ed == null || !profile.composing || (!config.suggestions && !spaceChangesWords)) {
            noteBar("no words asked (field ${ed != null}, composing ${profile.composing}, suggestions ${config.suggestions})")
            if (!keepStrip) {
                candidates = emptyList()
                publish(emptyList())
            }
            publishFlickWords(null, emptyList())
            publishEmojiContext("", emptyList(), null)
            return
        }
        val typed = composing.toString()
        // the words before the one being typed do not change while it grows: ask the field once per word
        var previous = previousWordsCache?.takeIf { typed.isNotEmpty() }
        var adjacent = adjacentWordCache
        var glued = adjacentGluedCache
        var before: CharSequence? = null
        if (previous == null) {
            // (one character more with the mix: if the field has more than [WORD_LOOKBACK] characters before the cursor, the
            // text begins inside a word or at its start, and only then is its first word left out; everything else reads
            // the same [WORD_LOOKBACK] characters as before)
            val wide = ed.textBefore(if (config.mixLanguages) WORD_LOOKBACK + 1 else WORD_LOOKBACK)
            before = if (wide.length > WORD_LOOKBACK) wide.subSequence(wide.length - WORD_LOOKBACK, wide.length) else wide
            // several languages at once: a few more words tell which language the sentence is in
            previous = if (config.mixLanguages) {
                // the text asked for may begin inside a word: that fragment is no word of the sentence
                TextUtil.previousWords(wide, typed.length, MIX_CONTEXT_WORDS, cutAtStart = wide.length > WORD_LOOKBACK)
            } else {
                TextUtil.previousWords(before, typed.length, 2)
            }
            // the same word before as a swipe reads: none after a comma, a full stop or any other mark ("Come on, itz")
            adjacent = if (byWordBefore()) adjacentWord(before.subSequence(0, (before.length - typed.length).coerceAtLeast(0))) else null
            glued = config.pairsBySentence && pairsDeFrHere() && adjacentGlued(before.subSequence(0, (before.length - typed.length).coerceAtLeast(0)))
            composingGlued = typed.isNotEmpty() && TextUtil.gluedToToken(before, typed.length)
            composingInCode = config.carefulCorrection && typed.isNotEmpty() && TextUtil.looksLikeCode(before, typed.length)
            composingFragment = typed.isNotEmpty() && TextUtil.continuesWord(before, typed.length)
            composingBeforeWord = typed.isNotEmpty() && config.emojiContext && TextUtil.startsWithWordChar(ed.textAfter(1))
        }
        previousWordsCache = if (typed.isNotEmpty()) previous else null
        adjacentWordCache = if (typed.isNotEmpty()) adjacent else null
        adjacentGluedCache = typed.isNotEmpty() && glued
        if (typed.isEmpty() && keepSwipeContext) {
            contextWords = previous
            contextAt = if (ed.expectedSelection(probe) && probe[0] == probe[1]) probe[0] else -1
        }
        val request = SuggestionRequest(
            composing = typed,
            previousWords = previous,
            languageId = languageId,
            locale = locale,
            maxResults = SLOTS,
            incognito = incognito,
            careful = config.carefulCorrection,
            allowAutoCorrect = spaceChangesWords && profile.autoCorrect && typed != rejectedWord &&
                !(typed.isNotEmpty() && (composingGlued || composingInCode || composingFragment)),
            // sentence-start words (the strip's and the flick-up keys') are capitalised only where the keyboard would
            // capitalise the sentence itself
            capitaliseSentenceStart = config.autoCapitalise && smartText && profile.inputType and SENTENCE_CAPS != 0,
            taps = if (config.spatialCorrection && typed.isNotEmpty()) wordTaps?.evidence else null,
            spatial = config.spatialCorrection && wordTaps != null,
            strongCorrection = strongCorrection(),
            hurriedCorrection = hurriedCorrection(),
            shorthand = config.chatShorthand,
            learnCorrections = ownCorrections,
            mixLanguages = config.mixLanguages,
            fixApostrophes = config.fixApostrophes,
            twinsBySentence = config.twinsBySentence,
            adjacentWord = if (byWordBefore()) adjacent else null,
            pairsBySentence = config.pairsBySentence,
            lightGrammar = config.lightGrammar,
            pairsDeFr = config.pairsBySentence && pairsDeFrHere(),
            adjacentGlued = glued,
        )
        var result = provider.suggest(request).take(SLOTS)
        noteBar("asked with ${typed.length} letters typed, ${previous.size} words before: ${result.size} words")
        if (!request.allowAutoCorrect && result.any { it.autoCorrect }) result = result.map { it.copy(autoCorrect = false) }
        // the user's own shortcut comes first: its expansion takes the middle slot, and the word is never corrected into another
        // (after a backspace took an expansion back, it is still offered, but a space leaves the word as typed)
        val shortcut = shortcutFor(typed)
        val bar = if (shortcut != null) shortcuts!!.onBar(typed, shortcut, result, SLOTS, profile.multiLine).let { b ->
            if (typed == rejectedWord) b.map { if (it.autoCorrect) it.copy(autoCorrect = false) else it } else b
        } else result
        if (!keepStrip) {
            candidates = bar
            publish(if (config.suggestions) bar else emptyList())
        }
        publishFlickWords(request, result)
        publishEmojiContext(typed, previous, before)
    }

    /**
     * Tells the listener which word emoji could be suggested for. Nothing is sent where nothing may be learned (incognito,
     * password and no-suggestion fields) or the field is not plain text (URL, email, numbers), and nothing again while it is unchanged.
     */
    private fun publishEmojiContext(typed: String, previous: List<String>, before: CharSequence?) {
        var word = ""
        var completed = false
        var starts = false
        var sentence = emojiSentence
        if (config.emojiContext && config.suggestions && learns && smartText && !profile.isPassword) {
            if (typed.isNotEmpty()) {
                if (!composingGlued && !composingFragment && !composingBeforeWord) {
                    word = typed
                    starts = previous.isEmpty()
                    // read once per word, when the field was asked for the words before it
                    if (before != null) sentence = if (starts) emptyList() else TextUtil.previousWords(before, typed.length, EMOJI_SENTENCE_WORDS)
                }
            } else if (before != null && previous.isNotEmpty() && endsWithWordAndSpace(before)) {
                word = previous[previous.size - 1]
                completed = true
                starts = previous.size < 2
                sentence = if (starts) emptyList() else TextUtil.previousWords(before, 0, EMOJI_SENTENCE_WORDS + 1).dropLast(1)
            }
        }
        if (word.isEmpty()) sentence = emptyList()
        if (word == emojiWord && completed == emojiCompleted && starts == emojiStarts && sentence == emojiSentence) return
        emojiWord = word
        emojiCompleted = completed
        emojiStarts = starts
        emojiSentence = sentence
        listener.onEmojiContext(word, completed, starts, sentence)
    }

    /** The text ends with a word and one space after it (not an emoji, a number sign or the like in between). */
    private fun endsWithWordAndSpace(before: CharSequence): Boolean {
        val n = before.length
        if (n < 2 || before[n - 1] != ' ') return false
        return Character.isLetterOrDigit(Character.codePointBefore(before, n - 1))
    }

    /**
     * Lets the flick-up predictor get ready for [layoutId] off the main thread (called when input starts and when the
     * layout changes). Nothing is asked of it, and nothing is prepared where it would not be used anyway.
     */
    fun prepareFlickWords(layoutId: String) {
        if (config.flickWords && config.suggestions && learns && !Cjk.isLayout(layoutId)) flickPredictor?.prepare(layoutId)
    }

    /** The keyboard is hidden: the flick-up predictor frees what it holds. */
    fun releaseFlickWords() {
        flickPredictor?.release()
    }

    /** The words of the flick-up gesture: none unless the field shows suggestions and is not incognito. */
    private fun publishFlickWords(request: SuggestionRequest?, result: List<Candidate>) {
        val predictor = flickPredictor
        // none on the Korean, Japanese and Chinese layouts: a flick there would type a word's keys, not its syllables
        val words = if (request != null && predictor != null && config.flickWords && config.suggestions && learns && !Cjk.isLayout(languageId)) {
            predictor.predict(request, result) // capitaliseSentenceStart already says where the sentence is capitalised
        } else emptyList()
        if (words == lastFlickWords) return
        lastFlickWords = words
        listener.onFlickWords(words)
    }

    private fun publish(list: List<Candidate>) = listener.onSuggestions(list)

    /** The last [noteBar] line, so that a line is noted only when it changes (debug build only, see [InputViewEvents]). */
    private var lastBarNote = ""

    private fun noteBar(line: String) {
        if (!io.github.namanwtf.kaon.BuildConfig.DEBUG || line == lastBarNote) return
        lastBarNote = line
        InputViewEvents.state { "bar: $line" }
    }

    private fun updateAutoShift() {
        val ed = editor
        if (ed == null || !config.autoCapitalise || !smartText) {
            listener.onAutoShift(AutoShift.NONE)
            return
        }
        if (composing.isNotEmpty()) return // never change case in the middle of a word
        val mode = ed.capsMode()
        var advice = when {
            mode and TextUtils.CAP_MODE_CHARACTERS != 0 -> AutoShift.LOCK
            mode and (TextUtils.CAP_MODE_WORDS or TextUtils.CAP_MODE_SENTENCES) != 0 -> AutoShift.ONCE
            else -> AutoShift.NONE
        }
        // "Hello.|" then a pending space: the next word starts a sentence even though no space is there yet
        val p = pendingSpaceAfter
        if (advice == AutoShift.NONE && p != null && TextUtil.SENTENCE_END.indexOf(p) >= 0 &&
            (profile.inputType and android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
        ) advice = AutoShift.ONCE
        listener.onAutoShift(advice)
    }

    /** [text] false: the block only moves the caret or the selection (counted in [edits], not in [textEdits]). */
    private inline fun TextEditor.batch(text: Boolean = true, block: () -> Unit) {
        regionPending = false
        beginBatchEdit()
        try {
            block()
        } finally {
            endBatchEdit()
            // counted first: whatever runs from here on sees this edit (the autofill chips' stamp of the text included)
            edits++
            if (text) textEdits++
            recordOwnState()
        }
    }

    companion object {
        const val SLOTS = 3

        /** How many conversions the strip's row can scroll through (Japanese, Chinese). */
        const val MAX_CONVERSIONS = 40

        /** At most this many conversions write a reading before a translation ([commitReadingForTranslation]). */
        const val MAX_CONVERSION_STEPS = 64
        private const val STATE_HISTORY = 8

        /** A report that matches an older state of ours is a late echo only if the state was replaced less than this long ago. */
        const val STALE_REPORT_MS = 500L
        const val DOUBLE_SPACE_MS = 1100L
        private const val NEVER = Long.MIN_VALUE
        private const val WORD_LOOKBACK = 64

        /** How much of a written translation's end [translationEnd] keeps. */
        private const val TRANSLATION_TAIL = 32

        /**
         * Words before the cursor the provider sees when several languages are typed at once (else 2): they tell which
         * language the sentence is in. Not tuned: the language model forgets a word's language within about three words
         * (`MixConfig.stay` 0.8), so more add little, and all six fit in [WORD_LOOKBACK] characters of ordinary text.
         */
        private const val MIX_CONTEXT_WORDS = 6

        /** Words before the one at the cursor told to the emoji suggestions (phrases and the topic of the sentence). */
        private const val EMOJI_SENTENCE_WORDS = 5

        /** The input-type flags of a field that capitalises sentences, words or every letter. */
        private const val SENTENCE_CAPS = android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        private const val DOUBLE_SPACE_LOOKBACK = 8

        /** Characters either side of the caret the trackpad looks at to find where a step lands. */
        private const val MOVE_LOOKBACK = 64

        /** During a trackpad drag the text around the caret is read again when the caret comes this close to the edge of what was read. */
        private const val WINDOW_MARGIN = 12

        /** What was read around the caret is not trusted for a drag step later than this after the previous one. */
        private const val WINDOW_MS = 1500L

        /** How much text before the caret identifies "the same place" for [undoWordDeletion]. */
        private const val ANCHOR_LENGTH = 24

        /** How much text before the caret a slide from the delete key reads (once, when it starts): far more than 64 words need. */
        private const val DELETE_SLIDE_LOOKBACK = 2048

        /** A dictation can be long; only its first words are shown to the provider for learning. */
        private const val MAX_LEARNED_DICTATION_WORDS = 60

        /** A longer selection replaced by dictation is not remembered for the undo (it is held in memory until the next edit). */
        private const val MAX_RESTORABLE_SELECTION = 4_000

        /** Replace confirms where a selection begins only this far into the field ([replaceWithTranslation]). */
        private const val SELECTION_START_LOOK = 10_000

        /** Characters either side of the caret looked at for the direction of the text there ([rtlAtCaret]). */
        private const val DIRECTION_LOOK = 32

        /**
         * Whether what is typed in a field with [profile] may be learned from (see [learns]): not in an incognito field (by the
         * app's flag or the keyboard's switch, [incognitoForce]), nor in a field that asks for no suggestions.
         */
        fun learnsIn(profile: InputProfile, incognitoForce: Boolean): Boolean =
            !(profile.incognito || incognitoForce) && !profile.noSuggestions
    }
}

/**
 * [inner] as [InputLogic] uses it, telling [personal] what Kaon itself writes ([PersonalChips.inserted]); nothing else changes
 * and nothing more is asked of the field.
 */
private class OwnInsertions(private val inner: TextEditor, private val personal: PersonalChips) : TextEditor by inner {
    override fun commitText(text: CharSequence) {
        personal.inserted(text)
        inner.commitText(text)
    }

    override fun setComposingText(text: CharSequence) {
        personal.inserted(text)
        inner.setComposingText(text)
    }
}
