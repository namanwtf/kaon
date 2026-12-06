package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.Transcription
import io.github.namanwtf.kaon.voice.session.AudioSource
import io.github.namanwtf.kaon.voice.session.DictationSession
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voice.text.DictationTextCleaner
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs the whole session flow on the JVM with a scripted microphone and a fake model. */
class DictationSessionTest {

    private sealed interface Seg {
        data class Silence(val ms: Int) : Seg
        data class Speech(val ms: Int) : Seg
    }

    /** Plays [script] (then endless quiet noise unless [loopLast]) with a tiny delay per read so the model thread interleaves. */
    private class ScriptedMic(script: List<Seg>, private val delayMs: Long = 3, private val fail: Boolean = false, private val zeros: Boolean = false) : AudioSource {
        private val samples: FloatArray
        private var pos = 0
        val stopped = AtomicBoolean(false)

        init {
            val out = ArrayList<Float>()
            var n = 0L
            for (seg in script) {
                when (seg) {
                    is Seg.Silence -> repeat(seg.ms * 16) { out += noise(n++) }
                    is Seg.Speech -> repeat(seg.ms * 16) { out += (0.3f * sin(2 * PI * 220 * (n++) / 16000).toFloat()) }
                }
            }
            samples = out.toFloatArray()
        }

        private fun noise(i: Long): Float = if (zeros) 0f else (((i * 7919) % 100).toInt() - 50) / 50_000f

        override fun start() = !fail

        override fun read(buffer: FloatArray, count: Int): Int {
            if (delayMs > 0) Thread.sleep(delayMs)
            for (i in 0 until count) {
                // after the script: endless quiet noise
                buffer[i] = if (pos < samples.size) samples[pos] else noise(pos.toLong())
                pos++
            }
            return count
        }

        override fun stop() { stopped.set(true) }
    }

    private class FakeRecognizer(val finalText: String = "hello world", val partialText: String = "hello") : Recognizer {
        val closed = AtomicBoolean(false)
        val calls = CopyOnWriteArrayList<Boolean>() // fast flags
        val aborted = CopyOnWriteArrayList<Int>()
        val tickets = CopyOnWriteArrayList<Int>()
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription {
            calls += fast
            tickets += ticket
            return Transcription(if (fast) partialText else finalText, if (language == "auto") "en" else language)
        }
        override fun cancel() {}
        override fun abort(ticket: Int) { aborted += ticket }
        override fun close() { closed.set(true) }
    }

    private class Recorder(val rec: FakeRecognizer? = null) : SessionListener {
        val events = CopyOnWriteArrayList<String>()
        val finals = CopyOnWriteArrayList<String>()
        val partials = CopyOnWriteArrayList<String>()
        val errors = CopyOnWriteArrayList<VoiceError>()
        val ended = CountDownLatch(1)
        @Volatile var endReason: EndReason? = null
        @Volatile var closedBeforeEnd: Boolean? = null
        val finalLatch = CountDownLatch(2)
        override fun onReady() { events += "ready" }
        override fun onSpeechStarted() { events += "speech" }
        override fun onPartial(text: String) { events += "partial"; partials += text }
        override fun onFinal(text: String, language: String?, utterance: Int) { events += "final:$utterance"; finals += text; finalLatch.countDown() }
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) { events += "error:$error"; errors += error }
        override fun onModelLoading() { events += "loading" }
        override fun onModelRan() { events += "ran" }
        override fun onEnded(reason: EndReason) {
            events += "ended"; endReason = reason
            closedBeforeEnd = rec?.closed?.get()
            ended.countDown()
        }
    }

    private val cleaner = DictationTextCleaner { raw, _ -> raw.trim() }

    private fun session(
        mic: AudioSource,
        rec: FakeRecognizer?,
        l: SessionListener,
        config: SessionConfig = SessionConfig(partials = true),
    ) = DictationSession(config, mic, EnergyVad(512), { rec }, cleaner, l)

    private fun await(l: Recorder) = assertTrue(l.ended.await(20, TimeUnit.SECONDS), "session did not end: ${l.events}")

    @Test fun oneUtteranceProducesReadySpeechPartialsFinalEnded() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val s = session(ScriptedMic(listOf(Seg.Silence(500), Seg.Speech(4000), Seg.Silence(3000))), rec, l)
        s.start()
        await(l)
        assertEquals(EndReason.DONE, l.endReason)
        assertEquals(listOf("hello world"), l.finals)
        assertEquals("ready", l.events.first())
        assertEquals("ended", l.events.last())
        assertTrue(l.events.indexOf("speech") in 1 until l.events.indexOf("final:1"), l.events.toString())
        assertTrue(l.partials.isNotEmpty(), "no partial result in ${l.events}")
        assertTrue(l.partials.all { it == "hello" })
        // all partials come before the final
        assertTrue(l.events.lastIndexOf("partial") < l.events.indexOf("final:1"), l.events.toString())
        assertEquals(true, l.closedBeforeEnd, "the model must be freed before the end event")
        assertEquals(false, rec.calls.last(), "the last model run is the full-quality final")
    }

    @Test fun partialsCanBeDisabled() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        session(ScriptedMic(listOf(Seg.Speech(3000), Seg.Silence(2000))), rec, l, SessionConfig(partials = false)).start()
        await(l)
        assertTrue(l.partials.isEmpty())
        assertEquals(listOf(false), rec.calls)
    }

    @Test fun noSpeechEndsWithNoSpeech() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        session(ScriptedMic(emptyList()), rec, l).start()
        await(l)
        assertEquals(EndReason.NO_SPEECH, l.endReason)
        assertTrue(l.finals.isEmpty())
        assertTrue(rec.closed.get())
    }

    @Test fun blankModelOutputCountsAsNoSpeech() {
        val rec = FakeRecognizer(finalText = "  ")
        val l = Recorder(rec)
        session(ScriptedMic(listOf(Seg.Speech(2000), Seg.Silence(2000))), rec, l, SessionConfig(partials = false)).start()
        await(l)
        assertEquals(EndReason.NO_SPEECH, l.endReason)
        assertTrue(l.finals.isEmpty())
    }

    @Test fun stopFinishesTheCurrentUtteranceImmediately() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        // speech that never pauses: only stop() can end it
        val s = session(ScriptedMic(listOf(Seg.Speech(60_000))), rec, l)
        s.start()
        Thread.sleep(300)
        s.stop()
        await(l)
        assertEquals(EndReason.DONE, l.endReason)
        assertEquals(listOf("hello world"), l.finals)
    }

    @Test fun cancelDiscardsEverythingAndStillEndsOnce() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val mic = ScriptedMic(listOf(Seg.Speech(60_000)))
        val s = session(mic, rec, l)
        s.start()
        Thread.sleep(200)
        s.cancel()
        await(l)
        assertEquals(EndReason.CANCELLED, l.endReason)
        assertTrue(l.finals.isEmpty())
        assertEquals(1, l.events.count { it == "ended" })
        assertTrue(mic.stopped.get(), "the microphone must be released")
        assertTrue(rec.closed.get(), "the model must be freed")
        assertFalse(l.events.any { it.startsWith("final") })
    }

    @Test fun theModelIsReportedAsLoadingThenAsRunOnceAndOnlyWhenATranscriptionReturned() {
        val rec = FakeRecognizer(finalText = "  ") // a run that returns no text still counts as a run
        val l = Recorder(rec)
        session(ScriptedMic(listOf(Seg.Speech(3000), Seg.Silence(2000))), rec, l).start()
        await(l)
        assertEquals(1, l.events.count { it == "loading" })
        assertEquals(1, l.events.count { it == "ran" }, l.events.toString())
        assertTrue(l.events.indexOf("loading") < l.events.indexOf("ran"))
        assertTrue(l.events.indexOf("ran") < l.events.indexOf("ended"))
    }

    @Test fun aModelThatDoesNotLoadIsNeverReportedAsRun() {
        val l = Recorder()
        session(ScriptedMic(listOf(Seg.Speech(30_000))), null, l).start()
        await(l)
        assertTrue("loading" in l.events)
        assertFalse("ran" in l.events)
    }

    @Test fun missingModelReportsModelFailed() {
        val l = Recorder()
        session(ScriptedMic(listOf(Seg.Speech(30_000))), null, l).start()
        await(l)
        assertEquals(EndReason.ERROR, l.endReason)
        assertTrue(VoiceError.MODEL_FAILED in l.errors)
    }

    @Test fun microphoneFailureIsReported() {
        val l = Recorder()
        session(ScriptedMic(emptyList(), fail = true), FakeRecognizer(), l).start()
        await(l)
        assertEquals(EndReason.ERROR, l.endReason)
        assertEquals(listOf(VoiceError.MIC_FAILED), l.errors)
        assertFalse("ready" in l.events)
    }

    @Test fun silencedMicrophoneIsDetected() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        session(ScriptedMic(emptyList(), zeros = true, delayMs = 0), rec, l).start()
        await(l)
        assertEquals(EndReason.ERROR, l.endReason)
        assertTrue(VoiceError.MIC_SILENCED in l.errors, l.events.toString())
    }

    @Test fun continuousModeDeliversSeveralUtterancesThenEndsOnIdle() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val script = listOf(Seg.Speech(2000), Seg.Silence(1500), Seg.Speech(2000), Seg.Silence(1500))
        val cfg = SessionConfig(partials = false, continuous = true, idleAfterFinalMs = 3000)
        session(ScriptedMic(script), rec, l, cfg).start()
        await(l)
        assertEquals(listOf("hello world", "hello world"), l.finals)
        assertTrue(l.events.contains("final:1") && l.events.contains("final:2"), l.events.toString())
        assertEquals(EndReason.DONE, l.endReason)
    }

    @Test fun maxDurationEndsTheDictation() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val cfg = SessionConfig(partials = false, maxSeconds = 5)
        session(ScriptedMic(listOf(Seg.Speech(60_000))), rec, l, cfg).start()
        await(l)
        assertEquals(EndReason.MAX_DURATION, l.endReason)
        assertEquals(listOf("hello world"), l.finals)
    }

    @Test fun partialsUseTicketsAndTheFinalNeverDoes() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        session(ScriptedMic(listOf(Seg.Silence(300), Seg.Speech(4000), Seg.Silence(3000))), rec, l).start()
        await(l)
        val fastCalls = rec.calls.indices.filter { rec.calls[it] }
        assertTrue(fastCalls.all { rec.tickets[it] != 0 }, "partials need a ticket: ${rec.tickets}")
        assertEquals(0, rec.tickets[rec.calls.lastIndex], "the final must not carry an abortable ticket")
        assertTrue(rec.aborted.isNotEmpty() && rec.aborted.all { it != 0 }, "the final aborts the stale partial ticket")
    }

    private fun watchdogThreads() = Thread.getAllStackTraces().keys.count { it.name == "kaon-voice-watchdog" && it.isAlive }

    @Test fun noWatchdogThreadLingersWhenTheSessionEndsImmediately() {
        repeat(20) {
            val l = Recorder()
            session(ScriptedMic(emptyList(), fail = true), FakeRecognizer(), l, SessionConfig(maxSeconds = 300)).start()
            await(l)
        }
        val deadline = System.currentTimeMillis() + 5_000
        while (watchdogThreads() > 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(0, watchdogThreads(), "a watchdog thread outlived its session")
    }

    /** A microphone whose read blocks until abort()/stop() is called, like a stalled AudioRecord. */
    private class StalledMic : AudioSource {
        val released = CountDownLatch(1)
        private val unblock = CountDownLatch(1)
        @Volatile var aborted = false
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int {
            unblock.await()
            return 0
        }
        override fun abort() { aborted = true; unblock.countDown() }
        override fun stop() { unblock.countDown(); released.countDown() }
    }

    @Test fun watchdogEndsADictationWhoseMicrophoneStalls() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val mic = StalledMic()
        val cfg = SessionConfig(partials = false, maxSeconds = 1, watchdogGraceMs = 200)
        session(mic, rec, l, cfg).start()
        await(l)
        assertTrue(mic.aborted, "the watchdog must unblock the read")
        assertTrue(mic.released.await(1, TimeUnit.SECONDS), "the microphone must be released")
        assertTrue(l.errors.isEmpty(), "a wall-clock stop is not an error: ${l.errors}")
        assertTrue(rec.closed.get())
    }

    @Test fun cancelUnblocksAMicrophoneReadAndReleasesTheMicrophone() {
        val rec = FakeRecognizer()
        val l = Recorder(rec)
        val mic = StalledMic()
        val s = session(mic, rec, l, SessionConfig(partials = false, maxSeconds = 300))
        s.start()
        Thread.sleep(150)
        s.cancel()
        await(l)
        assertEquals(EndReason.CANCELLED, l.endReason)
        assertTrue(mic.aborted)
        assertTrue(mic.released.await(1, TimeUnit.SECONDS))
    }

    /** A model that is busy until cancelled, then reports closed. */
    private class BusyRecognizer : Recognizer {
        val closed = CountDownLatch(1)
        private val cancelled = CountDownLatch(1)
        val started = CountDownLatch(1)
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription? {
            started.countDown()
            cancelled.await()
            return null
        }
        override fun cancel() { cancelled.countDown() }
        override fun abort(ticket: Int) {}
        override fun close() { cancel(); closed.countDown() }
    }

    @Test fun aModelThatOutlivesTheFinishTimeoutIsStillClosed() {
        val busy = BusyRecognizer()
        val l = Recorder()
        val cfg = SessionConfig(partials = false, finishTimeoutMs = 300)
        val s = DictationSession(cfg, ScriptedMic(listOf(Seg.Speech(1500), Seg.Silence(2500))), EnergyVad(512), { busy }, cleaner, l)
        s.start()
        await(l)
        assertTrue(busy.closed.await(5, TimeUnit.SECONDS), "the model leaked after the timeout")
    }

    @Test fun aModelThatLoadsAfterTheSessionEndedIsClosed() {
        val rec = FakeRecognizer()
        val gate = CountDownLatch(1)
        val l = Recorder()
        val s = DictationSession(
            SessionConfig(partials = false, finishTimeoutMs = 200, cancelWaitMs = 200), ScriptedMic(listOf(Seg.Silence(100))), EnergyVad(512),
            { while (true) { try { gate.await(); break } catch (_: InterruptedException) {} }; rec }, cleaner, l,
        )
        s.start()
        Thread.sleep(100)
        s.cancel()
        await(l)
        gate.countDown() // the slow load finishes after the session is gone
        val deadline = System.currentTimeMillis() + 5_000
        while (!rec.closed.get() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(rec.closed.get(), "a late model must be closed, not adopted")
    }
}
