package io.github.namanwtf.kaon.gestures

/** Coarse class of a finished touch; every [GestureEvent] maps to exactly one of these (see [GestureEvent.kind]). */
enum class GestureKind { TAP, FLICK_UP, FLICK_DOWN, FLICK_LEFT, FLICK_RIGHT, SPACE_SWIPE, TRACKPAD, SWIPE_TYPING, LONG_PRESS, CANCELLED }
