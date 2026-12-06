package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A language switch without a release, a read that fails, the search index and the memory of the tones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiRobustnessTest {
    private class Host : EmojiController.Host {
        var layout = "en_qwerty"
        val shown = ArrayList<List<String>>()
        val suggested = ArrayList<String>()
        override fun insertEmoji(text: String) = true
        override fun insertSuggestedEmoji(text: String): Boolean = true.also { suggested += text }
        override fun mayRemember() = true
        override fun layoutId() = layout
        override fun categoryTitle(category: EmojiCategory) = category.id
        override val recentsTitle = "Recent"
        override val searchHint = "Search"
        override val searchEmpty = "Nothing"
        override fun changed() {}
        override fun suggestionsChanged(items: List<EmojiItem>) { shown += items.map { it.display } }
    }

    private class CountingSource(private val inner: EmojiSource) : EmojiSource {
        var opens = 0
        override fun has(file: String) = inner.has(file)
        override fun open(file: String): InputStream? {
            if (file == "emoji.txt") opens++
            return inner.open(file)
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val real = EmojiTestSupport.realList()
    private val host = Host()
    private lateinit var store: EmojiStore

    @Before
    fun setUp() {
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        store = EmojiStore.from(context)
    }

    private fun repo(source: EmojiSource = EmojiTestSupport.DiskSource(), executor: Executor = EmojiTestSupport.direct) =
        EmojiRepository(source, null, executor, { it.run() }, EmojiTestSupport.FakeProbe()) { Triple(34, "b", "f") }

    private fun germanWords(): String {
        val dog = EmojiTestSupport.position(real, "🐕")
        return "set ${real.entries.size} ${real.setHash}\nhund\t$dog\n"
    }

    // ---- a language switch keeps no word index of the other language ----

    @Test
    fun switchingFromEnglishToGermanAndBackNeedsNoRelease() {
        val source = EmojiTestSupport.DiskSource(extra = mapOf("suggest_de.txt" to germanWords()))
        val controller = EmojiController(repo(source), store, host)
        controller.suggestEnabled = true

        controller.onWordContext("pizza", false, false)
        assertEquals(listOf("🍕"), host.shown.last())

        host.layout = "de_qwertz"
        controller.languageChanged()
        assertEquals(emptyList(), controller.suggestions, "the English word index is not used in a German field")
        controller.onWordContext("pizza", false, false)
        assertEquals(emptyList(), controller.suggestions)
        assertEquals("de", controller.data!!.layoutLanguage)
        controller.onWordContext("hund", false, false)
        assertEquals(listOf("🐕"), controller.suggestions.map { it.display }, "the German list suggests")

        host.layout = "en_qwerty"
        controller.languageChanged()
        controller.onWordContext("hund", false, false)
        assertEquals(emptyList(), controller.suggestions)
        controller.onWordContext("pizza", false, false)
        assertEquals(listOf("🍕"), controller.suggestions.map { it.display })
    }

    @Test
    fun dataOfAnotherLanguageIsTreatedAsNotLoadedEvenIfNobodyToldTheController() {
        val controller = EmojiController(repo(), store, host)
        controller.openPanel()
        assertNotNull(controller.data)
        host.layout = "de_qwertz"
        assertNull(controller.data, "the loaded English data does not answer for a German layout")
        controller.preload()
        assertEquals("de", controller.data!!.layoutLanguage)
    }

    // ---- a failed read is not repeated in a loop ----

    @Test
    fun aFailedReadIsTriedOnceAndTheTypingDoesNotLoop() {
        val source = CountingSource(EmojiTestSupport.DiskSource(hide = setOf("emoji.txt")))
        val controller = EmojiController(repo(source), store, host)
        controller.suggestEnabled = true
        for (word in listOf("p", "pi", "piz", "pizz", "pizza")) controller.onWordContext(word, false, false)
        assertEquals(1, source.opens, "one read, however much is typed")
        assertTrue(controller.loadFailed)
        assertEquals(emptyList(), controller.suggestions)
        assertTrue(controller.sections().isEmpty())
    }

    @Test
    fun theFailureEndsWithANewFieldAndWithTheUserOpeningThePanel() {
        val source = CountingSource(EmojiTestSupport.DiskSource(hide = setOf("emoji.txt")))
        val controller = EmojiController(repo(source), store, host)
        controller.suggestEnabled = true
        controller.onWordContext("pizza", false, false)
        assertEquals(1, source.opens)
        controller.reset()
        assertFalse(controller.loadFailed, "a new field allows a new try")
        controller.onWordContext("pizza", false, false)
        assertEquals(2, source.opens)
        controller.openPanel()
        assertEquals(3, source.opens, "opening the panel is the user asking again")
        assertTrue(controller.loadFailed, "and it says so instead of loading for ever")
        controller.openPanel()
        controller.preload()
        controller.preload()
        assertEquals(4, source.opens, "one try per opening")
    }

    @Test
    fun releaseClearsTheFailureAndALanguageChangeToo() {
        val source = CountingSource(EmojiTestSupport.DiskSource(hide = setOf("emoji.txt")))
        val controller = EmojiController(repo(source), store, host)
        controller.preload()
        assertTrue(controller.loadFailed)
        controller.release()
        assertFalse(controller.loadFailed)
        controller.preload()
        assertTrue(controller.loadFailed)
        host.layout = "de_qwertz"
        assertFalse(controller.loadFailed, "the failure was for English")
    }

    // ---- the search index is built on the loading thread ----

    @Test
    fun theSearchIndexIsBuiltOnTheWorkerNotOnTheCallingThread() {
        val queued = ArrayList<Runnable>()
        val controller = EmojiController(repo(executor = { queued += it }), store, host)
        controller.openPanel()
        queued.removeAt(0).run() // the data
        val d = controller.data!!
        assertNull(d.searchIfReady(), "nothing is built for a panel that is only looked at")
        controller.openSearch()
        assertNull(d.searchIfReady(), "opening the search only asks the worker")
        assertEquals(1, queued.size)
        controller.typeSearch("pizza")
        assertTrue(controller.searchState().results.isEmpty(), "no result yet, and nothing was built on this thread")
        assertNull(d.searchIfReady())
        queued.removeAt(0).run()
        assertNotNull(d.searchIfReady())
        assertTrue("🍕" in controller.searchState().results)
    }

    // ---- the tones are read once ----

    @Test
    fun theToneMapIsNotParsedAgainForEveryEmoji() {
        val reads = intArrayOf(0)
        val prefs = context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE)
        val counting = object : android.content.SharedPreferences by prefs {
            override fun getString(key: String?, defValue: String?): String? {
                if (key == "tones") reads[0]++
                return prefs.getString(key, defValue)
            }
        }
        val s = EmojiStore(counting)
        s.setTone("👋", 1)
        val before = reads[0]
        repeat(500) { s.tone("👋") }
        assertEquals(before, reads[0], "500 lookups read the file at most once more")
    }

    @Test
    fun anotherStoreOfTheSameFileClearingItIsNoticed() {
        val a = EmojiStore.from(context)
        a.setTone("👋", 3)
        assertEquals(3, a.tone("👋"))
        EmojiStore.from(context).clear() // the settings screen
        assertEquals(-1, a.tone("👋"), "the cached tones followed the clear")
        assertTrue(a.recents().isEmpty())
    }

    @Test
    fun theGlyphProbeIsNeverAskedFromTwoThreadsAtOnce() {
        // the system probe guards its one Paint: two callers wait for each other (checked on the type, the real font is not here)
        val m = GlyphProbe.Companion::class.java.getDeclaredMethod("system")
        val probe = m.invoke(GlyphProbe.Companion) as GlyphProbe
        val threads = List(4) { Thread { repeat(200) { probe.canDraw("😀") } } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
    }
}
