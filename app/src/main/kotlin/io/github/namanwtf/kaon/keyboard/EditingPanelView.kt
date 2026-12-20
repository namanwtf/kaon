package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.InputViewEvents
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/**
 * The editing keys: arrows, Home and End, Select (a mode: the arrows then move one end of a selection), select word, select
 * all, cut, copy, paste, undo, redo and delete, with ABC to go back to the letters. Opened from the toolbar, it takes the
 * keys' place at their height (see [sizeSource]) and sits exactly where the keys are: narrower in one-handed mode, in two
 * halves on a split keyboard (moving keys on the left, the commands on the right, under each thumb).
 *
 * Arrows and delete repeat while held (a timer only while a finger is down). Every key is a button for TalkBack, with its
 * state (Select on, a key that has nothing to do) told.
 */
class EditingPanelView(context: Context) : View(context) {

    fun interface Listener {
        /** Key [key] (one of the KEY_ constants) was pressed; [repeat] counts the repeats of a held key (0 for the press). */
        fun onEditKey(key: Int, repeat: Int)
    }

    var listener: Listener? = null

    /** Called when a key press deserves the keyboard's tap feedback. */
    var feedback: (() -> Unit)? = null

    /** The keys this panel stands in for: their height is the panel's, and their area (one-handed, split) is where its keys go. */
    var sizeSource: KeyboardView? = null

    /** Select mode is on: the arrows, Home and End extend the selection. */
    var selecting = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
                a11y.invalidateRoot()
            }
        }

    /** Text is selected (cut and copy have something to act on). */
    var hasSelection = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
                a11y.invalidateRoot()
            }
        }

    var canUndo = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
                a11y.invalidateRoot()
            }
        }

    var canRedo = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
                a11y.invalidateRoot()
            }
        }

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fm = Paint.FontMetrics()
    private val rect = RectF()
    private val icons = HashMap<Int, Drawable>()

    /** Where each key is (index = KEY_ constant), and the areas they are laid out in. */
    private val cells = Array(KEY_COUNT) { RectF() }

    /** The order TalkBack reads the keys in: as drawn, row by row (on a split keyboard, the left half first). */
    private var order = ORDER
    private val areas = ArrayList<RectF>()

    private var pressed = -1
    private var pressedPointer = -1
    private var repeatCount = 0
    private val repeat = object : Runnable {
        override fun run() {
            val k = pressed
            if (k < 0 || k !in REPEATS) return
            repeatCount++
            listener?.onEditKey(k, repeatCount)
            postDelayed(this, REPEAT_MS)
        }
    }

    private val a11y = Access()

    init {
        isClickable = true
        contentDescription = context.getString(R.string.edit_panel_description)
        ViewCompat.setAccessibilityDelegate(this, a11y)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        for ((key, res) in ICONS) ContextCompat.getDrawable(context, res)?.mutate()?.let { icons[key] = it }
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        invalidate()
    }

    // ---- layout ----

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val src = sizeSource
        var h = 0
        if (src != null) {
            src.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            h = src.measuredHeight
        }
        if (h <= 0) h = (MIN_HEIGHT_DP * density).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout()
    }

    // the keyboard's shape can change at the same size (one-handed switched on or off while the keys are open): every layout
    // pass places the keys again from the keyboard's own key areas
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        relayout()
    }

    /** Lays the keys out again (the keyboard's shape changed: one-handed, split, its height). */
    fun relayout() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        findAreas(w, h)
        val gap = maxOf(theme.keyGapDp, MIN_GAP_DP) * density
        val halves = areas.size == 2
        order = if (halves) SPLIT_ORDER else ORDER
        for (k in 0 until KEY_COUNT) {
            // split: the half's own grid, moving on the left and the commands on the right
            val col = if (halves) SPLIT_COL[k] else GRID_COL[k]
            val row = if (halves) SPLIT_ROW[k] else GRID_ROW[k]
            val area = if (halves) areas[if (col < 2) 0 else 1] else areas[0]
            val cols = if (halves) 2 else COLUMNS
            val c = if (halves) col % 2 else col
            val cw = area.width() / cols
            val rh = area.height() / ROWS
            cells[k].set(area.left + c * cw + gap / 2f, area.top + row * rh + gap / 2f, area.left + (c + 1) * cw - gap / 2f, area.top + (row + 1) * rh - gap / 2f)
        }
    }

    /** One area (the keys' own, narrower when one-handed) or two (the halves of a split keyboard). */
    private fun findAreas(w: Float, h: Float) {
        areas.clear()
        val kv = sizeSource
        val keys = kv?.currentLayout?.keys
        val r = Rect()
        if (kv != null && keys != null && keys.isNotEmpty()) {
            val whole = RectF()
            val left = RectF()
            val right = RectF()
            val split = kv.isSplit
            for (i in keys.indices) {
                if (!kv.keyRect(i, r) || r.isEmpty) continue
                val f = RectF(r)
                whole.unionOrSet(f)
                if (split) (if (f.centerX() < w / 2f) left else right).unionOrSet(f)
            }
            val pad = maxOf(theme.keyGapDp, MIN_GAP_DP) * density / 2f
            if (split && !left.isEmpty && !right.isEmpty) {
                areas += left.apply { inset(-pad, -pad) }
                areas += right.apply { inset(-pad, -pad) }
            } else if (!whole.isEmpty) {
                areas += whole.apply { inset(-pad, -pad) }
            }
        }
        if (areas.isEmpty()) areas += RectF(0f, 0f, w, h)
        for (a in areas) a.intersect(0f, 0f, w, h)
    }

    private fun RectF.unionOrSet(o: RectF) {
        if (isEmpty) set(o) else union(o)
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        paint.color = theme.paintedBackground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val radius = (cells[0].height() * theme.cornerRadiusFraction).coerceAtMost(14f * density)
        for (k in 0 until KEY_COUNT) {
            val r = cells[k]
            if (r.isEmpty) continue
            val on = k == KEY_SELECT && selecting
            val enabled = isEnabled(k)
            val down = k == pressed && enabled
            val fill = when {
                on -> if (down) theme.accentKeyFillPressed else theme.accentKeyFill
                k in NAVIGATION -> if (down) theme.keyFillPressed else theme.keyFill
                else -> if (down) theme.specialKeyFillPressed else theme.specialKeyFill
            }
            paint.color = fill
            canvas.drawRoundRect(r, radius, radius, paint)
            if (theme.keyBorder != 0 && theme.keyBorderWidthDp > 0f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = theme.keyBorderWidthDp * density
                paint.color = theme.keyBorder
                canvas.drawRoundRect(r, radius, radius, paint)
                paint.style = Paint.Style.FILL
            }
            val ink = when {
                on -> theme.accentKeyText
                k in NAVIGATION -> theme.keyText
                else -> theme.specialKeyText
            }
            val alpha = if (enabled) 255 else DISABLED_ALPHA
            val icon = icons[k]
            if (icon != null) {
                val half = minOf(r.height() * 0.24f, 12f * density)
                icon.setTint(ink)
                icon.alpha = alpha
                // the arrows are not mirrored: each moves the caret the way it points on the screen (in text that runs right to
                // left at the caret, left is forwards in the text; see EditingTools.onEditKey)
                icon.setBounds((r.centerX() - half).toInt(), (r.centerY() - half).toInt(), (r.centerX() + half).toInt(), (r.centerY() + half).toInt())
                icon.draw(canvas)
            } else {
                drawLabel(canvas, label(k), r, ink, alpha, bold = k == KEY_ABC)
            }
        }
    }

    private fun drawLabel(canvas: Canvas, text: String, r: RectF, color: Int, alpha: Int, bold: Boolean) {
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        var size = sp(14f)
        paint.textSize = size
        val room = r.width() - 8f * density
        while (size > sp(9f) && paint.measureText(text) > room) {
            size -= sp(0.5f)
            paint.textSize = size
        }
        paint.color = color
        paint.alpha = alpha
        paint.getFontMetrics(fm)
        canvas.drawText(text, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, paint)
        paint.alpha = 255
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    /** What key [k] shows (or, for an icon key, is called). */
    fun label(k: Int): String = context.getString(LABELS[k])

    /** What TalkBack says for key [k]. */
    fun description(k: Int): String = if (k == KEY_ABC) context.getString(R.string.emoji_back_to_letters) else label(k)

    /** Whether key [k] has something to do now (cut and copy need a selection, undo and redo a step). */
    fun isEnabled(k: Int): Boolean = when (k) {
        KEY_CUT, KEY_COPY -> hasSelection
        KEY_UNDO -> canUndo
        KEY_REDO -> canRedo
        else -> true
    }

    /** Where key [k] is drawn; for tests. */
    fun keyBounds(k: Int, out: RectF) {
        out.set(cells[k])
    }

    // ---- touch ----

    override fun onTouchEvent(e: MotionEvent): Boolean {
        InputViewEvents.touch { "editing ${MotionEvent.actionToString(e.action)} at ${e.eventTime}" }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                // a key at a time: a second finger ends the first one's key (and its repeat) and presses its own
                removeCallbacks(repeat)
                val k = keyAt(e.getX(i), e.getY(i))
                InputViewEvents.touch { "editing down key $k" + if (k >= 0 && !isEnabled(k)) " (disabled)" else "" }
                pressed = k
                pressedPointer = e.getPointerId(i)
                repeatCount = 0
                if (k >= 0) {
                    feedback?.invoke()
                    if (k in REPEATS && isEnabled(k)) {
                        // the press acts at once; held, it repeats
                        listener?.onEditKey(k, 0)
                        postDelayed(repeat, REPEAT_START_MS)
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pressedPointer)
                if (i >= 0 && pressed >= 0 && pressed !in REPEATS && keyAt(e.getX(i), e.getY(i)) != pressed) {
                    pressed = -1
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                if (e.getPointerId(i) == pressedPointer) {
                    val k = pressed
                    removeCallbacks(repeat)
                    pressed = -1
                    pressedPointer = -1
                    if (k >= 0 && k !in REPEATS && isEnabled(k) && keyAt(e.getX(i), e.getY(i)) == k) {
                        performClick()
                        listener?.onEditKey(k, 0)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun cancelTouch() {
        removeCallbacks(repeat)
        pressed = -1
        pressedPointer = -1
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouch()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) cancelTouch()
    }

    // a held key stops repeating when the window loses the focus (a dialog, the notification shade): its lift never comes here
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelTouch()
    }

    /** The key under ([x], [y]), with the gaps between keys counted to the nearest key of the area; -1 outside the areas. */
    private fun keyAt(x: Float, y: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        val slack = maxOf(theme.keyGapDp, MIN_GAP_DP) * density
        for (k in 0 until KEY_COUNT) {
            val r = cells[k]
            if (r.isEmpty) continue
            val dx = maxOf(r.left - x, 0f, x - r.right)
            val dy = maxOf(r.top - y, 0f, y - r.bottom)
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = k
            }
        }
        return if (bestD <= slack * slack) best else -1
    }

    // ---- accessibility ----

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private inner class Access : ExploreByTouchHelper(this@EditingPanelView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = keyAt(x, y).takeIf { it >= 0 } ?: INVALID_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            for (k in order) ids += k
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            node.className = if (id == KEY_SELECT) "android.widget.ToggleButton" else "android.widget.Button"
            node.contentDescription = description(id)
            node.isEnabled = isEnabled(id)
            if (id == KEY_SELECT) {
                node.isCheckable = true
                node.isChecked = selecting
            }
            node.isClickable = isEnabled(id)
            if (isEnabled(id)) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            val r = Rect()
            cells.getOrNull(id)?.roundOut(r)
            node.setBoundsInParent(r)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK || id !in 0 until KEY_COUNT || !isEnabled(id)) return false
            listener?.onEditKey(id, 0)
            invalidateVirtualView(id)
            return true
        }
    }

    companion object {
        const val KEY_HOME = 0
        const val KEY_UP = 1
        const val KEY_END = 2
        const val KEY_SELECT_ALL = 3
        const val KEY_LEFT = 4
        const val KEY_SELECT = 5
        const val KEY_RIGHT = 6
        const val KEY_COPY = 7
        const val KEY_UNDO = 8
        const val KEY_DOWN = 9
        const val KEY_REDO = 10
        const val KEY_CUT = 11
        const val KEY_ABC = 12
        const val KEY_SELECT_WORD = 13
        const val KEY_DELETE = 14
        const val KEY_PASTE = 15
        const val KEY_COUNT = 16

        private const val COLUMNS = 4
        private const val ROWS = 4

        /** The grid, read row by row: Home ↑ End Select-all / ← Select → Copy / Undo ↓ Redo Cut / ABC Select-word ⌫ Paste. */
        private val GRID_COL = IntArray(KEY_COUNT) { it % COLUMNS }
        private val GRID_ROW = IntArray(KEY_COUNT) { it / COLUMNS }
        private val ORDER = IntArray(KEY_COUNT) { it }

        /**
         * On a split keyboard each half has two columns: the left thumb moves (Home End / Select Select-word / ↑ ↓ / ← →), the
         * right one acts (Select-all Copy / Cut Paste / Undo Redo / ABC ⌫). Columns 0 and 1 are the left half, 2 and 3 the right.
         */
        private val SPLIT_GRID = arrayOf(
            intArrayOf(KEY_HOME, KEY_END, KEY_SELECT_ALL, KEY_COPY),
            intArrayOf(KEY_SELECT, KEY_SELECT_WORD, KEY_CUT, KEY_PASTE),
            intArrayOf(KEY_UP, KEY_DOWN, KEY_UNDO, KEY_REDO),
            intArrayOf(KEY_LEFT, KEY_RIGHT, KEY_ABC, KEY_DELETE),
        )
        private val SPLIT_COL = IntArray(KEY_COUNT).also { a -> for (r in SPLIT_GRID.indices) for (c in 0 until COLUMNS) a[SPLIT_GRID[r][c]] = c }
        private val SPLIT_ROW = IntArray(KEY_COUNT).also { a -> for (r in SPLIT_GRID.indices) for (c in 0 until COLUMNS) a[SPLIT_GRID[r][c]] = r }
        private val SPLIT_ORDER = (SPLIT_GRID.flatMap { it.take(2) } + SPLIT_GRID.flatMap { it.drop(2) }).toIntArray()

        /** The keys that move the caret; drawn like letter keys, the commands like the keyboard's other keys. */
        private val NAVIGATION = setOf(KEY_HOME, KEY_UP, KEY_END, KEY_LEFT, KEY_SELECT, KEY_RIGHT, KEY_DOWN)

        /** The keys that act on press and repeat while held. */
        private val REPEATS = setOf(KEY_LEFT, KEY_RIGHT, KEY_UP, KEY_DOWN, KEY_DELETE)

        private val ICONS = mapOf(
            KEY_HOME to R.drawable.ic_ed_home,
            KEY_END to R.drawable.ic_ed_end,
            KEY_UP to R.drawable.ic_ed_up,
            KEY_DOWN to R.drawable.ic_ed_down,
            KEY_LEFT to R.drawable.ic_ed_left,
            KEY_RIGHT to R.drawable.ic_ed_right,
            KEY_UNDO to R.drawable.ic_tb_undo,
            KEY_REDO to R.drawable.ic_tb_redo,
            KEY_DELETE to R.drawable.ic_key_backspace,
        )

        private val LABELS = intArrayOf(
            R.string.edit_key_home, R.string.edit_key_up, R.string.edit_key_end, R.string.edit_key_select_all,
            R.string.edit_key_left, R.string.edit_key_select, R.string.edit_key_right, R.string.edit_key_copy,
            R.string.edit_key_undo, R.string.edit_key_down, R.string.edit_key_redo, R.string.edit_key_cut,
            R.string.emoji_key_abc, R.string.edit_key_select_word, R.string.edit_key_delete, R.string.edit_key_paste,
        )

        private const val MIN_GAP_DP = 4f
        private const val MIN_HEIGHT_DP = 200f
        private const val DISABLED_ALPHA = 90
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_MS = 60L
    }
}
