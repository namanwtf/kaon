package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.audio.TalkerGate
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * The rule of "Hear quieter speech": the gain may only add speech. Over every scene of [SyntheticScenes] (the loud sounds,
 * pauses and other voices of [LoudSoundsAndPausesTest] and the fifth review), of [BackgroundScenes] and the recording's
 * lock-out scenes, with the energy detector and with a far more sensitive stand-in for a neural one, everything of the
 * user's speech the session gives the model with the switch off, it also gives it with the switch on: but for 2 frames at
 * the edges of an utterance.
 *
 * The session's loop as [DictationSession] runs it (continuous, 3 s idle after a final), down to what its buffer holds:
 * the preroll, how far a start reaches back, the tail it trims, the chunk's frames after an event left unseen (with the
 * switch on, those after an end kept for the next utterance).
 */
class TheGainNeverHearsLessTest {

    private val frame = 512

    /** Per frame of [pcm]: whether it is in an utterance the session gives the model. */
    private fun covered(pcm: FloatArray, detector: SpeechDetector, on: Boolean): BooleanArray {
        val n = frame * 4
        val chunk = FloatArray(n)
        val raw = FloatArray(n)
        val heard = FloatArray(n)
        val probs = FloatArray(4)
        val gain = SpeechGain(frame)
        val talker = TalkerGate()
        val ep = Endpointer(EndpointConfig())
        val preroll = ep.prerollSamples(frame)
        val waitingKeep = if (on) preroll + TalkerGate.MAX_BACK * frame else preroll
        val tailTrim = (EndpointConfig().hangoverMs - 250) * 16
        val samples = BooleanArray(pcm.size)
        detector.reset()
        var bufStart = 0
        var pos = 0
        loop@ while (pos + n <= pcm.size) {
            System.arraycopy(pcm, pos, chunk, 0, n)
            if (on) {
                System.arraycopy(chunk, 0, raw, 0, n)
                gain.process(chunk, n)
                talker.prepare(gain, raw, chunk, heard, n, frame)
            }
            val got = detector.process(if (on) heard else chunk, n, probs)
            val bufEnd = pos + n
            var event = Endpointer.Event.NONE
            var forced = -1
            var at = got
            for (i in 0 until got) {
                val p = if (on) talker.filter(probs[i], gain, i, ep.inSpeech) else probs[i]
                val force = on && talker.takeStart()
                if (force) forced = i
                val e = if (force) ep.forceStart((talker.startBack - i).coerceAtLeast(0)) else ep.onFrame(p)
                if (e != Endpointer.Event.NONE) { event = e; at = i; break }
            }
            when (event) {
                Endpointer.Event.SPEECH_STARTED -> {
                    val back = if (forced >= 0) (talker.startBack - forced).coerceAtLeast(0) * frame else 0
                    bufStart = maxOf(bufStart, bufEnd - (preroll + back + n))
                }
                Endpointer.Event.SPEECH_ENDED, Endpointer.Event.MAX_LENGTH -> {
                    val end = if (event == Endpointer.Event.SPEECH_ENDED) maxOf(bufEnd - tailTrim, bufStart + frame) else bufEnd
                    for (k in bufStart until minOf(end, pcm.size)) samples[k] = true
                    bufStart = if (on && event == Endpointer.Event.SPEECH_ENDED) bufEnd - (n - (at + 1) * frame) else bufEnd
                    ep.reset()
                    ep.setNoSpeechTimeoutMs(3_000)
                }
                Endpointer.Event.NO_SPEECH_TIMEOUT -> break@loop
                Endpointer.Event.NONE -> {}
            }
            if (!ep.inSpeech) bufStart = maxOf(bufStart, bufEnd - waitingKeep)
            pos += n
        }
        if (ep.inSpeech) for (k in bufStart until minOf(pos, pcm.size)) samples[k] = true
        return BooleanArray(pcm.size / frame) { samples[it * frame + frame / 2] }
    }

    /** The user's frames the switch off gives the model and on does not, but for 2 frames at an utterance's edge. */
    private fun lost(user: BooleanArray, off: BooleanArray, on: BooleanArray): List<Int> {
        fun edge(c: BooleanArray, k: Int) = (maxOf(1, k - 2)..minOf(c.size - 1, k + 2)).any { c[it] != c[it - 1] }
        return user.indices.filter { user[it] && off[it] && !on[it] && !edge(off, it) && !edge(on, it) }
    }

    private class Case(val name: String, val pcm: FloatArray, val user: BooleanArray)

    private fun cases(): List<Case> {
        val list = ArrayList<Case>()
        for (s in SyntheticScenes.all()) list += Case(s.name, s.pcm, s.user)
        val jfk = SpeechSample.jfk
        if (System.getenv("CI") != null) assertNotNull(jfk, "samples/jfk.wav: run tools/voice/checkout_whisper.sh")
        if (jfk != null) {
            for (s in BackgroundScenes.all(jfk)) if (s.userEnd >= 0) list += Case(s.name, s.pcm, BackgroundScenes.speaking(jfk, BackgroundScenes.RATE, s.pcm.size))
            for (s in BackgroundScenes.lockouts(jfk)) list += Case(s.name, s.pcm, s.user)
        }
        return list
    }

    @Test
    fun theSwitchOnGivesTheModelAllOfTheUsersSpeechThatOffDoes() {
        val cases = cases()
        assumeTrue(cases.isNotEmpty())
        val failures = ArrayList<String>()
        for ((detectorName, detector) in listOf<Pair<String, () -> SpeechDetector>>("energy" to { EnergyVad(frame) }, "sensitive" to { SyntheticScenes.SensitiveVad(frame) })) {
            var offTotal = 0
            var onTotal = 0
            for (c in cases) {
                val off = covered(c.pcm, detector(), on = false)
                val on = covered(c.pcm, detector(), on = true)
                val userOff = c.user.indices.count { c.user[it] && off.getOrElse(it) { false } }
                val userOn = c.user.indices.count { c.user[it] && on.getOrElse(it) { false } }
                offTotal += userOff
                onTotal += userOn
                val lost = lost(c.user, off, on)
                val line = "$detectorName, ${c.name}: the user's ${c.user.count { it }} frames, off gives the model $userOff, on $userOn, lost ${lost.size}"
                if (lost.isNotEmpty()) failures += "$line (frames ${lost.take(8)})"
                if (lost.isNotEmpty() || userOn < userOff) println(line)
            }
            println("$detectorName detector, ${cases.size} scenes: the user's frames given to the model: off $offTotal, on $onTotal")
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }
}
