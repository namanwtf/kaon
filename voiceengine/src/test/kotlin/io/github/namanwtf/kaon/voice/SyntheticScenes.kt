package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Synthetic scenes for "Hear quieter speech": speech as syllables of a tone under a sine envelope (220 ms every 300 ms), in
 * a -74 dBFS room, with knocks, coughs, barks and taps. Levels are the loudest 32 ms of a syllable (RMS, on the 0..1 scale of
 * the microphone). Each scene also says which frames are the user's speech, for [TheGainNeverHearsLessTest].
 */
object SyntheticScenes {
    const val RATE = 16_000

    /** A scene, and per 512-sample frame whether the user is speaking in it (the loud middle of a syllable). */
    class Scene(val name: String, val pcm: FloatArray, val user: BooleanArray)

    fun room(n: Int, seed: Int = 1): FloatArray {
        val r = Random(seed)
        return FloatArray(n) { (r.nextFloat() * 2f - 1f) * 0.0002f * 1.7320508f }
    }

    /** Syllables whose loudest 32 ms reaches RMS [rms], from [fromMs] to [toMs], of a tone at [hz], added to [x]. */
    fun talk(x: FloatArray, fromMs: Int, toMs: Int, rms: Float, hz: Double = 220.0, syllableMs: Int = 220, periodMs: Int = 300) {
        val amp = rms * 1.4142135f // a sine of amplitude a has RMS a / sqrt(2) at the top of its envelope
        var t = fromMs
        while (t + syllableMs <= toMs) {
            val a = t * RATE / 1000
            val len = syllableMs * RATE / 1000
            for (i in 0 until len) {
                if (a + i >= x.size) break
                x[a + i] += amp * sin(PI * i / len).toFloat() * sin(2 * PI * hz * i / RATE).toFloat()
            }
            t += periodMs
        }
    }

    /** A knock or the phone put down: a 250 ms thud at 150 Hz whose loudest 32 ms reaches RMS [rms], at [atMs]. */
    fun knock(x: FloatArray, atMs: Int, rms: Float) = talk(x, atMs, atMs + 250, rms, hz = 150.0, syllableMs = 250, periodMs = 250)

    /** A cough: 150 ms of noise at RMS [rms], decaying, at [atMs]. */
    fun cough(x: FloatArray, atMs: Int, rms: Float, seed: Int = 5) {
        val r = Random(seed)
        val a = atMs * RATE / 1000
        val len = 150 * RATE / 1000
        for (i in 0 until len) if (a + i < x.size) x[a + i] += (r.nextFloat() * 2f - 1f) * rms * 1.7320508f * exp(-3.0 * i / len).toFloat()
    }

    /** Short, sharp sounds (150 ms at 400 Hz), [count] of them 350 ms apart from [atMs], their loudest 32 ms at [rms]. */
    fun knocks(x: FloatArray, atMs: Int, count: Int, rms: Float) {
        for (q in 0 until count) talk(x, atMs + q * 350, atMs + q * 350 + 150, rms, hz = 400.0, syllableMs = 150, periodMs = 150)
    }

    /** Taps (60 ms at 1 kHz, every 400 ms) from [fromMs] to [toMs] at [rms]. */
    fun taps(x: FloatArray, fromMs: Int, toMs: Int, rms: Float) {
        var t = fromMs
        while (t < toMs) { talk(x, t, t + 60, rms, hz = 1_000.0, syllableMs = 60, periodMs = 60); t += 400 }
    }

    /** The frames of [user] (the user's speech alone) at least a quarter of its loudest frame: where they are speaking. */
    fun speaking(user: FloatArray): BooleanArray {
        val frames = user.size / 512
        val level = FloatArray(frames) { f -> var s = 0.0; for (i in f * 512 until f * 512 + 512) s += user[i] * user[i]; sqrt(s / 512).toFloat() }
        val loud = level.maxOrNull() ?: 0f
        return BooleanArray(frames) { level[it] > 0f && level[it] >= loud * 0.25f }
    }

    /** A scene of [ms] in the room: [user] adds the user's speech, [other] everything else. */
    fun scene(name: String, ms: Int, user: (FloatArray) -> Unit, other: (FloatArray) -> Unit = {}): Scene {
        val n = ms * RATE / 1000
        val u = FloatArray(n).also(user)
        val pcm = room(n)
        other(pcm)
        for (i in 0 until n) pcm[i] += u[i]
        return Scene(name, pcm, speaking(u))
    }

    /** The scenes of [LoudSoundsAndPausesTest] and of the fifth review. */
    fun all(): List<Scene> {
        val list = ArrayList<Scene>()
        val sounds = listOf<Pair<String, (FloatArray, Int, Float) -> Unit>>("a cough" to { x, at, r -> cough(x, at, r) }, "a knock" to { x, at, r -> knock(x, at, r) })
        for ((name, sound) in sounds) for ((user, level) in listOf(0.02f to 0.15f, 0.008f to 0.05f, 0.004f to 0.05f, 0.004f to 0.15f)) {
            list += scene("$name at $level, then the user at $user", 15_000, { talk(it, 1_500, 11_000, user) }, { sound(it, 1_000, level) })
        }
        for ((name, sound) in sounds) for (user in listOf(0.004f, 0.002f)) for (at in listOf(5_000, 6_000)) {
            list += scene("the user at $user, $name at 0.15 at $at ms", 15_000, { talk(it, 1_000, 11_000, user) }, { sound(it, at, 0.15f) })
        }
        for (user in listOf(0.004f, 0.008f)) for (level in listOf(0.02f, 0.05f)) for (count in listOf(3, 5)) {
            list += scene("$count knocks at $level, then the user at $user", 15_000, { talk(it, 600 + count * 350, 11_000, user) }, { knocks(it, 500, count, level) })
        }
        for (level in listOf(0.02f, 0.03f, 0.05f)) {
            list += scene("the user at 0.004, 5 barks at $level", 15_000, { talk(it, 500, 11_000, 0.004f) }, { knocks(it, 5_000, 5, level) })
        }
        for ((near, far) in listOf(0.05f to 0.004f, 0.03f to 0.003f, 0.02f to 0.002f)) for (pause in listOf(0, 500, 800, 1_500)) {
            list += scene("the user at $near, a $pause ms pause, then at $far", 16_000, { talk(it, 1_000, 6_000, near); talk(it, 6_000 + pause, 11_000 + pause, far) })
        }
        list += scene("taps, then the user at 0.006", 10_000, { talk(it, 3_000, 7_000, 0.006f) }, { taps(it, 300, 2_500, 0.006f) })
        for (wordMs in listOf(200, 350)) for (pauseMs in listOf(300, 700, 1_400)) {
            list += scene("a first word of $wordMs ms, a $pauseMs ms pause, the rest", 10_000, {
                talk(it, 1_000, 1_000 + wordMs, 0.004f, hz = 1_000.0, syllableMs = wordMs, periodMs = wordMs)
                talk(it, 1_000 + wordMs + pauseMs, 6_000, 0.004f)
            })
        }
        for (db in listOf(14, 18)) for (gap in listOf(1_000, 1_500, 2_500)) {
            val g = Math.pow(10.0, -db / 20.0).toFloat()
            list += scene("the user, then one other voice $db dB under ${gap} ms after them", 22_000, { talk(it, 500, 4_000, 0.014f) }, { talk(it, 3_920 + gap, 19_000, 0.014f * g, periodMs = 340) })
        }
        // the fifth review: three knocks, a pause, then the user; the user close, a pause, then further away
        for (user in listOf(0.004f, 0.008f, 0.012f)) for (level in listOf(0.03f, 0.05f)) for (gap in listOf(300, 1_500, 3_000)) {
            val from = 500 + 3 * 350 + gap
            list += scene("3 knocks at $level, $gap ms, then the user at $user", 16_000, { talk(it, from, from + 8_000, user) }, { knocks(it, 500, 3, level) })
        }
        for ((near, far) in listOf(0.05f to 0.008f, 0.03f to 0.006f, 0.05f to 0.004f)) for (gap in listOf(0, 1_500, 2_500)) {
            list += scene("the user at $near, $gap ms, then at $far", 16_000, { talk(it, 500, 4_000, near); talk(it, 4_000 + gap, 12_000, far) })
        }
        return list
    }

    /**
     * A stand-in for a neural detector's sensitivity: the energy detector's rule with a threshold of RMS 0.002 instead of
     * 0.01, about what Silero hears of speech 38 dB down without the gain (docs/VOICE.md: 148 of 235 frames).
     */
    class SensitiveVad(override val frameSize: Int = 512) : SpeechDetector {
        private var floor = 0.003f
        override fun reset() { floor = 0.003f }
        override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int {
            val frames = count / frameSize
            for (f in 0 until frames) {
                var sum = 0.0
                for (i in f * frameSize until f * frameSize + frameSize) sum += pcm[i] * pcm[i]
                val rms = sqrt(sum / frameSize).toFloat()
                floor = if (rms < floor) rms * 0.2f + floor * 0.8f else minOf(rms, floor * 1.003f)
                floor = floor.coerceIn(0.0005f, 0.03f)
                val ratio = rms / maxOf(floor * 3f, 0.002f)
                out[f] = ratio * ratio / (1f + ratio * ratio)
            }
            return frames
        }
    }
}
