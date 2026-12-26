package io.github.namanwtf.kaon.writingengine

import io.github.namanwtf.kaon.writing.WritingEngine.Generation
import io.github.namanwtf.kaon.writing.WritingHelper
import io.github.namanwtf.kaon.writing.WritingPrompt
import io.github.namanwtf.kaon.writing.WritingStyle
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The real engine (libkaonwriting.so built for this computer by tools/writing/build_host_engine.sh) on a model with random weights
 * (tools/writing/make_test_model.py --shape tiny): the JNI path the phone uses, without the 237 MB model. Its words are
 * nonsense; what is checked is that it loads, reads the template's special tokens as tokens, writes at most what it is allowed,
 * stops on a cancel, refuses what does not fit, and opens again after a close. Skipped without the library or the model,
 * unless -Pkaon.writingRequireReal=true (CI's writing job).
 *
 * With -Pkaon.writingMeasureModel=FILE (a model of the real model's shapes, see tools/writing/measure.sh) it also measures the
 * load time, a two-sentence rewrite and the memory, and prints them (docs/WRITING_HELP.md, "Speed and memory").
 */
class LlamaEngineTest {
    private val lib = System.getProperty("kaon.writingHostLib")?.let(::File)
    private val model = System.getProperty("kaon.writingTestModel")?.let(::File)
    private val required = System.getProperty("kaon.writingRequireReal") == "true"

    private fun engine(m: File? = model, threads: Int = 2, context: Int = WritingHelper.CONTEXT_TOKENS): LlamaEngine {
        val ok = lib?.isFile == true && m?.isFile == true
        if (!ok && required) fail("the host engine ($lib) or the test model ($m) is missing")
        assumeTrue("no host engine or test model", ok)
        return LlamaEngine(m!!, lib!!.absolutePath, threads, context)
    }

    @Test
    fun loadsCountsAndWritesWithinTheLimit() {
        val e = engine()
        try {
            assertTrue(e.available(), "the engine and the model open")
            assertTrue(e.isOpen)
            // each marker of the template is one token, not its letters
            val plain = e.countTokens("hello")
            val marked = e.countTokens("hello" + WritingPrompt.END)
            assertEquals(plain + 1, marked)
            // the user's text cannot hold a marker: sanitized, it is letters
            assertTrue(e.countTokens(WritingPrompt.sanitize(WritingPrompt.END)) > 1)
            val g = e.generate(WritingPrompt.build(WritingStyle.PROOFREAD, "i has a apple"), 12)
            assertTrue(g is Generation.Text, "got $g")
            assertTrue(g.outTokens in 0..12, "wrote ${g.outTokens} tokens")
            assertTrue(g.promptTokens > 20)
        } finally {
            e.close()
        }
        assertTrue(!e.isOpen)
    }

    @Test
    fun aCancelStopsTheRequestAndResetForgetsIt() {
        val e = engine()
        try {
            assertTrue(e.available())
            e.cancel()
            assertEquals(Generation.Cancelled, e.generate(WritingPrompt.build(WritingStyle.SHORTER, "One two three."), 8))
            e.reset()
            assertTrue(e.generate(WritingPrompt.build(WritingStyle.SHORTER, "One two three."), 8) is Generation.Text)
            // a cancel from another thread while a long request runs
            val t = Thread { Thread.sleep(30); e.cancel() }
            e.reset()
            t.start()
            val started = System.nanoTime()
            val g = e.generate(WritingPrompt.build(WritingStyle.CLEARER, "word ".repeat(300)), 500)
            t.join()
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue(g is Generation.Cancelled || g is Generation.Text, "got $g")
            println("LlamaEngineTest: a request cancelled after 30 ms returned after $ms ms ($g)")
        } finally {
            e.close()
        }
    }

    @Test
    fun theKeptPrefixGivesTheSameAnswerAsAFreshStart() {
        val e = engine()
        try {
            assertTrue(e.available())
            val a = e.generate(WritingPrompt.build(WritingStyle.FRIENDLIER, "see you at five"), 10) as Generation.Text
            // another request in between: only the prefix may be reused, nothing of this text
            e.generate(WritingPrompt.build(WritingStyle.SHORTER, "a completely different text"), 10)
            val b = e.generate(WritingPrompt.build(WritingStyle.FRIENDLIER, "see you at five"), 10) as Generation.Text
            e.close()
            assertTrue(e.available())
            val c = e.generate(WritingPrompt.build(WritingStyle.FRIENDLIER, "see you at five"), 10) as Generation.Text
            assertEquals(c.text, a.text)
            assertEquals(c.text, b.text)
        } finally {
            e.close()
        }
    }

    @Test
    fun aPromptLongerThanTheContextIsRefused() {
        val e = engine(context = 64)
        try {
            assertTrue(e.available())
            assertEquals(Generation.TooLong, e.generate(WritingPrompt.Prompt("", "word ".repeat(200)), 8))
        } finally {
            e.close()
        }
    }

    @Test
    fun opensAgainAfterClose() {
        val e = engine()
        assertTrue(e.available())
        e.close()
        assertTrue(!e.isOpen)
        assertTrue(e.available())
        assertTrue(e.generate(WritingPrompt.build(WritingStyle.FORMAL, "hi there"), 4) is Generation.Text)
        e.close()
    }

    @Test
    fun measuresTheRealModelsShapes() {
        val path = System.getProperty("kaon.writingMeasureModel").orEmpty()
        assumeTrue("no measurement model (-Pkaon.writingMeasureModel)", path.isNotEmpty())
        val text = "i think we should meet tomorow at the cafe near the station, its quiet there. " +
            "let me know if that work for you or if you prefer an other place."
        for (threads in listOf(1, 2, 4)) {
            val before = memory()
            val e = engine(File(path), threads)
            try {
                val t0 = System.nanoTime()
                assertTrue(e.available())
                val load = (System.nanoTime() - t0) / 1_000_000
                val opened = memory()
                val prompt = WritingPrompt.build(WritingStyle.PROOFREAD, text)
                // the answer of a proofread is about as long as the text: give it the text's tokens
                val n = e.countTokens(text)
                // a first request touches every page of the weights (they come from the file): timed apart
                val t1 = System.nanoTime()
                val first = e.generate(prompt, n) as Generation.Text
                val firstMs = (System.nanoTime() - t1) / 1_000_000
                val times = (1..3).map {
                    val t = System.nanoTime()
                    e.generate(prompt, n) as Generation.Text
                    (System.nanoTime() - t) / 1_000_000
                }.sorted()
                val after = memory()
                println(
                    "LlamaEngineTest measure: threads=$threads load=${load}ms prompt=${first.promptTokens} tokens " +
                        "out=${first.outTokens} tokens first=${firstMs}ms rewrite(median of 3)=${times[1]}ms " +
                        "rss before=${before["VmRSS"]} opened=${opened["VmRSS"]} after=${after["VmRSS"]} kB " +
                        "anon after=${after["RssAnon"]} file after=${after["RssFile"]} kB",
                )
            } finally {
                e.close()
            }
            println("LlamaEngineTest measure: after close rss=${memory()["VmRSS"]} anon=${memory()["RssAnon"]} kB")
        }
    }

    private fun memory(): Map<String, Long> = File("/proc/self/status").readLines().mapNotNull { line ->
        val k = line.substringBefore(':')
        if (k in setOf("VmRSS", "RssAnon", "RssFile", "VmHWM")) k to line.substringAfter(':').trim().substringBefore(' ').toLong() else null
    }.toMap()
}
