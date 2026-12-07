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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Hear quieter speech" through the whole session (energy detector, continuous dictation unless said otherwise) with the
 * second review's scenes: a loud sound at the start of a dictation, then a quiet user (it must not lock the user out); a
 * loud sound in the middle of quiet speech (the user must stay heard); a quiet first word, a pause, then the rest (the first
 * word must be in the utterance). Synthetic speech: syllables of a tone under a sine envelope, 220 ms each every 300 ms, in
 * a -74 dBFS room; a cough is a 150 ms burst of decaying noise.
 */
class LoudSoundsAndPausesTest {

    private val rate = 16_000

    private fun room(n: Int, seed: Int = 1) = SyntheticScenes.room(n, seed)

    private fun talk(x: FloatArray, fromMs: Int, toMs: Int, rms: Float, hz: Double = 220.0, syllableMs: Int = 220, periodMs: Int = 300) =
        SyntheticScenes.talk(x, fromMs, toMs, rms, hz, syllableMs, periodMs)

    private fun knock(x: FloatArray, atMs: Int, rms: Float) = SyntheticScenes.knock(x, atMs, rms)

    private fun cough(x: FloatArray, atMs: Int, rms: Float) = SyntheticScenes.cough(x, atMs, rms)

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

    /** Keeps the audio of every utterance it is given. */
    private class Keeping : Recognizer {
        val utterances: MutableList<FloatArray> = Collections.synchronizedList(ArrayList())
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription {
            utterances += pcm.copyOf(length)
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

    private class Outcome(val reason: EndReason?, val utterances: List<FloatArray>) {
        val seconds: Double get() = utterances.sumOf { it.size } / 16_000.0
        override fun toString() = "$reason, ${utterances.size} utterances, ${"%.2f".format(seconds)} s given to the model"
    }

    private fun dictate(pcm: FloatArray, quietSpeech: Boolean, continuous: Boolean = true, sensitive: Boolean = false): Outcome {
        val rec = Keeping()
        val l = Ends()
        val cfg = SessionConfig(partials = false, continuous = continuous, idleAfterFinalMs = 3_000, quietSpeech = quietSpeech)
        val detector = if (sensitive) SyntheticScenes.SensitiveVad(512) else EnergyVad(512)
        DictationSession(cfg, Source(pcm), detector, { rec }, DictationTextCleaner { r, _ -> r }, l).start()
        assertTrue(l.ended.await(60, TimeUnit.SECONDS))
        return Outcome(l.reason, ArrayList(rec.utterances))
    }

    private val sounds: List<Pair<String, (FloatArray, Int, Float) -> Unit>> = listOf(
        "a cough" to { x, at, rms -> cough(x, at, rms) },
        "a knock" to { x, at, rms -> knock(x, at, rms) },
    )

    @Test
    fun aLoudSoundAtTheStartDoesNotLockTheUserOut() {
        // the review's probe: a sound at the start of a dictation (at gain 1: loud enough on its own), then the user talking
        // from 1.5 s to 11 s
        for ((name, sound) in sounds) for ((user, level) in listOf(0.02f to 0.15f, 0.008f to 0.05f, 0.004f to 0.05f, 0.004f to 0.15f)) {
            val pcm = room(15 * rate)
            sound(pcm, 1_000, level)
            talk(pcm, 1_500, 11_000, user)
            val on = dictate(pcm, quietSpeech = true)
            val off = dictate(pcm, quietSpeech = false)
            val what = "the user at $user after $name at $level"
            println("$what: on $on; off $off")
            assertEquals(EndReason.DONE, on.reason, "$what: on $on")
            // all of the user's 9.5 s reaches the model, in as few utterances as without the gain (which also keeps the sound
            // before the user when it started on it)
            assertTrue(on.seconds >= 9.5, "$what: on $on")
            if (off.seconds >= 9.5) assertTrue(on.utterances.size <= off.utterances.size, "$what: on $on, off $off")
        }
    }

    @Test
    fun aLoudSoundInTheMiddleOfQuietSpeechLeavesTheUserHeard() {
        // the review's probe: the user at arm's length (0.004, and further away at 0.002) from 1 s to 11 s, a sound at 0.15 in
        // the middle; in one utterance (the dictation ends with it) and continuous
        for ((name, sound) in sounds) for (user in listOf(0.004f, 0.002f)) for (at in listOf(5_000, 6_000)) {
            val pcm = room(15 * rate)
            talk(pcm, 1_000, 11_000, user)
            sound(pcm, at, 0.15f)
            for (continuous in listOf(true, false)) {
                val on = dictate(pcm, quietSpeech = true, continuous = continuous)
                val what = "the user at $user, $name at $at ms, ${if (continuous) "continuous" else "one utterance"}"
                println("$what: $on")
                assertEquals(EndReason.DONE, on.reason, what)
                assertEquals(1, on.utterances.size, "$what ended the utterance: $on")
                assertTrue(on.seconds >= 10.0, "$what: speech dropped: $on")
            }
        }
    }

    private fun knocks(x: FloatArray, atMs: Int, count: Int, rms: Float) = SyntheticScenes.knocks(x, atMs, count, rms)

    /** Checks that the user, talking for [userMs] in all, reached the model: most of it, in at most two utterances, and no less than without the gain. */
    private fun assertHeard(what: String, on: Outcome, off: Outcome, userMs: Int) {
        println("$what: on $on; off $off")
        assertEquals(EndReason.DONE, on.reason, "$what: on $on")
        assertTrue(on.utterances.size <= 2, "$what: on $on")
        assertTrue(on.seconds >= 0.9 * userMs / 1000.0, "$what: on $on")
        assertTrue(on.seconds >= off.seconds - 0.7, "$what: on $on, off $off")
    }

    @Test
    fun sharpSoundsUnderTheGainsTargetBeforeTheUserDoNotLockThemOut() {
        // the third review's probe: sounds quiet enough for the gain to lift (knocks, a dog) set the user's level; the user,
        // quieter still, must bring it back down
        for (user in listOf(0.004f, 0.008f)) for (level in listOf(0.02f, 0.05f)) for (count in listOf(3, 5)) {
            val pcm = room(15 * rate)
            knocks(pcm, 500, count, level)
            val from = 600 + count * 350
            talk(pcm, from, 11_000, user)
            assertHeard("$count knocks at $level, then the user at $user", dictate(pcm, true), dictate(pcm, false), 11_000 - from)
        }
    }

    @Test
    fun sharpSoundsDuringQuietSpeechDoNotCutTheUserOff() {
        for (level in listOf(0.02f, 0.03f, 0.05f)) {
            val pcm = room(15 * rate)
            talk(pcm, 500, 11_000, 0.004f)
            knocks(pcm, 5_000, 5, level)
            assertHeard("the user at 0.004, 5 barks at $level in the middle", dictate(pcm, true), dictate(pcm, false), 10_500)
        }
    }

    @Test
    fun aUserWhoPutsThePhoneDownIsStillHeard() {
        // the third review's probe: the user starts close (lifted at gain 2-4) and carries on after putting the phone down,
        // mid-sentence or after a pause
        for ((near, far) in listOf(0.05f to 0.004f, 0.03f to 0.003f, 0.02f to 0.002f)) {
            val pcm = room(15 * rate)
            talk(pcm, 1_000, 6_000, near)
            talk(pcm, 6_000, 11_000, far)
            assertHeard("the user at $near, then at $far mid-sentence", dictate(pcm, true), dictate(pcm, false), 10_000)
            // a pause within a phrase (0.5 or 0.8 s) while putting it down: the quieter speech follows on from the user's, and
            // is theirs
            for (pause in listOf(500, 800)) {
                val paused = room(16 * rate)
                talk(paused, 1_000, 6_000, near)
                talk(paused, 6_000 + pause, 11_000 + pause, far)
                assertHeard("the user at $near, a ${pause / 1000.0} s pause, then at $far", dictate(paused, true), dictate(paused, false), 10_000)
            }
            // after a long pause (1.5 s) it cannot be told from someone else who starts talking (the next test): not
            // lifted, so heard exactly as without the gain, until the user comes back within 12 dB of their level
            val long = room(16 * rate)
            talk(long, 1_000, 6_000, near)
            talk(long, 7_500, 12_500, far)
            val on = dictate(long, true)
            val off = dictate(long, false)
            println("the user at $near, a 1.5 s pause, then at $far: on $on; off $off")
            assertEquals(EndReason.DONE, on.reason)
            assertTrue(on.seconds >= off.seconds - 0.1, "on $on, off $off")
        }
    }

    @Test
    fun afterAPauseTheGainNeverHearsLessThanWithoutIt() {
        // the fifth review: sound the gate takes for the user's level (three knocks, or the user close to the phone), a pause
        // that ends what follows on from it, then a quieter user. The gate does not lift them; a detector that hears them
        // without the gain (the sensitive one: a stand-in for Silero) must hear them as with the switch off
        for (sensitive in listOf(false, true)) {
            for (user in listOf(0.008f, 0.012f)) for (level in listOf(0.03f, 0.05f)) for (gap in listOf(1_500, 3_000)) {
                val pcm = room(16 * rate)
                knocks(pcm, 500, 3, level)
                val from = 500 + 3 * 350 + gap
                talk(pcm, from, from + 8_000, user)
                val on = dictate(pcm, true, sensitive = sensitive)
                val off = dictate(pcm, false, sensitive = sensitive)
                val what = "${if (sensitive) "sensitive" else "energy"}: 3 knocks at $level, $gap ms, then the user at $user"
                println("$what: on $on; off $off")
                assertEquals(EndReason.DONE, on.reason, what)
                assertTrue(on.seconds >= off.seconds - 0.1, "$what: on $on, off $off")
                if (sensitive) assertTrue(on.seconds >= 7.5, "$what: the user's 8 s: on $on")
            }
            for ((near, far) in listOf(0.05f to 0.008f, 0.03f to 0.006f)) for (gap in listOf(1_500, 2_500)) {
                val pcm = room(16 * rate)
                talk(pcm, 500, 4_000, near)
                talk(pcm, 4_000 + gap, 12_000, far)
                val on = dictate(pcm, true, sensitive = sensitive)
                val off = dictate(pcm, false, sensitive = sensitive)
                val what = "${if (sensitive) "sensitive" else "energy"}: the user at $near, $gap ms, then at $far"
                println("$what: on $on; off $off")
                assertEquals(EndReason.DONE, on.reason, what)
                assertTrue(on.seconds >= off.seconds - 0.1, "$what: on $on, off $off")
            }
        }
    }

    @Test
    fun someoneElseWhoTalksAfterTheUserDoesNotTakeOver() {
        // the fourth review's probe: the user at 0.014 (lifted about x5.7) from 0.5 to 4 s, then from 5.5 s one other voice in
        // the quiet room, 14 or 18 dB under them, for 13.5 s; without the gain it is never heard
        for (db in listOf(14, 18)) for (gap in listOf(1_000, 1_200, 1_300, 1_500, 2_500)) {
            val pcm = room(22 * rate)
            talk(pcm, 500, 4_000, 0.014f) // the last syllable ends at 3.92 s
            talk(pcm, 3_920 + gap, 19_000, 0.014f * Math.pow(10.0, -db / 20.0).toFloat(), periodMs = 340)
            val on = dictate(pcm, true)
            val off = dictate(pcm, false)
            println("the user, then one other voice $db dB under from ${gap / 1000.0} s after them: on $on; off $off")
            // (1 s after the user's last syllable, as within a phrase, it is taken for them: docs/VOICE.md)
            if (gap < 1_200) continue
            assertEquals(EndReason.DONE, on.reason)
            assertEquals(1, on.utterances.size, "the other voice started an utterance: $on")
            assertTrue(on.seconds <= off.seconds + 0.5, "the other voice reached the model: on $on, off $off")
        }
    }

    @Test
    fun anUtteranceThatReachedBackStillFitsTheModelsWindow() {
        // a quiet first word, a long pause, then 40 s of speech without one: the start reaches back to the first word, and
        // the utterance is still cut at the endpointer's maximum, under Whisper's 30 s
        val pcm = room(50 * rate)
        talk(pcm, 1_000, 1_350, 0.004f, hz = 1_000.0, syllableMs = 350, periodMs = 350)
        talk(pcm, 2_750, 45_000, 0.004f)
        val on = dictate(pcm, true)
        println("a first word, a 1.4 s pause, 42 s of speech: $on; lengths ${on.utterances.map { "%.2f".format(it.size / 16_000.0) }}; " +
            "the first word's frames in the first utterance ${on.utterances.firstOrNull()?.let { firstWordFrames(it) }}")
        assertTrue(on.utterances.first().let { firstWordFrames(it) } >= 9, "the start did not reach back to the first word: $on")
        assertTrue(on.utterances.first().size >= 27 * rate, "cut at the maximum: $on")
        for (u in on.utterances) assertTrue(u.size <= 30 * rate, "${u.size / 16_000.0} s is over the model's 30 s window")
    }

    @Test
    fun tapsBeforeTheUserNeitherStartAnUtteranceNorReachIntoIt() {
        // the third review's probe: a train of taps (60 ms, every 400 ms) at 0.006 before a quiet user speaks
        val pcm = room(10 * rate)
        var t = 300
        while (t < 2_500) { talk(pcm, t, t + 60, 0.006f, hz = 1_000.0, syllableMs = 60, periodMs = 60); t += 400 }
        talk(pcm, 3_000, 7_000, 0.006f)
        val on = dictate(pcm, true)
        println("taps, then the user at 0.006 from 3 s: $on; its taps in the first utterance ${on.utterances.firstOrNull()?.let { firstWordFrames(it) }}")
        assertEquals(1, on.utterances.size, "$on")
        assertTrue(on.seconds in 4.0..5.0, "the utterance is the user's 4 s and its preroll, not the taps: $on")
    }

    /** Frames of [x] (512 samples) whose 1 kHz component carries most of their energy: the first word's. */
    private fun firstWordFrames(x: FloatArray): Int {
        var n = 0
        var f = 0
        while (f + 512 <= x.size) {
            var re = 0.0
            var im = 0.0
            var e = 0.0
            for (i in 0 until 512) {
                val v = x[f + i].toDouble()
                re += v * cos(2 * PI * 1_000 * i / rate)
                im += v * sin(2 * PI * 1_000 * i / rate)
                e += v * v
            }
            val rms = sqrt(e / 512)
            val tone = sqrt(re * re + im * im) * 2 / 512 / sqrt(2.0) // the RMS of the 1 kHz component
            if (tone > 0.7 * rms) n++ // a ratio: the gains on the way to the model do not change it, the room never reaches it
            f += 512
        }
        return n
    }

    @Test
    fun aQuietFirstWordBeforeAPauseIsInTheUtterance() {
        // "Okay ... send a message": a first word (a 1 kHz tone, so it can be found in what the model gets) at 0.004 before the
        // gain has risen, a pause, then the rest at 220 Hz. The first word raises the gain; the detector hears the next one.
        for (wordMs in listOf(200, 350)) for (pauseMs in listOf(300, 500, 700, 1_100, 1_400)) {
            val pcm = room(10 * rate)
            talk(pcm, 1_000, 1_000 + wordMs, 0.004f, hz = 1_000.0, syllableMs = wordMs, periodMs = wordMs)
            talk(pcm, 1_000 + wordMs + pauseMs, 6_000, 0.004f)
            val on = dictate(pcm, quietSpeech = true)
            val first = on.utterances.firstOrNull()
            val wordStart = 1_000 * rate / 1000
            val word = pcm.copyOfRange(wordStart - 512, wordStart + wordMs * rate / 1000 + 512)
            val inScene = firstWordFrames(word)
            val inUtterance = first?.let { firstWordFrames(it) } ?: 0
            println("first word $wordMs ms, pause $pauseMs ms: $on; its frames in the scene $inScene, in the first utterance $inUtterance")
            assertEquals(EndReason.DONE, on.reason)
            assertTrue(inScene >= wordMs / 32 - 2, "the probe finds the word in the scene ($inScene)")
            // (one frame of slack: the utterance's frames need not line up with the scene's)
            assertTrue(inUtterance >= inScene - 1, "first word $wordMs ms, pause $pauseMs ms: only $inUtterance of its $inScene frames reached the model")
        }
    }
}
