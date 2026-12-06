package io.github.namanwtf.kaon.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.ViewConfiguration
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.DictationPhase
import io.github.namanwtf.kaon.dictation.DictationProblem
import io.github.namanwtf.kaon.gesture.FlickCase
import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.gesture.FlickHintFader
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.EnterAction
import io.github.namanwtf.kaon.ime.EnterKind
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/** One-handed mode: the keys use [KeyboardMetrics.ONE_HANDED_WIDTH] of the width, on the given side. */
enum class OneHandedMode { OFF, LEFT, RIGHT }

/**
 * The keyboard, drawn on a canvas: no child views. Draws the rows of a [KeyboardLayout], tracks every finger on its own
 * (rolling typing works), shows key previews and long-press popups, animates presses and theme changes.
 *
 * Touch and draw paths do not allocate: geometry, paints, rectangles and per-pointer state are created up front, labels
 * are precomputed in [KeyDef], and only the rectangles that changed are invalidated.
 *
 * The suggestion strip sits above this view in the same window; this view is added with `clipChildren = false` on its
 * parent so previews and popups of the top row can rise into the strip.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context) : View(context) {

    var listener: KeyboardListener? = null

    /** Gesture plug-in; the default only taps. */
    var touchInterpreter: TouchInterpreter = TapOnlyInterpreter

    /** Receives what [touchInterpreter] recognises. */
    var gestureHost: GestureHost = NoGestures

    /** Swipe typing plug-in; null = none. */
    var swipeHost: SwipeTypingHost? = null
        set(value) {
            field = value
            value?.let { publishLetterKeys() }
        }

    val feedback = KeyFeedback(context)

    /** Called with every theme the view applies, including each step of a fade (the suggestion strip follows along). */
    var themeObserver: ((KeyboardTheme) -> Unit)? = null

    // ---- settings ----

    var keyPreviewEnabled = true
    var longPressDelayMs = 350L

    var heightPercent = 100
        set(value) {
            if (field != value) {
                field = value
                needsRelayout = true
                requestLayout()
            }
        }

    var oneHanded = OneHandedMode.OFF
        set(value) {
            if (field != value) {
                field = value
                cancelAllPointers()
                needsRelayout = true
                requestLayout()
                invalidate()
            }
        }

    /** Text on the space bar (usually the language name); empty for none. */
    var spaceLabel: String = ""
        set(value) {
            field = value
            invalidateSpaceKey()
        }

    // ---- state ----

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var layout: KeyboardLayout? = null
    private val geometry = KeyboardGeometry()
    private val shift = ShiftStateMachine()
    private var fieldCapsLock = false
    private var enterAction: EnterAction = EnterAction.NEWLINE

    val shiftState: ShiftState get() = shift.state

    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    private var themeFrom: KeyboardTheme = theme
    private var themeTo: KeyboardTheme = theme
    private val themeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 220L
        interpolator = DecelerateInterpolator()
        addUpdateListener { applyTheme(KeyboardTheme.blend(themeFrom, themeTo, it.animatedFraction)) }
    }

    // per key, sized to the layout
    private var pressCount = IntArray(0)
    private var pressLevel = FloatArray(0)
    private var roleOf = ByteArray(0)
    private var sizeLower = FloatArray(0)
    private var sizeUpper = FloatArray(0)

    // flick-up hints: what a flick inserts (wanted), what is drawn (shown, in both cases, fitted to the key) and its fade
    private var flickWords: List<FlickWord> = emptyList()
    private val flickFader = FlickHintFader()
    private var flickShownLower = arrayOfNulls<String>(0)
    private var flickShownUpper = arrayOfNulls<String>(0)

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val flickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fm = Paint.FontMetrics()
    private val clip = Rect()
    private val dirty = Rect()

    private var typeface: Typeface = Typeface.DEFAULT
    private var cornerRadius = 0f
    private var hGap = 0f
    private var vGap = 0f
    private var padH = 0f
    private var padTop = 0f
    private var padBottom = 0f
    private var rowHeight = 0f
    private var hysteresis = 0f
    private var swipeSlop = 0f

    /** Finger travel (px) that ends a pending long press: the finger is going somewhere, not holding the key. */
    private var longPressSlop = 0f
    private var baseTextSize = 0f
    private var laidOutWidth = -1
    private var needsRelayout = true
    private var sideLeft = 0f
    private var sideRight = 0f

    private val icons = Icons(context)

    private class Icons(private val context: Context) {
        private fun load(id: Int): Drawable = ContextCompat.getDrawable(context, id)!!.mutate()
        val shift = load(R.drawable.ic_key_shift)
        val shiftFilled = load(R.drawable.ic_key_shift_filled)
        val capsLock = load(R.drawable.ic_key_caps_lock)
        val backspace = load(R.drawable.ic_key_backspace)
        val globe = load(R.drawable.ic_key_globe)
        val enter = load(R.drawable.ic_key_enter)
        val go = load(R.drawable.ic_key_go)
        val search = load(R.drawable.ic_key_search)
        val send = load(R.drawable.ic_key_send)
        val next = load(R.drawable.ic_key_next)
        val previous = load(R.drawable.ic_key_previous)
        val done = load(R.drawable.ic_key_done)
        val exit = load(R.drawable.ic_key_one_handed_exit)

        /** Tinted per state by the mic key itself (see [micTint]). */
        val mic = load(R.drawable.ic_key_mic)
        val special = listOf(shift, shiftFilled, backspace, globe, exit)
        val accent = listOf(enter, go, search, send, next, previous, done)
        val onAccent = listOf(capsLock)
    }

    // ---- pointers ----

    private val trackers = Array(MAX_POINTERS) { Tracker(it) }
    private var activePointers = 0

    private inner class Tracker(val slot: Int) {
        var active = false
        var pointerId = -1
        var keyIndex = -1
        var key: KeyDef? = null
        var downKeyIndex = -1
        var downKey: KeyDef? = null
        var pressedIndex = -1
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        var claimed = false
        var swipeCandidate = false
        var swiping = false

        /** The swipe was abandoned after it started (a second finger came down): lifting this finger types nothing. */
        var dropOnUp = false
        var longPressFired = false

        /** Where the key under this pointer was pressed (down, or the slide onto a neighbour); the long press is measured from here. */
        var pressX = 0f
        var pressY = 0f
        var longPressArmed = false
        var repeatCount = 0
        var onSideButton = false
        var popupOpen = false
        var popupSel = 0
        var popupItems: List<String> = emptyList()
        val popup = PopupGeometry()
        var previewShown = false
        var pl = 0f
        var pt = 0f
        var pr = 0f
        var pb = 0f
        var lastX = 0f
        var lastY = 0f
        val longPress = Runnable { onLongPress(this) }
        val repeat = Runnable { onRepeat(this) }
    }

    private val sample = TouchSample()

    // ---- dictation: the mic key and its animation ----

    private var micPhase = DictationPhase.IDLE
    private var micProblem: DictationProblem? = null
    private var micKeyIndex = -1
    private var micLevelTarget = 0f
    private var micLevelShown = 0f
    private var micTintApplied = 0
    private var lastMicFrameMs = 0L
    private val micArc = RectF()

    /** Frames the mic key's animation has drawn so far; tests check that it runs while listening and stops after. */
    internal var micFrames = 0
        private set

    private val animateFrame = Runnable { stepAnimations() }
    private var animating = false
    private var lastFrameMs = 0L

    init {
        isClickable = true
        isFocusable = false
        contentDescription = context.getString(R.string.keyboard_description)
        applyTheme(theme)
    }

    // ---- public API ----

    fun setLayout(newLayout: KeyboardLayout) {
        if (newLayout === layout) return
        cancelAllPointers()
        layout = newLayout
        // the geometry describes the previous page until the next measure: no touch or draw may index the new keys with it
        geometry.invalidate()
        a11y.invalidateRoot()
        val n = newLayout.keys.size
        if (pressCount.size < n) {
            pressCount = IntArray(n)
            pressLevel = FloatArray(n)
            roleOf = ByteArray(n)
            sizeLower = FloatArray(n)
            sizeUpper = FloatArray(n)
        } else {
            pressCount.fill(0, 0, n)
            pressLevel.fill(0f, 0, n)
        }
        // a new page: the old hints belong to the old keys and go at once
        flickFader.reset(n)
        if (flickShownLower.size < n) {
            flickShownLower = arrayOfNulls(n)
            flickShownUpper = arrayOfNulls(n)
        } else {
            flickShownLower.fill(null)
            flickShownUpper.fill(null)
        }
        layoutVersion++
        applyFlickWords(newLayout)
        for (i in 0 until n) {
            roleOf[i] = when (newLayout.keys[i].type) {
                KeyType.SHIFT, KeyType.DELETE, KeyType.LAYER_SWITCH, KeyType.LANGUAGE_SWITCH, KeyType.MIC -> ROLE_SPECIAL
                KeyType.ENTER -> ROLE_ACCENT
                else -> ROLE_NORMAL
            }
        }
        micKeyIndex = newLayout.keys.indexOfFirst { it.type == KeyType.MIC }
        needsRelayout = true
        requestLayout()
        invalidate()
    }

    /** Applies [newTheme]; with [animate] the colours fade over a fifth of a second. */
    fun setTheme(newTheme: KeyboardTheme, animate: Boolean) {
        themeAnimator.cancel()
        if (!animate || !isAttachedToWindow || newTheme == theme) {
            themeTo = newTheme
            applyTheme(newTheme)
            return
        }
        themeFrom = theme
        themeTo = newTheme
        themeAnimator.start()
    }

    fun setEnterAction(action: EnterAction) {
        enterAction = action
        a11y.invalidateRoot()
        val l = layout ?: return
        for (i in l.keys.indices) if (l.keys[i].type == KeyType.ENTER) invalidateKey(i)
    }

    /** Automatic capitalisation advice from the typing logic. */
    fun applyAutoShift(advice: AutoShift) {
        val before = shift.state
        when (advice) {
            AutoShift.ONCE -> {
                if (fieldCapsLock) { fieldCapsLock = false; shift.setLocked(false) }
                shift.setAuto(true)
            }
            AutoShift.NONE -> {
                if (fieldCapsLock) { fieldCapsLock = false; shift.setLocked(false) }
                shift.setAuto(false)
            }
            AutoShift.LOCK -> {
                if (!fieldCapsLock && shift.state != ShiftState.LOCKED) {
                    fieldCapsLock = true
                    shift.setLocked(true)
                }
            }
        }
        if (before != shift.state) onShiftVisualChange()
    }

    /** New field: shift back to off. */
    fun resetShift() {
        fieldCapsLock = false
        shift.reset()
        onShiftVisualChange()
    }

    /** The view was rebuilt in the same field (rotation, fold): bring back the shift or caps lock the user had set. */
    fun restoreShift(saved: ShiftState) {
        shift.restore(saved)
        onShiftVisualChange()
    }

    /** What the mic key shows. Does nothing to the typing: only the key's look, its description and its animation change. */
    fun setDictation(phase: DictationPhase, problem: DictationProblem?) {
        if (phase == micPhase && problem == micProblem) return
        micPhase = phase
        micProblem = problem
        if (phase != DictationPhase.LISTENING) {
            micLevelTarget = 0f
            micLevelShown = 0f
        }
        lastMicFrameMs = SystemClock.uptimeMillis()
        if (micKeyIndex >= 0) {
            invalidateKey(micKeyIndex)
            a11y.invalidateVirtualView(micKeyIndex)
        }
        startAnimation()
    }

    /** The voice level (0..1) while listening; the halo of the mic key follows it. */
    fun setDictationLevel(level: Float) {
        micLevelTarget = level.coerceIn(0f, 1f)
        if (micPhase == DictationPhase.LISTENING) startAnimation()
    }

    /** The page being shown, for plug-ins that map touches to keys. */
    val currentLayout: KeyboardLayout? get() = layout

    /** Changes whenever the keys moved or changed (new page, new size), so a plug-in knows when to rebuild what it cached. */
    var layoutVersion = 0
        private set

    /** A gesture typed text: a one-shot shift is used up, like after a character key. */
    fun consumeShift() {
        if (shift.onCharacterTyped()) onShiftVisualChange()
    }

    /**
     * The words a flick up on a letter key inserts (see [flickWordFor]); they replace the previous ones, and the hints
     * on the keys fade to the new words. Words for letters the page has no key for are ignored.
     */
    fun setFlickWords(words: List<FlickWord>) {
        val l = layout
        flickWords = words
        if (l == null) return
        applyFlickWords(l)
    }

    /** Draw the predicted words on their keys (they are inserted either way). */
    var flickHintsVisible = true
        set(value) {
            if (field != value) {
                field = value
                startAnimation()
            }
        }

    /** The word a flick up on key [keyIndex] inserts, or null if it has none. */
    fun flickWordFor(keyIndex: Int): String? = flickFader.wanted.getOrNull(keyIndex)

    /** The hint word drawn on key [keyIndex] (as fitted to the key, shift off) and how opaque it is, 0..1; for tests. */
    fun flickHintShown(keyIndex: Int): String? = flickShownLower.getOrNull(keyIndex)
    fun flickHintLevel(keyIndex: Int): Float = flickFader.level.getOrNull(keyIndex) ?: 0f

    /** Where the keys currently are; for tests and for plug-ins that need to know. */
    fun keyRect(index: Int, out: Rect): Boolean {
        if (index !in 0 until geometry.keyCount) return false
        out.set(geometry.left[index].toInt(), geometry.top[index].toInt(), geometry.right[index].toInt(), geometry.bottom[index].toInt())
        return true
    }

    // ---- measuring ----

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        updateMetrics()
        val rows = layout?.rows?.size ?: 4
        val rowH = KeyboardMetrics.rowHeightPx(density, heightPercent, rows, resources.displayMetrics.heightPixels)
        val h = KeyboardGeometry.totalHeight(rows, rowH, padTop, padBottom)
        setMeasuredDimension(w, h.toInt())
        if (needsRelayout || w != laidOutWidth) relayout(w)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout(w)
    }

    private fun updateMetrics() {
        hGap = theme.keyGapDp * density
        vGap = theme.keyGapDp * density
        padH = hGap * 0.5f
        padTop = 4f * density
        padBottom = 6f * density
    }

    private fun relayout(w: Int) {
        val l = layout ?: return
        if (w <= 0) return
        updateMetrics()
        val rows = l.rows.size
        rowHeight = KeyboardMetrics.rowHeightPx(density, heightPercent, rows, resources.displayMetrics.heightPixels)
        val areaWidth = if (oneHanded == OneHandedMode.OFF) w.toFloat() else w * KeyboardMetrics.ONE_HANDED_WIDTH
        val areaLeft = if (oneHanded == OneHandedMode.RIGHT) w - areaWidth else 0f
        sideLeft = if (oneHanded == OneHandedMode.RIGHT) 0f else areaWidth
        sideRight = if (oneHanded == OneHandedMode.RIGHT) areaLeft else w.toFloat()
        geometry.layout(l, w.toFloat(), areaLeft, areaWidth, rowHeight, hGap, vGap, padH, padTop)
        hysteresis = rowHeight * 0.22f
        swipeSlop = maxOf(rowHeight * 0.9f, SWIPE_SLOP_TOUCH_SLOPS * touchSlop)
        longPressSlop = maxOf(rowHeight * 0.45f, 2f * touchSlop)
        baseTextSize = rowHeight * 0.40f
        cornerRadius = theme.cornerRadiusFraction * (rowHeight - vGap)
        computeTextSizes(l)
        laidOutWidth = w
        needsRelayout = false
        layoutVersion++
        refitFlickHints()
        publishLetterKeys()
        // setLayout may have stopped the hint fade while the geometry was empty (a frame ran before this measure): go on
        startAnimation()
    }

    private fun computeTextSizes(l: KeyboardLayout) {
        textPaint.typeface = typeface
        for (i in l.keys.indices) {
            val k = l.keys[i]
            val maxW = geometry.keyWidth(i) * 0.84f
            sizeLower[i] = fitSize(k.label, k.type, maxW)
            sizeUpper[i] = fitSize(k.shiftedLabel, k.type, maxW)
        }
    }

    private fun fitSize(label: String, type: KeyType, maxWidth: Float): Float {
        if (label.isEmpty()) return 0f
        var size = when (type) {
            KeyType.LAYER_SWITCH -> baseTextSize * 0.78f
            KeyType.ENTER -> baseTextSize * 0.8f
            else -> if (label.length > 1) baseTextSize * 0.85f else baseTextSize
        }
        textPaint.textSize = size
        var guard = 0
        while (textPaint.measureText(label) > maxWidth && guard++ < 8) {
            size *= 0.9f
            textPaint.textSize = size
        }
        return size
    }

    private fun publishLetterKeys() {
        val host = swipeHost ?: return
        val l = layout ?: return
        if (laidOutWidth <= 0) return
        val letters = ArrayList<String>()
        val idx = ArrayList<Int>()
        for (i in l.keys.indices) if (l.keys[i].type == KeyType.LETTER) {
            letters += l.keys[i].text
            idx += i
        }
        val n = idx.size
        val le = FloatArray(n); val to = FloatArray(n); val ri = FloatArray(n); val bo = FloatArray(n)
        for (j in 0 until n) {
            val i = idx[j]
            le[j] = geometry.left[i]; to[j] = geometry.top[i]; ri[j] = geometry.right[i]; bo[j] = geometry.bottom[i]
        }
        host.onLetterKeys(LetterKeyGeometry(letters, le, to, ri, bo, width.toFloat(), height.toFloat(), l.id))
    }

    // ---- swipe trail: a short fading line behind the finger while a swipe-typing stroke is in progress ----

    private val trailX = FloatArray(TRAIL_CAPACITY)
    private val trailY = FloatArray(TRAIL_CAPACITY)
    private val trailT = LongArray(TRAIL_CAPACITY)
    private var trailFirst = 0
    private var trailSize = 0

    /** The trail is on screen: a swipe is under way or has just ended and its tail is still fading. */
    private var trailShown = false
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /** Points of the trail right now (for tests). */
    internal val trailPoints: Int get() = if (trailShown) trailSize else 0

    private fun trailAdd(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        val minStep = TRAIL_MIN_STEP_DP * density
        if (trailSize > 0) {
            val last = (trailFirst + trailSize - 1) % TRAIL_CAPACITY
            val dx = x - trailX[last]
            val dy = y - trailY[last]
            if (dx * dx + dy * dy < minStep * minStep) return
        }
        if (trailSize == TRAIL_CAPACITY) {
            trailFirst = (trailFirst + 1) % TRAIL_CAPACITY
            trailSize--
        }
        val i = (trailFirst + trailSize) % TRAIL_CAPACITY
        trailX[i] = x; trailY[i] = y; trailT[i] = SystemClock.uptimeMillis()
        trailSize++
        if (trailShown) {
            if (trailSize > 1) {
                val p = (i + TRAIL_CAPACITY - 1) % TRAIL_CAPACITY
                val pad = TRAIL_WIDTH_DP * density
                invalidateRect(minOf(x, trailX[p]) - pad, minOf(y, trailY[p]) - pad, maxOf(x, trailX[p]) + pad, maxOf(y, trailY[p]) + pad)
            }
            startAnimation()
        }
    }

    private fun clearTrail() {
        if (trailSize > 0 && trailShown) invalidateTrail()
        trailSize = 0
        trailFirst = 0
        trailShown = false
    }

    private fun invalidateTrail() {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (k in 0 until trailSize) {
            val i = (trailFirst + k) % TRAIL_CAPACITY
            if (trailX[i] < l) l = trailX[i]
            if (trailX[i] > r) r = trailX[i]
            if (trailY[i] < t) t = trailY[i]
            if (trailY[i] > b) b = trailY[i]
        }
        if (l > r) return
        val pad = TRAIL_WIDTH_DP * density
        invalidateRect(l - pad, t - pad, r + pad, b + pad)
    }

    /** One animation frame of the trail: the oldest points expire. True while there is a trail left to fade. */
    private fun stepTrail(now: Long): Boolean {
        if (!trailShown) return false
        if (trailSize > 0) invalidateTrail()
        while (trailSize > 0 && now - trailT[trailFirst] >= TRAIL_LIFE_MS) {
            trailFirst = (trailFirst + 1) % TRAIL_CAPACITY
            trailSize--
        }
        if (trailSize == 0) {
            trailShown = false
            return false
        }
        return true
    }

    private fun drawTrail(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val base = theme.accentKeyFill
        var prev = (trailFirst) % TRAIL_CAPACITY
        for (k in 1 until trailSize) {
            val i = (trailFirst + k) % TRAIL_CAPACITY
            val life = 1f - (now - trailT[i]).coerceAtLeast(0L).toFloat() / TRAIL_LIFE_MS
            if (life > 0f) {
                trailPaint.color = withAlpha(base, TRAIL_MAX_ALPHA * life)
                trailPaint.strokeWidth = TRAIL_WIDTH_DP * density * (0.35f + 0.65f * life)
                c.drawLine(trailX[prev], trailY[prev], trailX[i], trailY[i], trailPaint)
            }
            prev = i
        }
    }

    // ---- system back gesture: the edges of the keys belong to the keyboard ----

    private val exclusionLeft = Rect()
    private val exclusionRight = Rect()
    private val exclusionRects = listOf(exclusionLeft, exclusionRight)

    /**
     * Keeps the system's back gesture off the left and right edge strips of the keys (a slide that starts at the first or
     * last key of a row, swipe typing from `q` or `p`, a slide towards the middle from the delete key), where the gesture
     * navigation would otherwise take the touch. The system honours at most [EXCLUSION_MAX_HEIGHT_DP] per edge, so the strips
     * cover the lowest rows up to that height. API 29 and later; does nothing before.
     */
    private fun updateGestureExclusion(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val edge = minOf(EXCLUSION_EDGE_DP * density, w / 4f).toInt()
        val bottom = (h - padBottom).toInt().coerceIn(0, h)
        val top = maxOf(padTop.toInt(), bottom - (EXCLUSION_MAX_HEIGHT_DP * density).toInt()).coerceIn(0, bottom)
        if (exclusionLeft.right == edge && exclusionLeft.top == top && exclusionLeft.bottom == bottom && exclusionRight.left == w - edge) return
        exclusionLeft.set(0, top, edge, bottom)
        exclusionRight.set(w - edge, top, w, bottom)
        ViewCompat.setSystemGestureExclusionRects(this, exclusionRects)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateGestureExclusion(right - left, bottom - top)
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        canvas.getClipBounds(clip)
        canvas.drawColor(theme.background)
        val shifted = shift.isUpperCase
        val n = geometry.keyCount
        for (i in 0 until n) {
            val left = geometry.left[i]
            val top = geometry.top[i]
            val right = geometry.right[i]
            val bottom = geometry.bottom[i]
            if (right < clip.left || left > clip.right || bottom < clip.top || top > clip.bottom) continue
            drawKey(canvas, l.keys[i], i, left, top, right, bottom, shifted)
        }
        if (oneHanded != OneHandedMode.OFF) drawSideButton(canvas)
        if (trailShown && trailSize > 1) drawTrail(canvas)
        drawOverlays(canvas, l, shifted)
    }

    private fun drawKey(c: Canvas, key: KeyDef, i: Int, l: Float, t: Float, r: Float, b: Float, shifted: Boolean) {
        val level = pressLevel[i]
        val role = roleOf[i]
        var fill: Int
        var pressed: Int
        var fg: Int
        when {
            role == ROLE_ACCENT -> { fill = theme.accentKeyFill; pressed = theme.accentKeyFillPressed; fg = theme.accentKeyText }
            role == ROLE_SPECIAL -> { fill = theme.specialKeyFill; pressed = theme.specialKeyFillPressed; fg = theme.specialKeyText }
            else -> { fill = theme.keyFill; pressed = theme.keyFillPressed; fg = theme.keyText }
        }
        if (key.type == KeyType.SHIFT && shift.state == ShiftState.LOCKED) {
            fill = theme.accentKeyFill; pressed = theme.accentKeyFillPressed; fg = theme.accentKeyText
        }
        if (key.type == KeyType.MIC && micPhase.let { it != DictationPhase.IDLE && it != DictationPhase.ERROR }) {
            fill = theme.accentKeyFill; pressed = theme.accentKeyFillPressed; fg = theme.accentKeyText
        }
        keyPaint.color = if (level > 0f) KeyboardTheme.lerpColor(fill, pressed, level) else fill
        val inset = level * 1.2f * density
        c.drawRoundRect(l + inset, t + inset, r - inset, b - inset, cornerRadius, cornerRadius, keyPaint)

        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.5f
        when (key.type) {
            KeyType.SHIFT -> {
                val icon = when (shift.state) {
                    ShiftState.OFF -> icons.shift
                    ShiftState.ONCE -> icons.shiftFilled
                    ShiftState.LOCKED -> icons.capsLock
                }
                drawIcon(c, icon, cx, cy, r - l)
            }
            KeyType.DELETE -> drawIcon(c, icons.backspace, cx, cy, r - l)
            KeyType.LANGUAGE_SWITCH -> drawIcon(c, icons.globe, cx, cy, r - l)
            KeyType.MIC -> drawMic(c, cx, cy, r - l, b - t)
            KeyType.ENTER -> drawEnter(c, cx, cy, r - l, fg)
            KeyType.SPACE -> if (spaceLabel.isNotEmpty()) {
                textPaint.color = theme.hintText
                textPaint.textSize = baseTextSize * 0.6f
                val shown = spaceText(r - l - 2f * hGap)
                if (shown.isNotEmpty()) drawCenteredText(c, shown, cx, cy)
            }
            else -> {
                val label = key.labelFor(shifted)
                if (label.isNotEmpty()) {
                    textPaint.color = fg
                    textPaint.textSize = if (shifted) sizeUpper[i] else sizeLower[i]
                    drawCenteredText(c, label, cx, cy)
                }
                if (key.type == KeyType.LETTER && flickFader.level[i] > 0f) drawFlickHint(c, i, cx, b, shifted)
                val hint = key.hint
                if (hint != null) {
                    hintPaint.color = theme.hintText
                    hintPaint.textSize = baseTextSize * 0.5f
                    hintPaint.getFontMetrics(fm)
                    c.drawText(hint, r - 0.12f * (r - l), t - fm.ascent + 0.08f * (b - t), hintPaint)
                }
            }
        }
    }

    /** The word a flick up on this key inserts: small, low contrast, at the bottom of the key, fading with [flickLevel]. */
    private fun drawFlickHint(c: Canvas, i: Int, cx: Float, bottom: Float, shifted: Boolean) {
        val text = (if (shifted) flickShownUpper[i] else flickShownLower[i]) ?: return
        flickPaint.textSize = baseTextSize * FLICK_TEXT
        flickPaint.color = withAlpha(theme.hintText, flickFader.level[i] * FLICK_MAX_ALPHA)
        c.drawText(text, cx, bottom - rowHeight * 0.115f, flickPaint)
    }

    private fun withAlpha(color: Int, factor: Float): Int =
        (((color ushr 24) * factor).toInt().coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

    private fun drawEnter(c: Canvas, cx: Float, cy: Float, keyWidth: Float, fg: Int) {
        if (enterAction.kind == EnterKind.CUSTOM && !enterAction.label.isNullOrEmpty()) {
            textPaint.color = fg
            val shown = enterText(enterAction.label!!, keyWidth * 0.84f)
            if (shown.isNotEmpty()) {
                textPaint.textSize = enterFitSize // after enterText: it measures at its own sizes
                drawCenteredText(c, shown, cx, cy)
                return
            }
            // not even a letter and the ellipsis fit: the plain enter arrow, never a blank key
        }
        val icon = when (enterAction.kind) {
            EnterKind.GO -> icons.go
            EnterKind.SEARCH -> icons.search
            EnterKind.SEND -> icons.send
            EnterKind.NEXT -> icons.next
            EnterKind.PREVIOUS -> icons.previous
            EnterKind.DONE -> icons.done
            else -> icons.enter
        }
        drawIcon(c, icon, cx, cy, keyWidth)
    }

    /**
     * The mic key. Idle: a Kaon blue microphone. Connecting and listening: the key turns blue, the microphone navy, and a
     * soft halo breathes with the voice level. Working: a spinner arc turns where the microphone was. Problem: the
     * microphone in a warm colour, with a slash when the add-on is missing or not trusted.
     */
    private fun drawMic(c: Canvas, cx: Float, cy: Float, keyWidth: Float, keyHeight: Float) {
        val half = minOf(rowHeight * 0.46f, keyWidth * 0.6f) * 0.5f
        val animated = ValueAnimator.areAnimatorsEnabled()
        when (micPhase) {
            DictationPhase.LISTENING -> {
                val level = if (animated) micLevelShown else 0.35f
                val maxR = minOf(keyWidth, keyHeight - vGap) * 0.5f * 0.94f
                val r = half * 1.25f + (maxR - half * 1.25f) * level.coerceIn(0f, 1f)
                keyPaint.color = withAlpha(theme.accentKeyText, 0.22f)
                c.drawCircle(cx, cy, r, keyPaint)
                drawMicIcon(c, cx, cy, half, theme.accentKeyText)
            }
            DictationPhase.CONNECTING -> drawMicIcon(c, cx, cy, half, theme.accentKeyText)
            DictationPhase.WORKING -> {
                val sweep = 110f
                val start = if (animated) (SystemClock.uptimeMillis() % SPIN_PERIOD_MS) * 360f / SPIN_PERIOD_MS else 0f
                micArc.set(cx - half * 0.85f, cy - half * 0.85f, cx + half * 0.85f, cy + half * 0.85f)
                keyPaint.style = Paint.Style.STROKE
                keyPaint.strokeCap = Paint.Cap.ROUND
                keyPaint.strokeWidth = maxOf(2f * density, half * 0.2f)
                keyPaint.color = withAlpha(theme.accentKeyText, 0.28f)
                c.drawArc(micArc, 0f, 360f, false, keyPaint)
                keyPaint.color = theme.accentKeyText
                c.drawArc(micArc, start, sweep, false, keyPaint)
                keyPaint.style = Paint.Style.FILL
                keyPaint.strokeWidth = 0f
            }
            DictationPhase.ERROR -> {
                val warm = if (theme.isDark) WARM_DARK else WARM_LIGHT
                drawMicIcon(c, cx, cy, half, warm)
                val p = micProblem
                if (p == DictationProblem.ADDON_MISSING || p == DictationProblem.ADDON_UNTRUSTED) {
                    keyPaint.style = Paint.Style.STROKE
                    keyPaint.strokeCap = Paint.Cap.ROUND
                    keyPaint.strokeWidth = maxOf(2f * density, half * 0.16f)
                    keyPaint.color = warm
                    c.drawLine(cx - half * 0.8f, cy - half * 0.8f, cx + half * 0.8f, cy + half * 0.8f, keyPaint)
                    keyPaint.style = Paint.Style.FILL
                    keyPaint.strokeWidth = 0f
                }
            }
            DictationPhase.IDLE -> drawMicIcon(c, cx, cy, half, theme.accentKeyFill)
        }
    }

    private fun drawMicIcon(c: Canvas, cx: Float, cy: Float, half: Float, tint: Int) {
        if (tint != micTintApplied) {
            icons.mic.setTint(tint)
            micTintApplied = tint
        }
        val h = half.toInt()
        icons.mic.setBounds(cx.toInt() - h, cy.toInt() - h, cx.toInt() + h, cy.toInt() + h)
        icons.mic.draw(c)
    }

    private fun drawIcon(c: Canvas, icon: Drawable, cx: Float, cy: Float, keyWidth: Float) {
        val half = (minOf(rowHeight * 0.46f, keyWidth * 0.6f) * 0.5f).toInt()
        icon.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
        icon.draw(c)
    }

    private var enterFitLabel = ""
    private var enterFitWidth = -1f
    private var enterFitBase = -1f
    private var enterFitText = ""
    private var enterFitSize = 0f

    /**
     * The label an app gave the enter key ("Sign in", "Weiter"), made to fit the key: the text shrinks a little first (down to 70 % of its size), and
     * what still does not fit is cut like the space bar's name, and if not even one letter and the ellipsis fit the caller draws the enter icon instead. Cached, so a redraw does no work unless something changed.
     * The text size to draw it at is left in [enterFitSize].
     */
    private fun enterText(label: String, available: Float): String {
        if (enterFitLabel != label || enterFitWidth != available || enterFitBase != baseTextSize) {
            val full = baseTextSize * 0.7f
            val floor = full * 0.7f // never smaller than 70 % of the normal label size
            var size = full
            textPaint.textSize = size
            while (textPaint.measureText(label) > available && size > floor) {
                size = maxOf(size * 0.9f, floor) // at most four steps: 1, 0.9, 0.81, 0.729, 0.7
                textPaint.textSize = size
            }
            enterFitText = SpaceLabel.fit(label, available) { textPaint.measureText(it) }
            enterFitSize = size
            enterFitLabel = label; enterFitWidth = available; enterFitBase = baseTextSize
        }
        return enterFitText
    }

    private var spaceFitLabel = ""
    private var spaceFitWidth = -1f
    private var spaceFitSize = -1f
    private var spaceFitText = ""

    /** The space bar text, fitted to the bar. Cached so a redraw does no work unless the label, width or text size changed. */
    private fun spaceText(available: Float): String {
        val size = textPaint.textSize
        if (spaceFitLabel != spaceLabel || spaceFitWidth != available || spaceFitSize != size) {
            spaceFitText = SpaceLabel.fit(spaceLabel, available) { textPaint.measureText(it) }
            spaceFitLabel = spaceLabel; spaceFitWidth = available; spaceFitSize = size
        }
        return spaceFitText
    }

    private fun drawCenteredText(c: Canvas, text: String, cx: Float, cy: Float) {
        textPaint.getFontMetrics(fm)
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) * 0.5f, textPaint)
    }

    private fun drawSideButton(c: Canvas) {
        val cx = (sideLeft + sideRight) * 0.5f
        val top = padTop + vGap * 0.5f
        val bottom = padTop + geometry.rowCount * rowHeight - vGap * 0.5f
        keyPaint.color = theme.specialKeyFill
        c.drawRoundRect(sideLeft + hGap * 0.5f, top, sideRight - hGap * 0.5f, bottom, cornerRadius, cornerRadius, keyPaint)
        val half = (rowHeight * 0.25f).toInt()
        val cy = ((top + bottom) * 0.5f).toInt()
        // the exit arrow points towards the side the keys are hugging
        icons.exit.setBounds(cx.toInt() - half, cy - half, cx.toInt() + half, cy + half)
        if (oneHanded == OneHandedMode.RIGHT) {
            c.save()
            c.scale(-1f, 1f, cx, cy.toFloat())
            icons.exit.draw(c)
            c.restore()
        } else icons.exit.draw(c)
    }

    private fun drawOverlays(c: Canvas, l: KeyboardLayout, shifted: Boolean) {
        for (t in trackers) {
            if (!t.active) continue
            if (t.popupOpen) drawPopup(c, t, shifted) else if (t.previewShown) drawPreview(c, t, l, shifted)
        }
    }

    private fun drawPreview(c: Canvas, t: Tracker, l: KeyboardLayout, shifted: Boolean) {
        val key = t.key ?: return
        val text = key.labelFor(shifted)
        overlayPaint.color = theme.previewFill
        c.drawRoundRect(t.pl, t.pt, t.pr, t.pb, cornerRadius, cornerRadius, overlayPaint)
        textPaint.color = theme.previewText
        textPaint.textSize = baseTextSize * 1.3f
        drawCenteredText(c, text, (t.pl + t.pr) * 0.5f, (t.pt + t.pb) * 0.5f)
    }

    private fun drawPopup(c: Canvas, t: Tracker, shifted: Boolean) {
        val p = t.popup
        overlayPaint.color = theme.popupFill
        val pad = 3f * density
        c.drawRoundRect(p.left - pad, p.top - pad, p.right + pad, p.bottom + pad, cornerRadius, cornerRadius, overlayPaint)
        for (i in 0 until p.count) {
            val cl = p.cellLeft(i)
            val ct = p.cellTop(i)
            val selected = i == t.popupSel
            if (selected) {
                overlayPaint.color = theme.popupHighlightFill
                c.drawRoundRect(cl + 1f, ct + 1f, cl + p.cellWidth - 1f, ct + p.cellHeight - 1f, cornerRadius * 0.8f, cornerRadius * 0.8f, overlayPaint)
            }
            textPaint.color = if (selected) theme.popupHighlightText else theme.popupText
            textPaint.textSize = baseTextSize * 1.05f
            drawCenteredText(c, t.popupItems[i], cl + p.cellWidth * 0.5f, ct + p.cellHeight * 0.5f)
        }
    }

    // ---- theme ----

    private fun applyTheme(t: KeyboardTheme) {
        theme = t
        val tf = if (t.fontFamily == null) Typeface.DEFAULT else Typeface.create(t.fontFamily, Typeface.NORMAL)
        if (tf !== typeface) {
            typeface = tf
            textPaint.typeface = tf
            hintPaint.typeface = tf
            flickPaint.typeface = tf
            spaceFitWidth = -1f // the fitted space bar text was measured with the old font
            enterFitWidth = -1f
        }
        for (d in icons.special) d.setTint(t.specialKeyText)
        for (d in icons.accent) d.setTint(t.accentKeyText)
        for (d in icons.onAccent) d.setTint(t.accentKeyText)
        micTintApplied = 0 // the mic key tints itself per state
        themeObserver?.invoke(t)
        val l = layout
        if (l != null && laidOutWidth > 0) {
            val newCorner = t.cornerRadiusFraction * (rowHeight - vGap)
            cornerRadius = newCorner
            if (t.keyGapDp * density != hGap) { needsRelayout = true; requestLayout() }
        }
        invalidate()
    }

    // ---- touch ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (layout == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // ACTION_DOWN is the first finger of a new touch sequence: no pointer can genuinely be down. A tracker that is
                // still active lost its UP or CANCEL; it would otherwise count as a second finger for good and switch off
                // swipe typing and the gestures until the view is hidden.
                if (e.actionMasked == MotionEvent.ACTION_DOWN && activePointers > 0) cancelAllPointers()
                val i = e.actionIndex
                onDown(e.getPointerId(i), e.getX(i), e.getY(i), e.eventTime)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (id >= MAX_POINTERS) continue
                    val t = trackers[id]
                    if (!t.active) continue
                    if (t.swipeCandidate) {
                        for (h in 0 until e.historySize) {
                            swipePoint(t, e.getHistoricalX(i, h), e.getHistoricalY(i, h), e.getHistoricalEventTime(h))
                        }
                    }
                    onMove(id, e.getX(i), e.getY(i), e.eventTime)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                onUp(e.getPointerId(i), e.getX(i), e.getY(i), e.eventTime)
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
            MotionEvent.ACTION_CANCEL -> cancelAllPointers()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun fillSample(t: Tracker, x: Float, y: Float, time: Long) {
        val s = sample
        s.pointerId = t.pointerId
        s.x = x; s.y = y; s.timeMs = time
        s.downX = t.downX; s.downY = t.downY; s.downTimeMs = t.downTime
        s.keyIndex = t.keyIndex
        s.key = t.key
        s.downKeyIndex = t.downKeyIndex
        s.downKey = t.downKey
        s.activePointers = activePointers
    }

    private fun onDown(id: Int, x: Float, y: Float, time: Long) {
        if (id >= MAX_POINTERS) return
        val l = layout ?: return
        val t = trackers[id]
        if (t.active) releasePointer(t)
        // A swipe is under way (the first finger has left its key) and another finger lands: a resting thumb or palm, not a
        // keystroke. It is tracked so that its lift is understood, but it types nothing and the swipe goes on.
        val restingFinger = activePointers > 0 && swipeUnderWay(t)
        var k = if (restingFinger) -1 else geometry.keyAt(x, y)
        if (k >= l.keys.size) k = -1 // the geometry can lag behind the page for a moment
        t.active = true
        t.pointerId = id
        t.keyIndex = k
        t.key = if (k >= 0) l.keys[k] else null
        t.downKeyIndex = k
        t.downKey = t.key
        t.pressedIndex = -1
        t.downX = x; t.downY = y; t.downTime = time
        t.lastX = x; t.lastY = y
        t.claimed = false; t.swipeCandidate = false; t.swiping = false; t.dropOnUp = false
        t.longPressFired = false; t.longPressArmed = false; t.repeatCount = 0; t.popupOpen = false; t.previewShown = false
        t.onSideButton = !restingFinger && k < 0 && oneHanded != OneHandedMode.OFF && x >= sideLeft && x <= sideRight
        activePointers++
        if (k < 0) return

        val key = l.keys[k]
        if (key.type != KeyType.SHIFT) shift.onOtherKeyDown()
        // a second finger ends any swipe in progress
        if (activePointers > 1) for (o in trackers) if (o !== t && o.active && o.swipeCandidate) cancelSwipe(o)

        fillSample(t, x, y, time)
        if (touchInterpreter.onDown(sample, gestureHost) == TouchClaim.CLAIMED) {
            t.claimed = true
            return
        }
        pressKey(t, k, key)
        if (key.type == KeyType.LETTER && activePointers == 1) {
            val host = swipeHost
            if (host != null && host.isEnabled()) {
                t.swipeCandidate = true
                clearTrail()
                host.onStrokeStart(x, y, time)
                trailAdd(x, y)
            }
        }
    }

    /** True if a pointer other than [self] is in the middle of a swipe-typing stroke that has left its first key. */
    private fun swipeUnderWay(self: Tracker): Boolean {
        for (o in trackers) if (o !== self && o.active && o.swiping) return true
        return false
    }

    /** Visual and audible press of key [k] by pointer [t], plus the timers that belong to it. */
    private fun pressKey(t: Tracker, k: Int, key: KeyDef) {
        pressCount[k]++
        t.pressedIndex = k
        startAnimation()
        feedback.keyDown(this, key.type)
        when (key.type) {
            KeyType.SHIFT -> {
                val before = shift.state
                shift.onShiftDown()
                if (before != shift.state) onShiftVisualChange()
            }
            KeyType.DELETE -> {
                t.repeatCount = 0
                noteTyped()
                listener?.onDelete(0)
                postDelayed(t.repeat, REPEAT_START_MS)
            }
            else -> {
                if (keyPreviewEnabled && key.isTypingKey && key.label.isNotBlank()) showPreview(t, k, key)
                if (key.popups.isNotEmpty() || key.type == KeyType.LANGUAGE_SWITCH) {
                    t.pressX = t.lastX; t.pressY = t.lastY
                    t.longPressArmed = true
                    postDelayed(t.longPress, longPressDelayMs)
                }
            }
        }
    }

    private fun showPreview(t: Tracker, k: Int, key: KeyDef) {
        val kl = geometry.left[k]
        val kr = geometry.right[k]
        val kt = geometry.top[k]
        val text = key.labelFor(shift.isUpperCase)
        textPaint.textSize = baseTextSize * 1.3f
        val w = maxOf((kr - kl) * 1.25f, textPaint.measureText(text) + 18f * density)
        val topLimit = -top.toFloat() + 2f * density
        val h = minOf(rowHeight * 1.2f, kt - 3f * density - topLimit).coerceAtLeast(rowHeight * 0.6f)
        var l = (kl + kr) * 0.5f - w * 0.5f
        if (l < 0f) l = 0f
        if (l + w > width) l = width - w
        t.pl = l; t.pr = l + w
        t.pb = kt - 3f * density
        t.pt = t.pb - h
        if (t.pt < topLimit) {
            // nothing above this key inside the window (no suggestion strip): the preview covers the key from the limit down
            t.pt = topLimit
            t.pb = t.pt + h
        }
        t.previewShown = true
        invalidateRect(t.pl, t.pt, t.pr, t.pb)
    }

    private fun hidePreview(t: Tracker) {
        if (t.previewShown) {
            t.previewShown = false
            invalidateRect(t.pl, t.pt, t.pr, t.pb)
        }
    }

    private fun onMove(id: Int, x: Float, y: Float, time: Long) {
        val t = trackers[id]
        if (!t.active) return
        t.lastX = x; t.lastY = y
        fillSample(t, x, y, time)
        if (t.claimed) {
            touchInterpreter.onMove(sample, gestureHost)
            return
        }
        if (t.keyIndex < 0) return
        // the finger is going somewhere: the long press (popup, language picker) is not coming any more
        if (t.longPressArmed && !t.popupOpen) {
            val mx = x - t.pressX
            val my = y - t.pressY
            if (mx * mx + my * my > longPressSlop * longPressSlop) {
                t.longPressArmed = false
                removeCallbacks(t.longPress)
            }
        }
        if (touchInterpreter.onMove(sample, gestureHost) == TouchClaim.CLAIMED) {
            t.claimed = true
            if (t.swipeCandidate) cancelSwipe(t) // a gesture, not a word
            // a claimed press of the shift key is not a shift tap: let go of the hold without toggling it
            val down = t.downKey
            if (down != null && down.type == KeyType.SHIFT && t.pressedIndex >= 0) {
                val before = shift.state
                shift.cancelHold()
                if (before != shift.state) onShiftVisualChange()
            }
            releaseVisuals(t)
            return
        }
        if (t.popupOpen) {
            val sel = t.popup.indexAt(x, y)
            if (sel != t.popupSel) {
                t.popupSel = sel
                invalidateRect(t.popup.left - 4f * density, t.popup.top - 4f * density, t.popup.right + 4f * density, t.popup.bottom + 4f * density)
            }
            return
        }
        if (t.swipeCandidate) {
            swipePoint(t, x, y, time)
            if (!t.swiping) {
                val dx = x - t.downX
                val dy = y - t.downY
                if (dx * dx + dy * dy > swipeSlop * swipeSlop) {
                    t.swiping = true
                    trailShown = true
                    startAnimation()
                    releaseVisuals(t)
                }
            }
            return
        }
        // a quick straight movement that may be a flick keeps its key: the press does not follow the finger onto a neighbour
        if (touchInterpreter.holdsKeyPress(sample)) return
        // slide to a neighbouring key, but only once the finger is clearly outside the pressed one
        val old = t.keyIndex
        val oldKey = t.key ?: return
        if (!(oldKey.isTypingKey || oldKey.type == KeyType.SPACE)) return
        val nk = geometry.keyAt(x, y)
        if (nk >= 0 && nk != old && !geometry.isNear(old, x, y, hysteresis)) {
            val l = layout ?: return
            if (!(l.keys[nk].isTypingKey || l.keys[nk].type == KeyType.SPACE)) return
            releaseVisuals(t)
            t.keyIndex = nk
            t.key = l.keys[nk]
            pressKey(t, nk, l.keys[nk])
        }
    }

    private fun swipePoint(t: Tracker, x: Float, y: Float, time: Long) {
        swipeHost?.onStrokePoint(x, y, time)
        // a pause longer than the trail's life empties it (and stops it); the next movement of a swipe in progress brings it back
        if (t.swiping && !trailShown) {
            trailShown = true
            startAnimation()
        }
        trailAdd(x, y)
    }

    private fun cancelSwipe(t: Tracker) {
        if (t.swipeCandidate) {
            if (t.swiping) t.dropOnUp = true // the finger already left its key: do not type that key when it lifts
            t.swipeCandidate = false
            t.swiping = false
            clearTrail()
            swipeHost?.onStrokeCancel()
        }
    }

    private fun onUp(id: Int, x: Float, y: Float, time: Long) {
        if (id >= MAX_POINTERS) return
        val t = trackers[id]
        if (!t.active) return
        val l = layout
        fillSample(t, x, y, time)
        var handled = false
        var up = UpResult.UNHANDLED
        if (t.claimed) {
            touchInterpreter.onUp(sample, gestureHost, true)
            handled = true
        } else {
            up = touchInterpreter.onUp(sample, gestureHost, false)
            if (up == UpResult.CONSUMED) handled = true // a gesture finished with the lift: no key, no swipe word
        }
        if (!handled && l != null) {
            val key = t.key
            when {
                t.onSideButton && x >= sideLeft && x <= sideRight -> listener?.onOneHandedExit()
                key == null || t.dropOnUp -> {}
                up == UpResult.TYPE_DOWN_KEY -> {
                    // a flick with nothing to do: a plain press of the key it started on, never a swipe word
                    if (t.swipeCandidate) cancelSwipe(t)
                    t.downKey?.let { commitKey(it) }
                }
                t.popupOpen -> commitPopup(t, key)
                t.longPressFired -> {} // the long press already did its job (the language picker opened)
                t.swiping -> {
                    trailAdd(x, y)
                    val consumed = swipeHost?.onStrokeEnd(x, y, time, shift.isUpperCase) == true
                    t.swipeCandidate = false
                    t.swiping = false
                    if (!consumed) {
                        // no word (a stroke too short for the decoder, swipe typing gone): it was typing, so type the key under
                        // the finger, like a slide to a neighbouring key; never a key with an action of its own
                        clearTrail()
                        val nk = geometry.keyAt(x, y).takeIf { it in l.keys.indices }
                        val under = nk?.let { l.keys[it] }
                        val typed = if (under != null && (under.isTypingKey || under.type == KeyType.SPACE)) under else t.downKey
                        typed?.let { commitKey(it) }
                    } else if (shift.onCharacterTyped()) onShiftVisualChange() // the trail fades out by itself
                }
                else -> {
                    if (t.swipeCandidate) { clearTrail(); swipeHost?.onStrokeCancel() }
                    commitKey(key)
                }
            }
        }
        releasePointer(t)
    }

    /** The user typed, deleted or inserted something by other means than a swipe word: a word still being decoded is stale. */
    fun noteTyped() {
        swipeHost?.onTyping()
    }

    private fun commitKey(key: KeyDef) {
        val up = shift.isUpperCase
        if (key.type == KeyType.LETTER || key.type == KeyType.TEXT || key.type == KeyType.COMMA || key.type == KeyType.PERIOD ||
            key.type == KeyType.SPACE || key.type == KeyType.ENTER
        ) noteTyped()
        when (key.type) {
            KeyType.LETTER, KeyType.TEXT, KeyType.COMMA, KeyType.PERIOD -> {
                // lower a one-shot shift first: the listener may raise it again (a quote or bracket at the start of a sentence)
                val text = key.textFor(up)
                if (shift.onCharacterTyped()) onShiftVisualChange()
                listener?.onText(text, key, false)
            }
            KeyType.SPACE -> listener?.onSpace()
            KeyType.ENTER -> listener?.onEnter()
            KeyType.LAYER_SWITCH -> key.target?.let { listener?.onLayerSwitch(it) }
            KeyType.LANGUAGE_SWITCH -> listener?.onLanguageSwitch()
            KeyType.MIC -> listener?.onMic()
            KeyType.SHIFT, KeyType.DELETE, KeyType.GAP -> {}
        }
    }

    private fun commitPopup(t: Tracker, key: KeyDef) {
        val item = t.popupItems.getOrNull(t.popupSel) ?: return
        noteTyped()
        if (shift.onCharacterTyped()) onShiftVisualChange()
        listener?.onText(item, key, true)
    }

    /** End of a pointer's life: shift release, timers, visuals. */
    private fun releasePointer(t: Tracker, cancelled: Boolean = false) {
        val key = t.downKey
        if (key != null && key.type == KeyType.SHIFT && t.pressedIndex >= 0) {
            val before = shift.state
            if (cancelled) {
                shift.cancelHold()
                if (before != shift.state) onShiftVisualChange()
            } else {
                shift.onShiftUp(SystemClock.uptimeMillis())
                if (before != shift.state) {
                    onShiftVisualChange()
                    listener?.onShiftChanged(shift.state)
                }
            }
        }
        releaseVisuals(t)
        if (t.swipeCandidate) cancelSwipe(t)
        removeCallbacks(t.longPress)
        removeCallbacks(t.repeat)
        if (t.popupOpen) {
            t.popupOpen = false
            invalidateRect(t.popup.left - 4f * density, t.popup.top - 4f * density, t.popup.right + 4f * density, t.popup.bottom + 4f * density)
        }
        if (t.active) activePointers--
        t.active = false
        t.key = null
        t.downKey = null
        t.keyIndex = -1
        t.downKeyIndex = -1
    }

    /** Un-press the key visually and stop its timers, without ending the pointer (used when a pointer slides, swipes or is claimed). */
    private fun releaseVisuals(t: Tracker) {
        val k = t.pressedIndex
        if (k >= 0) {
            t.pressedIndex = -1
            if (k < pressCount.size && pressCount[k] > 0) pressCount[k]--
            startAnimation()
        }
        hidePreview(t)
        removeCallbacks(t.longPress)
        removeCallbacks(t.repeat)
    }

    /** Abandons every touch in progress (auto repeat, popups, swipes) without typing anything. For when the keyboard is hidden. */
    fun cancelTouches() = cancelAllPointers()

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus && isAttachedToWindow) cancelAllPointers()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && isAttachedToWindow) {
            cancelAllPointers()
            // nothing animates while the keyboard is hidden; it picks up again when it is shown
            removeCallbacks(animateFrame)
            animating = false
        } else if (visibility == VISIBLE && isAttachedToWindow) startAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE && isAttachedToWindow) cancelAllPointers()
        // shown again: a mic halo or spinner that stopped while the view was hidden goes on (a step ends at once if nothing animates)
        else if (visibility == VISIBLE && isAttachedToWindow) startAnimation()
    }

    private fun cancelAllPointers() {
        for (t in trackers) {
            if (t.active) {
                touchInterpreter.onCancel(t.pointerId, gestureHost)
                if (t.swipeCandidate) cancelSwipe(t)
                releasePointer(t, cancelled = true)
            }
        }
        activePointers = 0
        if (pressCount.isNotEmpty()) pressCount.fill(0)
        clearTrail()
        startAnimation()
    }

    private fun onLongPress(t: Tracker) {
        if (!t.active || t.claimed || t.swiping) return
        val key = t.key ?: return
        val k = t.keyIndex
        if (key.type == KeyType.LANGUAGE_SWITCH) {
            t.longPressFired = true
            feedback.longPress(this)
            listener?.onLanguagePicker()
            return
        }
        val items = key.popupsFor(shift.isUpperCase)
        if (items.isEmpty()) return
        hidePreview(t)
        t.popupItems = items
        val cellW = maxOf(geometry.keyWidth(k), rowHeight * 0.8f)
        t.popup.compute(
            count = items.size,
            keyLeft = geometry.left[k], keyRight = geometry.right[k], keyTop = geometry.top[k],
            viewWidth = width.toFloat(), topLimit = -top.toFloat() + 2f * density,
            cellWidth = cellW, cellHeight = rowHeight * 0.95f, maxCols = MAX_POPUP_COLS, gap = 4f * density,
        )
        t.popupSel = t.popup.indexAt(t.lastX, t.lastY)
        t.popupOpen = true
        t.longPressFired = true
        feedback.longPress(this)
        invalidateRect(t.popup.left - 4f * density, t.popup.top - 4f * density, t.popup.right + 4f * density, t.popup.bottom + 4f * density)
    }

    private fun onRepeat(t: Tracker) {
        if (!t.active || t.key?.type != KeyType.DELETE) return
        t.repeatCount++
        noteTyped()
        listener?.onDelete(t.repeatCount)
        postDelayed(t.repeat, if (t.repeatCount < 12) REPEAT_SLOW_MS else REPEAT_FAST_MS)
    }

    // ---- shift ----

    private fun onShiftVisualChange() {
        // case of all letter labels changes: repaint everything
        invalidate()
        a11y.invalidateRoot()
    }

    // ---- animation ----

    private fun startAnimation() {
        if (!animating) {
            animating = true
            lastFrameMs = SystemClock.uptimeMillis()
            postOnAnimation(animateFrame)
        }
    }

    private fun stepAnimations() {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastFrameMs).coerceIn(1L, 64L).toFloat()
        lastFrameMs = now
        var more = false
        val n = minOf(geometry.keyCount, pressCount.size)
        for (i in 0 until n) {
            val target = if (pressCount[i] > 0) 1f else 0f
            val cur = pressLevel[i]
            if (cur == target) continue
            val next = if (target > cur) minOf(target, cur + dt / PRESS_IN_MS) else maxOf(target, cur - dt / PRESS_OUT_MS)
            pressLevel[i] = next
            invalidateKey(i)
            if (next != target) more = true
        }
        if (stepFlickHints(dt)) more = true
        if (stepTrail(now)) more = true
        val micMore = stepMic(now)
        when {
            more -> postOnAnimation(animateFrame)
            micMore -> postOnAnimationDelayed(animateFrame, MIC_FRAME_MS) // 30 frames a second are plenty for a halo
            else -> animating = false
        }
    }

    /**
     * Moves the mic key's halo (listening) or spinner (working). True while it needs another frame: only while the key is
     * on screen in one of those two states and the system allows animations (battery saver and the "remove animations"
     * setting switch them off, then the key is drawn still).
     */
    private fun stepMic(now: Long): Boolean {
        val k = micKeyIndex
        if (k < 0 || (micPhase != DictationPhase.LISTENING && micPhase != DictationPhase.WORKING)) return false
        if (!isShown || windowVisibility != VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return false
        if (micPhase == DictationPhase.LISTENING) {
            // ease towards the latest level; the level itself fades between the add-on's reports (about 8 a second)
            val dt = (now - lastMicFrameMs).coerceIn(1L, 100L)
            lastMicFrameMs = now
            micLevelShown += (micLevelTarget - micLevelShown) * (dt / 90f).coerceAtMost(1f)
            micLevelTarget *= (1f - dt / 400f).coerceAtLeast(0f)
        }
        invalidateKey(k)
        micFrames++
        return true
    }

    /** Fades hints out and in towards the wanted words; true while anything is still changing. */
    private fun stepFlickHints(dt: Float): Boolean {
        val more = flickFader.step(dt, geometry.keyCount, flickHintsVisible)
        for (k in 0 until flickFader.changedCount) {
            val i = flickFader.changedAt(k)
            if (flickFader.swappedAt(k)) fitFlickHint(i, flickFader.shown[i])
            invalidateKey(i)
        }
        return more
    }

    private fun flickLocale(): java.util.Locale = CaseText.localeOf(layout?.locale ?: "")

    private fun fitFlickHint(i: Int, word: String?) {
        if (word == null || i >= geometry.keyCount) {
            flickShownLower[i] = word
            flickShownUpper[i] = word?.let { FlickCase.shifted(it, flickLocale()) }
            return
        }
        flickPaint.textSize = baseTextSize * FLICK_TEXT
        val maxWidth = geometry.keyWidth(i) * 0.94f
        flickShownLower[i] = fitText(word, maxWidth)
        flickShownUpper[i] = fitText(FlickCase.shifted(word, flickLocale()), maxWidth)
    }

    /** [text] cut at a letter boundary, with an ellipsis, so that it is at most [maxWidth] wide. */
    private fun fitText(text: String, maxWidth: Float): String {
        if (maxWidth <= 0f || flickPaint.measureText(text) <= maxWidth) return text
        val ellipsis = flickPaint.measureText("\u2026")
        var end = text.length
        while (end > 1 && flickPaint.measureText(text, 0, end) + ellipsis > maxWidth) end = text.offsetByCodePoints(end, -1)
        return text.substring(0, end) + "\u2026"
    }

    /** The keys changed size: hints that are showing are fitted again. */
    private fun refitFlickHints() {
        for (i in 0 until minOf(geometry.keyCount, flickShownLower.size)) {
            val w = flickFader.shown[i]
            if (w != null) fitFlickHint(i, w)
        }
    }

    private fun applyFlickWords(l: KeyboardLayout) {
        val n = l.keys.size
        if (flickFader.wanted.size < n) return
        flickFader.clearWanted(n)
        for (fw in flickWords) {
            for (i in 0 until n) {
                val k = l.keys[i]
                if (k.type == KeyType.LETTER && k.text == fw.letter && flickFader.wanted[i] == null) flickFader.setWanted(i, fw.word)
            }
        }
        startAnimation()
    }

    // ---- invalidation ----

    private fun invalidateKey(i: Int) {
        // the geometry is empty until the first layout, and describes the previous layout until the next one
        if (i < 0 || i >= geometry.keyCount) return
        val pad = 2f * density
        invalidateRect(geometry.left[i] - pad, geometry.top[i] - pad, geometry.right[i] + pad, geometry.bottom[i] + pad)
    }

    private fun invalidateRect(l: Float, t: Float, r: Float, b: Float) {
        dirty.set(l.toInt() - 1, t.toInt() - 1, r.toInt() + 2, b.toInt() + 2)
        invalidate(dirty)
    }

    private fun invalidateSpaceKey() {
        val l = layout ?: return
        for (i in l.keys.indices) if (l.keys[i].type == KeyType.SPACE) invalidateKey(i)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // a fade that was running when the view was taken off the screen goes on (one step ends at once if there is none)
        startAnimation()
        // the exclusion rects are handed to the window when the view is attached: say them again for a view that was laid out before
        if (exclusionLeft.right > 0) ViewCompat.setSystemGestureExclusionRects(this, exclusionRects)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        themeAnimator.cancel()
        removeCallbacks(animateFrame)
        animating = false
        cancelAllPointers()
    }

    // ---- accessibility: every key is a virtual view, so TalkBack can explore and activate them ----

    private val a11y = KeyAccessibility()

    init {
        ViewCompat.setAccessibilityDelegate(this, a11y)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = a11y.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        a11y.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    private inner class KeyAccessibility : ExploreByTouchHelper(this@KeyboardView) {
        private val bounds = Rect()

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            for (i in 0 until geometry.keyCount) {
                if (x >= geometry.left[i] && x <= geometry.right[i] && y >= geometry.top[i] && y <= geometry.bottom[i]) return i
            }
            return INVALID_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            for (i in 0 until minOf(geometry.keyCount, layout?.keys?.size ?: 0)) virtualViewIds.add(i)
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val key = layout?.keys?.getOrNull(id)
            if (key == null || id >= geometry.keyCount) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            node.contentDescription = describe(key)
            node.className = "android.widget.Button"
            bounds.set(geometry.left[id].toInt(), geometry.top[id].toInt(), geometry.right[id].toInt(), geometry.bottom[id].toInt())
            node.setBoundsInParent(bounds)
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.isClickable = true
            if (key.type == KeyType.SHIFT) {
                node.isCheckable = true
                node.isChecked = shift.state != ShiftState.OFF
            }
            // the swipe left of the letter area, for people who do not use gestures
            if (key.type == KeyType.DELETE) {
                node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_DELETE_WORD, resources.getString(R.string.key_delete_word)))
            }
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            val key = layout?.keys?.getOrNull(id) ?: return false
            if (action == ACTION_DELETE_WORD && key.type == KeyType.DELETE) {
                gestureHost.onDeleteWord()
                return true
            }
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            when (key.type) {
                KeyType.SHIFT -> {
                    val before = shift.state
                    shift.onShiftDown()
                    shift.onShiftUp(SystemClock.uptimeMillis())
                    if (before != shift.state) {
                        onShiftVisualChange()
                        listener?.onShiftChanged(shift.state)
                        invalidateRoot()
                    }
                }
                KeyType.DELETE -> listener?.onDelete(0)
                else -> {
                    shift.onOtherKeyDown()
                    commitKey(key)
                }
            }
            sendEventForVirtualView(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            return true
        }

        private fun describe(key: KeyDef): String {
            val res = resources
            return when (key.type) {
                KeyType.SHIFT -> res.getString(
                    when (shift.state) {
                        ShiftState.OFF -> R.string.key_shift
                        ShiftState.ONCE -> R.string.key_shift_on
                        ShiftState.LOCKED -> R.string.key_shift_locked
                    },
                )
                KeyType.DELETE -> res.getString(R.string.key_delete)
                KeyType.SPACE -> if (spaceLabel.isEmpty()) res.getString(R.string.key_space) else res.getString(R.string.key_space_language, spaceLabel)
                KeyType.COMMA -> res.getString(R.string.key_comma)
                KeyType.PERIOD -> res.getString(R.string.key_period)
                KeyType.ENTER -> res.getString(
                    when (enterAction.kind) {
                        EnterKind.GO -> R.string.key_go
                        EnterKind.SEARCH -> R.string.key_search
                        EnterKind.SEND -> R.string.key_send
                        EnterKind.NEXT -> R.string.key_next
                        EnterKind.PREVIOUS -> R.string.key_previous
                        EnterKind.DONE -> R.string.key_done
                        else -> R.string.key_enter
                    },
                ).let { if (enterAction.kind == EnterKind.CUSTOM && !enterAction.label.isNullOrEmpty()) enterAction.label!! else it }
                KeyType.LAYER_SWITCH -> res.getString(
                    when (key.target) {
                        LayerKind.SYMBOLS1 -> R.string.key_symbols
                        LayerKind.SYMBOLS2 -> R.string.key_more_symbols
                        LayerKind.NUMERIC, LayerKind.PHONE -> R.string.key_numbers
                        else -> R.string.key_letters
                    },
                )
                KeyType.LANGUAGE_SWITCH -> res.getString(R.string.key_language)
                KeyType.MIC -> res.getString(
                    when (micPhase) {
                        DictationPhase.CONNECTING, DictationPhase.LISTENING -> R.string.key_mic_stop
                        DictationPhase.WORKING -> R.string.key_mic_cancel
                        else -> R.string.key_mic
                    },
                )
                else -> key.labelFor(shift.isUpperCase).ifEmpty { key.text }
            }
        }
    }

    private object NoGestures : GestureHost

    companion object {
        const val MAX_POINTERS = 10

        /** Custom accessibility action of the delete key: delete the previous word. */
        const val ACTION_DELETE_WORD = 0x4B_0001
        private const val MAX_POPUP_COLS = 7

        /** A swipe starts once the finger is this many touch slops (the system's tap tolerance) from where it went down, at least. */
        private const val SWIPE_SLOP_TOUCH_SLOPS = 3f

        /** The swipe trail: points kept, the fewest dp between two of them, how long a point lives, its width and strongest opacity. */
        private const val TRAIL_CAPACITY = 64
        private const val TRAIL_MIN_STEP_DP = 3f
        private const val TRAIL_LIFE_MS = 240L
        private const val TRAIL_WIDTH_DP = 5f
        private const val TRAIL_MAX_ALPHA = 0.8f

        /** System gesture exclusion: width of the strip at each edge, and the most height per edge the system honours. */
        private const val EXCLUSION_EDGE_DP = 32f
        private const val EXCLUSION_MAX_HEIGHT_DP = 200f
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_SLOW_MS = 70L
        private const val REPEAT_FAST_MS = 35L
        private const val PRESS_IN_MS = 40f
        private const val PRESS_OUT_MS = 140f

        /** Frame spacing of the mic key's halo and spinner, and the spinner's turn time. */
        private const val MIC_FRAME_MS = 33L
        private const val SPIN_PERIOD_MS = 900L

        /** The mic key's colour for a problem, on a dark and on a light key. */
        private const val WARM_DARK = 0xFFFFA070.toInt()
        private const val WARM_LIGHT = 0xFFC2410C.toInt()

        /** Size of a key's flick hint relative to the key's own text size, and its strongest opacity (the theme's hint colour). */
        private const val FLICK_TEXT = 0.46f
        private const val FLICK_MAX_ALPHA = 0.9f
        private const val ROLE_NORMAL: Byte = 0
        private const val ROLE_SPECIAL: Byte = 1
        private const val ROLE_ACCENT: Byte = 2
    }
}
