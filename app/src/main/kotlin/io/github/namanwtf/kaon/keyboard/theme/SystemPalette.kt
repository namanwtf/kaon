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
        return try {
            fun c(res: Int) = context.getColor(res)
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
        } catch (_: android.content.res.Resources.NotFoundException) {
            null
        }
    }

    fun isSystemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** The theme for the user's current settings. */
    fun resolve(context: Context, prefs: KaonPrefs): KeyboardTheme = KeyboardThemes.resolve(
        mode = prefs.themeMode,
        systemDark = isSystemDark(context),
        useDynamic = prefs.dynamicColor,
        amoled = prefs.amoledBlack,
        palette = read(context),
    )
}
