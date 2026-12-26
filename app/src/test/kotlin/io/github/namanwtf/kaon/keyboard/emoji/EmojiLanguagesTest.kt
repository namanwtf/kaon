package io.github.namanwtf.kaon.keyboard.emoji

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Emoji in your languages" (docs/EMOJI.md): the phrase and topic emoji of the languages other than English, from their
 * download. Each language has a quality set (src/test/resources/emoji/quality_<lang>.txt): phrases that must offer their emoji,
 * and common words, look-alikes and negations that must offer nothing at any keystroke. The numbers are printed
 * (EMOJI-LANG lines in the test report). Without the download every language is exactly Kaon 0.1.37.
 */
class EmojiLanguagesTest {
    private val list = EmojiTestSupport.realList()

    private fun index(name: String): EmojiWordIndex =
        EmojiTestSupport.file(name).bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) } ?: error("$name does not fit emoji.txt")

    private fun suggester(lang: String) = EmojiSuggester(index("suggest_$lang.txt"), index("chat_$lang.txt"))

    private class Case(val sentence: List<String>, val emoji: String?)

    private fun cases(lang: String): List<Case> = File("src/test/resources/emoji/quality_$lang.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            when {
                line.startsWith("+ ") -> Case(line.substring(2).substringBefore(" = ").split(' '), line.substringAfter(" = ").trim())
                line.startsWith("- ") -> Case(line.substring(2).split(' '), null)
                else -> error("quality_$lang.txt: $line")
            }
        }

    /**
     * Types [words] as the keyboard reports them: each word letter by letter, then its space. Returns the emoji offered after
     * the last word's space, and whether anything was offered at any keystroke before.
     */
    private fun type(s: EmojiSuggester, words: List<String>): Pair<List<String>, Boolean> {
        s.reset()
        var any = false
        var last = emptyList<String>()
        for ((k, w) in words.withIndex()) {
            val before = words.subList(0, k)
            var i = 0
            while (i < w.length) {
                i += Character.charCount(w.codePointAt(i))
                if (s.update(w.substring(0, i), false, k == 0, before) > 0) any = true
            }
            val c = s.update(w, true, k == 0, before)
            if (c > 0) any = true
            last = (0 until c).map { list.entries[s.picks[it]].text }
        }
        return last to any
    }

    @Test
    fun everyLanguageOffersItsPhrasesAndNothingForCommonWords() {
        val failures = ArrayList<String>()
        var hits = 0
        var phrases = 0
        var falses = 0
        var commons = 0
        for (lang in LANGUAGES) {
            val s = suggester(lang)
            var h = 0
            var p = 0
            var f = 0
            var c = 0
            for (case in cases(lang)) {
                val (offered, any) = type(s, case.sentence)
                if (case.emoji != null) {
                    p++
                    if (bare(case.emoji) in offered.map(::bare)) h++ else failures += "$lang: \"${case.sentence.joinToString(" ")}\" offers $offered, not ${case.emoji}"
                } else {
                    c++
                    if (any) {
                        f++
                        failures += "$lang: \"${case.sentence.joinToString(" ")}\" offers an emoji"
                    }
                }
            }
            println("EMOJI-LANG $lang: $h/$p phrases offer their emoji, $f/$c common sentences offer one")
            hits += h
            phrases += p
            falses += f
            commons += c
        }
        println("EMOJI-LANG all: $hits/$phrases phrases, $falses/$commons false triggers")
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test
    fun aNegationBeforeTheWordOffersNothing() {
        val s = suggester("es")
        assertTrue(type(s, listOf("estoy", "cansado")).first.isNotEmpty())
        assertTrue(type(s, listOf("no", "estoy", "cansado")).first.isEmpty())
        val de = suggester("de")
        assertTrue(type(de, listOf("ich", "bin", "müde")).first.isNotEmpty())
        assertTrue(type(de, listOf("nicht", "müde")).first.isEmpty())
        // English's negations are not Spanish ones: "not" means nothing in a Spanish field
        assertTrue(type(s, listOf("not", "cansado")).first.isNotEmpty())
    }

    @Test
    fun aLanguagesPluralFindsItsWord() {
        val es = suggester("es")
        assertNotNull(type(es, listOf("gatos")).first.firstOrNull())
        assertEquals(type(es, listOf("gato")).first.firstOrNull(), type(es, listOf("gatos")).first.firstOrNull())
        val nl = suggester("nl")
        assertEquals(type(nl, listOf("hond")).first.firstOrNull(), type(nl, listOf("honden")).first.firstOrNull())
        assertNotNull(type(nl, listOf("honden")).first.firstOrNull())
    }

    @Test
    fun theListsAreWrittenInTheWideFoldAndEnglishIsNot() {
        for (lang in LANGUAGES) {
            for (name in listOf("suggest_$lang.txt", "chat_$lang.txt")) {
                val ix = index(name)
                if (name.startsWith("suggest_")) {
                    assertTrue(ix.wide, "$name is not folded wide")
                    assertNotNull(ix.negations, "$name has no negations")
                }
                // every word of the file is what typing it folds to, so each one can be found
                for (p in 0 until ix.size) for (w in ix.word(p).split(' ')) assertEquals(w, TextFold.foldWide(w), "$name: $w")
            }
        }
        val en = EmojiTestSupport.realIndex(list)
        assertFalse(en.wide)
        assertNull(en.negations)
        assertNull(en.plurals)
    }

    @Test
    fun theWideFoldIsTheGeneratorsFold() {
        val cases = mapOf(
            "Café" to "cafe", "NIÑO" to "nino", "Straße" to "strasse", "İstanbul" to "istanbul", "ılık" to "ilik",
            "Łódź" to "lodz", "Всё" to "все", "हूँ" to "हूं", "ख़ुशी" to "खुशी", "t'aime" to "taime", "d’accord" to "daccord",
            "사랑해" to "사랑해", "ㅋㅋㅋ" to "ㅋㅋㅋ", "çok" to "cok", "ü" to "u", "Œuf" to "œuf",
        )
        for ((typed, folded) in cases) assertEquals(folded, TextFold.foldWide(typed), typed)
        for (bad in listOf("", "e-mail", "a/b", "😀", "x".repeat(TextFold.MAX_WORD + 1), "#tag")) assertNull(TextFold.foldWide(bad), bad)
        // English keeps its own fold: the possessive goes there, not in the wide one
        assertEquals("love", TextFold.fold("love's"))
        assertEquals("loves", TextFold.foldWide("love's"))
    }

    // ---- without the download: Kaon 0.1.37 ----

    @Test
    fun withoutTheDownloadNoLanguageButEnglishHasSuggestions() {
        val repo = EmojiTestSupport.repository()
        for (layout in listOf("de_qwertz", "es_qwerty", "hi_inscript", "hi_latn_qwerty", "ru_jcuken", "ko_dubeolsik")) {
            repo.ensureLoaded(layout)
            val d = repo.data!!
            assertNull(d.suggest, layout)
            assertNull(d.chat, layout)
        }
        repo.ensureLoaded("ko_dubeolsik")
        assertEquals("en", repo.data!!.nameLanguage)
        repo.ensureLoaded("en_qwerty")
        assertNotNull(repo.data!!.suggest)
        assertNotNull(repo.data!!.chat)
    }

    @Test
    fun withTheDownloadEachLanguageGetsItsOwnLists() {
        val repo = EmojiTestSupport.repository(source = EmojiTestSupport.DiskSource(packs = true))
        repo.ensureLoaded("de_qwertz")
        assertTrue(repo.data!!.suggest!!.wide)
        assertEquals("de", repo.data!!.layoutLanguage)
        // Hinglish reads its own lists, "Hindi (Latin to Devanagari)" Hindi's
        repo.ensureLoaded("hi_latn_qwerty")
        assertEquals("hi_latn", repo.data!!.layoutLanguage)
        assertNotNull(repo.data!!.suggest!!.find("pyaar".toCharArray(), 5).takeIf { it >= 0 })
        repo.ensureLoaded("hi_translit_qwerty")
        assertEquals("hi", repo.data!!.layoutLanguage)
        // Korean's names come with its download, and "Emoji names in your language" off keeps English, as before
        repo.ensureLoaded("ko_dubeolsik")
        assertEquals("ko", repo.data!!.nameLanguage)
        assertContains(repo.data!!.search.search("고양이").map { it.text }, "🐱")
        repo.localNames = false
        repo.ensureLoaded("ko_dubeolsik")
        assertEquals("en", repo.data!!.nameLanguage)
        // Japanese and Chinese keep English
        repo.localNames = true
        repo.ensureLoaded("ja_romaji")
        assertEquals("en", repo.data!!.nameLanguage)
        assertNull(repo.data!!.suggest)
    }

    // ---- cost ----

    @Test
    fun aKeystrokeCostsMicrosecondsInEveryLanguage() {
        val sentences = LANGUAGES.associateWith { lang -> cases(lang).map { it.sentence } }
        for (lang in LANGUAGES) {
            val s = suggester(lang)
            val all = sentences.getValue(lang)
            repeat(300) { for (w in all) type(s, w) }
            val keys = all.sumOf { ws -> ws.sumOf { it.codePointCount(0, it.length) + 1 } }
            val rounds = 1500
            val t = System.nanoTime()
            repeat(rounds) { for (w in all) type(s, w) }
            val ns = (System.nanoTime() - t) / (keys.toLong() * rounds)
            val bytes = File(EmojiTestSupport.file("suggest_$lang.txt").path).length() + EmojiTestSupport.file("chat_$lang.txt").length()
            val heap = heapOf { listOf(index("suggest_$lang.txt"), index("chat_$lang.txt")) }
            println("EMOJI-LANG cost $lang: ${ns} ns per keystroke (with the test's own bookkeeping), files $bytes bytes, heap ~${heap / 1024} KiB")
            assertTrue(ns < 50_000, "$lang: $ns ns per keystroke")
            assertTrue(heap < 512 * 1024, "$lang: heap $heap")
        }
    }

    @Test
    fun theWideLookupDoesNotAllocateForWordsOfOtherScripts() {
        val ix = index("suggest_ru.txt")
        val buf = CharArray(TextFold.MAX_WORD)
        val words = arrayOf("собака", "Привет", "कुत्ता", "사랑", "gato", "Café", "niño", "Łódź")
        repeat(5000) { for (w in words) { val n = TextFold.foldWideInto(w, buf); if (n > 0) ix.find(buf, n) } }
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = bean.getThreadAllocatedBytes(Thread.currentThread().id)
        repeat(50_000) { for (w in words) { val n = TextFold.foldWideInto(w, buf); if (n > 0) { ix.find(buf, n); ix.lowerBound(buf, n) } } }
        val used = bean.getThreadAllocatedBytes(Thread.currentThread().id) - before
        println("EMOJI-LANG allocation in 400000 wide lookups: $used bytes")
        assertTrue(used < 32 * 1024, "allocated $used bytes")
    }

    /** An emoji without its variation selector: the quality sets may write ❤️ or ❤. */
    private fun bare(e: String) = e.replace("\uFE0F", "")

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

    private companion object {
        val LANGUAGES = listOf("es", "fr", "de", "it", "pt", "nl", "hi", "hi_latn", "ru", "tr", "pl", "id", "ko")
    }
}
