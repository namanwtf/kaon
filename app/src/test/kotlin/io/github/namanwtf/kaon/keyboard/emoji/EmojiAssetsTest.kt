package io.github.namanwtf.kaon.keyboard.emoji

import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport.position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The emoji files that ship in the app: they must parse, line up, and keep sequences whole. */
class EmojiAssetsTest {
    private val list = EmojiTestSupport.realList()

    @Test
    fun theListHasAllNineCategoriesAndThousandsOfEmoji() {
        assertEquals(1923, list.entries.size)
        for (c in EmojiCategory.entries) assertTrue(list.inCategory(c).isNotEmpty(), "category ${c.id} is empty")
        assertEquals(EmojiCategory.SMILEYS, list.entries.first().category)
        assertEquals(EmojiCategory.FLAGS, list.entries.last().category)
    }

    @Test
    fun theNumberSignKeycapIsNotTakenForAComment() {
        // its line starts with a bare #
        assertNotNull(list.find("#️⃣"))
        assertEquals("keycap: #", list.find("#️⃣")!!.name)
    }

    @Test
    fun sequencesAreKeptWholeSurrogatesJoinersAndSelectors() {
        val family = list.find("👨‍👩‍👧‍👦")
        assertNotNull(family)
        assertEquals("family: man, woman, girl, boy", family.name)
        assertNotNull(list.find("❤️")) // heart with its variation selector
        assertNotNull(list.find("🏴󠁧󠁢󠁥󠁮󠁧󠁿")) // a flag made of tag characters
        assertNotNull(list.find("🇮🇳"))
    }

    @Test
    fun emojiWithSkinTonesHaveExactlyFiveUniformVariants() {
        val wave = list.find("👋")!!
        assertEquals(5, wave.tones!!.size)
        assertEquals("👋🏻", wave.tones!![0])
        assertEquals("👋🏿", wave.tones!![4])
        assertEquals(wave, list.find("👋🏽"), "a variant finds its base")
        for (e in list.entries) e.tones?.let { assertEquals(5, it.size); assertTrue(it.all(String::isNotEmpty)) }
        assertNull(list.find("😀")!!.tones)
    }

    @Test
    fun everyEmojiHasAName() {
        for (e in list.entries) assertTrue(e.name.isNotEmpty(), "no name for ${e.text}")
        assertEquals("red heart", list.find("❤️")!!.name)
        assertTrue("love" in list.find("❤️")!!.keywords)
    }

    @Test
    fun theSuggestionWordsFitTheList() {
        val index = EmojiTestSupport.realIndex(list)
        assertTrue(index.size in 300..1500, "words: ${index.size}")
    }

    @Test
    fun aWordFileForAnotherListIsRefused() {
        val text = EmojiTestSupport.file("suggest_en.txt").readText()
        assertNull(EmojiWordIndex.parse(text.reader(), "000000000000", list.entries.size))
        assertNull(EmojiWordIndex.parse(text.reader(), list.setHash, list.entries.size - 1))
    }

    @Test
    fun theCuratedWordsPointAtTheEmojiTheyName() {
        val index = EmojiTestSupport.realIndex(list)
        fun first(word: String): String {
            val buf = word.toCharArray()
            val p = index.find(buf, buf.size)
            assertTrue(p >= 0, "$word is not in the index")
            return list.entries[index.firstEmoji(p)].text
        }
        assertEquals("❤️", first("love"))
        assertEquals("😊", first("happy"))
        assertEquals("🍕", first("pizza"))
        assertEquals("🎂", first("birthday"))
        assertEquals("🎉", list.entries[run { val b = "birthday".toCharArray(); index.secondEmoji(index.find(b, b.size)) }].text)
        assertEquals("👍", first("ok"), "the OK hand is not used: it is rude in some places")
    }

    @Test
    fun positionHelperFindsAnEmoji() {
        assertTrue(position(list, "😀") == 0)
    }
}
