package io.github.namanwtf.kaon.keyboard.emoji

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/**
 * The emoji panel: it replaces the keys (same height, see [sizeSource]) and shows a row of category tabs, the emoji of every
 * category in one scrolling grid, and a bottom row with the way back to the letters, the search and backspace. Drawn on
 * one canvas like the keyboard itself; nothing is allocated while drawing or touching.
 *
 * A tap on an emoji reports [Listener.onEmoji]. Holding an emoji that has skin tones opens a row of the six forms above it
 * (slide to one and lift to choose, lift anywhere else to close); holding a recent emoji removes it from the recents.
 * Right-to-left: tabs, columns and buttons are mirrored when [rtl] is set or the view's layout direction is right to left.
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(context: Context) : View(context) {

    interface Listener {
        fun onEmoji(item: EmojiItem, section: EmojiSection)
        fun onRemoveRecent(item: EmojiItem)

        /** [tone] 0..4 (light to dark) was chosen on [item]'s popup, or -1 for the plain emoji. */
        fun onTone(item: EmojiItem, tone: Int)
        fun onBackspace(repeatCount: Int)
        fun onClose()
        fun onSearch()
    }

    var listener: Listener? = null

    /** Called when a touch deserves the keyboard's tap feedback (a haptic tick, a click sound). */
    var feedback: (() -> Unit)? = null

    /** Called when something deserves the long-press feedback (a popup opened, a recent was removed). */
    var longPressFeedback: (() -> Unit)? = null

    /** The view whose measured height this panel takes (the keyboard view), so that switching between them never changes the window height. */
    var sizeSource: View? = null

    /** Whether the five skin-tone variants of an emoji can all be drawn; the popup is offered only then. */
    var tonesAvailable: (EmojiEntry) -> Boolean = { it.tones != null }

    /** What drawing the variant of an emoji with tone [tone] shows (falls back to the plain emoji when the font lacks it). */
    var toneText: (EmojiEntry, Int) -> String = { e, t -> e.tones?.getOrNull(t) ?: e.text }

    var longPressDelayMs = 350L

    var rtl = false
        set(value) {
            if (field != value) {
                field = value
                relayout()
                invalidate()
            }
        }

    /** The text drawn in the middle of the grid while there is nothing to show yet (loading). */
    var placeholder: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    /** The hint colour as it reads on the panel's titles and in the search pill (see ThemeContrast). */
    private var panelHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.panelHint(theme)
    private var fieldHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.fieldHint(theme)
    private val model = EmojiGridModel()
    private var sections: List<EmojiSection> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fm = Paint.FontMetrics()
    private val rect = RectF()
    private val boldFace: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val searchIcon = ContextCompat.getDrawable(context, R.drawable.ic_key_search)!!.mutate()
    private val backspaceIcon = ContextCompat.getDrawable(context, R.drawable.ic_key_backspace)!!.mutate()

    // geometry (pixels)
    private var barH = 0f
    private var gridTop = 0f
    private var gridBottom = 0f
    private var cellW = 0f
    private var gridW = 0f
    private var tabCount = 0

    /** The bottom row: ABC key, search pill, backspace key. */
    private val abcRect = RectF()
    private val searchRect = RectF()
    private val backRect = RectF()

    // scrolling
    private var offset = 0f
    private val scroller = OverScroller(context)
    private var velocity: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    // touch state
    private var downX = 0f
    private var downY = 0f
    private var region = REGION_NONE
    private var regionIndex = -1
    private var dragging = false
    private var lastY = 0f
    private var pressedSection = -1
    private var pressedItem = -1
    private var longPressed = false
    private var repeatCount = 0
    private val cellOut = IntArray(2)

    // skin tone popup
    private var toneSection = -1
    private var toneItem = -1
    private var toneHot = -1
    private val toneRect = RectF()
    private var toneCell = 0f
    private val toneTexts = arrayOfNulls<String>(6)

    private val longPress = Runnable { onLongPress() }
    private val repeat = object : Runnable {
        override fun run() {
            if (region != REGION_BACKSPACE) return
            repeatCount++
            listener?.onBackspace(repeatCount)
            postDelayed(this, REPEAT_MS)
        }
    }

    private val a11y = Access()

    private val tabLabels = ArrayList<String>()

    init {
        isClickable = true
        searchIcon.setTint(fieldHint)
        contentDescription = context.getString(R.string.emoji_panel_description)
        ViewCompat.setAccessibilityDelegate(this, a11y)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // ---- content ----

    /** Replaces what is shown. [keepScroll] keeps the position (a skin tone was chosen); otherwise the grid starts at the first section. */
    fun setSections(list: List<EmojiSection>, keepScroll: Boolean = false) {
        sections = list
        if (!keepScroll) pendingOffset = null
        tabLabels.clear()
        for (s in list) tabLabels += s.title
        tabCount = list.size
        if (!keepScroll) offset = 0f
        scroller.forceFinished(true)
        dismissTones()
        relayout()
        a11y.invalidateRoot()
        invalidate()
    }

    /** The scroll position, to put on a rebuilt panel (fold, unfold). */
    var scrollOffset: Float
        get() = offset
        set(value) {
            if (model.rows == 0 || width <= 0) {
                // not laid out yet (a rebuilt panel): the position is applied when there is something to scroll
                pendingOffset = value
                return
            }
            pendingOffset = null
            offset = value
            clampOffset()
            invalidate()
        }

    private var pendingOffset: Float? = null

    /** Index of the section being read, which the tab bar highlights. */
    fun currentSection(): Int = if (sections.isEmpty()) -1 else model.sectionAt(offset)

    fun scrollToSection(index: Int, animate: Boolean = true) {
        if (index !in sections.indices) return
        val target = model.sectionTop(index).coerceIn(0f, maxOffset())
        if (animate && isShown) {
            scroller.forceFinished(true)
            scroller.startScroll(0, offset.toInt(), 0, (target - offset).toInt(), SCROLL_MS)
        } else {
            scroller.forceFinished(true)
            offset = target
        }
        invalidate()
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        panelHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.panelHint(t)
        fieldHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.fieldHint(t)
        searchIcon.setTint(fieldHint)
        backspaceIcon.setTint(t.specialKeyText)
        invalidate()
    }

    private fun isRtl() = rtl || layoutDirection == LAYOUT_DIRECTION_RTL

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

    private fun relayout() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        barH = (h * 0.19f).coerceIn(34f * density, 46f * density)
        gridTop = barH
        gridBottom = h - barH
        gridW = w
        val gridH = (gridBottom - gridTop).coerceAtLeast(1f)
        val columns = (w / (CELL_DP * density)).toInt().coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        cellW = w / columns
        val cellH = minOf(cellW, (gridH / 2.4f).coerceAtLeast(30f * density))
        model.layout(sections, columns, cellH, HEADER_DP * density)
        emojiPaint.textSize = minOf(cellW, cellH) * 0.62f
        // the bottom row: ABC (left), search (middle), backspace (right); mirrored for right-to-left
        val gap = 4f * density
        val side = (w * 0.2f).coerceAtMost(86f * density)
        val top = gridBottom + gap
        val bottom = h - gap
        val mirrored = isRtl()
        val leftKey = if (mirrored) backRect else abcRect
        val rightKey = if (mirrored) abcRect else backRect
        leftKey.set(gap, top, gap + side, bottom)
        rightKey.set(w - gap - side, top, w - gap, bottom)
        searchRect.set(leftKey.right + gap, top, rightKey.left - gap, bottom)
        pendingOffset?.let { if (model.rows > 0) { offset = it; pendingOffset = null } }
        clampOffset()
    }

    private fun maxOffset() = model.maxScroll(gridBottom - gridTop)
    private fun clampOffset() {
        offset = offset.coerceIn(0f, maxOffset())
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        // only within the view: the keyboard's column does not clip its children (previews rise into the strip), so drawColor
        // here would paint over the suggestion strip above the panel
        paint.color = theme.paintedBackground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        drawGrid(canvas)
        drawTabs(canvas)
        drawBottom(canvas)
        if (toneSection >= 0) drawTonePopup(canvas)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offset = scroller.currY.toFloat().coerceIn(0f, maxOffset())
            if (offset <= 0f || offset >= maxOffset()) {
                if (scroller.isFinished.not() && (offset <= 0f || offset >= maxOffset())) scroller.abortAnimation()
            }
            invalidate()
        }
    }

    private fun drawGrid(canvas: Canvas) {
        if (model.rows == 0) {
            val text = placeholder ?: return
            paint.typeface = Typeface.DEFAULT
            paint.textSize = sp(14f)
            paint.getFontMetrics(fm)
            val mid = (gridTop + gridBottom) / 2f
            // over a picture the words get a band of the strip's colour, so they read whatever is behind them
            if (theme.backdrop != null) {
                paint.color = theme.stripBackground
                val half = (fm.descent - fm.ascent) * 0.5f + 10f * density
                canvas.drawRect(0f, mid - half, width.toFloat(), mid + half, paint)
            }
            paint.color = panelHint
            canvas.drawText(text, width / 2f, mid - (fm.ascent + fm.descent) / 2f, paint)
            return
        }
        val first = model.rowAt(offset).coerceAtLeast(0)
        val last = model.rowAt(offset + (gridBottom - gridTop) - 1f).let { if (it < 0) model.rows - 1 else it }
        val save = canvas.save()
        canvas.clipRect(0f, gridTop, width.toFloat(), gridBottom)
        val rtlNow = isRtl()
        val columns = model.columns
        for (r in first..last) {
            val top = model.rowTopOf(r) - offset + gridTop
            val s = sections[model.sectionOfRow(r)]
            if (model.isHeader(r)) {
                if (theme.backdrop != null) {
                    paint.color = theme.stripBackground
                    canvas.drawRect(0f, top, width.toFloat(), top + model.headerHeight, paint)
                }
                paint.typeface = boldFace
                paint.textSize = sp(12f)
                paint.color = panelHint
                paint.textAlign = if (rtlNow) Paint.Align.RIGHT else Paint.Align.LEFT
                paint.getFontMetrics(fm)
                val base = top + model.headerHeight / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(s.title, if (rtlNow) width - 14f * density else 14f * density, base, paint)
                paint.textAlign = Paint.Align.CENTER
                continue
            }
            val firstItem = model.firstItemOfRow(r)
            emojiPaint.getFontMetrics(fm)
            val base = top + model.cellHeight / 2f - (fm.ascent + fm.descent) / 2f
            for (c in 0 until columns) {
                val i = firstItem + c
                if (i >= s.items.size) break
                val col = if (rtlNow) columns - 1 - c else c
                val cx = (col + 0.5f) * cellW
                if (model.sectionOfRow(r) == pressedSection && i == pressedItem) {
                    paint.color = theme.specialKeyFill
                    val inset = 2f * density
                    rect.set(col * cellW + inset, top + inset, (col + 1) * cellW - inset, top + model.cellHeight - inset)
                    canvas.drawRoundRect(rect, 10f * density, 10f * density, paint)
                }
                canvas.drawText(s.items[i].display, cx, base, emojiPaint)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawTabs(canvas: Canvas) {
        paint.color = theme.stripBackground
        canvas.drawRect(0f, 0f, width.toFloat(), gridTop, paint)
        if (tabCount == 0) return
        val cur = currentSection()
        val tabW = width.toFloat() / tabCount
        val rtlNow = isRtl()
        emojiPaint.getFontMetrics(fm)
        val saved = emojiPaint.textSize
        emojiPaint.textSize = barH * 0.5f
        emojiPaint.getFontMetrics(fm)
        val base = barH / 2f - (fm.ascent + fm.descent) / 2f - 1f * density
        for (i in 0 until tabCount) {
            val col = if (rtlNow) tabCount - 1 - i else i
            val cx = (col + 0.5f) * tabW
            emojiPaint.alpha = if (i == cur) 255 else 150
            canvas.drawText(sections[i].tab, cx, base, emojiPaint)
            if (i == cur) {
                paint.color = theme.stripAccentText
                val half = minOf(tabW * 0.3f, 14f * density)
                rect.set(cx - half, barH - 3f * density, cx + half, barH - 0.5f * density)
                canvas.drawRoundRect(rect, 2f * density, 2f * density, paint)
            }
        }
        emojiPaint.alpha = 255
        emojiPaint.textSize = saved
        paint.color = theme.stripDivider
        canvas.drawRect(0f, gridTop - 0.5f * density, width.toFloat(), gridTop, paint)
    }

    private fun drawBottom(canvas: Canvas) {
        paint.color = theme.stripBackground
        canvas.drawRect(0f, gridBottom, width.toFloat(), height.toFloat(), paint)
        val radius = 12f * density
        keyBackground(canvas, abcRect, region == REGION_ABC, theme.specialKeyFill, theme.specialKeyFillPressed, radius)
        keyBackground(canvas, backRect, region == REGION_BACKSPACE, theme.specialKeyFill, theme.specialKeyFillPressed, radius)
        keyBackground(canvas, searchRect, region == REGION_SEARCH, theme.keyFill, theme.keyFillPressed, radius)
        paint.typeface = boldFace
        paint.textSize = sp(15f)
        paint.color = theme.specialKeyText
        paint.getFontMetrics(fm)
        canvas.drawText(abcLabel, abcRect.centerX(), abcRect.centerY() - (fm.ascent + fm.descent) / 2f, paint)
        drawIcon(canvas, backspaceIcon, backRect.centerX(), backRect.centerY(), 11f * density)
        // the search pill: an icon and the word
        paint.typeface = Typeface.DEFAULT
        paint.textSize = sp(14f)
        paint.color = fieldHint
        paint.getFontMetrics(fm)
        val label = searchLabel
        val textW = paint.measureText(label)
        val iconHalf = 9f * density
        val total = iconHalf * 2 + 6f * density + textW
        val avail = searchRect.width() - 12f * density
        val showText = total <= avail
        val startX = if (showText) searchRect.centerX() - total / 2f else searchRect.centerX() - iconHalf
        drawIcon(canvas, searchIcon, startX + iconHalf, searchRect.centerY(), iconHalf)
        if (showText) {
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(label, startX + iconHalf * 2 + 6f * density, searchRect.centerY() - (fm.ascent + fm.descent) / 2f, paint)
            paint.textAlign = Paint.Align.CENTER
        }
    }

    private val abcLabel = context.getString(R.string.emoji_key_abc)
    private val searchLabel = context.getString(R.string.emoji_search_button)

    private fun keyBackground(canvas: Canvas, r: RectF, pressed: Boolean, fill: Int, fillPressed: Int, radius: Float) {
        paint.color = if (pressed) fillPressed else fill
        canvas.drawRoundRect(r, radius, radius, paint)
    }

    private fun drawIcon(canvas: Canvas, d: android.graphics.drawable.Drawable, cx: Float, cy: Float, half: Float) {
        d.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        d.draw(canvas)
    }

    private fun drawTonePopup(canvas: Canvas) {
        val radius = 14f * density
        paint.color = theme.popupFill
        canvas.drawRoundRect(toneRect, radius, radius, paint)
        val saved = emojiPaint.textSize
        emojiPaint.textSize = toneCell * 0.6f
        emojiPaint.getFontMetrics(fm)
        val base = toneRect.centerY() - (fm.ascent + fm.descent) / 2f
        val rtlNow = isRtl()
        for (k in 0 until 6) {
            val col = if (rtlNow) 5 - k else k
            val left = toneRect.left + col * toneCell
            if (k == toneHot) {
                paint.color = theme.popupHighlightFill
                rect.set(left + 2f * density, toneRect.top + 2f * density, left + toneCell - 2f * density, toneRect.bottom - 2f * density)
                canvas.drawRoundRect(rect, radius * 0.7f, radius * 0.7f, paint)
            }
            canvas.drawText(toneTexts[k] ?: continue, left + toneCell / 2f, base, emojiPaint)
        }
        emojiPaint.textSize = saved
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    // ---- touch ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> move(e)
            MotionEvent.ACTION_UP -> up(e)
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun down(e: MotionEvent) {
        cancelTimers()
        scroller.forceFinished(true)
        downX = e.x
        downY = e.y
        lastY = e.y
        dragging = false
        longPressed = false
        repeatCount = 0
        pressedSection = -1
        pressedItem = -1
        region = regionAt(e.x, e.y)
        velocity?.recycle()
        velocity = VelocityTracker.obtain().also { it.addMovement(e) }
        when (region) {
            REGION_GRID -> {
                if (model.cellAt(e.x, e.y - gridTop + offset, gridW, isRtl(), cellOut)) {
                    pressedSection = cellOut[0]
                    pressedItem = cellOut[1]
                    postDelayed(longPress, longPressDelayMs)
                }
            }
            REGION_BACKSPACE -> {
                feedback?.invoke()
                listener?.onBackspace(0)
                postDelayed(repeat, REPEAT_START_MS)
            }
            REGION_ABC, REGION_SEARCH, REGION_TAB -> feedback?.invoke()
        }
        invalidate()
    }

    private fun move(e: MotionEvent) {
        velocity?.addMovement(e)
        if (toneSection >= 0) {
            val hot = toneIndexAt(e.x, e.y)
            if (hot != toneHot) {
                toneHot = hot
                invalidate()
            }
            return
        }
        when (region) {
            REGION_GRID -> {
                if (!dragging && kotlin.math.abs(e.y - downY) > touchSlop) {
                    dragging = true
                    removeCallbacks(longPress)
                    pressedItem = -1
                    pressedSection = -1
                    lastY = e.y
                }
                if (dragging) {
                    offset = (offset - (e.y - lastY)).coerceIn(0f, maxOffset())
                    lastY = e.y
                    invalidate()
                }
            }
            REGION_TAB, REGION_ABC, REGION_SEARCH -> {
                if (regionAt(e.x, e.y) != region || (region == REGION_TAB && tabIndexAt(e.x) != regionIndex)) {
                    region = REGION_NONE
                    invalidate()
                }
            }
        }
    }

    private fun up(e: MotionEvent) {
        velocity?.addMovement(e)
        removeCallbacks(longPress)
        removeCallbacks(repeat)
        val endRegion = region
        if (toneSection >= 0) {
            val hot = toneHot
            val s = sections.getOrNull(toneSection)
            val item = s?.items?.getOrNull(toneItem)
            dismissTones()
            if (hot >= 0 && item != null) listener?.onTone(item, hot - 1)
            finishTouch()
            return
        }
        when (endRegion) {
            REGION_GRID -> {
                if (dragging) {
                    val vt = velocity
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000, maxFling.toFloat())
                        val vy = vt.yVelocity
                        if (kotlin.math.abs(vy) > minFling) {
                            scroller.fling(0, offset.toInt(), 0, (-vy).toInt(), 0, 0, 0, maxOffset().toInt())
                        }
                    }
                } else if (!longPressed && pressedItem >= 0 && model.cellAt(e.x, e.y - gridTop + offset, gridW, isRtl(), cellOut) &&
                    cellOut[0] == pressedSection && cellOut[1] == pressedItem
                ) {
                    val s = sections[pressedSection]
                    val item = s.items[pressedItem]
                    feedback?.invoke()
                    listener?.onEmoji(item, s)
                }
            }
            REGION_TAB -> if (tabIndexAt(e.x) == regionIndex) scrollToSection(regionIndex)
            REGION_ABC -> if (abcRect.contains(e.x, e.y)) listener?.onClose()
            REGION_SEARCH -> if (searchRect.contains(e.x, e.y)) listener?.onSearch()
        }
        finishTouch()
    }

    private fun cancel() {
        cancelTimers()
        dismissTones()
        finishTouch()
    }

    private fun finishTouch() {
        pressedSection = -1
        pressedItem = -1
        region = REGION_NONE
        dragging = false
        velocity?.recycle()
        velocity = null
        invalidate()
    }

    private fun cancelTimers() {
        removeCallbacks(longPress)
        removeCallbacks(repeat)
    }

    private fun onLongPress() {
        if (pressedSection < 0 || region != REGION_GRID || dragging) return
        val s = sections.getOrNull(pressedSection) ?: return
        val item = s.items.getOrNull(pressedItem) ?: return
        if (s.isRecents) {
            longPressed = true
            longPressFeedback?.invoke()
            pressedSection = -1
            pressedItem = -1
            listener?.onRemoveRecent(item)
            announceForAccessibility(context.getString(R.string.emoji_removed_recent))
            invalidate()
            return
        }
        val entry = item.entry ?: return
        if (entry.tones == null || !tonesAvailable(entry)) return
        longPressed = true
        longPressFeedback?.invoke()
        openTones(pressedSection, pressedItem, entry)
    }

    private fun openTones(sectionIndex: Int, itemIndex: Int, entry: EmojiEntry) {
        toneSection = sectionIndex
        toneItem = itemIndex
        toneHot = -1
        toneTexts[0] = entry.text
        for (t in 0 until 5) toneTexts[t + 1] = toneText(entry, t)
        // where the pressed cell is on the screen
        val rowIndex = rowOfItem(sectionIndex, itemIndex)
        val colRaw = itemIndex % model.columns
        val col = if (isRtl()) model.columns - 1 - colRaw else colRaw
        val cellTop = model.rowTopOf(rowIndex) - offset + gridTop
        val cx = (col + 0.5f) * cellW
        toneCell = minOf(maxOf(cellW, 40f * density), width / 6f)
        val w = toneCell * 6
        val h = toneCell * 1.1f
        var left = cx - w / 2f
        left = left.coerceIn(0f, width - w)
        var top = cellTop - h - 2f * density
        if (top < 0f) top = cellTop + model.cellHeight + 2f * density
        toneRect.set(left, top, left + w, top + h)
        invalidate()
    }

    private fun rowOfItem(sectionIndex: Int, itemIndex: Int): Int {
        // the row whose first item is the largest multiple of the column count not above the item
        val y = model.sectionTop(sectionIndex) + model.headerHeight + (itemIndex / model.columns) * model.cellHeight + 1f
        return model.rowAt(y)
    }

    private fun dismissTones() {
        if (toneSection < 0) return
        toneSection = -1
        toneItem = -1
        toneHot = -1
        invalidate()
    }

    private fun toneIndexAt(x: Float, y: Float): Int {
        if (y < toneRect.top - toneCell * 0.5f || y > toneRect.bottom + toneCell * 2f) return -1
        if (x < toneRect.left || x >= toneRect.right) return -1
        val col = ((x - toneRect.left) / toneCell).toInt().coerceIn(0, 5)
        return if (isRtl()) 5 - col else col
    }

    private fun regionAt(x: Float, y: Float): Int {
        regionIndex = -1
        return when {
            y < gridTop -> {
                regionIndex = tabIndexAt(x)
                if (regionIndex >= 0) REGION_TAB else REGION_NONE
            }
            y >= gridBottom -> when {
                abcRect.contains(x, y) -> REGION_ABC
                backRect.contains(x, y) -> REGION_BACKSPACE
                searchRect.contains(x, y) -> REGION_SEARCH
                else -> REGION_NONE
            }
            else -> REGION_GRID
        }
    }

    private fun tabIndexAt(x: Float): Int {
        if (tabCount == 0 || x < 0f || x >= width) return -1
        val col = (x / (width.toFloat() / tabCount)).toInt().coerceIn(0, tabCount - 1)
        return if (isRtl()) tabCount - 1 - col else col
    }

    override fun onDetachedFromWindow() {
        cancelTimers()
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean = super.performClick()

    // ---- accessibility ----

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private fun itemDescription(item: EmojiItem): String {
        val entry = item.entry ?: return item.display
        if (item.tone in 0..4) {
            return context.getString(R.string.emoji_with_tone, entry.name.ifEmpty { item.display }, context.getString(TONE_NAMES[item.tone]))
        }
        return entry.name.ifEmpty { item.display }
    }

    private inner class Access : ExploreByTouchHelper(this@EmojiPanelView) {
        private fun gridId(section: Int, item: Int) = ID_CELLS + section * SECTION_SPAN + item

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            return when (val r = regionAt(x, y)) {
                REGION_TAB -> ID_TABS + regionIndex
                REGION_ABC -> ID_ABC
                REGION_SEARCH -> ID_SEARCH
                REGION_BACKSPACE -> ID_BACKSPACE
                REGION_GRID -> if (model.cellAt(x, y - gridTop + offset, gridW, isRtl(), cellOut)) gridId(cellOut[0], cellOut[1]) else INVALID_ID
                else -> if (r == REGION_NONE) INVALID_ID else INVALID_ID
            }
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            for (i in 0 until tabCount) ids += ID_TABS + i
            if (model.rows > 0) {
                val first = model.rowAt(offset).coerceAtLeast(0)
                val last = model.rowAt(offset + (gridBottom - gridTop) - 1f).let { if (it < 0) model.rows - 1 else it }
                for (r in first..last) {
                    if (model.isHeader(r)) continue
                    val si = model.sectionOfRow(r)
                    val s = sections[si]
                    val from = model.firstItemOfRow(r)
                    for (i in from until minOf(from + model.columns, s.items.size)) ids += gridId(si, i)
                }
            }
            ids += ID_ABC
            ids += ID_SEARCH
            ids += ID_BACKSPACE
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val r = Rect()
            node.className = "android.widget.Button"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.isClickable = true
            when {
                id >= ID_CELLS -> {
                    val section = (id - ID_CELLS) / SECTION_SPAN
                    val i = (id - ID_CELLS) % SECTION_SPAN
                    val s = sections.getOrNull(section)
                    val item = s?.items?.getOrNull(i)
                    if (s == null || item == null) {
                        node.contentDescription = ""
                        node.setBoundsInParent(r)
                        return
                    }
                    node.contentDescription = itemDescription(item)
                    cellBounds(section, i, r)
                    if (s.isRecents) {
                        node.addAction(AccessibilityActionCompat(ACTION_REMOVE, context.getString(R.string.emoji_remove_recent)))
                    } else if (item.entry?.tones != null && tonesAvailable(item.entry)) {
                        node.addAction(AccessibilityActionCompat(ACTION_TONES[0], context.getString(R.string.emoji_tone_default)))
                        for (t in 0 until 5) {
                            node.addAction(
                                AccessibilityActionCompat(
                                    ACTION_TONES[t + 1],
                                    context.getString(R.string.emoji_tone_action, context.getString(TONE_NAMES[t])),
                                ),
                            )
                        }
                    }
                }
                id >= ID_TABS && id < ID_TABS + 100 -> {
                    val i = id - ID_TABS
                    node.contentDescription = tabLabels.getOrNull(i) ?: ""
                    val tabW = width / maxOf(tabCount, 1)
                    val col = if (isRtl()) tabCount - 1 - i else i
                    r.set(col * tabW, 0, (col + 1) * tabW, gridTop.toInt())
                    node.isSelected = i == currentSection()
                }
                id == ID_ABC -> {
                    node.contentDescription = context.getString(R.string.emoji_back_to_letters)
                    abcRect.roundOut(r)
                }
                id == ID_SEARCH -> {
                    node.contentDescription = context.getString(R.string.emoji_search_button)
                    searchRect.roundOut(r)
                }
                id == ID_BACKSPACE -> {
                    node.contentDescription = context.getString(R.string.emoji_delete)
                    backRect.roundOut(r)
                }
            }
            node.setBoundsInParent(r)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            when {
                id >= ID_CELLS -> {
                    val section = (id - ID_CELLS) / SECTION_SPAN
                    val i = (id - ID_CELLS) % SECTION_SPAN
                    val s = sections.getOrNull(section) ?: return false
                    val item = s.items.getOrNull(i) ?: return false
                    return when {
                        action == AccessibilityNodeInfoCompat.ACTION_CLICK -> { listener?.onEmoji(item, s); true }
                        action == ACTION_REMOVE -> { listener?.onRemoveRecent(item); true }
                        ACTION_TONES.contains(action) -> { listener?.onTone(item, ACTION_TONES.indexOf(action) - 1); true }
                        else -> false
                    }
                }
                id >= ID_TABS && id < ID_TABS + 100 -> {
                    if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                    scrollToSection(id - ID_TABS, animate = false)
                    a11y.invalidateRoot()
                    return true
                }
                action != AccessibilityNodeInfoCompat.ACTION_CLICK -> return false
                id == ID_ABC -> listener?.onClose()
                id == ID_SEARCH -> listener?.onSearch()
                id == ID_BACKSPACE -> listener?.onBackspace(0)
                else -> return false
            }
            return true
        }

        private fun cellBounds(section: Int, item: Int, out: Rect) {
            val row = rowOfItem(section, item)
            val colRaw = item % model.columns
            val col = if (isRtl()) model.columns - 1 - colRaw else colRaw
            val top = model.rowTopOf(row) - offset + gridTop
            out.set((col * cellW).toInt(), top.toInt(), ((col + 1) * cellW).toInt(), (top + model.cellHeight).toInt())
        }
    }

    companion object {
        private const val REGION_NONE = 0
        private const val REGION_TAB = 1
        private const val REGION_GRID = 2
        private const val REGION_ABC = 3
        private const val REGION_SEARCH = 4
        private const val REGION_BACKSPACE = 5

        private const val ID_TABS = 0
        private const val ID_ABC = 200
        private const val ID_SEARCH = 201
        private const val ID_BACKSPACE = 202
        private const val ID_CELLS = 1000
        private const val SECTION_SPAN = 4096
        private val ACTION_REMOVE = R.id.emoji_action_remove
        private val ACTION_TONES = intArrayOf(
            R.id.emoji_action_tone_0, R.id.emoji_action_tone_1, R.id.emoji_action_tone_2,
            R.id.emoji_action_tone_3, R.id.emoji_action_tone_4, R.id.emoji_action_tone_5,
        )

        private val TONE_NAMES = intArrayOf(R.string.emoji_tone_0, R.string.emoji_tone_1, R.string.emoji_tone_2, R.string.emoji_tone_3, R.string.emoji_tone_4)

        private const val CELL_DP = 46f
        private const val MIN_COLUMNS = 6
        private const val MAX_COLUMNS = 14
        private const val HEADER_DP = 28f
        private const val MIN_HEIGHT_DP = 200f
        private const val SCROLL_MS = 260
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_MS = 50L
    }
}
