package io.github.namanwtf.kaon.voicecleanup

/**
 * Rules-first, deterministic clean-up of raw speech-to-text output. No model, no network, no I/O: the same input
 * and options always give the same output.
 *
 * Thread-safety: an instance holds only its immutable [CleanOptions]; every call builds its own working state, so one
 * instance can be shared and called from any number of threads at once.
 *
 * Cost: linear in the input for normal dictation (tens to a few hundred words). Inputs longer than
 * [CHUNK_THRESHOLD] chars are processed in sentence-sized chunks (see [clean]) so the work stays bounded and no
 * pass ever sees a pathological multi-thousand-token sentence. No timing figure is claimed here; measure on the
 * target device if it matters.
 *
 * Pipeline (each step can be switched off in [CleanOptions]):
 *  1. speech-model artefacts: sound tags are blanked, "Thank you." on silent audio is dropped
 *  2. spoken punctuation ("comma", "new line"), if enabled
 *  3. pure fillers (um, uh, er)
 *  4. stutters ("I I I want", "w-wait")
 *  5. self-corrections ("at 5, no wait, 6", "scratch that")
 *  6. contextual fillers ("like", "you know" between commas...)
 *  7. repeated trailing sentences, optional digits for obvious numbers
 *  8. punctuation tidy-up, capitalisation, spacing, ending punctuation
 *
 * Every content change is listed in [CleanResult.appliedEdits] with the span of the original input it came from.
 * Language: pass a BCP-47-ish tag ("en", "hi", "en-IN", "hinglish") or null (English). Unknown languages get only
 * the language-neutral rules (artefacts, repeated words from three copies, spacing, capitalisation).
 *
 * Never throws for any input: if something unexpected happens (stack or memory exhaustion on adversarial input) the
 * raw text is returned unchanged with no edits.
 */
class TranscriptCleaner(private val options: CleanOptions = CleanOptions()) {

    /**
     * @param wasSilent true when the audio energy / VAD says there was no speech; only then is a lone "Thank you."
     * (a known hallucination of speech models on silence) dropped.
     */
    fun clean(raw: String, language: String? = null, wasSilent: Boolean = false): CleanResult {
        return try {
            if (raw.length > CHUNK_THRESHOLD) cleanChunked(raw, language) else cleanOne(raw, language, wasSilent, options)
        } catch (e: StackOverflowError) {
            CleanResult(raw, emptyList(), raw)
        } catch (e: OutOfMemoryError) {
            CleanResult(raw, emptyList(), raw)
        }
    }

    /** Convenience: only the text. */
    fun cleanText(raw: String, language: String? = null, wasSilent: Boolean = false): String =
        clean(raw, language, wasSilent).text

    // ---- one piece of text -------------------------------------------------------------------------------------------

    private fun cleanOne(raw: String, language: String?, wasSilent: Boolean, opts: CleanOptions): CleanResult {
        val packs = LanguagePacks.forLanguage(language, opts.extraPacks)
        val edits = ArrayList<Edit>()
        val ctx = Ctx(raw, packs, opts, ArrayList(), edits)

        var text = raw
        if (opts.removeWhisperArtefacts) {
            text = ArtefactRules.blankTags(ctx, raw)
            if (wasSilent && ArtefactRules.isSilenceHallucination(ctx, text)) {
                ctx.recordRaw(EditType.SILENCE_HALLUCINATION, 0, raw.length, "")
                return CleanResult("", edits, raw)
            }
        }
        if (text.isBlank()) return CleanResult("", edits, raw)

        ctx.t = Tokens.tokenize(text)
        if (opts.spokenPunctuation) SpokenPunctuation.apply(ctx)
        if (opts.removeFillers) FillerRules.removePure(ctx)
        if (opts.collapseStutters) StutterRules.apply(ctx)
        if (opts.applySelfCorrections) CorrectionRules.apply(ctx)
        if (opts.removeFillers) FillerRules.removeContextual(ctx)
        if (opts.collapseStutters) StutterRules.apply(ctx) // fillers between copies can expose a new stutter
        if (opts.removeWhisperArtefacts) ArtefactRules.dropRepeatedTrailingSentences(ctx)
        if (opts.numbersAsDigits) NumberRules.apply(ctx)
        Formatter.tidy(ctx)
        if (opts.capitalise) Formatter.capitalise(ctx)
        if (opts.addEndingPunctuation) Formatter.addEnding(ctx)
        return CleanResult(Formatter.render(ctx), edits, raw)
    }

    // ---- long input ----------------------------------------------------------------------------------------------------

    /**
     * Long input (a pasted document, a runaway decoder loop) is cleaned chunk by chunk. Chunks end after a sentence
     * terminator (or a line break) where possible and are about [CHUNK_TARGET] chars, so every rule works on a bounded
     * amount of text. Edit offsets are mapped back to the whole input. Self-corrections, repeated sentences and the
     * like do not cross chunk borders; an ending full stop is only added after the last chunk.
     */
    private fun cleanChunked(raw: String, language: String?): CleanResult {
        val sb = StringBuilder()
        val edits = ArrayList<Edit>()
        val parts = split(raw)
        for ((index, part) in parts.withIndex()) {
            val last = index == parts.size - 1
            val opts = if (last) options else options.copy(addEndingPunctuation = false)
            val chunk = raw.substring(part.first, part.last + 1)
            val r = cleanOne(chunk, language, false, opts)
            for (e in r.appliedEdits) edits += e.copy(start = e.start + part.first, end = e.end + part.first)
            if (r.text.isEmpty()) continue
            // A chunk owns the white space after it, so line breaks between chunks come out of the chunk's own text.
            if (sb.isNotEmpty() && sb[sb.length - 1] != '\n') sb.append(' ')
            sb.append(r.text)
        }
        return CleanResult(sb.toString(), edits, raw)
    }

    /** Split into inclusive index ranges of about [CHUNK_TARGET] chars, preferring sentence ends, then spaces. */
    private fun split(raw: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = 0
        val n = raw.length
        while (start < n) {
            // skip leading whitespace so each chunk starts with text
            while (start < n && raw[start].isWhitespace()) start++
            if (start >= n) break
            val hardEnd = minOf(n, start + CHUNK_MAX)
            var cut = -1
            var k = minOf(n, start + CHUNK_TARGET)
            // first sentence end at or after the target, within the hard limit
            while (k < hardEnd) {
                val c = raw[k - 1]
                if ((c == '.' || c == '!' || c == '?' || c == '।' || c == '…' || c == '\n') &&
                    (k >= n || raw[k].isWhitespace())
                ) {
                    cut = k
                    break
                }
                k++
            }
            if (cut < 0) {
                // no sentence end: cut at the last space before the hard limit, else hard-cut
                var s = hardEnd
                while (s > start + CHUNK_TARGET && !raw[s - 1].isWhitespace()) s--
                cut = if (s > start + CHUNK_TARGET) s else hardEnd
            }
            // the white space after a chunk belongs to it (so line breaks between chunks are kept)
            while (cut < n && raw[cut].isWhitespace()) cut++
            if (n - cut < CHUNK_MIN_TAIL) cut = n
            // do not split a surrogate pair
            if (cut < n && cut > start && Character.isHighSurrogate(raw[cut - 1]) && Character.isLowSurrogate(raw[cut])) cut++
            out += start until cut
            start = cut
        }
        return out
    }

    companion object {
        /** Inputs longer than this many chars are cleaned in chunks. */
        const val CHUNK_THRESHOLD = 20_000
        private const val CHUNK_TARGET = 2_000
        private const val CHUNK_MAX = 6_000
        private const val CHUNK_MIN_TAIL = 200
    }
}
