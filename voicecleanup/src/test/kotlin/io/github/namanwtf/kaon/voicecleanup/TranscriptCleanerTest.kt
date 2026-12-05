package io.github.namanwtf.kaon.voicecleanup

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TranscriptCleanerTest {

    private fun run(c: Case) = TranscriptCleaner(c.options).clean(c.input, c.language, c.silent)

    /** Runs a group and reports every mismatch at once. */
    private fun check(cases: List<Case>) {
        val failures = cases.mapNotNull { c ->
            val got = run(c).text
            if (got == c.expected) null else "[${c.group}] ${c.language ?: "-"} '${c.input}'\n    expected '${c.expected}'\n    got      '$got'"
        }
        assertTrue(failures.isEmpty(), "${failures.size} of ${cases.size} failed:\n" + failures.joinToString("\n"))
    }

    @Test fun fillers() = check(CleanerCases.fillers)
    @Test fun falsePositiveGuards() = check(CleanerCases.falsePositiveGuards)
    @Test fun stutters() = check(CleanerCases.stutters)
    @Test fun selfCorrections() = check(CleanerCases.corrections)
    @Test fun spokenPunctuation() = check(CleanerCases.spoken)
    @Test fun whisperArtefacts() = check(CleanerCases.artefacts)
    @Test fun formatting() = check(CleanerCases.formatting)
    @Test fun numbersAsDigits() = check(CleanerCases.digits)
    @Test fun hindiAndHinglish() = check(CleanerCases.hindi)
    @Test fun otherAndCustomLanguages() = check(CleanerCases.otherLanguages)

    @Test fun tableHasAtLeast150Cases() {
        assertTrue(CleanerCases.all.size >= 150, "only ${CleanerCases.all.size} cases")
        assertTrue(CleanerCases.falsePositiveGuards.size >= 20)
    }

    // ---- known misses are pinned so changes (better or worse) are noticed ----------------------------------------

    @Test fun knownMissesStayAsDocumented() {
        val changed = KnownMisses.all.mapNotNull { m ->
            val got = TranscriptCleaner(m.options).clean(m.input, m.language).text
            if (got == m.actual) null else "'${m.input}' now '$got' (documented '${m.actual}', desired '${m.desired}'): ${m.why}"
        }
        assertTrue(changed.isEmpty(), "known-miss table is out of date:\n" + changed.joinToString("\n"))
    }

    // ---- toggles ------------------------------------------------------------------------------------------------

    @Test fun togglesDisableTheirRules() {
        val all = CleanOptions()
        assertEquals("Um I I want it.", TranscriptCleaner(all.copy(removeFillers = false, collapseStutters = false)).clean("um I I want it").text)
        assertEquals("Um I want it.", TranscriptCleaner(all.copy(removeFillers = false)).clean("um I I want it").text)
        assertEquals("I I want it.", TranscriptCleaner(all.copy(collapseStutters = false)).clean("um I I want it").text)
        assertEquals("At 5, no wait, 6.", TranscriptCleaner(all.copy(applySelfCorrections = false)).clean("at 5, no wait, 6").text)
        assertEquals("i think so", TranscriptCleaner(all.copy(capitalise = false, addEndingPunctuation = false)).clean("i think so").text)
        assertEquals("I think so", TranscriptCleaner(all.copy(addEndingPunctuation = false)).clean("i think so").text)
        assertEquals("Hello world [BLANK_AUDIO]", TranscriptCleaner(all.copy(removeWhisperArtefacts = false, addEndingPunctuation = false)).clean("hello world [BLANK_AUDIO]").text)
    }

    @Test fun spacingCanBeLeftAlone() {
        val o = CleanOptions(fixSpacing = false, addEndingPunctuation = false)
        assertEquals("Hello , world", TranscriptCleaner(o).clean("hello , world").text)
    }

    @Test fun silenceFlagIsNeededToDropThankYou() {
        val c = TranscriptCleaner()
        assertEquals("Thank you.", c.clean("Thank you.", wasSilent = false).text)
        assertEquals("", c.clean("Thank you.", wasSilent = true).text)
        assertEquals("", c.clean(" Thank you. ", wasSilent = true).text)
        assertEquals("I will call you.", c.clean("I will call you", wasSilent = true).text)
    }

    // ---- edits ---------------------------------------------------------------------------------------------------

    @Test fun editsDescribeEachChangeWithOriginalOffsets() {
        val raw = "um I think we should go"
        val r = TranscriptCleaner().clean(raw)
        assertEquals("I think we should go.", r.text)
        assertEquals(raw, r.original)
        val filler = r.appliedEdits.first { it.type == EditType.FILLER }
        assertEquals("um", filler.original)
        assertEquals(0, filler.start)
        assertEquals(2, filler.end)
        val end = r.appliedEdits.last()
        assertEquals(EditType.ENDING_PUNCTUATION, end.type)
        assertEquals(".", end.replacement)
        assertTrue(r.changed)
    }

    @Test fun correctionEditCarriesRemovedAndKeptText() {
        val raw = "send it to John, sorry, Jane"
        val r = TranscriptCleaner().clean(raw)
        val e = r.appliedEdits.single { it.type == EditType.SELF_CORRECTION }
        assertEquals("John, sorry, Jane", e.original)
        assertEquals("Jane", e.replacement)
        assertEquals(raw.indexOf("John"), e.start)
        assertEquals(raw.length, e.end)
    }

    @Test fun scratchThatEdit() {
        val r = TranscriptCleaner().clean("I want coffee, scratch that, I want tea")
        assertEquals("I want tea.", r.text)
        val e = r.appliedEdits.single { it.type == EditType.SCRATCH_THAT }
        assertEquals("I want coffee, scratch that,", e.original)
        assertEquals("", e.replacement)
    }

    @Test fun stutterEdit() {
        val r = TranscriptCleaner().clean("I I I want it")
        val e = r.appliedEdits.single { it.type == EditType.STUTTER }
        assertEquals("I I I", e.original)
        assertEquals("I", e.replacement)
    }

    @Test fun artefactAndHallucinationEdits() {
        val r = TranscriptCleaner().clean("hello [BLANK_AUDIO] world")
        assertEquals(EditType.WHISPER_ARTEFACT, r.appliedEdits.first().type)
        assertEquals("[BLANK_AUDIO]", r.appliedEdits.first().original)
        val h = TranscriptCleaner().clean("Thank you.", wasSilent = true)
        assertEquals(EditType.SILENCE_HALLUCINATION, h.appliedEdits.single().type)
        assertEquals("Thank you.", h.original)
    }

    @Test fun spokenAndDigitEdits() {
        val s = TranscriptCleaner(CleanOptions(spokenPunctuation = true)).clean("hello comma world")
        assertEquals(EditType.SPOKEN_PUNCTUATION, s.appliedEdits.first().type)
        assertEquals("comma", s.appliedEdits.first().original)
        val d = TranscriptCleaner(CleanOptions(numbersAsDigits = true)).clean("twenty five dollars")
        assertEquals("twenty five", d.appliedEdits.first().original)
        assertEquals("25", d.appliedEdits.first().replacement)
    }

    @Test fun cleanTextIsNotChangedWhenAlreadyClean() {
        val r = TranscriptCleaner().clean("This is a test.")
        assertTrue(r.appliedEdits.isEmpty())
        assertTrue(!r.changed)
    }

    @Test fun everyEditSpanMatchesTheOriginal() {
        for (c in CleanerCases.all) {
            val r = run(c)
            for (e in r.appliedEdits) {
                assertTrue(e.start in 0..c.input.length && e.end in e.start..c.input.length, "${c.input} -> $e")
                assertEquals(e.original, c.input.substring(e.start, e.end), "span of ${e.type} in '${c.input}'")
            }
        }
    }

    // ---- properties ----------------------------------------------------------------------------------------------

    /** Cleaning already-clean output must not change it again (no flip-flopping, no cascading deletions). */
    @Test fun idempotentOnItsOwnOutput() {
        val bad = CleanerCases.all.mapNotNull { c ->
            val once = run(c).text
            val twice = TranscriptCleaner(c.options).clean(once, c.language).text
            if (once == twice) null else "'${c.input}' -> '$once' -> '$twice'"
        }
        assertTrue(bad.isEmpty(), "not idempotent:\n" + bad.joinToString("\n"))
    }

    @Test fun neverCrashesOnRandomInput() {
        val rnd = Random(42)
        val vocab = listOf(
            "um", "uh", "like", "you", "know", "I", "i", "mean", "no", "wait", "sorry", "scratch", "that", "at", "5",
            "five", "six", "John", "Jane", "the", "the", "comma", "period", ",", ".", "?", "!", "\n", "[BLANK_AUDIO]",
            "(music)", "w-wait", "actually", "rather", "or", "make", "toh", "na", "matlab", "नहीं",
            "😀", "twenty", "hundred", "and", "percent", "new", "line", "question", "mark", "  ", "\t", "'", "\"",
        )
        val langs = listOf(null, "en", "hi", "fr", "hinglish")
        val opts = listOf(CleanOptions(), CleanOptions(spokenPunctuation = true, numbersAsDigits = true))
        repeat(3000) {
            val n = rnd.nextInt(0, 30)
            val raw = (0 until n).joinToString(if (rnd.nextBoolean()) " " else "") { vocab[rnd.nextInt(vocab.size)] }
            val r = TranscriptCleaner(opts[rnd.nextInt(opts.size)]).clean(raw, langs[rnd.nextInt(langs.size)], rnd.nextInt(4) == 0)
            for (e in r.appliedEdits) {
                assertTrue(e.start in 0..raw.length && e.end in e.start..raw.length, "bad span $e for '$raw'")
                assertEquals(e.original, raw.substring(e.start, e.end))
            }
            assertTrue(r.text == r.text.trim(' ', '\t'), "untrimmed '${r.text}'")
        }
    }

    @Test fun neverDeletesWhenNothingMatches() {
        // plain sentences without any cue keep every word
        val sentences = listOf(
            "The quick brown fox jumps over the lazy dog.",
            "We will meet tomorrow at the office.",
            "Please send the report by Friday.",
            "She said she would call back later.",
            "Can you pick up some milk on the way home?",
            "I have been working on this for three days.",
        )
        for (s in sentences) assertEquals(s, TranscriptCleaner().clean(s).text)
    }

    @Test fun fastEnoughForLongDictation() {
        val para = "um so basically I was thinking, you know, that we should meet at 5, no wait, 6 and the the plan is to go. "
        val raw = para.repeat(100)
        val c = TranscriptCleaner()
        c.clean(raw)
        val t0 = System.nanoTime()
        repeat(20) { c.clean(raw) }
        val ms = (System.nanoTime() - t0) / 20 / 1_000_000
        assertTrue(ms < 200, "$ms ms for ${raw.length} chars")
    }
}
