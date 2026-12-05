package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.keyboard.ShiftState

/** How a word inserted by a flick follows the shift key, like a typed letter would. Pure. */
object FlickCase {
    /** One-shot shift capitalises the first letter, caps lock shifts all of it, otherwise the word stays as it is. */
    fun apply(word: String, shift: ShiftState): String = when (shift) {
        ShiftState.OFF -> word
        ShiftState.ONCE -> word.replaceFirstChar { it.titlecase() }
        ShiftState.LOCKED -> word.uppercase()
    }

    /** What a key's hint looks like while shift is on (the first letter is enough: caps lock is not worth a third string). */
    fun shifted(word: String): String = word.replaceFirstChar { it.titlecase() }
}
