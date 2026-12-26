package io.github.namanwtf.kaon.keyboard.stickers

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sticker catalog, its index, the pins, the pack's unpacking, the user's own stickers and the MIME check (docs/STICKERS.md). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StickersTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val webp = byteArrayOf(0x52, 0x49, 0x46, 0x46) // "RIFF": enough for files that are only listed and served

    private fun zip(vararg entries: Pair<String, ByteArray>): File {
        val f = tmp.newFile("pack-${System.nanoTime()}.zip")
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return f
    }

    private fun index(vararg lines: String) = (listOf(StickerFiles.HEADER, "# a comment") + lines).joinToString("\n").toByteArray()

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    // ---- the index ----

    @Test
    fun theIndexTakesPlainNamesEachFileAndEmojiOnce() {
        val text = listOf(
            StickerFiles.HEADER, "# Fluent Emoji", "0001.webp\t😀", "0002.webp\t😃", "0002.webp\t😄", "0003.webp\t😀",
            "../x.webp\t🙂", "a/b.webp\t🙂", "0004.png\t🙂", "0005.WEBP\t🙂", "notab", "0006.webp\t", "", "0007.webp\t❤️\r",
        ).joinToString("\n")
        assertEquals(listOf("0001.webp" to "😀", "0002.webp" to "😃", "0007.webp" to "❤️"), StickerCatalog.parseIndex(text))
    }

    @Test
    fun anIndexWithAnotherHeaderIsNone() {
        assertEquals(emptyList(), StickerCatalog.parseIndex("kaon-stickers 2\n0001.webp\t😀"))
        assertEquals(emptyList(), StickerCatalog.parseIndex(""))
    }

    // ---- the catalog and its search ----

    @Test
    fun theCatalogIsEmptyWithNothingOnThePhone() {
        val c = StickerCatalog.read(tmp.root)
        assertTrue(c.isEmpty)
        assertFalse(StickerFiles.any(tmp.root))
    }

    @Test
    fun theCatalogReadsAWholePackAndTheUsersStickersNewestFirst() {
        val z = zip(StickerFiles.INDEX to index("0001.webp\t😀", "0002.webp\t🐶"), "0001.webp" to webp, "0002.webp" to webp, StickerPack.NOTICE to "MIT".toByteArray())
        assertTrue(StickerPack.install(z, tmp.root, sha(z)))
        val own = StickerFiles.own(tmp.root).apply { mkdirs() }
        File(own, "0000000000001-0000.webp").writeBytes(webp)
        File(own, "0000000000002-0000.webp").writeBytes(webp)
        File(own, "junk.txt").writeText("not a sticker")
        val c = StickerCatalog.read(tmp.root)
        assertEquals(listOf("p/0001.webp", "p/0002.webp"), c.pack.map { it.id })
        assertEquals(listOf("o/0000000000002-0000.webp", "o/0000000000001-0000.webp"), c.own.map { it.id })
        assertEquals("😀", c.byId("p/0001.webp")?.emoji)
        assertTrue(c.byId("o/0000000000001-0000.webp")!!.own)
        assertTrue(c.hasEmoji("🐶"))
        assertFalse(c.hasEmoji("🐱"))
        // the search ranks emoji (by their names and keywords); the stickers follow that order, those without a sticker skipped
        assertEquals(listOf("p/0002.webp", "p/0001.webp"), c.search(listOf("🐶", "🐱", "😀")).map { it.id })
        assertTrue(c.sameAs(StickerCatalog.read(tmp.root)))
        assertFalse(c.sameAs(StickerCatalog.EMPTY))
        assertEquals("MIT", StickerPack.notice(tmp.root))
    }

    @Test
    fun aPackWithoutItsPinNoteIsNotShown() {
        val z = zip(StickerFiles.INDEX to index("0001.webp\t😀"), "0001.webp" to webp)
        assertTrue(StickerPack.install(z, tmp.root, sha(z)))
        File(StickerFiles.pack(tmp.root), StickerFiles.PIN).delete()
        assertTrue(StickerCatalog.read(tmp.root).isEmpty)
        assertNull(StickerPack.notice(tmp.root))
    }

    // ---- unpacking the download ----

    @Test
    fun aGoodArchiveIsUnpackedAndThenDeleted() {
        val z = zip(StickerFiles.INDEX to index("0001.webp\t😀"), "0001.webp" to webp)
        val pin = sha(z)
        assertTrue(StickerPack.install(z, tmp.root, pin))
        assertFalse(z.exists())
        assertTrue(StickerFiles.packInstalled(tmp.root))
        assertEquals(pin, File(StickerFiles.pack(tmp.root), StickerFiles.PIN).readText())
        assertFalse(File(StickerFiles.root(tmp.root), "pack.tmp").exists())
        assertTrue(StickerPack.bytes(tmp.root) > 0)
        StickerPack.remove(tmp.root)
        assertFalse(StickerFiles.pack(tmp.root).exists())
    }

    @Test
    fun anArchiveWithAPathOrAMissingPictureChangesNothing() {
        val good = zip(StickerFiles.INDEX to index("0001.webp\t😀"), "0001.webp" to webp)
        assertTrue(StickerPack.install(good, tmp.root, sha(good)))
        val before = StickerCatalog.read(tmp.root).pack.map { it.id }
        val bad = listOf(
            zip(StickerFiles.INDEX to index("0001.webp\t😀"), "../0001.webp" to webp),
            zip(StickerFiles.INDEX to index("0001.webp\t😀"), "sub/0001.webp" to webp),
            zip(StickerFiles.INDEX to index("0001.webp\t😀", "0002.webp\t😃"), "0001.webp" to webp),
            zip("0001.webp" to webp),
            zip(StickerFiles.INDEX to index("0001.webp\t😀"), "0001.webp" to webp, "evil.so" to webp),
            zip(StickerFiles.INDEX to index("0001.webp\t😀"), "0001.webp" to ByteArray((StickerPack.MAX_FILE + 1).toInt())),
        )
        for (z in bad) assertFalse(StickerPack.install(z, tmp.root, sha(z)), z.name)
        assertEquals(before, StickerCatalog.read(tmp.root).pack.map { it.id })
        assertFalse(File(tmp.root, "0001.webp").exists())
        assertFalse(File(StickerFiles.root(tmp.root), "0001.webp").exists())
    }

    // ---- the pins compiled into the app ----

    @Test
    fun theBuiltInPinsNameOneArchiveOfAStickersRelease() {
        val f = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "app/src/main/assets/stickers.tsv") }.first { it.isFile }
        val p = f.inputStream().use { StickerPins.parse(it) }!!
        assertTrue(Regex("stickers-[1-9][0-9]*").matches(p.release), p.release)
        assertTrue(p.name.endsWith(".zip"))
        // a few hundred stickers, under 10 MB: the pack is an optional download, never in the APK
        assertTrue(p.count in 200..2000, "${p.count} stickers")
        assertTrue(p.bytes in 1..(10L shl 20), "${p.bytes} bytes")
    }

    @Test
    fun malformedPinsAreNone() {
        fun parse(s: String) = StickerPins.parse(s.byteInputStream())
        val sha = "a".repeat(64)
        assertTrue(parse("release\tstickers-1\npack\tx\tp.zip\t$sha\t10\t2") != null)
        assertNull(parse("release\tstickers-0\npack\tx\tp.zip\t$sha\t10\t2"))
        assertNull(parse("release\twriting-help-1\npack\tx\tp.zip\t$sha\t10\t2"))
        assertNull(parse("release\tstickers-1\npack\tx\t../p.zip\t$sha\t10\t2"))
        assertNull(parse("release\tstickers-1\npack\tx\tp.zip\tABC\t10\t2"))
        assertNull(parse("release\tstickers-1\npack\tx\tp.zip\t$sha\t-1\t2"))
        assertNull(parse("release\tstickers-1"))
        assertNull(parse("release\tstickers-1\nsomething\telse"))
    }

    // ---- the user's own stickers ----

    @Test
    fun aPictureBecomesASmallWebpStickerAndCanBeRemoved() {
        val bmp = Bitmap.createBitmap(1200, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        assertEquals(StickerImport.Result.ADDED, StickerImport.add({ png.inputStream() }, tmp.root))
        val files = StickerFiles.ownFiles(tmp.root)
        assertEquals(1, files.size)
        assertTrue(StickerFiles.NAME.matches(files[0].name), files[0].name)
        assertTrue(files[0].length() > 0)
        assertEquals(emptyList(), StickerFiles.own(tmp.root).listFiles()!!.filter { it.name.endsWith(".tmp") })
        // only a file of the user's folder is removed
        val other = tmp.newFile("0001.webp")
        assertFalse(StickerImport.remove(other, tmp.root))
        assertTrue(other.exists())
        assertTrue(StickerImport.remove(files[0], tmp.root))
        assertTrue(StickerFiles.ownFiles(tmp.root).isEmpty())
    }

    @Test
    fun somethingThatIsNotAPictureIsRefused() {
        assertEquals(StickerImport.Result.UNREADABLE, StickerImport.add({ "not a picture".byteInputStream() }, tmp.root))
        assertEquals(StickerImport.Result.UNREADABLE, StickerImport.add({ throw java.io.IOException("gone") }, tmp.root))
        assertTrue(StickerFiles.ownFiles(tmp.root).isEmpty())
    }

    @Test
    fun theUsersStickersStopAtTheMost() {
        val own = StickerFiles.own(tmp.root).apply { mkdirs() }
        repeat(StickerImport.MAX_OWN) { File(own, "%013x-0000.webp".format(it)).writeBytes(webp) }
        assertEquals(StickerImport.Result.FULL, StickerImport.add({ error("not read when full") }, tmp.root))
    }

    // ---- what a field accepts ----

    @Test
    fun aStickerGoesOnlyWhereTheFieldTakesWebp() {
        assertTrue(StickerMime.accepts(arrayOf("image/webp")))
        assertTrue(StickerMime.accepts(arrayOf("image/png", "IMAGE/WEBP")))
        assertTrue(StickerMime.accepts(arrayOf("image/*")))
        assertTrue(StickerMime.accepts(arrayOf("*/*")))
        assertFalse(StickerMime.accepts(null))
        assertFalse(StickerMime.accepts(emptyArray()))
        assertFalse(StickerMime.accepts(arrayOf("image/png", "image/gif")))
        assertFalse(StickerMime.accepts(arrayOf("video/*", "text/plain")))
        assertFalse(StickerMime.accepts(arrayOf("image/webpx")))
    }

    // ---- the texts ----

    /** The lines of both string arrays, in both editions, are as many as StickerText names, each with the arguments it is given. */
    @Test
    fun theStickerTextsHaveALineForEveryName() {
        val res = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val texts = res.getStringArray(io.github.namanwtf.kaon.R.array.sticker_texts)
        assertEquals(StickerText.COUNT, texts.size)
        assertEquals("Sticker: grinning face", StickerText.get(res, StickerText.DESCRIPTION, "grinning face"))
        assertEquals("Your sticker 2 of 3", StickerText.get(res, StickerText.OWN_ITEM, 2, 3))
        assertEquals("Recent stickers", texts[StickerText.RECENT])
        assertEquals("Sticker pack licence", texts[StickerText.NOTICE_TITLE])
        assertEquals(StickerText.Pack.COUNT, res.getStringArray(io.github.namanwtf.kaon.R.array.sticker_pack_texts).size)
        // the offline edition's own lines (app/src/offline), in the same order: as many, with the same arguments
        val item = Regex("<item>(.*?)</item>")
        fun lines(path: String) = Regex("<string-array name=\"sticker_pack_texts\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL)
            .find(io.github.namanwtf.kaon.ui.repoFile(path).readText())!!.groupValues[1].let { b -> item.findAll(b).map { it.groupValues[1] }.toList() }
        val standard = lines("app/src/main/res/values/strings_stickers.xml")
        val offline = lines("app/src/offline/res/values/strings_offline_edition.xml")
        assertEquals(StickerText.Pack.COUNT, offline.size)
        val args = Regex("%[0-9]\\$[sd]")
        for (i in standard.indices) assertEquals(args.findAll(standard[i]).map { it.value }.toList(), args.findAll(offline[i]).map { it.value }.toList(), "line $i")
    }
}
