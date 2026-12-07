package io.github.namanwtf.kaon.keyboard.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import io.github.namanwtf.kaon.settings.KaonPrefs

/** Android-side helpers that feed [KeyboardThemes]. */
object SystemPalette {
    /** The Material You palette, or null before Android 12. */
    fun read(context: Context): DynamicPalette? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return read { context.getColor(it) }
    }

    /**
     * The palette from [c]: the tones 0.1.8 read, then the gallery's extra tones (0.1.9) in a try of their own, so that a
     * phone that fails on one of those still gets 0.1.8's Material You (its variants then use the nearest tones it has).
     */
    internal fun read(c: (Int) -> Int): DynamicPalette? {
        val base = try {
            DynamicPalette(
                neutral1_0 = c(android.R.color.system_neutral1_0),
                neutral1_10 = c(android.R.color.system_neutral1_10),
                neutral1_50 = c(android.R.color.system_neutral1_50),
                neutral1_100 = c(android.R.color.system_neutral1_100),
                neutral1_200 = c(android.R.color.system_neutral1_200),
                neutral1_300 = c(android.R.color.system_neutral1_300),
                neutral1_700 = c(android.R.color.system_neutral1_700),
                neutral1_800 = c(android.R.color.system_neutral1_800),
                neutral1_900 = c(android.R.color.system_neutral1_900),
                neutral2_100 = c(android.R.color.system_neutral2_100),
                neutral2_200 = c(android.R.color.system_neutral2_200),
                neutral2_700 = c(android.R.color.system_neutral2_700),
                neutral2_800 = c(android.R.color.system_neutral2_800),
                accent1_100 = c(android.R.color.system_accent1_100),
                accent1_200 = c(android.R.color.system_accent1_200),
                accent1_600 = c(android.R.color.system_accent1_600),
                accent1_700 = c(android.R.color.system_accent1_700),
                accent1_800 = c(android.R.color.system_accent1_800),
            )
        } catch (_: Exception) {
            return null
        }
        return try {
            base.copy(
                neutral1_400 = c(android.R.color.system_neutral1_400),
                neutral2_50 = c(android.R.color.system_neutral2_50),
                neutral2_600 = c(android.R.color.system_neutral2_600),
                neutral2_900 = c(android.R.color.system_neutral2_900),
                accent1_50 = c(android.R.color.system_accent1_50),
                accent1_300 = c(android.R.color.system_accent1_300),
                accent1_900 = c(android.R.color.system_accent1_900),
                accent2_50 = c(android.R.color.system_accent2_50),
                accent2_100 = c(android.R.color.system_accent2_100),
                accent2_200 = c(android.R.color.system_accent2_200),
                accent2_600 = c(android.R.color.system_accent2_600),
                accent2_700 = c(android.R.color.system_accent2_700),
                accent2_800 = c(android.R.color.system_accent2_800),
                accent2_900 = c(android.R.color.system_accent2_900),
                accent3_100 = c(android.R.color.system_accent3_100),
                accent3_200 = c(android.R.color.system_accent3_200),
                accent3_600 = c(android.R.color.system_accent3_600),
                accent3_800 = c(android.R.color.system_accent3_800),
            )
        } catch (_: Exception) {
            base
        }
    }

    fun isSystemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /**
     * The theme for the user's current settings: the gallery choice with its light or dark variant and the key options. With
     * no gallery choice (every user of 0.1.8 until they pick one) this is exactly the theme 0.1.8 resolved.
     */
    fun resolve(context: Context, prefs: KaonPrefs): KeyboardTheme = ThemeResolver.resolve(inputs(context, prefs))

    /** Everything [resolve] decides from, read once. */
    fun inputs(context: Context, prefs: KaonPrefs, systemDark: Boolean = isSystemDark(context)): ThemeInputs = ThemeInputs(
        themeId = prefs.keyboardTheme,
        mode = prefs.themeMode,
        systemDark = systemDark,
        dynamicPref = prefs.dynamicColor,
        amoled = prefs.amoledBlack,
        palette = read(context),
        options = KeyOptions(prefs.keyBorders, KeyCorners.fromId(prefs.keyCorners), KeyGap.fromId(prefs.keyGap)),
        photo = PhotoThemeStore.backdrop(context, prefs.photoDim, PhotoBlur.fromId(prefs.photoBlur)),
    )
}
