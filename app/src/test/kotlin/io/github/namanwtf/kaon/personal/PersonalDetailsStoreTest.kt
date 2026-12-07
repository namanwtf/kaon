package io.github.namanwtf.kaon.personal

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.personal.PersonalKind.EMAIL
import io.github.namanwtf.kaon.personal.PersonalKind.PHONE
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.SealedFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonalDetailsStoreTest {
    private val dir = PredictionTestSupport.tempDir()
    private val scheduler = ManualScheduler()
    private val sealer = FakeSealer()
    private val day = 20_000L
    private val store = PersonalDetailsStore(dir, sealer, scheduler, 30_000L) { day }
    private val file = File(dir, "personal.sealed")

    private fun reopened(s: FakeSealer = sealer, sch: ManualScheduler = ManualScheduler()) = PersonalDetailsStore(dir, s, sch, 30_000L) { day }

    private fun learnAndSave(value: String = "naman@example.com") {
        store.prepare()
        scheduler.runAll()
        repeat(2) { store.observe(EMAIL, value) }
        scheduler.runAll()
    }

    @Test
    fun theFileIsReadInTheBackgroundAndNothingIsOfferedBeforeThat() {
        learnAndSave()
        val sch = ManualScheduler()
        val s = reopened(sch = sch)
        var ready = 0
        s.onReady = Runnable { ready++ }
        assertEquals(emptyList(), s.offers(EMAIL, "", 2), "not read yet: nothing, and no wait")
        assertEquals(0, ready)
        sch.runAll()
        assertEquals(1, ready)
        assertEquals(listOf("naman@example.com"), s.offers(EMAIL, "", 2))
    }

    @Test
    fun learnedValuesAreWrittenEncryptedOnceAfterTheDelay() {
        store.prepare()
        scheduler.runAll()
        repeat(2) { store.observe(EMAIL, "naman@example.com") }
        store.observe(PHONE, "+91 98765 43210")
        store.observe(PHONE, "+91 98765 43210")
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(30_000L, scheduler.scheduled[0].first)
        assertFalse(file.exists())
        scheduler.runAll()
        assertEquals(1, sealer.seals)
        val bytes = file.readBytes()
        assertTrue(SealedFormat.isSealed(bytes))
        val raw = String(bytes, Charsets.ISO_8859_1)
        assertFalse("naman" in raw || "98765" in raw || "KAON-PERSONAL" in raw)
        assertEquals(2, reopened().count())
        assertEquals(listOf("personal.sealed"), dir.list()!!.toList())
    }

    @Test
    fun aValueSeenOnceNeverReachesTheDisk() {
        store.prepare()
        scheduler.runAll()
        store.observe(EMAIL, "once@example.com")
        scheduler.runAll()
        assertFalse(file.exists())
        assertEquals(0, sealer.seals)
    }

    @Test
    fun whatIsCommittedBeforeTheFileIsReadIsNotLost() {
        learnAndSave()
        val sch = ManualScheduler()
        val s = reopened(sch = sch)
        s.observe(EMAIL, "naman@example.com") // a use before the read finished
        s.observe(PHONE, "+91 98765 43210")
        s.observe(PHONE, "+91 98765 43210")
        sch.runAll()
        assertEquals(3, s.all().first { it.kind == EMAIL }.uses)
        assertEquals(listOf("+91 98765 43210"), s.offers(PHONE, "", 2))
    }

    @Test
    fun aLostKeyStartsFreshAndReplacesTheFileOnce() {
        learnAndSave()
        val other = FakeSealer().apply { loseKey() }
        val sch = ManualScheduler()
        val s = reopened(other, sch)
        assertEquals(0, s.count())
        assertEquals(1, sch.scheduled.size)
        sch.runAll()
        assertEquals(1, other.seals)
        assertEquals(0, reopened(other).count())
        assertEquals(0, sch.scheduled.size, "no loop")
    }

    @Test
    fun aDamagedFileStartsFresh() {
        learnAndSave()
        file.writeBytes("garbage".toByteArray())
        assertEquals(0, reopened().count())
    }

    @Test
    fun aKeystoreThatFailsNowNeverOverwritesTheFile() {
        learnAndSave()
        val before = file.readBytes()
        val failing = FakeSealer().apply { unavailable = true }
        val sch = ManualScheduler()
        val s = reopened(failing, sch)
        assertEquals(0, s.count())
        repeat(2) { s.observe(EMAIL, "other@example.com") }
        sch.runAll()
        s.saveNow()
        s.saveInBackground()
        sch.runAll()
        assertTrue(before.contentEquals(file.readBytes()))
        assertEquals(1, reopened().count())
    }

    @Test
    fun aKeystoreThatFailsWhileSavingKeepsTheChange() {
        store.prepare()
        scheduler.runAll()
        sealer.unavailable = true
        repeat(2) { store.observe(EMAIL, "naman@example.com") }
        scheduler.runAll()
        assertFalse(file.exists())
        sealer.unavailable = false
        store.saveNow()
        assertEquals(1, reopened().count())
    }

    @Test
    fun forgetRemovesOneAndIsSaved() {
        learnAndSave("naman@example.com")
        repeat(2) { store.observe(EMAIL, "work@example.com") }
        store.saveNow()
        assertTrue(store.forget(EMAIL, "NAMAN@example.com"))
        store.saveNow()
        assertEquals(listOf("work@example.com"), reopened().all().map { it.value })
    }

    @Test
    fun clearDeletesTheFileAndEverythingInMemory() {
        learnAndSave()
        store.observe(PHONE, "+91 98765 43210")
        store.clear()
        assertFalse(file.exists())
        assertEquals(0, store.count())
        store.observe(PHONE, "+91 98765 43210") // its first time again: what was seen once went too
        assertEquals(0, store.count())
        scheduler.runAll()
        assertFalse(file.exists())
    }

    @Test
    fun dropPendingForgetsWhatWasSeenOnce() {
        store.prepare()
        scheduler.runAll()
        store.observe(EMAIL, "naman@example.com")
        store.dropPending()
        store.observe(EMAIL, "naman@example.com")
        assertEquals(0, store.count())
    }

    @Test
    fun hidingTheKeyboardSavesInTheBackground() {
        store.prepare()
        scheduler.runAll()
        repeat(2) { store.observe(EMAIL, "naman@example.com") }
        store.saveInBackground()
        assertEquals(0, scheduler.scheduled.size, "the delayed save is replaced")
        scheduler.runAll()
        assertTrue(file.isFile)
    }

    @Test
    fun releaseSavesThenLetsGoAndReadsAgainLater() {
        learnAndSave()
        repeat(1) { store.observe(EMAIL, "naman@example.com") }
        store.release()
        scheduler.runAll()
        assertEquals(1, scheduler.shutdowns)
        assertEquals(3, reopened().all().single().uses)
        assertEquals(3, store.all().single().uses)
    }
}
