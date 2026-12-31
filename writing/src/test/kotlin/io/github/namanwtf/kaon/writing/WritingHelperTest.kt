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
    fun anImplausibleSuggestionIsNothingAndTryAgainAsksTheEngineForAnotherVersion() {
        val e = FakeWritingEngine(answer = { Generation.Text("Hello, I can't come tonight.", 30, 6) })
        assertEquals(Result.Nothing, helper(e).rewrite("salut, je peux pas venir ce soir", WritingStyle.PROOFREAD), "a translation is not shown")
        e.answer = { Generation.Text("Salut, je ne peux pas venir ce soir.", 30, 6) }
        assertTrue(helper(e).rewrite("salut, je peux pas venir ce soir", WritingStyle.PROOFREAD, variant = 2) is Result.Done)
        // Try again: the instruction in other words, the same system message (the engine keeps it)
        assertEquals(e.prompts[0].prefix, e.prompts[1].prefix)
        assertTrue(e.prompts[1].rest.startsWith(WritingPrompt.instruction(WritingStyle.PROOFREAD, 2)))
        helper(e).rewrite("salut, je peux pas venir ce soir", WritingStyle.PROOFREAD, variant = 3)
        assertEquals(e.prompts[0].rest, e.prompts[2].rest, "after the third version, the first again")
    }

    /** *Check suggestions* off: every suggestion is shown, as Writing help first came, from the prompt as it first came. */
    @Test
    fun withoutTheChecksEverySuggestionIsShown() {
        val e = FakeWritingEngine(answer = { Generation.Text("Hello, I can't come tonight.", 30, 6) })
        assertEquals(Result.Done("Hello, I can't come tonight.", 0), helper(e).rewrite("salut, je peux pas venir ce soir", WritingStyle.PROOFREAD, checked = false))
        assertEquals(WritingPrompt.PLAIN_PREFIX, e.prompts.single().prefix)
        assertTrue(e.prompts.single().rest.startsWith(WritingPrompt.PLAIN_PROOFREAD))
        e.answer = { Generation.Text("It is already correct.", 30, 6) }
        assertEquals(Result.Done("It is already correct.", 0), helper(e).rewrite("no.", WritingStyle.PROOFREAD, checked = false))
        assertEquals(Result.NoChange, helper(e).rewrite("no.", WritingStyle.PROOFREAD))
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

    /** A rewrite that gives the text back unchanged is no suggestion (with the checks), never "Looks right". */
    @Test
    fun aRewriteGivingTheTextBackIsNoSuggestion() {
        val e = FakeWritingEngine(answer = { Generation.Text("Chutiya hai kya tu bhai?", 30, 6) })
        assertEquals(Result.Nothing, helper(e).rewrite("Chutiya hai kya tu bhai?", WritingStyle.FORMAL))
        assertEquals(Result.NoChange, helper(e).rewrite("Chutiya hai kya tu bhai?", WritingStyle.PROOFREAD))
        assertEquals(Result.NoChange, helper(e).rewrite("Chutiya hai kya tu bhai?", WritingStyle.FORMAL, checked = false), "off: as before")
    }
}
