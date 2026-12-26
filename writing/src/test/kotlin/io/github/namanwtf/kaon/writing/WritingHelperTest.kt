package io.github.namanwtf.kaon.writing

import io.github.namanwtf.kaon.writing.WritingEngine.Generation
import io.github.namanwtf.kaon.writing.WritingHelper.Result
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WritingHelperTest {
    private var now = 1000L
    private fun helper(e: FakeWritingEngine) = WritingHelper(e) { now }

    @Test
    fun aRewriteComesBackCleaned() {
        val e = FakeWritingEngine(answer = { now += 1500; Generation.Text("Here is the corrected text:\nI have an apple.", 30, 6) })
        assertEquals(Result.Done("I have an apple.", 1500), helper(e).rewrite("  i has a apple ", WritingStyle.PROOFREAD))
        // the text went in trimmed, between the tags
        assertTrue(e.prompts.single().rest.contains("<text>\ni has a apple\n</text>"))
        assertEquals(WritingPrompt.maxNewTokens(WritingStyle.PROOFREAD, 4), e.budgets.single())
    }

    @Test
    fun theSameTextBackIsNoChange() {
        val e = FakeWritingEngine(answer = { Generation.Text("I have an apple. ", 30, 6) })
        assertEquals(Result.NoChange, helper(e).rewrite("I have an apple.", WritingStyle.PROOFREAD))
    }

    @Test
    fun emptyAndTooLongNeverReachTheEngine() {
        val e = FakeWritingEngine()
        assertEquals(Result.Empty, helper(e).rewrite("  \n ", WritingStyle.CLEARER))
        assertEquals(Result.TooLong, helper(e).rewrite("a".repeat(WritingHelper.MAX_CHARS + 1), WritingStyle.CLEARER))
        assertTrue(e.prompts.isEmpty())
        // exactly the limit is fine
        assertTrue(helper(e).rewrite("a".repeat(WritingHelper.MAX_CHARS), WritingStyle.CLEARER) is Result.Done)
    }

    @Test
    fun theEnginesOutcomesBecomeResults() {
        val e = FakeWritingEngine(available = false)
        assertEquals(Result.NotInstalled, helper(e).rewrite("hello", WritingStyle.FORMAL))
        e.available = true
        e.answer = { Generation.Cancelled }
        assertEquals(Result.Cancelled, helper(e).rewrite("hello", WritingStyle.FORMAL))
        e.answer = { Generation.TooLong }
        assertEquals(Result.TooLong, helper(e).rewrite("hello", WritingStyle.FORMAL))
        e.answer = { Generation.Failed("engine") }
        assertEquals(Result.Failed("engine"), helper(e).rewrite("hello", WritingStyle.FORMAL))
        e.answer = { Generation.Text("Sure!\n", 10, 2) }
        assertEquals(Result.Nothing, helper(e).rewrite("hello", WritingStyle.FORMAL))
    }
}
