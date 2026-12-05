package io.github.namanwtf.kaon.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** One row of letters, enough to prove the service is wired up. Replaced by the real keyboard view. */
@SuppressLint("ViewConstructor")
class PlaceholderKeyboardView(context: Context, private val onText: (String) -> Unit) : View(context) {
    private val letters = "qwertyuiop"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (resources.displayMetrics.density * 220).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF070A14.toInt())
        val w = width / letters.length.toFloat()
        paint.textSize = w * 0.5f
        letters.forEachIndexed { i, c -> canvas.drawText(c.toString(), w * (i + 0.5f), height / 2f, paint) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val i = (e.x / (width / letters.length.toFloat())).toInt().coerceIn(0, letters.length - 1)
            onText(letters[i].toString())
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
