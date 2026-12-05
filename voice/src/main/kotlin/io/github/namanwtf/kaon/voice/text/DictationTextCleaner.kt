package io.github.namanwtf.kaon.voice.text

import io.github.namanwtf.kaon.voicecleanup.CleanOptions
import io.github.namanwtf.kaon.voicecleanup.TranscriptCleaner

/**
 * Everything the model's raw text goes through before it reaches the keyboard. Kept as an interface so the
 * richer :voicecleanup API (language-aware rules, spoken punctuation, ...) can be plugged in by replacing
 * only [DefaultDictationCleaner].
 */
fun interface DictationTextCleaner {
    /** @param language ISO 639-1 code of the utterance when known (detected or requested), else null */
    fun clean(raw: String, language: String?): String
}

/**
 * 1. [WhisperArtifacts.strip] removes things the model emits that are not speech (sound tags, subtitle credits).
 * 2. [TranscriptCleaner] (module :voicecleanup) does the actual written-text clean-up.
 */
class DefaultDictationCleaner(
    private val transcriptCleaner: (text: String, language: String?) -> String = defaultTranscriptCleaner(),
) : DictationTextCleaner {
    override fun clean(raw: String, language: String?): String {
        val stripped = WhisperArtifacts.strip(raw)
        if (stripped.isEmpty()) return ""
        return transcriptCleaner(stripped, language).trim()
    }

    private companion object {
        /** One shared, immutable cleaner (thread-safe by contract) with the module's default options. */
        fun defaultTranscriptCleaner(): (String, String?) -> String {
            val cleaner = TranscriptCleaner(CleanOptions())
            return { text, language -> cleaner.cleanText(text, language) }
        }
    }
}

/** Non-speech output of the speech model. */
object WhisperArtifacts {
    // [BLANK_AUDIO], [ Silence ], [Music], [inaudible] ... square brackets are never user speech here.
    private val square = Regex("""\[[^\]\n]{0,60}]""")
    // (music), (applause), (speaking in foreign language) ... only for known descriptors.
    private val paren = Regex(
        """\((?:[^()\n]{0,40}\b)?(?:music|applause|laughter|laughs|silence|noise|inaudible|blank|sighs?|coughs?|cough|""" +
            """speaking|foreign|singing|clapping|background|static|beep)\b[^()\n]{0,40}\)""",
        RegexOption.IGNORE_CASE,
    )
    private val starred = Regex("""\*[^*\n]{0,30}\b(?:music|applause|laughter|silence|inaudible)\b[^*\n]{0,30}\*""", RegexOption.IGNORE_CASE)
    private val notes = Regex("""[♪♫♬]+""")
    private val credits = Regex(
        """(?im)\b(?:subtitles? by|subtitled by|captions? by|transcribed by|amara\.org|thanks for watching|please subscribe)\b.*$""",
    )
    private val spaces = Regex("""[ \t]{2,}""")

    fun strip(raw: String): String {
        var s = raw
        s = square.replace(s, " ")
        s = paren.replace(s, " ")
        s = starred.replace(s, " ")
        s = notes.replace(s, " ")
        s = credits.replace(s, " ")
        s = spaces.replace(s, " ")
        return s.trim()
    }
}
