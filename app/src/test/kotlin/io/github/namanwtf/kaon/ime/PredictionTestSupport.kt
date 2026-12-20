package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/** Shared helpers for the prediction integration tests: the shipped dictionaries and a store that saves on demand. */
object PredictionTestSupport {
    private val dictDir = File("src/main/assets/dicts")

    val source = object : DictionarySource {
        override fun has(language: String) = File(dictDir, "$language.kdic").isFile
        override fun open(language: String): InputStream = File(dictDir, "$language.kdic").inputStream()
        override fun openShorthand(): InputStream = File("src/main/assets/shorthand/shorthand.txt").inputStream()
        override fun openOlderPairs(language: String): InputStream? =
            File(dictDir, "older/$language.kdp").takeIf { it.isFile }?.inputStream()

        // a language pack's next-word table, as on a phone with the pack (and its switch on); -Dkaon.benchPackPairs=false
        // leaves them out (the bench's numbers without them)
        override fun openPairs(language: String): InputStream? =
            if (System.getProperty("kaon.benchPackPairs") == "false") null
            else File(dictDir, "$language.kdp").takeIf { it.isFile }?.inputStream()
    }

    /** The SHA-256 of Hinglish's dictionary in 0.1.16 (its manifest.tsv), the last version before the new language data. */
    const val HINGLISH_0_1_16_SHA256 = "c85484ffb4784f14e1ea8a25dd6336c184adfb240d61b1530637504e8f03ade2"

    /**
     * Hinglish's dictionary of 0.1.16, byte for byte: the shipped one with the word pair section of 0.1.16 in place of its own
     * (the words did not change; `tools/dicts/older_pairs.py` keeps that section as a test resource), checked against
     * [HINGLISH_0_1_16_SHA256].
     */
    val hinglish0116: ByteArray by lazy {
        val current = File(dictDir, "hi-latn.kdic").readBytes()
        val section = File("src/test/resources/next-word/hi-latn-0.1.16.pairs").readBytes()
        fun le32(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
        var pos = 7 + current[6] + 4
        pos += 1 + 2 * (current[pos].toInt() and 0xFF)
        val trieLen = le32(current, pos)
        val bigramLen = le32(current, pos + 4)
        val casedLen = le32(current, pos + 8)
        val body = pos + 16
        val out = java.io.ByteArrayOutputStream()
        out.write(current, 0, pos)
        val lens = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(trieLen).putInt(section.size).putInt(casedLen).putInt(0).array()
        out.write(lens)
        out.write(current, body, trieLen)
        out.write(section)
        out.write(current, body + trieLen + bigramLen, casedLen)
        val bytes = out.toByteArray()
        val crc = java.util.zip.CRC32().apply { update(bytes, 0, pos + 12); update(bytes, pos + 16, bytes.size - pos - 16) }.value
        java.nio.ByteBuffer.wrap(bytes, pos + 12, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(crc.toInt())
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(sha == HINGLISH_0_1_16_SHA256) { "not the Hinglish dictionary of 0.1.16: $sha" }
        bytes
    }

    /** A scheduler that keeps scheduled tasks until the test runs them. */
    class ManualScheduler : SaveScheduler {
        val scheduled = ArrayList<Pair<Long, Runnable>>()
        var cancelled = 0
        var shutdowns = 0
        private val queued = ArrayList<Runnable>()

        override fun schedule(delayMs: Long, task: Runnable): Runnable {
            val entry = delayMs to task
            scheduled += entry
            return Runnable {
                if (scheduled.remove(entry)) cancelled++
            }
        }

        override fun run(task: Runnable) {
            queued += task
        }

        override fun shutdown() {
            shutdowns++
        }

        /** How many tasks [run] was given that have not run yet. */
        fun pending(): Int = queued.size

        /** Runs only what [run] was given (at once, in the background), not what waits for a delay. */
        fun runQueued() {
            while (queued.isNotEmpty()) queued.removeAt(0).run()
        }

        /** Runs what [run] was given, then the scheduled tasks. */
        fun runAll() {
            while (queued.isNotEmpty()) queued.removeAt(0).run()
            while (scheduled.isNotEmpty()) scheduled.removeAt(0).second.run()
        }
    }

    fun tempDir(): File = Files.createTempDirectory("kaon-learned").toFile().also { it.deleteOnExit() }

    fun store(dir: File = tempDir(), scheduler: SaveScheduler = ManualScheduler()) = UserDictionaryStore(dir, scheduler, 30_000L)

    fun provider(store: UserDictionaryStore = store(), dictionaries: KdicDictionaries = KdicDictionaries(source)) =
        KdicSuggestionProvider(dictionaries, store)

    /** The letter keys of a real shipped layout laid out on a phone-sized view. */
    fun keys(languageId: String = "en_qwerty"): LetterKeyGeometry = SwipeTestSupport.geometry(languageId).first

    fun request(
        composing: String,
        previous: List<String> = emptyList(),
        language: String = "en_qwerty",
        incognito: Boolean = false,
        autoCorrect: Boolean = true,
    ) = SuggestionRequest(composing, previous, language, "en-US", 3, incognito, autoCorrect)
}
