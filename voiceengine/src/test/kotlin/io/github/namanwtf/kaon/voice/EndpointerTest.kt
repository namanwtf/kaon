package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.AudioLevel
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.Endpointer.Event
import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.PcmBuffer
import io.github.namanwtf.kaon.voice.audio.SilenceWatch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EndpointerTest {
    private val cfg = EndpointConfig() // 32 ms frames, 900 ms hangover, 3 start frames, 8 s no-speech timeout

    private fun feed(e: Endpointer, p: Float, frames: Int): List<Event> = List(frames) { e.onFrame(p) }

    @Test fun silenceNeverStartsAnUtterance() {
        val e = Endpointer(cfg)
        assertTrue(feed(e, 0.05f, 100).all { it == Event.NONE })
        assertFalse(e.inSpeech)
    }

    @Test fun aForcedStartOpensAnUtteranceThatEndsLikeAnyOther() {
        val e = Endpointer(cfg)
        feed(e, 0.05f, 10)
        assertEquals(Event.SPEECH_STARTED, e.forceStart())
        assertTrue(e.inSpeech)
        assertEquals(Event.NONE, e.forceStart(), "already in speech")
        val events = feed(e, 0.05f, 29) // 900 ms of quiet: 29 frames of 32 ms
        assertEquals(Event.SPEECH_ENDED, events.last())
        assertTrue(events.dropLast(1).all { it == Event.NONE })
    }

    @Test fun framesAForcedStartReachedBackCountTowardsTheMaximumLength() {
        val max = (cfg.maxUtteranceMs + cfg.frameMs - 1) / cfg.frameMs
        for (back in listOf(0, 40, 64)) {
            val e = Endpointer(cfg)
            assertEquals(Event.SPEECH_STARTED, e.forceStart(back))
            assertEquals(cfg.startFrames + back, e.utteranceFrames)
            val events = feed(e, 0.9f, max - cfg.startFrames - back)
            assertEquals(Event.MAX_LENGTH, events.last(), "reached back $back frames")
            assertTrue(events.dropLast(1).all { it == Event.NONE })
        }
    }

    @Test fun startNeedsConsecutiveSpeechFrames() {
        val e = Endpointer(cfg)
        // single clicks (1-2 frames) do not start an utterance
        repeat(5) {
            assertEquals(Event.NONE, e.onFrame(0.9f))
            assertEquals(Event.NONE, e.onFrame(0.9f))
            assertEquals(Event.NONE, e.onFrame(0.1f))
        }
        assertFalse(e.inSpeech)
        assertEquals(Event.NONE, e.onFrame(0.9f))
        assertEquals(Event.NONE, e.onFrame(0.9f))
        assertEquals(Event.SPEECH_STARTED, e.onFrame(0.9f))
        assertTrue(e.inSpeech)
    }

    @Test fun utteranceEndsAfterHangover() {
        val e = Endpointer(cfg)
        feed(e, 0.9f, 3)
        feed(e, 0.9f, 40)
        val hang = (cfg.hangoverMs + cfg.frameMs - 1) / cfg.frameMs
        val events = feed(e, 0.05f, hang)
        assertTrue(events.dropLast(1).all { it == Event.NONE })
        assertEquals(Event.SPEECH_ENDED, events.last())
    }

    @Test fun shortPauseInsideSpeechDoesNotEnd() {
        val e = Endpointer(cfg)
        feed(e, 0.9f, 20)
        assertTrue(feed(e, 0.05f, 15).all { it == Event.NONE }) // ~480 ms pause
        assertTrue(feed(e, 0.9f, 20).all { it == Event.NONE })
        assertTrue(e.inSpeech)
    }

    @Test fun hysteresisKeepsUtteranceAliveBetweenThresholds() {
        val e = Endpointer(cfg)
        feed(e, 0.9f, 10)
        // 0.4 is below the start threshold but above the end threshold: still speech
        assertTrue(feed(e, 0.4f, 100).all { it == Event.NONE })
    }

    @Test fun noSpeechTimesOut() {
        val e = Endpointer(cfg)
        val frames = (cfg.noSpeechTimeoutMs + cfg.frameMs - 1) / cfg.frameMs
        val events = feed(e, 0.02f, frames)
        assertEquals(Event.NO_SPEECH_TIMEOUT, events.last())
        assertTrue(events.dropLast(1).all { it == Event.NONE })
    }

    @Test fun veryLongUtteranceIsCut() {
        val e = Endpointer(cfg)
        val frames = (cfg.maxUtteranceMs + cfg.frameMs - 1) / cfg.frameMs
        val events = feed(e, 0.9f, frames + 5)
        assertTrue(events.contains(Event.MAX_LENGTH))
    }

    @Test fun resetAllowsAnotherUtteranceWithItsOwnTimeout() {
        val e = Endpointer(cfg)
        feed(e, 0.9f, 20)
        e.reset()
        e.setNoSpeechTimeoutMs(1000)
        assertFalse(e.inSpeech)
        val events = feed(e, 0.0f, 40)
        assertTrue(events.contains(Event.NO_SPEECH_TIMEOUT))
    }

    @Test fun prerollCoversTheConfirmationFrames() {
        val e = Endpointer(cfg)
        assertEquals((10 + 3) * 512, e.prerollSamples(512)) // 320 ms = 10 frames, plus 3 start frames
    }
}

class EnergyVadTest {
    private fun tone(n: Int, amp: Float) = FloatArray(n) { amp * sin(2 * PI * 220 * it / 16000).toFloat() }

    @Test fun quietNoiseIsNotSpeech() {
        val vad = EnergyVad(512)
        val noise = FloatArray(512 * 20) { ((it * 7919) % 100 - 50) / 50_000f } // about -60 dBFS
        val out = FloatArray(20)
        assertEquals(20, vad.process(noise, noise.size, out))
        assertTrue(out.all { it < 0.35f }, out.joinToString())
    }

    @Test fun loudToneIsSpeechAfterQuiet() {
        val vad = EnergyVad(512)
        val out = FloatArray(40)
        val quiet = FloatArray(512 * 20) { ((it * 31) % 20 - 10) / 20_000f }
        vad.process(quiet, quiet.size, out)
        val loud = tone(512 * 20, 0.3f)
        vad.process(loud, loud.size, out)
        assertTrue(out.take(20).all { it > 0.5f }, out.joinToString())
    }

    @Test fun silenceWatchFlagsOnlyLongRunsOfExactZeros() {
        val w = SilenceWatch(limitSamples = 16000)
        val zeros = FloatArray(4096)
        val live = FloatArray(4096) { if (it == 100) 0.001f else 0f }
        assertFalse(w.onChunk(zeros, 4096))
        assertFalse(w.onChunk(live, 4096)) // resets the run
        assertFalse(w.onChunk(zeros, 4096))
        assertFalse(w.onChunk(zeros, 4096))
        assertFalse(w.onChunk(zeros, 4096))
        assertTrue(w.onChunk(zeros, 4096))
    }

    @Test fun levelIsClamped() {
        assertEquals(0f, AudioLevel.of(FloatArray(100), 100))
        assertEquals(1f, AudioLevel.of(FloatArray(100) { 0.9f }, 100))
    }

    @Test fun pcmBufferKeepsOnlyTheTail() {
        val b = PcmBuffer(4)
        b.append(floatArrayOf(1f, 2f, 3f), 3)
        b.append(floatArrayOf(4f, 5f, 6f), 3)
        assertEquals(6, b.size)
        b.keepLast(2)
        assertEquals(listOf(5f, 6f), b.snapshot().toList())
        b.clear()
        assertEquals(0, b.size)
    }
}
