package io.github.namanwtf.kaon.keyboard

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Where the floating keyboard is and how big it is, for one orientation (see docs/BIG_SCREENS.md, "Floating keyboard").
 *
 * The position is kept as a share of the room the panel leaves on screen, not in pixels: [x] 0 is against the left edge of
 * the usable area (the window less the system bars and cutouts), 1 against its right edge, and the same for [y] from top to
 * bottom. So a panel put in a corner stays in that corner when the window gets smaller or bigger (a fold, an unfold, split
 * screen), and whatever the window, a share between 0 and 1 is always on screen.
 */
data class FloatPlace(
    val x: Float,
    val y: Float,
    /** The panel's width in dp; narrowed to the usable width where that is less ([FloatingKeyboard.panelWidthDp]). */
    val widthDp: Float,
    /** The height of the keys' rows in percent of the default row, as "Key height" (60 to 150). */
    val heightPercent: Int,
) {
    /** The same place with every value in its range (a hand-edited or damaged value is never used as it is). */
    fun clamped(): FloatPlace = FloatPlace(
        x = if (x.isNaN()) 0.5f else x.coerceIn(0f, 1f),
        y = if (y.isNaN()) 1f else y.coerceIn(0f, 1f),
        widthDp = if (widthDp.isNaN()) FloatingKeyboard.MIN_WIDTH_DP else widthDp.coerceIn(FloatingKeyboard.MIN_WIDTH_DP, FloatingKeyboard.MAX_WIDTH_DP),
        heightPercent = heightPercent.coerceIn(FloatingKeyboard.MIN_HEIGHT_PERCENT, FloatingKeyboard.MAX_HEIGHT_PERCENT),
    )
}

/** The places of both orientations, as stored in [io.github.namanwtf.kaon.settings.KaonPrefs.Keys.FLOATING_PLACE]. */
data class FloatPlaces(val portrait: FloatPlace? = null, val landscape: FloatPlace? = null) {
    /** The place kept for this orientation, or null: never moved or resized there (the default place is used). */
    fun of(landscape: Boolean): FloatPlace? = if (landscape) this.landscape else portrait

    fun with(landscape: Boolean, place: FloatPlace?): FloatPlaces =
        if (landscape) copy(landscape = place?.clamped()) else copy(portrait = place?.clamped())

    /** The stored text: `portrait=x,y,width,height;landscape=...`, a missing orientation left out; empty for none. */
    fun format(): String = listOfNotNull(portrait?.let { "$PORTRAIT=${it.text()}" }, landscape?.let { "$LANDSCAPE=${it.text()}" }).joinToString(";")

    companion object {
        private const val PORTRAIT = "portrait"
        private const val LANDSCAPE = "landscape"

        private fun FloatPlace.text(): String =
            String.format(Locale.ROOT, "%.4f,%.4f,%.1f,%d", x, y, widthDp, heightPercent)

        /** Reads a stored value; an orientation whose text cannot be read is left out (its default place is used). */
        fun parse(stored: String?): FloatPlaces {
            if (stored.isNullOrBlank()) return FloatPlaces()
            var p: FloatPlace? = null
            var l: FloatPlace? = null
            for (part in stored.split(';')) {
                val name = part.substringBefore('=', "").trim()
                val place = placeOf(part.substringAfter('=', "")) ?: continue
                when (name) {
                    PORTRAIT -> p = place
                    LANDSCAPE -> l = place
                }
            }
            return FloatPlaces(p, l)
        }

        private fun placeOf(text: String): FloatPlace? {
            val v = text.split(',').map { it.trim() }
            if (v.size != 4) return null
            val x = v[0].toFloatOrNull() ?: return null
            val y = v[1].toFloatOrNull() ?: return null
            val w = v[2].toFloatOrNull() ?: return null
            val h = v[3].toIntOrNull() ?: return null
            if (x.isNaN() || y.isNaN() || w.isNaN() || x.isInfinite() || y.isInfinite() || w.isInfinite()) return null
            return FloatPlace(x, y, w, h).clamped()
        }
    }
}

/** The rules of the floating keyboard's size and position, shared by the view, the keyboard service and the tests. */
object FloatingKeyboard {
    /** The narrowest panel: ten letter keys of about 20 dp. A screen narrower than this gets its whole width. */
    const val MIN_WIDTH_DP = 240f

    /** The widest panel kept (the usable width narrows it further). */
    const val MAX_WIDTH_DP = 1200f

    /** The keys' height, in percent of the default row: the range of the "Key height" setting. */
    const val MIN_HEIGHT_PERCENT = KeyboardMetrics.MIN_SCALE_PERCENT
    const val MAX_HEIGHT_PERCENT = KeyboardMetrics.MAX_SCALE_PERCENT

    /**
     * A floating keyboard starts a little lower than the docked one: 85 % of the user's own key height (85 % of the default
     * row with the default key height), within the range above ([defaultHeightPercent]).
     */
    const val DEFAULT_HEIGHT_PERCENT = 85

    /** The keys' height a floating keyboard starts with, for a docked key height of [keyHeightPercent]. */
    fun defaultHeightPercent(keyHeightPercent: Int): Int =
        (keyHeightPercent * DEFAULT_HEIGHT_PERCENT / 100f).roundToInt().coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)

    /** Upright: 90 % of the usable width, at most [DEFAULT_MAX_WIDTH_DP]. Sideways: 55 %, at most the same. */
    const val DEFAULT_PORTRAIT_SHARE = 0.9f
    const val DEFAULT_LANDSCAPE_SHARE = 0.55f
    const val DEFAULT_MAX_WIDTH_DP = 480f

    /** One step of the accessibility actions: a tenth of the room to move in, 24 dp of width, 10 % of height. */
    const val MOVE_STEP = 0.1f
    const val WIDTH_STEP_DP = 24f
    const val HEIGHT_STEP_PERCENT = 10

    /** Where a keyboard that was never moved in this orientation floats: centred, at the bottom of the usable area. */
    fun defaultPlace(landscape: Boolean, areaWidthDp: Float, keyHeightPercent: Int = 100): FloatPlace {
        val share = if (landscape) DEFAULT_LANDSCAPE_SHARE else DEFAULT_PORTRAIT_SHARE
        val width = (areaWidthDp * share).coerceAtMost(DEFAULT_MAX_WIDTH_DP).coerceAtLeast(MIN_WIDTH_DP)
        return FloatPlace(0.5f, 1f, width, defaultHeightPercent(keyHeightPercent))
    }

    /** The panel's width in dp for [place] in an area [areaWidthDp] wide: at least [MIN_WIDTH_DP], never wider than the area. */
    fun panelWidthDp(place: FloatPlace, areaWidthDp: Float): Float {
        if (areaWidthDp <= 0f) return 0f
        return place.widthDp.coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP).coerceAtMost(areaWidthDp)
    }

    /** The panel's start (left or top) in pixels: [share] of the room the panel leaves in an area [areaSize] long. */
    fun start(share: Float, areaStart: Int, areaSize: Int, panelSize: Int): Int {
        val room = areaSize - panelSize
        if (room <= 0) return areaStart // taller (or wider) than the area: its start edge stays on screen
        return areaStart + (share.coerceIn(0f, 1f) * room).roundToInt()
    }

    /** The share of the room for a panel whose start is [pos]: clamped, so a drag past an edge stops at that edge. */
    fun shareAt(pos: Int, areaStart: Int, areaSize: Int, panelSize: Int, keep: Float): Float {
        val room = areaSize - panelSize
        if (room <= 0) return keep.coerceIn(0f, 1f)
        return ((pos - areaStart).toFloat() / room).coerceIn(0f, 1f)
    }

    /**
     * The keys' height after a resize that made the keys [keysHeightPx] pixels tall from [startPx] at [startPercent]: the
     * height of a row follows the percentage, so the share of the new height is the share of the percentage; then clamped.
     */
    fun heightPercentFor(startPercent: Int, startPx: Int, keysHeightPx: Int): Int {
        if (startPx <= 0) return startPercent.coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)
        return (startPercent * keysHeightPx.toFloat() / startPx).roundToInt().coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)
    }
}
