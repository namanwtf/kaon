package io.github.namanwtf.kaon.voicecleanup

import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Adversarial and long inputs: no exception, no stack overflow, bounded work, edit spans stay valid. */
class RobustnessTest {

    /** Runs [block] on a thread with a deliberately small stack (256 KB) so any recursion shows up as an error. */
    private fun <T> onSmallStack(block: () -> T): T {
        val result = AtomicReference<Any?>()
        val failure = AtomicReference<Throwable?>()
        val th = Thread(null, {
            try {
                result.set(block())
            } catch (t: Throwable) {
                failure.set(t)
            }
        }, "small-stack", 256 * 1024)
        th.start()
        th.join()
        failure.get()?.let { throw AssertionError("failed on a small stack: $it", it) }
        @Suppress("UNCHECKED_CAST")
        return result.get() as T
    }

    private fun assertSpansValid(raw: String, r: CleanResult) {
        for (e in r.appliedEdits) {
            assertTrue(e.start in 0..raw.length && e.end in e.start..raw.length, "bad span $e")
            assertEquals(e.original, raw.substring(e.start, e.end), "span of ${e.type}")
        }
    }

    private val patterns: Map<String, (Int) -> String> = mapOf(
        "a-a-a-" to { n -> "a-".repeat(n / 2) + "a" },
        "1.1.1." to { n -> "1.".repeat(n / 2) + "1" },
        "1,2,1,2" to { n -> "1,2,".repeat(n / 4) + "1" },
        "1:2:3" to { n -> "1:2:".repeat(n / 4) + "3" },
        "a.a.a." to { n -> "a.".repeat(n / 2) },
        "e.g.e.g." to { n -> "e.g.".repeat(n / 4) },
        "don't don't" to { n -> "don't ".repeat(n / 6) },
        "word word" to { n -> "word ".repeat(n / 5) },
        "um um" to { n -> "um ".repeat(n / 3) },
        "I I I" to { n -> "I ".repeat(n / 2) },
        "sentences" to { n -> "Go. ".repeat(n / 4) },
        "commas" to { n -> ", ".repeat(n / 2) },
        "newlines" to { n -> "\n".repeat(n) },
        "spaces" to { n -> " ".repeat(n) + "x" },
        "brackets" to { n -> "[".repeat(n) },
        "parens" to { n -> "(".repeat(n / 2) + ")".repeat(n / 2) },
        "stars" to { n -> "*".repeat(n) },
        "notes" to { n -> "\u266A ".repeat(n / 2) },
        "emoji" to { n -> "\uD83D\uDE00".repeat(n / 2) },
        "scratch that" to { n -> "scratch that ".repeat(n / 13) },
        "cue words" to { n -> "5, no wait, 6, sorry, 7, I mean ".repeat(n / 30) },
        "devanagari" to { n -> "\u0928\u0939\u0940\u0902 ".repeat(n / 5) },
        "mixed" to { n -> "um a-b 1.2, no wait 3 comma period ".repeat(n / 35) },
    )

    @Test fun twentyThousandCharPatternsDoNotOverflowTheStack() {
        for ((name, make) in patterns) {
            for (language in listOf(null, "hinglish")) {
                for (opts in listOf(CleanOptions(), CleanOptions(spokenPunctuation = true, numbersAsDigits = true))) {
                    val raw = make(20_000)
                    val r = onSmallStack { TranscriptCleaner(opts).clean(raw, language) }
                    assertSpansValid(raw, r)
                    assertTrue(r.original === raw || r.original == raw, name)
                }
            }
        }
    }

    @Test fun longerThanTheChunkThresholdIsProcessedInChunks() {
        for ((name, make) in patterns) {
            val raw = make(120_000)
            val t0 = System.nanoTime()
            val r = onSmallStack { TranscriptCleaner().clean(raw) }
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertSpansValid(raw, r)
            assertTrue(ms < 20_000, "$name: $ms ms for ${raw.length} chars")
        }
    }

    @Test fun veryLongPunctuatedDictationIsCleanedEverywhere() {
        val raw = (0 until 4000).joinToString(" ") { "um sentence number $it is, you know, here." }
        assertTrue(raw.length > 100_000)
        val r = TranscriptCleaner().clean(raw)
        assertSpansValid(raw, r)
        assertTrue(!r.text.contains("um "), "a filler survived")
        assertTrue(!r.text.contains("you know"), "a filler survived")
        assertTrue(r.text.contains("Sentence number 3999 is here."))
        assertTrue(r.text.startsWith("Sentence number 0 is here. Sentence number 1 is here."))
        // chunk borders do not lose or duplicate sentences
        assertEquals(4000, Regex("number (\\d+) is here").findAll(r.text).count())
    }

    @Test fun chunkingKeepsLineBreaks() {
        val raw = (0 until 3000).joinToString("\n") { "line $it has some words in it" }
        val r = TranscriptCleaner(CleanOptions(addEndingPunctuation = false)).clean(raw)
        assertEquals(3000, r.text.lines().size)
        assertSpansValid(raw, r)
    }

    @Test fun shortInputIsNotChunked() {
        val raw = "um I think we should go. ".repeat(10)
        assertTrue(raw.length < TranscriptCleaner.CHUNK_THRESHOLD)
        // identical to cleaning the same text twice: no chunking side effects below the threshold
        assertEquals(TranscriptCleaner().clean(raw), TranscriptCleaner().clean(raw))
    }

    @Test fun adversarialTextNeverThrows() {
        val rnd = Random(7)
        val alphabet = listOf("a", "1", ".", ",", "-", "'", "\u2019", " ", "\n", "\r\n", "\u00E9", "\u0663", "_", ":", "!", "?",
            "\uD83D\uDE00", "\u200D", "\u0301", "[", "]", "(", ")", "*", "\u266A", "um", "no wait", "scratch that", "e.g.")
        repeat(2000) {
            val raw = (0 until rnd.nextInt(0, 60)).joinToString("") { alphabet[rnd.nextInt(alphabet.size)] }
            val r = TranscriptCleaner(CleanOptions(spokenPunctuation = true, numbersAsDigits = true)).clean(raw, if (it % 2 == 0) null else "hi")
            assertSpansValid(raw, r)
        }
    }

    // ---- tokenizer: the scanner replaced a regex; they must agree --------------------------------------------------------

    /** The regex the scanner replaced, kept here as an oracle (it is only safe on short strings). */
    private val oracle = Regex(
        "(\\r\\n|\\n|\\r)" +
            "|((?:\\p{L}\\.){2,})" +
            "|(\\p{N}+(?:[.,:]\\p{N}+)*(?![\\p{L}\\p{M}\\p{N}_]))" +
            "|([\\p{L}\\p{M}\\p{N}_]+(?:['\\u2019\\-][\\p{L}\\p{M}\\p{N}_]+)*)" +
            "|(\\S)",
    )

    private fun oracleTokens(raw: String): List<String> {
        val out = ArrayList<String>()
        var last = 0
        for (m in oracle.findAll(raw)) {
            val gap = raw.substring(last, m.range.first)
            val space = gap.isNotEmpty() && gap.any { it != '\r' && it != '\n' }
            val kind = when {
                m.groups[1] != null -> TK.NEWLINE
                m.groups[3] != null -> TK.NUMBER
                m.groups[2] != null || m.groups[4] != null -> TK.WORD
                else -> TK.PUNCT
            }
            out += "${if (kind == TK.NEWLINE) "\n" else m.value}|$kind|$space|${m.range.first}|${m.range.last + 1}"
            last = m.range.last + 1
        }
        return out
    }

    private fun scannerTokens(raw: String) = Tokens.tokenize(raw).map { "${it.text}|${it.kind}|${it.space}|${it.start}|${it.end}" }

    @Test fun scannerAgreesWithTheOldRegexOnRandomShortStrings() {
        val rnd = Random(11)
        // no exotic white space here: the regex's \S treated e.g. NBSP as a token, the scanner treats it as a space
        val alphabet = listOf("a", "B", "1", "22", ".", ",", ":", "-", "'", "\u2019", " ", "  ", "\t", "\n", "\r\n", "\r",
            "\u00E9", "\u0663", "\u0928", "\u093F", "_", "!", "?", "\u2026", "\uD83D\uDE00", "e.", "5:30", "1,000.5", "x-y")
        repeat(30_000) {
            val raw = (0 until rnd.nextInt(0, 14)).joinToString("") { alphabet[rnd.nextInt(alphabet.size)] }
            assertEquals(oracleTokens(raw), scannerTokens(raw), "tokens of '${raw.replace("\n", "\\n").replace("\r", "\\r")}'")
        }
    }

    @Test fun scannerHandlesTheDocumentedShapes() {
        assertEquals(listOf("don't", "well-known", "e.g.", "5:30", "1,000.50", "3.14"), Tokens.tokenize("don't well-known e.g. 5:30 1,000.50 3.14").map { it.text })
        assertEquals(listOf("1a", ".", "1"), Tokens.tokenize("1a.1").map { it.text })
        assertEquals(listOf("a", "-", "-", "b"), Tokens.tokenize("a--b").map { it.text })
        assertEquals(listOf("x", "-"), Tokens.tokenize("x-").map { it.text })
    }

    // ---- state -----------------------------------------------------------------------------------------------------------

    @Test fun oneInstanceCanBeSharedAcrossThreads() {
        val cleaner = TranscriptCleaner()
        val inputs = listOf(
            "um I think we should go", "at 5, no wait, 6", "I want coffee, scratch that, I want tea",
            "I have to scratch that itch", "[BLANK_AUDIO] hello", "toh, main kal aaunga", "we met, like, three times",
        )
        val langs = listOf(null, "en", "hi", "hinglish")
        val expected = inputs.flatMap { i -> langs.map { l -> Triple(i, l, cleaner.clean(i, l)) } }
        val errors = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val threads = (0 until 8).map { n ->
            Thread {
                repeat(300) { round ->
                    val (i, l, want) = expected[(n * 31 + round) % expected.size]
                    val got = cleaner.clean(i, l)
                    if (got != want) errors += "'$i' $l: $got != $want"
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(errors.isEmpty(), errors.take(3).toString())
    }

    @Test fun sameInputSameOutput() {
        val c = TranscriptCleaner()
        val raw = "um so, like, I went, you know, to the store, no wait, the mall at 5, sorry, 6"
        val first = c.clean(raw)
        repeat(50) { assertEquals(first, c.clean(raw)) }
    }

    // ---- "scratch that" never empties a sentence it is only a part of -----------------------------------------------------

    @Test fun midSentenceScratchThatNeverEmptiesTheOutput() {
        val subjects = listOf("I have to", "I'll", "let's", "Please don't", "he said", "we need to", "you can", "she will", "they might", "to")
        val verbs = listOf("scratch that", "strike that")
        val tails = listOf("itch", "off the list", "deal", "out later", "", "balance", "chord")
        for (s in subjects) for (v in verbs) for (t in tails) {
            val raw = "$s $v $t".trim()
            val out = TranscriptCleaner().clean(raw).text
            assertTrue(out.isNotEmpty(), "'$raw' became empty")
            assertTrue(out.lowercase().contains(v.substringBefore(' ')), "'$raw' lost the verb: '$out'")
        }
    }
}
