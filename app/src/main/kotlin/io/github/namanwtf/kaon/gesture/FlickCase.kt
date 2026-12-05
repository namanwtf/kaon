package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.keyboard.ShiftState
import java.util.Locale

/**
 * How a word inserted by a flick follows the shift key, like a typed letter would. Casing follows the language of the
 * keyboard ([locale], the layout's), not the device's: Turkish "iyi" capitalises to "İyi". Pure.
 */
object FlickCase {
    /** One-shot shift capitalises the first letter, caps lock shifts all of it, otherwise the word stays as it is. */
    fun apply(word: String, shift: ShiftState, locale: Locale = Locale.ROOT): String = when (shift) {
        ShiftState.OFF -> word
        ShiftState.ONCE -> CaseText.capitalizeFirst(word, locale)
        ShiftState.LOCKED -> CaseText.upper(word, locale)
    }

    /** What a key's hint looks like while shift is on (the first letter is enough: caps lock is not worth a third string). */
    fun shifted(word: String, locale: Locale = Locale.ROOT): String = CaseText.capitalizeFirst(word, locale)
}
