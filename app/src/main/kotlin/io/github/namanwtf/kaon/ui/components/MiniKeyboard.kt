package io.github.namanwtf.kaon.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import io.github.namanwtf.kaon.keyboard.theme.BackdropDrawable
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme

/** Paints [t]'s background (its plain colour, or its backdrop through the keyboard's own [BackdropDrawable]) behind the content. */
@Composable
fun Modifier.keyboardBackground(t: KeyboardTheme, shape: Shape): Modifier {
    val drawable = rememberBackdrop()
    return this.clip(shape).drawBehind { drawKeyboardBackground(t, drawable) }
}

/** A [BackdropDrawable] that redraws its composable when it changes on its own (a photo decoded in the background is ready). */
private class ComposeBackdrop : Drawable.Callback {
    val drawable = BackdropDrawable()
    val frame = mutableIntStateOf(0)

    init {
        drawable.callback = this // held weakly by the drawable: this object is remembered by the composable
    }

    override fun invalidateDrawable(who: Drawable) {
        frame.intValue++
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
}

@Composable
private fun rememberBackdrop(): ComposeBackdrop = remember { ComposeBackdrop() }

private fun DrawScope.drawKeyboardBackground(t: KeyboardTheme, backdrop: ComposeBackdrop) {
    backdrop.frame.intValue // read, so the drawing is done again when the photo arrives
    val drawable = backdrop.drawable
    val b = t.backdrop
    if (b == null) {
        drawRect(Color(t.background))
        return
    }
    drawable.set(b, t.background)
    drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
    drawIntoCanvas { drawable.draw(it.nativeCanvas) }
}

/**
 * A small keyboard drawn with a real [KeyboardTheme]: its background or backdrop, the suggestion strip with a corrected word,
 * letter keys, the modifier keys, the space bar and the enter key, with the theme's corners, spacing and outlines. The tiles
 * of the theme gallery are these.
 */
@Composable
fun MiniKeyboard(t: KeyboardTheme, modifier: Modifier = Modifier) {
    val drawable = rememberBackdrop()
    val paints = remember { MiniPaints() }
    Canvas(modifier) {
        drawKeyboardBackground(t, drawable)
        drawIntoCanvas { drawMini(it.nativeCanvas, t, size.width, size.height, density, paints) }
    }
}

private class MiniPaints {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
}

private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

/** The scale of the tile against a real keyboard about 400 dp wide, so corners, gaps and outlines keep their proportions. */
private const val REAL_WIDTH_DP = 400f

private fun drawMini(c: android.graphics.Canvas, t: KeyboardTheme, w: Float, h: Float, density: Float, p: MiniPaints) {
    val scale = w / (REAL_WIDTH_DP * density)
    val stripH = h * 0.17f
    // the strip: three suggestions, the middle one the corrected word
    p.fill.color = t.stripBackground
    c.drawRect(0f, 0f, w, stripH, p.fill)
    p.text.textSize = stripH * 0.42f
    val words = arrayOf("hi", "kaon", "hello")
    for ((i, word) in words.withIndex()) {
        p.text.color = if (i == 1) t.stripAccentText else t.stripText
        p.text.isFakeBoldText = i == 1
        c.drawText(word, w * (i + 0.5f) / 3f, stripH * 0.5f - (p.text.ascent() + p.text.descent()) / 2f, p.text)
    }
    p.text.isFakeBoldText = false
    val gap = maxOf(1f, t.keyGapDp * density * scale)
    val top = stripH + gap
    val rowH = (h - top - gap) / 4f
    val unit = (w - gap) / 10f
    val keyH = rowH - gap
    val radius = t.cornerRadiusFraction * keyH
    p.border.strokeWidth = if (t.keyBorderWidthDp > 0f) maxOf(1f, t.keyBorderWidthDp * density * scale * 1.6f) else 0f
    p.border.color = t.keyBorder
    p.text.textSize = keyH * 0.5f

    fun key(left: Float, row: Int, width: Float, fill: Int, label: String, fg: Int, size: Float = 0.5f) {
        val l = left + gap / 2f
        val tp = top + row * rowH
        val r = left + width - gap / 2f
        val b = tp + keyH
        p.fill.color = fill
        c.drawRoundRect(l, tp, r, b, radius, radius, p.fill)
        if (p.border.strokeWidth > 0f) c.drawRoundRect(l, tp, r, b, radius, radius, p.border)
        if (label.isNotEmpty()) {
            p.text.color = fg
            p.text.textSize = keyH * size
            p.text.isFakeBoldText = size > 0.6f
            c.drawText(label, (l + r) / 2f, (tp + b) / 2f - (p.text.ascent() + p.text.descent()) / 2f, p.text)
        }
    }
    val x0 = gap / 2f
    for ((i, ch) in ROWS[0].withIndex()) key(x0 + i * unit, 0, unit, t.keyFill, ch.toString(), t.keyText)
    for ((i, ch) in ROWS[1].withIndex()) key(x0 + unit * 0.5f + i * unit, 1, unit, t.keyFill, ch.toString(), t.keyText)
    key(x0, 2, unit * 1.5f, t.specialKeyFill, "⇧", t.specialKeyText, 0.62f)
    for ((i, ch) in ROWS[2].withIndex()) key(x0 + unit * 1.5f + i * unit, 2, unit, t.keyFill, ch.toString(), t.keyText)
    key(x0 + unit * 8.5f, 2, unit * 1.5f, t.specialKeyFill, "⌫", t.specialKeyText, 0.62f)
    key(x0, 3, unit * 1.5f, t.specialKeyFill, "", t.specialKeyText)
    key(x0 + unit * 1.5f, 3, unit, t.keyFill, ",", t.keyText)
    key(x0 + unit * 2.5f, 3, unit * 5f, t.keyFill, "", t.keyText)
    key(x0 + unit * 7.5f, 3, unit, t.keyFill, ".", t.keyText)
    // the enter glyph large and bold: at the size of a tile it is the mark that says "this is the Enter key"
    key(x0 + unit * 8.5f, 3, unit * 1.5f, t.accentKeyFill, "↵", t.accentKeyText, 0.86f)
}
