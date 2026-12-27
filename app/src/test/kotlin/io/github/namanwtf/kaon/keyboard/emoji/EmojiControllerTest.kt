package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport.position
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the panel, the search and the suggestions do, with the real emoji data and a fake field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiControllerTest {
    class FakeHost : EmojiController.Host {
        val inserted = ArrayList<String>()
        val suggested = ArrayList<String>()
        var remember = true
        var hasField = true
        var changes = 0
        val shown = ArrayList<List<String>>()
        override fun insertEmoji(text: String): Boolean = hasField.also { if (it) inserted += text }
        override fun insertSuggestedEmoji(text: String): Boolean = hasField.also { if (it) suggested += text }
        val completions = ArrayList<String?>()
        override fun insertSuggestedEmoji(text: String, completeTo: String?): Boolean = insertSuggestedEmoji(text).also { if (it) completions += completeTo }
        override fun mayRemember() = remember
        var layout = "en_qwerty"
        override fun layoutId() = layout
        override fun categoryTitle(category: EmojiCategory) = category.id
        override val recentsTitle = "Recent"
        override val searchHint = "Search"
        override val searchEmpty = "Nothing"
        override fun changed() { changes++ }
        override fun suggestionsChanged(items: List<EmojiItem>) { shown += items.map { it.display } }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = FakeHost()
    private lateinit var store: EmojiStore
    private lateinit var controller: EmojiController
    private var deny: (String) -> Boolean = { false }
    private val real = EmojiTestSupport.realList()

    @Before
    fun setUp() {
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        store = EmojiStore.from(context)
        build()
    }

    private var packs = false

    private fun build() {
        val repo = EmojiTestSupport.repository(probe = EmojiTestSupport.FakeProbe { deny(it) }, source = EmojiTestSupport.DiskSource(packs = packs))
        controller = EmojiController(repo, store, host)
    }

    private fun sections() = controller.sections()

    @Test
    fun theSectionsAreTheNineCategoriesInOrder() {
        controller.openPanel()
        assertEquals(EmojiController.Mode.PANEL, controller.mode)
        assertEquals(EmojiCategory.entries.map { it.id }, sections().map { it.title })
        assertEquals(EmojiCategory.entries.map { it.tabGlyph }, sections().map { it.tab })
    }

    @Test
    fun emojiTheFontCannotDrawAreNotShown() {
        deny = { it == "😀" || it == "🇮🇳" }
        build()
        controller.openPanel()
        val all = sections().flatMap { it.items }.map { it.display }
        assertFalse("😀" in all)
        assertFalse("🇮🇳" in all)
        assertTrue("😃" in all)
    }

    @Test
    fun aCategoryWhoseEmojiAreAllMissingHasNoTab() {
        deny = { s -> real.find(s)?.category == EmojiCategory.FLAGS }
        build()
        controller.openPanel()
        assertFalse(sections().any { it.title == "flags" })
    }

    @Test
    fun recentsComeFirstAndOnlyWhenThereAreSome() {
        controller.openPanel()
        assertFalse(sections().first().isRecents)
        controller.choose(sections().first { !it.isRecents }.items.first())
        controller.closeAll()
        controller.openPanel()
        val first = sections().first()
        assertTrue(first.isRecents)
        assertEquals("Recent", first.title)
        assertEquals(listOf("😀"), first.items.map { it.display })
    }

    @Test
    fun choosingInsertsAndRemembersTheEmoji() {
        controller.openPanel()
        val item = sections().flatMap { it.items }.first { it.display == "🍕" }
        controller.choose(item)
        assertEquals(listOf("🍕"), host.inserted)
        assertEquals(listOf("🍕"), store.recents())
    }

    @Test
    fun nothingIsRememberedWhereLearningIsNotAllowed() {
        host.remember = false
        controller.openPanel()
        controller.choose(sections().flatMap { it.items }.first { it.display == "🍕" })
        assertEquals(listOf("🍕"), host.inserted, "it is still inserted")
        assertEquals(emptyList(), store.recents())
        controller.chooseTone(sections().flatMap { it.items }.first { it.display == "👋" }, 2)
        assertEquals(-1, store.tone("👋"))
    }

    @Test
    fun nothingIsRememberedWhenThereIsNoField() {
        host.hasField = false
        controller.openPanel()
        controller.choose(sections().flatMap { it.items }.first { it.display == "🍕" })
        assertEquals(emptyList(), store.recents())
    }

    @Test
    fun aSkinToneIsInsertedRememberedAndShownNextTime() {
        controller.openPanel()
        val wave = sections().flatMap { it.items }.first { it.display == "👋" }
        controller.chooseTone(wave, 3)
        assertEquals(listOf("👋🏾"), host.inserted)
        assertEquals(3, store.tone("👋"))
        assertEquals(listOf("👋🏾"), store.recents())
        val again = sections().filter { !it.isRecents }.flatMap { it.items }.first { it.entry?.text == "👋" }
        assertEquals("👋🏾", again.display)
        assertEquals(3, again.tone)
    }

    @Test
    fun theNoToneChoiceForgetsTheTone() {
        controller.openPanel()
        val wave = sections().flatMap { it.items }.first { it.display == "👋" }
        controller.chooseTone(wave, 3)
        controller.chooseTone(wave, -1)
        assertEquals(-1, store.tone("👋"))
        assertEquals("👋", host.inserted.last())
    }

    @Test
    fun aToneTheFontCannotDrawFallsBackToThePlainEmoji() {
        deny = { it == "👋🏾" }
        build()
        controller.openPanel()
        val wave = sections().flatMap { it.items }.first { it.display == "👋" }
        controller.chooseTone(wave, 3)
        assertEquals("👋", host.inserted.single())
        assertEquals(-1, store.tone("👋"))
    }

    @Test
    fun aRecentCanBeRemoved() {
        store.addRecent("🍕")
        store.addRecent("😀")
        controller.openPanel()
        val recents = sections().first()
        controller.removeRecent(recents.items.first { it.display == "🍕" })
        assertEquals(listOf("😀"), store.recents())
        assertEquals(listOf("😀"), sections().first().items.map { it.display })
    }

    @Test
    fun aRecentThatIsNoLongerDrawableIsHidden() {
        store.addRecent("🍕")
        deny = { it == "🍕" }
        build()
        controller.openPanel()
        assertFalse(sections().first().isRecents)
    }

    @Test
    fun searchTypesDeletesAndFindsByName() {
        controller.openPanel()
        controller.openSearch()
        assertEquals(EmojiController.Mode.SEARCH, controller.mode)
        for (c in "pizz") controller.typeSearch(c.toString())
        assertEquals("pizz", controller.query)
        assertEquals("🍕", controller.searchState().results.first())
        assertEquals("pizza", controller.searchState().labels.first())
        controller.deleteSearch()
        assertEquals("piz", controller.query)
        controller.deleteSearchWord()
        assertEquals("", controller.query)
    }

    @Test
    fun koreanSearchComposesSyllablesWithItsNamesOnly() {
        host.layout = "ko_dubeolsik"
        // without the download: English names, and the keys are typed as they are (Kaon 0.1.37)
        controller.openPanel()
        controller.openSearch()
        for (c in "ㄱㅗㅇㅑㅇㅇㅣ") controller.typeSearch(c.toString())
        assertEquals("ㄱㅗㅇㅑㅇㅇㅣ", controller.query)
        controller.closeSearch()
        // with Korean's names (its emoji download): the keys compose as in the field, and backspace takes back one key
        packs = true
        build()
        controller.openPanel()
        controller.openSearch()
        for (c in "ㄱㅗㅇㅑㅇㅇㅣ") controller.typeSearch(c.toString())
        assertEquals("고양이", controller.query)
        assertContains(controller.searchState().results, "🐱")
        controller.deleteSearch()
        assertEquals("고양ㅇ", controller.query)
        controller.deleteSearch()
        assertEquals("고양", controller.query)
        controller.typeSearch(" ")
        assertEquals("고양 ", controller.query)
    }

    @Test
    fun anEmptyQueryShowsTheRecents() {
        store.addRecent("🍕")
        controller.openPanel()
        controller.openSearch()
        assertEquals(listOf("🍕"), controller.searchState().results)
    }

    @Test
    fun theQueryLengthIsCapped() {
        controller.openPanel()
        controller.openSearch()
        controller.typeSearch("a".repeat(EmojiController.MAX_QUERY))
        controller.typeSearch("b")
        assertEquals(EmojiController.MAX_QUERY, controller.query.length)
    }

    @Test
    fun searchResultsHideEmojiTheFontCannotDraw() {
        deny = { it == "🍕" }
        build()
        controller.openPanel()
        controller.openSearch()
        controller.typeSearch("pizza")
        assertFalse("🍕" in controller.searchState().results)
    }

    @Test
    fun aSearchResultIsInsertedAndRemembered() {
        controller.openPanel()
        controller.openSearch()
        controller.typeSearch("pizza")
        controller.chooseResult(0)
        assertEquals(listOf("🍕"), host.inserted)
        assertEquals(listOf("🍕"), store.recents())
    }

    @Test
    fun searchIsEnteredOnlyFromThePanelAndLeavesBackToIt() {
        controller.openSearch()
        assertEquals(EmojiController.Mode.CLOSED, controller.mode)
        controller.openPanel()
        controller.openSearch()
        controller.closeSearch()
        assertEquals(EmojiController.Mode.PANEL, controller.mode)
        controller.closeAll()
        assertEquals(EmojiController.Mode.CLOSED, controller.mode)
    }

    @Test
    fun aNewFieldClosesEverything() {
        controller.openPanel()
        controller.openSearch()
        controller.typeSearch("x")
        controller.reset()
        assertEquals(EmojiController.Mode.CLOSED, controller.mode)
        assertEquals("", controller.query)
    }

    @Test
    fun typingIntoTheSearchOutsideTheSearchDoesNothing() {
        controller.typeSearch("abc")
        assertEquals("", controller.query)
        controller.openPanel()
        controller.typeSearch("abc")
        assertEquals("", controller.query)
    }

    @Test
    fun theDataIsFreedOnReleaseAndReadAgainWhenNeeded() {
        controller.openPanel()
        assertNotNull(controller.data)
        controller.release()
        assertNull(controller.data)
        controller.openPanel()
        assertNotNull(controller.data)
    }

    // ---- suggestions ----

    private fun type(word: String, starts: Boolean = false) {
        for (i in 1..word.length) controller.onWordContext(word.substring(0, i), false, starts)
    }

    private fun suggestions() = controller.suggestions.map { it.display }

    private fun withSuggestions() {
        controller.suggestEnabled = true
    }

    @Test
    fun aWordThatNamesAnEmojiSuggestsIt() {
        withSuggestions()
        type("pizza") // the data loads on the first word; it is there for the later letters
        assertEquals(listOf("🍕"), suggestions())
    }

    @Test
    fun theFirstLettersWaitForTheDataAndThenTheSuggestionAppears() {
        val queued = ArrayList<Runnable>()
        val repo = EmojiRepository(EmojiTestSupport.DiskSource(), null, { queued += it }, { it.run() }, EmojiTestSupport.FakeProbe()) { Triple(34, "b", "f") }
        controller = EmojiController(repo, store, host)
        withSuggestions()
        type("pizza")
        assertEquals(emptyList(), suggestions(), "the data is still being read")
        assertEquals(1, queued.size, "one read, not one per letter")
        queued.forEach { it.run() }
        assertEquals(listOf("🍕"), suggestions(), "the word typed meanwhile is looked at once the data is there")
    }

    @Test
    fun nothingIsSuggestedWhileTheSettingIsOff() {
        type("pizza")
        assertEquals(emptyList(), suggestions())
        withSuggestions()
        controller.onWordContext("pizza", false, false)
        assertEquals(listOf("🍕"), suggestions())
        controller.suggestEnabled = false
        assertEquals(emptyList(), suggestions())
        assertEquals(emptyList(), host.shown.last())
    }

    @Test
    fun nothingIsSuggestedWhereNothingMayBeRemembered() {
        withSuggestions()
        host.remember = false
        type("pizza")
        assertEquals(emptyList(), suggestions())
    }

    @Test
    fun emojiTheFontCannotDrawAreNotSuggested() {
        deny = { it == "🍕" }
        build()
        withSuggestions()
        type("pizza")
        assertEquals(emptyList(), suggestions())
    }

    @Test
    fun ifOnlyOneOfTwoCanBeDrawnOnlyThatOneIsSuggested() {
        deny = { it == "❤️" }
        build()
        withSuggestions()
        type("love")
        assertEquals(listOf("😍"), suggestions())
    }

    @Test
    fun theRememberedSkinToneAppliesToSuggestedEmoji() {
        store.setTone("👋", 2)
        withSuggestions()
        type("hello")
        assertEquals("👋🏽", suggestions().first())
    }

    @Test
    fun aSkinToneTheFontCannotDrawFallsBackToThePlainSuggestion() {
        store.setTone("👋", 2)
        deny = { it == "👋🏽" }
        build()
        withSuggestions()
        type("hello")
        assertEquals("👋", suggestions().first())
    }

    @Test
    fun takingASuggestionInsertsItAfterTheWordAndCountsItInRecents() {
        withSuggestions()
        type("pizza")
        controller.chooseSuggestion(0)
        assertEquals(listOf("🍕"), host.suggested)
        assertEquals(emptyList(), host.inserted, "it goes in by the suggestion path, with the word's spacing")
        assertEquals(listOf("🍕"), store.recents())
        assertEquals(emptyList(), suggestions(), "what was suggested goes away")
        controller.openPanel()
        assertEquals(listOf("🍕"), sections().first().items.map { it.display })
    }

    @Test
    fun theSkinToneSuggestedIsWhatIsInserted() {
        store.setTone("👋", 4)
        withSuggestions()
        type("hello")
        controller.chooseSuggestion(0)
        assertEquals(listOf("👋🏿"), host.suggested)
        assertEquals(listOf("👋🏿"), store.recents())
    }

    @Test
    fun theSecondSuggestionCanBeTaken() {
        withSuggestions()
        type("love")
        assertEquals(listOf("❤️", "😍"), suggestions())
        controller.chooseSuggestion(1)
        assertEquals(listOf("😍"), host.suggested)
    }

    @Test
    fun noRecentIsAddedWhereLearningIsNotAllowed() {
        withSuggestions()
        type("pizza")
        host.remember = false
        controller.chooseSuggestion(0)
        assertEquals(emptyList(), store.recents())
    }

    @Test
    fun takingASuggestionWithoutAFieldChangesNothing() {
        withSuggestions()
        type("pizza")
        host.hasField = false
        controller.chooseSuggestion(0)
        assertEquals(emptyList(), store.recents())
        assertEquals(listOf("🍕"), suggestions())
    }

    @Test
    fun anIndexOutOfRangeIsIgnored() {
        withSuggestions()
        type("pizza")
        controller.chooseSuggestion(5)
        assertEquals(emptyList(), host.suggested)
    }

    @Test
    fun theSuggestionGoesWhenThePanelOpensAndCanComeBackWhenItCloses() {
        withSuggestions()
        type("pizza")
        controller.openPanel()
        assertEquals(emptyList(), suggestions())
        controller.onWordContext("pizza", false, false)
        assertEquals(emptyList(), suggestions(), "none while the panel is open")
        controller.closeAll()
        assertEquals(listOf("🍕"), suggestions())
    }

    @Test
    fun aNewFieldClearsTheSuggestionState() {
        withSuggestions()
        type("pizza")
        controller.reset()
        assertEquals(emptyList(), suggestions())
        type("pizza")
        assertEquals(listOf("🍕"), suggestions(), "the frequency rules start again in a new field")
    }

    @Test
    fun theSuggestionChangesAreReportedOnlyWhenTheyChange() {
        withSuggestions()
        type("pizza")
        val n = host.shown.size
        controller.onWordContext("pizza", false, false)
        controller.onWordContext("pizza", false, false)
        assertEquals(n, host.shown.size)
    }

    @Test
    fun aLanguageWithoutItsOwnWordsSuggestsNothing() {
        val repo = EmojiTestSupport.repository()
        val h = object : EmojiController.Host by host {
            override fun layoutId() = "de_qwertz"
        }
        controller = EmojiController(repo, store, h)
        withSuggestions()
        type("pizza")
        assertEquals(emptyList(), suggestions(), "English words are not suggested in a German field")
        // but the panel still works there, with English names
        controller.openPanel()
        assertTrue(sections().isNotEmpty())
    }

    @Test
    fun afterTheKeyboardLanguageChangesTheRightWordsAreUsed() {
        var layout = "de_qwertz"
        val h = object : EmojiController.Host by host {
            override fun layoutId() = layout
        }
        controller = EmojiController(EmojiTestSupport.repository(), store, h)
        withSuggestions()
        type("pizza")
        assertEquals(emptyList(), suggestions())
        layout = "en_qwerty"
        controller.release()
        controller.reset()
        withSuggestions()
        type("pizza")
        assertEquals(listOf("🍕"), suggestions())
    }

    @Test
    fun theHelperFindsEmojiInTheRealList() {
        assertTrue(position(real, "🍕") > 0)
    }

    @Test
    fun aPhraseUsesTheWordsBeforeAndTakingItForABeginningFinishesTheWord() {
        withSuggestions()
        controller.onWordContext("happy", true, true)
        for (i in 1..6) controller.onWordContext("birthd".substring(0, i), false, false, listOf("happy"))
        assertEquals("🎂", suggestions().firstOrNull())
        controller.chooseSuggestion(0)
        assertEquals(listOf("🎂"), host.suggested)
        assertEquals(listOf<String?>("birthday"), host.completions)
    }

    @Test
    fun fewerSuggestionsAreThoseOf016() {
        withSuggestions()
        controller.fewerSuggestions = true
        controller.onWordContext("hbd", false, true)
        assertEquals(emptyList(), suggestions(), "0.1.6 had no chat words")
        controller.fewerSuggestions = false
        assertEquals(listOf("🎂", "🎉"), suggestions(), "switched back, the word at the cursor is looked at again")
    }
}
