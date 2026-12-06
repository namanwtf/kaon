package io.github.namanwtf.kaon.gestures

/**
 * User-facing switches and tunable thresholds. All distances are multiples of the size of the key the finger
 * landed on (so they scale with screen size, density and keyboard height automatically); only the minimum slop
 * is absolute (dp * [density]) so tiny keys still tolerate sensor jitter.
 *
 * [sensitivity] > 1 makes flicks, the space-bar trackpad start and the space-bar swipe trigger sooner, < 1 makes them need a
 * longer stroke (their distance thresholds are divided by it). It decides WHEN a gesture starts, never how fast the caret
 * moves once the trackpad runs, so the trackpad step is not scaled.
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
    /** A quick straight swipe along the space bar reports [GestureEvent.SpaceSwipe] (change language). Supersedes space-bar flicks. */
    val spaceSwipeEnabled: Boolean = false,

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

    // ---- flick up (insert the word on the key): stricter than the other flicks, and decided at the lift ----------------
    // A slight upward slide while typing, or a slow drag up through the strip, must never insert a word. Flick up
    // therefore needs more distance, a quicker start, a straighter path and a shorter overshoot than the other flicks.
    /**
     * The flick up of earlier versions: judged like the other flicks (0.6 key heights and 24 dp, a quarter of a second, 33
     * degrees, straightness 0.75) and committed as soon as the distance is reached. Kept reachable for people who liked it
     * (Settings, Gestures); the stricter rules below are the default.
     */
    val flickUpClassic: Boolean = false,
    /** Minimum upward travel, in key heights (the dp floor [flickUpMinDp] applies as well). */
    val flickUpMinKeyHeights: Float = 0.85f,
    /** Floor for the upward travel in dp (times [density], divided by [sensitivity]). */
    val flickUpMinDp: Float = 36f,
    /** The minimum travel must be reached this soon after touch-down: a slow drag upward is not a flick. */
    val flickUpMaxMillis: Long = 250,
    /**
     * A slower flick is accepted when its travel is clearly large: [flickUpSlowKeyHeights] key heights (and at least
     * [flickUpSlowMinDp]) within this long. Short and slow stays a slide, long and unhurried is a deliberate stroke.
     */
    val flickUpSlowMillis: Long = 480,
    val flickUpSlowKeyHeights: Float = 1.3f,
    val flickUpSlowMinDp: Float = 56f,
    /**
     * |sideways| / |upwards| must stay below this: 0.70 is 35 degrees off the vertical, which tolerates the drift of a thumb
     * that ends on the neighbouring key (the word of the key the touch STARTED on is inserted).
     */
    val flickUpAxisTolerance: Float = 0.70f,
    /** displacement / path length must be at least this. */
    val flickUpMinStraightness: Float = 0.85f,
    /** Longest path in key heights; a finger that keeps travelling further up (out of the keyboard, over the strip) is not flicking. */
    val flickUpMaxPathKeyHeights: Float = 1.7f,
    /**
     * Longest time from touch-down to lift. Long, so that the finger can rest on the hint word that is shown while it is
     * down, and slide back to cancel; what makes a flick a flick is [flickUpMaxMillis].
     */
    val flickUpMaxTotalMillis: Long = 1500,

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

    // ---- space-bar swipe (language) -------------------------------------------------------------------------------
    /** Shortest horizontal travel of a space-bar swipe, in dp (times [density], divided by [sensitivity]). */
    val spaceSwipeMinDp: Float = 28f,
    /** The horizontal travel must be at least this many times the vertical travel (about 40 degrees off the axis at most). */
    val spaceSwipeStraightness: Float = 1.2f,
    /**
     * A stroke that is still down this long after touch-down is a trackpad drag, not a swipe. While it is younger the
     * trackpad does not start, so that a quick swipe is still undecided when the finger lifts. Only while [spaceSwipeEnabled].
     */
    val spaceSwipeDecideMillis: Long = 200,
    /** A swipe lifts within this time; a slower stroke is never a swipe. */
    val spaceSwipeMaxMillis: Long = 600,
) {
    init {
        require(sensitivity > 0f && density > 0f)
        require(trackpadMaxGain >= 1f)
    }
}
