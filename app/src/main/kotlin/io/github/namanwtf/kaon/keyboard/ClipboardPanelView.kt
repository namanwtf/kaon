package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.HistoryClip
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/**
 * The clipboard history's panel ("Keep a clipboard history", off by default): opened from the toolbar's Clipboard button, it
 * takes the keys' place at their height, as the editing keys and the emoji panel do. A header (the title, Clear all, ABC back
 * to the letters) over a list of the clips, pinned ones first: tap a clip to paste it, and each has Pin and Delete.
 *
 * Plain Android views, so TalkBack reads every part as it is: each clip is a button whose action is "Paste" (pinned ones say
 * so first), and Pin, Delete, Clear all and ABC say what they do and to which clip. Nothing here keeps or reads a clip: it shows
 * what it is given ([show]) and tells the [listener].
 */
class ClipboardPanelView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onPaste(clip: HistoryClip)
        fun onPin(clip: HistoryClip, pinned: Boolean)
        fun onDelete(clip: HistoryClip)
        fun onClearAll()
        fun onClose()
    }

    var listener: Listener? = null

    /** Called when a tap deserves the keyboard's tap feedback. */
    var feedback: (() -> Unit)? = null

    /** The keys this panel stands in for: their height is the panel's. */
    var sizeSource: KeyboardView? = null

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    private val title = TextView(context)
    private val clear = TextView(context)
    private val abc = TextView(context)
    private val list = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val empty = TextView(context)
    private var shown: List<HistoryClip> = emptyList()
    private var settled = false

    init {
        orientation = VERTICAL
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(4), dp(4))
        }
        title.setText(R.string.clip_history_title)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        ViewCompat.setAccessibilityHeading(title, true)
        header.addView(title, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        button(clear, R.string.clip_history_clear, R.string.clip_history_clear_description) { listener?.onClearAll() }
        button(abc, R.string.clip_history_abc, R.string.emoji_back_to_letters) { listener?.onClose() }
        header.addView(clear, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        header.addView(abc, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        list.orientation = VERTICAL
        list.setPadding(dp(8), 0, dp(8), dp(8))
        scroll.isFillViewport = true
        scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        empty.setText(R.string.clip_history_empty)
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        empty.gravity = Gravity.CENTER
        empty.setPadding(dp(16), dp(16), dp(16), dp(16))
        applyTheme()
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        applyTheme()
        show(shown, settled, force = true)
    }

    /**
     * Shows [clips] in this order (see [io.github.namanwtf.kaon.ime.ClipHistoryRules.forPanel]). [settled]: the kept clips were
     * read; until then an empty list shows nothing rather than "Nothing yet".
     */
    fun show(clips: List<HistoryClip>, settled: Boolean, force: Boolean = false) {
        if (!force && clips == shown && settled == this.settled && list.childCount > 0) return
        shown = clips
        this.settled = settled
        list.removeAllViews()
        clear.isEnabled = clips.any { !it.pinned }
        clear.alpha = if (clear.isEnabled) 1f else DISABLED
        if (clips.isEmpty()) {
            if (!settled) return
            empty.setTextColor(theme.stripText)
            list.addView(empty, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }
        for (c in clips) list.addView(row(c))
    }

    /** Lets go of the clips shown (the panel closes, the keyboard is hidden, the history is switched off). */
    fun clear() {
        if (shown.isEmpty() && list.childCount == 0) return
        shown = emptyList()
        settled = false
        list.removeAllViews()
    }

    /** The clips shown; for tests. */
    val clipsShown: List<HistoryClip> get() = shown

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        var h = 0
        sizeSource?.let { src ->
            src.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            h = src.measuredHeight
        }
        if (h <= 0) h = dp(MIN_HEIGHT_DP)
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    private fun row(c: HistoryClip): View {
        val preview = c.text.trim().replace(WHITESPACE, " ").take(PREVIEW_CHARS)
        val spoken = preview.take(SPOKEN_CHARS)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(theme.keyFill)
            }
        }
        val text = TextView(context).apply {
            this.text = preview
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(theme.keyText)
            setPadding(dp(12), dp(10), dp(4), dp(10))
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            if (c.pinned) contentDescription = context.getString(R.string.clip_history_pinned_item, preview)
            setOnClickListener {
                feedback?.invoke()
                listener?.onPaste(c)
            }
            ViewCompat.replaceAccessibilityAction(
                this, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK, context.getString(R.string.clip_history_paste_action), null,
            )
        }
        row.addView(text, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            icon(R.drawable.ic_clip_pin, context.getString(if (c.pinned) R.string.clip_history_unpin else R.string.clip_history_pin, spoken), c.pinned) {
                listener?.onPin(c, !c.pinned)
            },
        )
        row.addView(icon(R.drawable.ic_clip_delete, context.getString(R.string.clip_history_delete, spoken), false) { listener?.onDelete(c) })
        return row.also {
            it.layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        }
    }

    private fun icon(res: Int, description: String, on: Boolean, click: () -> Unit): ImageButton = ImageButton(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(if (on) theme.stripAccentText else theme.specialKeyText)
        background = null
        contentDescription = description
        layoutParams = LayoutParams(dp(44), dp(48))
        setOnClickListener {
            feedback?.invoke()
            click()
        }
    }

    private fun button(v: TextView, label: Int, description: Int, click: () -> Unit) {
        v.setText(label)
        v.contentDescription = context.getString(description)
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        v.gravity = Gravity.CENTER
        v.minWidth = dp(48)
        v.setPadding(dp(12), 0, dp(12), 0)
        v.isClickable = true
        v.isFocusable = true
        v.setOnClickListener {
            feedback?.invoke()
            click()
        }
        ViewCompat.setAccessibilityDelegate(v, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    private fun applyTheme() {
        setBackgroundColor(theme.paintedBackground)
        title.setTextColor(theme.stripText)
        clear.setTextColor(theme.stripAccentText)
        abc.setTextColor(theme.stripText)
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    private companion object {
        val WHITESPACE = Regex("\\s+")
        const val PREVIEW_CHARS = 300
        const val SPOKEN_CHARS = 40
        const val MIN_HEIGHT_DP = 200
        const val DISABLED = 0.4f
    }
}
