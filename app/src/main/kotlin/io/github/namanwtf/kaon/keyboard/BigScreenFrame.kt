package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * The column that holds the suggestion strip and the keyboard. On a big screen (see [BigScreen]) it leaves the chosen share
 * of its width empty beside them, so the strip and the keys stay together and the keys keep a good shape. It decides from
 * its own measured width at every measure, so it follows an unfold, a rotation and a resized window by itself.
 */
class BigScreenFrame(context: Context) : LinearLayout(context) {
    var widthMode: BigScreenWidth = BigScreenWidth.COMFORTABLE
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    var oneHanded: OneHandedMode = OneHandedMode.OFF
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    /**
     * Split keyboard (see [SplitDecision]). [SplitMode.OFF] by default here, so a frame nobody configured is the 0.1.8 one;
     * the keyboard service sets the user's choice (Automatic unless changed).
     */
    var splitMode: SplitMode = SplitMode.OFF
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    /**
     * The keyboard floats ([FloatingKeyboardFrame]): this column is the floating panel's, as wide as the panel. The width on
     * big screens, one-handed mode and the split keyboard are set aside (planned Full, whole, no boost) and the screen is not
     * read; the settings stay as they are and apply again once docked. False (the default): exactly as before.
     */
    var floating = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    /**
     * The screen's height in dp; -1 reads the whole screen from the window manager ([ScreenShapes]). Tests set it, and then
     * the screen's width is [windowWidthDp] (or the width measured) and its display size scale [sizeScale] (or 1).
     */
    var windowHeightDp = -1

    /** The screen's width in dp when [windowHeightDp] is set; -1: the width measured (tests set it). */
    var windowWidthDp = -1

    /** The display size scale when [windowHeightDp] is set (see [ScreenShape.sizeScale]); 0 or less: 1 (tests set it). */
    var sizeScale = 0f

    /** What the last measure decided about the split keyboard, and why. */
    var verdict = SplitVerdict.UNKNOWN
        private set

    /** The keyboard in this column, which gets the row height boost. */
    var keyboard: KeyboardView? = null

    /**
     * The suggestion strip, which [overStrip] covers. Null: the first child (as before the translation bar, which the keyboard
     * may put above the strip once it opens, so the strip is then not the first child).
     */
    var strip: View? = null

    /** The view [overStrip] is laid over: [strip], else the first child. */
    private fun stripChild(): View? = strip?.takeIf { it.parent === this } ?: if (childCount > 0) getChildAt(0) else null

    /**
     * A view laid over the strip ([strip], else the first child), as wide and as tall as it: the autofill chips. It is added last, so the
     * strip, the keys and the emoji panel keep their places (and their indexes), and it takes no room of its own in the
     * column: it is measured and placed here, over the strip. Null (the default): nothing, and nothing is added.
     */
    var overStrip: View? = null
        set(value) {
            if (field === value) return
            field?.let { removeView(it) }
            field = value
            // no room of its own in the column (0 by 0, and not MATCH_PARENT, so the margins below leave it alone)
            if (value != null) addView(value, LayoutParams(0, 0))
        }

    /** The display's smallest side in dp; -1 reads it from the configuration (tests set it). */
    var smallestWidthDp = -1

    /** What the last measure decided (for tests). */
    val plan = BigScreen.Plan()

    /**
     * Called when the screen goes off while the keyboard's window is attached (voice typing stops its microphone then). Android
     * tells every view of a window ([View.onScreenStateChanged]), so no broadcast receiver is needed and nothing runs between.
     *
     * A foldable can report its display off for a moment while it folds or unfolds (the system moves to the other screen), so
     * the report is checked once more [SCREEN_OFF_CONFIRM_MS] later: only if the phone is then really not interactive
     * ([interactive], `PowerManager.isInteractive`) is [onScreenOff] called. The screen coming on again in between, or the
     * window going away, drops the check (a real hide is handled by the keyboard's own window-hidden path).
     */
    var onScreenOff: (() -> Unit)? = null

    /** Whether the phone is interactive (screen on); tests replace it. */
    var interactive: () -> Boolean = {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: false
    }

    private val confirmScreenOff = Runnable { if (!interactive()) onScreenOff?.invoke() }

    // the main thread's handler (a view's own post would wait for the view to be attached)
    private val main by lazy { Handler(Looper.getMainLooper()) }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        main.removeCallbacks(confirmScreenOff)
        if (screenState == SCREEN_STATE_OFF) main.postDelayed(confirmScreenOff, SCREEN_OFF_CONFIRM_MS)
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(confirmScreenOff) // nothing left running once the window is gone
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val total = MeasureSpec.getSize(widthMeasureSpec)
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) 0 else total - paddingLeft - paddingRight
        val smallest = if (smallestWidthDp >= 0) smallestWidthDp else resources.configuration.smallestScreenWidthDp
        val kv = keyboard
        // split: the strip and the keys across the whole width, the halves at its edges; Off is planned exactly as before. On
        // a screen that splits, one-handed mode and the width are set aside (as the settings say), and a page that cannot be
        // split (a number pad) is planned centred (Comfortable), so the pads do not jump to one side between two split pages
        var screen: ScreenShape? = null
        verdict = when {
            floating -> SplitVerdict.OFF // a floating panel is never split (and the last docked decision is left as it was)
            splitMode == SplitMode.OFF -> SplitVerdict.OFF // the 0.1.8 keyboard: the screen is not even read
            kv == null || available <= 0 -> SplitVerdict.UNKNOWN
            else -> {
                screen = screenShape(available / density)
                SplitDecision.decide(splitMode, screen, available / density)
            }
        }
        if (kv != null && available > 0 && !floating) publish(screen)
        val screenSplits = verdict.splits
        val split = screenSplits && kv!!.splittable
        if (split) BigScreen.planSplit(available, density, plan, kv!!.splitGap)
        // a number pad on a screen that splits: centred, also where a raised display size puts the smallest width under 600 dp
        else if (screenSplits) BigScreen.plan(BigScreenWidth.COMFORTABLE, available, density, maxOf(smallest, BigScreen.MIN_SMALLEST_DP.toInt()), plan)
        else if (floating) BigScreen.plan(BigScreenWidth.FULL, available, density, smallest, plan) // the panel's own width, edge to edge
        else BigScreen.plan(BigScreen.effectiveMode(widthMode, oneHanded), available, density, smallest, plan)
        kv?.setSplit(screenSplits)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as? MarginLayoutParams ?: continue
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT) continue
            lp.leftMargin = plan.left
            lp.rightMargin = plan.right
        }
        // measured next, in this same pass, so no extra layout is asked for
        keyboard?.setRowBoost(plan.rowBoost)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val over = overStrip
        val strip = stripChild()
        if (over != null && over.visibility != GONE && strip != null && strip !== over) {
            over.measure(MeasureSpec.makeMeasureSpec(strip.measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(strip.measuredHeight, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val over = overStrip
        val strip = stripChild()
        if (over != null && over.visibility != GONE && strip != null && strip !== over) {
            // the strip may have just given it its room (laying the strip out tells it): measured again here, in this pass
            if (over.isLayoutRequested || over.measuredWidth != strip.width || over.measuredHeight != strip.height) {
                over.measure(MeasureSpec.makeMeasureSpec(strip.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(strip.height, MeasureSpec.EXACTLY))
            }
            over.layout(strip.left, strip.top, strip.left + over.measuredWidth, strip.top + over.measuredHeight)
        }
    }

    // the screen read for the configuration it was read in: a measure with the same configuration reuses it (reading asks
    // the system, and allocates); a fold, an unfold, a rotation or a new display size changes the configuration
    private var shape: ScreenShape? = null
    private var shapeWidthDp = 0
    private var shapeHeightDp = 0
    private var shapeDensityDpi = 0
    private var shapeOrientation = 0

    /** The screen the keyboard is on: read from the window manager (once per configuration), or the sizes a test set. */
    private fun screenShape(measuredDp: Float): ScreenShape {
        if (windowHeightDp >= 0) {
            return ScreenShape(if (windowWidthDp >= 0) windowWidthDp.toFloat() else measuredDp, windowHeightDp.toFloat(), if (sizeScale > 0f) sizeScale else 1f)
        }
        val c = resources.configuration
        val cached = shape
        if (cached != null && shapeWidthDp == c.screenWidthDp && shapeHeightDp == c.screenHeightDp &&
            shapeDensityDpi == c.densityDpi && shapeOrientation == c.orientation
        ) return cached
        val read = ScreenShapes.of(context)
        shape = read
        shapeWidthDp = c.screenWidthDp
        shapeHeightDp = c.screenHeightDp
        shapeDensityDpi = c.densityDpi
        shapeOrientation = c.orientation
        return read
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) {
        super.onConfigurationChanged(newConfig)
        shape = null // read the screen again at the next measure
    }

    /** Tells Settings what was decided ([KeyboardSplitStatus]), only when it changed (nothing is allocated otherwise). */
    private fun publish(screen: ScreenShape?) {
        val last = KeyboardSplitStatus.last
        if (last != null && last.mode == splitMode && last.verdict == verdict && last.screen == screen) return
        KeyboardSplitStatus.last = KeyboardSplitStatus.Decision(splitMode, verdict, screen)
    }

    /** Where the keys are, in this view's coordinates (for tests). */
    fun keyboardBounds(out: android.graphics.Rect): Boolean {
        val kv: View = keyboard ?: return false
        out.set(kv.left, kv.top, kv.right, kv.bottom)
        return true
    }

    companion object {
        /** How long a "screen off" must last before voice typing is stopped (a fold or unfold reports it for less). */
        const val SCREEN_OFF_CONFIRM_MS = 300L
    }
}
