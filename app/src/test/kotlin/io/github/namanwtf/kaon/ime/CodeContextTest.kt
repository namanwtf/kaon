package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [TextUtil.looksLikeCode]: what counts as code before a word, and what stays prose. */
class CodeContextTest {
    /** The text before the cursor, ending with the word being typed ("teh"). */
    private fun code(before: String, word: String = "teh") = TextUtil.looksLikeCode(before + word, word.length)

    @Test
    fun namesPathsAndOperatorsAreCode() {
        for (t in listOf(
            "my_var = ", "x = ", "call getUser ", "open /usr/bin/foo ", "cd ~/projects ", "run ./build.sh ", "see src/main/kotlin/App ",
            "git commit --amend ", "echo \$HOME ", "if (a == b) ", "std::vector ", "a -> b ", "x => ", "foo.bar() ", "load config.json ",
            "use `foo` ", "C:\\Users\\me ", "a && b ", "list[] ", "__init__ ", "obj.fooBar ", "usr/local/my_app ", "src/main/kotlin/App ",
        )) assertTrue(code(t), t)
    }

    @Test
    fun proseIsNot() {
        for (t in listOf(
            "", "so ", "i think ", "the end. ", "see www.youtube.com ", "write me at john@gmail.com ", "visit https://kaon.app/a/b ",
            "iPhone ", "YouTube ", "WhatsApp ", "LinkedIn ", "PlayStation ", "MacBook ", "PayPal ", "GitHub ", "PowerPoint ", "TikTok ", "FaceTime ", "AirPods ", "JavaScript ", "DoorDash ", "macOS ", "eBay ",
            "yes/no/maybe ", "a/b/c ", "he said \"hello\" and ", "and/or ", "5 apples and ", "it costs \$5 or ", "well - ", "Mr. Smith ", "e.g. ", "wait... ",
        )) assertFalse(code(t), t)
    }

    @Test
    fun onlyTheTwoPiecesBeforeTheWordCount() {
        assertTrue(code("my_var and "))
        assertFalse(code("my_var and then "))
    }

    @Test
    fun aLineBreakEndsIt() {
        assertFalse(code("my_var = 1\nso "))
        assertTrue(code("my_var = 1\nmy_var2 "))
    }

    @Test
    fun theWordItselfDoesNotCount() {
        assertFalse(TextUtil.looksLikeCode("my_var", 6))
        assertFalse(TextUtil.looksLikeCode("snake_case", 10))
        assertEquals(false, TextUtil.looksLikeCode("", 0))
    }
}
