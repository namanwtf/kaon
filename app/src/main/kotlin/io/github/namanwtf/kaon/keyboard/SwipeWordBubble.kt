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

    /** Drawn below the finger (no room above it even at the top limit); kept until there is clearly room again, so it does not flicker. */
    var below = false
        private set

    /** Shows [w] (null or empty hides it). Returns true when what is drawn changes. */
    fun set(w: String?): Boolean {
        val v = w?.takeIf { it.isNotEmpty() }
        if (v == word) return false
        word = v
        if (v == null) {
            bounds.setEmpty()
            below = false
        }
        return true
    }

    /**
     * Places the bubble centred above the finger at ([x], [y]): its bottom [lift] above the finger (about one row, so the finger
     * does not cover it), kept within [left]..[right] and not above [top] (where the window ends). Near the top it is pushed
     * down to [top] and stays above the finger; only when even that would put it on the fingertip (its bottom less than
     * [MIN_ABOVE] of [lift] above the touch point) does it go below the finger, and it comes back above only once there is
     * clearly room again ([BACK_ABOVE]).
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
        if (b - h < top) b = top + h // pushed down to the top of the window, still above the finger
        val gap = y - b // how far the pill's bottom is above the finger
        below = if (below) gap < lift * BACK_ABOVE else gap < lift * MIN_ABOVE
        if (below) b = y + lift + h
        bounds.set(l, b - h, l + width, b)
        corner = h * 0.5f
    }

    companion object {
        /**
         * The least room between the pill and the touch point, as a share of the lift (about a quarter of a row: the half of a
         * fingertip above the point it touches), before it goes below the finger.
         */
        const val MIN_ABOVE = 0.25f

        /** The room it needs to come back above the finger (more than [MIN_ABOVE]: no flicker at the edge). */
        const val BACK_ABOVE = 0.4f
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
