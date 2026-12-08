package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.annotation.VisibleForTesting

/**
 * Reads the [ScreenShape] the keyboard is on, for the split keyboard's decision ([SplitDecision]) and for Settings, which
 * must say the same thing.
 *
 * The size is the whole display area (`WindowManager.maximumWindowMetrics`, Android 11 and later): what the keyboard's
 * window spans, the same in split screen or a small window, never 0, and read fresh at every call, so a fold, an unfold and
 * a rotation are followed. Before Android 11, or if that fails, the configuration's screen size, then the display metrics.
 * (From Android 15 the configuration's size includes the system bars, before it did not: the display area avoids that
 * difference.)
 *
 * [ScreenShape.sizeScale] is the density now over the phone's default density (`DisplayMetrics.DENSITY_DEVICE_STABLE`, which
 * the Display size setting does not change), so a raised display size does not make an unfolded screen look like a phone.
 */
object ScreenShapes {
    /** Display size scales outside this range are not believed (a wrong default density): the scale is taken as 1. */
    const val MIN_SIZE_SCALE = 0.75f
    const val MAX_SIZE_SCALE = 1.75f

    /** The phone's default density in dpi; 0 reads `DisplayMetrics.DENSITY_DEVICE_STABLE`. Tests set it. */
    @VisibleForTesting
    @Volatile
    var defaultDensityDpi = 0

    fun of(context: Context): ScreenShape {
        val res = context.resources
        val metrics = res.displayMetrics
        val config = res.configuration
        val density = metrics.density
        if (density <= 0f) return ScreenShape(0f, 0f)
        var w = 0f
        var h = 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                w = bounds.width() / density
                h = bounds.height() / density
            }
        }
        if (w <= 0f || h <= 0f) {
            if (config.screenWidthDp > 0 && config.screenHeightDp > 0) {
                w = config.screenWidthDp.toFloat()
                h = config.screenHeightDp.toFloat()
            } else {
                w = metrics.widthPixels / density
                h = metrics.heightPixels / density
            }
        }
        val dpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi
        return ScreenShape(w, h, sizeScale(dpi, if (defaultDensityDpi > 0) defaultDensityDpi else DisplayMetrics.DENSITY_DEVICE_STABLE))
    }

    /** [densityDpi] over [defaultDpi], or 1 when either is unknown or the answer is not a display size a phone offers. */
    fun sizeScale(densityDpi: Int, defaultDpi: Int): Float {
        if (densityDpi <= 0 || defaultDpi <= 0) return 1f
        val scale = densityDpi / defaultDpi.toFloat()
        return if (scale in MIN_SIZE_SCALE..MAX_SIZE_SCALE) scale else 1f
    }
}
