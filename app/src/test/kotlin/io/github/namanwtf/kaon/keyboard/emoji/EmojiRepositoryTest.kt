package io.github.namanwtf.kaon.keyboard.emoji

import java.io.File
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EmojiRepositoryTest {
    private fun cacheFile() = File.createTempFile("emoji-cache", ".bin").also { it.delete(); it.deleteOnExit() }

    @Test
    fun nothingIsReadUntilItIsAskedFor() {
        val queued = ArrayList<Runnable>()
        val repo = EmojiRepository(EmojiTestSupport.DiskSource(), null, { queued += it }, { it.run() }, EmojiTestSupport.FakeProbe()) { Triple(34, "b", "f") }
        assertNull(repo.data)
        assertTrue(queued.isEmpty())
        var ready = 0
        repo.ensureLoaded("en_qwerty") { ready++ }
        repo.ensureLoaded("en_qwerty") { ready++ }
        assertEquals(1, queued.size, "asking twice reads once")
        assertEquals(0, ready)
        queued.single().run()
        assertEquals(2, ready, "both callbacks run, on the poster")
        assertNotNull(repo.data)
    }

    @Test
    fun theDataIsLoadedOffTheCallingThread() {
        var runOn: Thread? = null
        val repo = EmojiRepository(EmojiTestSupport.DiskSource(), null, Executor { r -> Thread { runOn = Thread.currentThread(); r.run() }.also { it.start(); it.join() } }, { it.run() }, EmojiTestSupport.FakeProbe()) { Triple(34, "b", "f") }
        repo.ensureLoaded("en_qwerty")
        assertNotNull(repo.data)
        assertTrue(runOn !== Thread.currentThread())
    }

    @Test
    fun anAlreadyLoadedLanguageAnswersAtOnce() {
        val repo = EmojiTestSupport.repository()
        repo.ensureLoaded("en_qwerty")
        val d = repo.data
        var ready = false
        repo.ensureLoaded("en_dvorak") { ready = true }
        assertTrue(ready)
        assertSame(d, repo.data)
    }

    @Test
    fun namesFallBackToEnglishButSuggestionsDoNot() {
        val repo = EmojiTestSupport.repository()
        // a language without a names file of its own (every layout language has one since CLDR names were added)
        repo.ensureLoaded("xx_qwerty")
        val d = repo.data!!
        assertEquals("en", d.nameLanguage)
        assertEquals("xx", d.layoutLanguage)
        assertEquals("pizza", d.list.find("🍕")!!.name)
        assertNull(d.suggest)
        // German has its names, and still no suggestions
        repo.ensureLoaded("de_qwertz")
        assertEquals("de", repo.data!!.nameLanguage)
        assertNull(repo.data!!.suggest)
        repo.ensureLoaded("en_qwerty")
        assertNotNull(repo.data!!.suggest)
        assertEquals("en", repo.data!!.layoutLanguage)
    }

    @Test
    fun anotherLanguageCanBeAddedByFilesAlone() {
        val names = EmojiTestSupport.file("names_en.txt").readLines().map { if (it.startsWith("pizza\t")) "pizza hindi\tx" else it }.joinToString("\n")
        val suggest = EmojiTestSupport.file("suggest_en.txt").readText()
        val repo = EmojiTestSupport.repository(source = EmojiTestSupport.DiskSource(mapOf("names_xx.txt" to names, "suggest_xx.txt" to suggest)))
        repo.ensureLoaded("xx_layout")
        val d = repo.data!!
        assertEquals("xx", d.nameLanguage)
        assertEquals("pizza hindi", d.list.find("🍕")!!.name)
        assertNotNull(d.suggest)
    }

    @Test
    fun namesForAnotherListAreNotUsed() {
        val broken = EmojiTestSupport.file("names_en.txt").readText().replace(Regex("set (\\d+) [0-9a-f]{12}"), "set $1 000000000000")
        val repo = EmojiTestSupport.repository(source = EmojiTestSupport.DiskSource(mapOf("names_en.txt" to broken)))
        repo.ensureLoaded("en_qwerty")
        assertEquals("", repo.data!!.list.entries[0].name, "no names rather than wrong ones")
    }

    @Test
    fun aMissingFileLeavesNoDataAndDoesNotCrash() {
        val repo = EmojiTestSupport.repository(source = EmojiTestSupport.DiskSource(hide = setOf("emoji.txt")))
        var ready = false
        repo.ensureLoaded("en_qwerty") { ready = true }
        assertTrue(ready)
        assertNull(repo.data)
    }

    @Test
    fun suggestionsAreMissingButTheRestWorksWhenTheirFileIsGone() {
        val repo = EmojiTestSupport.repository(source = EmojiTestSupport.DiskSource(hide = setOf("suggest_en.txt")))
        repo.ensureLoaded("en_qwerty")
        assertNotNull(repo.data)
        assertNull(repo.data!!.suggest)
    }

    @Test
    fun releaseDropsTheDataAndAnUnfinishedLoadIsDiscarded() {
        val queued = ArrayList<Runnable>()
        val repo = EmojiRepository(EmojiTestSupport.DiskSource(), null, { queued += it }, { it.run() }, EmojiTestSupport.FakeProbe()) { Triple(34, "b", "f") }
        var ready = false
        repo.ensureLoaded("en_qwerty") { ready = true }
        repo.release()
        queued.single().run()
        assertFalse(ready)
        assertNull(repo.data)
        repo.ensureLoaded("en_qwerty")
        assertEquals(2, queued.size)
    }

    @Test
    fun theGlyphAnswerIsStoredAndNotComputedAgain() {
        val file = cacheFile()
        val probe = EmojiTestSupport.FakeProbe { it == "😀" }
        EmojiTestSupport.repository(probe = probe, cache = file).also { it.ensureLoaded("en_qwerty") }
        val calls = probe.calls
        assertTrue(calls >= 1923)
        val again = EmojiTestSupport.repository(probe = probe, cache = file)
        again.ensureLoaded("en_qwerty")
        assertEquals(calls, probe.calls, "the second start reads the file")
        assertFalse(again.data!!.isSupported(again.data!!.list.entries[0]))
    }

    @Test
    fun skinToneVariantsAreCheckedOnlyWhenAskedAndOnce() {
        val probe = EmojiTestSupport.FakeProbe { it == "👋🏾" }
        val repo = EmojiTestSupport.repository(probe = probe)
        repo.ensureLoaded("en_qwerty")
        val d = repo.data!!
        val wave = d.list.find("👋")!!
        val before = probe.calls
        assertEquals("👋🏽", d.textFor(wave, 2))
        assertEquals("👋", d.textFor(wave, 3), "a variant the font lacks gives the plain emoji")
        assertEquals("👋", d.textFor(wave, -1))
        assertFalse(d.hasTones(wave))
        val after = probe.calls
        d.textFor(wave, 2); d.textFor(wave, 3); d.hasTones(wave)
        assertEquals(after, probe.calls, "answers are remembered")
        assertTrue(after > before)
        assertEquals("😀", d.textFor(d.list.find("😀")!!, 2), "an emoji without tones has none")
    }
}
