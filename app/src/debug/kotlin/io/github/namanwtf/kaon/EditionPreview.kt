package io.github.namanwtf.kaon

/**
 * Debug and QA builds: tests may render the other edition's screens (docs/UPDATES.md, "The offline edition") by providing
 * `LocalOfflineEdition`. Release builds have false here (app/src/release), so their screens follow [Edition.OFFLINE] alone and
 * R8 removes the other edition's code and words.
 */
internal object EditionPreview {
    const val ALLOWED = true
}
