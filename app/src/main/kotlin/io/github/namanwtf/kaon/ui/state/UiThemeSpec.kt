package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.keyboard.theme.ThemeMode

/** Which colour scheme the settings app is drawn with, decided from the user's choices. */
data class UiThemeSpec(
    val dark: Boolean,
    /** Material You colours (only ever true on Android 12+). */
    val dynamic: Boolean,
    /** Pure black background (only ever true in dark mode). */
    val amoled: Boolean,
) {
    companion object {
        const val DYNAMIC_MIN_SDK = 31

        fun resolve(mode: ThemeMode, systemDark: Boolean, dynamicPref: Boolean, amoledPref: Boolean, sdk: Int): UiThemeSpec {
            val dark = when (mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }
            return UiThemeSpec(dark = dark, dynamic = dynamicPref && sdk >= DYNAMIC_MIN_SDK, amoled = amoledPref && dark)
        }
    }
}
