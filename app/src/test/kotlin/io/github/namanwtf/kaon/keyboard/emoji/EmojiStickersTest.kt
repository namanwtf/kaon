package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.emoji.EmojiController.StickerSend
import io.github.namanwtf.kaon.keyboard.stickers.Sticker
import io.github.namanwtf.kaon.keyboard.stickers.StickerCatalog
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The emoji panel's Stickers tab (docs/STICKERS.md): absent, and the panel exactly that of 0.1.37, without stickers, with the
 * setting off or in a password or incognito field; otherwise last, with the recent ones, the user's own and the pack's by
 * category; a sticker goes in only where the field takes it, and the search finds stickers by the emoji's words.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiStickersTest {
    private class Host : EmojiController.Host by EmojiControllerTest.FakeHost() {
        var allowed = true
        var result = StickerSend.SENT
        var remember = true
        val sent = ArrayList<String>()
        override fun mayRemember() = remember
        override fun stickersAllowed() = allowed
        override fun insertSticker(sticker: Sticker): StickerSend {
            if (result == StickerSend.SENT) sent += sticker.id
            return result
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = Host()
    private lateinit var controller: EmojiController
    private lateinit var stickerStore: EmojiStore

    private val dir = File("unused")
    private fun pack(vararg emoji: String) = emoji.mapIndexed { i, e -> Sticker("p/%04d.webp".format(i + 1), File(dir, "%04d.webp".format(i + 1)), e) }
    private val own = listOf(Sticker("o/0000000000002-0000.webp", File(dir, "b.webp"), null), Sticker("o/0000000000001-0000.webp", File(dir, "a.webp"), null))
    private val catalog = StickerCatalog(pack("😀", "😂", "🐶", "🍕"), own)

    @Before
    fun setUp() {
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        stickerStore = EmojiStore.stickers(context)
        controller = EmojiController(EmojiTestSupport.repository(), EmojiStore.from(context), host, stickerStore)
    }

    private fun titles() = controller.sections().map { it.title }

    @Test
    fun withoutStickersThePanelIsThatOf0137() {
        controller.openPanel()
        val before = controller.sections().map { Triple(it.key, it.title, it.items.map { i -> i.display }) }
        assertTrue(controller.sections().none { it.isSticker })
        // stickers on the phone, but not allowed here (the setting is off, or a password or incognito field): the same panel
        host.allowed = false
        controller.stickers = catalog
        assertEquals(before, controller.sections().map { Triple(it.key, it.title, it.items.map { i -> i.display }) })
        // allowed, but none on the phone: the same panel
        host.allowed = true
        controller.stickers = StickerCatalog.EMPTY
        assertEquals(before, controller.sections().map { Triple(it.key, it.title, it.items.map { i -> i.display }) })
        controller.kaomojiTab = true
        controller.invalidate()
        assertTrue(controller.sections().none { it.isSticker })
    }

    @Test
    fun theStickersTabIsLastWithTheUsersOwnThenThePackByCategory() {
        controller.openPanel()
        controller.stickers = catalog
        val sticker = controller.sections().filter { it.isSticker }
        assertEquals(controller.sections().takeLast(sticker.size), sticker)
        assertEquals(listOf("Your stickers", EmojiCategory.SMILEYS.id, EmojiCategory.ANIMALS.id, EmojiCategory.FOOD.id), sticker.map { it.title })
        assertEquals(listOf(own.map { it.id }, listOf("p/0001.webp", "p/0002.webp"), listOf("p/0003.webp"), listOf("p/0004.webp")), sticker.map { s -> s.items.map { it.sticker!!.id } })
        // one tab for them all, its picture the pack's first sticker; two columns a sticker, taller rows
        assertEquals(listOf(EmojiController.STICKER_TAB, "", "", ""), sticker.map { it.tab })
        assertTrue(sticker.all { it.tabSticker?.id == "p/0001.webp" && it.span == EmojiController.STICKER_SPAN && it.rowScale > 1f })
        // the setting goes off (or the field is a password one): the tab goes
        host.allowed = false
        assertTrue(controller.sections().none { it.isSticker })
    }

    @Test
    fun aStickerSentCountsInTheRecentStickers() {
        controller.openPanel()
        controller.stickers = catalog
        val dog = controller.sections().first { it.isSticker && it.title == EmojiCategory.ANIMALS.id }.items.first()
        controller.choose(dog)
        assertEquals(listOf("p/0003.webp"), host.sent)
        assertEquals(listOf("p/0003.webp"), stickerStore.recents())
        controller.invalidate()
        val recent = controller.sections().first { it.isSticker }
        assertEquals("Recent stickers", recent.title)
        assertTrue(recent.isRecents)
        assertEquals(listOf("p/0003.webp"), recent.items.map { it.sticker!!.id })
        // the recent emoji are not touched
        assertTrue(EmojiStore.from(context).recents().isEmpty())
        // removing it (a long press on a recent one)
        controller.removeRecent(recent.items[0])
        assertTrue(stickerStore.recents().isEmpty())
    }

    @Test
    fun nothingIsRememberedInAnIncognitoField() {
        host.remember = false
        controller.openPanel()
        controller.stickers = catalog
        controller.choose(controller.sections().first { it.isSticker }.items.first())
        assertEquals(1, host.sent.size)
        assertTrue(stickerStore.recents().isEmpty())
    }

    @Test
    fun whereTheFieldTakesNoPicturesThePanelSaysSoAndOffersToShare() {
        controller.openPanel()
        controller.stickers = catalog
        host.result = StickerSend.NOT_ACCEPTED
        val first = controller.sections().first { it.isSticker }.items.first()
        controller.choose(first)
        assertEquals(first.sticker, controller.unsent)
        assertTrue(stickerStore.recents().isEmpty())
        controller.clearNotice()
        assertNull(controller.unsent)
        host.result = StickerSend.FAILED
        controller.choose(first)
        assertTrue(controller.sendFailed)
        // an emoji tapped after it clears the message
        host.result = StickerSend.SENT
        controller.choose(controller.sections().first().items.first())
        assertTrue(!controller.sendFailed && controller.unsent == null)
    }

    @Test
    fun theStickerSearchFindsStickersByTheEmojisWords() {
        controller.openPanel()
        controller.stickers = catalog
        controller.openSearch(stickers = true)
        assertTrue(controller.stickerSearch)
        // nothing typed yet: the recent stickers and the user's own
        assertEquals(own.map { it.id }, controller.searchState().stickers!!.map { it.id })
        for (c in "pizza") controller.typeSearch(c.toString())
        val found = controller.searchState()
        assertEquals(listOf("p/0004.webp"), found.stickers!!.map { it.id })
        assertEquals("pizza", found.labels.first())
        controller.chooseResult(0)
        assertEquals(listOf("p/0004.webp"), host.sent)
        controller.closeSearch()
        // the emoji search is as before: no stickers in it
        controller.openSearch()
        for (c in "pizza") controller.typeSearch(c.toString())
        assertNull(controller.searchState().stickers)
        assertEquals("🍕", controller.searchState().results.first())
    }

    @Test
    fun withoutStickersTheSearchIsTheEmojiSearch() {
        controller.openPanel()
        controller.openSearch(stickers = true)
        assertTrue(!controller.stickerSearch)
        assertNull(controller.searchState().stickers)
    }

    @Test
    fun clearingTheRecentEmojiForgetsTheRecentStickersToo() {
        stickerStore.addRecent("p/0001.webp")
        EmojiStore.from(context).clear()
        assertTrue(EmojiStore.stickers(context).recents().isEmpty())
    }
}
