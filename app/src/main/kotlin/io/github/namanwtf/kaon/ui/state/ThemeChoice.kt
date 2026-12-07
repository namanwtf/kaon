package io.github.namanwtf.kaon.ui.state

import android.content.Context
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * What tapping a theme, the Material You switch or Remove photo writes. Kept in one place so the stored choices stay
 * consistent: Kaon and Material You are the two looks `dynamic_color` chose between in 0.1.8, so picking one of them sets that
 * switch too (and the settings app follows, as it always did), and the switch moves the keyboard between them again.
 */
object ThemeChoice {
    /** Uses gallery theme [id]. Leaving the photo theme deletes the stored photo: nothing is kept that is not in use. */
    fun select(context: Context, prefs: KaonPrefs, id: String) {
        if (id != ThemeGallery.PHOTO) PhotoThemeStore.remove(context)
        when (id) {
            ThemeGallery.KAON -> prefs.dynamicColor = false
            ThemeGallery.MATERIAL_YOU -> prefs.dynamicColor = true
        }
        // a new photo in place of the old one leaves the stored id as it was, and an unchanged value tells no listener:
        // step through "" so that an open keyboard and the settings draw the new picture (one redraw, the keyboard coalesces them)
        if (id == ThemeGallery.PHOTO && prefs.keyboardTheme == id) prefs.keyboardTheme = ""
        prefs.keyboardTheme = id
    }

    /** The Material You switch: as in 0.1.8 it picks between Kaon and Material You when one of those two is in use. */
    fun setDynamic(prefs: KaonPrefs, on: Boolean) {
        prefs.dynamicColor = on
        if (prefs.keyboardTheme == ThemeGallery.KAON || prefs.keyboardTheme == ThemeGallery.MATERIAL_YOU) prefs.keyboardTheme = ""
    }

    /** Deletes the photo; if it was in use the keyboard goes back to the look the other settings describe (as in 0.1.8). */
    fun removePhoto(context: Context, prefs: KaonPrefs) {
        PhotoThemeStore.remove(context)
        if (prefs.keyboardTheme == ThemeGallery.PHOTO) prefs.keyboardTheme = ""
    }
}
