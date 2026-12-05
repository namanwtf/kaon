package io.github.namanwtf.kaon.voicecleanup

/** Speech-model artefacts: sound tags, silence hallucinations, looped trailing sentences. */
internal object ArtefactRules {

    /** Words that appear inside "[BLANK_AUDIO]", "(upbeat music)", "[inaudible]" ... A tag is dropped only if ALL its words are here. */
    private val NOISE_WORDS = setOf(
        "blank", "audio", "music", "musical", "silence", "silent", "applause", "applauding", "laughter", "laughs",
        "laughing", "laugh", "noise", "noises", "inaudible", "unintelligible", "cough", "coughs", "coughing",
        "sigh", "sighs", "sighing", "breathing", "breath", "static", "background", "speaking", "speaks", "foreign",
        "language", "crosstalk", "singing", "sings", "upbeat", "soft", "gentle", "instrumental", "playing", "plays",
        "ringing", "beep", "beeping", "bleep", "clears", "throat", "sniffs", "sniffing", "door", "closing", "slams",
        "chuckles", "chuckling", "whispering", "whispers", "pause", "typing", "keyboard", "clicking", "wind",
        "no", "speech", "sound", "sounds", "in", "a", "of", "the", "and", "music_playing", "video", "start", "end",
        "dramatic", "tense", "suspenseful", "sad", "happy", "light", "loud", "quiet", "bird", "birds", "chirping",
        "dog", "barking", "phone", "rings", "vibrating", "buzzing", "crowd", "cheering", "gasps", "groans", "grunts",
        "screams", "crying", "sobbing", "mumbling", "murmuring", "indistinct", "chatter", "chattering", "talking",
        "overlapping", "non", "english", "hindi", "spanish", "french", "german", "tone",
    )

    /** At least one of these must be present, so "(no)" or "(in a way)" are never taken for sound tags. */
    private val STRONG = setOf(
        "blank", "audio", "music", "musical", "silence", "silent", "applause", "applauding", "laughter", "laughs",
        "laughing", "laugh", "noise", "noises", "inaudible", "unintelligible", "cough", "coughs", "coughing",
        "sigh", "sighs", "sighing", "breathing", "static", "crosstalk", "singing", "sings", "instrumental",
        "beep", "beeping", "bleep", "sniffs", "sniffing", "chuckles", "chuckling", "whispering", "typing",
        "clicking", "chirping", "barking", "buzzing", "cheering", "gasps", "groans", "grunts", "screams", "crying",
        "sobbing", "mumbling", "murmuring", "indistinct", "chatter", "chattering", "overlapping", "foreign",
        "music_playing", "clears",
    )

    private val BRACKETED = Regex("\\[[^\\]\\n]{0,60}]|\\([^)\\n]{0,60}\\)|\\u266A[^\\u266A\\n]*\\u266A|[\\u266A\\u266B]+")

    private fun isNoiseTag(tag: String): Boolean {
        val hasNote = tag.any { it == '♪' || it == '♫' }
        val inner = tag.trim('[', ']', '(', ')', '*', '♪', '♫', ' ')
        if (inner.isEmpty()) return hasNote
        val words = inner.lowercase().split(Regex("[\\s_]+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 5) return false
        return words.all { it in NOISE_WORDS } && words.any { it in STRONG }
    }

    /**
     * Blank out sound tags in place (replaced by spaces of equal length so offsets of everything else are kept) and
     * record them. Returns the text with the tags blanked.
     */
    fun blankTags(ctx: Ctx, raw: String): String {
        val sb = StringBuilder(raw)
        for (m in BRACKETED.findAll(raw)) {
            if (!isNoiseTag(m.value)) continue
            ctx.recordRaw(EditType.WHISPER_ARTEFACT, m.range.first, m.range.last + 1, "")
            for (k in m.range) sb.setCharAt(k, ' ')
        }
        return sb.toString()
    }

    /** True if the whole text is a known hallucination on silence. */
    fun isSilenceHallucination(ctx: Ctx, text: String): Boolean {
        val norm = text.lowercase().replace('’', '\'')
            .replace(Regex("[^\\p{L}\\p{N}\\s']"), " ").replace(Regex("\\s+"), " ").trim()
        if (norm.isEmpty()) return false
        return ctx.packs.any { norm in it.silenceHallucinations }
    }

    /** Identical trailing copies needed before they are taken for a decoder loop (people do repeat themselves). */
    private const val MIN_COPIES = 4

    /** Copies needed when the sentence is itself a known hallucination phrase ("Thank you."). */
    private const val MIN_COPIES_HALLUCINATION = 3

    /**
     * Trailing sentence repeated (a decoder loop): "Go on. Go on. Go on. Go on." -> one copy. Only from four identical
     * copies in a row ("I love you. I love you. I love you." is legitimate), or from three when the sentence is a
     * known speech-model hallucination phrase ("Thank you. Thank you. Thank you.").
     */
    fun dropRepeatedTrailingSentences(ctx: Ctx) {
        val t = ctx.t
        val sentences = splitSentences(t)
        if (sentences.size < MIN_COPIES_HALLUCINATION) return
        val key = key(t, sentences.last())
        if (key.isEmpty()) return
        var copies = 1
        var idx = sentences.size - 2
        while (idx >= 0 && key(t, sentences[idx]) == key) { copies++; idx-- }
        val known = key.joinToString(" ") in ctx.packs.flatMapTo(HashSet()) { it.silenceHallucinations }
        if (copies < MIN_COPIES && !(known && copies >= MIN_COPIES_HALLUCINATION)) return
        // keep the first copy, drop the others (from the end of the first kept copy to the end of the text)
        val firstDropped = sentences[sentences.size - copies + 1].first
        ctx.record(EditType.DUPLICATE_SENTENCE, firstDropped, t.size, "")
        ctx.t.subList(firstDropped, t.size).clear()
    }

    private fun key(t: List<Tok>, range: IntRange): List<String> =
        range.map { t[it] }.filter { it.isWord || it.isNumber }.map { it.norm }

    /** Sentences as inclusive token index ranges, each including its terminator. */
    private fun splitSentences(t: List<Tok>): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = 0
        for (i in t.indices) {
            if (Tokens.isTerminator(t, i)) {
                if (i >= start) out += start..i
                start = i + 1
            }
        }
        if (start < t.size) out += start until t.size
        return out.filter { r -> r.any { t[it].isWord || t[it].isNumber } }
    }
}
