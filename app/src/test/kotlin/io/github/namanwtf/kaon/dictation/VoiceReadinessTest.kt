package io.github.namanwtf.kaon.dictation

import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the mic tap knows about the speech model while the keyboard stays on screen. */
class VoiceReadinessTest {

    private var onDisk = false
    private var reads = 0
    private val queued = ArrayList<Runnable>()
    private val io = Executor { queued += it }
    private fun runIo() { while (queued.isNotEmpty()) queued.removeAt(0).run() }
    private fun readiness() = VoiceReadiness({ reads++; onDisk }, io)

    @Test
    fun aModelDownloadedInThisProcessIsSeenWithoutANewField() {
        val r = readiness()
        r.refresh()
        runIo()
        assertFalse(r.modelReady())
        val before = reads
        // the setup screen's download finished (SpeechModelController reports it); the keyboard stayed on screen
        VoiceReadiness.modelChanged(true)
        assertTrue(r.modelReady())
        assertTrue(r.modelReadyForTap())
        assertEquals(before, reads, "known from the report: nothing read")
        // and removed again in Settings
        VoiceReadiness.modelChanged(false)
        assertFalse(r.modelReady())
    }

    @Test
    fun aTapThatWouldOpenTheSetupChecksThePinNoteOnceMore() {
        val r = readiness()
        r.refresh()
        runIo()
        assertFalse(r.modelReadyForTap())
        onDisk = true // the model appeared some other way (another process wrote it)
        val before = reads
        assertTrue(r.modelReadyForTap(), "the tap does not open the setup for a model that is there")
        assertEquals(before + 1, reads, "one small read, only because the answer was \"missing\"")
        assertTrue(r.modelReadyForTap())
        assertEquals(before + 1, reads, "a ready answer needs no read")
    }

    @Test
    fun aReadThatStartedBeforeAReportedChangeDoesNotOverwriteIt() {
        val r = readiness()
        onDisk = false
        r.refresh() // queued: reads "missing" when it runs
        VoiceReadiness.modelChanged(true)
        runIo()
        assertTrue(r.modelReady())
        VoiceReadiness.modelChanged(false)
    }
}
