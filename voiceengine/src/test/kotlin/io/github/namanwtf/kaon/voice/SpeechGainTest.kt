package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.audio.UtteranceLevel
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechGainTest {

    /** Speech-like syllables: a 220 Hz tone at [amp] in 160 ms bursts (raised-cosine edges) with 90 ms gaps. */
    private fun syllables(ms: Int, amp: Float): FloatArray = FloatArray(ms * 16) { i ->
        val t = i % 4_000 // 250 ms period
        if (t >= 2_560) 0f else {
            val env = sin(PI * t / 2_560).toFloat()
            amp * env * sin(2 * PI * 220 * i / 16_000).toFloat()
        }
    }

    private fun noise(ms: Int, rms: Float, seed: Int = 1): FloatArray {
        val r = Random(seed)
        val a = rms * 1.7320508f
        return FloatArray(ms * 16) { (r.nextFloat() * 2f - 1f) * a }
    }

    private fun plus(a: FloatArray, b: FloatArray) = FloatArray(maxOf(a.size, b.size)) { (if (it < a.size) a[it] else 0f) + (if (it < b.size) b[it] else 0f) }

    /** Runs [g] over [x] in 2048-sample chunks, as the session does; returns the output and the gain after each chunk. */
    private fun run(g: SpeechGain, x: FloatArray): Pair<FloatArray, FloatArray> {
        val out = x.copyOf()
        val gains = FloatArray(x.size / 2048 + 1)
        val c = FloatArray(2048)
        var pos = 0
        var k = 0
        while (pos < out.size) {
            val n = minOf(2048, out.size - pos)
            System.arraycopy(out, pos, c, 0, n)
            g.process(c, n)
            System.arraycopy(c, 0, out, pos, n)
            gains[k++] = g.gain
            pos += n
        }
        return out to gains
    }

    private fun rms(x: FloatArray, from: Int, to: Int): Float {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from)).toFloat()
    }

    /** RMS of the loudest 32 ms frame between [from] and [to]. */
    private fun loudest(x: FloatArray, from: Int, to: Int): Float {
        var best = 0f
        var f = from
        while (f + 512 <= to) { best = maxOf(best, rms(x, f, f + 512)); f += 512 }
        return best
    }

    @Test fun digitalSilenceAndSteadyNoiseStayExactlyAsTheyWere() {
        val x = plus(FloatArray(16_000), noise(10_000, 0.0003f)).let { FloatArray(8_000) + it } // zeros, then a quiet room
        val (out, gains) = run(SpeechGain(), x)
        assertContentEquals(x, out)
        assertTrue(gains.all { it == 1f })
    }

    @Test fun loudSpeechIsUntouchedSampleForSample() {
        val x = plus(noise(500, 0.0005f), FloatArray(0)) + plus(syllables(5_000, 0.3f), noise(5_000, 0.0005f, seed = 2))
        val (out, gains) = run(SpeechGain(), x)
        assertContentEquals(x, out)
        assertTrue(gains.all { it == 1f })
    }

    @Test fun quietSpeechIsBroughtUpToTheTargetWithinTheCap() {
        // syllables whose loudest frames are at RMS 0.014 (-37 dBFS): lifted to the target; at 0.0028 (-51 dBFS): by the cap
        for ((amp, expectCap) in listOf(0.02f to false, 0.004f to true)) {
            val lead = noise(1_000, 0.0002f)
            val x = lead + plus(syllables(6_000, amp), noise(6_000, 0.0002f, seed = 3))
            val (out, gains) = run(SpeechGain(), x)
            val inLoud = loudest(x, 16_000 + 3 * 16_000, x.size)
            val outLoud = loudest(out, 16_000 + 3 * 16_000, out.size)
            val g = outLoud / inLoud
            if (expectCap) assertTrue(abs(g - SpeechGain.MAX_GAIN) < 0.1f, "amp $amp: gain $g")
            else assertTrue(abs(outLoud - SpeechGain.TARGET) < 0.015f, "amp $amp: speech came out at $outLoud")
            assertTrue(gains.all { it in 1f..SpeechGain.MAX_GAIN })
            // the lead before any speech: untouched
            assertContentEquals(x.copyOfRange(0, 16_000), out.copyOfRange(0, 16_000))
        }
    }

    @Test fun theGainIsUpWithinTheFirstFewSyllables() {
        val x = noise(500, 0.0002f) + plus(syllables(2_000, 0.004f), noise(2_000, 0.0002f, seed = 4))
        val (_, gains) = run(SpeechGain(), x)
        // 0.5 s lead (4 chunks), then the first syllable confirms in its gap at about 220 ms, and the gain climbs 6 dB a frame
        val half = (0.5 + 0.6) * 16_000 / 2048
        assertTrue(gains[half.toInt()] >= 8f, "gain ${gains.toList()}")
    }

    @Test fun aNoiseThatSwitchesOnIsNeverTakenForAVoice() {
        // a quiet room, then a fan 20 dB louder (-50 dBFS) for 5 s, then quiet again: no syllable, no gain
        val x = noise(2_000, 0.0003f, seed = 5) + noise(5_000, 0.003f, seed = 6) + noise(2_000, 0.0003f, seed = 7)
        val (out, gains) = run(SpeechGain(), x)
        assertTrue(gains.all { it == 1f }, "gain ${gains.toList()}")
        assertContentEquals(x, out)
    }

    @Test fun aNoiseThatSwitchesOnAfterQuietSpeechIsHeldDownWithinAFewHundredMilliseconds() {
        // the review's case: quiet speech in a quiet room has the gain at the cap; half a second after the last syllable a fan
        // 24 dB above the room switches on. It never dips, so it is lifted for at most HOLD_FRAMES (and the fall), then it is
        // held to the ceiling as the room it now is.
        val speech = noise(500, 0.0002f) + plus(syllables(3_000, 0.004f), noise(3_000, 0.0002f, seed = 9))
        val gap = noise(500, 0.0002f, seed = 10)
        val fan = noise(4_000, 0.003f, seed = 11)
        val x = speech + gap + fan
        val (out, gains) = run(SpeechGain(), x)
        val fanAt = speech.size + gap.size
        assertTrue(gains[fanAt / 2048 - 1] >= 8f, "the gain was up before the fan: ${gains[fanAt / 2048 - 1]}")
        var lifted = 0
        var f = fanAt
        while (f + 512 <= x.size) {
            if (rms(out, f, f + 512) > SpeechGain.NOISE_CEILING * 1.5f) lifted++
            f += 512
        }
        assertTrue(lifted <= SpeechGain.HOLD_FRAMES + 4, "the fan was lifted for $lifted frames")
        for (c in (fanAt + 8_000) / 2048 until x.size / 2048) {
            val r = rms(out, c * 2048, c * 2048 + 2048)
            assertTrue(r <= SpeechGain.NOISE_CEILING * 1.15f, "the fan at ${c * 128} ms came out at $r")
        }
    }

    @Test fun theFramesOfTheLastChunkAreReportedBeforeTheGain() {
        val g = SpeechGain()
        val x = noise(500, 0.0002f) + plus(syllables(2_000, 0.004f), noise(2_000, 0.0002f, seed = 12))
        val c = FloatArray(2048)
        var syllables = 0
        var lifted = 0
        var pos = 0
        while (pos + 2048 <= x.size) {
            System.arraycopy(x, pos, c, 0, 2048)
            g.process(c, 2048)
            assertEquals(4, g.frames)
            for (k in 0 until 4) {
                assertEquals(rms(x, pos + k * 512, pos + k * 512 + 512), g.frameLevel(k), 1e-6f) // before the gain
                if (g.frameSyllable(k) > 0f) syllables++
                if (g.frameGain(k) > 1f) lifted++
                assertTrue(g.frameGain(k) in 1f..SpeechGain.MAX_GAIN)
            }
            pos += 2048
        }
        assertTrue(syllables >= 4, "syllables confirmed: $syllables")
        assertTrue(lifted > 0)
    }

    @Test fun aMurmurThatNeverStandsOutOfItsOwnBackgroundIsNotLifted() {
        // many overlapping "syllables" at random (a crowd): each rises and falls, but the frames under them never fall back to
        // the room, so none stands 10 dB out of the background and the gain stays 1
        val r = Random(13)
        val n = 10_000 * 16
        val x = FloatArray(n)
        repeat(400) {
            val at = r.nextInt(n - 4_000)
            val amp = 0.0008f + r.nextFloat() * 0.0008f
            for (i in 0 until 2_560) x[at + i] += amp * sin(PI * i / 2_560).toFloat() * sin(2 * PI * (150 + r.nextInt(150)) * i / 16_000).toFloat()
        }
        val (out, gains) = run(SpeechGain(), plus(x, noise(10_000, 0.0002f, seed = 14)))
        assertTrue(gains.all { it == 1f }, "gain ${gains.max()}")
        assertEquals(out.size, n)
    }

    @Test fun boostedNoiseBetweenWordsStaysUnderTheCeiling() {
        // quiet speech over a noisy room (-50 dBFS): the gain is held down so the room comes out at most at the ceiling
        val x = noise(1_000, 0.003f) + plus(syllables(6_000, 0.01f), noise(6_000, 0.003f, seed = 8))
        val (out, _) = run(SpeechGain(), x)
        for (gap in 0 until 19) { // the 90 ms gaps between syllables, after the first second of speech
            val start = 16_000 + 16_000 + gap * 4_000 + 2_600
            assertTrue(rms(out, start, start + 1_300) <= SpeechGain.NOISE_CEILING * 1.3f, "gap $gap at ${rms(out, start, start + 1_300)}")
        }
    }

    @Test fun neverClipsNeverWrapsNeverMakesASampleQuieter() {
        // quiet speech brings the gain up, then the talker comes close and shouts at full scale
        val x = noise(500, 0.0002f) + syllables(3_000, 0.004f) + syllables(2_000, 0.99f) + syllables(1_000, 0.004f)
        val (out, _) = run(SpeechGain(), x)
        for (i in x.indices) {
            assertTrue(out[i].isFinite() && abs(out[i]) <= 1f, "sample $i: ${out[i]}")
            assertTrue(abs(out[i]) >= abs(x[i]) - 1e-7f, "sample $i quieter: ${x[i]} -> ${out[i]}")
            assertTrue(out[i] == 0f || x[i] == 0f || (out[i] > 0f) == (x[i] > 0f), "sample $i changed sign")
        }
    }

    @Test fun theGainChangesSmoothlyFromSampleToSample() {
        val x = noise(500, 0.0002f) + plus(syllables(3_000, 0.004f), noise(3_000, 0.0002f)) + syllables(1_000, 0.2f)
        val (out, _) = run(SpeechGain(), x)
        var prev = Float.NaN
        var worst = 0f
        for (i in x.indices) {
            if (abs(x[i]) < 0.001f || abs(out[i]) > SpeechGain.KNEE) { prev = Float.NaN; continue }
            val g = out[i] / x[i]
            if (!prev.isNaN()) worst = maxOf(worst, abs(g - prev))
            prev = g
        }
        // at most a 6 dB move over a 512-sample frame from the highest gain: under 0.016 per sample
        assertTrue(worst <= SpeechGain.MAX_GAIN / 512f + 1e-3f, "the gain jumped by $worst between two samples")
    }

    @Test fun resetForgetsEverything() {
        val g = SpeechGain()
        run(g, noise(500, 0.0002f) + plus(syllables(3_000, 0.004f), noise(3_000, 0.0002f)))
        assertTrue(g.gain > 1f)
        g.reset()
        assertEquals(1f, g.gain)
        assertEquals(0f, g.speechLevel)
        val x = noise(3_000, 0.0003f)
        assertContentEquals(x, run(g, x).first)
    }

    @Test fun processingAChunkAllocatesNothing() {
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val x = noise(500, 0.0002f) + plus(syllables(6_000, 0.004f), noise(6_000, 0.0002f)) + syllables(1_000, 0.99f)
        val g = SpeechGain()
        val c = FloatArray(2048)
        fun pass() {
            var pos = 0
            while (pos + 2048 <= x.size) { System.arraycopy(x, pos, c, 0, 2048); g.process(c, 2048); pos += 2048 }
        }
        repeat(20) { g.reset(); pass() } // warm up
        val id = Thread.currentThread().id
        val before = bean.getThreadAllocatedBytes(id)
        repeat(20) { g.reset(); pass() }
        val allocated = bean.getThreadAllocatedBytes(id) - before
        assertTrue(allocated < 2_048, "allocated $allocated bytes for ${20 * x.size / 2048} chunks")
    }

    // ---- UtteranceLevel --------------------------------------------------------------------------------------------------

    @Test fun aQuietUtteranceIsBroughtToTheTarget() {
        val x = noise(300, 0.0002f) + plus(syllables(2_000, 0.01f), noise(2_000, 0.0002f))
        val y = x.copyOf()
        val g = UtteranceLevel.normalise(y, y.size)
        assertTrue(g > 1f && g <= UtteranceLevel.MAX_GAIN)
        val loud = loudest(y, 0, y.size)
        assertTrue(abs(loud - UtteranceLevel.TARGET) < 0.01f || g == UtteranceLevel.MAX_GAIN, "loudest frame $loud")
        assertTrue(y.all { abs(it) <= UtteranceLevel.PEAK_CEILING + 1e-6f })
        for (i in x.indices) assertEquals(x[i] * g, y[i])
    }

    @Test fun aVeryQuietUtteranceGetsAtMostTheCap() {
        val y = noise(300, 0.00002f) + syllables(2_000, 0.005f) // loudest frames at RMS 0.0035: x71 to the target, capped at x10
        assertEquals(UtteranceLevel.MAX_GAIN, UtteranceLevel.normalise(y, y.size))
    }

    @Test fun silenceNoiseAndLoudSpeechAreLeftAlone() {
        for (x in listOf(FloatArray(32_000), noise(2_000, 0.0005f), noise(2_000, 0.004f), syllables(2_000, 0.5f), FloatArray(0))) {
            val y = x.copyOf()
            assertEquals(1f, UtteranceLevel.normalise(y, y.size))
            assertContentEquals(x, y)
        }
    }

    @Test fun onlyTheGivenLengthIsTouched() {
        val x = noise(300, 0.0002f) + syllables(1_000, 0.01f) + FloatArray(1_000) { 0.123f }
        val y = x.copyOf()
        UtteranceLevel.normalise(y, 300 * 16 + 1_000 * 16)
        for (i in 300 * 16 + 1_000 * 16 until y.size) assertEquals(0.123f, y[i])
    }
}
