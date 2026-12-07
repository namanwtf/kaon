package io.github.namanwtf.kaon.ui.state

import android.content.Context
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * What tapping a theme, the Material You switch or Remove photo writes. A tile sets the keyboard's theme and nothing else:
 * `dynamic_color` stays the user's own switch (it colours the settings app, and the keyboard only while no theme was ever
 * chosen in the gallery, exactly as in 0.1.8).
 */
object ThemeChoice {
    /** Uses gallery theme [id]. The photo is kept while the gallery is open, so going back to it costs nothing ([tidy]). */
    fun select(prefs: KaonPrefs, id: String) {
        // a new photo in place of the old one leaves the stored id as it was, and an unchanged value tells no listener:
        // step through "" so that an open keyboard and the settings draw the new picture (one redraw, the keyboard coalesces them)
        if (id == ThemeGallery.PHOTO && prefs.keyboardTheme == id) prefs.keyboardTheme = ""
        prefs.keyboardTheme = id
    }

    /** Whether the Material You switch also changes the keyboard: only for a user who never chose a theme (0.1.8's look). */
    fun dynamicMovesKeyboard(prefs: KaonPrefs): Boolean = prefs.keyboardTheme.isBlank()

    /**
     * Deletes the stored photo when it is not in use and nothing is bringing in a new one: called when the user leaves the
     * gallery, so a photo they browsed away from is not kept. Returns whether it deleted one.
     */
    fun tidy(context: Context, prefs: KaonPrefs): Boolean {
        if (prefs.keyboardTheme == ThemeGallery.PHOTO || PhotoImport.busy) return false
        if (!PhotoThemeStore.exists(context)) return false
        PhotoThemeStore.remove(context)
        return true
    }

    /** Deletes the photo; if it was in use the keyboard goes back to its standard look (Kaon, or Material You when that is on). */
    fun removePhoto(context: Context, prefs: KaonPrefs) {
        PhotoImport.cancel()
        PhotoThemeStore.remove(context)
        if (prefs.keyboardTheme == ThemeGallery.PHOTO) prefs.keyboardTheme = ""
    }
}
