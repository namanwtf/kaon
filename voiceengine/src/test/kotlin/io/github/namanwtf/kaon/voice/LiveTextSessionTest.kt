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
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Show words as I speak" (SessionConfig.live): previews come from speech only, one stretch of the utterance at a time, at
 * background priority, and the final pass is the one of 0.1.36. Off, the session is 0.1.36's (no preview call at all).
 */
class LiveTextSessionTest {

    /** Speech (a tone the energy detector hears) and quiet noise, in the session's reads, with a small delay per read. */
    private class Mic(vararg script: Pair<Boolean, Int>) : AudioSource {
        private val samples: FloatArray
        private var pos = 0

        init {
            val out = ArrayList<Float>()
            var n = 0L
            for ((speech, ms) in script) repeat(ms * 16) {
                out += if (speech) (0.3f * sin(2 * PI * 220 * n / 16000).toFloat()) else noise(n)
                n++
            }
            samples = out.toFloatArray()
        }

        private fun noise(i: Long): Float = (((i * 7919) % 100).toInt() - 50) / 50_000f

        override fun start() = true

        override fun read(buffer: FloatArray, count: Int): Int {
            Thread.sleep(2)
            for (i in 0 until count) {
                buffer[i] = if (pos < samples.size) samples[pos] else noise(pos.toLong())
                pos++
            }
            return count
        }

        override fun stop() {}
    }

    /** One model call: a live preview or not, the samples it heard, its encoder window and the thread's priority then. */
    private data class Call(val preview: Boolean, val fast: Boolean, val length: Int, val window: Int, val priority: Int)

    private class Model : Recognizer {
        val calls = CopyOnWriteArrayList<Call>()
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription {
            calls += Call(false, fast, length, 0, Thread.currentThread().priority)
            return Transcription(if (fast) "partial" else "the final text", "en")
        }

        override fun preview(pcm: FloatArray, length: Int, language: String, threads: Int, prompt: String?, ticket: Int, window: Int): Transcription {
            calls += Call(true, true, length, window, Thread.currentThread().priority)
            Thread.sleep(5)
            return Transcription("words", "en")
        }

        override fun cancel() {}
        override fun abort(ticket: Int) {}
        override fun close() {}
    }

    private class Listener : SessionListener {
        val partials = CopyOnWriteArrayList<String>()
        val finals = CopyOnWriteArrayList<String>()
        val ended = CountDownLatch(1)
        override fun onReady() {}
        override fun onSpeechStarted() {}
        override fun onPartial(text: String) { partials += text }
        override fun onFinal(text: String, language: String?, utterance: Int) { finals += text }
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) {}
        override fun onEnded(reason: EndReason) { ended.countDown() }
    }

    private fun run(config: SessionConfig, vararg script: Pair<Boolean, Int>): Pair<Model, Listener> {
        val model = Model()
        val l = Listener()
        DictationSession(config, Mic(*script), EnergyVad(512), { model }, DictationTextCleaner { raw, _ -> raw.trim() }, l).start()
        assertTrue(l.ended.await(30, TimeUnit.SECONDS), "the session did not end")
        return model to l
    }

    private val sentence = arrayOf(false to 400, true to 3_000, false to 2_500)

    @Test
    fun offIsExactly0136NoPreviewIsEverMade() {
        val (model, l) = run(SessionConfig(partials = true, live = false), *sentence)
        assertTrue(model.calls.none { it.preview }, "${model.calls}")
        assertTrue(model.calls.any { it.fast }, "0.1.36's partials still run: ${model.calls}")
        assertEquals(listOf("the final text"), l.finals)
        assertTrue(l.partials.all { it == "partial" })
    }

    @Test
    fun previewsComeFromSpeechAtBackgroundPriorityAndTheFinalIsUnchanged() {
        val (live, l) = run(SessionConfig(partials = true, live = true), *sentence)
        val previews = live.calls.filter { it.preview }
        // 3 s of speech: the first preview after 0.8 s of it, then one a second at most; none while the user is silent
        assertTrue(previews.size in 1..3, "$previews")
        assertTrue(live.calls.none { it.fast && !it.preview }, "no clock-driven partial besides: ${live.calls}")
        assertTrue(previews.all { it.priority == 4 }, "previews run at background priority: $previews")
        assertTrue(previews.all { it.window >= 384 && it.window < 1500 }, "a short window: $previews")
        val final = live.calls.last()
        assertTrue(!final.fast && final.priority == Thread.NORM_PRIORITY, "the final pass is the full one at normal priority: $final")
        assertEquals(listOf("the final text"), l.finals)
        assertTrue(l.partials.isNotEmpty() && l.partials.all { it == "words" }, "${l.partials}")
        // the final hears the same samples as with the setting off
        val (off, _) = run(SessionConfig(partials = true, live = false), *sentence)
        assertEquals(off.calls.last().length, final.length, "the final pass hears what 0.1.36's does")
    }

    @Test
    fun silenceMakesNoPreview() {
        // a long silence before and after a short word: previews only while the word is spoken
        val (model, _) = run(SessionConfig(partials = true, live = true), false to 3_000, true to 1_200, false to 3_000)
        assertTrue(model.calls.count { it.preview } <= 1, "${model.calls}")
    }

    @Test
    fun aLongUtteranceKeepsTheTextBeforeAPauseAndHearsOnlyWhatCameAfter() {
        val cfg = SessionConfig(partials = true, live = true, liveSettleMs = 2_000)
        val (model, l) = run(cfg, false to 300, true to 3_000, false to 400, true to 2_500, false to 2_500)
        // after the pause the text of the first stretch is kept, and later previews add theirs
        assertTrue(l.partials.any { it == "words words" }, "${l.partials}")
        val previews = model.calls.filter { it.preview }
        val longest = previews.maxOf { it.length }
        // no preview hears the whole utterance (about 6 s): each hears its own stretch
        assertTrue(longest < 5 * 16_000, "previews: $previews")
        assertEquals(listOf("the final text"), l.finals)
    }
}
