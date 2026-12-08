package io.github.namanwtf.kaon.keyboard.touch

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.SealedFile
import io.github.namanwtf.kaon.vault.SealedFormat
import io.github.namanwtf.kaon.vault.Vault
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Learn how you type" kept encrypted: the keyboard's [TouchModelStore] reads and writes its file through a [SealedFile] (label
 * "touch"), as [TouchModelStore.get] builds it. A plain file of the test builds before is read and stored sealed; one that cannot
 * be opened now is never written over, while the keys keep learning in memory; a reset may write it again.
 */
class TouchModelStoreSealedTest {
    private val dir = PredictionTestSupport.tempDir()
    private val file = File(dir, TouchModelStore.FILE_NAME)
    private val sealer = FakeSealer()

    private fun store(s: FakeSealer = sealer): TouchModelStore {
        val sealed = SealedFile(s, TouchModelStore.LABEL, TouchModel.HEADER)
        return TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), readBytes = sealed::read, writeBytes = sealed::write, deleted = sealed::deleted)
    }

    private fun TouchModelStore.learnSome(profile: String, n: Int = 30) {
        val p = model.profile(profile)
        for (c in "asdfghjkl") repeat(n) { model.learn(p, c.toString(), 0.1f, -0.2f) }
        changed()
    }

    private fun plain(): ByteArray {
        val m = TouchModel { 20000L }
        val p = m.profile("en_qwerty|full.00000001|w411")
        for (c in "qwerty") repeat(12) { m.learn(p, c.toString(), -0.15f, 0.25f) }
        return m.serialize()
    }

    @Test
    fun theModelGoesToDiskSealedAndComesBack() {
        val s = store()
        s.loadNow()
        s.learnSome("en_qwerty|split-repeat.1a2b3c4d|w840")
        s.saveNow()
        val bytes = file.readBytes()
        assertTrue(SealedFormat.isSealed(bytes))
        assertFalse(TouchModel.HEADER in String(bytes, Charsets.ISO_8859_1), "nothing of the format shows")
        assertFalse("en_qwerty" in String(bytes, Charsets.ISO_8859_1), "not even the profile names")
        assertEquals(listOf(TouchModelStore.FILE_NAME), dir.list()!!.toList(), "no temporary file is left")

        val again = store()
        assertEquals(TouchModelStore.Summary(1, 9L * 30), again.summary())
        assertEquals(listOf("en_qwerty|split-repeat.1a2b3c4d|w840"), again.model.profileNames)
        assertEquals(s.model.find("en_qwerty|split-repeat.1a2b3c4d|w840")!!.taps, again.model.find("en_qwerty|split-repeat.1a2b3c4d|w840")!!.taps)
        // the file is bound to its use: opened as another kind of learned data it does not open
        assertEquals("touch", Vault.labelOf(file))
    }

    @Test
    fun aPlainFileOfBeforeIsReadAndStoredSealedInItsPlace() {
        val bytes = plain()
        file.writeBytes(bytes)
        val s = store()
        s.loadNow()
        assertEquals(listOf("en_qwerty|full.00000001|w411"), s.model.profileNames)
        assertEquals(6L * 12, s.model.totalTaps)
        assertTrue(SealedFormat.isSealed(file.readBytes()), "written back sealed at once")
        assertContentEquals(bytes, SealedFile(sealer, "touch", TouchModel.HEADER).read(file))
        assertEquals(1, sealer.seals)
        // and read again as a sealed file, with nothing lost
        val again = store()
        again.loadNow()
        assertEquals(6L * 12, again.model.totalTaps)
    }

    @Test
    fun aDamagedPlainFileIsNotTakenForData() {
        val cut = plain().copyOf(TouchModel.HEADER.length - 2)
        file.writeBytes(cut)
        val s = store()
        s.loadNow()
        assertTrue(s.model.isEmpty)
        assertContentEquals(cut, file.readBytes(), "left as it is until the next save replaces it")
        assertEquals(0, sealer.seals)
    }

    @Test
    fun aFileThatCannotBeOpenedNowIsNeverWrittenOverWhileTheKeysLearnInMemory() {
        val first = store()
        first.loadNow()
        first.learnSome("en_qwerty|full.00000001|w411")
        first.saveNow()
        val before = file.readBytes()

        // the next run: the Keystore fails on that read
        sealer.unavailable = true
        val held = store()
        held.loadNow()
        assertTrue(held.loaded)
        assertTrue(held.model.isEmpty, "starts from the standard edges")
        sealer.unavailable = false
        held.learnSome("en_qwerty|full.00000001|w411", n = 3)
        assertEquals(9L * 3, held.model.totalTaps, "learns in memory meanwhile")
        held.saveNow()
        held.saveInBackground()
        held.learnSome("en_qwerty|full.00000001|w411", n = 1)
        held.saveNow()
        assertContentEquals(before, file.readBytes(), "the held file is never written over, not by the next change either")

        // a later run reads it whole
        val later = store()
        later.loadNow()
        assertEquals(9L * 30, later.model.totalTaps)
    }

    @Test
    fun aResetDeletesAHeldFileAndTheNextLearningIsSavedAgain() {
        val first = store()
        first.loadNow()
        first.learnSome("en_qwerty|full.00000001|w411")
        first.saveNow()
        sealer.unavailable = true
        val held = store()
        held.loadNow()
        sealer.unavailable = false
        held.reset() // "Reset how you type", or clear everything learned
        assertFalse(file.exists())
        held.learnSome("en_qwerty|full.00000001|w411", n = 2)
        held.saveNow()
        assertTrue(SealedFormat.isSealed(file.readBytes()), "nothing left to protect: written again")
        val again = store()
        again.loadNow()
        assertEquals(9L * 2, again.model.totalTaps)
    }

    /** A read that fails for a moment (the storage, not the Keystore): the 50 taps learned are not replaced by what comes next. */
    @Test
    fun aFileThatCannotBeReadForAMomentIsNeverWrittenOver() {
        val sealed = SealedFile(sealer, TouchModelStore.LABEL, TouchModel.HEADER)
        val first = TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), 0L, readBytes = sealed::read, writeBytes = sealed::write)
        first.loadNow()
        val p = first.model.profile("en_qwerty|w416")
        repeat(50) { first.model.learn(p, "a", 0.2f, 0.1f) }
        first.changed()
        first.saveNow()
        val before = file.readBytes()
        var fail = true
        val failing: (File) -> ByteArray = { f -> if (fail) { fail = false; throw java.io.IOException("EIO") } else sealed.read(f) }
        val second = TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), 0L, readBytes = failing, writeBytes = sealed::write)
        second.loadNow()
        assertTrue(second.loaded, "the keys still work, from the standard edges")
        val q = second.model.profile("en_qwerty|w416")
        second.model.learn(q, "b", 0f, 0f)
        second.changed()
        second.saveNow()
        assertContentEquals(before, file.readBytes(), "the file that could not be read is not written over")
        val third = TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), 0L, readBytes = sealed::read, writeBytes = sealed::write)
        third.loadNow()
        assertEquals(50L, third.model.totalTaps, "what was learned is still there for the next run")
        // a reset is the user's own request: then the file may be written again
        second.reset()
        second.model.learn(second.model.profile("en_qwerty|w416"), "c", 0f, 0f)
        second.changed()
        second.saveNow()
        assertTrue(file.isFile)
    }

    /** A damaged file (it can never be opened) still starts fresh and is replaced at the next save. */
    @Test
    fun aDamagedFileStillStartsFreshAndIsReplaced() {
        file.parentFile.mkdirs()
        file.writeBytes(ByteArray(64))
        val s = store()
        s.loadNow()
        s.learnSome("en_qwerty|w416", n = 2)
        s.saveNow()
        assertTrue(SealedFormat.isSealed(file.readBytes()), "replaced by the new model")
    }
}
