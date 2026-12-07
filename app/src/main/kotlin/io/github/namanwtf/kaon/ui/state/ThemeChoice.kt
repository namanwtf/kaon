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

    /** Appearance or Themes pages on screen now, in every settings window of this process. */
    private val themePagesShown = java.util.concurrent.atomic.AtomicInteger(0)
    private val startTidied = java.util.concurrent.atomic.AtomicBoolean(false)

    /** A settings window shows (+1) or stops showing (-1) Appearance or Themes. */
    fun themePages(delta: Int) {
        themePagesShown.addAndGet(delta)
    }

    /**
     * The user went from Appearance or Themes to another page of the settings: the photo is deleted if it is not in use, and
     * no other settings window still shows those pages. Returns whether it deleted one.
     */
    fun leftThemePages(context: Context, prefs: KaonPrefs): Boolean =
        if (themePagesShown.get() > 0) false else tidy(context, prefs)

    /**
     * The settings app starts afresh (once per process): a photo left unused last time is deleted, unless the app opens on
     * Appearance or Themes, where the user may still be trying it (then leaving those pages tidies it). Returns whether it
     * deleted one.
     */
    fun atColdStart(context: Context, prefs: KaonPrefs, onThemePages: Boolean): Boolean {
        if (!startTidied.compareAndSet(false, true) || onThemePages) return false
        return tidy(context, prefs)
    }

    /** Forgets the process's state above (tests start each case as a fresh process would). */
    internal fun resetForTest() {
        themePagesShown.set(0)
        startTidied.set(false)
    }

    /**
     * Deletes the stored photo when it is not in use and nothing is bringing in a new one, so a photo the user browsed away
     * from is not kept. Called only by [leftThemePages] and [atColdStart]: leaving the app (to try a theme in a chat) keeps
     * it. Returns whether it deleted one.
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
