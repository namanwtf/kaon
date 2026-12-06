package io.github.namanwtf.kaon.keyboard

import android.content.Context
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

    /** The keyboard in this column, which gets the row height boost. */
    var keyboard: KeyboardView? = null

    /** The display's smallest side in dp; -1 reads it from the configuration (tests set it). */
    var smallestWidthDp = -1

    /** What the last measure decided (for tests). */
    val plan = BigScreen.Plan()

    /**
     * Called when the screen goes off while the keyboard's window is attached (voice typing stops its microphone then). Android
     * tells every view of a window ([View.onScreenStateChanged]), so no broadcast receiver is needed and nothing runs between.
     */
    var onScreenOff: (() -> Unit)? = null

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        if (screenState == SCREEN_STATE_OFF) onScreenOff?.invoke()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val total = MeasureSpec.getSize(widthMeasureSpec)
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) 0 else total - paddingLeft - paddingRight
        val smallest = if (smallestWidthDp >= 0) smallestWidthDp else resources.configuration.smallestScreenWidthDp
        BigScreen.plan(BigScreen.effectiveMode(widthMode, oneHanded), available, density, smallest, plan)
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
}
