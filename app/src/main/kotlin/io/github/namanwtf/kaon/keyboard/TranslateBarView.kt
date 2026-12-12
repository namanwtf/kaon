package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme

/**
 * The translation bar above the suggestion strip (docs/TRANSLATE.md): the two languages (a tap changes one, ⇄ swaps them),
 * Translate, As I type, close, and below them the translation with Replace. It only shows what [TranslateBarView.State] says
 * and reports taps; the keyboard's `TranslateBar` decides everything. Drawn in the keyboard's theme.
 */
class TranslateBarView(context: Context) : LinearLayout(context) {

    /** What the bar shows. [result] is the translation (or a message when [isMessage]); [canReplace] enables Replace. */
    data class State(
        val fromName: String,
        val toName: String,
        val live: Boolean,
        val working: Boolean,
        val result: String?,
        val isMessage: Boolean,
        val canReplace: Boolean,
        /** "As I type" is offered (not on a phone short of memory). */
        val liveOffered: Boolean = true,
    )

    interface Listener {
        fun onFromTap()
        fun onToTap()
        fun onSwap()
        fun onTranslate()
        fun onLiveToggle()
        fun onReplace()
        fun onClose()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    private val from = chip()
    private val swap = chip()
    private val to = chip()
    private val live = chip()
    private val go = chip()
    private val close = chip()
    private val result = TextView(context)
    private val replace = chip()
    private val resultRow = LinearLayout(context)
    private var theme: KeyboardTheme? = null
    private var state: State? = null

    init {
        orientation = VERTICAL
        setPadding(dp(6f), dp(4f), dp(6f), dp(2f))
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        swap.text = "⇄"
        swap.contentDescription = context.getString(R.string.translate_bar_swap)
        go.text = context.getString(R.string.translate_bar_go)
        live.text = context.getString(R.string.translate_bar_live)
        close.text = "✕"
        close.contentDescription = context.getString(R.string.translate_bar_close)
        replace.text = context.getString(R.string.translate_bar_replace)
        from.setOnClickListener { listener?.onFromTap() }
        to.setOnClickListener { listener?.onToTap() }
        swap.setOnClickListener { listener?.onSwap() }
        go.setOnClickListener { listener?.onTranslate() }
        live.setOnClickListener { listener?.onLiveToggle() }
        close.setOnClickListener { listener?.onClose() }
        replace.setOnClickListener { listener?.onReplace() }
        top.addView(from, chipParams(weight = 1f))
        top.addView(swap, chipParams())
        top.addView(to, chipParams(weight = 1f))
        top.addView(live, chipParams())
        top.addView(go, chipParams())
        top.addView(close, chipParams())
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        result.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        result.maxLines = 3
        result.ellipsize = TextUtils.TruncateAt.END
        result.setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
        result.setTextIsSelectable(false)
        resultRow.orientation = HORIZONTAL
        resultRow.gravity = Gravity.CENTER_VERTICAL
        resultRow.addView(result, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        resultRow.addView(replace, chipParams())
        addView(resultRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        resultRow.visibility = GONE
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

    private fun chipParams(weight: Float = 0f) =
        LayoutParams(if (weight > 0f) 0 else LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, weight).apply {
            setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
        }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        setBackgroundColor(t.stripBackground)
        state?.let(::show)
    }

    fun show(s: State) {
        state = s
        val t = theme
        from.text = s.fromName
        from.contentDescription = context.getString(R.string.translate_bar_from, s.fromName)
        to.text = s.toName
        to.contentDescription = context.getString(R.string.translate_bar_to, s.toName)
        live.visibility = if (s.liveOffered) VISIBLE else GONE
        live.isSelected = s.live
        live.setTypeface(null, if (s.live) Typeface.BOLD else Typeface.NORMAL)
        go.isEnabled = !s.working
        replace.isEnabled = s.canReplace
        replace.visibility = if (s.isMessage || s.result == null) GONE else VISIBLE
        resultRow.visibility = if (s.result == null) GONE else VISIBLE
        result.text = s.result.orEmpty()
        if (t != null) {
            for (c in listOf(from, to, swap, close)) paint(c, t.keyFill, t.keyText)
            paint(live, if (s.live) t.accentKeyFill else t.keyFill, if (s.live) t.accentKeyText else t.keyText)
            paint(go, t.accentKeyFill, t.accentKeyText, enabled = go.isEnabled)
            paint(replace, t.accentKeyFill, t.accentKeyText, enabled = replace.isEnabled)
            result.setTextColor(if (s.isMessage) t.hintText else t.stripText)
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

    /** Shown or not ([View.VISIBLE] or [View.GONE]). */
    var shown: Boolean
        get() = visibility == View.VISIBLE
        set(v) {
            visibility = if (v) View.VISIBLE else View.GONE
        }
}
