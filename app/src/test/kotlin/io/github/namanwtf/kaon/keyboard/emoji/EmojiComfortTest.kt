package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Emoji names in the keyboard's language (CLDR annotations) and the kaomoji tab. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiComfortTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun data(layout: String, local: Boolean = true): EmojiData {
        val repo = EmojiTestSupport.repository()
        repo.localNames = local
        repo.ensureLoaded(layout)
        return repo.data!!
    }

    private fun first(d: EmojiData, query: String) = d.search.search(query).firstOrNull()?.text

    // ---- names in the layout's language ----

    @Test fun everyLanguageLayoutHasItsNames() {
        val layouts = File("src/main/assets/layouts").list()!!.map { it.substringBefore('.') }
            .filter { it !in setOf("numeric", "phone", "symbols1", "symbols2") }
        assertTrue(layouts.size >= 30)
        for (id in layouts) {
            val lang = EmojiRepository.namesLanguageOf(id)
            assertTrue(EmojiTestSupport.file("names_$lang.txt").isFile, "$id: names_$lang.txt")
        }
        // and every names file fits the emoji list (a file for another list would be ignored)
        val list = EmojiTestSupport.realList()
        for (f in File("src/main/assets/emoji").listFiles()!!.filter { it.name.startsWith("names_") }) {
            val names = f.bufferedReader().use { EmojiParser.parseNames(it) }
            val copy = EmojiTestSupport.realList()
            assertTrue(copy.applyNames(EmojiTestSupport.file("names_en.txt").bufferedReader().use { EmojiParser.parseNames(it) }))
            assertTrue(copy.applyLocalNames(names), "${f.name} does not fit emoji.txt")
            assertEquals(list.entries.size, copy.entries.size)
        }
    }

    @Test fun hindiNamesAndHindiSearch() {
        val d = data("hi_inscript")
        assertEquals("hi", d.nameLanguage)
        assertEquals("पिज़्ज़ा स्लाइस", d.list.find("🍕")!!.name)
        assertContains(d.search.search("पिज़्ज़ा").take(3).map { it.text }, "🍕")
        assertEquals("🐶", first(d, "कुत्ते"))
        // English still finds it
        assertEquals("🍕", first(d, "pizza"))
        assertContains(d.search.search("dog").map { it.text }, "🐶")
    }

    @Test fun hinglishNamesWithEnglishWhereItHasNone() {
        val d = data("hi_latn_qwerty")
        assertEquals("hi_latn", d.nameLanguage)
        assertContains(d.search.search("khushi").map { it.text }, "😂")
        assertContains(d.search.search("aansoo").map { it.text }, "😂")
        // an emoji without a Hinglish name keeps its English one
        assertEquals("pizza", d.list.find("🍕")!!.name)
        assertEquals("🍕", first(d, "pizza"))
    }

    @Test fun germanNamesAndTheEnglishSetting() {
        val d = data("de_qwertz")
        assertEquals("de", d.nameLanguage)
        assertEquals("Gesicht mit Freudentränen", d.list.find("😂")!!.name)
        assertEquals("😂", first(d, "freudentränen"))
        assertContains(d.search.search("joy").map { it.text }, "😂")
        // off: English only, the names of 0.1.13
        val en = data("de_qwertz", local = false)
        assertEquals("en", en.nameLanguage)
        assertEquals("face with tears of joy", en.list.find("😂")!!.name)
        assertTrue(en.search.search("freudentränen").isEmpty())
        // and an English layout is exactly as before
        assertEquals("en", data("en_qwerty").nameLanguage)
    }

    @Test fun ownWordsComeBeforeEnglishOnes() {
        // "Hund" is German for dog: the German name wins over an English word that merely starts the same
        val d = data("de_qwertz")
        assertEquals("🐶", first(d, "hundegesicht"))
    }

    @Test fun switchingTheSettingReadsTheNamesAgain() {
        val repo = EmojiTestSupport.repository()
        repo.ensureLoaded("de_qwertz")
        val german = repo.data!!
        assertTrue(repo.isFor(german, "de_qwertz"))
        repo.localNames = false
        assertFalse(repo.isFor(german, "de_qwertz"), "the German data is not used for English names")
        repo.ensureLoaded("de_qwertz")
        assertNotEquals(german, repo.data)
        assertEquals("en", repo.data!!.nameLanguage)
    }

    // ---- kaomoji ----

    private fun kaomojiFile() = EmojiTestSupport.file(Kaomoji.FILE)

    @Test fun theKaomojiFileIsSmallGroupedAndFree() {
        val text = kaomojiFile().readText()
        assertTrue("CC0" in text, "the licence is in the file")
        val groups = Kaomoji.parse(text.reader())
        assertEquals(Kaomoji.GROUPS, groups.map { it.id }, "every group, in order")
        val all = groups.flatMap { it.items }
        assertTrue(all.size in 100..200, "${all.size} kaomoji")
        assertEquals(all.size, all.toSet().size, "no kaomoji twice")
        for (k in all) assertTrue(k.length in 2..24 && k.trim() == k && '\t' !in k, "'$k'")
    }

    @Test fun aBrokenKaomojiFileIsRefused() {
        assertFailsWith<IOException> { Kaomoji.parse("hello\n=joy\n(^‿^)".reader()) }
        assertFailsWith<IOException> { Kaomoji.parse("kaon-kaomoji 1\n(^‿^)".reader()) }
        assertEquals(emptyList(), Kaomoji.parse("kaon-kaomoji 1\n=joy\n".reader()))
    }

    @Test fun kaomojiTheFontsCannotDrawAreLeftOut() {
        val groups = listOf(KaomojiGroup("joy", listOf("(^‿^)", "(ʘ‿ʘ)", "ʘ‿ʘ")), KaomojiGroup("sad", listOf("ʘ_ʘ")))
        var asked = 0
        val left = Kaomoji.drawable(groups, object : GlyphProbe { override fun canDraw(text: String): Boolean { asked++; return text != "ʘ" } })
        assertEquals(listOf("joy"), left.map { it.id }, "an empty group goes too")
        assertEquals(listOf("(^‿^)"), left.single().items)
        assertTrue(asked <= 6, "each character is asked about once: $asked")
        // a combining accent is a character too: a font without it would draw a box or a loose accent
        val accents = listOf(KaomojiGroup("cheer", listOf("(•̀ᴗ•́)و", "(•ᴗ•)و")))
        assertEquals(listOf("(•ᴗ•)و"), Kaomoji.drawable(accents) { it != "\u0300" }.single().items)
        assertEquals(accents.single().items, Kaomoji.drawable(accents) { true }.single().items)
    }

    @Test fun theKaomojiTabLabelIsOneTheFontsCanDraw() {
        assertEquals(Kaomoji.TAB, Kaomoji.tabLabel { true })
        assertEquals(Kaomoji.TAB_PLAIN, Kaomoji.tabLabel { it != "‿" })
        for (c in Kaomoji.TAB_PLAIN) assertTrue(c.code < 128, "the plain label is ASCII")
    }

    class Host : EmojiController.Host {
        val inserted = ArrayList<String>()
        override fun insertEmoji(text: String): Boolean = true.also { inserted += text }
        override fun insertSuggestedEmoji(text: String): Boolean = true
        override fun insertSuggestedEmoji(text: String, completeTo: String?): Boolean = true
        override fun mayRemember() = true
        override fun layoutId() = "en_qwerty"
        override fun categoryTitle(category: EmojiCategory) = category.id
        override fun kaomojiTitle(id: String) = "title:$id"
        override val kaomojiTabTitle = "Kaomoji"
        override val recentsTitle = "Recent"
        override val searchHint = "Search"
        override val searchEmpty = "Nothing"
        override fun changed() {}
        override fun suggestionsChanged(items: List<EmojiItem>) {}
    }

    private lateinit var store: EmojiStore

    @Before fun clean() {
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        store = EmojiStore.from(context)
    }

    @Test fun theKaomojiTabEndsThePanelAndIsOffAsIn0113() {
        val host = Host()
        val controller = EmojiController(EmojiTestSupport.repository(), store, host)
        controller.openPanel()
        val plain = controller.sections()
        assertTrue(plain.none { it.isText }, "off: the panel of 0.1.13")
        controller.kaomojiTab = true
        val sections = controller.sections()
        assertEquals(plain.map { it.key }, sections.filter { !it.isText }.map { it.key }, "the emoji are as they were")
        val kaomoji = sections.filter { it.isText }
        assertEquals(Kaomoji.GROUPS.map { "title:$it" }, kaomoji.map { it.title })
        assertEquals(EmojiController.KAOMOJI_TAB, kaomoji.first().tab, "one tab for all of them")
        assertTrue(kaomoji.drop(1).all { it.tab.isEmpty() })
        assertTrue(kaomoji.all { it.span == EmojiController.KAOMOJI_SPAN && it.tabTitle == "Kaomoji" })
        assertEquals(sections.size - kaomoji.size, sections.indexOf(kaomoji.first()), "after every emoji")
    }

    @Test fun aChosenKaomojiIsTypedButNotRemembered() {
        val host = Host()
        val controller = EmojiController(EmojiTestSupport.repository(), store, host)
        controller.kaomojiTab = true
        controller.openPanel()
        val face = controller.sections().first { it.isText }.items.first()
        controller.choose(face)
        assertEquals(listOf(face.display), host.inserted)
        assertTrue(store.recents().isEmpty(), "the recents are for emoji")
    }

    @Test fun theGridGivesAKaomojiThreeColumns() {
        val emoji = EmojiSection(0, "Smileys", "😀", List(16) { EmojiItem("😀", null) })
        val text = EmojiSection(EmojiSection.KAOMOJI_KEY, "Happy", EmojiController.KAOMOJI_TAB, List(7) { EmojiItem("(^‿^)", null) }, span = 3, isText = true)
        val model = EmojiGridModel().apply { layout(listOf(emoji, text), columns = 8, cellHeight = 50f, headerHeight = 30f) }
        assertEquals(8, model.perRow(0))
        assertEquals(2, model.perRow(1), "8 columns hold two kaomoji")
        // a title and two rows of emoji, a title and four rows of kaomoji
        assertEquals(1 + 2 + 1 + 4, model.rows)
    }
}
