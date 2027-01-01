package io.github.namanwtf.kaon.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import io.github.namanwtf.kaon.ime.InputViewEvents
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

    /**
     * "Learn how you type": which key a touch goes down on, and the taps it learns from; null = the keyboard's own detection.
     * Bound again after every layout pass, with the page's [geometryVariant] and [touchKeyId] (whole or split, the key set).
     */
    var touchKeys: io.github.namanwtf.kaon.keyboard.touch.TouchKeys? = null
        set(value) {
            field = value
            layout?.let { l -> if (laidOutWidth > 0) value?.bind(l, geometry, geometry.areaWidth / density, geometryVariant, touchIdOf) }
        }
    private val touchIdOf: (Int) -> Int = { touchKeyId(it) }

    /** Called with every theme the view applies, including each step of a fade (the suggestion strip follows along). */
    var themeObserver: ((KeyboardTheme) -> Unit)? = null

    // ---- settings ----

    var keyPreviewEnabled = true
    var longPressDelayMs = 350L

    /** "Key label size" in percent (80..140): letters, digits, hint words, popups and previews scale with it; 100 is 0.1.13. */
    var labelSizePercent = 100
        set(value) {
            val v = value.coerceIn(LabelSize.MIN, LabelSize.MAX)
            if (field != v) {
                field = v
                needsRelayout = true
                requestLayout()
                invalidate()
            }
        }

    /**
     * The lighter keyboard ([LightMode]): nothing animates (the keys and hints change at once, the flick cue does not rise, no
     * swipe trail, a still mic halo and no spinner).
     */
    var lightMode = false

    /** "Faster held backspace": a gentler start that speeds up over about two seconds. Off: the pacing the key has always had. */
    var fasterBackspace = false

    /**
     * "Show a stop button while dictating" (Settings, Voice typing): while the microphone is starting or recording, the mic key
     * shows a stop square instead of the microphone (the halo still follows the voice). Off: the key of 0.1.32.
     */
    var micStopGlyph = false
        set(v) {
            if (field != v) {
                field = v
                if (micKeyIndex >= 0) invalidateKey(micKeyIndex)
                if (micPhase == DictationPhase.LISTENING) startAnimation() // a halo at rest moves again as in 0.1.32 once off
            }
        }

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

    /** Text on the space bar: the language's own name; empty for none. */
    var spaceLabel: String = ""
        set(value) {
            if (field == value) return
            field = value
            if (!settingBar) spaceTextChanged()
        }

    private var settingBar = false

    /** Sets everything the space bar shows at once, so it is fitted and redrawn once, not once per part. */
    fun setSpaceBar(label: String, variant: String, description: String) {
        spaceDescription = description
        val changed = label != spaceLabel || variant != spaceVariant
        settingBar = true
        spaceLabel = label
        spaceVariant = variant
        settingBar = false
        if (changed) spaceTextChanged()
    }

    /** The layout, small and lighter after the name; only set when another enabled layout is of the same language. */
    var spaceVariant: String = ""
        set(value) {
            if (field == value) return
            field = value
            if (!settingBar) spaceTextChanged()
        }

    /** What a screen reader says for the space bar (without "Space, "); empty uses [spaceLabel]. */
    var spaceDescription: String = ""
        set(value) {
            field = value
            a11y.invalidateRoot()
        }

    /** The one-handed side button and a big screen keep the keys' rows tall: 1 on a phone (see [BigScreen.rowBoost]). */
    private var rowBoost = 1f

    /** Row height factor for a big screen; set by [BigScreenFrame] before each measure. */
    fun setRowBoost(boost: Float) {
        val b = boost.coerceIn(1f, BigScreen.MAX_BOOST)
        if (b != rowBoost) {
            rowBoost = b
            needsRelayout = true
        }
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
    private var flickShownCaps = arrayOfNulls<String>(0)
    private var flickSize = FloatArray(0)

    private val textPlan = KeyTextPlan()
    private var wordInkAbove = 0f
    private var wordInkBelow = 0f
    private val inkRect = Rect()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val flickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The key outline of the theme; a stroke width of 0 draws none. */
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0f }
    private val variantPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fm = Paint.FontMetrics()
    private val clip = Rect()
    private val dirty = Rect()

    private var typeface: Typeface = Typeface.DEFAULT
    private var cornerRadius = 0f
    /** How far the ink of a digit reaches above its baseline, per unit of size (measured with the text plan). */
    private var digitInkAbove = KeyTextPlan.LATIN.digitAbove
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

    /** Finger travel (px) from where a key of a flick layout went down that makes it a flick. */
    private var flickSlop = 0f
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
        val emoji = load(R.drawable.ic_tb_emoji)

        /** The icons of the action entries of a popup ([PopupActions]), tinted when drawn (see [drawPopupIcon]). */
        val popupSettings = load(R.drawable.ic_tb_settings)
        val popupEmoji = load(R.drawable.ic_tb_emoji)
        val popupKeyboards = load(R.drawable.ic_key_globe)
        val popupClipboard by lazy(LazyThreadSafetyMode.NONE) { load(R.drawable.ic_tb_clipboard) } // only with the clipboard history on
        val special = listOf(shift, shiftFilled, backspace, globe, exit, emoji)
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

        /** When [longPress] and [repeat] are due (uptime ms; 0: not posted), to post them again after a hold ([holdTouches]). */
        var longPressAt = 0L
        var repeatAt = 0L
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

        /** A key of a flick layout ([KeyboardLayout.flicks]): no gesture, no swipe; [flickDir] is the direction so far, or -1. */
        var flick = false
        var flickDir = -1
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
        if (newLayout === baseLayout) return
        baseLayout = newLayout
        show(newLayout, inMeasure = false)
    }

    /** Shows [base], split or whole as [setSplit] last said; [inMeasure]: called from a measure, which lays out anyway. */
    private fun show(base: KeyboardLayout, inMeasure: Boolean) {
        val s = if (splitWanted) splitOf(base) else null
        split = s
        val newLayout = s?.layout ?: base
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
        wordInkAbove = 0f
        wordInkBelow = 0f
        flickFader.reset(n)
        if (flickShownLower.size < n) {
            flickShownLower = arrayOfNulls(n)
            flickShownUpper = arrayOfNulls(n)
            flickShownCaps = arrayOfNulls(n)
            flickSize = FloatArray(n)
        } else {
            flickShownLower.fill(null)
            flickShownUpper.fill(null)
            flickShownCaps.fill(null)
        }
        layoutVersion++
        applyFlickWords(newLayout)
        for (i in 0 until n) {
            roleOf[i] = when (newLayout.keys[i].type) {
                KeyType.SHIFT, KeyType.DELETE, KeyType.LAYER_SWITCH, KeyType.LANGUAGE_SWITCH, KeyType.MIC, KeyType.EMOJI -> ROLE_SPECIAL
                KeyType.ENTER -> ROLE_ACCENT
                else -> ROLE_NORMAL
            }
        }
        micKeyIndex = newLayout.keys.indexOfFirst { it.type == KeyType.MIC }
        // the language's name goes on one space bar: the larger piece when the bar is cut in two
        spaceLabelKey = SplitLayouts.labelledSpace(newLayout)
        needsRelayout = true
        if (!inMeasure) requestLayout()
        invalidate()
    }

    // ---- split keyboard (see SplitLayout): the frame says when, the view shows the split form of every page that has one ----

    private var baseLayout: KeyboardLayout? = null
    private var split: SplitLayout? = null
    private var splitWanted = false
    private var spaceLabelKey = -1
    private val splitCache = java.util.IdentityHashMap<KeyboardLayout, SplitLayout>()

    /**
     * Split the keyboard or make it whole again. Called by [BigScreenFrame] before it measures this view, from the window's
     * size; a page that has no split form (a number pad) stays whole. The keys are laid out again in the same measure.
     */
    fun setSplit(on: Boolean) {
        if (on == splitWanted) return
        splitWanted = on
        needsRelayout = true
        // the measure that follows must reach onMeasure even with the same width (no requestLayout from inside a measure)
        forceLayout()
        baseLayout?.let { show(it, inMeasure = true) }
    }

    /** Whether the page being shown has a split form (a number pad or the 12 keys have none), for the frame's choice of width. */
    val splittable: Boolean get() = baseLayout?.let { SplitLayouts.splits(it) } == true

    /**
     * The whole page the keys come from: [currentLayout] itself, or the page it is the split form of. Anything that gives a
     * key a meaning from its place on the page (the symbol a swipe down types) asks this page, with [stableKeyId].
     */
    val wholeLayout: KeyboardLayout? get() = baseLayout

    /** True while the keys are shown split. */
    val isSplit: Boolean get() = split != null

    /** "Repeat the middle keys": a key the middle of a row cuts in two is on both halves (see [SplitLayout]). */
    var splitRepeatMiddle = true
        set(value) {
            if (field == value) return
            field = value
            splitCache.clear()
            val base = baseLayout
            if (splitWanted && base != null) show(base, inMeasure = false)
        }

    /**
     * "Space between the halves": how wide each half is ([SplitSizing.halfDp]). The keys and their arrangement stay the same,
     * so [geometryVariant] does not change with it (only their size does, like the key height).
     */
    var splitGap = SplitGap.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            if (split != null) {
                needsRelayout = true
                requestLayout()
            }
        }

    private fun splitOf(base: KeyboardLayout): SplitLayout? {
        splitCache[base]?.let { return it }
        val made = SplitLayouts.build(base, splitRepeatMiddle) ?: return null
        if (splitCache.size >= SPLIT_CACHE) splitCache.clear()
        splitCache[base] = made
        return made
    }

    /**
     * The geometry variant the keys are in now, for data kept per geometry (a touch model). Contract:
     * - "kind.hash": kind is [SplitLayouts.VARIANT_FULL] for the whole keyboard (one-handed mode and any width included),
     *   [SplitLayouts.VARIANT_SPLIT] or [SplitLayouts.VARIANT_SPLIT_REPEAT]; hash is 8 hex digits of the keys as drawn
     *   ([SplitLayouts.variantOf]).
     * - It changes whenever the key set or its arrangement changes (number row on or off, a password, email or url field's
     *   keys, the mic, emoji or globe key, split or not, repeated middle keys or not), so a key id below never means two
     *   different keys under one variant.
     * - It is the same for the same page and geometry across rebuilds, recreation of the service, processes and app updates
     *   that do not change the keys. It does not change with the keyboard's size or place on screen (height, one-handed
     *   side, the width on a big screen).
     * - It does not name the layout: key data by the page's id ([KeyboardLayout.id]) and the variant together.
     */
    val geometryVariant: String
        get() {
            val shown = layout ?: return SplitLayouts.VARIANT_FULL
            if (variantPage !== shown) {
                variantPage = shown
                variantName = SplitLayouts.variantOf(split?.variant ?: SplitLayouts.VARIANT_FULL, shown)
            }
            return variantName
        }
    private var variantPage: KeyboardLayout? = null
    private var variantName = SplitLayouts.VARIANT_FULL

    /**
     * A key id that does not depend on the geometry: the index of key [index] of the page being shown in the whole page
     * ([wholeLayout]). Both copies of a repeated key and both pieces of the space bar have the id of the one key they come
     * from: use it for what a key means, and [touchKeyId] for where it is pressed.
     */
    fun stableKeyId(index: Int): Int = split?.source?.getOrNull(index) ?: index

    /**
     * An id for the physical key [index] on screen, for data about how it is pressed (a touch model), under
     * [geometryVariant]. Contract: the key's [stableKeyId] for a key drawn once and for the left copy of a repeated key or
     * the left piece of the space bar; for the right copy or piece, the number of keys of [wholeLayout] plus its
     * [stableKeyId]. So it is unique among the keys on screen (the two copies of G, of V and the two space pieces are pressed
     * by opposite thumbs and have their own ids), equal to the key's index on a whole keyboard, and the same for the same
     * key across rebuilds and recreation while the variant is the same.
     */
    fun touchKeyId(index: Int): Int {
        val s = split ?: return index
        val id = s.source.getOrNull(index) ?: return index
        return if (s.second[index]) s.base.keys.size + id else id
    }

    /**
     * One-handed mode, as applied: never on a screen that splits (the two halves are already under the two thumbs), for a
     * number pad shown whole there too.
     */
    private val handed: OneHandedMode get() = if (splitWanted) OneHandedMode.OFF else oneHanded

    /** Applies [newTheme]; with [animate] the colours fade over a fifth of a second. */
    fun setTheme(newTheme: KeyboardTheme, animate: Boolean) {
        themeAnimator.cancel()
        if (!animate || lightMode || !isAttachedToWindow || newTheme == theme) {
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
        val l = level.coerceIn(0f, 1f)
        micLevelTarget = l
        // with the stop button (micStopGlyph), through silence the halo is at rest and no frame is drawn: only a level that
        // moves it starts them again. Without it, every report starts the frames, as in 0.1.32.
        if (micPhase == DictationPhase.LISTENING && (!micStopGlyph || l > MIC_REST || micLevelShown > MIC_REST)) startAnimation()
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

    /**
     * Draw the small digit in the corner of the keys that carry one (the top row of a letters page: the digit a swipe down or
     * a long press types). Only the drawing: the digit stays on the key ([KeyDef.hint]), so the swipe down and the long-press
     * popup type it either way, and the flick words and their places are the same with and without it. Off by default
     * ([io.github.namanwtf.kaon.settings.KaonPrefs.Defaults.TOP_ROW_NUMBER_HINTS]); on draws them as 0.1.24 did.
     */
    var digitHintsVisible = io.github.namanwtf.kaon.settings.KaonPrefs.Defaults.TOP_ROW_NUMBER_HINTS
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** The corner hint of [key] as it is drawn, or null when none is drawn (see [digitHintsVisible]). */
    private fun drawnHint(key: KeyDef): String? {
        val h = key.hint ?: return null
        val digit = h.length == 1 && h[0] in '0'..'9'
        return if (digit && !digitHintsVisible) null else h
    }

    /** Draw the predicted words on their keys (they are inserted either way). */
    var flickHintsVisible = true
        set(value) {
            if (field != value) {
                field = value
                // the letters make room for the words (or take it back): the plan, not a new layout
                if (laidOutWidth > 0) {
                    computeTextPlan()
                    refitFlickHints()
                    invalidate()
                }
                startAnimation()
            }
        }

    /**
     * The word a flick up on key [keyIndex] inserts, or null if it inserts none (the flick is then a plain press of the key).
     * What you see is what you get: the word the strip offers is inserted, except while a different, older word is still
     * drawn on that key in clear strength (the first 90 ms after the text changed, before it has faded out). Then the key is
     * typed instead of a word that is not the one on screen. A word that is not drawn yet is inserted at once, as it always
     * was, and the cue bubble shows it while the finger is down.
     */
    fun flickWordFor(keyIndex: Int): String? {
        val wanted = flickFader.wanted.getOrNull(keyIndex) ?: return null
        if (!flickHintsVisible || !textPlan.hintFits) return wanted
        val shown = flickFader.shown[keyIndex]
        if (shown != null && shown != wanted && flickFader.level[keyIndex] >= FLICK_SEEN_LEVEL) return null
        return wanted
    }

    /** The hint word drawn on key [keyIndex] (as fitted to the key, shift off) and how opaque it is, 0..1; for tests. */
    fun flickHintShown(keyIndex: Int): String? = flickShownLower.getOrNull(keyIndex)
    internal fun flickHintShownFor(keyIndex: Int, state: ShiftState): String? = flickTextFor(keyIndex, state)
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
        val rowH = KeyboardMetrics.rowHeightPx(density, heightPercent, rows, resources.displayMetrics.heightPixels, rowBoost)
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
        rowHeight = KeyboardMetrics.rowHeightPx(density, heightPercent, rows, resources.displayMetrics.heightPixels, rowBoost)
        val oh = handed
        val areaWidth = if (oh == OneHandedMode.OFF) w.toFloat() else w * KeyboardMetrics.ONE_HANDED_WIDTH
        val areaLeft = if (oh == OneHandedMode.RIGHT) w - areaWidth else 0f
        sideLeft = if (oh == OneHandedMode.RIGHT) 0f else areaWidth
        sideRight = if (oh == OneHandedMode.RIGHT) areaLeft else w.toFloat()
        val s = split
        if (s == null) geometry.layout(l, w.toFloat(), areaLeft, areaWidth, rowHeight, hGap, vGap, padH, padTop)
        else {
            val unit = SplitSizing.halfPx(areaWidth - 2f * padH, density, splitGap) / s.maxHalf
            geometry.layoutSplit(s, w.toFloat(), areaLeft, areaWidth, rowHeight, hGap, vGap, padH, padTop, unit, unit * SplitSizing.REACH_KEYS)
        }
        touchKeys?.bind(l, geometry, areaWidth / density, geometryVariant, touchIdOf)
        hysteresis = rowHeight * 0.22f
        swipeSlop = maxOf(rowHeight * 0.9f, SWIPE_SLOP_TOUCH_SLOPS * touchSlop)
        longPressSlop = maxOf(rowHeight * 0.45f, 2f * touchSlop)
        flickSlop = maxOf(rowHeight * 0.3f, 1.5f * touchSlop)
        baseTextSize = LabelSize.letterSize(rowHeight, labelSizePercent)
        cornerRadius = theme.cornerRadiusFraction * (rowHeight - vGap)
        computeTextSizes(l)
        computeTextPlan()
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

    /** How far the letters, digits and hint words of this page reach above and below their baselines, measured in the real font. */
    private fun computeTextPlan() {
        val l = layout ?: return
        val ref = 100f
        textPaint.typeface = typeface
        textPaint.textSize = ref
        var above = 0f
        var below = 0f
        var digit = 0f
        var hasDigit = false
        for (k in l.keys) {
            if (k.type != KeyType.LETTER) continue
            for (label in arrayOf(k.label, k.shiftedLabel)) {
                if (label.isEmpty()) continue
                textPaint.getTextBounds(label, 0, label.length, inkRect)
                above = maxOf(above, -inkRect.top / ref)
                below = maxOf(below, inkRect.bottom / ref)
            }
            val h = k.hint
            if (h != null) {
                hasDigit = true
                textPaint.getTextBounds(h, 0, h.length, inkRect)
                digit = maxOf(digit, -inkRect.top / ref)
            }
        }
        // the hint words are drawn with the same font: the Latin sample, the script of this layout, and the words on the keys
        var hintAbove = 0f
        var hintBelow = 0f
        fun measureHint(text: String) {
            textPaint.getTextBounds(text, 0, text.length, inkRect)
            hintAbove = maxOf(hintAbove, -inkRect.top / ref)
            hintBelow = maxOf(hintBelow, inkRect.bottom / ref)
        }
        measureHint(HINT_INK_SAMPLE)
        for (script in scriptsOf(l)) measureHint(HINT_SCRIPT_SAMPLES[script] ?: continue)
        for (w in flickWords) measureHint(w.word)
        hintAbove = maxOf(hintAbove, wordInkAbove)
        hintBelow = maxOf(hintBelow, wordInkBelow)
        textPaint.getFontMetrics(fm)
        val letterMid = -(fm.ascent + fm.descent) * 0.5f / ref
        hintPaint.typeface = typeface
        hintPaint.textSize = ref
        hintPaint.getFontMetrics(fm)
        val digitAscent = -fm.ascent / ref
        val latin = KeyTextPlan.LATIN
        val ink = KeyTextPlan.Ink(
            maxOf(above, latin.letterAbove), maxOf(below, latin.letterBelow), maxOf(digit, latin.digitAbove),
            maxOf(hintAbove, latin.hintAbove), maxOf(hintBelow, latin.hintBelow),
            letterMid, digitAscent,
        )
        digitInkAbove = ink.digitAbove
        textPlan.compute(rowHeight - vGap, density, baseTextSize, flickHintsVisible, hasDigit, ink)
    }

    /** The scripts the letters of [l] are written in (Latin is always measured). Not on the draw path. */
    private fun scriptsOf(l: KeyboardLayout): Set<Character.UnicodeScript> {
        val out = java.util.EnumSet.noneOf(Character.UnicodeScript::class.java)
        for (k in l.keys) {
            if (k.type != KeyType.LETTER || k.label.isEmpty()) continue
            val script = Character.UnicodeScript.of(k.label.codePointAt(0))
            if (script in HINT_SCRIPT_SAMPLES) out.add(script)
        }
        return out
    }

    /**
     * The ink of the words on the keys can reach further than the samples (a stacked mark, a long descender): when it does, the
     * plan is made again, once, for this page. The reach only grows until the next page, so the letters never move back and forth.
     */
    private fun growWordInk(words: List<FlickWord>) {
        if (laidOutWidth <= 0 || words.isEmpty()) return
        val ref = 100f
        textPaint.typeface = typeface
        textPaint.textSize = ref
        var above = wordInkAbove
        var below = wordInkBelow
        for (w in words) {
            textPaint.getTextBounds(w.word, 0, w.word.length, inkRect)
            above = maxOf(above, -inkRect.top / ref)
            below = maxOf(below, inkRect.bottom / ref)
        }
        if (above > wordInkAbove + 0.005f || below > wordInkBelow + 0.005f) {
            wordInkAbove = above
            wordInkBelow = below
            computeTextPlan()
            refitFlickHints()
            invalidate()
        }
    }

    // where the letter and the digit of key [i] are drawn (see KeyTextPlan); filled by placeLetter, read at once
    private var placedLetterSize = 0f
    private var placedLetterBase = 0f
    private var placedDigitSize = 0f
    private var placedDigitBase = 0f

    /**
     * Places the letter and the digit of key [i]: the plain placement (where they always were), blended towards the word
     * placement by how much of its word the key shows. No allocation.
     */
    private fun placeLetter(i: Int, key: KeyDef, top: Float, bottom: Float, size: Float, state: ShiftState) {
        // a key whose digit is not drawn sits where a key without one does (nothing above the letter to clear)
        val adjusted = textPlan.plainAdjusted && drawnHint(key) != null
        val keyH = bottom - top
        var ls = if (adjusted) minOf(size, textPlan.plainLetterSize) else size
        var lb: Float
        var ds: Float
        var db: Float
        if (adjusted) {
            lb = top + textPlan.plainLetterBaseline
            ds = textPlan.plainDigitSize
            db = top + textPlan.plainDigitBaseline
        } else {
            textPaint.textSize = ls
            textPaint.getFontMetrics(fm)
            lb = top + keyH * 0.5f - (fm.ascent + fm.descent) * 0.5f
            ds = baseTextSize * 0.5f
            hintPaint.textSize = ds
            hintPaint.getFontMetrics(fm)
            db = top - fm.ascent + 0.08f * keyH
        }
        if (textPlan.hintFits && i < flickFader.level.size) {
            val lv = flickFader.level[i]
            if (lv > 0f && flickTextFor(i, state) != null) {
                ls += (minOf(size, textPlan.letterSize) - ls) * lv
                lb += (top + textPlan.letterBaseline - lb) * lv
                ds += (textPlan.digitSize - ds) * lv
                db += (top + textPlan.digitBaseline - db) * lv
            }
        }
        placedLetterSize = ls
        placedLetterBase = lb
        placedDigitSize = ds
        placedDigitBase = db
    }

    private fun fitSize(label: String, type: KeyType, maxWidth: Float): Float {
        if (label.isEmpty()) return 0f
        var size = fitAdvance(label, type, maxWidth)
        // then, above 100 %, the ink: a vowel sign or virama on its own ("ू", "्") is drawn around a small advance and reaches
        // past it at a bigger letter size. At 100 % (and below) every label keeps the size of 0.1.13
        if (labelSizePercent <= 100) return size
        textPaint.textSize = size
        var guard = 0
        while (inkHalfWidth(label) * 2f > maxWidth && guard++ < 8) {
            size *= 0.9f
            textPaint.textSize = size
        }
        return size
    }

    /** The size of 0.1.13: the label's advance fits [maxWidth]. */
    private fun fitAdvance(label: String, type: KeyType, maxWidth: Float): Float {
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

    /** How far the label's ink reaches from its centre, drawn centred on its advance as the keys draw it, at the paint's size. */
    private fun inkHalfWidth(label: String): Float {
        textPaint.getTextBounds(label, 0, label.length, inkRect)
        val half = textPaint.measureText(label) / 2f
        return maxOf(half - inkRect.left, inkRect.right - half)
    }

    /** For tests: the size of key [i]'s label ([upper] when shifted), and what the advance alone (0.1.13) would make it. */
    internal fun labelSizeForTest(i: Int, upper: Boolean): Pair<Float, Float> {
        val k = layout!!.keys[i]
        val label = if (upper) k.shiftedLabel else k.label
        textPaint.typeface = typeface
        val advance = if (label.isEmpty()) 0f else fitAdvance(label, k.type, geometry.keyWidth(i) * 0.84f)
        return (if (upper) sizeUpper[i] else sizeLower[i]) to advance
    }

    private fun publishLetterKeys() {
        val host = swipeHost ?: return
        val l = layout ?: return
        if (laidOutWidth <= 0) return
        val letters = ArrayList<String>()
        val alternates = ArrayList<List<String>>()
        val idx = ArrayList<Int>()
        // split: each letter once, where it is on the whole keyboard (swipe strokes are mapped there too, see swipeX)
        val second = split?.second
        for (i in l.keys.indices) if (l.keys[i].type == KeyType.LETTER && second?.getOrNull(i) != true) {
            val k = l.keys[i]
            letters += k.text
            alternates += if (k.shiftedText != k.text) listOf(k.shiftedText) + k.popups else k.popups
            idx += i
        }
        val n = idx.size
        val le = FloatArray(n); val to = FloatArray(n); val ri = FloatArray(n); val bo = FloatArray(n)
        for (j in 0 until n) {
            val i = idx[j]
            le[j] = geometry.unsplitLeft(i); to[j] = geometry.top[i]; ri[j] = geometry.unsplitRight(i); bo[j] = geometry.bottom[i]
        }
        host.onLetterKeys(LetterKeyGeometry(letters, le, to, ri, bo, width.toFloat(), height.toFloat(), l.id, alternates))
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

    /** The word a swipe in progress would type, above the finger ("Show the word as you swipe"); set by the swipe host. */
    private val swipeBubble = SwipeWordBubble()

    /** The word shown above the finger (for tests), or null. */
    internal val swipePreviewWord: String? get() = swipeBubble.word

    /** Where the word above the finger is drawn (for tests), and whether it went below the finger. */
    internal val swipePreviewBounds: android.graphics.RectF get() = swipeBubble.bounds
    internal val swipePreviewBelow: Boolean get() = swipeBubble.below

    /**
     * Shows [word] above the finger while a swipe is under way; null hides it. A word that arrives after the finger lifted is
     * not shown.
     */
    fun showSwipePreview(word: String?) {
        val w = word?.takeIf { swipeUnderWayAny() }
        if (swipeBubble.visible) invalidateBubble()
        if (swipeBubble.set(w)) placeBubble()
    }

    private fun swipeUnderWayAny(): Boolean {
        for (o in trackers) if (o.active && o.swipeCandidate && o.swiping) return true
        return false
    }

    private fun placeBubble() {
        if (!swipeBubble.visible || trailSize == 0) return
        val last = (trailFirst + trailSize - 1) % TRAIL_CAPACITY
        swipeBubble.place(trailX[last], trailY[last], baseTextSize * 1.05f, textPaint.typeface, density, rowHeight * 1.0f, 0f, width.toFloat(), -top.toFloat() + 2f * density)
        invalidateBubble()
    }

    private fun invalidateBubble() {
        val b = swipeBubble.bounds
        if (!b.isEmpty) invalidateRect(b.left, b.top, b.right, b.bottom)
    }

    private fun hideBubble() {
        if (swipeBubble.visible) invalidateBubble()
        swipeBubble.set(null)
    }

    /** Points of the trail right now (for tests). */
    internal val trailPoints: Int get() = if (trailShown) trailSize else 0

    /** The trail is drawn: not while a lift would be a flick up (the word rising above the key is what the finger is doing). */
    internal val trailVisible: Boolean get() = trailShown && trailSize > 1 && cueKey < 0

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
    private val exclusionList = ArrayList<Rect>(2)

    /**
     * Keeps the system's back gesture off the left and right edge strips of the keys (a slide that starts at the first or
     * last key of a row, swipe typing from `q` or `p`, a slide towards the middle from the delete key), where the gesture
     * navigation would otherwise take the touch. The system honours at most [EXCLUSION_MAX_HEIGHT_DP] per edge, so the strips
     * cover the lowest rows up to that height. API 29 and later; does nothing before.
     */
    private fun updateGestureExclusion(w: Int, h: Int, leftEdge: Boolean, rightEdge: Boolean) {
        if (w <= 0 || h <= 0) return
        val edge = minOf(EXCLUSION_EDGE_DP * density, w / 4f).toInt()
        val bottom = (h - padBottom).toInt().coerceIn(0, h)
        val top = maxOf(padTop.toInt(), bottom - (EXCLUSION_MAX_HEIGHT_DP * density).toInt()).coerceIn(0, bottom)
        // an edge of the keys that is not at the edge of the window (a centred or side-hugging keyboard on a big screen) has
        // no back gesture to keep off it
        val l = if (leftEdge) edge else 0
        val r = if (rightEdge) w - edge else w
        if (exclusionLeft.right == l && exclusionLeft.top == top && exclusionLeft.bottom == bottom && exclusionRight.left == r) return
        exclusionLeft.set(0, top, l, bottom)
        exclusionRight.set(r, top, w, bottom)
        exclusionList.clear()
        if (leftEdge) exclusionList += exclusionLeft
        if (rightEdge) exclusionList += exclusionRight
        ViewCompat.setSystemGestureExclusionRects(this, exclusionList)
    }

    /** True when this view's left (right) edge is the window's: the keyboard is not centred or hugging the other side. */
    private fun touchesWindowEdge(left: Boolean): Boolean {
        val p = parent as? View ?: return true
        val slack = density
        return if (left) this.left <= p.paddingLeft + slack else this.right >= p.width - p.paddingRight - slack
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateGestureExclusion(right - left, bottom - top, touchesWindowEdge(true), touchesWindowEdge(false))
    }

    /** The strips handed to the system (for tests): empty on a side that is not at the window's edge. */
    internal fun gestureExclusionStrips(): List<Rect> = exclusionList.map { Rect(it) }

    // ---- drawing ----

    private val backgroundPaint = Paint()

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        canvas.getClipBounds(clip)
        // only within the view: the column above lets previews rise into the strip (clipChildren = false), so drawColor here
        // would fill the strip as well and hide the suggestions under the keys' background
        // a theme with a backdrop (gradient, texture, photo) leaves this clear: its column draws the picture behind everything
        backgroundPaint.color = theme.paintedBackground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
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
        if (handed != OneHandedMode.OFF) drawSideButton(canvas)
        if (trailVisible) drawTrail(canvas)
        if (swipeBubble.visible) swipeBubble.draw(canvas, theme.previewFill, theme.previewText)
        drawOverlays(canvas, l, shifted)
        drawCue(canvas)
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
        val inset = level * PRESS_INSET_DP * density
        c.drawRoundRect(l + inset, t + inset, r - inset, b - inset, cornerRadius, cornerRadius, keyPaint)
        if (borderPaint.strokeWidth > 0f) {
            val h = borderPaint.strokeWidth * 0.5f
            c.drawRoundRect(l + inset + h, t + inset + h, r - inset - h, b - inset - h, cornerRadius, cornerRadius, borderPaint)
        }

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
            KeyType.EMOJI -> drawIcon(c, icons.emoji, cx, cy, r - l)
            KeyType.ENTER -> drawEnter(c, cx, cy, r - l, fg)
            KeyType.SPACE -> drawSpaceBar(c, i, l, t, r, b)
            else -> if (layout?.flicks(key) == true) drawFlickKey(c, key, i, l, t, r, b, fg) else {
                val label = key.labelFor(shifted)
                val letter = key.type == KeyType.LETTER
                if (label.isNotEmpty()) {
                    textPaint.color = fg
                    val size = if (shifted) sizeUpper[i] else sizeLower[i]
                    if (letter) {
                        // the letter, the digit and the flick word share one plan, so they never touch (see KeyTextPlan)
                        placeLetter(i, key, t, b, size, shift.state)
                        textPaint.textSize = placedLetterSize
                        c.drawText(label, cx, placedLetterBase, textPaint)
                    } else {
                        textPaint.textSize = size
                        drawCenteredText(c, label, cx, cy)
                    }
                }
                if (letter && textPlan.hintFits && flickFader.level[i] > 0f) drawFlickHint(c, i, cx, t, shifted)
                val hint = drawnHint(key)
                if (hint != null) {
                    hintPaint.color = theme.hintText
                    if (letter) {
                        if (label.isEmpty()) placeLetter(i, key, t, b, 0f, shift.state)
                        hintPaint.textSize = placedDigitSize
                        c.drawText(hint, digitRight(l, t, r, placedDigitBase, placedDigitSize), placedDigitBase, hintPaint)
                    } else {
                        hintPaint.textSize = baseTextSize * 0.5f
                        hintPaint.getFontMetrics(fm)
                        val base = t - fm.ascent + 0.08f * (b - t)
                        c.drawText(hint, digitRight(l, t, r, base, hintPaint.textSize), base, hintPaint)
                    }
                }
            }
        }
    }

    /**
     * Where the right edge of a key's corner digit goes: 12 % of the key's width in from its right edge, where it has always
     * been, unless the key's rounded corner would cut through the top of the digit (a key that shows a flick word lifts its
     * digit close to the top edge, and a pressed key shrinks a little, see [PRESS_INSET_DP]); then only as far further in as
     * keeps the whole digit on the key. Every other digit is drawn exactly where it was. No allocation.
     */
    private fun digitRight(l: Float, t: Float, r: Float, baseline: Float, size: Float): Float {
        val plain = r - 0.12f * (r - l)
        // the corner as drawn: Android caps a radius at half the key's shorter side
        val edge = PRESS_INSET_DP * density
        val radius = minOf(cornerRadius, (r - l) * 0.5f - edge)
        if (radius <= 0f) return plain
        val dy = baseline - digitInkAbove * size - (t + edge)
        if (dy >= radius) return plain
        val d = radius - maxOf(0f, dy)
        val cut = radius - kotlin.math.sqrt(maxOf(0f, radius * radius - d * d))
        return minOf(plain, r - edge - cut - DIGIT_CORNER_MARGIN_DP * density)
    }

    /**
     * A key of a flick layout: its label, and what a flick types around it, small and low contrast, where the finger goes for it
     * (left, up, right, down). No allocation.
     */
    private fun drawFlickKey(c: Canvas, key: KeyDef, i: Int, l: Float, t: Float, r: Float, b: Float, fg: Int) {
        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.5f
        textPaint.color = fg
        textPaint.textSize = minOf(sizeLower[i], (b - t) * 0.4f)
        drawCenteredText(c, key.label, cx, cy)
        flickPaint.color = theme.hintText
        flickPaint.textSize = minOf(baseTextSize * 0.5f, (b - t) * 0.22f)
        flickPaint.getFontMetrics(fm)
        val mid = cy - (fm.ascent + fm.descent) * 0.5f
        val p = key.popups
        val dx = (r - l) * 0.32f
        val dy = (b - t) * 0.3f
        for (d in 0 until minOf(p.size, FLICK_DIRECTIONS)) {
            if (PopupActions.isAction(p[d])) break // the comma's actions come after its directions, only on a hold
            val x = when (d) { 0 -> cx - dx; 2 -> cx + dx; else -> cx }
            val y = when (d) { 1 -> mid - dy; 3 -> mid + dy; else -> mid }
            c.drawText(p[d], x, y, flickPaint)
        }
    }

    /** The word a flick up on this key inserts: small, low contrast, at the bottom of the key, fading with [flickLevel]. */
    private fun drawFlickHint(c: Canvas, i: Int, cx: Float, top: Float, shifted: Boolean) {
        val text = flickTextFor(i, shift.state) ?: return
        flickPaint.textSize = flickSize[i]
        val cued = cueKey == i
        flickPaint.color = if (cued) theme.keyText else withAlpha(theme.hintText, flickFader.level[i] * FLICK_MAX_ALPHA)
        c.drawText(text, cx, top + textPlan.hintBaseline, flickPaint)
    }

    /** The hint of key [i] as it looks (and is inserted) for the shift state: nothing, first letter, or all capitals. */
    private fun flickTextFor(i: Int, state: ShiftState): String? = when (state) {
        ShiftState.OFF -> flickShownLower[i]
        ShiftState.ONCE -> flickShownUpper[i]
        ShiftState.LOCKED -> flickShownCaps[i]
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
        val half = minOf(rowHeight * 0.46f * LabelSize.iconScale(labelSizePercent), keyWidth * 0.6f) * 0.5f
        val animated = ValueAnimator.areAnimatorsEnabled() && !lightMode
        when (micPhase) {
            DictationPhase.LISTENING -> {
                val level = if (animated) micLevelShown else 0.35f
                val maxR = minOf(keyWidth, keyHeight - vGap) * 0.5f * 0.94f
                val r = half * 1.25f + (maxR - half * 1.25f) * level.coerceIn(0f, 1f)
                keyPaint.color = withAlpha(theme.accentKeyText, 0.22f)
                c.drawCircle(cx, cy, r, keyPaint)
                if (micStopGlyph) drawStopGlyph(c, cx, cy, half, theme.accentKeyText) else drawMicIcon(c, cx, cy, half, theme.accentKeyText)
            }
            DictationPhase.CONNECTING ->
                if (micStopGlyph) drawStopGlyph(c, cx, cy, half, theme.accentKeyText) else drawMicIcon(c, cx, cy, half, theme.accentKeyText)
            // the lighter keyboard: a still microphone in a still ring, not a spinner stopped mid-turn
            DictationPhase.WORKING -> if (lightMode) {
                micArc.set(cx - half * 0.85f, cy - half * 0.85f, cx + half * 0.85f, cy + half * 0.85f)
                keyPaint.style = Paint.Style.STROKE
                keyPaint.strokeWidth = maxOf(2f * density, half * 0.2f)
                keyPaint.color = withAlpha(theme.accentKeyText, 0.28f)
                c.drawArc(micArc, 0f, 360f, false, keyPaint)
                keyPaint.style = Paint.Style.FILL
                keyPaint.strokeWidth = 0f
                drawMicIcon(c, cx, cy, half * 0.7f, theme.accentKeyText)
            } else {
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
                val warm = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.micProblem(theme)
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

    /** The stop square of [micStopGlyph]: a rounded square about the size of the microphone's capsule, in [tint]. */
    private fun drawStopGlyph(c: Canvas, cx: Float, cy: Float, half: Float, tint: Int) {
        val h = half * STOP_GLYPH_HALF
        keyPaint.color = tint
        c.drawRoundRect(cx - h, cy - h, cx + h, cy + h, h * STOP_GLYPH_CORNER, h * STOP_GLYPH_CORNER, keyPaint)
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
        val half = (minOf(rowHeight * 0.46f * LabelSize.iconScale(labelSizePercent), keyWidth * 0.6f) * 0.5f).toInt()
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

    // ---- the space bar: the language's name, and its layout when two enabled layouts share a language ----

    private val mainMeasure: (String) -> Float = { textPaint.measureText(it) }
    private val variantMeasure: (String) -> Float = { variantPaint.measureText(it) }
    private var spaceFitLabel = ""
    private var spaceFitVariant = ""
    private var spaceFitWidth = -1f
    private var spaceFitSize = -1f
    private var spaceFitted = SpaceLabel.Fitted("", "")
    private var spaceMainW = 0f
    private var spaceVariantW = 0f
    private var spaceSepW = 0f

    private fun spaceTextChanged() {
        spaceFitWidth = -1f
        a11y.invalidateRoot()
        invalidateSpaceKey()
    }

    /** Sizes and fits the bar's text for [available] pixels. Cached: a redraw does no work unless something changed. */
    private fun fitSpaceText(available: Float) {
        val size = baseTextSize
        if (spaceFitLabel == spaceLabel && spaceFitVariant == spaceVariant && spaceFitWidth == available && spaceFitSize == size) return
        textPaint.textSize = size * SPACE_TEXT
        variantPaint.typeface = typeface
        variantPaint.textSize = size * SPACE_TEXT * SPACE_VARIANT_SCALE
        spaceFitted = SpaceLabel.fitBoth(spaceLabel, spaceVariant, available, mainMeasure, variantMeasure)
        spaceMainW = textPaint.measureText(spaceFitted.main)
        spaceVariantW = if (spaceFitted.variant.isEmpty()) 0f else variantPaint.measureText(spaceFitted.variant)
        spaceSepW = if (spaceFitted.variant.isEmpty()) 0f else variantPaint.measureText(SpaceBarText.SEPARATOR)
        spaceFitLabel = spaceLabel; spaceFitVariant = spaceVariant; spaceFitWidth = available; spaceFitSize = size
    }

    // the space bar's readable colours: worked out once per theme, not at every frame
    private var spaceMainColor = SpaceBarColors.main(theme)
    private var spaceVariantColor = SpaceBarColors.variant(theme)

    private fun drawSpaceBar(c: Canvas, i: Int, l: Float, t: Float, r: Float, b: Float) {
        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.5f
        if (spaceLabel.isEmpty() || i != spaceLabelKey) return
        fitSpaceText(r - l - 2f * hGap)
        val fitted = spaceFitted
        if (fitted.isEmpty) return
        // one line, centred as a whole: name, separator and layout side by side on the name's baseline
        textPaint.textSize = baseTextSize * SPACE_TEXT
        textPaint.getFontMetrics(fm)
        val baseline = cy - (fm.ascent + fm.descent) * 0.5f
        val total = spaceMainW + spaceSepW + spaceVariantW
        var x = cx - total * 0.5f
        textPaint.color = spaceMainColor
        c.drawText(fitted.main, x + spaceMainW * 0.5f, baseline, textPaint)
        if (fitted.variant.isNotEmpty()) {
            x += spaceMainW
            variantPaint.color = spaceVariantColor
            c.drawText(SpaceBarText.SEPARATOR, x + spaceSepW * 0.5f, baseline, variantPaint)
            c.drawText(fitted.variant, x + spaceSepW + spaceVariantW * 0.5f, baseline, variantPaint)
        }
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
        if (handed == OneHandedMode.RIGHT) {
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
        val text = if (t.flick && t.flickDir >= 0) key.popups[t.flickDir] else key.labelFor(shifted)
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
            val item = t.popupItems[i]
            if (PopupActions.isAction(item)) {
                drawPopupIcon(c, item, cl + p.cellWidth * 0.5f, ct + p.cellHeight * 0.5f, textPaint.color)
                continue
            }
            val shown = PopupLabels.shown(item)
            textPaint.textSize = baseTextSize * if (PopupLabels.isName(item)) 0.55f else 1.05f
            drawCenteredText(c, shown, cl + p.cellWidth * 0.5f, ct + p.cellHeight * 0.5f)
        }
    }

    private val popupTintApplied = IntArray(PopupActions.ALL.size)

    /** The icon of a popup action entry, in [tint] (set only when it changes, so drawing allocates nothing). */
    private fun drawPopupIcon(c: Canvas, item: String, cx: Float, cy: Float, tint: Int) {
        val slot = PopupActions.ALL.indexOf(item)
        val icon = when (item) {
            PopupActions.SETTINGS -> icons.popupSettings
            PopupActions.EMOJI -> icons.popupEmoji
            PopupActions.CLIPBOARD -> icons.popupClipboard
            else -> icons.popupKeyboards
        }
        if (slot >= 0 && popupTintApplied[slot] != tint) {
            icon.setTint(tint)
            popupTintApplied[slot] = tint
        }
        val half = (rowHeight * 0.22f).toInt()
        icon.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
        icon.draw(c)
    }

    // ---- theme ----

    private fun applyTheme(t: KeyboardTheme) {
        theme = t
        borderPaint.color = t.keyBorder
        borderPaint.strokeWidth = t.keyBorderWidthDp * density
        spaceMainColor = SpaceBarColors.main(t)
        spaceVariantColor = SpaceBarColors.variant(t)
        val tf = if (t.fontFamily == null) Typeface.DEFAULT else Typeface.create(t.fontFamily, Typeface.NORMAL)
        if (tf !== typeface) {
            typeface = tf
            textPaint.typeface = tf
            hintPaint.typeface = tf
            flickPaint.typeface = tf
            variantPaint.typeface = tf
            spaceFitWidth = -1f // the fitted space bar text was measured with the old font
            enterFitWidth = -1f
            // the ink of letters, digits and words is that of the new font: the text plan and the fitted words are made again
            if (laidOutWidth > 0 && layout != null) {
                computeTextSizes(layout!!)
                computeTextPlan()
                refitFlickHints()
            }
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
        InputViewEvents.touch {
            "keys ${MotionEvent.actionToString(e.action)} at ${e.eventTime}" + (if (layout == null) ", no layout" else "") +
                (if (touchesOnHold) ", touches on hold" else "") + (if (activePointers > 0) ", $activePointers down" else "")
        }
        if (layout == null) return false
        if (touchesOnHold) cancelAllPointers()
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
        s.repeats = t.repeatCount
    }

    private fun onDown(id: Int, x: Float, y: Float, time: Long) {
        if (id >= MAX_POINTERS) return
        val l = layout ?: return
        val t = trackers[id]
        if (t.active) releasePointer(t)
        // A swipe is under way (the first finger has left its key) and another finger lands: a resting thumb or palm, not a
        // keystroke. It is tracked so that its lift is understood, but it types nothing and the swipe goes on.
        val restingFinger = activePointers > 0 && swipeUnderWay(t)
        var k = if (restingFinger) -1 else keyUnder(x, y)
        if (k >= l.keys.size) k = -1 // the geometry can lag behind the page for a moment
        if (k < 0) InputViewEvents.touch { "keys down on no key" + if (restingFinger) " (a resting finger)" else "" }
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
        t.flick = false; t.flickDir = -1
        t.onSideButton = !restingFinger && k < 0 && handed != OneHandedMode.OFF && x >= sideLeft && x <= sideRight
        activePointers++
        // a second finger either keeps a flick that was already clear (the interpreter commits it) or ends it: no cue either way
        if (activePointers > 1) hideCue()
        if (k < 0) return

        val key = l.keys[k]
        if (key.type != KeyType.SHIFT) shift.onOtherKeyDown()
        // a second finger ends any swipe in progress
        if (activePointers > 1) for (o in trackers) if (o !== t && o.active && o.swipeCandidate) cancelSwipe(o)

        fillSample(t, x, y, time)
        if (l.flicks(key)) {
            // a key of a flick layout types by its direction when the finger lifts: no gesture and no swipe word start on it
            t.flick = true
            InputViewEvents.touch { "keys down ${key.type}: flick" }
            pressKey(t, k, key)
            return
        }
        if (touchInterpreter.onDown(sample, gestureHost) == TouchClaim.CLAIMED) {
            t.claimed = true
            InputViewEvents.touch { "keys down ${key.type}: taken by a gesture" }
            return
        }
        InputViewEvents.touch { "keys down ${key.type}" }
        pressKey(t, k, key)
        if (key.type == KeyType.LETTER && activePointers == 1) {
            val host = swipeHost
            if (host != null && host.isEnabled()) {
                t.swipeCandidate = true
                clearTrail()
                host.onStrokeStart(swipeX(x, y), y, time, shift.isUpperCase, shift.state == ShiftState.LOCKED)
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
                touchKeys?.onDelete()
                noteTyped()
                listener?.onDelete(0)
                postTimer(t, t.repeat, BackspaceRepeat.startMs(fasterBackspace))
            }
            else -> {
                if (keyPreviewEnabled && key.isTypingKey && key.label.isNotBlank()) showPreview(t, k, key)
                if (key.popups.isNotEmpty() || key.type == KeyType.LANGUAGE_SWITCH) {
                    t.pressX = t.lastX; t.pressY = t.lastY
                    t.longPressArmed = true
                    postTimer(t, t.longPress, longPressDelayMs)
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
                t.longPressAt = 0L
            }
        }
        if (t.flick && !t.popupOpen) {
            val d = flickDirection(t, x, y)
            if (d != t.flickDir) {
                t.flickDir = d
                // what the lift types now, above the key (with the key preview off too: the one sight of a flick's letter)
                val key = t.key
                if (t.previewShown) invalidateRect(t.pl, t.pt, t.pr, t.pb)
                else if (d >= 0 && key != null) showPreview(t, t.keyIndex, key)
            }
            return
        }
        val claim = if (t.flick) TouchClaim.NONE else touchInterpreter.onMove(sample, gestureHost)
        if (claim != TouchClaim.CLAIMED && !t.flick) updateCue(t)
        if (claim == TouchClaim.CLAIMED) {
            hideCue()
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
                    trailShown = !lightMode
                    startAnimation()
                    releaseVisuals(t)
                }
            }
            return
        }
        // a quick straight movement that may be a flick keeps its key: the press does not follow the finger onto a neighbour
        if (touchInterpreter.holdsKeyPress(sample)) return
        followFinger(t, x, y)
    }

    /** The key at ([x], [y]): with "Learn how you type" its learned edges, the same answer a touch going down there gets. */
    private fun keyUnder(x: Float, y: Float): Int {
        val tk = touchKeys
        return if (tk != null) tk.keyAt(x, y) else geometry.keyAt(x, y)
    }

    /** The finger at ([x], [y]) is still within the slop of key [index], measured from its learned edges when there are some. */
    private fun nearKey(index: Int, x: Float, y: Float): Boolean {
        val tk = touchKeys
        return if (tk != null) tk.isNear(index, x, y, hysteresis) else geometry.isNear(index, x, y, hysteresis)
    }

    /** Slides the press to a neighbouring key, but only once the finger is clearly outside the pressed one. */
    private fun followFinger(t: Tracker, x: Float, y: Float) {
        val old = t.keyIndex
        val oldKey = t.key ?: return
        if (!(oldKey.isTypingKey || oldKey.type == KeyType.SPACE)) return
        val nk = keyUnder(x, y)
        if (nk >= 0 && nk != old && !nearKey(old, x, y)) {
            val l = layout ?: return
            if (!(l.keys[nk].isTypingKey || l.keys[nk].type == KeyType.SPACE)) return
            releaseVisuals(t)
            t.keyIndex = nk
            t.key = l.keys[nk]
            pressKey(t, nk, l.keys[nk])
        }
    }

    private fun swipePoint(t: Tracker, x: Float, y: Float, time: Long) {
        swipeHost?.onStrokePoint(swipeX(x, y), y, time)
        // a pause longer than the trail's life empties it (and stops it); the next movement of a swipe in progress brings it back
        if (t.swiping && !trailShown) {
            trailShown = !lightMode
            startAnimation()
        }
        trailAdd(x, y)
        if (swipeBubble.visible) {
            invalidateBubble()
            placeBubble()
        }
    }

    /** A stroke's x as swipe typing sees it: on the whole keyboard (a split keyboard's gap closed up). No allocation. */
    private fun swipeX(x: Float, y: Float): Float = geometry.toUnsplitX(x, y)

    private fun cancelSwipe(t: Tracker) {
        if (t.swipeCandidate) {
            if (t.swiping) t.dropOnUp = true // the finger already left its key: do not type that key when it lifts
            t.swipeCandidate = false
            t.swiping = false
            clearTrail()
            hideBubble()
            swipeHost?.onStrokeCancel()
        }
    }

    private fun onUp(id: Int, x: Float, y: Float, time: Long) {
        if (id >= MAX_POINTERS) return
        val t = trackers[id]
        if (!t.active) return
        val l = layout
        fillSample(t, x, y, time)
        hideCue()
        var handled = false
        var up = UpResult.UNHANDLED
        if (t.claimed) {
            touchInterpreter.onUp(sample, gestureHost, true)
            handled = true
        } else if (!t.flick) {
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
                t.flick -> commitFlick(key, flickDirection(t, x, y))
                t.swiping -> {
                    trailAdd(x, y)
                    hideBubble()
                    val consumed = swipeHost?.onStrokeEnd(swipeX(x, y), y, time, shift.isUpperCase, shift.state == ShiftState.LOCKED) == true
                    t.swipeCandidate = false
                    t.swiping = false
                    if (!consumed) {
                        // no word (a stroke too short for the decoder, swipe typing gone): it was typing, so type the key under
                        // the finger, like a slide to a neighbouring key; never a key with an action of its own
                        clearTrail()
                        val nk = keyUnder(x, y).takeIf { it in l.keys.indices }
                        val under = nk?.let { l.keys[it] }
                        val typed = if (under != null && (under.isTypingKey || under.type == KeyType.SPACE)) under else t.downKey
                        typed?.let { commitKey(it) }
                    } else if (shift.onCharacterTyped()) onShiftVisualChange() // the trail fades out by itself
                }
                else -> {
                    if (t.swipeCandidate) { clearTrail(); swipeHost?.onStrokeCancel() }
                    // a press held only for a long flick up that did not come goes where the finger is, as it did before 0.1.7
                    if (up == UpResult.FOLLOW_FINGER) followFinger(t, x, y)
                    // a plain tap that stayed on its key: what "Learn how you type" may learn from
                    if (t.keyIndex == t.downKeyIndex) touchKeys?.onTap(t.downKeyIndex, t.downX, t.downY)
                    commitKey(t.key ?: key)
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
        InputViewEvents.touch { "keys commit ${key.type}" }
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
            KeyType.EMOJI -> listener?.onEmojiKey()
            KeyType.SHIFT, KeyType.DELETE, KeyType.GAP -> {}
        }
    }

    /**
     * The direction a key of a flick layout is flicked in so far: 0 left, 1 up, 2 right, 3 down, or -1 for none (the finger has
     * not gone [flickSlop] yet, or the key types nothing that way).
     */
    private fun flickDirection(t: Tracker, x: Float, y: Float): Int {
        val key = t.key ?: return -1
        val dx = x - t.downX
        val dy = y - t.downY
        if (dx * dx + dy * dy < flickSlop * flickSlop) return -1
        val d = if (kotlin.math.abs(dx) >= kotlin.math.abs(dy)) (if (dx < 0f) 0 else 2) else (if (dy < 0f) 1 else 3)
        return if (d < key.popups.size && key.popups[d].isNotEmpty() && !PopupActions.isAction(key.popups[d])) d else -1
    }

    /** A key of a flick layout lifted: what it types in direction [dir], or the key itself for none. */
    private fun commitFlick(key: KeyDef, dir: Int) {
        if (dir < 0) return commitKey(key)
        InputViewEvents.touch { "keys flick $dir" }
        noteTyped()
        listener?.onText(key.popups[dir], key, false)
    }

    private fun commitPopup(t: Tracker, key: KeyDef) {
        val item = t.popupItems.getOrNull(t.popupSel) ?: return
        if (PopupActions.isAction(item)) {
            listener?.onPopupAction(item) // an action, not text: nothing is typed and the shift stays as it is
            return
        }
        noteTyped()
        if (shift.onCharacterTyped()) onShiftVisualChange()
        listener?.onText(item, key, true)
    }

    /** End of a pointer's life: shift release, timers, visuals. */
    private fun releasePointer(t: Tracker, cancelled: Boolean = false) {
        if (cueKey >= 0 && cueKey == t.downKeyIndex) hideCue()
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
        t.longPressAt = 0L
        t.repeatAt = 0L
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
        t.longPressAt = 0L
        t.repeatAt = 0L
    }

    /** Abandons every touch in progress (auto repeat, popups, swipes) without typing anything. For when the keyboard is hidden. */
    fun cancelTouches() = cancelAllPointers()

    /**
     * The field's input ended with a key still held: the touches are kept until the keyboard says what becomes of them
     * ([keepHeldTouches] when the same field starts again at once, else [cancelTouches]). A touch event that comes before
     * that abandons them, so nothing is typed while there is no field.
     */
    fun holdTouches() {
        for (t in trackers) {
            if (!t.active) continue
            // only a plain press (a key, its long-press popup, a held backspace) can wait: a gesture (a delete slide, the
            // trackpad) or a swiped word is ended now, while the field is still there to put things back (the slide's
            // selection is undone, not left selected; a stroke is never decoded from its second half)
            val plain = !t.claimed && !t.swiping && !t.dropOnUp && touchInterpreter.onInputEnding(t.pointerId, gestureHost)
            if (!plain) {
                cancelPointer(t)
                continue
            }
            if (t.swipeCandidate) cancelSwipe(t) // what was collected of a stroke is gone with the field: a press, not a word
            // nothing fires while there is no field (the language key's picker, a repeat of backspace); posted again if kept
            removeCallbacks(t.longPress)
            removeCallbacks(t.repeat)
        }
        touchesOnHold = activePointers > 0
    }

    /** The touches kept by [holdTouches] go on: their lift types into the field that started again, their timers run again. */
    fun keepHeldTouches() {
        if (!touchesOnHold) return
        touchesOnHold = false
        val now = SystemClock.uptimeMillis()
        for (t in trackers) {
            if (!t.active) continue
            if (t.longPressAt > 0L && t.longPressArmed && !t.popupOpen && !t.longPressFired) {
                postDelayed(t.longPress, (t.longPressAt - now).coerceAtLeast(0L))
            } else {
                t.longPressAt = 0L
            }
            if (t.repeatAt > 0L) postDelayed(t.repeat, (t.repeatAt - now).coerceAtLeast(0L))
        }
    }

    /** Whether a touch is kept by [holdTouches] (the keyboard then leaves the shift as it is). */
    val holdingTouches: Boolean get() = touchesOnHold

    private var touchesOnHold = false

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
        if (activePointers > 0) InputViewEvents.touch { "keys: $activePointers touches cancelled" }
        touchesOnHold = false
        for (t in trackers) if (t.active) cancelPointer(t)
        activePointers = 0
        if (pressCount.isNotEmpty()) pressCount.fill(0)
        clearTrail()
        startAnimation()
    }

    /** Abandons the touch of [t] without typing anything. */
    private fun cancelPointer(t: Tracker) {
        touchInterpreter.onCancel(t.pointerId, gestureHost)
        if (t.swipeCandidate) cancelSwipe(t)
        releasePointer(t, cancelled = true)
    }

    /** Posts [timer] of [t] in [delayMs], and notes when it is due (see [Tracker.longPressAt]). */
    private fun postTimer(t: Tracker, timer: Runnable, delayMs: Long) {
        val at = SystemClock.uptimeMillis() + delayMs
        if (timer === t.longPress) t.longPressAt = at else t.repeatAt = at
        postDelayed(timer, delayMs)
    }

    private fun onLongPress(t: Tracker) {
        if (touchesOnHold) return // posted again if the touch is kept (keepHeldTouches)
        t.longPressAt = 0L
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
            // split: over the key's half and the gap, never over the other half's keys
            minLeft = if (geometry.onRightHalf(k)) geometry.leftHalfEnd.coerceIn(0f, width.toFloat()) else 0f,
            maxRight = if (geometry.isSplit && !geometry.onRightHalf(k)) geometry.rightHalfStart.coerceIn(0f, width.toFloat()) else width.toFloat(),
        )
        t.popupSel = t.popup.indexAt(t.lastX, t.lastY)
        // an action (the comma's gear) is never what a plain hold chooses: the finger has to slide onto it
        if (PopupActions.isAction(items.getOrElse(t.popupSel) { "" })) t.popupSel = items.indexOfFirst { !PopupActions.isAction(it) }
        t.popupOpen = true
        t.longPressFired = true
        feedback.longPress(this)
        invalidateRect(t.popup.left - 4f * density, t.popup.top - 4f * density, t.popup.right + 4f * density, t.popup.bottom + 4f * density)
    }

    private fun onRepeat(t: Tracker) {
        if (touchesOnHold) return // posted again if the touch is kept (keepHeldTouches)
        t.repeatAt = 0L
        if (!t.active || t.key?.type != KeyType.DELETE) return
        t.repeatCount++
        noteTyped()
        listener?.onDelete(t.repeatCount)
        postTimer(t, t.repeat, BackspaceRepeat.delayAfter(t.repeatCount, fasterBackspace))
    }

    // ---- the flick cue: while the finger is down and a lift now would insert the key's word, the word rises above the key ----

    /** Key whose flick word is on offer right now (-1 = none), the word as it would be typed, and the bubble's place. */
    private var cueKey = -1
    private var cueWord = ""
    private var cueStart = 0L
    private var cueL = 0f
    private var cueT = 0f
    private var cueR = 0f
    private var cueB = 0f

    /** The word on offer while the finger is down (for tests); null when none. */
    internal val flickCueWord: String? get() = if (cueKey >= 0) cueWord else null
    internal val flickCueKey: Int get() = cueKey

    /** Whether the cue is still rising into place (never on the lighter keyboard). For tests. */
    internal val flickCueRising: Boolean get() = cueKey >= 0 && cueStart != 0L

    /** Shows, updates or hides the cue for pointer [t]: it follows what the interpreter says a lift would do, and the word on offer. */
    private fun updateCue(t: Tracker, atMs: Long = sample.timeMs) {
        sample.timeMs = atMs
        var want = if (t.downKeyIndex >= 0 && !t.claimed && touchInterpreter.flickCue(sample)) t.downKeyIndex else -1
        var cased = ""
        if (want >= 0) {
            val word = flickWordFor(want)
            val l = layout
            if (word == null || l == null) want = -1 else cased = FlickCase.apply(word, shift.state, CaseText.localeOf(l.locale))
        }
        if (want == cueKey && (want < 0 || cased == cueWord)) {
            // the same cue: its end may have moved (a quick flick that turned into a long one has 800 ms, not 700)
            if (want >= 0) {
                val deadline = touchInterpreter.flickCueDeadline(sample)
                if (deadline != cueDeadline && deadline != Long.MAX_VALUE) {
                    removeCallbacks(cueExpire)
                    cueDeadline = deadline
                    postDelayed(cueExpire, (deadline - sample.timeMs + 1L).coerceAtLeast(1L))
                }
            }
            return
        }
        hideCue()
        if (want < 0) {
            // back to a plain press: the key's preview comes back
            val k = t.pressedIndex
            val key = t.key
            if (k >= 0 && key != null && keyPreviewEnabled && key.isTypingKey && key.label.isNotBlank() && !t.previewShown && !t.popupOpen) showPreview(t, k, key)
            return
        }
        hidePreview(t)
        showCue(want, cased)
    }

    private var cueDeadline = 0L
    private val cueExpire = Runnable {
        val k = cueKey
        if (k < 0) return@Runnable
        for (t in trackers) if (t.active && t.downKeyIndex == k && !t.claimed) {
            fillSample(t, t.lastX, t.lastY, cueDeadline + 1L)
            updateCue(t, cueDeadline + 1L)
        }
    }

    /**
     * The words (or the shift state) changed while a finger is down: the cue shows what a lift would insert now, or goes
     * when nothing would be inserted any more, and comes back when the new word is ready.
     */
    private fun refreshCue() {
        if (activePointers == 0) return
        // now, not the time of the last touch event: a finger at rest sends none, and the 700 ms limit runs in real time
        val now = SystemClock.uptimeMillis()
        for (t in trackers) if (t.active && !t.claimed && t.downKeyIndex >= 0) {
            fillSample(t, t.lastX, t.lastY, now)
            updateCue(t, now)
        }
    }

    private fun showCue(k: Int, word: String) {
        textPaint.textSize = baseTextSize * CUE_TEXT
        val kl = geometry.left[k]
        val kr = geometry.right[k]
        val kt = geometry.top[k]
        val w = maxOf((kr - kl) * 1.25f, minOf(textPaint.measureText(word) + 20f * density, width.toFloat()))
        val topLimit = -top.toFloat() + 2f * density
        val h = minOf(rowHeight * 0.95f, kt - 3f * density - topLimit).coerceAtLeast(rowHeight * 0.6f)
        var l = (kl + kr) * 0.5f - w * 0.5f
        if (l < 0f) l = 0f
        if (l + w > width) l = width - w
        cueL = l; cueR = l + w
        cueB = kt - 3f * density
        cueT = cueB - h
        if (cueT < topLimit) {
            cueT = topLimit
            cueB = cueT + h
        }
        cueKey = k
        cueWord = word
        // the lighter keyboard: the cue is where it ends at once, without rising
        cueStart = if (lightMode) 0L else SystemClock.uptimeMillis().coerceAtLeast(1L)
        // a finger that rests sends no more samples: the cue ends by itself when the stroke has lasted too long to be a flick
        removeCallbacks(cueExpire)
        val deadline = touchInterpreter.flickCueDeadline(sample)
        if (deadline != Long.MAX_VALUE) {
            cueDeadline = deadline
            postDelayed(cueExpire, (deadline - sample.timeMs + 1L).coerceAtLeast(1L))
        }
        invalidateRect(cueL, cueT - CUE_RISE_DP * density, cueR, cueB)
        invalidateKey(k)
        startAnimation()
    }

    private fun hideCue() {
        if (cueKey < 0) return
        val k = cueKey
        cueKey = -1
        cueStart = 0L
        removeCallbacks(cueExpire)
        invalidateRect(cueL, cueT - CUE_RISE_DP * density, cueR, cueB)
        invalidateKey(k)
    }

    private fun stepCue(now: Long): Boolean {
        if (cueKey < 0 || cueStart == 0L) return false
        invalidateRect(cueL, cueT - CUE_RISE_DP * density, cueR, cueB)
        if (now - cueStart >= CUE_RISE_MS) {
            cueStart = 0L
            return false
        }
        return true
    }

    private fun drawCue(c: Canvas) {
        if (cueKey < 0) return
        val u = if (cueStart == 0L) 1f else ((SystemClock.uptimeMillis() - cueStart).toFloat() / CUE_RISE_MS).coerceIn(0f, 1f)
        val rise = (1f - u) * CUE_RISE_DP * density
        overlayPaint.color = theme.previewFill
        c.drawRoundRect(cueL, cueT + rise, cueR, cueB + rise, cornerRadius, cornerRadius, overlayPaint)
        textPaint.color = theme.previewText
        textPaint.textSize = baseTextSize * CUE_TEXT
        drawCenteredText(c, cueWord, (cueL + cueR) * 0.5f, (cueT + cueB) * 0.5f + rise)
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
        // the lighter keyboard: every fade ends in the frame it starts
        val dt = if (lightMode) LIGHT_STEP_MS else (now - lastFrameMs).coerceIn(1L, 64L).toFloat()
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
        if (stepCue(now)) more = true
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
        if (lightMode || !isShown || windowVisibility != VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return false
        if (micPhase == DictationPhase.LISTENING) {
            // ease towards the latest level; the level itself fades between the add-on's reports (about 8 a second)
            val dt = (now - lastMicFrameMs).coerceIn(1L, 100L)
            lastMicFrameMs = now
            micLevelShown += (micLevelTarget - micLevelShown) * (dt / 90f).coerceAtMost(1f)
            micLevelTarget *= (1f - dt / 400f).coerceAtLeast(0f)
            // with the stop button, the halo is at rest (silence): this last frame, then none until the voice moves it again
            // (setDictationLevel); without it, the frames of 0.1.32
            if (micStopGlyph && micLevelTarget < MIC_REST && micLevelShown < MIC_REST) {
                invalidateKey(k)
                micFrames++
                return false
            }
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
        if (flickFader.changedCount > 0) refreshCue()
        return more
    }

    private fun flickLocale(): java.util.Locale = CaseText.localeOf(layout?.locale ?: "")

    private fun fitFlickHint(i: Int, word: String?) {
        if (word == null || i >= geometry.keyCount) {
            flickShownLower[i] = null
            flickShownUpper[i] = null
            flickShownCaps[i] = null
            return
        }
        val locale = flickLocale()
        val upper = FlickCase.apply(word, ShiftState.ONCE, locale)
        val caps = FlickCase.apply(word, ShiftState.LOCKED, locale)
        // room: the key's width less a margin on each side, so the word never touches the edge of its key
        val kw = geometry.keyWidth(i)
        val maxWidth = kw - 2f * maxOf(2f * density, 0.05f * kw)
        // one size for the key, set by its widest form (capitals), so the word does not jump when shift is pressed
        var size = textPlan.hintSize
        val minSize = minOf(KeyTextPlan.MIN_HINT_DP * density, size)
        flickPaint.textSize = size
        while (flickPaint.measureText(caps) > maxWidth && size > minSize) {
            size = maxOf(size * 0.92f, minSize)
            flickPaint.textSize = size
        }
        flickSize[i] = size
        // what is still too wide is cut at a letter boundary with an ellipsis; a key too narrow for even that shows nothing
        flickShownLower[i] = fitText(word, maxWidth)
        flickShownUpper[i] = fitText(upper, maxWidth)
        flickShownCaps[i] = fitText(caps, maxWidth)
        if (flickShownLower[i] == null) {
            flickShownUpper[i] = null
            flickShownCaps[i] = null
        }
    }

    /** [text] cut at a letter boundary, with an ellipsis, so that it is at most [maxWidth] wide; null if not even one letter and the ellipsis fit. */
    private fun fitText(text: String, maxWidth: Float): String? {
        if (maxWidth <= 0f) return null
        if (flickPaint.measureText(text) <= maxWidth) return text
        val ellipsis = flickPaint.measureText("\u2026")
        var end = text.length
        while (end > 1 && flickPaint.measureText(text, 0, end) + ellipsis > maxWidth) end = text.offsetByCodePoints(end, -1)
        if (flickPaint.measureText(text, 0, end) + ellipsis > maxWidth) return null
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
        growWordInk(flickWords)
        refreshCue()
        startAnimation()
    }

    /**
     * Test hooks: the ink rectangles of the letter, the digit and the flick word of key [i], exactly as drawn (same paints,
     * sizes and baselines), in the view's coordinates. A rectangle is left empty when that text is not drawn. Returns false
     * for a key without geometry.
     */
    internal fun keyTextBounds(i: Int, state: ShiftState, letterOut: RectF, digitOut: RectF, hintOut: RectF): Boolean {
        val l = layout ?: return false
        if (i !in 0 until geometry.keyCount || i >= l.keys.size) return false
        val key = l.keys[i]
        letterOut.setEmpty(); digitOut.setEmpty(); hintOut.setEmpty()
        if (key.type != KeyType.LETTER) return true
        val cx = geometry.centerX(i)
        val top = geometry.top[i]
        val bottom = geometry.bottom[i]
        val label = key.labelFor(state != ShiftState.OFF)
        placeLetter(i, key, top, bottom, if (state != ShiftState.OFF) sizeUpper[i] else sizeLower[i], state)
        val scratch = Paint(textPaint).apply { textAlign = Paint.Align.LEFT; textSize = placedLetterSize }
        if (label.isNotEmpty()) inkOf(scratch, label, cx - scratch.measureText(label) / 2f, placedLetterBase, letterOut)
        drawnHint(key)?.let {
            val p = Paint(hintPaint).apply { textAlign = Paint.Align.LEFT; textSize = placedDigitSize }
            val right = digitRight(geometry.left[i], top, geometry.right[i], placedDigitBase, placedDigitSize)
            inkOf(p, it, right - p.measureText(it), placedDigitBase, digitOut)
        }
        val word = flickTextFor(i, state)
        if (word != null && textPlan.hintFits && flickFader.level[i] > 0f) {
            val p = Paint(flickPaint).apply { textAlign = Paint.Align.LEFT; textSize = flickSize[i] }
            inkOf(p, word, cx - p.measureText(word) / 2f, top + textPlan.hintBaseline, hintOut)
        }
        return true
    }

    private fun inkOf(p: Paint, text: String, x: Float, baseline: Float, out: RectF) {
        p.getTextBounds(text, 0, text.length, inkRect)
        out.set(x + inkRect.left, baseline + inkRect.top, x + inkRect.right, baseline + inkRect.bottom)
    }

    /** Bounds of the long-press menu open now, if one is (for tests). */
    internal fun openPopupBounds(out: RectF): Boolean {
        val t = trackers.firstOrNull { it.active && it.popupOpen } ?: return false
        out.set(t.popup.left, t.popup.top, t.popup.right, t.popup.bottom)
        return true
    }

    /** The key that shows the language's name (for tests). */
    internal fun labelledSpaceKey(): Int = spaceLabelKey

    /** The radius the keys' corners are drawn with, in pixels (for tests). */
    internal fun cornerRadiusPx(): Float = cornerRadius

    /** How far a fully pressed key's fill is inset on each side, in pixels (for tests). */
    internal fun pressInsetPx(): Float = PRESS_INSET_DP * density

    internal fun keyHeightPx(): Float = if (geometry.keyCount > 0) geometry.keyHeight(0) else 0f
    internal fun keyWidthPx(): Float = layout?.keys?.indexOfFirst { it.type == KeyType.LETTER }?.takeIf { it >= 0 && it < geometry.keyCount }?.let { geometry.keyWidth(it) } ?: 0f

    /**
     * How far a finger travels per key it crosses: the centre-to-centre distance of two neighbouring letter keys (the drawn
     * key plus the gap). On a page without letters (symbols), that of the first two character keys of the top row; 0 when
     * there is neither, or before layout. No allocation.
     */
    internal fun keyPitchPx(): Float {
        val keys = layout?.keys ?: return 0f
        val n = minOf(keys.size, geometry.keyCount)
        var topRow = 0f
        for (i in 0 until n - 1) {
            if (geometry.top[i] != geometry.top[i + 1]) continue
            val d = geometry.centerX(i + 1) - geometry.centerX(i)
            if (d <= 0f) continue
            val a = keys[i].type
            val b = keys[i + 1].type
            if (a == KeyType.LETTER && b == KeyType.LETTER) return d
            if (topRow == 0f && geometry.top[i] == geometry.top[0] && (a == KeyType.LETTER || a == KeyType.TEXT) && (b == KeyType.LETTER || b == KeyType.TEXT)) topRow = d
        }
        return topRow
    }

    /** Test hook: runs the hint fade to its end at once. */
    internal fun settleHintsForTest() {
        repeat(40) { stepFlickHints(100f) }
    }

    /** True while a frame is scheduled: nothing animates at rest (for tests). */
    internal val isAnimating: Boolean get() = animating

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
        if (exclusionList.isNotEmpty()) ViewCompat.setSystemGestureExclusionRects(this, exclusionList)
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
            // the right-hand copy of a key on both halves says so: both copies stay in the reading order and under the finger
            node.contentDescription = describe(key).let { if (split?.second?.getOrNull(id) == true) resources.getString(R.string.key_right_half, it) else it }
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
            // what the long-press popup offers besides characters (the comma's gear, emoji, other keyboards), as actions of the key
            for (item in key.popups) {
                val i = PopupActions.ALL.indexOf(item)
                if (i >= 0) node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_POPUP_FIRST + i, resources.getString(POPUP_ACTION_LABELS[i])))
            }
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            val key = layout?.keys?.getOrNull(id) ?: return false
            if (action == ACTION_DELETE_WORD && key.type == KeyType.DELETE) {
                gestureHost.onDeleteWord()
                return true
            }
            val popupAction = PopupActions.ALL.getOrNull(action - ACTION_POPUP_FIRST)
            if (popupAction != null && popupAction in key.popups) {
                listener?.onPopupAction(popupAction)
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
                KeyType.SPACE -> when {
                    spaceLabel.isEmpty() -> res.getString(R.string.key_space)
                    spaceDescription.isNotEmpty() -> res.getString(R.string.key_space_language, spaceDescription)
                    else -> res.getString(R.string.key_space_language, spaceLabel)
                }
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
                KeyType.EMOJI -> res.getString(R.string.key_emoji)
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

        /** How far a fully pressed key shrinks on each side, in dp (the press animation insets its fill by up to this). */
        private const val PRESS_INSET_DP = 1.2f

        /** The least room, in dp, between a corner digit and the rounded edge of its key (see digitRight). */
        private const val DIGIT_CORNER_MARGIN_DP = 1f

        /** One animation step of the lighter keyboard: longer than every fade, so each one ends at once. */
        private const val LIGHT_STEP_MS = 10_000f

        /** Custom accessibility action of the delete key: delete the previous word. */
        const val ACTION_DELETE_WORD = 0x4B_0001

        /** Accessibility actions for [PopupActions.ALL], in that order: this id plus the index. */
        const val ACTION_POPUP_FIRST = 0x4B_0010
        private val POPUP_ACTION_LABELS = intArrayOf(R.string.toolbar_settings, R.string.key_emoji, R.string.popup_keyboards, R.string.toolbar_clipboard)
        private const val MAX_POPUP_COLS = 7

        /** Split forms kept for the pages shown recently (letters, symbols, their variants). */
        private const val SPLIT_CACHE = 8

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
        private const val PRESS_IN_MS = 40f
        private const val PRESS_OUT_MS = 140f

        /** Frame spacing of the mic key's halo and spinner, and the spinner's turn time. */
        private const val MIC_FRAME_MS = 33L

        /** A voice level this close to nothing is silence: the halo is at rest and its frames stop. */
        private const val MIC_REST = 0.01f
        private const val SPIN_PERIOD_MS = 900L

        /** The stop square: its half side relative to the microphone icon's half size, and its corner relative to its half side. */
        internal const val STOP_GLYPH_HALF = 0.5f
        internal const val STOP_GLYPH_CORNER = 0.3f

        /** The mic key's colour for a problem, on a dark and on a light key. */

        /** Size of a key's flick hint relative to the key's own text size, and its strongest opacity (the theme's hint colour). */
        private const val FLICK_MAX_ALPHA = 0.9f

        /** The directions of a key of a flick layout: left, up, right, down ([KeyboardLayout.flick]). */
        private const val FLICK_DIRECTIONS = 4

        /** The cue bubble: text size relative to the key text, how far it rises and for how long. */
        private const val CUE_TEXT = 1.05f
        private const val CUE_RISE_DP = 8f
        private const val CUE_RISE_MS = 110L

        /** The space bar's text: size relative to the key text size and the layout part relative to the name. */
        private const val SPACE_TEXT = 0.6f
        private const val SPACE_VARIANT_SCALE = 0.82f

        /** A hint counts as seen (a flick may insert it) from this opacity on. */
        private const val FLICK_SEEN_LEVEL = 0.5f

        /** Text whose ink reaches as high and as low as a hint word's can (an ascender and a descender). */
        private const val HINT_INK_SAMPLE = "Hbdfghjpqy"

        /** Ink samples of other scripts (tall marks above, long ones below): measured for the page when its letters use that script. */
        private val HINT_SCRIPT_SAMPLES: Map<Character.UnicodeScript, String> = mapOf(
            Character.UnicodeScript.CYRILLIC to "ЙЩдфруЁёЂђ",
            Character.UnicodeScript.GREEK to "ΆΏάέφψξ",
            Character.UnicodeScript.DEVANAGARI to "कृष्णा हिंदी ऐऑ द्ध ट्ट",
            Character.UnicodeScript.ARABIC to "أبجدهوزخ ئؤ آ ًٌ",
            Character.UnicodeScript.HEBREW to "שלום ץךףק",
            Character.UnicodeScript.BENGALI to "কৃষ্ণ ক্ষ ঐ ঔ ড়ৌ",
            Character.UnicodeScript.GURMUKHI to "ਖ਼ੁਸ਼ੀ ਪ੍ਰ ਨੂੰ ਐ",
            Character.UnicodeScript.GUJARATI to "કૃષ્ણ ક્ષ ઐ ઔ દ્ધ",
            Character.UnicodeScript.TAMIL to "ஸ்ரீ கௌ ஞூ ழு",
            Character.UnicodeScript.TELUGU to "కృష్ణ క్ష్మ ఐ ఔ స్త్రీ",
            Character.UnicodeScript.KANNADA to "ಕೃಷ್ಣ ಕ್ಷ್ಮ ಐ ಔ ಸ್ತ್ರೀ",
            Character.UnicodeScript.MALAYALAM to "കൃഷ്ണ ക്ഷ ഐ ഔ സ്ത്രീ",
            Character.UnicodeScript.GEORGIAN to "ქართული ჭღთშჟძჩ ფყ",
            Character.UnicodeScript.ARMENIAN to "ՀԱՅԵՐԵՆ Քփժծ ջյ և",
        )
        private const val ROLE_NORMAL: Byte = 0
        private const val ROLE_SPECIAL: Byte = 1
        private const val ROLE_ACCENT: Byte = 2
    }
}
