package io.github.namanwtf.kaon

/**
 * Release builds: the screens follow [Edition.OFFLINE] alone, a constant, so R8 removes the other edition's code and words
 * from the APK (the standard edition carries none of the offline edition's). Debug and QA builds have true (app/src/debug).
 */
internal object EditionPreview {
    const val ALLOWED = false
}
