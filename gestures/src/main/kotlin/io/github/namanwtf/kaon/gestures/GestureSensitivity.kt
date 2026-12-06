package io.github.namanwtf.kaon.gestures

/**
 * The one "Gesture sensitivity" choice: how much movement a gesture needs before it starts.
 *
 * Normal is the standard behaviour. For flick up it keeps the earlier distance, straightness and path; flick up adds only the
 * decision at the lift, a recoil latch, a 480 ms route for long strokes and 700 ms to lift. Light needs a shorter stroke (a quarter less) and
 * Firm a longer, straighter one. It scales when flicks and the trackpad START, never how fast the caret
 * moves once the trackpad runs.
 *
 * Flick up, which inserts a word, has its own profile per choice (the numbers are the effective ones, as the user feels them):
 * [flickUpMinKeyHeights] and [flickUpMinDp] of upward travel, the sideways tolerance, the straightness (displacement over
 * path) and the longest path in key heights; for the long flick up toward the suggestion bar (0.1.7) the longest time to the
 * lift, the straightness and the largest bow it allows (Light 900 ms / 0.80 / 18 %, Normal 800 ms / 0.85 / 15 %, Firm 700 ms /
 * 0.90 / 12 %; its distance, 1.3 key
 * heights at Normal, follows the factor like the others).
 */
enum class GestureSensitivity(
    val id: String,
    val factor: Float,
    val flickUpMinKeyHeights: Float,
    val flickUpMinDp: Float,
    val flickUpAxisTolerance: Float,
    val flickUpMinStraightness: Float,
    val flickUpMaxPathKeyHeights: Float,
    val flickUpLongMaxTotalMillis: Long,
    val flickUpLongMinStraightness: Float,
    val flickUpLongMaxBow: Float,
) {
    LIGHT("light", 1.25f, 0.48f, 19f, 0.75f, 0.70f, 2.2f, 900L, 0.80f, 0.18f),
    NORMAL("normal", 1f, 0.6f, 24f, 0.70f, 0.75f, 2.0f, 800L, 0.85f, 0.15f),
    FIRM("firm", 0.8f, 0.85f, 36f, 0.70f, 0.85f, 1.7f, 700L, 0.90f, 0.12f);

    /**
     * [base] with this choice applied: the sensitivity factor and the flick-up profile. The profile's numbers are the
     * effective ones, and the classifier divides distances by the factor, so the two distances are multiplied by it here.
     * Normal changes nothing but the profile's own defaults, which are the flick-up rules that were always there.
     */
    fun applyTo(base: GestureSettings): GestureSettings = base.copy(
        sensitivity = factor,
        flickUpMinKeyHeights = flickUpMinKeyHeights * factor,
        // only Firm adds a floor of its own; the others keep the shared 24 dp floor of flick up and down
        flickUpMinDp = if (this == FIRM) flickUpMinDp * factor else 0f,
        flickUpAxisTolerance = flickUpAxisTolerance,
        flickUpMinStraightness = flickUpMinStraightness,
        flickUpMaxPathKeyHeights = flickUpMaxPathKeyHeights,
        flickUpLongMaxTotalMillis = flickUpLongMaxTotalMillis,
        flickUpLongMinStraightness = flickUpLongMinStraightness,
        flickUpLongMaxBow = flickUpLongMaxBow,
    )

    companion object {
        fun fromId(id: String?): GestureSensitivity = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}
