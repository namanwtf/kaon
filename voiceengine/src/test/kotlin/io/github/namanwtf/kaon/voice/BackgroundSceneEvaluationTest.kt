package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.BackgroundScenes.Expect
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * "Hear quieter speech" with something other than the user making sound (the review's scenes, [BackgroundScenes]): talk in
 * the background with no user, a distant voice, babble or taps after the user, a fan that switches on. Each scene runs
 * through the front of [DictationSession]'s loop (gain, energy detector, [TalkerGate], endpointer; continuous) with the
 * switch off (0.1.7), with the gain stage as it was at the review ([SpeechGainAtReview], no gate) and as it is now. Prints
 * the table docs/VOICE.md quotes ("Background sound") and asserts each scene's expectation. Also: what the cap (MAX_GAIN)
 * and the background test of a syllable (SYLLABLE_SNR) were chosen from, and the same scenes through the whole session.
 */
class BackgroundSceneEvaluationTest {

    private fun jfk(): FloatArray {
        val pcm = SpeechSample.jfk
        if (System.getenv("CI") != null) assertNotNull(pcm, "samples/jfk.wav: run tools/voice/checkout_whisper.sh")
        assumeTrue("the whisper.cpp submodule is not checked out (tools/voice/checkout_whisper.sh)", pcm != null)
        return pcm!!
    }

    private enum class Mode { OFF, AT_REVIEW, NOW }

    /** Utterance starts and ends (ms from the scene's start), whether one is open at the end, the highest gain, and coverage. */
    private class Run(val starts: List<Int>, val ends: List<Int>, val openAtEnd: Boolean, val maxGain: Float, val covered: BooleanArray)

    private fun run(scene: FloatArray, mode: Mode, maxGain: Float = SpeechGain.MAX_GAIN, syllableSnr: Float = SpeechGain.SYLLABLE_SNR): Run {
        val frame = 512
        val vad = EnergyVad(frame)
        val ep = Endpointer(EndpointConfig(noSpeechTimeoutMs = 600_000))
        val now = SpeechGain(frame, maxGain, syllableSnr)
        val atReview = SpeechGainAtReview(frame)
        val talker = TalkerGate()
        val chunk = FloatArray(frame * 4)
        val probs = FloatArray(4)
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val covered = BooleanArray(scene.size / frame)
        val preroll = 13 // frames the session keeps before a start (320 ms and the three start frames)
        var uttStart = 0
        var highest = 1f
        var f0 = 0
        var pos = 0
        while (pos + chunk.size <= scene.size) {
            System.arraycopy(scene, pos, chunk, 0, chunk.size)
            when (mode) {
                Mode.OFF -> {}
                Mode.AT_REVIEW -> { atReview.process(chunk, chunk.size); highest = maxOf(highest, atReview.gain) }
                Mode.NOW -> { now.process(chunk, chunk.size); highest = maxOf(highest, now.gain) }
            }
            val got = vad.process(chunk, chunk.size, probs)
            for (i in 0 until got) {
                val p = if (mode == Mode.NOW) talker.filter(probs[i], now, i, ep.inSpeech) else probs[i]
                val force = mode == Mode.NOW && talker.takeStart()
                val e = if (force) ep.forceStart((talker.startBack - i).coerceAtLeast(0)) else ep.onFrame(p)
                val fi = f0 + i
                if (e == Endpointer.Event.SPEECH_STARTED) { starts += fi * 32; uttStart = maxOf(0, fi - preroll - if (force) talker.startBack else 0) }
                if (e == Endpointer.Event.SPEECH_ENDED || e == Endpointer.Event.MAX_LENGTH) {
                    ends += fi * 32
                    for (k in uttStart..fi) covered[k] = true
                    ep.reset()
                }
                if (e != Endpointer.Event.NONE) break // the session leaves the chunk's other frames after an event
            }
            f0 += 4
            pos += chunk.size
        }
        if (ep.inSpeech) for (k in uttStart until covered.size) covered[k] = true
        return Run(starts, ends, ep.inSpeech, highest, covered)
    }

    private val hangoverMs = EndpointConfig().hangoverMs

    /** One cell of the table, and whether the scene's expectation holds. */
    private fun judge(s: BackgroundScenes.Scene, r: Run): Pair<String, Boolean> {
        val userEnd = if (s.userEnd >= 0) s.userEnd / 16 else -1
        if (userEnd < 0) {
            val what = if (r.starts.isEmpty()) "no start" else "starts at ${r.starts.first()} ms, ${r.starts.size} utterances${if (r.openAtEnd) ", still open" else ""}"
            return what to (s.expect != Expect.NO_START || r.starts.isEmpty())
        }
        if (r.starts.none { it < userEnd }) return "user not heard" to false
        val end = r.ends.firstOrNull { it >= userEnd }
        val later = r.starts.count { it > userEnd }
        val from = if (s.expect == Expect.END_AFTER_NOISE) s.noiseAt / 16 else userEnd
        val ok = end != null && end - from <= hangoverMs + 500 && later == 0
        val what = (if (end == null) "never ends" else "ends ${end - userEnd} ms after the last word") + if (later > 0) ", $later more starts" else ""
        return what to ok
    }

    @Test
    fun theScenesBeforeAndAfter() {
        val jfk = jfk()
        val sb = StringBuilder("scene | off (0.1.7) | on, at the review | on, now\n")
        val failures = ArrayList<String>()
        for (s in BackgroundScenes.all(jfk)) {
            val off = judge(s, run(s.pcm, Mode.OFF))
            val review = judge(s, run(s.pcm, Mode.AT_REVIEW))
            val now = judge(s, run(s.pcm, Mode.NOW))
            sb.append("${s.name} | ${off.first} | ${review.first} | ${now.first}\n")
            if (!now.second) failures += "${s.name}: ${now.first} (expected ${s.expect})"
            // off, nothing in these scenes is loud enough for the energy detector: it hears none of them, the user included
            assertTrue(off.first == "no start" || off.first == "user not heard", "${s.name}, off: ${off.first}")
        }
        println("Background scenes, energy detector (continuous dictation):\n$sb")
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /** The cap and the background test, against the quiet-speech recordings and the scenes: what the constants were chosen from. */
    @Test
    fun theCapAndTheBackgroundTestWereChosenFromTheseNumbers() {
        val jfk = jfk()
        val ref = BooleanArray(jfk.size / 512) { f -> var s = 0.0; for (i in f * 512 until f * 512 + 512) s += jfk[i] * jfk[i]; sqrt(s / 512) > 0.05 }
        val sb = StringBuilder()
        val scenes = BackgroundScenes.all(jfk).filter { it.userEnd < 0 }
        for ((cap, snr) in listOf(16f to 3f, 12.6f to 3f, 10f to 3f, 8f to 3f, 6f to 3f, 16f to 5.6f)) {
            sb.append("cap x$cap, syllables ${"%.1f".format(snr)}x the background:\n")
            for (noise in listOf(0f, 0.0005f)) for (level in listOf(-32.0, -38.0, -44.0)) {
                val r = run(SpeechSample.scene(jfk, level, noise), Mode.NOW, cap, snr)
                var hit = 0
                var n = 0
                for (k in ref.indices) if (ref[k]) { n++; if (r.covered[31 + k]) hit++ }
                sb.append("  jfk %3.0f dB%s: start %s, coverage %.0f%%\n".format(level, if (noise > 0f) " + noise -66 dBFS" else "", r.starts.firstOrNull()?.let { "${it - 1000} ms" } ?: "never", 100.0 * hit / n))
            }
            for (s in scenes) sb.append("  ${s.name}: ${judge(s, run(s.pcm, Mode.NOW, cap, snr)).first}\n")
        }
        println(sb)
    }

    // ---- the whole session ------------------------------------------------------------------------------------------------

    private class Source(private val pcm: FloatArray) : AudioSource {
        private var pos = 0
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int {
            for (i in 0 until count) {
                val p = pos + i
                buffer[i] = if (p < pcm.size) pcm[p] else if (p % 2 == 0) 1e-4f else -1e-4f
            }
            pos += count
            return count
        }
        override fun stop() {}
    }

    private class Counting : Recognizer {
        val calls = AtomicInteger()
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription {
            calls.incrementAndGet()
            return Transcription("words", "en")
        }
        override fun cancel() {}
        override fun abort(ticket: Int) {}
        override fun close() {}
    }

    private class Ends : SessionListener {
        val ended = CountDownLatch(1)
        @Volatile var reason: EndReason? = null
        override fun onReady() {}
        override fun onSpeechStarted() {}
        override fun onPartial(text: String) {}
        override fun onFinal(text: String, language: String?, utterance: Int) {}
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) {}
        override fun onEnded(reason: EndReason) { this.reason = reason; ended.countDown() }
    }

    @Test
    fun theWholeSessionEndsAfterTheUserWhateverFollows() {
        val jfk = jfk()
        for (s in BackgroundScenes.all(jfk).filter { it.expect == Expect.END_AFTER_USER || it.expect == Expect.END_AFTER_NOISE }) {
            val rec = Counting()
            val l = Ends()
            // continuous, ending 3 s after the last utterance: babble, taps or a fan that kept an utterance open would run it
            // to the 60 s limit (MAX_DURATION) or add utterances
            val cfg = SessionConfig(partials = false, continuous = true, idleAfterFinalMs = 3_000, quietSpeech = true)
            DictationSession(cfg, Source(s.pcm), EnergyVad(512), { rec }, DictationTextCleaner { r, _ -> r }, l).start()
            assertTrue(l.ended.await(30, TimeUnit.SECONDS))
            assertEquals(EndReason.DONE, l.reason, s.name)
            assertEquals(3, rec.calls.get(), "${s.name}: the recording's three utterances and nothing else")
        }
    }

    @Test
    fun theRecordingAfterLoudSoundsAndADropIsHeard() {
        // the emulator's lock-out scenes (QuietSpeech.lockouts, there through Silero) with the recording: three knocks at 0.05
        // before the user at -34 dB, five barks at 0.03 during them, and the user close (-14 dB) then further away (-34 dB);
        // the recording pauses for 1.1 s where the drop is, so the way back down must follow the user across that pause
        val jfk = jfk()
        val lead = 16_000
        val n = lead + jfk.size + 4 * 16_000
        fun scaled(db: Double, from: Int = 0, to: Int = jfk.size) = FloatArray(to - from) { jfk[from + it] * Math.pow(10.0, db / 20).toFloat() }
        fun knocks(at: Int, count: Int, level: Float): FloatArray {
            val out = FloatArray(n)
            val len = 150 * 16
            for (q in 0 until count) for (i in 0 until len) {
                val p = at + q * 350 * 16 + i
                if (p < n) out[p] += level * 1.4142135f * kotlin.math.sin(Math.PI * i / len).toFloat() * kotlin.math.sin(2 * Math.PI * 400 * i / 16_000).toFloat()
            }
            return out
        }
        fun voiced(at: Int): BooleanArray {
            val v = BooleanArray(n / 512)
            var f = 0
            while (f + 512 <= jfk.size) { if (BackgroundScenes.rms(jfk, f, f + 512) > 0.1f && (at + f) / 512 < v.size) v[(at + f) / 512] = true; f += 512 }
            return v
        }
        fun mix(vararg parts: Pair<Int, FloatArray>): FloatArray {
            val out = FloatArray(n)
            for ((at, p) in parts) for (i in p.indices) if (at + i < n) out[at + i] += p[i]
            return out
        }
        fun heard(r: Run, v: BooleanArray): Double = v.indices.count { v[it] && r.covered.getOrElse(it) { false } }.toDouble() / v.count { it }
        val room = BackgroundScenes.noise(n, 0.0002f, 11)
        val split = 5 * 16_000
        val scenes = listOf(
            Triple("3 knocks at 0.05, then the user", mix(0 to room, 0 to knocks(4_000, 3, 0.05f), lead + 4_000 to scaled(-34.0)), voiced(lead + 4_000)),
            Triple("the user, 5 barks at 0.03 at 5 s", mix(0 to room, lead to scaled(-34.0), 0 to knocks(lead + split, 5, 0.03f)), voiced(lead)),
            Triple("the user close (-14 dB), then further away (-34 dB) from 5 s", mix(0 to room, lead to scaled(-14.0, 0, split), lead + split to scaled(-34.0, split)), voiced(lead)),
        )
        for ((name, scene, v) in scenes) {
            val off = heard(run(scene, Mode.OFF), v)
            val on = heard(run(scene, Mode.NOW), v)
            println("loud sounds, the recording: $name: off heard ${"%.0f".format(off * 100)}%; on heard ${"%.0f".format(on * 100)}%")
            assertTrue(on >= 0.9, "$name: on heard ${on * 100}%")
        }
    }
}
