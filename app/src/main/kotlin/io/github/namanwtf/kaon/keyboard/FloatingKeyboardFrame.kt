package io.github.namanwtf.kaon.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The floating keyboard (docs/BIG_SCREENS.md, "Floating keyboard"): the input view while it floats. It fills the keyboard's
 * window, which then covers the whole screen, and holds one [panel] somewhere in it: a [bar] (dock button, drag handle,
 * resize handle) over the keyboard's usual column (the suggestion strip, the keys, the emoji and editing panels). The rest
 * of the window is empty, and the keyboard service tells Android that only the panel takes touches
 * ([panelBounds], `onComputeInsets`), so a tap beside it reaches the app.
 *
 * The panel is placed from a [FloatPlace]: shares of the room it leaves inside the usable area (the window less the system
 * bars and cutouts, [setSafeInsets]), so it is on screen whatever the window's size. A drag of the handle moves it (the panel
 * is only offset while the finger moves), a drag of the resize handle changes its width and the keys' height with the corner
 * opposite the handle kept still (the lower left one; the lower right one in a right-to-left bar, whose resize handle is on
 * the left); both stop at the edges. Only the end of a gesture that changed something is reported for keeping
 * ([Listener.onPlaceChanged]); nothing runs between touches.
 */
@SuppressLint("ViewConstructor")
class FloatingKeyboardFrame(context: Context) : FrameLayout(context) {

    interface Listener {
        /** A move or resize ended (or TalkBack moved or resized the panel): [place] is the new place, to be kept. */
        fun onPlaceChanged(place: FloatPlace)

        /** The keys' height changed during a resize: the keyboard view takes it at once. */
        fun onHeightPercent(percent: Int)

        /** The dock button was pressed (or TalkBack's action used): back to the docked keyboard. */
        fun onDock()

        /** How tall the keys are now, in pixels (a resize scales the height from it). */
        fun keysHeightPx(): Int
    }

    var listener: Listener? = null

    /** The orientation whose place this is (kept by the service, one place per orientation). */
    var landscape = false

    /** The user's own (docked) key height: a place never set starts at a share of it ([FloatingKeyboard.defaultPlace]). */
    var keyHeightPercent = 100
        set(value) {
            if (field != value) {
                field = value
                if (kept == null) requestLayout()
            }
        }

    /** Where the panel is; null: the default place for this orientation ([FloatingKeyboard.defaultPlace]). */
    var place: FloatPlace?
        get() = kept
        set(value) {
            val v = value?.clamped()
            if (kept != v) {
                kept = v
                requestLayout()
            }
        }
    private var kept: FloatPlace? = null

    /** The panel: the [bar] over the keyboard's column. */
    val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // previews and popups of the top row rise into the strip and the bar
        clipChildren = false
        clipToPadding = false
    }

    val bar = FloatingHandleBar(context, this)

    private val density = resources.displayMetrics.density

    // the system bars and cutouts: the panel stays inside them
    private val safe = Rect()

    // while moving: the panel is only offset (no measure, no new place) until the finger lifts
    private var moving = false
    private var moveStartLeft = 0
    private var moveStartTop = 0
    private var dragLeft = 0
    private var dragTop = 0

    // while resizing: the corner opposite the handle stays where it was (the lower left one; the lower right one when the
    // bar is mirrored, right to left, and the handle is on the left)
    private var anchored = false
    private var resizeRtl = false
    private var resized = false
    private var resizeEnding = false
    private var resizeStart: FloatPlace? = null
    private var resizeStartWidth = 0
    private var resizeStartKeys = 0
    private var anchorLeft = 0
    private var anchorRight = 0
    private var anchorBottom = 0

    init {
        clipChildren = false
        clipToPadding = false
        panel.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (BAR_HEIGHT_DP * density).roundToInt()))
        addView(panel, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.elevation = PANEL_ELEVATION_DP * density
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            setSafeInsets(b.left, b.top, b.right, b.bottom)
            insets
        }
        // a frame put in the window after the system handed out its insets (after dark mode switched on, say) gets none until
        // it asks for them
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = ViewCompat.requestApplyInsets(v)
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
    }

    /** Puts the keyboard's column (strip, keys, panels) under the bar. */
    fun attachColumn(column: View) {
        if (column.parent === panel) return
        (column.parent as? ViewGroup)?.removeView(column)
        panel.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Takes the column out again (to dock it). */
    fun detachColumn(column: View) {
        if (column.parent === panel) panel.removeView(column)
    }

    /** The system bars and cutouts at the window's edges, in pixels: the panel is kept inside them. */
    fun setSafeInsets(left: Int, top: Int, right: Int, bottom: Int) {
        if (safe.left == left && safe.top == top && safe.right == right && safe.bottom == bottom) return
        safe.set(left, top, right, bottom)
        requestLayout()
    }

    fun setTheme(t: KeyboardTheme) = bar.setTheme(t)

    /** The panel's rectangle in this view's coordinates: the only part of the window that takes touches. */
    fun panelBounds(out: Rect) {
        out.set(panel.left, panel.top, panel.right, panel.bottom)
    }

    /** The usable area in this view's coordinates (for tests). */
    fun usableArea(out: Rect) {
        out.set(safe.left, safe.top, width - safe.right, height - safe.bottom)
    }

    /** The place in use: the kept one, or the default for this orientation in an area [areaWidthDp] wide. */
    fun placeNow(areaWidthDp: Float = areaWidth() / density): FloatPlace =
        place ?: FloatingKeyboard.defaultPlace(landscape, areaWidthDp, keyHeightPercent)

    private fun areaWidth() = (width - safe.left - safe.right).coerceAtLeast(0)
    private fun areaHeight() = (height - safe.top - safe.bottom).coerceAtLeast(0)
    private fun maxLeft(pw: Int) = maxOf(safe.left, safe.left + areaWidth() - pw)
    private fun maxTop(ph: Int) = maxOf(safe.top, safe.top + areaHeight() - ph)

    /** The bar is laid out right to left: the resize handle is then on the left. */
    private fun barRtl() = bar.layoutDirection == View.LAYOUT_DIRECTION_RTL

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // the whole window: the panel can be anywhere in it
        val w = MeasureSpec.getSize(widthMeasureSpec).takeIf { MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED } ?: resources.displayMetrics.widthPixels
        val h = MeasureSpec.getSize(heightMeasureSpec).takeIf { MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED } ?: resources.displayMetrics.heightPixels
        setMeasuredDimension(w, h)
        val areaW = (w - safe.left - safe.right).coerceAtLeast(0)
        val p = placeNow(areaW / density)
        val pw = (FloatingKeyboard.panelWidthDp(p, areaW / density) * density).roundToInt().coerceAtMost(areaW)
        panel.measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val areaW = areaWidth()
        val areaH = areaHeight()
        val pw = panel.measuredWidth
        val ph = panel.measuredHeight
        val left: Int
        val top: Int
        if (moving) {
            // a layout in the middle of a drag (the strip changed, say) keeps the panel under the finger
            left = dragLeft.coerceIn(safe.left, maxLeft(pw))
            top = dragTop.coerceIn(safe.top, maxTop(ph))
        } else if (anchored && resized) {
            // a resize keeps the corner opposite the handle where it was, as far as the area allows
            left = (if (resizeRtl) anchorRight - pw else anchorLeft).coerceIn(safe.left, maxLeft(pw))
            top = (anchorBottom - ph).coerceIn(safe.top, maxTop(ph))
            // where the panel now is, without asking for another layout
            val p = placeNow(areaW / density)
            kept = p.copy(
                x = FloatingKeyboard.shareAt(left, safe.left, areaW, pw, p.x),
                y = FloatingKeyboard.shareAt(top, safe.top, areaH, ph, p.y),
            ).clamped()
        } else {
            val p = placeNow(areaW / density)
            left = FloatingKeyboard.start(p.x, safe.left, areaW, pw)
            top = FloatingKeyboard.start(p.y, safe.top, areaH, ph)
        }
        panel.layout(left, top, left + pw, top + ph)
        if (resizeEnding) {
            resizeEnding = false
            anchored = false
            val now = placeNow()
            if (now != resizeStart) listener?.onPlaceChanged(now)
            resizeStart = null
        }
    }

    // ---- moving ----

    internal fun beginMove() {
        moving = true
        moveStartLeft = panel.left
        moveStartTop = panel.top
        dragLeft = moveStartLeft
        dragTop = moveStartTop
    }

    /**
     * The handle was dragged [dx], [dy] pixels from where the drag began: the panel is offset there, as far as the edges of
     * the usable area allow. Nothing is measured or allocated; the place is worked out when the finger lifts ([endMove]).
     */
    internal fun moveBy(dx: Float, dy: Float) {
        if (!moving) return
        dragLeft = (moveStartLeft + dx.roundToInt()).coerceIn(safe.left, maxLeft(panel.width))
        dragTop = (moveStartTop + dy.roundToInt()).coerceIn(safe.top, maxTop(panel.height))
        if (dragLeft != panel.left) panel.offsetLeftAndRight(dragLeft - panel.left)
        if (dragTop != panel.top) panel.offsetTopAndBottom(dragTop - panel.top)
    }

    /** The finger lifted: the new place is kept, unless the panel did not move (a tap keeps nothing). */
    internal fun endMove() {
        if (!moving) return
        moving = false
        if (panel.left == moveStartLeft && panel.top == moveStartTop) return
        val p = placeNow()
        val now = p.copy(
            x = FloatingKeyboard.shareAt(panel.left, safe.left, areaWidth(), panel.width, p.x),
            y = FloatingKeyboard.shareAt(panel.top, safe.top, areaHeight(), panel.height, p.y),
        ).clamped()
        kept = now
        listener?.onPlaceChanged(now)
        // one layout at the end of the gesture (the panel keeps its size: nothing is measured again), so that everything
        // that follows the layout, the touchable area included, has the new place
        requestLayout()
    }

    // ---- resizing ----

    internal fun beginResize() {
        resizeStart = placeNow()
        resizeStartWidth = panel.width
        resizeStartKeys = listener?.keysHeightPx() ?: 0
        resizeRtl = barRtl()
        anchored = true
        resized = false
        resizeEnding = false
        anchorLeft = panel.left
        anchorRight = panel.right
        anchorBottom = panel.bottom
    }

    /**
     * The resize handle was dragged [dx], [dy] pixels: away from the panel is wider (right, or left when the bar is right to
     * left and the handle on the left), up is taller.
     */
    internal fun resizeBy(dx: Float, dy: Float) {
        val start = resizeStart ?: return
        if (!anchored) return
        val grow = (if (resizeRtl) -dx else dx).roundToInt()
        val areaDp = areaWidth() / density
        val widthDp = if (grow == 0) start.widthDp else ((resizeStartWidth + grow) / density).coerceIn(FloatingKeyboard.MIN_WIDTH_DP, maxOf(areaDp, FloatingKeyboard.MIN_WIDTH_DP))
        val percent = if (dy.roundToInt() == 0) start.heightPercent else FloatingKeyboard.heightPercentFor(start.heightPercent, resizeStartKeys, resizeStartKeys - dy.roundToInt())
        val p = placeNow()
        if (widthDp == p.widthDp && percent == p.heightPercent) return
        if (percent != p.heightPercent) listener?.onHeightPercent(percent)
        resized = true
        place = p.copy(widthDp = widthDp, heightPercent = percent)
    }

    internal fun endResize() {
        if (!anchored) return
        if (!resized) {
            // a tap on the handle: nothing changed, nothing kept
            anchored = false
            resizeStart = null
            return
        }
        // the place is final once the panel has its last size: kept after the next layout
        resizeEnding = true
        requestLayout()
    }

    // ---- TalkBack's actions ----

    /**
     * Moves the panel by [dx], [dy] steps ([FloatingKeyboard.MOVE_STEP] of the room), keeps the place and says where it is.
     * Returns false, and says so, when it cannot move that way (at the edge, or as large as the area that way).
     */
    fun nudge(dx: Int, dy: Int): Boolean {
        val p = placeNow()
        val x = (p.x + dx * FloatingKeyboard.MOVE_STEP).coerceIn(0f, 1f)
        val y = (p.y + dy * FloatingKeyboard.MOVE_STEP).coerceIn(0f, 1f)
        val areaW = areaWidth()
        val areaH = areaHeight()
        val moved = FloatingKeyboard.start(x, safe.left, areaW, panel.width) != FloatingKeyboard.start(p.x, safe.left, areaW, panel.width) ||
            FloatingKeyboard.start(y, safe.top, areaH, panel.height) != FloatingKeyboard.start(p.y, safe.top, areaH, panel.height)
        if (!moved) {
            bar.announceForAccessibility(context.getString(R.string.float_cannot_move))
            return false
        }
        place = p.copy(x = x, y = y)
        listener?.onPlaceChanged(placeNow())
        bar.announceForAccessibility(context.getString(R.string.float_moved, (x * 100).roundToInt(), (y * 100).roundToInt()))
        return true
    }

    /**
     * Makes the panel [dw] steps wider and the keys [dh] steps taller (negative: narrower, lower), keeps the place and says the
     * new size. Returns false, and says so, when it is already as large or as small as it can be that way.
     */
    fun grow(dw: Int, dh: Int): Boolean {
        val p = placeNow()
        val areaDp = areaWidth() / density
        val shown = FloatingKeyboard.panelWidthDp(p, areaDp)
        val width = (shown + dw * FloatingKeyboard.WIDTH_STEP_DP).coerceIn(FloatingKeyboard.MIN_WIDTH_DP, maxOf(areaDp, FloatingKeyboard.MIN_WIDTH_DP))
        val percent = (p.heightPercent + dh * FloatingKeyboard.HEIGHT_STEP_PERCENT).coerceIn(FloatingKeyboard.MIN_HEIGHT_PERCENT, FloatingKeyboard.MAX_HEIGHT_PERCENT)
        val widthChanges = dw != 0 && width != shown
        if (!widthChanges && percent == p.heightPercent) {
            bar.announceForAccessibility(context.getString(R.string.float_cannot_resize))
            return false
        }
        if (percent != p.heightPercent) listener?.onHeightPercent(percent)
        place = p.copy(widthDp = if (widthChanges) width else p.widthDp, heightPercent = percent)
        listener?.onPlaceChanged(placeNow())
        val nowWidth = FloatingKeyboard.panelWidthDp(placeNow(), areaDp)
        bar.announceForAccessibility(context.getString(R.string.float_resized, nowWidth.roundToInt(), percent))
        return true
    }

    internal fun dock() {
        listener?.onDock()
    }

    companion object {
        const val BAR_HEIGHT_DP = 32f
        const val PANEL_ELEVATION_DP = 6f
    }
}

/** One finger dragging a handle of the bar ([FloatingHandleBar]): plain numbers, so a move event allocates nothing. */
internal interface DragTarget {
    fun begin()
    fun drag(dx: Float, dy: Float)
    fun end()
}

/**
 * The bar on top of the floating keyboard: the dock button on the left, the drag handle in the middle (drag it to move the
 * keyboard) and the resize handle on the right (drag it to change the width and the keys' height). Each is a view of its own
 * with a description and TalkBack actions, so the keyboard can be moved, resized and docked without dragging.
 */
@SuppressLint("ViewConstructor")
class FloatingHandleBar(context: Context, private val frame: FloatingKeyboardFrame) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    val dock = ImageView(context).apply {
        setImageResource(R.drawable.ic_float_dock)
        contentDescription = context.getString(R.string.float_dock)
        scaleType = ImageView.ScaleType.CENTER
        isClickable = true
        isFocusable = true
        setOnClickListener { frame.dock() }
    }

    val grip = GripView(context).apply {
        contentDescription = context.getString(R.string.float_move)
        isFocusable = true
    }

    val resize = ImageView(context).apply {
        setImageResource(R.drawable.ic_float_resize)
        contentDescription = context.getString(R.string.float_resize)
        scaleType = ImageView.ScaleType.CENTER
        isFocusable = true
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val button = (BUTTON_WIDTH_DP * density).roundToInt()
        addView(dock, LayoutParams(button, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(grip, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(resize, LayoutParams(button, ViewGroup.LayoutParams.MATCH_PARENT))
        grip.setOnTouchListener(Drag(object : DragTarget {
            override fun begin() = frame.beginMove()
            override fun drag(dx: Float, dy: Float) = frame.moveBy(dx, dy)
            override fun end() = frame.endMove()
        }))
        resize.setOnTouchListener(Drag(object : DragTarget {
            override fun begin() = frame.beginResize()
            override fun drag(dx: Float, dy: Float) = frame.resizeBy(dx, dy)
            override fun end() = frame.endResize()
        }))
        // TalkBack: move, resize and dock with actions instead of drags; an action that can do nothing says so and fails
        ViewCompat.addAccessibilityAction(grip, context.getString(R.string.float_move_up)) { _, _ -> frame.nudge(0, -1) }
        ViewCompat.addAccessibilityAction(grip, context.getString(R.string.float_move_down)) { _, _ -> frame.nudge(0, 1) }
        ViewCompat.addAccessibilityAction(grip, context.getString(R.string.float_move_left)) { _, _ -> frame.nudge(-1, 0) }
        ViewCompat.addAccessibilityAction(grip, context.getString(R.string.float_move_right)) { _, _ -> frame.nudge(1, 0) }
        ViewCompat.addAccessibilityAction(grip, context.getString(R.string.float_dock)) { _, _ -> frame.dock(); true }
        ViewCompat.addAccessibilityAction(resize, context.getString(R.string.float_wider)) { _, _ -> frame.grow(1, 0) }
        ViewCompat.addAccessibilityAction(resize, context.getString(R.string.float_narrower)) { _, _ -> frame.grow(-1, 0) }
        ViewCompat.addAccessibilityAction(resize, context.getString(R.string.float_taller)) { _, _ -> frame.grow(0, 1) }
        ViewCompat.addAccessibilityAction(resize, context.getString(R.string.float_shorter)) { _, _ -> frame.grow(0, -1) }
        ViewCompat.addAccessibilityAction(resize, context.getString(R.string.float_dock)) { _, _ -> frame.dock(); true }
    }

    private var tinted: Int? = null

    fun setTheme(t: KeyboardTheme) {
        // called on every frame of a theme's fade: nothing is made again while the colour stays
        if (tinted == t.stripText) return
        tinted = t.stripText
        val tint = ColorStateList.valueOf(t.stripText)
        dock.imageTintList = tint
        resize.imageTintList = tint
        grip.color = t.stripText
    }

    /** A drag of one finger, in screen pixels from where it went down (the view moves under the finger as it drags). */
    private inner class Drag(private val target: DragTarget) : OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var active = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    active = true
                    v.isPressed = true
                    target.begin()
                }
                MotionEvent.ACTION_MOVE -> if (active) target.drag(e.rawX - downX, e.rawY - downY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (active) {
                    active = false
                    v.isPressed = false
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (e.actionMasked == MotionEvent.ACTION_UP && (abs(dx) > 0f || abs(dy) > 0f)) target.drag(dx, dy)
                    target.end()
                    if (e.actionMasked == MotionEvent.ACTION_UP && abs(dx) < slop && abs(dy) < slop) v.performClick()
                }
            }
            return true
        }
    }

    companion object {
        const val BUTTON_WIDTH_DP = 48f
    }
}

/** The drag handle's picture: a short rounded line in the middle of the bar. */
class GripView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    var color: Int = 0xFF888888.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = GRIP_WIDTH_DP * density
        val h = GRIP_HEIGHT_DP * density
        val cx = width / 2f
        val cy = height / 2f
        paint.color = (color and 0x00FFFFFF) or (GRIP_ALPHA shl 24)
        canvas.drawRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, h / 2f, h / 2f, paint)
    }

    companion object {
        const val GRIP_WIDTH_DP = 40f
        const val GRIP_HEIGHT_DP = 4f
        const val GRIP_ALPHA = 0x99
    }
}
