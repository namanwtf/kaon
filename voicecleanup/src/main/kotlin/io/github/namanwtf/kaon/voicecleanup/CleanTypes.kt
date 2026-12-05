package io.github.namanwtf.kaon.voicecleanup

/** Switches of the cleaner. Defaults are the conservative, everyday set. */
data class CleanOptions(
    /** Drop filler words (um, uh, "you know"...) per language pack. */
    val removeFillers: Boolean = true,
    /** Collapse "I I I want", "the the", "w-wait". */
    val collapseStutters: Boolean = true,
    /** Apply "no wait, 6" / "sorry, Jane" / "scratch that" corrections (only on explicit cues). */
    val applySelfCorrections: Boolean = true,
    /**
     * Turn the spoken words "period", "comma", "question mark", "new line"... into symbols. Off by default because
     * dictation engines usually punctuate on their own and the words are ordinary English ("the period of").
     */
    val spokenPunctuation: Boolean = false,
    /** Capitalise sentence starts and the pronoun "I". */
    val capitalise: Boolean = true,
    /** Remove spaces before , . ! ? ; : and add the missing one after , ; ! ? */
    val fixSpacing: Boolean = true,
    /** Add a full stop (or question mark) when the utterance is a complete sentence without final punctuation. */
    val addEndingPunctuation: Boolean = true,
    /** Drop "[BLANK_AUDIO]", "(music)" and similar speech-model artefacts, and repeated trailing sentences. */
    val removeWhisperArtefacts: Boolean = true,
    /**
     * Write obvious spelled-out numbers as digits ("twenty five" -> "25", "five pm" -> "5 pm", "fifty percent" ->
     * "50%"). Off by default. "Obvious" means value >= 10 or followed by a unit (pm, am, percent, dollars...).
     * Plain "five apples" and "one" are never touched.
     */
    val numbersAsDigits: Boolean = false,
    /** Additional language packs (matched by [LanguagePack.id] against the language tag). */
    val extraPacks: List<LanguagePack> = emptyList(),
)

enum class EditType {
    /** "[BLANK_AUDIO]", "(music)", musical notes. */
    WHISPER_ARTEFACT,

    /** Whole output was "Thank you." etc. on silent audio. */
    SILENCE_HALLUCINATION,

    /** The same sentence repeated at the end. */
    DUPLICATE_SENTENCE,
    FILLER,
    STUTTER,

    /** "at 5, no wait, 6" -> "at 6". [Edit.original] is what was removed, [Edit.replacement] what stays. */
    SELF_CORRECTION,

    /** "scratch that": the previous clause was dropped. */
    SCRATCH_THAT,

    /** "comma" -> ",". */
    SPOKEN_PUNCTUATION,

    /** "twenty five" -> "25". */
    NUMBER_TO_DIGITS,

    /** A full stop / question mark was appended. */
    ENDING_PUNCTUATION,
}

/**
 * One change made to the text. [start]..[end] is the span of the ORIGINAL input that [original] was cut from
 * (for [EditType.ENDING_PUNCTUATION] both are the length of the input). Spacing and capitalisation are not listed
 * as edits; the undo for everything is [CleanResult.original].
 */
data class Edit(val type: EditType, val original: String, val replacement: String, val start: Int, val end: Int)

/** [text] is the cleaned transcript; [original] the untouched input so the UI can offer "undo". */
data class CleanResult(val text: String, val appliedEdits: List<Edit>, val original: String) {
    val changed: Boolean get() = text != original
}
