package io.github.namanwtf.kaon.gestures

/**
 * The one "Gesture sensitivity" choice: how much movement a gesture needs before it starts.
 *
 * Light needs a shorter stroke (a quarter less), Firm a longer one (a quarter more), Normal is the standard behaviour. It
 * scales when flicks, the space-bar swipe and the trackpad START, never how fast the caret moves once the trackpad runs, and
 * never the safety rules (a slow drag is still not a flick, a diagonal still is not a flick up).
 */
enum class GestureSensitivity(val id: String, val factor: Float) {
    LIGHT("light", 1.25f),
    NORMAL("normal", 1f),
    FIRM("firm", 0.8f);

    companion object {
        fun fromId(id: String?): GestureSensitivity = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}
