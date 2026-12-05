package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteWordLogicTest {

    /** text before the cursor -> exactly the text that must be deleted. */
    private val table: List<Pair<String, String>> = listOf(
        "" to "",
        "hello" to "hello",
        "hello world" to "world",
        "hello world " to "world ",
        "hello world   " to "world   ",
        "hello world\t" to "world\t",
        "   " to "   ",
        " hello" to "hello",
        "a" to "a",
        "hello, world" to "world",
        "hello, " to ", ",
        "hello," to ",",
        "hello..." to "...",
        "what?!" to "?!",
        "(foo)" to ")",
        "(foo" to "foo",
        "end." to ".",
        "end. " to ". ",
        "\"quoted\"" to "\"",
        "say \"hi" to "hi",
        // apostrophes and numbers
        "don't" to "don't",
        "I don't" to "don't",
        "it’s" to "it’s",
        "rock 'n' roll" to "roll",
        "rock 'n'" to "'",
        "3.14" to "3.14",
        "pi is 3.14" to "3.14",
        "1,000" to "1,000",
        "end 1." to ".",
        "a.b" to "b",
        // hyphens, slashes, underscores
        "well-known" to "known",
        "a/b" to "b",
        "snake_case" to "snake_case",
        "file.txt" to "txt",
        // hashtags and mentions
        "love #kaon" to "#kaon",
        "hi @name" to "@name",
        "#kaon" to "#kaon",
        "a#b" to "b",
        "ping @" to "@",
        // newlines
        "foo\n" to "\n",
        "foo\r\n" to "\r\n",
        "foo \n" to "\n",
        "foo\n  " to "\n  ",
        "foo\n\n" to "\n",
        "\n" to "\n",
        "foo\nbar" to "bar",
        "foo " to " ",
        // digits and mixed
        "abc123" to "abc123",
        "room 42 " to "42 ",
        "x2" to "x2",
        // unicode letters
        "café" to "café",
        "naïve idea" to "idea",
        "straße" to "straße",
        "你好" to "你好",
        // decomposed accent (e + combining acute)
        "café" to "café",
        // Hindi: combining vowel signs stay in the word
        "नमस्ते" to "नमस्ते",
        "यह हिन्दी" to "हिन्दी",
        "यह हिन्दी है " to "है ",
        // emoji: exactly one visible emoji, never half a surrogate pair
        "hi 😀" to "😀",
        "hi 😀😀" to "😀",
        "hi 😀 " to "😀 ",
        "wow😀" to "😀",
        "😀" to "😀",
        // thumbs up + skin tone
        "ok 👍🏽" to "👍🏽",
        // family ZWJ sequence
        "us 👨‍👩‍👧" to "👨‍👩‍👧",
        // flag (two regional indicators), and two flags: only the last one
        "go 🇮🇳" to "🇮🇳",
        "🇮🇳🇺🇸" to "🇺🇸",
        // heart with variation selector
        "ily ❤️" to "❤️",
        // keycap 1
        "no 1️⃣" to "1️⃣",
        // emoji after a word without space: only the emoji, then the word on the next press
        "thanks🙏" to "🙏",
        // text then emoji then space
        "great 😊  " to "😊  ",
        // Latin word right before a surrogate-pair CJK ext-B char
        "ab 𠮷" to "𠮷",
    )

    @Test fun table() {
        for ((before, expected) in table) {
            val n = DeleteWordLogic.charsToDelete(before)
            assertEquals(expected, before.takeLast(n), "before=${before.map { it.code.toString(16) }} n=$n")
        }
    }

    @Test fun neverSplitsASurrogatePair() {
        val s = "x 😀😁😂"
        var text = s
        while (text.isNotEmpty()) {
            val n = DeleteWordLogic.charsToDelete(text)
            assert(n in 1..text.length)
            text = text.dropLast(n)
            if (text.isNotEmpty()) assert(!text.last().isHighSurrogate()) { "left a lone high surrogate" }
        }
    }

    @Test fun repeatedPressesEmptyTheTextAndAlwaysMakeProgress() {
        val samples = listOf(
            "Hello, world! It's 3.14 😀 time.\nNext line\r\n  indented  words   ",
            "यह हिन्दी है 😀\n",
            "a  b  c\n\n\nd",
            "...!!!???",
        )
        for (s in samples) {
            var text = s
            var presses = 0
            while (text.isNotEmpty()) {
                val n = DeleteWordLogic.charsToDelete(text)
                assert(n > 0) { "no progress on '$text'" }
                text = text.dropLast(n)
                presses++
                assert(presses < 100)
            }
        }
    }

    @Test fun walkThroughASentence() {
        var text = "Hello, world! It's 3.14 pm.\nBye"
        val steps = mutableListOf<String>()
        while (text.isNotEmpty()) {
            val n = DeleteWordLogic.charsToDelete(text)
            steps += text.takeLast(n)
            text = text.dropLast(n)
        }
        assertEquals(listOf("Bye", "\n", ".", "pm", "3.14 ", "It's ", "! ", "world", ", ", "Hello"), steps)
    }

    @Test fun worksOnLongInputQuickly() {
        val long = "word ".repeat(20000)
        val t0 = System.nanoTime()
        repeat(200) { DeleteWordLogic.charsToDelete(long) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assert(ms < 2000) { "too slow: $ms ms" }
    }

    // ---- keycap emoji, lookback cap ------------------------------------------------------------------------------

    @Test fun keycapEmojiIsOneEmojiNotAWord() {
        val keycap = "1\uFE0F\u20E3"
        assertEquals(keycap.length, DeleteWordLogic.charsToDelete("no$keycap"))
        assertEquals(keycap.length, DeleteWordLogic.charsToDelete("see $keycap"))
        assertEquals("#\uFE0F\u20E3".length, DeleteWordLogic.charsToDelete("tag #\uFE0F\u20E3"))
        assertEquals("*\uFE0F\u20E3".length, DeleteWordLogic.charsToDelete("x *\uFE0F\u20E3"))
        // a plain digit is still a word
        assertEquals(4, DeleteWordLogic.charsToDelete("a 2024"))
    }

    @Test fun emojiPresentationSequenceIsOneEmoji() {
        val heart = "\u2764\uFE0F"
        assertEquals(heart.length, DeleteWordLogic.charsToDelete("love $heart"))
        val digitFe0f = "7\uFE0F" // digit with a presentation selector but no keycap
        assertEquals(digitFe0f.length, DeleteWordLogic.charsToDelete("x $digitFe0f"))
    }

    @Test fun lookbackIsCappedAndNeverSplitsASurrogatePair() {
        val long = "a".repeat(10_000)
        assertEquals(DeleteWordLogic.MAX_LOOKBACK, DeleteWordLogic.charsToDelete(long))
        // a surrogate pair straddling the cap boundary is not split
        val pairs = "\uD83D\uDE00".repeat(300) // 600 chars, each an emoji
        val n = DeleteWordLogic.charsToDelete(pairs)
        assertEquals(2, n)
        val spaces = " ".repeat(5000)
        assertEquals(DeleteWordLogic.MAX_LOOKBACK, DeleteWordLogic.charsToDelete(spaces))
        val word = "\uD83D\uDE00".repeat(300) + "x".repeat(DeleteWordLogic.MAX_LOOKBACK - 1)
        val m = DeleteWordLogic.charsToDelete(word)
        assertTrue(m <= DeleteWordLogic.MAX_LOOKBACK)
        assertTrue(m == DeleteWordLogic.MAX_LOOKBACK - 1)
    }

}
