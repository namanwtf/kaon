package io.github.namanwtf.kaon.keyboard.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws a theme's [Backdrop] behind the whole keyboard area. Everything is prepared when the backdrop or the size changes:
 * a gradient becomes one shader, a pattern is painted once into a half-size bitmap, the photo is the processed picture of
 * [PhotoThemeStore]. [draw] only blits that: no allocation, no work per frame, nothing animated.
 */
class BackdropDrawable(private val photos: (Backdrop.Photo) -> Bitmap? = PhotoThemeStore::picture) : Drawable() {
    var backdrop: Backdrop? = null
        private set
    private var fallback = 0xFF000000.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val fallbackPaint = Paint()
    private val matrix = Matrix()
    private var picture: Bitmap? = null
    private var ownsPicture = false
    private var preparedFor: Rect? = null

    /** How many times the picture was prepared (tests check that drawing does not prepare it again). */
    internal var prepared = 0
        private set

    /** Shows [b] (or the plain [color] while it has nothing to show, for example while a photo is missing). */
    fun set(b: Backdrop?, color: Int) {
        if (b == backdrop && color == fallback) return
        val same = b == backdrop
        backdrop = b
        fallback = color
        if (!same) {
            release()
            prepare()
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        prepare()
    }

    private fun release() {
        if (ownsPicture) picture?.recycle()
        picture = null
        ownsPicture = false
        paint.shader = null
        preparedFor = null
    }

    private fun prepare() {
        val b = backdrop ?: return
        val r = bounds
        if (r.width() <= 0 || r.height() <= 0) return
        if (preparedFor == r) return
        prepared++
        when (b) {
            is Backdrop.Gradient -> {
                val rad = b.angleDegrees * PI / 180.0
                val cx = r.exactCenterX()
                val cy = r.exactCenterY()
                val half = (kotlin.math.abs(r.width() * cos(rad)) + kotlin.math.abs(r.height() * sin(rad))).toFloat() / 2f
                val dx = (cos(rad) * half).toFloat()
                val dy = (sin(rad) * half).toFloat()
                paint.shader = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, b.colors.toIntArray(), null, Shader.TileMode.CLAMP)
            }
            is Backdrop.Pattern -> {
                if (ownsPicture) picture?.recycle()
                // half the size: the motifs are soft, and a quarter of the memory
                val w = maxOf(1, r.width() / 2)
                val h = maxOf(1, r.height() / 2)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                PatternPainter.paint(Canvas(bmp), b, w, h)
                picture = bmp
                ownsPicture = true
                cover(bmp)
            }
            is Backdrop.Photo -> {
                val bmp = photos(b)
                picture = bmp
                ownsPicture = false // shared with the store's cache
                if (bmp != null) cover(bmp)
            }
        }
        preparedFor = Rect(r)
    }

    /** Scales [bmp] to cover the bounds, centred (the edges that do not fit are cut). */
    private fun cover(bmp: Bitmap) {
        val r = bounds
        val s = maxOf(r.width().toFloat() / bmp.width, r.height().toFloat() / bmp.height)
        matrix.reset()
        matrix.setScale(s, s)
        matrix.postTranslate(r.left + (r.width() - bmp.width * s) / 2f, r.top + (r.height() - bmp.height * s) / 2f)
    }

    override fun draw(canvas: Canvas) {
        val b = backdrop
        val pic = picture
        when {
            b is Backdrop.Gradient && paint.shader != null -> canvas.drawRect(bounds, paint)
            pic != null && !pic.isRecycled -> {
                // the photo is cropped, not stretched: cover any rounding at the edges with the colour first
                if (b is Backdrop.Photo) fill(canvas)
                canvas.drawBitmap(pic, matrix, paint)
            }
            else -> fill(canvas)
        }
    }

    /** The plain colour over the bounds only (never drawColor: the keyboard's column does not clip its children). */
    private fun fill(canvas: Canvas) {
        fallbackPaint.color = fallback
        canvas.drawRect(bounds, fallbackPaint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        /**
         * Puts [t]'s background on [view] (the keyboard's whole column). A plain theme gets the plain colour, as in 0.1.8; a
         * theme with a backdrop gets this drawable, kept across colour steps of a fade so nothing is prepared twice.
         */
        fun applyTo(view: View, t: KeyboardTheme) {
            val b = t.backdrop
            if (b == null) {
                val current = view.background
                if (current !is ColorDrawable || current.color != t.background) view.setBackgroundColor(t.background)
                return
            }
            val d = view.background as? BackdropDrawable ?: BackdropDrawable().also { view.background = it }
            d.set(b, t.background)
        }
    }
}

/** The textures of [PatternKind], painted in code with a fixed seed: the same picture every time, no image files. */
internal object PatternPainter {
    fun paint(c: Canvas, p: Backdrop.Pattern, w: Int, h: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val top = p.colors.first()
        val bottom = p.colors.last()
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        // the motif goes into a layer of the ink's colour at most [inkAlpha] strong, however its shapes overlap: that is what
        // the contrast checks assume (Backdrop.Pattern.samples)
        val layer = c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (p.inkAlpha * 255f).toInt().coerceIn(0, 255))
        paint.color = p.ink or (0xFF shl 24)
        val rnd = java.util.Random(SEED + p.kind.ordinal)
        when (p.kind) {
            PatternKind.DUNES -> dunes(c, paint, w, h, rnd)
            PatternKind.STARLIGHT -> stars(c, paint, w, h, rnd)
            PatternKind.TIDE -> tide(c, paint, w, h)
            PatternKind.LINEN -> linen(c, paint, w, h, rnd)
        }
        c.restoreToCount(layer)
    }

    private const val SEED = 0x6B61_6F6EL

    private fun dunes(c: Canvas, paint: Paint, w: Int, h: Int, rnd: java.util.Random) {
        val path = Path()
        for (i in 0 until 5) {
            val y = h * (0.18f + i * 0.17f)
            val amp = h * (0.05f + rnd.nextFloat() * 0.04f)
            path.reset()
            path.moveTo(0f, y + amp * 0.4f)
            path.cubicTo(w * 0.3f, y - amp, w * 0.55f, y + amp, w.toFloat(), y - amp * 0.3f)
            path.lineTo(w.toFloat(), h.toFloat())
            path.lineTo(0f, h.toFloat())
            path.close()
            paint.alpha = 60 + i * 12
            c.drawPath(path, paint)
        }
    }

    private fun stars(c: Canvas, paint: Paint, w: Int, h: Int, rnd: java.util.Random) {
        val count = (w.toLong() * h / 900L).toInt().coerceIn(40, 700)
        val unit = minOf(w, h) / 300f
        for (i in 0 until count) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val big = rnd.nextFloat() < 0.08f
            val r = unit * (if (big) 1.4f + rnd.nextFloat() else 0.5f + rnd.nextFloat() * 0.6f)
            paint.alpha = if (big) 255 else 90 + rnd.nextInt(130)
            c.drawCircle(x, y, maxOf(0.5f, r), paint)
        }
    }

    private fun tide(c: Canvas, paint: Paint, w: Int, h: Int) {
        val path = Path()
        for (i in 0 until 4) {
            val base = h * (0.38f + i * 0.16f)
            val amp = h * 0.035f
            path.reset()
            path.moveTo(0f, h.toFloat())
            val steps = 24
            for (s in 0..steps) {
                val x = w * s / steps.toFloat()
                val y = base + amp * sin((s / steps.toFloat()) * 2 * PI * 1.5 + i * 1.3).toFloat()
                path.lineTo(x, y)
            }
            path.lineTo(w.toFloat(), h.toFloat())
            path.close()
            paint.alpha = 70
            c.drawPath(path, paint)
        }
    }

    private fun linen(c: Canvas, paint: Paint, w: Int, h: Int, rnd: java.util.Random) {
        paint.strokeWidth = 1f
        var y = 0f
        while (y < h) {
            paint.alpha = 40 + rnd.nextInt(110)
            c.drawLine(0f, y, w.toFloat(), y + rnd.nextFloat() - 0.5f, paint)
            y += 2f + rnd.nextFloat() * 2f
        }
        var x = 0f
        while (x < w) {
            paint.alpha = 20 + rnd.nextInt(70)
            c.drawLine(x, 0f, x + rnd.nextFloat() - 0.5f, h.toFloat(), paint)
            x += 2f + rnd.nextFloat() * 2f
        }
    }
}
