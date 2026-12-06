package io.github.namanwtf.kaon.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/**
 * What the strip shows while a dictation is going on or has failed: a line of [text] (a running transcript when
 * [transcript] is true, so the end of it matters) and, when there is something to do about a problem, a pill button.
 */
class VoiceStripStatus(val text: String, val transcript: Boolean, val actionLabel: String? = null)

/**
 * The three-slot suggestion strip above the keys. Tapping a slot reports its index to [onCandidateClick]. When there is
 * nothing to suggest and the field is incognito it shows a small incognito marker instead.
 */
@SuppressLint("ViewConstructor")
class SuggestionStripView(context: Context) : View(context) {

    var onCandidateClick: ((Int) -> Unit)? = null

    /**
     * A suggestion was held. Return true when that did something (then the release does not pick the suggestion), false to
     * let the release pick it as usual.
     */
    var onCandidateLongClick: ((Int) -> Boolean)? = null

    /** The pill button of the voice status was tapped. */
    var onVoiceAction: (() -> Unit)? = null

    /** While not null the strip shows the dictation status instead of suggestions. */
    var voice: VoiceStripStatus? = null
        private set

    var incognito = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    private var candidates: List<Candidate> = emptyList()
    private val shown = arrayOfNulls<String>(SLOTS)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val boldFace: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val fm = Paint.FontMetrics()
    private val incognitoIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_incognito)!!.mutate()
    private val incognitoLabel = context.getString(R.string.incognito_hint)
    private var pressedSlot = -1
    private var longPressed = false
    private val longPress = Runnable {
        val slot = pressedSlot
        if (slot >= 0 && onCandidateLongClick?.invoke(slot) == true) {
            longPressed = true
            pressedSlot = -1
            invalidate()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    private val pill = RectF()
    private var pillPressed = false
    private var voiceShown: CharSequence = ""
    private val textPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.displayMetrics)
    private val smallPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)

    private val a11y = SlotAccessibility()

    init {
        isClickable = true
        contentDescription = context.getString(R.string.suggestions_description)
        ViewCompat.setAccessibilityDelegate(this, a11y)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    /** Each suggestion is a virtual view, so TalkBack can read and activate it. */
    private inner class SlotAccessibility : ExploreByTouchHelper(this@SuggestionStripView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (voice != null) return if (pill.contains(x, y)) 0 else INVALID_ID
            val slot = (x / (width / SLOTS.toFloat())).toInt().coerceIn(0, SLOTS - 1)
            return if (candidates.getOrNull(slot) != null) slot else INVALID_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            val v = voice
            if (v != null) {
                if (v.actionLabel != null) virtualViewIds.add(0)
                return
            }
            for (i in 0 until minOf(SLOTS, candidates.size)) virtualViewIds.add(i)
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val v = voice
            if (v != null) {
                node.contentDescription = v.actionLabel ?: ""
                node.className = "android.widget.Button"
                node.setBoundsInParent(Rect(pill.left.toInt(), pill.top.toInt(), pill.right.toInt(), pill.bottom.toInt()))
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                node.isClickable = true
                return
            }
            val c = candidates.getOrNull(id)
            val slotW = width / SLOTS
            node.contentDescription = if (c == null) "" else context.getString(R.string.suggestion_slot, c.text)
            node.className = "android.widget.Button"
            node.setBoundsInParent(Rect(id * slotW, 0, (id + 1) * slotW, height))
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.isClickable = true
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            if (voice != null) {
                onVoiceAction?.invoke()
                return true
            }
            if (candidates.getOrNull(id) == null) return false
            onCandidateClick?.invoke(id)
            return true
        }
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        incognitoIcon.setTint(t.hintText)
        invalidate()
    }

    /** Shows (or, with null, hides) the dictation status. A change is announced to screen readers. */
    fun setVoiceStatus(status: VoiceStripStatus?) {
        val changed = status?.text != voice?.text || status?.actionLabel != voice?.actionLabel
        voice = status
        pillPressed = false
        relayoutVoice()
        a11y.invalidateRoot()
        invalidate()
        // the live transcript changes many times a second: only the state words are announced
        if (status != null && changed && !status.transcript) announceForAccessibility(status.text)
    }

    /** Fits the status line and places the pill; the transcript keeps its end when it does not fit. */
    private fun relayoutVoice() {
        val v = voice ?: return
        if (width <= 0) return
        val pad = 16f * density
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx * 1.15f
        var right = width - pad
        if (v.actionLabel != null) {
            val pw = paint.measureText(v.actionLabel) + 28f * density
            val ph = 30f * density
            pill.set(width - pad - pw, (height - ph) / 2f, width - pad, (height + ph) / 2f)
            right = pill.left - 10f * density
        } else pill.setEmpty()
        val avail = (right - pad).coerceAtLeast(0f)
        voiceShown = TextUtils.ellipsize(
            v.text, android.text.TextPaint(paint), avail, if (v.transcript) TextUtils.TruncateAt.START else TextUtils.TruncateAt.END,
        )
    }

    fun setCandidates(list: List<Candidate>) {
        candidates = list
        a11y.invalidateRoot()
        relayoutText()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (HEIGHT_DP * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayoutText()
        relayoutVoice()
    }

    /** Ellipsizes each candidate to its slot once, so drawing allocates nothing. */
    private fun relayoutText() {
        val slotW = width / SLOTS.toFloat() - 16f * density
        paint.textSize = textPx
        for (i in 0 until SLOTS) {
            val c = candidates.getOrNull(i)
            shown[i] = if (c == null || slotW <= 0f) null else {
                paint.typeface = if (c.autoCorrect) boldFace else Typeface.DEFAULT
                TextUtils.ellipsize(c.text, android.text.TextPaint(paint), slotW, TextUtils.TruncateAt.END).toString()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.stripBackground)
        if (voice != null) {
            drawVoice(canvas)
            return
        }
        val slotW = width / SLOTS.toFloat()
        paint.textSize = textPx
        val any = candidates.isNotEmpty()
        if (!any) {
            if (incognito) drawIncognito(canvas)
            return
        }
        for (i in 0 until SLOTS) {
            val text = shown[i] ?: continue
            val c = candidates[i]
            if (i == pressedSlot) {
                paint.color = theme.specialKeyFill
                canvas.drawRoundRect(i * slotW + 4f * density, 4f * density, (i + 1) * slotW - 4f * density, height - 4f * density, 12f * density, 12f * density, paint)
            }
            paint.typeface = if (c.autoCorrect) boldFace else Typeface.DEFAULT
            paint.color = if (c.autoCorrect) theme.stripAccentText else theme.stripText
            paint.getFontMetrics(fm)
            canvas.drawText(text, i * slotW + slotW * 0.5f, height * 0.5f - (fm.ascent + fm.descent) * 0.5f, paint)
            if (i > 0) {
                paint.color = theme.stripDivider
                canvas.drawRect(i * slotW - 0.5f * density, height * 0.28f, i * slotW + 0.5f * density, height * 0.72f, paint)
            }
        }
    }

    private fun drawVoice(canvas: Canvas) {
        val v = voice ?: return
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx * 1.15f
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        val baseline = height * 0.5f - (fm.ascent + fm.descent) * 0.5f
        paint.color = if (v.transcript) theme.stripText else theme.stripAccentText
        canvas.drawText(voiceShown, 0, voiceShown.length, 16f * density, baseline, paint)
        if (v.actionLabel != null && !pill.isEmpty) {
            paint.color = if (pillPressed) theme.accentKeyFillPressed else theme.accentKeyFill
            canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, paint)
            paint.color = theme.accentKeyText
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(v.actionLabel, pill.centerX(), baseline, paint)
        }
        paint.textAlign = Paint.Align.CENTER
    }

    private fun drawIncognito(canvas: Canvas) {
        val half = (9f * density).toInt()
        val cx = width / 2
        val cy = height / 2
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx
        paint.color = theme.hintText
        val textW = paint.measureText(incognitoLabel)
        val total = half * 2 + 6f * density + textW
        val left = cx - total / 2f
        incognitoIcon.setBounds(left.toInt(), cy - half, left.toInt() + half * 2, cy + half)
        incognitoIcon.draw(canvas)
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        canvas.drawText(incognitoLabel, left + half * 2 + 6f * density, cy - (fm.ascent + fm.descent) * 0.5f, paint)
        paint.textAlign = Paint.Align.CENTER
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (voice != null) return onVoiceTouch(e)
        val slot = (e.x / (width / SLOTS.toFloat())).toInt().coerceIn(0, SLOTS - 1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val s = if (candidates.getOrNull(slot) != null) slot else -1
                if (e.actionMasked == MotionEvent.ACTION_DOWN) longPressed = false else if (longPressed) return true
                if (s != pressedSlot) {
                    pressedSlot = s
                    removeCallbacks(longPress)
                    if (s >= 0 && !longPressed && onCandidateLongClick != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val hit = pressedSlot
                pressedSlot = -1
                invalidate()
                if (hit >= 0 && hit == slot && !longPressed) {
                    onCandidateClick?.invoke(hit)
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                pressedSlot = -1
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    /** In voice mode the only touch target is the pill. */
    private fun onVoiceTouch(e: MotionEvent): Boolean {
        val on = voice?.actionLabel != null && pill.contains(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (on != pillPressed) {
                    pillPressed = on
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val hit = pillPressed && on
                pillPressed = false
                invalidate()
                if (hit) {
                    onVoiceAction?.invoke()
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pillPressed = false
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    companion object {
        const val SLOTS = 3
        private const val HEIGHT_DP = 44f
        private const val TEXT_SP = 17f
    }
}
