package io.github.namanwtf.kaon.gestures

/**
 * User-facing switches and tunable thresholds. All distances are multiples of the size of the key the finger
 * landed on (so they scale with screen size, density and keyboard height automatically); only the minimum slop
 * is absolute (dp * [density]) so tiny keys still tolerate sensor jitter.
 *
 * [sensitivity] > 1 makes flicks and the space-bar trackpad start trigger sooner, < 1 makes them need a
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

    // ---- flick up (insert the word on the key): the same rules as the other flicks, plus what the cue and the lift need ----
    // Flick up is decided at the lift (the finger may still slide back to cancel) but is armed as soon as the stroke has
    // been a flick at any moment, so a thumb that recoils on lifting cannot cancel it. The values below are the standard
    // ("Normal") ones, the ones flick up has always had; Light and Firm replace them (see GestureSensitivity).
    /** Minimum upward travel, in key heights (the dp floor [minFlickVerticalDp] applies as well). */
    val flickUpMinKeyHeights: Float = 0.6f,
    /** Further floor for the upward travel in dp (times [density], divided by [sensitivity]); 0 = only [minFlickVerticalDp]. */
    val flickUpMinDp: Float = 0f,
    /** The minimum travel must be reached this soon after touch-down: a slow drag upward is not a flick. */
    val flickUpMaxMillis: Long = 250,
    /**
     * A slower flick is accepted when its travel is clearly large: [flickUpSlowKeyHeights] key heights (and at least
     * [flickUpSlowMinDp]) within this long. Short and slow stays a slide, long and unhurried is a deliberate stroke.
     * 0 = switched off.
     */
    val flickUpSlowMillis: Long = 480,
    val flickUpSlowKeyHeights: Float = 1.3f,
    val flickUpSlowMinDp: Float = 56f,
    /** |sideways| / |upwards| must stay below this: 0.70 is 35 degrees off the vertical (the word of the key the touch STARTED on is inserted). */
    val flickUpAxisTolerance: Float = 0.70f,
    /** displacement / path length must be at least this, at the moment the flick is armed (a lift recoil does not count). */
    val flickUpMinStraightness: Float = 0.75f,
    /** Longest path in key heights; a finger that keeps travelling further up (out of the keyboard, over the strip) is not flicking. */
    val flickUpMaxPathKeyHeights: Float = 2.0f,
    /**
     * Longest time from touch-down to lift. Long enough that the finger can rest on the hint word that is shown while it is
     * down, and slide back to cancel; what makes a flick a flick is [flickUpMaxMillis].
     */
    val flickUpMaxTotalMillis: Long = 700,

    // ---- long flick up: a thumb stroke toward the suggestion bar (0.1.7) ----
    // A real thumb flick toward the bar often starts on the middle or bottom row, runs past the top of the keyboard and slows at
    // the end: longer than [flickUpMaxPathKeyHeights] and sometimes slower than [flickUpMaxTotalMillis]. Such a stroke still inserts
    // the word when it went at least [flickUpSlowKeyHeights] up (reached as fast as a flick up must start: [flickUpMaxMillis] /
    // [flickUpSlowMillis]), stayed straight and stayed within [flickUpAxisTolerance] of the vertical, however far it went (inside the
    // keyboard or out of it). While a stroke from a letter is such a stroke, swipe typing does not claim it; as soon as it bends,
    // reverses or turns sideways it is swipe typing again (a swiped word changes direction).
    /** Longest time from touch-down to lift for a long flick up. 0 = no long flick up (the rules of 0.1.6). */
    val flickUpLongMaxTotalMillis: Long = 800,
    /**
     * Straightness a long flick up needs: farthest distance from the start / path length up to that point. A natural thumb arc
     * (bow at most a tenth of the stroke) keeps it above 0.97; a stroke that turns by half a key after two rows is below 0.85.
     */
    val flickUpLongMinStraightness: Float = 0.85f,
    /**
     * Largest bow of a long flick up: no point of the stroke may be farther from the straight line between the start and the
     * finger than this fraction of that line's length. A thumb that pivots at its base (radius 6 cm or more) bows a 2 to 4 cm
     * stroke by 2 to 9 %, and sensor jitter adds about 2 % on the shortest long flick; a swiped word that turns by half a key after
     * two rows bows 17 % or more.
     */
    val flickUpLongMaxBow: Float = 0.15f,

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
