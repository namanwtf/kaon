package io.github.namanwtf.kaon.ime.swipe

import androidx.core.content.FileProvider

/**
 * Hands the file of recorded swipes to the app the user picks in Android's share sheet, and nothing else: not exported, it
 * serves only `cache/swipe-export/` (`res/xml/swipe_export_paths.xml`), and only to the app a share grants it to, for that
 * one share. The file exists only after a tap on Share (Settings, Gestures and swipe) and is deleted with the swipes.
 */
class SwipeExportProvider : FileProvider() {
    companion object {
        /** The authority after the application id. */
        const val SUFFIX = ".swipes"
    }
}
