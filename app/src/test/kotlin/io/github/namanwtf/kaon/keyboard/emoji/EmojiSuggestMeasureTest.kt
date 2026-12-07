package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Measures what the emoji suggestions cost, prints the numbers (see the test report) and holds them to generous limits: the
 * index file and its size in memory, the time to read it, and the time one keystroke spends looking up the word.
 */
class EmojiSuggestMeasureTest {
    private val list = EmojiTestSupport.realList()

    @Test
    fun theIndexIsSmallAndReadFast() {
        val file = EmojiTestSupport.file("suggest_en.txt")
        val bytes = file.length()
        // read it a few times for a steady figure
        var best = Long.MAX_VALUE
        var index: EmojiWordIndex? = null
        repeat(15) {
            val t = System.nanoTime()
            index = file.bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) }
            best = minOf(best, System.nanoTime() - t)
        }
        val heap = heapOf { EmojiTestSupport.file("suggest_en.txt").bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) } as Any }
        println("SUGGEST-MEASURE file=$bytes bytes words=${index!!.size} parse=${best / 1000} us heap~${heap / 1024} KiB")
        assertTrue(bytes < 64 * 1024, "file: $bytes")
        assertTrue(best < 100_000_000L, "parse: ${best / 1000} us")
        assertTrue(heap < 512 * 1024, "heap: $heap")
    }

    @Test
    fun theChatIndexIsSmallAndReadFastToo() {
        val file = EmojiTestSupport.file("chat_en.txt")
        val bytes = file.length()
        var best = Long.MAX_VALUE
        var index: EmojiWordIndex? = null
        repeat(15) {
            val t = System.nanoTime()
            index = file.bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) }
            best = minOf(best, System.nanoTime() - t)
        }
        val heap = heapOf { EmojiTestSupport.file("chat_en.txt").bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) } as Any }
        println("SUGGEST-MEASURE chat file=$bytes bytes entries=${index!!.size} parse=${best / 1000} us heap~${heap / 1024} KiB")
        assertTrue(bytes < 16 * 1024, "file: $bytes")
        assertTrue(best < 100_000_000L, "parse: ${best / 1000} us")
        assertTrue(heap < 256 * 1024, "heap: $heap")
    }

    @Test
    fun theWholeEmojiDataIsAFewMegabytesAtMost() {
        val keep = ArrayList<Any>()
        var repo: EmojiRepository? = null
        val full = heapOf {
            val r = EmojiTestSupport.repository()
            r.ensureLoaded("en_qwerty")
            r.data!!.buildSearch()
            repo = r
            r
        }
        val names = heapOf { EmojiTestSupport.realList() }
        println("SUGGEST-MEASURE heap: full EmojiData with names, search and word index ~${full / 1024} KiB; emoji list with names alone ~${names / 1024} KiB")
        assertTrue(full < 6 * 1024 * 1024, "full data: $full")
        keep += repo!!
    }

    private fun heapOf(build: () -> Any?): Long {
        val rt = Runtime.getRuntime()
        repeat(3) { System.gc() }
        val before = rt.totalMemory() - rt.freeMemory()
        val keep = build()
        repeat(3) { System.gc() }
        val after = rt.totalMemory() - rt.freeMemory()
        check(keep != null)
        return (after - before).coerceAtLeast(0)
    }

    @Test
    fun aKeystrokeLookupTakesMicroseconds() {
        val index = EmojiTestSupport.realIndex(list)
        // the default rules, with the chat words and phrases and the words before each one in its sentence
        val chat = EmojiTestSupport.file("chat_en.txt").bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) }
        val suggester = EmojiSuggester(index, chat)
        val words = listOf("pizza", "love", "birthday", "xylophone", "the", "happy", "hello", "congratulations", "dog", "banana", "un", "wonderful")
        val before = words.indices.map { words.subList(maxOf(0, it - 4), it).toList() }
        // each word is typed letter by letter, as the keyboard reports it
        fun typeAll(): Int {
            var n = 0
            for ((k, w) in words.withIndex()) {
                for (i in 1..w.length) n += suggester.update(w.substring(0, i), false, k == 0, before[k])
                suggester.update(w, true, k == 0, before[k])
            }
            suggester.update("", false, false)
            return n
        }
        repeat(2000) { typeAll() }
        val rounds = 20_000
        val calls = (words.sumOf { it.length + 1 } + 1) * rounds
        val t = System.nanoTime()
        var sink = 0
        repeat(rounds) { sink += typeAll() }
        val ns = System.nanoTime() - t
        println("SUGGEST-MEASURE lookup avg=${ns / calls} ns per keystroke over $calls calls (sink $sink)")
        assertTrue(ns / calls < 20_000, "average ${ns / calls} ns per keystroke")
    }

    @Test
    fun theLookupWorkItselfDoesNotAllocate() {
        val index = EmojiTestSupport.realIndex(list)
        val buf = CharArray(TextFold.MAX_WORD)
        val words = arrayOf("pizza", "Love", "birthd", "xylophone")
        repeat(5000) { for (i in words.indices) { val w = words[i]; val n = TextFold.foldInto(w, buf); if (n > 0) index.find(buf, n) } }
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = bean.getThreadAllocatedBytes(Thread.currentThread().id)
        repeat(50_000) { for (i in words.indices) { val w = words[i]; val n = TextFold.foldInto(w, buf); if (n > 0) { index.find(buf, n); index.lowerBound(buf, n) } } }
        val used = bean.getThreadAllocatedBytes(Thread.currentThread().id) - before
        println("SUGGEST-MEASURE allocation in 200000 lookups: $used bytes")
        assertTrue(used < 32 * 1024, "allocated $used bytes")
    }
}
