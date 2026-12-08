package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.LearnedDataUnavailable
import io.github.namanwtf.kaon.vault.SealedFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The learned words on the disk encrypted ([io.github.namanwtf.kaon.vault.Sealer]), and the move from the plain files of 0.1.8. */
class SealedUserDictionaryStoreTest {
    private val dir = PredictionTestSupport.tempDir()
    private val scheduler = ManualScheduler()
    private val sealer = FakeSealer()
    private val store = UserDictionaryStore(dir, scheduler, 30_000L, sealer = sealer)

    private fun learn(s: UserDictionaryStore, lang: String, vararg words: String) {
        val d = s.dictionary(lang)
        for (w in words) d.learnPick(w, false)
        s.changed(lang)
    }

    private fun sealedFile(lang: String = "en") = File(dir, "userdict_$lang.sealed")
    private fun plainFile(lang: String = "en") = File(dir, "userdict_$lang.txt")

    /** What 0.1.8 left on the disk: a plain file written by the store without a sealer. */
    private fun oldPlainFile(lang: String, vararg words: String) {
        val old = UserDictionaryStore(dir, ManualScheduler(), 30_000L)
        learn(old, lang, *words)
        old.saveNow()
        assertTrue(plainFile(lang).isFile)
    }

    private fun reopened(s: FakeSealer = sealer, sch: ManualScheduler = ManualScheduler()) = UserDictionaryStore(dir, sch, 30_000L, sealer = s)

    /** A language no longer enabled is never read by the keyboard: its plain file of 0.1.8 is sealed all the same, at the start. */
    @Test
    fun everyPlainFileIsSealedOnceInTheBackgroundWhenTheStoreStarts() {
        oldPlainFile("fr", "bonjourno")
        oldPlainFile("de", "wunderbarr")
        val jobs = ArrayList<Runnable>()
        val s = reopened()
        s.migratePlainFiles { jobs += it }
        s.migratePlainFiles { jobs += it }
        assertEquals(1, jobs.size, "once, in the background")
        assertTrue(plainFile("fr").isFile, "nothing on the calling thread")
        jobs.single().run()
        for (lang in listOf("fr", "de")) {
            assertFalse(plainFile(lang).exists(), "the plain file of $lang is gone")
            assertTrue(SealedFormat.isSealed(sealedFile(lang).readBytes()))
        }
        assertEquals(listOf("bonjourno"), reopened().dictionary("fr").learnedWords())
        assertEquals(listOf("wunderbarr"), reopened().dictionary("de").learnedWords())
    }

    @Test
    fun aPlainFileIsKeptWhenItsSealedCopyCannotBeWrittenOrItsSealedFileIsHeld() {
        // German has a sealed file already, which cannot be opened now: held, so nothing of German is written
        learn(store, "de", "wunderbarr")
        store.saveNow()
        oldPlainFile("de", "kartoffell")
        val failing = FakeSealer().also { it.openUnavailable = true }
        val jobs = ArrayList<Runnable>()
        val s = reopened(failing)
        s.migratePlainFiles { jobs += it }
        jobs.single().run()
        assertTrue(plainFile("de").isFile, "held: the plain file stays")
        // French: the key cannot seal now, so the plain file stays until it can
        oldPlainFile("fr", "bonjourno")
        val noKey = FakeSealer().also { it.unavailable = true }
        val jobs2 = ArrayList<Runnable>()
        UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = noKey).migratePlainFiles { jobs2 += it }
        jobs2.single().run()
        assertTrue(plainFile("fr").isFile, "not sealed: the plain file stays")
    }

    @Test
    fun learnedWordsAreWrittenEncryptedAndNeverInPlainText() {
        learn(store, "en", "zorblax", "quibble")
        scheduler.runAll()
        assertTrue(sealedFile().isFile)
        assertFalse(plainFile().exists())
        val bytes = sealedFile().readBytes()
        assertTrue(SealedFormat.isSealed(bytes))
        val raw = String(bytes, Charsets.ISO_8859_1)
        assertFalse("zorblax" in raw || "quibble" in raw || "KAON-USERDICT" in raw)
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords())
        assertEquals(emptyList(), dir.listFiles()!!.filter { it.name.endsWith(".tmp") })
    }

    @Test
    fun theVaultKnowsWhatEachLearnedFileIsSealedFor() {
        learn(store, "en", "zorblax")
        learn(store, "pt-BR", "quibble")
        store.saveNow()
        for (lang in listOf("en", "pt-BR")) {
            val f = sealedFile(lang)
            sealer.open(f.readBytes(), io.github.namanwtf.kaon.vault.Vault.labelOf(f)!!) // opens: the label is the one used
        }
        val personal = File(dir, io.github.namanwtf.kaon.personal.PersonalDetailsStore.FILE_NAME)
        assertEquals(io.github.namanwtf.kaon.personal.PersonalDetailsStore.LABEL, io.github.namanwtf.kaon.vault.Vault.labelOf(personal))
        assertNull(io.github.namanwtf.kaon.vault.Vault.labelOf(File(dir, "vault.key.old")))
        assertNull(io.github.namanwtf.kaon.vault.Vault.labelOf(plainFile()))
    }

    @Test
    fun theSaveIsStillDebouncedWithOneEncryptionPerSave() {
        repeat(20) { learn(store, "en", "word" + "abcdefghijklmnopqrst"[it]) }
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(0, sealer.seals, "nothing encrypted before the delay")
        scheduler.runAll()
        assertEquals(1, sealer.seals)
        store.saveNow()
        assertEquals(1, sealer.seals, "nothing changed: nothing written")
    }

    @Test
    fun thePlainFileOf018IsMovedIntoTheEncryptedOneWithNothingLost() {
        oldPlainFile("en", "zorblax", "quibble")
        val s = reopened(sch = scheduler)
        assertEquals(listOf("quibble", "zorblax"), s.dictionary("en").learnedWords())
        assertEquals(listOf("en"), s.languages())
        assertEquals(1, scheduler.scheduled.size, "the move is written by the usual delayed save")
        assertTrue(plainFile().isFile, "the plain file stays until the encrypted one is written")
        scheduler.runAll()
        assertTrue(sealedFile().isFile)
        assertFalse(plainFile().exists(), "then the plain copy is deleted")
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aPlainFileNextToAnEncryptedOneIsMergedNotDropped() {
        learn(store, "en", "zorblax")
        store.saveNow()
        // a plain file of the same language left behind (for instance a move that was interrupted)
        val old = UserDictionaryStore(dir, ManualScheduler(), 30_000L)
        learn(old, "en", "flurbel")
        old.saveNow()
        val s = reopened(sch = scheduler)
        assertEquals(listOf("flurbel", "zorblax"), s.dictionary("en").learnedWords())
        scheduler.runAll()
        assertFalse(plainFile().exists())
        assertEquals(listOf("flurbel", "zorblax"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aLostKeyStartsFreshOnceAndNeverCrashesOrLoops() {
        learn(store, "en", "zorblax")
        store.saveNow()
        val other = FakeSealer().apply { loseKey() }
        val sch = ManualScheduler()
        val s = reopened(other, sch)
        assertEquals(emptyList(), s.dictionary("en").learnedWords())
        assertEquals(1, sch.scheduled.size, "the file that never opens again is replaced once")
        sch.runAll()
        assertEquals(1, other.seals)
        assertEquals(0, sch.scheduled.size)
        learn(s, "en", "fresh")
        s.saveNow()
        assertEquals(listOf("fresh"), reopened(other).dictionary("en").learnedWords())
    }

    @Test
    fun aDamagedFileStartsFresh() {
        learn(store, "en", "zorblax")
        store.saveNow()
        val bytes = sealedFile().readBytes()
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 0x40).toByte()
        sealedFile().writeBytes(bytes)
        assertEquals(emptyList(), reopened().dictionary("en").learnedWords())
        sealedFile().writeBytes("not sealed at all".toByteArray())
        assertEquals(emptyList(), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aKeystoreThatFailsNowLeavesTheFileAloneAndItIsReadLater() {
        learn(store, "en", "zorblax")
        store.saveNow()
        val before = sealedFile().readBytes()
        val failing = FakeSealer().apply { unavailable = true }
        val sch = ManualScheduler()
        val s = reopened(failing, sch)
        assertEquals(emptyList(), s.dictionary("en").learnedWords(), "nothing to show for now")
        learn(s, "en", "meanwhile")
        sch.runAll()
        s.saveNow()
        assertTrue(before.contentEquals(sealedFile().readBytes()), "the file it could not open is never overwritten")
        assertEquals(listOf("zorblax"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aKeystoreThatFailsWhileSavingKeepsTheChangeForTheNextSave() {
        learn(store, "en", "zorblax")
        sealer.unavailable = true
        scheduler.runAll()
        assertFalse(sealedFile().exists())
        sealer.unavailable = false
        learn(store, "en", "quibble")
        store.saveNow()
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aKeystoreThatFailsWhileMovingKeepsThePlainFile() {
        oldPlainFile("en", "zorblax")
        sealer.unavailable = true
        val s = reopened(sch = scheduler)
        assertEquals(listOf("zorblax"), s.dictionary("en").learnedWords())
        scheduler.runAll()
        assertTrue(plainFile().isFile, "not deleted while the encrypted copy could not be written")
        sealer.unavailable = false
        s.saveNow()
        assertFalse(plainFile().exists())
        assertEquals(listOf("zorblax"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun clearAllDeletesTheEncryptedAndThePlainFiles() {
        learn(store, "en", "zorblax")
        store.saveNow()
        oldPlainFile("de", "flurbel")
        store.clearAll()
        assertFalse(sealedFile().exists())
        assertFalse(plainFile("de").exists())
        assertEquals(0, reopened().learnedWordCount())
    }

    @Test
    fun aFileOfOneLanguageCopiedOverAnotherDoesNotOpen() {
        learn(store, "en", "zorblax")
        store.saveNow()
        sealedFile().copyTo(sealedFile("de"))
        assertEquals(emptyList(), reopened().dictionary("de").learnedWords())
    }

    @Test
    fun theExportStaysPlainAndTheImportWorks() {
        learn(store, "en", "zorblax")
        val out = ByteArrayOutputStream()
        store.exportTo(out)
        val exported = out.toByteArray()
        assertTrue("zorblax" in String(exported, Charsets.ISO_8859_1), "the user's own backup file is readable")
        val other = UserDictionaryStore(PredictionTestSupport.tempDir(), ManualScheduler(), 30_000L, sealer = FakeSealer())
        assertEquals(1, other.importFrom(ByteArrayInputStream(exported)))
        assertEquals(listOf("zorblax"), other.dictionary("en").learnedWords())
    }

    /** A store whose "en" could not be opened now (the Keystore failed while reading it), while "de" opened. */
    private fun withEnglishHeld(): UserDictionaryStore {
        learn(store, "en", "zorblax")
        learn(store, "de", "flurbel")
        store.saveNow()
        val flaky = FakeSealer()
        val s = reopened(flaky)
        s.dictionary("de")
        flaky.ready = false // the Keystore fails: the key is not in memory
        flaky.unavailable = true
        s.dictionary("en")
        flaky.unavailable = false
        flaky.ready = false // the Keystore still cannot give the key: not tried again yet
        assertEquals(setOf("en"), s.heldLanguages())
        return s
    }

    /** "en" saved with two words, then a store whose sealer fails while reading it: "en" is held. */
    private fun heldStore(flaky: FakeSealer, sch: ManualScheduler): UserDictionaryStore {
        learn(store, "en", "zorblax", "quibble")
        store.saveNow()
        val s = reopened(flaky, sch)
        flaky.ready = false // the Keystore fails: the key is not in memory
        flaky.unavailable = true
        assertEquals(emptyList(), s.dictionary("en").learnedWords())
        flaky.unavailable = false
        assertEquals(setOf("en"), s.heldLanguages())
        return s
    }

    @Test
    fun aHeldLanguageIsReadAgainOnceTheKeyIsReadyAndMergedWithWhatWasLearnedMeanwhile() {
        val flaky = FakeSealer()
        val sch = ManualScheduler()
        val s = heldStore(flaky, sch)
        val d = s.dictionary("en") // the instance the engine holds
        d.learnPick("wibble", false)
        s.changed("en")
        assertFalse(s.forgetLearnedWord("en", "zorblax"), "not in memory yet, but noted")
        sch.runAll()
        s.saveNow()
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords(), "the held file is left alone")
        flaky.ready = true // the Keystore answered: the key is in memory now
        assertEquals(listOf("quibble", "wibble"), s.dictionary("en").learnedWords(), "read again, without a new process")
        assertTrue(s.dictionary("en") === d, "merged into the dictionary already given out")
        assertEquals(emptySet(), s.heldLanguages())
        sch.runAll()
        assertEquals(listOf("quibble", "wibble"), reopened().dictionary("en").learnedWords(), "learned meanwhile, saved; removed meanwhile, gone")
    }

    @Test
    fun yourCorrectionsRemovedWhileTheFileIsHeldDoNotComeBackWhenItIsRead() {
        val d0 = store.dictionary("en")
        repeat(2) { d0.learnCorrection("teh", "the") }
        repeat(2) { d0.learnCorrection("adn", "and") }
        repeat(2) { d0.learnCorrection("nad", "and") }
        val flaky = FakeSealer()
        val sch = ManualScheduler()
        val s = heldStore(flaky, sch)
        assertFalse(s.forgetLearnedWord("en", "teh", fixedTo = "the"), "not in memory yet, but noted")
        assertFalse(s.forgetCorrectionsTo("en", "and"), "holding the corrected word: noted too")
        flaky.ready = true
        assertEquals(emptyList(), s.dictionary("en").correctionPairs(), "removed meanwhile: not merged back")
        assertEquals(listOf("quibble", "zorblax"), s.dictionary("en").learnedWords(), "the words stay")
    }

    @Test
    fun theKeyboardRetriesHeldLanguagesInTheBackgroundWhenAFieldStarts() {
        val flaky = FakeSealer()
        val sch = ManualScheduler()
        val s = heldStore(flaky, sch)
        s.retryHeld()
        assertEquals(0, sch.scheduled.size + sch.pending(), "nothing tried while the key is not ready")
        flaky.ready = true
        val opens = flaky.opens
        s.retryHeld()
        assertEquals(opens, flaky.opens, "not read on the calling (main) thread")
        sch.runAll()
        assertEquals(emptySet(), s.heldLanguages())
        assertEquals(listOf("quibble", "zorblax"), s.dictionaryNow("en").learnedWords())
        val before = sch.pending()
        s.retryHeld()
        assertEquals(before, sch.pending(), "nothing held: nothing to do")
    }

    @Test
    fun aWordRemovedAndThenLearnedAgainBeforeTheFileIsReadIsKept() {
        learn(store, "en", "zorblax", "quibble")
        store.saveNow()
        val sch = ManualScheduler()
        val s = reopened(FakeSealer(), sch)
        val d = s.dictionaryNow("en")
        d.forget("zorblax")
        s.noteRemoved("en", "zorblax") // removed while the file was not read yet
        d.learnPick("zorblax", false) // then typed again
        s.changed("en")
        sch.runAll()
        assertEquals(listOf("quibble", "zorblax"), d.learnedWords(), "learned again after the removal: kept")
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords())
        val other = reopened(FakeSealer(), ManualScheduler())
        val e = other.dictionaryNow("en")
        e.forget("quibble")
        other.noteRemoved("en", "quibble") // removed and not learned again: still removed by the merge
        other.dictionary("en")
        assertEquals(listOf("zorblax"), e.learnedWords())
    }

    @Test
    fun aHeldFileThatKeepsFailingIsNotReadAgainAtEveryFieldStart() {
        learn(store, "en", "zorblax")
        store.saveNow()
        var t = 1_000_000L
        var failing = true
        var reads = 0
        val sch = ManualScheduler()
        val s = UserDictionaryStore(dir, sch, 30_000L, sealer = FakeSealer(), readBytes = { f ->
            reads++
            if (failing) throw java.io.IOException("busy") else f.readBytes()
        }, nowMs = { t })
        s.dictionary("en")
        assertEquals(setOf("en"), s.heldLanguages())
        assertEquals(1, reads)
        repeat(10) {
            s.retryHeld() // a field starts
            sch.runAll()
        }
        assertEquals(1, reads, "not read again within the pause")
        t += UserDictionaryStore.RETRY_MIN_MS
        s.retryHeld()
        sch.runAll()
        assertEquals(2, reads)
        t += UserDictionaryStore.RETRY_MIN_MS
        s.retryHeld()
        sch.runAll()
        assertEquals(2, reads, "the pause doubled")
        t += UserDictionaryStore.RETRY_MIN_MS
        failing = false
        s.retryHeld()
        sch.runAll()
        assertEquals(3, reads)
        assertEquals(emptySet(), s.heldLanguages())
        assertEquals(listOf("zorblax"), s.dictionaryNow("en").learnedWords())
    }

    @Test
    fun theMainThreadNeverReadsAFileAndWhatItLearnsFirstIsKept() {
        learn(store, "en", "zorblax", "quibble")
        store.saveNow()
        val sealer2 = FakeSealer()
        val sch = ManualScheduler()
        val s = reopened(sealer2, sch)
        val d = s.dictionaryNow("en")
        assertEquals(0, sealer2.opens, "nothing read (or decrypted) on the main thread")
        assertEquals(emptyList(), d.learnedWords())
        d.learnPick("wibble", false)
        s.changed("en")
        d.forget("zorblax")
        s.noteRemoved("en", "zorblax")
        s.saveNow()
        assertEquals(listOf("quibble", "zorblax"), reopened().dictionary("en").learnedWords(), "not written before it was read")
        sch.runAll() // the background read, then the save
        assertEquals(1, sealer2.opens)
        assertTrue(s.dictionaryNow("en") === d)
        assertEquals(listOf("quibble", "wibble"), d.learnedWords())
        s.saveNow()
        assertEquals(listOf("quibble", "wibble"), reopened().dictionary("en").learnedWords())
    }

    @Test
    fun aHeldLanguageIsNotShownAsEmptyInTheCountOrTheList() {
        val s = withEnglishHeld()
        assertFailsWith<LearnedDataUnavailable> { s.learnedWordCount() }
        assertFailsWith<LearnedDataUnavailable> { s.learnedWordList() }
        val settings = SettingsLearnedDataActions(KaonLearnedDataActions(s))
        assertNull(settings.learnedWords(), "the list says it cannot be read, not that nothing was learned")
        assertNull(settings.learnedWordCount())
    }

    @Test
    fun exportFailsClearlyAndWritesNothingWhenALanguageIsHeld() {
        val s = withEnglishHeld()
        val out = ByteArrayOutputStream()
        assertFailsWith<LearnedDataUnavailable> { s.exportTo(out) }
        assertEquals(0, out.size(), "no backup that looks whole but lacks a language")
        val settings = SettingsLearnedDataActions(KaonLearnedDataActions(s))
        assertEquals(DataActionResult.Unavailable, settings.export(ByteArrayOutputStream()))
    }

    @Test
    fun importFailsClearlyAndDropsNothingSilentlyWhenALanguageIsHeld() {
        val backup = UserDictionaryStore(PredictionTestSupport.tempDir(), ManualScheduler(), 30_000L).let { b ->
            learn(b, "en", "quibble")
            ByteArrayOutputStream().also { b.exportTo(it) }.toByteArray()
        }
        val s = withEnglishHeld()
        assertFailsWith<LearnedDataUnavailable> { s.importFrom(ByteArrayInputStream(backup)) }
        assertFailsWith<LearnedDataUnavailable> { s.importFrom(ByteArrayInputStream("wibble\nwobble\n".toByteArray())) }
        assertEquals(emptyList(), s.dictionary("en").learnedWords(), "nothing merged into what could never be saved")
        val settings = SettingsLearnedDataActions(KaonLearnedDataActions(s))
        assertEquals(DataActionResult.Unavailable, settings.import(ByteArrayInputStream(backup)))
        s.saveNow()
        assertEquals(listOf("zorblax"), reopened().dictionary("en").learnedWords(), "the file is left as it was")
    }

    @Test
    fun withNothingHeldExportAndImportWorkAsBefore() {
        learn(store, "en", "zorblax")
        assertEquals(emptySet(), store.heldLanguages())
        val out = ByteArrayOutputStream()
        store.exportTo(out)
        assertTrue(out.size() > 0)
        assertEquals(1, store.importFrom(ByteArrayInputStream("quibble\n".toByteArray())))
    }
}
