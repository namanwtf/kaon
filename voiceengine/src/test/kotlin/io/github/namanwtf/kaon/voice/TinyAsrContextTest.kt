package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.engine.TinyAsrBackend
import io.github.namanwtf.kaon.voice.engine.TinyAsrContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The voice pack's recogniser over a fake native library: what it asks TinyASR for, what it reports, and its life cycle. */
class TinyAsrContextTest {

    private class Fake(var text: String? = "Hello there.") : TinyAsrBackend {
        val calls = ArrayList<String>()
        var freed = 0
        override fun load(asr: String, vad: String, threads: Int): Long { calls += "load $asr $vad $threads"; return 7 }
        override fun transcribe(handle: Long, pcm: FloatArray, n: Int, lang: String, beam: Int, ticket: Int): String? {
            calls += "transcribe $handle $n $lang $beam $ticket"
            return text
        }
        override fun abort(handle: Long, ticket: Int) { calls += "abort $ticket" }
        override fun cancel(handle: Long) { calls += "cancel" }
        override fun free(handle: Long) { calls += "free"; freed++ }
    }

    @Test
    fun theFinalTextIsTheBeamPassAndPreviewsAreGreedyInThePacksOwnLanguage() {
        val fake = Fake()
        val r = TinyAsrContext.load("hi.tzf", "vad.onnx", "no-Bokmål", "no", 3, fake)!!
        val pcm = FloatArray(32_000)
        val t = r.transcribe(pcm, 20_000, "no", 4, fast = false, prompt = "ignored", ticket = 0)!!
        assertEquals("Hello there.", t.text)
        assertEquals("no", t.language, "reported in the keyboard's code")
        r.preview(pcm, 16_000, "no", 4, null, ticket = 5, window = 400)
        r.transcribe(pcm, 99_999, "no", 4, fast = true, prompt = null, ticket = 6)
        assertEquals(
            listOf("load hi.tzf vad.onnx 3", "transcribe 7 20000 no-Bokmål 0 0", "transcribe 7 16000 no-Bokmål 1 5", "transcribe 7 32000 no-Bokmål 1 6"),
            fake.calls,
        )
    }

    @Test
    fun aCancelledOrFailedPassIsNullAndNoAudioIsNoWords() {
        val fake = Fake(text = null)
        val r = TinyAsrContext.load("a", "b", "en", "en", 2, fake)!!
        assertNull(r.transcribe(FloatArray(100), 100, "en", 2, false, null))
        fake.text = "x"
        assertEquals("", r.transcribe(FloatArray(0), 0, "en", 2, false, null)!!.text)
        assertNull(TinyAsrContext.load("a", "b", "en", "en", 2, object : TinyAsrBackend by fake {
            override fun load(asr: String, vad: String, threads: Int) = 0L
            override fun loadError() = "model file: cannot open"
        }), "a pack that does not load")
        assertEquals("model file: cannot open", TinyAsrContext.lastLoadError, "and why")
        assertNull(TinyAsrContext.load("a", "b", "en", "en", 2, object : TinyAsrBackend by fake {
            override fun load(asr: String, vad: String, threads: Int): Long = throw UnsatisfiedLinkError("no nativeLoad")
        }))
        assertEquals("java.lang.UnsatisfiedLinkError: no nativeLoad", TinyAsrContext.lastLoadError)
        TinyAsrContext.load("a", "b", "en", "en", 2, fake)!!.close()
        assertNull(TinyAsrContext.lastLoadError, "a load that works clears it")
    }

    @Test
    fun closeCancelsFreesOnceAndNothingRunsAfterIt() {
        val fake = Fake()
        val r = TinyAsrContext.load("a", "b", "en", "en", 2, fake)!!
        r.abort(3)
        r.close()
        r.close()
        assertEquals(1, fake.freed)
        assertTrue(fake.calls.containsAll(listOf("abort 3", "cancel", "free")))
        assertNull(r.transcribe(FloatArray(100), 100, "en", 2, false, null), "closed")
        r.cancel()
        r.abort(4)
        assertEquals(listOf("load a b 2", "abort 3", "cancel", "free"), fake.calls)
    }

    @Test
    fun aSentenceItThinksWasCutOffKeepsNoEllipsis() {
        assertEquals("upon the crowd", TinyAsrContext.tidy("upon the  crowd..."))
        assertEquals("Wait….", TinyAsrContext.tidy(" Wait…. "))
        assertEquals("ठीक है", TinyAsrContext.tidy("ठीक है…"))
        assertEquals("Fine.", TinyAsrContext.tidy("Fine."))
        assertEquals("I saw this. The tree", TinyAsrContext.tidy("I saw this... The tree"))
        assertEquals("and so... on", TinyAsrContext.tidy("and so... on"))
        assertEquals("", TinyAsrContext.tidy("  "))
    }
}
