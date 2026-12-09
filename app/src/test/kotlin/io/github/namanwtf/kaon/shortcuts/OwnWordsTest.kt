package io.github.namanwtf.kaon.shortcuts

import io.github.namanwtf.kaon.shortcuts.OwnWords.Problem
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The value behind "Your words and shortcuts": what may be added, lookups, edits, merging an import, and the file format. */
class OwnWordsTest {
    private val omw = TextShortcut("omw", "On my way!")

    @Test
    fun aShortcutIsFoundInAnyCaseAndOnlyWhole() {
        val own = OwnWords.of(listOf(omw), emptyList())
        assertEquals(omw, own.shortcutFor("en", "omw"))
        assertEquals(omw, own.shortcutFor("en", "OMW"))
        assertEquals(omw, own.shortcutFor("de", "Omw"), "a shortcut for every language")
        assertNull(own.shortcutFor("en", "om"))
        assertNull(own.shortcutFor("en", "omwx"))
        assertNull(OwnWords.EMPTY.shortcutFor("en", "omw"))
    }

    @Test
    fun theTurkishCapitalDottedIMatchesItsSmallI() {
        val iyi = TextShortcut("İyi", "İyi akşamlar")
        val own = OwnWords.of(listOf(iyi), emptyList())
        for (typed in listOf("iyi", "İyi", "İYİ")) assertEquals(iyi, own.shortcutFor("tr", typed), typed)
        assertEquals(OwnWords.key("iyi"), OwnWords.key("İYİ"))
        assertEquals(Problem.DUPLICATE, own.checkShortcut(TextShortcut("iyi", "x")), "the same shortcut, written with a capital İ")
        // the dotless ı is another letter: "ıyı" is not "iyi"
        assertNull(own.shortcutFor("tr", "ıyı"))
        val kis = OwnWords.of(listOf(TextShortcut("kış", "winter")), emptyList())
        assertNull(kis.shortcutFor("tr", "kiş"))
        assertEquals("winter", kis.shortcutFor("tr", "KIŞ".lowercase(Locale.forLanguageTag("tr")))?.expansion)
    }

    @Test
    fun inTurkishAndAzerbaijaniTheCapitalIIsTheDotlessI() {
        val ilik = TextShortcut("ılık", "ılık su")
        val iyi = TextShortcut("iyi", "iyi akşamlar")
        val own = OwnWords.of(listOf(ilik, iyi), emptyList())
        for (l in listOf("tr", "az")) {
            assertEquals(ilik, own.shortcutFor(l, "Ilık"), "$l: Ilık is ılık with a capital")
            assertEquals(ilik, own.shortcutFor(l, "ILIK"), l)
            assertNull(own.shortcutFor(l, "IYI"), "$l: IYI is ıyı, not iyi")
            assertEquals(iyi, own.shortcutFor(l, "İYİ"), l)
            assertEquals("winter", OwnWords.of(listOf(TextShortcut("kış", "winter")), emptyList()).shortcutFor(l, "KIŞ")?.expansion, l)
        }
        // a Turkish shortcut is told apart by the Turkish rules
        val tr = OwnWords.of(listOf(TextShortcut("ılık", "x", "tr")), emptyList())
        assertEquals("x", tr.shortcutFor("tr", "Ilık")?.expansion)
        assertEquals(Problem.DUPLICATE, tr.checkShortcut(TextShortcut("Ilık", "y", "tr")), "the same Turkish shortcut, with a capital")
        assertNull(tr.checkShortcut(TextShortcut("Iyi", "y", "tr")), "Iyi is ıyı in Turkish, another word than ılık and than iyi")
        // other languages are unchanged: I is i
        for (l in listOf("en", "de", "hi-latn")) {
            assertEquals(iyi, own.shortcutFor(l, "IYI"), "$l: IYI is iyi")
            assertNull(own.shortcutFor(l, "Ilık"), "$l: Ilık is ilık, not ılık")
        }
    }

    @Test
    fun aShortcutForEveryLanguageWithACapitalIFiresAsEachKeyboardWritesIt() {
        // saved for every language as "IG" (on a Turkish keyboard that is shift and ı)
        val ig = TextShortcut("IG", "Instagram")
        val own = OwnWords.of(listOf(ig), emptyList())
        for (l in listOf("tr", "az")) {
            assertEquals(ig, own.shortcutFor(l, "IG"), "$l: typed as saved")
            assertEquals(ig, own.shortcutFor(l, "ıg"), "$l: its small letters")
            assertNull(own.shortcutFor(l, "ig"), "$l: ig is another word")
        }
        for (l in listOf("en", "de")) {
            assertEquals(ig, own.shortcutFor(l, "IG"), l)
            assertEquals(ig, own.shortcutFor(l, "ig"), l)
            assertNull(own.shortcutFor(l, "ıg"), l)
        }
        // one made for Turkish comes before the one for every language
        val tr = TextShortcut("ıg", "Turkish", "tr")
        val both = OwnWords.of(listOf(ig, tr), emptyList())
        assertEquals(tr, both.shortcutFor("tr", "IG"))
        assertEquals(ig, both.shortcutFor("en", "IG"))
    }

    @Test
    fun whatMayBeAddedAsAShortcut() {
        val e = OwnWords.EMPTY
        assertNull(e.checkShortcut(omw))
        assertNull(e.checkShortcut(TextShortcut("addr2", "12 Baker Street\nLondon")))
        assertNull(e.checkShortcut(TextShortcut("dont't", "do not")))
        assertEquals(Problem.NO_TRIGGER, e.checkShortcut(TextShortcut("  ", "x")))
        assertEquals(Problem.BAD_TRIGGER, e.checkShortcut(TextShortcut("o", "x")), "one letter is a word, not a shortcut")
        assertEquals(Problem.BAD_TRIGGER, e.checkShortcut(TextShortcut("on my", "x")))
        assertEquals(Problem.BAD_TRIGGER, e.checkShortcut(TextShortcut("2day", "today")), "starts with a letter")
        assertEquals(Problem.BAD_TRIGGER, e.checkShortcut(TextShortcut("@home", "x")))
        assertEquals(Problem.BAD_TRIGGER, e.checkShortcut(TextShortcut("a".repeat(25), "x")))
        assertEquals(Problem.NO_EXPANSION, e.checkShortcut(TextShortcut("omw", "  \n ")))
        assertEquals(Problem.BAD_EXPANSION, e.checkShortcut(TextShortcut("omw", "x".repeat(1001))))
        assertEquals(Problem.BAD_EXPANSION, e.checkShortcut(TextShortcut("omw", "a\u0000b")))
        assertEquals(Problem.BAD_LANGUAGE, e.checkShortcut(TextShortcut("omw", "x", language = "English!")))
    }

    @Test
    fun nothingSecretShapedIsKept() {
        val e = OwnWords.EMPTY
        assertEquals(Problem.SECRET, e.checkShortcut(TextShortcut("card", "4111 1111 1111 1111")))
        assertEquals(Problem.SECRET, e.checkShortcut(TextShortcut("key", "sk-9f8e7d6c5b4a39281706f5e4d3c2b1a0")))
        // and a file that has one anyway (written by hand, or an old import) drops it
        val parsed = OwnWords.parse("${OwnWords.HEADER}\nS\t\tcard\t4111 1111 1111 1111\nS\t\tomw\tOn my way!\n".toByteArray())
        assertEquals(listOf(omw), parsed.shortcuts)
    }

    @Test
    fun duplicatesAreRefusedPerLanguageAndAnEditMayKeepItsTrigger() {
        val own = OwnWords.of(listOf(omw), emptyList())
        assertEquals(Problem.DUPLICATE, own.checkShortcut(TextShortcut("OMW", "other")))
        assertNull(own.checkShortcut(TextShortcut("omw", "other", language = "de")), "another language is another shortcut")
        assertNull(own.checkShortcut(TextShortcut("omw", "On my way, 5 min"), replacing = omw), "an edit of the same one")
        val edited = own.withShortcut(TextShortcut(" omw ", " On my way, 5 min \r\n"), replacing = omw)
        assertEquals(listOf(TextShortcut("omw", "On my way, 5 min")), edited.shortcuts, "trimmed, and in place of the old one")
        assertEquals(OwnWords.EMPTY, edited.withoutShortcut(edited.shortcuts[0]))
    }

    @Test
    fun theListsHaveLimits() {
        val many = OwnWords.of(List(OwnWords.MAX_SHORTCUTS + 5) { TextShortcut("sc$it", "text $it") }, emptyList())
        assertEquals(OwnWords.MAX_SHORTCUTS, many.shortcuts.size)
        assertEquals(Problem.FULL, many.checkShortcut(TextShortcut("another", "x")))
        assertNull(many.checkShortcut(TextShortcut("sc1", "changed"), replacing = many.shortcuts[1]), "an edit is not one more")
        val words = OwnWords.of(emptyList(), List(OwnWords.MAX_WORDS + 3) { OwnWord("zz" + letters(it)) })
        assertEquals(OwnWords.MAX_WORDS, words.words.size)
        assertEquals(Problem.FULL, words.checkWord(OwnWord("another")))
    }

    /** [n] written in the letters a to z only (a word has no digits). */
    private fun letters(n: Int): String {
        var x = n
        val sb = StringBuilder()
        do {
            sb.append('a' + x % 26)
            x /= 26
        } while (x > 0)
        return sb.toString()
    }

    @Test
    fun whatMayBeAddedAsAWord() {
        val e = OwnWords.EMPTY
        assertNull(e.checkWord(OwnWord("Kaon")))
        assertNull(e.checkWord(OwnWord("zorblax", language = "en")))
        assertEquals(Problem.NO_WORD, e.checkWord(OwnWord(" ")))
        assertEquals(Problem.BAD_WORD, e.checkWord(OwnWord("two words")))
        assertEquals(Problem.BAD_WORD, e.checkWord(OwnWord("a@b.com")))
        val own = e.withWord(OwnWord(" Kaon "))
        assertEquals(listOf(OwnWord("Kaon")), own.words)
        assertEquals(Problem.DUPLICATE, own.checkWord(OwnWord("kaon")))
        assertEquals(listOf("Kaon"), own.wordsFor("en"))
        val more = own.withWord(OwnWord("Grüße", language = "de"))
        assertEquals(listOf("Kaon"), more.wordsFor("en"))
        assertEquals(listOf("Kaon", "Grüße"), more.wordsFor("de"))
        assertEquals(listOf(OwnWord("Grüße", "de")), more.withoutWord(OwnWord("Kaon")).words)
    }

    @Test
    fun theFileFormatKeepsEverythingAndSurvivesTabsAndLineBreaks() {
        val own = OwnWords.of(
            listOf(omw, TextShortcut("sig", "Best,\n\tAsha \\ team"), TextShortcut("mfg", "Mit freundlichen Grüßen", "de"), TextShortcut("kya", "kya haal hai", "hi-latn")),
            listOf(OwnWord("Kaon"), OwnWord("Grüße", "de")),
        )
        val bytes = own.serialize()
        assertTrue(String(bytes, Charsets.UTF_8).startsWith(OwnWords.HEADER + "\n"))
        assertEquals(own, OwnWords.parse(bytes))
    }

    @Test
    fun aDamagedLineTakesNoOtherWithIt() {
        val text = "${OwnWords.HEADER}\nS\t\tomw\tOn my way!\ngarbage\nS\t\tx\nW\t\tKaon\nW\tEN!\tbad\n"
        val own = OwnWords.parse(text.toByteArray())
        assertEquals(listOf(omw), own.shortcuts)
        assertEquals(listOf(OwnWord("Kaon")), own.words)
        assertFailsWith<IllegalArgumentException> { OwnWords.parse("KAON-USERDICT 1\n".toByteArray()) }
    }

    @Test
    fun anImportAddsOnlyWhatIsNewAndKeepsTheUsersOwnVersion() {
        val have = OwnWords.of(listOf(omw), listOf(OwnWord("Kaon")))
        val backup = OwnWords.of(
            listOf(TextShortcut("OMW", "from the backup"), TextShortcut("brb", "be right back")),
            listOf(OwnWord("kaon"), OwnWord("Zorblax")),
        )
        val (merged, shortcuts, words) = have.merge(backup)
        assertEquals(1, shortcuts)
        assertEquals(1, words)
        assertEquals(listOf(omw, TextShortcut("brb", "be right back")), merged.shortcuts)
        assertEquals(listOf(OwnWord("Kaon"), OwnWord("Zorblax")), merged.words)
        assertEquals(have, have.merge(have).first)
    }
}
