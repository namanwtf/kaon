package io.github.namanwtf.kaon.keyboard.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The user's photo: read, checked, processed, stored privately, drawn and removed (real image codecs, no phone). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoThemeStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() = PhotoThemeStore.remove(context)

    private fun png(w: Int, h: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(40, 120, 200))
        c.drawCircle(w / 2f, h / 2f, minOf(w, h) / 3f, Paint().apply { color = Color.WHITE })
        val out = ByteArrayOutputStream()
        bmp.compress(format, 90, out)
        return out.toByteArray()
    }

    private fun import(bytes: ByteArray): PhotoThemeStore.Result =
        PhotoThemeStore.import({ ByteArrayInputStream(bytes) as InputStream }, PhotoThemeStore.file(context))

    @Test
    fun aPhotoIsCroppedScaledAndStoredInTheNoBackupFiles() {
        val result = import(png(3000, 1500, Bitmap.CompressFormat.JPEG))
        val saved = result as PhotoThemeStore.Result.Saved
        assertEquals(1080, saved.width)
        assertEquals(540, saved.height)
        val f = PhotoThemeStore.file(context)
        assertTrue(f.isFile)
        assertTrue(f.absolutePath.startsWith(context.noBackupFilesDir.absolutePath), "kept out of every backup: $f")
        assertTrue(f.length() < 400_000, "small: ${f.length()} bytes")
        val back = BitmapFactory.decodeFile(f.absolutePath)
        assertEquals(1080, back.width)
        assertNotNull(PhotoThemeStore.backdrop(context, 40, PhotoBlur.LIGHT))
    }

    @Test
    fun aPortraitPhotoBecomesASquare() {
        val saved = import(png(600, 1200)) as PhotoThemeStore.Result.Saved
        assertEquals(600, saved.width)
        assertEquals(600, saved.height)
    }

    @Test
    fun aCorruptFileIsRefusedAndNothingIsStored() {
        val junk = ByteArray(5000) { (it * 31).toByte() }
        assertEquals(PhotoThemeStore.Result.Unreadable, import(junk))
        assertFalse(PhotoThemeStore.exists(context))
        // a real picture cut off half way: whatever the decoder makes of it, nothing broken is kept
        val cut = png(800, 600, Bitmap.CompressFormat.JPEG).let { it.copyOf(it.size / 8) }
        val r = import(cut)
        if (r !is PhotoThemeStore.Result.Saved) assertFalse(PhotoThemeStore.exists(context))
        assertEquals(PhotoThemeStore.Result.Unreadable, PhotoThemeStore.import(context, Uri.fromFile(File(context.cacheDir, "missing.jpg"))))
    }

    @Test
    fun aTinyPictureIsRefused() {
        assertEquals(PhotoThemeStore.Result.TooSmall, import(png(40, 40)))
        assertFalse(PhotoThemeStore.exists(context))
    }

    @Test
    fun aFailedImportKeepsThePhotoThatWasThere() {
        import(png(800, 600))
        val before = PhotoThemeStore.file(context).readBytes()
        assertEquals(PhotoThemeStore.Result.Unreadable, import(ByteArray(10)))
        assertTrue(PhotoThemeStore.file(context).readBytes().contentEquals(before))
    }

    @Test
    fun removeDeletesThePhotoAndItsBackdropGoes() {
        import(png(800, 600))
        assertTrue(PhotoThemeStore.exists(context))
        PhotoThemeStore.remove(context)
        assertFalse(PhotoThemeStore.exists(context))
        assertNull(PhotoThemeStore.backdrop(context, 40, PhotoBlur.LIGHT))
    }

    /** Runs the store's background jobs only when the test says so, and delivers at once (as the main thread would). */
    private val jobs = ArrayList<Runnable>()

    @Before
    fun manualThreads() {
        PhotoThemeStore.executor = java.util.concurrent.Executor { jobs += it }
        PhotoThemeStore.deliver = { it.run() }
    }

    @org.junit.After
    fun realThreads() {
        PhotoThemeStore.executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        PhotoThemeStore.deliver = { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }
        PhotoThemeStore.drop()
    }

    private fun runJobs(): Int {
        var n = 0
        while (jobs.isNotEmpty()) { jobs.removeAt(0).run(); n++ }
        return n
    }

    private fun drawn(d: BackdropDrawable, w: Int = 400, h: Int = 200): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        return bmp
    }

    @Test
    fun thePhotoIsDecodedOffTheMainThreadAndThePlainColourShowsUntilThen() {
        import(png(1600, 900))
        val photo = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!
        val d = BackdropDrawable()
        var invalidated = 0
        // a drawable holds its callback weakly (as a view would be held): keep it here for the whole test
        val callback = object : android.graphics.drawable.Drawable.Callback {
            override fun invalidateDrawable(who: android.graphics.drawable.Drawable) { invalidated++ }
            override fun scheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable, `when`: Long) = Unit
            override fun unscheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable) = Unit
        }
        d.callback = callback
        d.setBounds(0, 0, 400, 200)
        d.set(photo, 0xFF102030.toInt())
        assertTrue(d.waiting, "asked for, not decoded here")
        assertEquals(0xFF102030.toInt(), drawn(d).getPixel(5, 5), "the plain colour while the photo is decoded")
        val before = invalidated
        assertEquals(1, runJobs(), "one decode")
        assertFalse(d.waiting)
        assertTrue(invalidated > before, "redrawn once the photo is ready")
        // the photo's blue, dimmed by the least dim there is (JPEG and the light blur move it a little)
        val px = drawn(d).getPixel(5, 5)
        val expected = 200 * photo.keep
        assertTrue(kotlin.math.abs(Color.blue(px) - expected) < 12, "the photo is drawn: ${Integer.toHexString(px)}")
        assertTrue(d.callback === callback)
    }

    @Test
    fun theDimIsAppliedAsItIsDrawnSoANewDimDecodesNothing() {
        import(png(1600, 900))
        val bright = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!
        val d = BackdropDrawable()
        d.setBounds(0, 0, 400, 200)
        d.set(bright, Color.BLACK)
        runJobs()
        val full = Color.blue(drawn(d).getPixel(5, 5)) / bright.keep
        val prepared = d.prepared
        val mid = bright.copy(dimPercent = 50)
        d.set(mid, Color.BLACK)
        assertEquals(0, jobs.size, "no decode for a new dim")
        assertEquals(prepared, d.prepared, "nothing prepared again")
        val half = Color.blue(drawn(d).getPixel(5, 5))
        assertTrue(mid.keep < bright.keep)
        assertTrue(kotlin.math.abs(half - full * mid.keep) <= 3, "dimmed at draw: $full -> $half (keeps ${mid.keep})")
        val most = bright.copy(dimPercent = 80)
        d.set(most, Color.BLACK)
        val darkest = Color.blue(drawn(d).getPixel(5, 5))
        assertTrue(kotlin.math.abs(darkest - full * most.keep) <= 3, "dimmed most at draw: $full -> $darkest (keeps ${most.keep})")
        assertTrue(darkest < half)
    }

    @Test
    fun oneDecodedPictureIsKeptPerBlurAndDroppedWhenMemoryIsShort() {
        import(png(1600, 900))
        val light = PhotoThemeStore.backdrop(context, 20, PhotoBlur.LIGHT)!!
        assertNull(PhotoThemeStore.cached(light))
        var got: Bitmap? = null
        PhotoThemeStore.load(light) { got = it }
        PhotoThemeStore.load(light) { }
        assertEquals(1, runJobs(), "two views asking at once share one decode")
        val pic = assertNotNull(got)
        assertEquals(1080, pic.width)
        assertTrue(PhotoThemeStore.cached(light.copy(dimPercent = 60)) === pic, "the same picture for any dim")
        val brightest = (0 until pic.width step 7).maxOf { x -> Color.red(pic.getPixel(x, pic.height / 2)) }
        assertTrue(brightest > 230, "the stored picture is not dimmed: $brightest")
        var strong: Bitmap? = null
        PhotoThemeStore.load(light.copy(blur = PhotoBlur.STRONG)) { strong = it }
        runJobs()
        assertTrue(assertNotNull(strong).width <= 1080 / 8 + 1, "a strong blur is drawn from a small picture: ${strong!!.width}")
        assertNull(PhotoThemeStore.cached(light), "only one decoded picture is kept")
        assertFalse(PhotoThemeStore.shouldDrop(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(PhotoThemeStore.shouldDrop(android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        @Suppress("DEPRECATION")
        assertTrue(PhotoThemeStore.shouldDrop(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        (context.applicationContext as android.app.Application).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        assertNull(PhotoThemeStore.cached(light.copy(blur = PhotoBlur.STRONG)), "dropped when the system asks for memory")
    }

    @Test
    fun aDecodeUnderWayWhenThePictureIsDroppedIsNotKept() {
        import(png(1600, 900))
        val light = PhotoThemeStore.backdrop(context, 20, PhotoBlur.LIGHT)!!
        var got: Bitmap? = null
        var dropped = 0
        PhotoThemeStore.load(light, dropped = { dropped++ }) { got = it }
        // dropped (or the photo removed) while the decode runs: the late result must not come back as the cached picture
        PhotoThemeStore.drop()
        assertEquals(1, runJobs())
        // deliberately changed in 0.1.9: the view that asked is told it was dropped, and gets no picture to hold while hidden
        assertNull(got, "the view that asked gets nothing to hold")
        assertEquals(1, dropped, "it is told, so it asks again when next drawn")
        assertNull(PhotoThemeStore.cached(light), "and it is not kept after the drop")
        // asked again: decoded again and kept
        PhotoThemeStore.load(light) { }
        assertEquals(1, runJobs())
        assertNotNull(PhotoThemeStore.cached(light))
    }

    @Test
    fun aHiddenKeyboardHoldsNoPictureAndDecodesItAgainWhenShown() {
        import(png(1600, 900))
        val photo = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!
        val d = BackdropDrawable()
        d.setBounds(0, 0, 400, 200)
        d.set(photo, 0xFF102030.toInt())
        runJobs()
        val photoPixel = drawn(d).getPixel(5, 5)
        assertTrue(Color.blue(photoPixel) > Color.red(photoPixel) + 30, "the photo is drawn: ${Integer.toHexString(photoPixel)}")
        // the keyboard goes away: the process's UI is hidden
        (context.applicationContext as android.app.Application).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertNull(PhotoThemeStore.cached(photo), "the store let go of it")
        assertEquals(0, jobs.size, "nothing is decoded while hidden")
        // shown again: drawn plain for a moment, decoded once, then the photo
        assertEquals(0xFF102030.toInt(), drawn(d).getPixel(5, 5), "the drawable let go of it too")
        assertEquals(1, runJobs(), "decoded again when shown")
        assertEquals(photoPixel, drawn(d).getPixel(5, 5), "and drawn as before")
    }

    /** The keyboard is hidden while the photo is decoded: the late picture is not held while hidden, and is asked for again. */
    @Test
    fun aKeyboardHiddenWhileThePhotoIsDecodedHoldsNothingAndAsksAgainWhenShown() {
        import(png(1600, 900))
        val photo = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!
        val d = BackdropDrawable()
        d.setBounds(0, 0, 400, 200)
        d.set(photo, 0xFF102030.toInt()) // shown: the decode is asked for
        (context.applicationContext as android.app.Application).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(1, runJobs(), "the decode finishes after the hide")
        assertFalse(d.waiting)
        assertFalse(d.holdsPicture, "the drawable holds no picture while hidden")
        assertNull(PhotoThemeStore.cached(photo))
        // shown again: the plain colour for a moment, one decode, then the photo
        assertEquals(0xFF102030.toInt(), drawn(d).getPixel(5, 5))
        assertEquals(1, runJobs(), "asked for again when drawn")
        val px = drawn(d).getPixel(5, 5)
        assertTrue(Color.blue(px) > Color.red(px) + 30, "the photo is drawn: ${Integer.toHexString(px)}")
    }

    /** The textures (Dunes, Starlight, Tide, Linen) are painted bitmaps: let go of when the keyboard is hidden, painted when shown. */
    @Test
    fun aHiddenKeyboardHoldsNoTextureAndPaintsItAgainWhenShown() {
        val view = android.view.View(context)
        val dunes = ThemeResolver.resolve(ThemeInputs("dunes", ThemeMode.LIGHT, systemDark = false, dynamicPref = false, amoled = false, palette = null))
        assertTrue(dunes.backdrop is Backdrop.Pattern, "a texture theme")
        BackdropDrawable.applyTo(view, dunes)
        val d = view.background as BackdropDrawable
        val before = drawn(d).getPixel(200, 150)
        assertTrue(d.holdsPicture)
        val prepared = d.prepared
        (context.applicationContext as android.app.Application).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertFalse(d.holdsPicture, "let go of while hidden")
        assertEquals(before, drawn(d).getPixel(200, 150), "painted again, the same, when shown")
        assertEquals(prepared + 1, d.prepared)
        assertTrue(d.holdsPicture)
    }

    /** `photo.txt` is missing: the theme is resolved on the main thread, so the photo is not decoded there for its average. */
    @Test
    fun theAverageIsNeverWorkedOutOnTheCallingThread() {
        import(png(1600, 900))
        val known = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!.average
        File(PhotoThemeStore.file(context).parentFile, "photo.txt").delete()
        // a new stamp, as after a restart that read nothing yet
        PhotoThemeStore.file(context).setLastModified(PhotoThemeStore.file(context).lastModified() - 2_000)
        jobs.clear()
        val first = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!
        assertEquals(PhotoThemeStore.UNKNOWN_AVERAGE, first.average, "the unknown average for now")
        assertEquals(1, jobs.size, "worked out in the background")
        PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)
        assertEquals(1, jobs.size, "asked for once")
        runJobs()
        assertTrue(File(PhotoThemeStore.file(context).parentFile, "photo.txt").isFile, "written again")
        val again = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!.average
        // the photo's own average, read from the stored copy (JPEG): within a few steps of the one worked out at the import
        for (ch in listOf(Color::red, Color::green, Color::blue)) {
            assertTrue(kotlin.math.abs(ch(known) - ch(again)) <= 4, "then the photo's own average: ${Integer.toHexString(known)} ${Integer.toHexString(again)}")
        }
        assertTrue(again != PhotoThemeStore.UNKNOWN_AVERAGE)
    }

    @Test
    fun theAverageColourIsStoredWithThePhotoAndGoesWithIt() {
        import(png(1600, 900))
        val avg = PhotoThemeStore.backdrop(context, 0, PhotoBlur.LIGHT)!!.average
        assertTrue(Color.blue(avg) > Color.red(avg), "a blue photo averages blue: ${Integer.toHexString(avg)}")
        val meta = File(PhotoThemeStore.file(context).parentFile, "photo.txt")
        assertTrue(meta.isFile)
        PhotoThemeStore.remove(context)
        assertFalse(meta.exists(), "nothing about the photo is left")
    }

    @Test
    fun aPanoramaTooThinToCropIsRefusedNotStoredAsASliver() {
        assertEquals(PhotoThemeStore.Result.TooSmall, import(png(20000, 64)))
        assertFalse(PhotoThemeStore.exists(context))
    }

    @Test
    fun aHalfWrittenCopyIsNeverLeftBehind() {
        val tmp = File(PhotoThemeStore.file(context).parentFile, "photo.jpg.tmp")
        tmp.parentFile!!.mkdirs()
        tmp.writeText("left by a crash")
        assertEquals(PhotoThemeStore.Result.Unreadable, import(ByteArray(10)))
        assertFalse(tmp.exists())
        tmp.writeText("left by a crash")
        import(png(800, 600))
        assertFalse(tmp.exists())
    }

    @Test
    fun aPhotoTakenSidewaysIsTurnedUprightFromItsExif() {
        val f = File(context.cacheDir, "sideways.jpg")
        f.writeBytes(png(1600, 800, Bitmap.CompressFormat.JPEG))
        android.media.ExifInterface(f.absolutePath).apply {
            setAttribute(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val saved = import(f.readBytes()) as PhotoThemeStore.Result.Saved
        assertEquals(saved.width, saved.height, "upright it is a portrait, so a square crop: $saved")
        f.delete()
        val flat = import(png(1600, 800, Bitmap.CompressFormat.JPEG)) as PhotoThemeStore.Result.Saved
        assertEquals(2 * flat.height, flat.width)
    }

    /** A PNG that says it is [w] x [h]: only its header, which is all the size check reads. */
    private fun header(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val data = java.nio.ByteBuffer.allocate(17).put("IHDR".toByteArray()).putInt(w).putInt(h).put(8).put(6).put(0).put(0).put(0).array()
        val crc = java.util.zip.CRC32().apply { update(data) }.value.toInt()
        out.write(java.nio.ByteBuffer.allocate(4).putInt(13).array())
        out.write(data)
        out.write(java.nio.ByteBuffer.allocate(4).putInt(crc).array())
        // a small IDAT and the end, so a decoder reads the header as that of a whole picture
        chunk(out, "IDAT", java.io.ByteArrayOutputStream().also { b -> java.util.zip.DeflaterOutputStream(b).use { it.write(ByteArray(64)) } }.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(java.nio.ByteBuffer.allocate(4).putInt(data.size).array())
        val body = type.toByteArray() + data
        out.write(body)
        out.write(java.nio.ByteBuffer.allocate(4).putInt(java.util.zip.CRC32().apply { update(body) }.value.toInt()).array())
    }

    @Test
    fun aPictureOfMoreThanAHundredMegapixelsIsRefusedFromItsHeader() {
        assertEquals(PhotoThemeStore.Result.TooLarge, import(header(12_000, 9_000)))
        assertEquals(PhotoThemeStore.Result.TooLarge, import(header(30_000, 1_000)))
        assertFalse(PhotoThemeStore.exists(context))
    }

    @Test
    fun aFileOfMoreThanItsMegabytesIsRefusedWithoutReadingItAll() {
        // a real picture whose first chunk claims to be bigger than the limit: the decoder skips through it, the count stops it
        val head = header(800, 600)
        val chunk = java.nio.ByteBuffer.allocate(8).putInt(Int.MAX_VALUE).put("tEXt".toByteArray()).array()
        var read = 0L
        val stream = object : InputStream() {
            private var at = 0L
            override fun read(): Int {
                val i = at++
                read = at
                return when {
                    i < head.size -> head[i.toInt()].toInt() and 0xFF
                    i < head.size + chunk.size -> chunk[(i - head.size).toInt()].toInt() and 0xFF
                    else -> 'k'.code
                }
            }
        }
        val r = PhotoThemeStore.import({ stream }, PhotoThemeStore.file(context))
        assertTrue(r == PhotoThemeStore.Result.TooLarge || r == PhotoThemeStore.Result.Unreadable, "refused: $r")
        assertTrue(read <= PhotoProcessing.MAX_BYTES + 64 * 1024, "never read past the limit: $read")
        assertFalse(PhotoThemeStore.exists(context))
    }

    @Test
    fun thePhotoStaysOutOfBackupAndDeviceTransfer() {
        val info = context.applicationInfo
        assertEquals(0, info.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP, "allowBackup is false")
        import(png(800, 600))
        val dir = PhotoThemeStore.file(context).parentFile!!
        assertTrue(dir.canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath), "under noBackupFilesDir: $dir")
        // and nothing about it anywhere else the app keeps files
        val elsewhere = listOf(context.filesDir, context.cacheDir).flatMap { it.walkTopDown().toList() }
            .filter { it.name.startsWith("photo") }
        assertTrue(elsewhere.isEmpty(), "only the no-backup copy: $elsewhere")
    }
}
