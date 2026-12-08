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

    /** The window's height in dp; -1 reads it from the configuration (tests set it). */
    var windowHeightDp = -1

    /** The keyboard in this column, which gets the row height boost. */
    var keyboard: KeyboardView? = null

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
        val heightDp = if (windowHeightDp >= 0) windowHeightDp else resources.configuration.screenHeightDp
        val kv = keyboard
        // split: the strip and the keys across the whole width, the halves at its edges; Off is planned exactly as before, and
        // so is Automatic while the user chose one-handed mode or a width other than Comfortable. On a screen that splits, a
        // page that cannot be split (a number pad) is planned centred (Comfortable), with one-handed mode and the width set
        // aside for it (as the settings say), so the pads do not jump to one side between two split pages
        val screenSplits = kv != null && available > 0 &&
            SplitDecision.shouldSplit(splitMode, available / density, heightDp.toFloat(), smallest, oneHanded != OneHandedMode.OFF, widthMode)
        val split = screenSplits && kv!!.splittable
        if (split) BigScreen.planSplit(available, density, plan)
        else if (screenSplits) BigScreen.plan(BigScreenWidth.COMFORTABLE, available, density, smallest, plan)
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
