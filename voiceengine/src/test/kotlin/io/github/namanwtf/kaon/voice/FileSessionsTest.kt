package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.LazyDetector
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.Transcription
import io.github.namanwtf.kaon.voice.session.AudioSource
import io.github.namanwtf.kaon.voice.session.FileSessions
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The in-process session over model files (the keyboard's voice typing) and its lazily opened voice detector. */
class FileSessionsTest {

    /** Half a second of quiet, two seconds of a tone, then quiet. */
    private class ToneMic : AudioSource {
        private var pos = 0L
        val stopped = AtomicBoolean(false)
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int {
            Thread.sleep(2)
            for (i in 0 until count) {
                val t = pos++
                buffer[i] = if (t in 8_000L until 40_000L) 0.3f * sin(2 * PI * 220 * t / 16000).toFloat() else ((t * 7919 % 100).toInt() - 50) / 50_000f
            }
            return count
        }
        override fun stop() { stopped.set(true) }
    }

    private class Listener : SessionListener {
        val errors = CopyOnWriteArrayList<VoiceError>()
        val finals = CopyOnWriteArrayList<String>()
        val ended = CountDownLatch(1)
        @Volatile var reason: EndReason? = null
        override fun onReady() {}
        override fun onSpeechStarted() {}
        override fun onPartial(text: String) {}
        override fun onFinal(text: String, language: String?, utterance: Int) { finals += text }
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) { errors += error }
        override fun onEnded(reason: EndReason) { this.reason = reason; ended.countDown() }
    }

    private class Model : Recognizer {
        val closed = AtomicBoolean(false)
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int) =
            Transcription("hello there", "en")
        override fun cancel() {}
        override fun abort(ticket: Int) {}
        override fun close() { closed.set(true) }
    }

    private fun tempFile(name: String): File = Files.createTempDirectory("kaon-voice").toFile().resolve(name).apply { writeBytes(ByteArray(16)) }

    @Test
    fun aSpeechModelThatCannotBeLoadedIsAnErrorNotACrash() {
        val l = Listener()
        val s = FileSessions.create(
            speech = tempFile("speech.bin"), vad = null, config = SessionConfig(partials = false), listener = l,
            audio = ToneMic(), loadSpeech = { throw UnsatisfiedLinkError("no libkaonwhisper.so") },
        )
        s.start()
        assertTrue(l.ended.await(20, TimeUnit.SECONDS))
        assertEquals(listOf(VoiceError.MODEL_FAILED), l.errors.toList())
        assertEquals(EndReason.ERROR, l.reason)
    }

    @Test
    fun aMissingSpeechFileIsAModelError() {
        val l = Listener()
        val missing = File(Files.createTempDirectory("kaon-voice").toFile(), "gone.bin")
        val s = FileSessions.create(missing, null, SessionConfig(partials = false), l, audio = ToneMic(), loadSpeech = { Model() })
        s.start()
        assertTrue(l.ended.await(20, TimeUnit.SECONDS))
        assertEquals(VoiceError.MODEL_FAILED, l.errors.first())
    }

    @Test
    fun aRecogniserGivenFirstRunsWithoutAnySpeechFileAndTheFallbackDetectorIsOpened() {
        val l = Listener()
        val model = Model()
        val missing = File(Files.createTempDirectory("kaon-voice").toFile(), "gone.bin")
        val fallback = tempFile("pack-vad.bin")
        val opened = java.util.concurrent.CopyOnWriteArrayList<File>()
        var speechLoaded = false
        val s = FileSessions.create(
            missing, missing, SessionConfig(partials = false), l, audio = ToneMic(),
            loadSpeech = { speechLoaded = true; null },
            loadVad = { opened += it; null },
            loadFirst = { model },
            vadFallback = fallback,
        )
        s.start()
        assertTrue(l.ended.await(30, TimeUnit.SECONDS))
        assertEquals(listOf("Hello there"), l.finals.toList())
        assertTrue(!speechLoaded, "the speech file is never loaded when the first recogniser loads")
        assertEquals(listOf(fallback), opened.toList(), "the fallback detector file is opened when the speech model's is missing")
        assertTrue(model.closed.get())
    }

    @Test
    fun withoutARecogniserFirstAMissingSpeechFileIsStillAModelError() {
        val l = Listener()
        val missing = File(Files.createTempDirectory("kaon-voice").toFile(), "gone.bin")
        val s = FileSessions.create(missing, null, SessionConfig(partials = false), l, audio = ToneMic(), loadSpeech = { Model() }, loadFirst = { null })
        s.start()
        assertTrue(l.ended.await(20, TimeUnit.SECONDS))
        assertEquals(VoiceError.MODEL_FAILED, l.errors.first())
    }

    @Test
    fun aWorkingModelTranscribesAndIsFreedAndTheVoiceDetectorIsOpenedOnceAndClosed() {
        val l = Listener()
        val model = Model()
        val opened = AtomicInteger(0)
        val closed = AtomicBoolean(false)
        val vadThread = AtomicBoolean(false)
        val caller = Thread.currentThread()
        val vad = object : SpeechDetector, Closeable {
            override val frameSize = 512
            override fun reset() {}
            override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int = -1 // fails: the energy detector takes over
            override fun close() { closed.set(true) }
        }
        val mic = ToneMic()
        val s = FileSessions.create(
            tempFile("speech.bin"), tempFile("vad.bin"), SessionConfig(partials = false), l, audio = mic, loadSpeech = { model },
            loadVad = { opened.incrementAndGet(); vadThread.set(Thread.currentThread() !== caller); vad },
        )
        s.start()
        assertTrue(l.ended.await(30, TimeUnit.SECONDS))
        assertEquals(listOf("Hello there"), l.finals.toList(), "the default clean-up ran")
        assertTrue(model.closed.get(), "the speech model is freed when the dictation ends")
        assertTrue(mic.stopped.get(), "the microphone is released")
        assertEquals(1, opened.get())
        assertTrue(vadThread.get(), "the detector is opened on the capture thread, not by the caller")
        assertTrue(closed.get(), "the detector is freed with the session")
    }

    @Test
    fun theLazyDetectorFailsSoftlyAndTriesOnlyOnce() {
        var tries = 0
        val d = LazyDetector(512) { tries++; throw IllegalStateException("broken model") }
        val out = FloatArray(4)
        assertEquals(-1, d.process(FloatArray(2048), 2048, out))
        assertEquals(-1, d.process(FloatArray(2048), 2048, out))
        assertEquals(1, tries)
        d.close()
    }

    @Test
    fun theLazyDetectorClearsTheDetectorItOpensBeforeTheFirstFrame() {
        // a detector with memory (Silero's LSTM) must never start from a state it was handed: whisper.cpp allocates that
        // state without clearing it, so the very first dictation could hear nothing
        val calls = ArrayList<String>()
        val inner = object : SpeechDetector {
            override val frameSize = 512
            override fun reset() { calls += "reset" }
            override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int { calls += "process"; return count / 512 }
        }
        val d = LazyDetector(512) { inner }
        d.process(FloatArray(2048), 2048, FloatArray(4))
        d.process(FloatArray(2048), 2048, FloatArray(4))
        assertEquals(listOf("reset", "process", "process"), calls)
        d.reset()
        assertEquals("reset", calls.last())
    }

    @Test
    fun theLazyDetectorRefusesADetectorWithAnotherFrameSize() {
        val other = object : SpeechDetector {
            override val frameSize = 256
            override fun reset() {}
            override fun process(pcm: FloatArray, count: Int, out: FloatArray) = count / 256
        }
        val d = LazyDetector(512) { other }
        assertEquals(-1, d.process(FloatArray(512), 512, FloatArray(1)))
        assertFalse(d.process(FloatArray(512), 512, FloatArray(1)) >= 0)
    }
}
