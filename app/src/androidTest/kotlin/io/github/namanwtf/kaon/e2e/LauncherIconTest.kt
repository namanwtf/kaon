package io.github.namanwtf.kaon.e2e

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The launcher icon as the phone draws it (tools/icon/make_icon.py writes its layers): an adaptive icon with the light key
 * on the dark disc, the K in dark ink on the key, and from Android 13 a one-colour layer for themed icons. The pictures go
 * to the screenshots folder, where the E2E workflow collects them.
 */
@RunWith(AndroidJUnit4::class)
class LauncherIconTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val size = 432 // 108 dp at 4 px a dp

    /** A point given in the mark's own units (0..100, see make_icon.py), in pixels of a [size] picture of the 108 dp icon. */
    private fun at(markX: Float, markY: Float) = Pair(((54 + (markX - 50) * 0.8f) * size / 108).toInt(), ((54 + (markY - 50) * 0.8f) * size / 108).toInt())

    private fun luma(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    private fun draw(icon: android.graphics.drawable.Drawable, background: Int? = null): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        background?.let { canvas.drawColor(it) }
        icon.setBounds(0, 0, size, size)
        icon.draw(canvas)
        return bitmap
    }

    @Test
    fun theLauncherIconIsTheKaonKeyOnItsDarkDisc() {
        val icon = context.packageManager.getApplicationIcon(context.packageName)
        assertTrue("the launcher icon is adaptive (was ${icon.javaClass.name})", icon is AdaptiveIconDrawable)
        icon as AdaptiveIconDrawable

        // the layers on their own, unmasked: the background is dark everywhere, the key's face light, the K dark on it
        val back = draw(icon.background)
        val front = draw(icon.foreground, background = Color.BLACK)
        val layers = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it)
            c.drawBitmap(back, 0f, 0f, null)
            icon.foreground.setBounds(0, 0, size, size)
            icon.foreground.draw(c)
        }
        for ((x, y) in listOf(Pair(4, 4), Pair(size - 5, size - 5), Pair(size / 2, size - 20))) {
            assertTrue("the background is dark at ($x, $y): #${Integer.toHexString(back.getPixel(x, y))}", luma(back.getPixel(x, y)) < 50)
        }
        val (fx, fy) = at(62f, 61f) // on the key's face, clear of the K
        assertTrue("the key's face is light: #${Integer.toHexString(layers.getPixel(fx, fy))}", luma(layers.getPixel(fx, fy)) > 200)
        val (kx, ky) = at(43.2f, 43f) // on the K's stem
        assertTrue("the K is dark ink on the key: #${Integer.toHexString(layers.getPixel(kx, ky))}", luma(layers.getPixel(kx, ky)) < 90)
        val (px, py) = at(74.87f, 31.21f) // the particle on the orbit
        assertTrue("the particle is bright: #${Integer.toHexString(layers.getPixel(px, py))}", luma(layers.getPixel(px, py)) > 220)

        val shots = Screenshots.Shots(90)
        shots.take("launcher-icon", draw(icon)) // masked by the phone's own icon shape
        shots.take("launcher-icon-layers", layers)
        front.recycle()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val mono = icon.monochrome
            assertNotNull("a one-colour layer for themed icons", mono)
            mono!!.mutate().setTint(Color.rgb(0xCF, 0xE8, 0xD2))
            mono.setTintMode(PorterDuff.Mode.SRC_IN)
            val themed = draw(mono, background = Color.rgb(0x3B, 0x4A, 0x3E))
            val (mx, my) = at(43.2f, 43f) // the K's stem, drawn in the theme's colour
            assertTrue("the themed icon draws the K: #${Integer.toHexString(themed.getPixel(mx, my))}", luma(themed.getPixel(mx, my)) > 150)
            val (cx, cy) = at(62f, 61f) // the key is an outline there: the theme's background shows through
            assertTrue("the themed key is an outline: #${Integer.toHexString(themed.getPixel(cx, cy))}", luma(themed.getPixel(cx, cy)) < 110)
            shots.take("launcher-icon-themed", themed)
        }
    }
}
