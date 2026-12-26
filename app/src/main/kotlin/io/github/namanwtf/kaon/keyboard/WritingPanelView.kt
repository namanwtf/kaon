package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.writing.WritingStyle

/**
 * The writing help panel above the suggestion strip (docs/WRITING_HELP.md): the five kinds of help in a row (it scrolls on a
 * narrow screen) and close; below, the suggestion with Replace, or while it is written a quiet line, a thin progress bar and
 * Cancel. It only shows what [State] says and reports taps; the keyboard's `WritingPanel` decides everything. Drawn in the
 * keyboard's theme, with the translation bar's chips.
 */
class WritingPanelView(context: Context) : LinearLayout(context) {

    data class State(
        /** The kind of help asked for (shown selected), or null. */
        val selected: WritingStyle?,
        val working: Boolean,
        /** The suggestion, or a message when [isMessage]. */
        val text: String?,
        val isMessage: Boolean,
        val canReplace: Boolean,
    )

    interface Listener {
        fun onStyle(style: WritingStyle)
        fun onReplace()
        fun onCancel()
        fun onClose()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    private val styles: Map<WritingStyle, TextView> = WritingStyle.entries.associateWith { chip() }
    private val close = chip()
    private val text = TextView(context)
    private val replace = chip()
    private val cancel = chip()
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
    private val textRow = LinearLayout(context)
    private var theme: KeyboardTheme? = null
    private var state: State? = null

    init {
        orientation = VERTICAL
        setPadding(dp(6f), dp(4f), dp(6f), dp(2f))
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        for ((s, c) in styles) {
            c.text = context.getString(labelOf(s))
            c.setOnClickListener { listener?.onStyle(s) }
            row.addView(c, chipParams())
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(row)
        }
        close.text = "✕"
        close.contentDescription = context.getString(R.string.writing_panel_close)
        close.setOnClickListener { listener?.onClose() }
        top.addView(scroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        top.addView(close, chipParams())
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        text.maxLines = 4
        text.ellipsize = TextUtils.TruncateAt.END
        text.setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
        text.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        replace.text = context.getString(R.string.writing_panel_replace)
        replace.setOnClickListener { listener?.onReplace() }
        cancel.text = context.getString(R.string.writing_panel_cancel)
        cancel.setOnClickListener { listener?.onCancel() }
        textRow.orientation = HORIZONTAL
        textRow.gravity = Gravity.CENTER_VERTICAL
        textRow.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        textRow.addView(replace, chipParams())
        textRow.addView(cancel, chipParams())
        addView(textRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        progress.isIndeterminate = true
        progress.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(progress, LayoutParams(LayoutParams.MATCH_PARENT, dp(3f)).apply { setMargins(dp(8f), 0, dp(8f), dp(2f)) })
        progress.visibility = GONE
    }

    private fun chip(): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(36f)
        setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
        isClickable = true
        isFocusable = true
    }

    private fun chipParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        setBackgroundColor(t.stripBackground)
        progress.indeterminateTintList = ColorStateList.valueOf(t.accentKeyFill)
        state?.let(::show)
    }

    fun show(s: State) {
        state = s
        val t = theme
        for ((style, c) in styles) {
            val on = style == s.selected
            c.isSelected = on
            c.isEnabled = !s.working || on
            c.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        replace.isEnabled = s.canReplace
        replace.visibility = if (s.canReplace) VISIBLE else GONE
        cancel.visibility = if (s.working) VISIBLE else GONE
        progress.visibility = if (s.working) VISIBLE else GONE
        textRow.visibility = if (s.text == null) GONE else VISIBLE
        text.text = s.text.orEmpty()
        if (t != null) {
            for ((style, c) in styles) {
                val on = style == s.selected
                paint(c, if (on) t.accentKeyFill else t.keyFill, if (on) t.accentKeyText else t.keyText, enabled = c.isEnabled)
            }
            paint(close, t.keyFill, t.keyText)
            paint(cancel, t.keyFill, t.keyText)
            paint(replace, t.accentKeyFill, t.accentKeyText)
            text.setTextColor(if (s.isMessage) t.hintText else t.stripText)
        }
    }

    private fun paint(v: TextView, fill: Int, text: Int, enabled: Boolean = true) {
        v.background = GradientDrawable().apply {
            cornerRadius = dp(10f).toFloat()
            setColor(fill)
        }
        v.setTextColor(text)
        v.alpha = if (enabled) 1f else 0.5f
    }

    var shown: Boolean
        get() = visibility == View.VISIBLE
        set(v) {
            visibility = if (v) View.VISIBLE else View.GONE
            // the progress bar animates only while it is shown
            if (!v) progress.visibility = GONE
        }

    companion object {
        fun labelOf(s: WritingStyle): Int = when (s) {
            WritingStyle.PROOFREAD -> R.string.writing_style_proofread
            WritingStyle.CLEARER -> R.string.writing_style_clearer
            WritingStyle.FRIENDLIER -> R.string.writing_style_friendlier
            WritingStyle.FORMAL -> R.string.writing_style_formal
            WritingStyle.SHORTER -> R.string.writing_style_shorter
        }
    }
}
