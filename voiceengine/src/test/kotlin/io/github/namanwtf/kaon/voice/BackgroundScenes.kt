package io.github.namanwtf.kaon.voice

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Scenes where something other than the user talks or makes noise, for "Hear quieter speech" (the review of 0.1.8's gain
 * stage): background babble, a distant voice, babble or taps after the user, a fan that switches on. Built from
 * [SpeechSample.jfk] and seeded noise, so every run is the same. Levels are RMS on the 0..1 scale of the microphone.
 */
object BackgroundScenes {
    const val RATE = 16_000

    /** What "Hear quieter speech" must do with a scene. */
    enum class Expect {
        /** Never start an utterance. */
        NO_START,
        /** End the user's last utterance within the hangover and half a second of their last word, and start no other. */
        END_AFTER_USER,
        /** End it within the hangover and half a second of the noise switching on, and start no other. */
        END_AFTER_NOISE,
        /** Talk at the level of a quiet user, with no user: heard as a user would be (the known limit; nothing asserted). */
        HEARD_AS_A_USER,
    }

    /**
     * A scene: where the user's last word ends in it (samples; -1: no user), where a noise switches on after it (-1: none),
     * and what must happen.
     */
    class Scene(val name: String, val pcm: FloatArray, val userEnd: Int, val expect: Expect, val noiseAt: Int = -1)

    fun rms(x: FloatArray, from: Int = 0, to: Int = x.size): Float {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / maxOf(1, to - from)).toFloat()
    }

    /** RMS over the frames of [x] that are clearly speech (above a tenth of its loudest frame): how loud the talking is. */
    fun speechRms(x: FloatArray): Float {
        var loud = 0f
        var f = 0
        while (f + 512 <= x.size) { loud = maxOf(loud, rms(x, f, f + 512)); f += 512 }
        var s = 0.0
        var n = 0
        f = 0
        while (f + 512 <= x.size) {
            val r = rms(x, f, f + 512)
            if (r > loud / 10) { s += r * r; n++ }
            f += 512
        }
        return sqrt(s / maxOf(1, n)).toFloat()
    }

    private fun scaled(x: FloatArray, g: Float) = FloatArray(x.size) { x[it] * g }

    /** [talkers] talkers at once (the recording, started at even offsets and looped), [ms] long, at RMS [level]. */
    fun babble(jfk: FloatArray, ms: Int, level: Float, talkers: Int = 4): FloatArray {
        val n = ms * RATE / 1000
        val offsets = IntArray(talkers) { it * (jfk.size / talkers) + 1_000 * it }
        val out = FloatArray(n) { i -> var s = 0f; for (o in offsets) s += jfk[(i + o) % jfk.size]; s }
        return scaled(out, level / rms(out))
    }

    /** White noise of RMS [level], seeded. */
    fun noise(samples: Int, level: Float, seed: Int): FloatArray {
        val r = Random(seed)
        val a = level * 1.7320508f
        return FloatArray(samples) { (r.nextFloat() * 2f - 1f) * a }
    }

    /** Taps (4 ms decaying clicks) every [periodMs], each tap's 32 ms frame at RMS [frameLevel]. */
    fun taps(ms: Int, periodMs: Int, frameLevel: Float, seed: Int = 11): FloatArray {
        val n = ms * RATE / 1000
        val out = FloatArray(n)
        val r = Random(seed)
        val click = FloatArray(64) { (r.nextFloat() * 2f - 1f) * exp(-it / 16.0).toFloat() }
        val g = frameLevel / rms(click + FloatArray(512 - 64))
        var t = periodMs * RATE / 1000 / 2
        while (t + click.size < n) {
            for (i in click.indices) out[t + i] += click[i] * g
            t += periodMs * RATE / 1000
        }
        return out
    }

    /** Where the recording, placed at [at] in a scene [n] long, is speaking: per 512-sample frame. */
    fun speaking(jfk: FloatArray, at: Int, n: Int): BooleanArray {
        val v = BooleanArray(n / 512)
        var f = 0
        while (f + 512 <= jfk.size) { if (rms(jfk, f, f + 512) > 0.1f && (at + f) / 512 < v.size) v[(at + f) / 512] = true; f += 512 }
        return v
    }

    /** A scene with the user, where the user is speaking in it, and whether the gate is to lift them (follow them down). */
    class Lockout(val name: String, val pcm: FloatArray, val user: BooleanArray, val lifted: Boolean = true)

    /**
     * The emulator's lock-out scenes (QuietSpeech.lockouts, there through Silero) with the recording: three knocks at 0.05
     * before the user at -34 dB, five barks at 0.03 during them, and the user close (-14 dB), then further away (-34 dB) from
     * 5 s in (where the recording pauses for 1.1 s).
     */
    fun lockouts(jfk: FloatArray): List<Lockout> {
        val lead = RATE
        val n = lead + jfk.size + 4 * RATE
        fun scaledPart(db: Double, from: Int = 0, to: Int = jfk.size) = FloatArray(to - from) { jfk[from + it] * 10.0.pow(db / 20).toFloat() }
        fun knocks(at: Int, count: Int, level: Float): FloatArray {
            val out = FloatArray(n)
            val len = 150 * 16
            for (q in 0 until count) for (i in 0 until len) {
                val p = at + q * 350 * 16 + i
                if (p < n) out[p] += level * 1.4142135f * kotlin.math.sin(Math.PI * i / len).toFloat() * kotlin.math.sin(2 * Math.PI * 400 * i / RATE).toFloat()
            }
            return out
        }
        val room = noise(n, ROOM, 11)
        val split = 5 * RATE
        return listOf(
            Lockout("3 knocks at 0.05, then the user", mix(n, 0 to room, 0 to knocks(4_000, 3, 0.05f), lead + 4_000 to scaledPart(-34.0)), speaking(jfk, lead + 4_000, n)),
            Lockout("the user, 5 barks at 0.03 at 5 s", mix(n, 0 to room, lead to scaledPart(-34.0), 0 to knocks(lead + split, 5, 0.03f)), speaking(jfk, lead, n)),
            Lockout("the user close (-14 dB), then further away (-34 dB) from 5 s", mix(n, 0 to room, lead to scaledPart(-14.0, 0, split), lead + split to scaledPart(-34.0, split)), speaking(jfk, lead, n)),
            Lockout("3 knocks at 0.05, 1.5 s, then the user", mix(n, 0 to room, 0 to knocks(4_000, 3, 0.05f), 41_600 to scaledPart(-34.0)), speaking(jfk, 41_600, n), lifted = false),
        )
    }

    private fun mix(len: Int, vararg parts: Pair<Int, FloatArray>): FloatArray {
        val out = FloatArray(len)
        for ((at, p) in parts) for (i in p.indices) if (at + i < len) out[at + i] += p[i]
        return out
    }

    private const val ROOM = 0.0002f // a quiet room (-74 dBFS)

    /** The user: the recording at [db] (-34 dB puts its speech at RMS 0.0043, a voice at arm's length), and where it ends. */
    private fun user(jfk: FloatArray, db: Double) = scaled(jfk, 10.0.pow(db / 20).toFloat())

    /** The end of the recording's last word ("country", at 10.18 s; what follows is its background, louder at the very end). */
    fun lastWord(jfk: FloatArray): Int {
        var last = 0
        var f = 0
        while (f + 512 <= jfk.size) { if (rms(jfk, f, f + 512) > 0.1f) last = f + 512; f += 512 }
        return last
    }

    fun all(jfk: FloatArray): List<Scene> {
        val lead = RATE
        val u = user(jfk, -34.0)
        val uLevel = speechRms(u)
        val end = lead + lastWord(jfk)
        val total = { tailMs: Int -> lead + jfk.size + tailMs * RATE / 1000 }
        val list = ArrayList<Scene>()
        val len20 = 20 * RATE
        val room = { n: Int, seed: Int -> 0 to noise(n, ROOM, seed) }
        // no user: other people talking, on before the dictation starts or switching on during it
        list += Scene("8 talkers at -56 dBFS (a crowd, a cafe)", mix(len20, room(len20, 1), 0 to babble(jfk, 20_000, 0.0016f, 8)), -1, Expect.NO_START)
        list += Scene("4 talkers at -56 dBFS", mix(len20, room(len20, 1), 0 to babble(jfk, 20_000, 0.0016f)), -1, Expect.HEARD_AS_A_USER)
        list += Scene("4 talkers at -56 dBFS, from 1 s in", mix(len20, room(len20, 1), lead to babble(jfk, 19_000, 0.0016f)), -1, Expect.HEARD_AS_A_USER)
        list += Scene("2 talkers at -56 dBFS", mix(len20, room(len20, 1), 0 to babble(jfk, 20_000, 0.0016f, 2)), -1, Expect.HEARD_AS_A_USER)
        for ((level, expect) in listOf(0.002f to Expect.HEARD_AS_A_USER, 0.001f to Expect.HEARD_AS_A_USER, 0.0007f to Expect.HEARD_AS_A_USER, 0.0005f to Expect.HEARD_AS_A_USER)) {
            val len = lead + 2 * jfk.size + 3 * RATE // and 3 s of the room after it
            val v = scaled(jfk + jfk, level / speechRms(jfk))
            list += Scene("one distant voice, speech at RMS $level", mix(len, room(len, 2), lead to v), -1, expect)
        }
        // the user (speech at RMS 0.0043, a voice at arm's length), then something else
        run {
            val len = total(15_000)
            val b = babble(jfk, 15_000, uLevel * 0.2f) // 14 dB under the user's speech
            list += Scene("user, then babble 14 dB under", mix(len, room(len, 3), lead to u, lead + jfk.size to b), end, Expect.END_AFTER_USER)
        }
        run {
            val len = total(15_000)
            val b = babble(jfk, len * 1000 / RATE, uLevel * 0.2f)
            list += Scene("user over babble 14 dB under, from the start", mix(len, room(len, 9), 0 to b, lead to u), end, Expect.END_AFTER_USER)
        }
        run {
            val len = total(15_000)
            val t = taps(15_000, 400, uLevel * 0.16f) // each tap's frame 16 dB under the user's speech
            list += Scene("user, then taps every 400 ms, 16 dB under", mix(len, room(len, 4), lead to u, end to t), end, Expect.END_AFTER_USER)
        }
        run {
            val len = total(10_000)
            val fanAt = end + RATE / 2
            list += Scene("user, then a fan (RMS 0.003) 0.5 s after", mix(len, room(len, 5), lead to u, fanAt to noise(len - fanAt, 0.003f, 6)), end, Expect.END_AFTER_NOISE, fanAt)
        }
        run {
            val len = total(10_000)
            val fanAt = end + 2 * RATE
            list += Scene("user, then a fan (RMS 0.003) 2 s after", mix(len, room(len, 7), lead to u, fanAt to noise(len - fanAt, 0.003f, 8)), end, Expect.END_AFTER_USER, fanAt)
        }
        return list
    }
}
