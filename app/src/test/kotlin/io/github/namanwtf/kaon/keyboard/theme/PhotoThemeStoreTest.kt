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

    @Test
    fun thePictureDrawnIsDimmedAndBlurredAsAskedAndMadeOnce() {
        import(png(1600, 900))
        val light = PhotoThemeStore.backdrop(context, 20, PhotoBlur.LIGHT)!!
        val pic = PhotoThemeStore.picture(light)!!
        assertEquals(1080, pic.width)
        assertTrue(PhotoThemeStore.picture(light) === pic, "cached for the next view")
        val brightest = (0 until pic.width step 7).maxOf { x -> Color.red(pic.getPixel(x, pic.height / 2)) }
        assertTrue(brightest <= 255 * 80 / 100, "dimmed by 20 %: $brightest")
        val strong = PhotoThemeStore.picture(light.copy(blur = PhotoBlur.STRONG))!!
        assertTrue(strong.width <= 1080 / 8 + 1, "a strong blur is drawn from a small picture: ${strong.width}")
    }
}
