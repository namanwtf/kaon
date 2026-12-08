package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.annotation.VisibleForTesting

/**
 * Reads the [ScreenShape] the keyboard is on, for the split keyboard's decision ([SplitDecision]) and for Settings.
 *
 * The size is the whole display area (`WindowManager.maximumWindowMetrics`, Android 11 and later; before that the display's
 * real size, `Display.getRealMetrics`): what the keyboard's window spans, the same in split screen or a small window, never
 * 0, and read fresh at every call. Only if those fail, the configuration's screen size, then the display metrics. (From
 * Android 15 the configuration's size includes the system bars, before it did not: the display area avoids that difference.)
 *
 * [ScreenShape.sizeScale] is the density now over the phone's default density (`DisplayMetrics.DENSITY_DEVICE_STABLE`, which
 * the Display size setting does not change), so a raised display size does not make an unfolded screen look like a phone.
 * [ScreenShape.shortSideInches] comes from the display's own dots per inch, when they are believable.
 *
 * Callers keep the answer while the configuration stays the same ([BigScreenFrame]): reading it asks the system.
 */
object ScreenShapes {
    /**
     * A display size scale under this is taken as this (a default density that is too high for this screen, which would
     * make the screen look bigger than it is); above [MAX_SIZE_SCALE] it is not believed at all and taken as 1. Android
     * offers 0.85 to 1.5.
     */
    const val MIN_SIZE_SCALE = 0.75f
    const val MAX_SIZE_SCALE = 1.75f

    /** Dots per inch a display can really have (phones 380 to 560, tablets 180 to 360); outside, the inches are unknown. */
    const val MIN_PHYSICAL_DPI = 100f
    const val MAX_PHYSICAL_DPI = 800f

    /** The phone's default density in dpi; 0 reads `DisplayMetrics.DENSITY_DEVICE_STABLE`. Tests set it. */
    @VisibleForTesting
    @Volatile
    var defaultDensityDpi = 0

    /** The display's dots per inch; 0 reads the display's own. Tests set it. */
    @VisibleForTesting
    @Volatile
    var physicalDpi = 0f

    /** How many times the system was asked (tests check that a measure does not ask it again). */
    @VisibleForTesting
    @Volatile
    var reads = 0

    fun of(context: Context): ScreenShape {
        reads++
        val res = context.resources
        val metrics = res.displayMetrics
        val config = res.configuration
        val density = metrics.density
        if (density <= 0f) return ScreenShape(0f, 0f)
        var wPx = 0
        var hPx = 0
        val wm = runCatching { context.getSystemService(WindowManager::class.java) }.getOrNull()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { wm?.maximumWindowMetrics?.bounds }.getOrNull()
            if (bounds != null) { wPx = bounds.width(); hPx = bounds.height() }
        }
        val real = runCatching { DisplayMetrics().also { @Suppress("DEPRECATION") wm!!.defaultDisplay.getRealMetrics(it) } }.getOrNull()
        if ((wPx <= 0 || hPx <= 0) && real != null) { wPx = real.widthPixels; hPx = real.heightPixels }
        var w: Float
        var h: Float
        if (wPx > 0 && hPx > 0) {
            w = wPx / density
            h = hPx / density
        } else if (config.screenWidthDp > 0 && config.screenHeightDp > 0) {
            w = config.screenWidthDp.toFloat()
            h = config.screenHeightDp.toFloat()
        } else {
            w = metrics.widthPixels / density
            h = metrics.heightPixels / density
        }
        val dpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi
        val scale = sizeScale(dpi, if (defaultDensityDpi > 0) defaultDensityDpi else DisplayMetrics.DENSITY_DEVICE_STABLE)
        val xdpi = if (physicalDpi > 0f) physicalDpi else real?.xdpi ?: metrics.xdpi
        val ydpi = if (physicalDpi > 0f) physicalDpi else real?.ydpi ?: metrics.ydpi
        return ScreenShape(w, h, scale, shortSideInches(minOf(w, h) * density, xdpi, ydpi))
    }

    /**
     * [densityDpi] over [defaultDpi]: at least [MIN_SIZE_SCALE], and 1 when either is unknown or the answer is above
     * [MAX_SIZE_SCALE] (not a display size a phone offers).
     */
    fun sizeScale(densityDpi: Int, defaultDpi: Int): Float {
        if (densityDpi <= 0 || defaultDpi <= 0) return 1f
        val scale = densityDpi / defaultDpi.toFloat()
        return if (scale > MAX_SIZE_SCALE) 1f else scale.coerceAtLeast(MIN_SIZE_SCALE)
    }

    /**
     * The physical length of a side of [px] pixels, or 0 when the display's dots per inch are not believable (outside
     * [MIN_PHYSICAL_DPI] to [MAX_PHYSICAL_DPI], or the two directions more than 15 % apart).
     */
    fun shortSideInches(px: Float, xdpi: Float, ydpi: Float): Float {
        if (px <= 0f || xdpi !in MIN_PHYSICAL_DPI..MAX_PHYSICAL_DPI || ydpi !in MIN_PHYSICAL_DPI..MAX_PHYSICAL_DPI) return 0f
        val mean = (xdpi + ydpi) * 0.5f
        if (kotlin.math.abs(xdpi - ydpi) > 0.15f * mean) return 0f
        return px / mean
    }
}

/**
 * What the keyboard last decided about the split, for Settings ("The keyboard last decided: ..."). The keyboard and Settings
 * run in the same process (the manifest declares no other), so a field is enough; it is empty until the keyboard has been
 * shown since the app started. Written on the main thread by [BigScreenFrame] when the decision changes.
 */
object KeyboardSplitStatus {
    /** One decision: the mode it was made under, the answer, and the screen it was made for (null when not read: Off). */
    class Decision(val mode: SplitMode, val verdict: SplitVerdict, val screen: ScreenShape?)

    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    /** The last decision, or null before the keyboard is first measured. Setting it tells the listeners. */
    @Volatile
    var last: Decision? = null
        set(value) {
            field = value
            for (l in listeners) l()
        }

    /** [listener] is called after every new decision (on the thread that made it: the main thread), until removed. */
    fun listen(listener: () -> Unit) { listeners.add(listener) }

    fun stopListening(listener: () -> Unit) { listeners.remove(listener) }
}
