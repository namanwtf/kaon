package io.github.namanwtf.kaon.shortcuts

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.LearnedDataUnavailable
import io.github.namanwtf.kaon.vault.SealedFile
import io.github.namanwtf.kaon.vault.SealedFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The sealed file of the user's own words and shortcuts: read in the background, written at once, never written over when held. */
class OwnWordsStoreTest {
    private val dir = PredictionTestSupport.tempDir()
    private val sealer = FakeSealer()

    private fun store(s: FakeSealer = sealer, scheduler: ManualScheduler = ManualScheduler()): Pair<OwnWordsStore, ManualScheduler> {
        val sealed = SealedFile(s, OwnWordsStore.LABEL, OwnWords.HEADER)
        return OwnWordsStore(dir, readBytes = sealed::read, writeBytes = sealed::write, deleted = sealed::deleted, scheduler = scheduler) to scheduler
    }

    private val omw = TextShortcut("omw", "On my way!")
    private val file get() = File(dir, OwnWordsStore.FILE_NAME)

    @Test
    fun aChangeIsWrittenSealedAtOnceAndReadBackByAnotherStore() {
        val (s, _) = store()
        s.update { it.withShortcut(omw).withWord(OwnWord("Zorblax")) }
        assertTrue(file.isFile)
        val raw = file.readBytes()
        assertTrue(SealedFormat.isSealed(raw), "kept encrypted")
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("On my way"), "nothing readable in the file")
        val (again, sch) = store()
        assertEquals(OwnWords.EMPTY, again.now(), "the keyboard never waits for the file")
        sch.runAll()
        assertEquals(listOf(omw), again.now().shortcuts)
        assertEquals(listOf(OwnWord("Zorblax")), again.read().words)
    }

    @Test
    fun theKeyboardIsToldWhenTheyAreReadOrChanged() {
        val (s, sch) = store()
        var told = 0
        s.listeners += Runnable { told++ }
        s.now()
        sch.runAll()
        assertEquals(1, told)
        s.update { it.withShortcut(omw) }
        assertEquals(2, told)
        assertEquals(listOf(omw), s.now().shortcuts)
        s.update { it } // no change: nothing written, nobody told
        assertEquals(2, told)
    }

    @Test
    fun removingTheLastOneDeletesTheFile() {
        val (s, _) = store()
        s.update { it.withShortcut(omw) }
        s.update { it.withoutShortcut(omw) }
        assertFalse(file.exists())
        s.update { it.withWord(OwnWord("Kaon")) }
        s.clear()
        assertFalse(file.exists())
        assertEquals(OwnWords.EMPTY, s.read())
    }

    @Test
    fun aFileThatCannotBeOpenedNowIsHeldAndNeverWrittenOver() {
        val (s, _) = store()
        s.update { it.withShortcut(omw) }
        val before = file.readBytes()
        val failing = FakeSealer().also { it.openUnavailable = true }
        val (held, sch) = store(s = failing)
        held.now()
        sch.runAll()
        assertEquals(OwnWords.EMPTY, held.now(), "the keyboard has none of it while held")
        assertFailsWith<LearnedDataUnavailable> { held.read() }
        assertFailsWith<LearnedDataUnavailable> { held.update { it.withWord(OwnWord("Kaon")) } }
        assertTrue(before.contentEquals(file.readBytes()), "not written over")
    }

    @Test
    fun aFileThatCanNeverBeOpenedAgainIsKeptUntilTheUserDeletesIt() {
        val (s, _) = store()
        s.update { it.withShortcut(omw) }
        val before = file.readBytes()
        val lost = FakeSealer().also { it.loseKey() }
        val (fresh, sch) = store(s = lost)
        fresh.now()
        sch.runAll()
        assertEquals(OwnWords.EMPTY, fresh.now(), "the keyboard has none of it")
        assertTrue(fresh.isUnreadable)
        assertFailsWith<OwnWordsUnreadable> { fresh.read() }
        assertFailsWith<OwnWordsUnreadable> { fresh.update { it.withWord(OwnWord("Kaon")) } }
        assertTrue(before.contentEquals(file.readBytes()), "never written over by an add")
        // "Delete all" is the way out
        fresh.clear()
        assertFalse(fresh.isUnreadable)
        assertFalse(file.exists())
        fresh.update { it.withWord(OwnWord("Kaon")) }
        assertEquals(listOf(OwnWord("Kaon")), fresh.read().words)
    }

    @Test
    fun aFileOfANewerFormatIsKeptUntilTheUserDeletesIt() {
        // sealed properly, but its own header is not one this version knows
        val newer = SealedFile(sealer, OwnWordsStore.LABEL, "KAON-OWN 2")
        newer.write(file, "KAON-OWN 2\nX\tsomething new\n".toByteArray())
        val before = file.readBytes()
        val (s, _) = store()
        assertFailsWith<OwnWordsUnreadable> { s.read() }
        assertFailsWith<OwnWordsUnreadable> { s.update { it.withShortcut(omw) } }
        assertTrue(before.contentEquals(file.readBytes()), "never written over by an add")
    }

    /** A store whose reads, on the background thread, stop after reading the file until [release] is opened. */
    private class SlowRead(sealed: SealedFile) {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        @Volatile var slow = true
        val read: (File) -> ByteArray = { f ->
            val b = sealed.read(f)
            if (slow && Thread.currentThread().name == "own-read") {
                slow = false
                entered.countDown()
                release.await()
            }
            b
        }
    }

    private fun raceStore(): Triple<OwnWordsStore, SlowRead, Thread> {
        val sealed = SealedFile(sealer, OwnWordsStore.LABEL, OwnWords.HEADER)
        val slow = SlowRead(sealed)
        val sch = ManualScheduler()
        val s = OwnWordsStore(dir, readBytes = slow.read, writeBytes = sealed::write, deleted = sealed::deleted, scheduler = sch)
        s.prepare() // the keyboard starts: the read is queued
        val t = Thread({ sch.runAll() }, "own-read")
        t.start()
        assertTrue(slow.entered.await(10, java.util.concurrent.TimeUnit.SECONDS), "the background read started")
        return Triple(s, slow, t)
    }

    @Test
    fun aBackgroundReadThatStartedBeforeAnEditDoesNotUndoIt() {
        store().first.update { it.withShortcut(omw) }
        val (s, slow, t) = raceStore()
        // the background read holds the old file; meanwhile the settings add a word
        val brb = TextShortcut("brb", "Be right back")
        s.update { it.withShortcut(brb) }
        slow.release.countDown()
        t.join(10_000)
        assertEquals(listOf(omw, brb), s.now().shortcuts, "the edit stays")
        assertEquals(listOf(omw, brb), s.read().shortcuts)
    }

    @Test
    fun aBackgroundReadThatStartedBeforeDeleteAllDoesNotBringItBack() {
        store().first.update { it.withShortcut(omw).withWord(OwnWord("Kaon")) }
        val (s, slow, t) = raceStore()
        s.clear()
        slow.release.countDown()
        t.join(10_000)
        assertEquals(OwnWords.EMPTY, s.now(), "what the user deleted stays deleted")
        assertEquals(OwnWords.EMPTY, s.read())
        assertFalse(file.exists())
    }

    @Test
    fun theFileIsBoundToItsOwnLabel() {
        val (s, _) = store()
        s.update { it.withShortcut(omw) }
        // the same bytes opened as another learned file (another label) do not open: it cannot be swapped for one
        val other = SealedFile(sealer, "personal", OwnWords.HEADER)
        assertFailsWith<java.io.IOException> { other.read(file) }
    }
}
