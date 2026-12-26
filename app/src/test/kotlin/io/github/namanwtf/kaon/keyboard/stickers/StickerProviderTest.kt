package io.github.namanwtf.kaon.keyboard.stickers

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.StickerSender
import io.github.namanwtf.kaon.keyboard.emoji.EmojiController.StickerSend
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The stickers' provider serves the sticker folders only, read-only, to no app unless granted; and a sticker is sent with
 * Android's rich content only into a field that says it takes WebP pictures (docs/STICKERS.md).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StickerProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val authority = context.packageName + StickerProvider.SUFFIX

    /** FileProvider keeps each authority's folders for the process; every test has its own files folder, so it forgets them. */
    @org.junit.Before
    fun forgetTheFoldersOfTheLastTest() {
        val cache = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (cache.get(null) as MutableMap<String, Any>).clear()
    }

    private fun sticker(dir: File, name: String, id: String): Sticker {
        dir.mkdirs()
        val f = File(dir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        return Sticker(id, f, "😀")
    }

    @Test
    fun theProviderIsPrivateAndGrantsOnlyWhatItIsAskedFor() {
        val info = context.packageManager.getProviderInfo(ComponentName(context, StickerProvider::class.java), PackageManager.GET_META_DATA)
        assertEquals(authority, info.authority)
        assertFalse(info.exported)
        assertTrue(info.grantUriPermissions)
        assertNull(info.readPermission)
        assertNull(info.writePermission)
    }

    @Test
    fun theLinksAreThoseOfTheStickerFoldersOnly() {
        val pack = sticker(StickerFiles.pack(context.filesDir), "0001.webp", "p/0001.webp")
        val own = sticker(StickerFiles.own(context.filesDir), "0000000000001-0000.webp", "o/0000000000001-0000.webp")
        assertEquals(Uri.parse("content://$authority/pack/0001.webp"), StickerSender.uri(context, pack))
        assertEquals(Uri.parse("content://$authority/own/0000000000001-0000.webp"), StickerSender.uri(context, own))
        // anything else of the app's storage has no link: the learned words, the settings, the download folder
        for (dir in listOf(File(context.filesDir, "learned"), StickerFiles.download(context.filesDir), StickerFiles.root(context.filesDir), context.cacheDir)) {
            assertNull(StickerSender.uri(context, sticker(dir, "0001.webp", "p/x")), dir.path)
        }
    }

    @Test
    fun theProviderServesASticker() {
        val pack = sticker(StickerFiles.pack(context.filesDir), "0002.webp", "p/0002.webp")
        val uri = StickerSender.uri(context, pack)!!
        val provider = org.robolectric.Robolectric.buildContentProvider(StickerProvider::class.java)
            .create(context.packageManager.getProviderInfo(ComponentName(context, StickerProvider::class.java), PackageManager.GET_META_DATA)).get()
        assertEquals("image/webp", provider.getType(uri))
        provider.openFile(uri, "r")!!.use { fd ->
            assertEquals(3L, fd.statSize)
        }
    }

    /** A field: what it accepts, and what it was given. */
    private class Field(accepts: Array<String>?, private val takes: Boolean = true) {
        val info = EditorInfo().apply {
            packageName = "com.example.chat"
            if (accepts != null) EditorInfoCompat.setContentMimeTypes(this, accepts)
        }
        val committed = ArrayList<Pair<Uri, Int>>()
        val ic: InputConnection = object : InputConnectionWrapper(null, false) {
            override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                if (!takes) return false
                committed += inputContentInfo.contentUri to flags
                return true
            }
        }
    }

    @Test
    fun aStickerGoesIntoAFieldThatTakesWebpWithAReadGrant() {
        val s = sticker(StickerFiles.pack(context.filesDir), "0003.webp", "p/0003.webp")
        for (types in listOf(arrayOf("image/webp"), arrayOf("image/png", "image/*"), arrayOf("*/*"))) {
            val field = Field(types)
            var finished = 0
            assertEquals(StickerSend.SENT, StickerSender.send(context, field.ic, field.info, s) { finished++ })
            assertEquals(1, finished, "the word being typed is finished first")
            assertEquals(listOf(StickerSender.uri(context, s)!!), field.committed.map { it.first })
            assertTrue(field.committed[0].second and androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0)
        }
    }

    @Test
    fun nothingIsInsertedWhereTheFieldTakesNoWebp() {
        val s = sticker(StickerFiles.pack(context.filesDir), "0004.webp", "p/0004.webp")
        for (types in listOf(null, arrayOf("image/png", "image/gif"), arrayOf("video/mp4"))) {
            val field = Field(types)
            var finished = 0
            assertEquals(StickerSend.NOT_ACCEPTED, StickerSender.send(context, field.ic, field.info, s) { finished++ })
            assertEquals(0, finished, "the field is left as it is")
            assertTrue(field.committed.isEmpty())
        }
        // no field at all, or an app that refuses it: failed, said so
        assertEquals(StickerSend.FAILED, StickerSender.send(context, null, null, s))
        val refusing = Field(arrayOf("image/webp"), takes = false)
        assertEquals(StickerSend.FAILED, StickerSender.send(context, refusing.ic, refusing.info, s))
    }
}
