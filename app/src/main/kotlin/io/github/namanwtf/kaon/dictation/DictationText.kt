package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.voicecleanup.CleanOptions
import io.github.namanwtf.kaon.voicecleanup.TranscriptCleaner

/**
 * What the keyboard does to a transcript before it goes into a field.
 *
 * The Kaon Voice add-on already cleans its output with `:voicecleanup` (artefacts, fillers, stutters, self-corrections,
 * capitals, ending punctuation) before it sends it. Doing that again could change text twice, so the keyboard only runs a
 * narrow pass over it with the same module: speech-model artefacts (sound tags, a lone "Thank you." hallucination is
 * not touched here because that needs the audio) and spacing. It rewrites nothing the add-on already produced (the tests
 * check that on cleaned text). It matters for an older or different add-on that sends raw text.
 *
 * Then line breaks: a single-line field cannot hold them, so they become spaces there.
 */
object DictationText {
    private val guard = TranscriptCleaner(
        CleanOptions(
            removeFillers = false,
            collapseStutters = false,
            applySelfCorrections = false,
            spokenPunctuation = false,
            capitalise = false,
            fixSpacing = true,
            addEndingPunctuation = false,
            removeWhisperArtefacts = true,
            numbersAsDigits = false,
        ),
    )

    /** The text to insert, or "" when nothing is left of [raw]. [language] is the detected language, when known. */
    fun prepare(raw: String, language: String?, multiLine: Boolean): String {
        if (raw.isBlank()) return ""
        var text = guard.cleanText(raw, language?.takeIf { it.isNotBlank() && it != "auto" }).trim()
        if (!multiLine && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
            text = text.replace(LINE_BREAKS, " ").trim()
        }
        return text
    }

    private val LINE_BREAKS = Regex("""\s*[\r\n]+\s*""")
}
