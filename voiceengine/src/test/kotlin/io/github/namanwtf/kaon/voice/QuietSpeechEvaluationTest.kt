package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.audio.TalkerGate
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
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * The evidence for "Hear quieter speech" on the JVM: a real speech recording (whisper.cpp's samples/jfk.wav, see
 * [SpeechSample]) made quieter by 0 to -38 dB, as a voice further from the phone is, with and without a low steady noise, run
 * through the energy detector and the endpointer exactly as [DictationSession] runs them, with the gain stage off (0.1.7) and
 * on (and -44 dB, only to show where it ends). Prints a table (in the test report's standard output) that docs/VOICE.md quotes; the assertions pin what it showed.
 *
 * The recording peaks near -2 dBFS and its voiced frames sit around RMS 0.2-0.39 (-14 to -8 dBFS), much louder than a phone's
 * voice-recognition microphone hears a voice at arm's length (RMS 0.002-0.005): -26 dB puts its loud frames at RMS 0.01-0.02,
 * -32 dB at 0.005-0.01, -38 dB at 0.0025-0.005.
 */
class QuietSpeechEvaluationTest {

    private val levels = listOf(0.0, -12.0, -20.0, -26.0, -32.0, -38.0, -44.0)
    private val noises = listOf(0f, 0.0005f) // none, or a quiet room's steady noise (-66 dBFS)

    private fun jfk(): FloatArray {
        val pcm = SpeechSample.jfk
        if (System.getenv("CI") != null) assertNotNull(pcm, "samples/jfk.wav: run tools/voice/checkout_whisper.sh")
        assumeTrue("the whisper.cpp submodule is not checked out (tools/voice/checkout_whisper.sh)", pcm != null)
        return pcm!!
    }

    /** What the endpointer did with one scene: first start, first end (a single dictation ends there), utterances in continuous mode. */
    private data class Outcome(val startMs: Int?, val firstEndMs: Int?, val utterances: Int, val coverage: Double, val maxGain: Float)

    /** The front half of [DictationSession]'s loop: 4-frame chunks, [SpeechGain] and [TalkerGate] when [boost], the detector, the endpointer. */
    private fun endpoint(scene: FloatArray, boost: Boolean, reference: BooleanArray, leadFrames: Int): Outcome {
        val cfg = EndpointConfig()
        val frame = 512
        val vad = EnergyVad(frame)
        val ep = Endpointer(cfg)
        val gain = SpeechGain(frame)
        val talker = TalkerGate()
        val chunk = FloatArray(frame * 4)
        val heard = FloatArray(frame * 4)
        val probs = FloatArray(4)
        val preroll = cfg.prerollMs / cfg.frameMs + cfg.startFrames
        val covered = BooleanArray(scene.size / frame)
        var start: Int? = null
        var firstEnd: Int? = null
        var utterances = 0
        var uttStart = -1
        var maxGain = 1f
        var f0 = 0
        var pos = 0
        while (pos + chunk.size <= scene.size) {
            System.arraycopy(scene, pos, chunk, 0, chunk.size)
            if (boost) {
                gain.process(chunk, chunk.size)
                maxGain = maxOf(maxGain, gain.gain)
                talker.prepare(gain, scene.copyOfRange(pos, pos + chunk.size), chunk, heard, chunk.size, frame)
            }
            val got = vad.process(if (boost) heard else chunk, chunk.size, probs)
            for (i in 0 until got) {
                val fi = f0 + i
                val p = if (boost) talker.filter(probs[i], gain, i, ep.inSpeech) else probs[i]
                val force = boost && talker.takeStart()
                val e = if (force) ep.forceStart((talker.startBack - i).coerceAtLeast(0)) else ep.onFrame(p)
                if (e == Endpointer.Event.SPEECH_STARTED) {
                    if (start == null) start = fi
                    // a start TalkerGate asked for keeps the same from where its phrase began
                    uttStart = (fi - preroll - if (force) talker.startBack else 0).coerceAtLeast(0)
                }
                if (e == Endpointer.Event.SPEECH_ENDED || e == Endpointer.Event.MAX_LENGTH) {
                    if (firstEnd == null) firstEnd = fi
                    utterances++
                    for (k in uttStart..fi) covered[k] = true
                    ep.reset()
                    ep.setNoSpeechTimeoutMs(60_000)
                }
                if (e != Endpointer.Event.NONE) break // the session drops the rest of the chunk's frames after an event
            }
            f0 += 4
            pos += chunk.size
        }
        var refFrames = 0
        var hit = 0
        for (k in reference.indices) if (reference[k]) { refFrames++; if (covered[leadFrames + k]) hit++ }
        val ms = { f: Int? -> f?.let { (it - leadFrames) * 32 } }
        return Outcome(ms(start), ms(firstEnd), utterances, hit.toDouble() / refFrames, maxGain)
    }

    /** Frames of the original recording that are clearly speech (RMS above 0.05): what an utterance should hold. */
    private fun reference(pcm: FloatArray): BooleanArray = BooleanArray(pcm.size / 512) { f ->
        var s = 0.0
        for (i in f * 512 until f * 512 + 512) s += pcm[i] * pcm[i]
        sqrt(s / 512) > 0.05
    }

    private fun db(x: Float) = "%.0f".format(20 * log10(x.toDouble()))

    @Test
    fun theEnergyDetectorPathBeforeAndAfter() {
        val pcm = jfk()
        val ref = reference(pcm)
        val rows = StringBuilder("level  noise    | off: start  first end  utts  coverage | on: start  first end  utts  coverage  max gain\n")
        val results = HashMap<Pair<Double, Float>, Pair<Outcome, Outcome>>()
        for (noise in noises) for (level in levels) {
            val scene = SpeechSample.scene(pcm, level, noise)
            val leadFrames = 16_000 / 512 // scene() puts 1 s (31.25 frames) before the speech
            val off = endpoint(scene, boost = false, ref, leadFrames)
            val on = endpoint(scene, boost = true, ref, leadFrames)
            results[level to noise] = off to on
            fun f(o: Outcome) = "%6s ms  %6s ms  %3d   %5.0f%%".format(o.startMs ?: "-", o.firstEndMs ?: "-", o.utterances, o.coverage * 100)
            rows.append("%4.0f dB %-8s | %s | %s  x%.1f (%s dB)\n".format(level, if (noise > 0f) "-66 dBFS" else "none", f(off), f(on), on.maxGain, db(on.maxGain)))
        }
        println("Energy detector and endpointer on samples/jfk.wav made quieter (starts and ends in ms from the first sample of speech):\n$rows")

        // 0.1.7 (off): the energy detector stops hearing the recording between -26 and -32 dB (loud frames under RMS 0.01)
        for (noise in noises) {
            assertNotNull(results[0.0 to noise]!!.first.startMs)
            assertNotNull(results[-26.0 to noise]!!.first.startMs)
            assertNull(results[-32.0 to noise]!!.first.startMs, "off, -32 dB: heard")
            assertNull(results[-38.0 to noise]!!.first.startMs, "off, -38 dB: heard")
        }
        // on: heard at every level down to -38 dB, starting within the first word, and most of the speech is inside an utterance
        for (noise in noises) for (level in levels.filter { it >= -38.0 }) { // -44 dB is in the table to show where it ends
            val on = results[level to noise]!!.second
            assertNotNull(on.startMs, "on, $level dB, noise $noise: not heard")
            // within "And so": the first word starts at 320 ms, and the 416 ms kept before a start (preroll) reaches back to it
            assertTrue(on.startMs!! <= 800, "on, $level dB, noise $noise: starts late (${on.startMs} ms)")
            assertTrue(on.coverage >= 0.95, "on, $level dB, noise $noise: only ${on.coverage} of the speech in an utterance")
        }
        // loud, close speech: the gain stage leaves it exactly as it was
        for (noise in noises) {
            assertEquals(results[0.0 to noise]!!.first, results[0.0 to noise]!!.second)
            assertEquals(1f, results[0.0 to noise]!!.second.maxGain)
        }
    }

    @Test
    fun loudSpeechPassesTheGainStageBitForBit() {
        val pcm = jfk()
        val scene = SpeechSample.scene(pcm, 0.0)
        val out = scene.copyOf()
        val g = SpeechGain(512)
        var pos = 0
        while (pos < out.size) { val n = minOf(2048, out.size - pos); val c = out.copyOfRange(pos, pos + n); g.process(c, n); System.arraycopy(c, 0, out, pos, n); pos += n }
        assertContentEquals(scene, out)
    }

    @Test
    fun noiseAloneIsNeverLiftedToSpeechLevel() {
        val pcm = jfk()
        val room = SpeechSample.room(pcm)
        // 10 s without speech: a quiet room's steady noise (-66 dBFS); the recording's own background at -32 dB and at 0 dB (where
        // it is already louder than the ceiling, RMS 0.009-0.019: it must come out unchanged)
        val scenes = listOf(
            "white noise -66 dBFS" to SpeechSample.scene(FloatArray(0), 0.0, 0.0005f, leadMs = 0, room = null),
            "background -32 dB" to SpeechSample.scene(FloatArray(0), -32.0, leadMs = 0, room = room),
            "background 0 dB" to SpeechSample.scene(FloatArray(0), 0.0, leadMs = 0, room = room),
        )
        for ((name, scene) in scenes) {
            // the energy detector alone (0.1.7) may take the 0 dB background for speech; the gain must never add such a start
            val startsWithout = run {
                val vad = EnergyVad(512)
                val ep = Endpointer(EndpointConfig(noSpeechTimeoutMs = 60_000))
                val c = FloatArray(2048)
                val probs = FloatArray(4)
                var started = false
                var pos = 0
                while (pos + 2048 <= scene.size) {
                    System.arraycopy(scene, pos, c, 0, 2048)
                    val n = vad.process(c, 2048, probs)
                    for (i in 0 until n) if (ep.onFrame(probs[i]) == Endpointer.Event.SPEECH_STARTED) started = true
                    pos += 2048
                }
                started
            }
            val g = SpeechGain(512)
            val vad = EnergyVad(512)
            val ep = Endpointer(EndpointConfig(noSpeechTimeoutMs = 60_000))
            val c = FloatArray(2048)
            val probs = FloatArray(4)
            var pos = 0
            var inSum = 0.0
            var outSum = 0.0
            while (pos + 2048 <= scene.size) {
                System.arraycopy(scene, pos, c, 0, 2048)
                val inRms = rms(c)
                g.process(c, 2048)
                val outRms = rms(c)
                inSum += inRms * inRms
                outSum += outRms * outRms
                // no 128 ms of it ever reaches the energy detector's minimum for speech (-40 dBFS) unless it was already there
                assertTrue(outRms <= maxOf(inRms * 1.0001, 0.01), "$name at ${pos / 16} ms: noise lifted from $inRms to $outRms")
                val n = vad.process(c, 2048, probs)
                for (i in 0 until n) assertTrue(startsWithout || ep.onFrame(probs[i]) != Endpointer.Event.SPEECH_STARTED, "$name: noise alone started an utterance")
                pos += 2048
            }
            val inAll = sqrt(inSum / (pos / 2048))
            val outAll = sqrt(outSum / (pos / 2048))
            println("$name: in RMS %.5f, out RMS %.5f, gain at the end x%.2f; the energy detector alone starts an utterance on it: %s".format(inAll, outAll, g.gain, startsWithout))
            // on average the room comes out no louder than the ceiling (or as it was, when it was already louder)
            assertTrue(outAll <= maxOf(inAll * 1.0001, SpeechGain.NOISE_CEILING * 1.1), "$name: noise lifted from $inAll to $outAll on average")
        }
    }

    private fun rms(c: FloatArray): Double {
        var s = 0.0
        for (x in c) s += x * x
        return sqrt(s / c.size)
    }

    // ---- the whole session (energy detector), with a model that only records what it was given ----------------------------

    private class Source(private val pcm: FloatArray) : AudioSource {
        private var pos = 0
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int {
            // after the scene: a faint dither, never digital silence (which the session reports as a silenced microphone)
            for (i in 0 until count) {
                val p = pos + i
                buffer[i] = if (p < pcm.size) pcm[p] else if (p % 2 == 0) 1e-4f else -1e-4f
            }
            pos += count
            return count
        }
        override fun stop() {}
    }

    private class Recording : Recognizer {
        val inputs = CopyOnWriteArrayList<FloatArray>()
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription {
            inputs += pcm.copyOf(length)
            return Transcription("words", "en")
        }
        override fun cancel() {}
        override fun abort(ticket: Int) {}
        override fun close() {}
    }

    private class Ends : SessionListener {
        val ended = CountDownLatch(1)
        @Volatile var reason: EndReason? = null
        @Volatile var speech = false
        val levels = CopyOnWriteArrayList<Float>()
        override fun onReady() {}
        override fun onSpeechStarted() { speech = true }
        override fun onPartial(text: String) {}
        override fun onFinal(text: String, language: String?, utterance: Int) {}
        override fun onLevel(level: Float) { levels += level }
        override fun onError(error: VoiceError, message: String?) {}
        override fun onEnded(reason: EndReason) { this.reason = reason; ended.countDown() }
    }

    private fun loudestFrame(x: FloatArray): Float {
        var best = 0f
        var f = 0
        while (f + 512 <= x.size) {
            var s = 0.0
            for (i in f until f + 512) s += x[i] * x[i]
            best = maxOf(best, sqrt(s / 512).toFloat())
            f += 512
        }
        return best
    }

    @Test
    fun theWholeSessionHearsTheQuietRecordingOnlyWithTheBoost() {
        val pcm = jfk()
        val rows = StringBuilder("level   | off: ends with   utterances  loudest frame to the model  meter peak | on: ends with   utterances  loudest frame  meter peak\n")
        for (level in listOf(0.0, -20.0, -26.0, -32.0, -38.0)) {
            val cells = ArrayList<String>()
            val reasons = ArrayList<EndReason?>()
            for (boost in listOf(false, true)) {
                val rec = Recording()
                val l = Ends()
                val cfg = SessionConfig(partials = false, continuous = true, idleAfterFinalMs = 4_000, quietSpeech = boost)
                val s = DictationSession(cfg, Source(SpeechSample.scene(pcm, level, noiseRms = 1e-4f)), EnergyVad(512), { rec }, DictationTextCleaner { r, _ -> r }, l)
                s.start()
                assertTrue(l.ended.await(30, TimeUnit.SECONDS))
                reasons += l.reason
                val loud = rec.inputs.maxOfOrNull { loudestFrame(it) }
                cells += "%-12s %3d         %-26s  %.2f".format(l.reason, rec.inputs.size, loud?.let { "%.4f (%s dBFS)".format(it, db(it)) } ?: "-", l.levels.max())
            }
            rows.append("%4.0f dB | %s | %s\n".format(level, cells[0], cells[1]))
            assertEquals(EndReason.DONE, reasons[1], "on, $level dB")
            if (level <= -32.0) assertEquals(EndReason.NO_SPEECH, reasons[0], "off, $level dB")
        }
        println("The whole session (energy detector, continuous) on samples/jfk.wav made quieter:\n$rows")
    }

    @Test
    fun theGainStageCostsFarUnderOnePercentOfRealTime() {
        val pcm = jfk()
        val scene = SpeechSample.scene(pcm, -32.0, 0.0005f, tailMs = 1_000)
        val chunk = FloatArray(2048)
        val g = SpeechGain(512)
        fun pass() {
            var pos = 0
            while (pos + 2048 <= scene.size) {
                System.arraycopy(scene, pos, chunk, 0, 2048)
                g.process(chunk, 2048)
                pos += 2048
            }
        }
        repeat(50) { pass() } // warm up the JIT
        val runs = 200
        val t0 = System.nanoTime()
        repeat(runs) { pass() }
        val ns = System.nanoTime() - t0
        val audioSeconds = runs * (scene.size / 2048 * 2048) / 16_000.0
        val perSecond = ns / audioSeconds
        val share = perSecond / 1e9 * 100
        println("SpeechGain: %.0f µs of CPU per second of audio (%.4f%% of real time) on this JVM".format(perSecond / 1000, share))
        assertTrue(share < 1.0, "the gain stage costs $share% of real time")
    }
}
