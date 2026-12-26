package io.github.namanwtf.kaon.e2e

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.stickers.StickerFiles
import io.github.namanwtf.kaon.testing.EditorTestActivity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Stickers on a real keyboard window (docs/STICKERS.md): with a small pack on the phone, the emoji panel has a Stickers tab; a
 * sticker tapped in a field that takes WebP pictures reaches it through Android's rich content as a content:// link of Kaon's
 * sticker provider, with a read grant, and reads back as the very picture; in a plain field nothing is inserted and the panel
 * says so.
 */
@RunWith(AndroidJUnit4::class)
class StickerInsertTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule()

    private val device get() = UiDevice.getInstance(instrumentation)
    private val files: File get() = context.filesDir
    private lateinit var picture: ByteArray

    private fun find(description: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(By.desc(description)), timeoutMs) ?: throw AssertionError("no '$description' on screen after $timeoutMs ms")

    @Before
    fun installATinyPack() {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        @Suppress("DEPRECATION")
        picture = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.WEBP, 80, it) }.toByteArray()
        val pack = StickerFiles.pack(files)
        pack.deleteRecursively()
        pack.mkdirs()
        File(pack, "0001.webp").writeBytes(picture)
        File(pack, "0002.webp").writeBytes(picture)
        File(pack, StickerFiles.INDEX).writeText("${StickerFiles.HEADER}\n0001.webp\t😀\n0002.webp\t🐶\n")
        File(pack, StickerFiles.PIN).writeText("test")
        EditorTestActivity.received.clear()
    }

    @After
    fun removeIt() {
        StickerFiles.root(files).deleteRecursively()
        EditorTestActivity.received.clear()
    }

    private fun openStickers() {
        find(context.getString(R.string.toolbar_emoji)).click()
        find(context.getString(R.string.stickers), Waits.SLOW_TIMEOUT_MS).click()
    }

    @Test
    fun aStickerReachesAFieldThatTakesWebpAsAReadableLink() {
        val robot = openEditor(contentTypes = arrayOf("image/webp"))
        openStickers()
        find(io.github.namanwtf.kaon.keyboard.stickers.StickerText.get(context.resources, io.github.namanwtf.kaon.keyboard.stickers.StickerText.DESCRIPTION, "grinning face"), Waits.SLOW_TIMEOUT_MS).click()
        Waits.untilEquals("pictures the field was given", 1) { EditorTestActivity.received.size }
        val got = EditorTestActivity.received[0]
        assertEquals("content", got.uri.scheme)
        assertEquals(context.packageName + ".stickers", got.uri.authority)
        assertEquals("/pack/0001.webp", got.uri.path)
        assertEquals("image/webp", got.mime)
        assertTrue("a read grant comes with it", got.granted)
        assertArrayEquals("the field reads the very picture", picture, got.bytes)
        // no text went in with it
        assertEquals("", robot.text())
    }

    @Test
    fun inAFieldThatTakesNoPicturesNothingIsInsertedAndThePanelSaysSo() {
        val robot = openEditor()
        robot.type("hi")
        Waits.untilEquals("the field", "hi") { robot.text() }
        openStickers()
        find(io.github.namanwtf.kaon.keyboard.stickers.StickerText.get(context.resources, io.github.namanwtf.kaon.keyboard.stickers.StickerText.DESCRIPTION, "grinning face"), Waits.SLOW_TIMEOUT_MS).click()
        find(io.github.namanwtf.kaon.keyboard.stickers.StickerText.get(context.resources, io.github.namanwtf.kaon.keyboard.stickers.StickerText.NOT_ACCEPTED))
        assertNotNullShare()
        assertEquals("nothing is inserted", "hi", robot.text())
        assertTrue(EditorTestActivity.received.isEmpty())
    }

    private fun assertNotNullShare() {
        find(context.getString(R.string.ui_cl_share))
    }
}
