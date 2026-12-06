package io.github.namanwtf.kaon.gestures

/**
 * User-facing switches and tunable thresholds. All distances are multiples of the size of the key the finger
 * landed on (so they scale with screen size, density and keyboard height automatically); only the minimum slop
 * is absolute (dp * [density]) so tiny keys still tolerate sensor jitter.
 *
 * [sensitivity] > 1 makes flicks and the trackpad trigger sooner (distance thresholds are divided by it).
 */
data class GestureSettings(
    // ---- individual switches -------------------------------------------------------------------------------------
    val flickUpEnabled: Boolean = true,
    val flickDownEnabled: Boolean = true,
    val flickLeftEnabled: Boolean = true,
    /** Optional (undo / redo word); off by default. */
    val flickRightEnabled: Boolean = false,
    /** Dragging along the space bar moves the caret. When on, flicks from the space bar are not recognised. */
    val spaceTrackpadEnabled: Boolean = true,
    /** Long press (not on a popup key / delete) then drag anywhere moves the caret. */
    val longPressTrackpadEnabled: Boolean = true,
    val swipeTypingEnabled: Boolean = true,

    // ---- scale ----------------------------------------------------------------------------------------------------
    val sensitivity: Float = 1f,
    val density: Float = 1f,
    val minSlopDp: Float = 3f,
    /**
     * The system's touch slop in pixels (ViewConfiguration.getScaledTouchSlop): the tap slop is never smaller. 0 = not used,
     * which is what the pure tests assume.
     */
    val touchSlopPx: Float = 0f,
    /**
     * Floors for the flick distances in dp (times [density]). Distances are multiples of the key's height, which is small
     * when the user shrinks the keyboard (60 %: a flick up would fire at 16 dp and a thumb that rolls on lifting inserts a
     * word). 0 = no floor.
     */
    val minFlickVerticalDp: Float = 0f,
    val minFlickHorizontalDp: Float = 0f,

    // ---- tap / flick ----------------------------------------------------------------------------------------------
    /** Movement up to this (key heights) is jitter and never prevents a tap. */
    val tapSlopKeyHeights: Float = 0.30f,
    /** Minimum vertical displacement for a flick up/down, in key heights. */
    val flickMinVerticalKeyHeights: Float = 0.6f,
    /** Minimum horizontal displacement for a flick left/right, in key heights (horizontal is riskier: swipe typing). */
    val flickMinHorizontalKeyHeights: Float = 1.0f,
    /** The minimum displacement must be reached within this time from touch-down. */
    val flickMaxMillis: Long = 250,
    /** Whole stroke (down to up) must not last longer than this to count as a flick. */
    val flickMaxTotalMillis: Long = 500,
    /** Longest path (key heights) a flick may have; longer strokes from a letter are swipe typing. */
    val flickMaxPathKeyHeights: Float = 2.0f,
    /** |minor axis| / |major axis| must stay below this (0.65 is about 33 degrees off the axis). */
    val flickAxisTolerance: Float = 0.65f,
    /** displacement / path length must be at least this (rejects curved paths). */
    val flickMinStraightness: Float = 0.75f,

    // ---- long press / trackpad / swipe typing --------------------------------------------------------------------
    val longPressMillis: Long = 300,
    /** Drag distance on the space bar before the trackpad starts (key heights). */
    val spaceTrackpadStartKeyHeights: Float = 0.5f,
    /** Drag distance after a long press before the trackpad starts (key heights). */
    val longPressTrackpadStartKeyHeights: Float = 0.35f,
    /**
     * One character step per this much horizontal movement (key heights) at normal speed. Key height, not width,
     * because the space bar is much wider than a letter key but as tall as one.
     */
    val trackpadStepKeyHeights: Float = 0.35f,
    /** One line per this much vertical movement (key heights). */
    val trackpadLineKeyHeights: Float = 1.0f,
    /** Horizontal speed (key heights per second) above which steps are accelerated. */
    val trackpadAccelStartKeyHeightsPerSecond: Float = 3f,
    /** Speed multiplier reached at three times the acceleration start speed. 1 disables acceleration. */
    val trackpadMaxGain: Float = 3f,
    /** A stroke from a letter whose path exceeds this many key widths is swipe typing. */
    val swipeStartKeyWidths: Float = 2.7f,
) {
    init {
        require(sensitivity > 0f && density > 0f)
        require(trackpadMaxGain >= 1f)
    }
}
