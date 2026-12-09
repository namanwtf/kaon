package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.vault.FakeSealer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A word forgotten from a language whose learned data was not read this session ([UserDictionaryStore.forgetTaughtWord],
 * Forget with several languages at once): noted without reading the file, dropped from it when it is read or at a save,
 * and never brought back by a read, a release or a file that cannot be opened yet.
 */
class ForgetUnreadLanguageStoreTest {
    private val dir = PredictionTestSupport.tempDir()

    /** Italian as an earlier session left it: a taught word, a pair of two other words and a correction into "ciao". */
    private fun earlierSession(sealer: FakeSealer? = null) {
        val s = UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = sealer)
        val it = s.dictionary("it")
        it.learnPick("zorblatto", false)
        repeat(2) { _ -> it.learnBigram("molto", "bene", true, true) }
        repeat(2) { _ -> it.learnCorrection("cioa", "ciao") }
        s.changed("it")
        s.saveNow()
        assertTrue(it.isLearnedWord("zorblatto"))
        assertTrue(it.followersOf("molto").any { p -> p.first == "bene" })
        assertTrue(("cioa" to "ciao") in it.correctionPairs())
    }

    private fun readAgain(sealer: FakeSealer? = null) = UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = sealer).dictionary("it")

    @Test
    fun theSaveDropsTheWordAndKeepsEverythingElseTheFileHolds() {
        earlierSession()
        val s = UserDictionaryStore(dir, ManualScheduler(), 30_000L)
        assertFalse(s.forgetTaughtWord("it", "zorblatto"), "nothing in memory")
        assertFalse(s.forgetTaughtWord("it", "ciao"), "a word of Italian's dictionary")
        s.saveNow()
        assertFalse(s.isRead("it"), "not kept in memory")
        val it = readAgain()
        assertFalse(it.isLearnedWord("zorblatto"))
        assertTrue(it.followersOf("molto").any { p -> p.first == "bene" }, "the pair stays")
        assertTrue(("cioa" to "ciao") in it.correctionPairs(), "the correction into one of Italian's own words stays")
    }

    @Test
    fun aWordTaughtAgainAfterForgetStays() {
        earlierSession()
        val s = UserDictionaryStore(dir, ManualScheduler(), 30_000L)
        val placeholder = s.dictionaryNow("it") // given out before the file is read
        s.forgetTaughtWord("it", "zorblatto")
        placeholder.learnPick("zorblatto", false) // taught again before the file is read
        val it = s.dictionary("it") // the file merged in: its copy without the word, what was learned since kept
        assertTrue(it.isLearnedWord("zorblatto"))
        assertTrue(it.followersOf("molto").any { p -> p.first == "bene" })
    }

    @Test
    fun aFileThatCannotBeOpenedKeepsTheNoteUntilItCanAndIsNotTriedOnEverySave() {
        val sealer = FakeSealer()
        earlierSession(sealer)
        var now = 0L
        var reads = 0
        val scheduler = ManualScheduler()
        val s = UserDictionaryStore(dir, scheduler, 30_000L, sealer = sealer, nowMs = { now }, readBytes = { f ->
            if (f.name.contains("_it.")) reads++
            f.readBytes()
        })
        // before the first unlock: the key is not ready, nothing is read or tried, nothing scheduled when the keyboard hides
        sealer.ready = false
        sealer.unavailable = true
        s.forgetTaughtWord("it", "zorblatto")
        s.saveNow()
        s.saveInBackground()
        scheduler.runAll()
        assertEquals(0, reads)
        // the key ready but the file does not open: tried once, then not again before the pause is over
        sealer.ready = true
        sealer.unavailable = false
        sealer.openUnavailable = true
        s.saveNow()
        assertEquals(1, reads)
        s.saveNow()
        s.saveInBackground()
        scheduler.runAll()
        assertEquals(1, reads, "waits for the pause")
        sealer.openUnavailable = false
        now += UserDictionaryStore.RETRY_MAX_MS
        s.saveNow()
        assertEquals(2, reads)
        assertFalse(s.isRead("it"))
        val it = readAgain(sealer)
        assertFalse(it.isLearnedWord("zorblatto"))
        assertTrue(("cioa" to "ciao") in it.correctionPairs())
    }

    @Test
    fun theNoteSurvivesARelease() {
        val sealer = FakeSealer()
        earlierSession(sealer)
        val scheduler = ManualScheduler()
        val s = UserDictionaryStore(dir, scheduler, 30_000L, sealer = sealer)
        sealer.ready = false
        sealer.unavailable = true
        s.forgetTaughtWord("it", "zorblatto")
        s.release() // the save cannot open the file
        scheduler.runQueued()
        // unlocked, the keyboard back: the first read drops the word
        sealer.ready = true
        sealer.unavailable = false
        assertFalse(s.dictionary("it").isLearnedWord("zorblatto"))
    }

    @Test
    fun aFirstReadThatOverlapsTheSavesWriteBackReadsAgain() {
        earlierSession()
        val reading = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val reader = java.util.concurrent.atomic.AtomicReference<Thread>()
        var held = false
        val s = UserDictionaryStore(dir, ManualScheduler(), 30_000L, readBytes = { f ->
            val bytes = f.readBytes() // the old file, with the word
            if (Thread.currentThread() === reader.get() && !held && f.name.contains("_it.")) {
                held = true
                reading.countDown()
                goOn.await(10, TimeUnit.SECONDS)
            }
            bytes
        })
        s.forgetTaughtWord("it", "zorblatto")
        var result: Boolean? = null
        val t = Thread { result = s.dictionary("it").isLearnedWord("zorblatto") }
        reader.set(t)
        t.start()
        assertTrue(reading.await(10, TimeUnit.SECONDS))
        // meanwhile the save writes the file back without the word, and its note goes
        s.saveNow()
        goOn.countDown()
        t.join(10_000)
        assertEquals(false, result, "the old file read before the write back does not bring the word back")
        assertFalse(s.dictionary("it").isLearnedWord("zorblatto"))
    }

    @Test
    fun withNothingNotedNothingIsReadOrWritten() {
        earlierSession()
        val before = File(dir, "userdict_it.txt").readBytes()
        var reads = 0
        val s = UserDictionaryStore(dir, ManualScheduler(), 30_000L, readBytes = { f ->
            if (f.name.contains("_it.")) reads++
            f.readBytes()
        })
        s.saveNow()
        assertEquals(0, reads)
        assertTrue(before.contentEquals(File(dir, "userdict_it.txt").readBytes()))
    }
}
