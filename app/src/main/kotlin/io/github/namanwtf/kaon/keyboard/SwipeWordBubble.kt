package io.github.namanwtf.kaon.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * The word a swipe in progress would type, floating above the finger (the "Show the word as you swipe" setting). It has the
 * colours of the key previews ([io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme.previewFill] and `previewText`), so it
 * follows the theme, light and dark, and it may rise above the keys into the strip, as the key previews do.
 *
 * Pure geometry and drawing, no timers: the view moves it with the finger and the swipe typing host sets the word. Nothing is
 * allocated per frame.
 */
internal class SwipeWordBubble {
    /** The word shown, or null when hidden. */
    var word: String? = null
        private set

    /** Where it is drawn now (empty when hidden): what the view invalidates. */
    val bounds = RectF()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var corner = 0f

    val visible: Boolean get() = word != null

    /** Shows [w] (null or empty hides it). Returns true when what is drawn changes. */
    fun set(w: String?): Boolean {
        val v = w?.takeIf { it.isNotEmpty() }
        if (v == word) return false
        word = v
        if (v == null) bounds.setEmpty()
        return true
    }

    /**
     * Places the bubble centred above the finger at ([x], [y]): its bottom [lift] above the finger (about one row, so the finger
     * does not cover it), kept within [left]..[right] and not above [top] (where the window ends; then it goes below the finger).
     */
    fun place(x: Float, y: Float, textSize: Float, typeface: Typeface?, density: Float, lift: Float, left: Float, right: Float, top: Float) {
        val w = word ?: return
        text.textSize = textSize
        if (text.typeface !== typeface) text.typeface = typeface
        val padH = 14f * density
        val h = textSize * 1.9f
        val width = (text.measureText(w) + 2f * padH).coerceAtMost(right - left)
        var l = x - width * 0.5f
        if (l < left) l = left
        if (l + width > right) l = right - width
        var b = y - lift
        if (b - h < top) b = y + lift + h // no room above the finger: below it
        bounds.set(l, b - h, l + width, b)
        corner = h * 0.5f
    }

    fun draw(c: Canvas, fillColor: Int, textColor: Int) {
        val w = word ?: return
        if (bounds.isEmpty) return
        fill.color = fillColor
        c.drawRoundRect(bounds, corner, corner, fill)
        text.color = textColor
        val fm = text.fontMetrics
        val baseline = bounds.centerY() - (fm.ascent + fm.descent) * 0.5f
        c.drawText(w, bounds.centerX(), baseline, text)
    }
}
