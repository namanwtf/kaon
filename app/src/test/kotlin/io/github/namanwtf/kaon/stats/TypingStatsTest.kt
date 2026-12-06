package io.github.namanwtf.kaon.stats

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What each total means, how it is kept and written, and how it is formatted. No Android classes. */
class TypingStatsTest {
    private var now = 0L
    private val store = MemoryStatsStore()
    private fun stats(interval: Long = TypingStats.FLUSH_INTERVAL_MS) = TypingStats(store, { now }, interval)
    private val stats = stats()

    // ---- the definition of each counter ----

    @Test
    fun aTappedWordCountsAsOneWordAndSavesNothing() {
        stats.wordTapped("hello", corrected = false)
        val s = stats.snapshot()
        assertEquals(1, s[Counter.WORDS_TAPPED])
        assertEquals(1, s.wordsTyped)
        assertEquals(0, s[Counter.TAPS_SAVED])
        assertEquals(0, s[Counter.AUTOCORRECTED])
    }

    @Test
    fun aCorrectedWordIsATappedWordAndAnAutocorrection() {
        stats.wordTapped("the", corrected = true)
        val s = stats.snapshot()
        assertEquals(1, s[Counter.WORDS_TAPPED])
        assertEquals(1, s[Counter.AUTOCORRECTED])
        assertEquals(0, s[Counter.TAPS_SAVED], "the user tapped every letter")
    }

    @Test
    fun textWithoutALetterIsNotAWord() {
        for (t in listOf("", "123", "1,5", "...", "😀")) {
            stats.wordTapped(t, corrected = false)
            stats.wordSwiped(t)
            stats.wordChosen(t, 0, byFlick = false)
        }
        assertTrue(stats.snapshot().isEmpty)
        stats.wordTapped("abc1", corrected = false)
        assertEquals(1, stats.snapshot().wordsTyped, "a word with digits in it still has a letter")
    }

    @Test
    fun aSwipedWordSavesAllItsLettersButTheOneGesture() {
        stats.wordSwiped("hello")
        val s = stats.snapshot()
        assertEquals(1, s[Counter.WORDS_SWIPED])
        assertEquals(4, s[Counter.TAPS_SAVED])
        assertEquals(1, s.wordsTyped)
        stats.wordSwiped("a")
        assertEquals(4, stats.snapshot()[Counter.TAPS_SAVED], "a one-letter word saves nothing and never goes below zero")
    }

    @Test
    fun aPickedWordSavesTheLettersNotTypedLessOneTouch() {
        stats.wordChosen("because", 3, byFlick = false) // 7 letters, 3 typed, one tap on the strip
        val s = stats.snapshot()
        assertEquals(1, s[Counter.WORDS_PICKED])
        assertEquals(0, s[Counter.WORDS_FLICKED])
        assertEquals(3, s[Counter.TAPS_SAVED])
    }

    @Test
    fun aNextWordSuggestionWithNothingTypedSavesItsLettersLessOne() {
        stats.wordChosen("you", 0, byFlick = false)
        assertEquals(2, stats.snapshot()[Counter.TAPS_SAVED])
    }

    @Test
    fun aPickNeverSavesLessThanNothing() {
        stats.wordChosen("the", 3, byFlick = false) // the whole word was typed, then picked as a correction
        stats.wordChosen("to", 5, byFlick = false)
        assertEquals(0, stats.snapshot()[Counter.TAPS_SAVED])
        assertEquals(2, stats.snapshot()[Counter.WORDS_PICKED], "still two picked words")
    }

    @Test
    fun aFlickedWordIsCountedByItsOwnMethod() {
        stats.wordChosen("people", 1, byFlick = true)
        val s = stats.snapshot()
        assertEquals(1, s[Counter.WORDS_FLICKED])
        assertEquals(0, s[Counter.WORDS_PICKED])
        assertEquals(4, s[Counter.TAPS_SAVED])
    }

    @Test
    fun lettersAreCountedAsCharactersNotAsUtf16Units() {
        // four letters of the Deseret alphabet are eight UTF-16 units
        val word = "𐐀𐐁𐐂𐐃"
        assertEquals(8, word.length)
        stats.wordSwiped(word)
        assertEquals(3, stats.snapshot()[Counter.TAPS_SAVED])
    }

    @Test
    fun wordsTypedIsTheSumOfTheFourMethodsAndTheShareIsSwipedOverAll() {
        repeat(5) { stats.wordTapped("word", false) }
        repeat(3) { stats.wordSwiped("word") }
        stats.wordChosen("word", 1, false)
        stats.wordChosen("word", 1, true)
        val s = stats.snapshot()
        assertEquals(10, s.wordsTyped)
        assertEquals(0.3, s.swipeShare, 1e-9)
    }

    @Test
    fun theShareIsZeroBeforeAnyWordAndNeverAboveOne() {
        assertEquals(0.0, stats.snapshot().swipeShare)
        stats.wordSwiped("only")
        assertEquals(1.0, stats.snapshot().swipeShare)
    }

    @Test
    fun undoingACorrectionCountsTheUndoAndGivesTheWordBack() {
        stats.wordTapped("teh", corrected = true) // typed "teh", Kaon made it "the"
        stats.autocorrectUndone()
        val s = stats.snapshot()
        assertEquals(1, s[Counter.AUTOCORRECTED], "it was applied")
        assertEquals(1, s[Counter.AUTOCORRECT_UNDONE])
        assertEquals(0, s[Counter.WORDS_TAPPED], "the word is counted again when it is finished, not twice")
        stats.wordTapped("teh", corrected = false)
        assertEquals(1, stats.snapshot().wordsTyped)
    }

    @Test
    fun anUndoNeverDrivesTheWordsBelowZero() {
        stats.autocorrectUndone()
        assertEquals(0, stats.snapshot()[Counter.WORDS_TAPPED])
        assertEquals(1, stats.snapshot()[Counter.AUTOCORRECT_UNDONE])
    }

    @Test
    fun takingBackASwipeTakesBackItsWordAndItsTaps() {
        stats.wordSwiped("hello")
        stats.swipeUndone("hello")
        assertTrue(stats.snapshot().isEmpty)
        stats.swipeUndone("hello")
        assertTrue(stats.snapshot().isEmpty, "never negative")
    }

    @Test
    fun swappingASwipedWordKeepsOneWordAndFollowsTheNewLength() {
        stats.wordSwiped("hells") // saved 4
        stats.swipeSwapped("hells", "hello world".substring(0, 5)) // same length
        assertEquals(4, stats.snapshot()[Counter.TAPS_SAVED])
        stats.swipeSwapped("hello", "hi") // saved 1
        assertEquals(1, stats.snapshot()[Counter.TAPS_SAVED])
        stats.swipeSwapped("hi", "wonderful") // saved 8
        assertEquals(8, stats.snapshot()[Counter.TAPS_SAVED])
        assertEquals(1, stats.snapshot()[Counter.WORDS_SWIPED])
    }

    @Test
    fun theHookCountsAnyCounterWithOneCall() {
        stats.record(Counter.EMOJI_PICKED)
        stats.record(Counter.EMOJI_PICKED, 2)
        stats.record(Counter.EMOJI_PICKED, 0)
        assertEquals(3, stats.snapshot()[Counter.EMOJI_PICKED])
        assertEquals(0, stats.snapshot().wordsTyped, "an emoji is not a word")
    }

    // ---- master switch, reset ----

    @Test
    fun withTheSwitchOffNothingIsCountedAndTheOldNumbersStay() {
        stats.wordTapped("kept", false)
        stats.enabled = false
        stats.wordTapped("lost", true)
        stats.wordSwiped("lost")
        stats.wordChosen("lost", 0, true)
        stats.autocorrectUndone()
        stats.swipeUndone("kept")
        stats.swipeSwapped("a", "bcd")
        stats.record(Counter.EMOJI_PICKED)
        val s = stats.snapshot()
        assertEquals(1, s.wordsTyped)
        assertEquals(0, s[Counter.AUTOCORRECTED] + s[Counter.AUTOCORRECT_UNDONE] + s[Counter.EMOJI_PICKED] + s[Counter.TAPS_SAVED])
        stats.enabled = true
        stats.wordTapped("again", false)
        assertEquals(2, stats.snapshot().wordsTyped)
    }

    @Test
    fun theSwitchIsStoredAndKeptByAReset() {
        assertTrue(store.readEnabled(), "on by default")
        stats.enabled = false
        assertFalse(store.readEnabled())
        stats.wordTapped("x", false)
        stats.reset()
        assertFalse(stats.enabled, "a reset does not turn counting back on")
        assertFalse(TypingStats(store, { now }).enabled, "and a new start reads it back")
    }

    @Test
    fun turningTheSwitchOffKeepsWhatWasCountedBeforeOnDisk() {
        stats.wordTapped("kept", false)
        stats.enabled = false
        assertEquals(1, TypingStats(store, { now }).snapshot().wordsTyped)
    }

    @Test
    fun aResetZeroesEverythingNowInMemoryAndInTheStore() {
        stats.wordTapped("abc", true)
        stats.wordSwiped("hello")
        stats.record(Counter.EMOJI_PICKED)
        stats.reset()
        assertTrue(stats.snapshot().isEmpty)
        assertTrue(store.read().all { it == 0L })
        assertTrue(TypingStats(store, { now }).snapshot().isEmpty)
    }

    // ---- keeping the numbers ----

    @Test
    fun theNumbersSurviveANewInstance() {
        stats.wordTapped("a1", true)
        stats.wordSwiped("hello")
        stats.wordChosen("hello", 2, false)
        stats.flush()
        val again = TypingStats(store, { now }).snapshot()
        assertEquals(stats.snapshot(), again)
        assertEquals(3, again.wordsTyped)
    }

    @Test
    fun countingWritesNothingUntilItIsFlushedOrTheIntervalPasses() {
        repeat(1000) { stats.wordTapped("word", false) }
        assertEquals(0, store.writes, "a thousand words, no disk write")
        stats.flush()
        assertEquals(1, store.writes)
        stats.flush()
        assertEquals(1, store.writes, "nothing changed since: nothing to write")
    }

    @Test
    fun aLongSessionWritesOncePerIntervalAtMost() {
        // a word every second for 22 minutes: four writes, not 1300
        for (second in 1..1320) {
            now = second * 1000L
            stats.wordTapped("word", false)
        }
        assertEquals(4, store.writes)
        assertEquals(1320, stats.snapshot().wordsTyped)
    }

    @Test
    fun theIntervalIsOnlyLookedAtWhenSomethingWasCounted() {
        now = 60 * 60 * 1000L
        assertEquals(0, store.writes, "an hour idle, nothing counted: no write")
        stats.wordTapped("word", false)
        assertEquals(1, store.writes, "first thing counted after a long pause is written at once")
    }

    @Test
    fun theSnapshotIsACopy() {
        stats.wordTapped("word", false)
        val before = stats.snapshot()
        stats.wordTapped("word", false)
        assertEquals(1, before.wordsTyped)
        assertEquals(2, stats.snapshot().wordsTyped)
    }

    @Test
    fun storedNumbersBelowZeroOrMissingAreRepaired() {
        val broken = MemoryStatsStore().also { it.write(longArrayOf(-5, 2)) }
        val s = TypingStats(broken, { now }).snapshot()
        assertEquals(2, s[Counter.WORDS_SWIPED])
        assertEquals(0, s[Counter.WORDS_PICKED])
    }

    // ---- what the numbers look like ----

    @Test
    fun numbersUseTheLocalesGrouping() {
        assertEquals("5,003", StatsFormat.number(5003, Locale.US))
        assertEquals("5.003", StatsFormat.number(5003, Locale.GERMANY))
        assertEquals("0", StatsFormat.number(0, Locale.US))
        assertEquals("1,234,567", StatsFormat.number(1_234_567, Locale.US))
        assertEquals("0", StatsFormat.number(-3, Locale.US))
    }

    @Test
    fun smallNumbersAreShownInFullAndBigOnesNeverLongerThanTheCardCanHold() {
        assertEquals("999,999", StatsFormat.display(999_999, Locale.US))
        // the short form needs the platform's ICU: on the JVM it falls back to the full number, on a phone it is "1.2M"
        val big = StatsFormat.display(1_234_567, Locale.US)
        assertTrue(big == "1.2M" || big == "1,234,567", big)
    }

    @Test
    fun percentsAreWholeNumbersInTheLocalesStyle() {
        assertEquals("0%", StatsFormat.percent(0.0, Locale.US))
        assertEquals("37%", StatsFormat.percent(0.37, Locale.US))
        assertEquals("100%", StatsFormat.percent(1.0, Locale.US))
        assertEquals("37 %", StatsFormat.percent(0.37, Locale.GERMANY))
    }

    @Test
    fun aSmallShareIsNeverShownAsNoneAndAnAlmostFullOneNeverAsAll() {
        assertEquals(1, StatsFormat.percentValue(0.001))
        assertEquals("1%", StatsFormat.percent(0.001, Locale.US))
        assertEquals(99, StatsFormat.percentValue(0.999))
        assertEquals(0, StatsFormat.percentValue(0.0))
        assertEquals(100, StatsFormat.percentValue(1.0))
        assertEquals(100, StatsFormat.percentValue(7.0), "out of range is clamped")
        assertEquals(0, StatsFormat.percentValue(-1.0))
    }

    // ---- a stats failure never reaches typing ----

    /** A store whose every call fails the way a full disk or a broken preferences file can. */
    private class BrokenStore(private val error: Throwable = IllegalStateException("broken")) : StatsStore {
        var writeAttempts = 0
        var failWrites = true
        var failReads = true
        private val good = MemoryStatsStore()
        override fun read(): LongArray = if (failReads) throw error else good.read()
        override fun write(values: LongArray) {
            writeAttempts++
            if (failWrites) throw error
            good.write(values)
        }
        override fun readEnabled(): Boolean = if (failReads) throw error else true
        override fun writeEnabled(enabled: Boolean) = throw error
    }

    @Test
    fun aStoreThatCannotBeReadStartsAtZeroAndCountingOn() {
        val s = TypingStats(BrokenStore(), { now })
        assertTrue(s.snapshot().isEmpty)
        assertTrue(s.enabled, "the default holds when the switch cannot be read")
        s.wordTapped("hello", corrected = false)
        assertEquals(1, s.snapshot().wordsTyped)
    }

    @Test
    fun everyRecorderSurvivesAFailingStoreAndAFailingClock() {
        var broken = false
        val failing = BrokenStore()
        val s = TypingStats(failing, { if (broken) throw IllegalStateException("clock") else now }, 1_000L)
        broken = true
        s.record(Counter.EMOJI_PICKED)
        s.wordTapped("hello", corrected = true)
        s.wordSwiped("hello")
        s.swipeSwapped("hello", "hi")
        s.swipeUndone("hi")
        s.wordChosen("because", 3, byFlick = false)
        s.autocorrectUndone()
        s.flush()
        s.reset()
        s.enabled = false
        assertFalse(s.enabled, "the switch holds for this run even when it cannot be written")
    }

    @Test
    fun aFailedWriteKeepsTheTotalsAndIsWrittenNextTime() {
        val failing = BrokenStore()
        val s = TypingStats(failing, { now })
        s.wordTapped("hello", corrected = false)
        s.flush()
        assertEquals(1, failing.writeAttempts)
        assertEquals(1, s.snapshot().wordsTyped, "still counted in memory")
        failing.failWrites = false
        s.flush()
        assertEquals(2, failing.writeAttempts, "the totals were still marked as unwritten")
        s.flush()
        assertEquals(2, failing.writeAttempts, "and are written once")
    }

    @Test
    fun aFailingWriteIsNotRetriedAtEveryWord() {
        val failing = BrokenStore()
        val s = TypingStats(failing, { now }, 1_000L)
        s.wordTapped("a1", corrected = false)
        now += 1_000
        s.wordTapped("b2", corrected = false) // the interval passed: one attempt
        assertEquals(1, failing.writeAttempts)
        repeat(50) { s.wordTapped("word", corrected = false) }
        assertEquals(1, failing.writeAttempts, "the next try waits for the next interval")
    }

    @Test
    fun anErrorThatIsNotARuntimeExceptionDuringAWriteStaysInTheFlush() {
        val s = TypingStats(BrokenStore(java.io.IOError(RuntimeException("disk"))).also { it.failReads = false }, { now })
        s.wordTapped("hello", corrected = false)
        s.flush()
        assertEquals(1, s.snapshot().wordsTyped)
    }

    @Test
    fun aResetThatCannotBeWrittenStillZeroesWhatTheScreenShows() {
        val s = TypingStats(BrokenStore(), { now })
        s.wordTapped("hello", corrected = false)
        s.reset()
        assertTrue(s.snapshot().isEmpty)
    }
}
