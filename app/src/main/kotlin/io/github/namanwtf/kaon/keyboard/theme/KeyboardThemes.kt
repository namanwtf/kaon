package io.github.namanwtf.kaon.keyboard.theme

import kotlin.math.pow

/** Builds [KeyboardTheme]s from the Kaon palette or from Material You colours. */
object KeyboardThemes {
    // Kaon palette
    const val NAVY = 0xFF070A14.toInt()
    const val BLUE = 0xFF4F8BFF.toInt()
    const val VIOLET = 0xFFA06BFF.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    fun kaonDark(amoled: Boolean = false): KeyboardTheme {
        val bg = if (amoled) BLACK else NAVY
        return KeyboardTheme(
            isDark = true,
            background = bg,
            keyFill = if (amoled) 0xFF14182A.toInt() else 0xFF1B2238.toInt(),
            keyFillPressed = 0xFF34426F.toInt(),
            // shift, delete, ?123 and the globe sit a step above the letter keys, so they read as keys on the dark background
            // (1.48:1 and 1.45:1 against it; they used to be darker than the letters and almost vanished at 1.1:1)
            specialKeyFill = if (amoled) 0xFF222842.toInt() else 0xFF252E4C.toInt(),
            specialKeyFillPressed = if (amoled) 0xFF38446F.toInt() else 0xFF3A4878.toInt(),
            accentKeyFill = BLUE,
            accentKeyFillPressed = 0xFF7AA6FF.toInt(),
            keyText = 0xFFE8ECF8.toInt(),
            specialKeyText = 0xFFC9D1EA.toInt(),
            accentKeyText = NAVY,
            hintText = 0xFF7F8AB0.toInt(),
            previewFill = 0xFF2A3560.toInt(),
            previewText = WHITE,
            popupFill = 0xFF232B47.toInt(),
            popupHighlightFill = BLUE,
            popupText = 0xFFE8ECF8.toInt(),
            popupHighlightText = NAVY,
            stripBackground = bg,
            stripText = 0xFFC9D1EA.toInt(),
            stripAccentText = 0xFFB99BFF.toInt(),
            stripDivider = if (amoled) 0xFF1B2238.toInt() else 0xFF1B2238.toInt(),
        )
    }

    fun kaonLight(): KeyboardTheme = KeyboardTheme(
        isDark = false,
        background = 0xFFEDF0F8.toInt(),
        keyFill = WHITE,
        keyFillPressed = 0xFFC3CCE6.toInt(),
        specialKeyFill = 0xFFD5DBEC.toInt(),
        specialKeyFillPressed = 0xFFB4BFDD.toInt(),
        accentKeyFill = 0xFF2F6BE6.toInt(),
        accentKeyFillPressed = 0xFF1F55C4.toInt(),
        keyText = 0xFF11162A.toInt(),
        specialKeyText = 0xFF2A3350.toInt(),
        accentKeyText = WHITE,
        hintText = 0xFF68729A.toInt(),
        previewFill = WHITE,
        previewText = 0xFF11162A.toInt(),
        popupFill = WHITE,
        popupHighlightFill = 0xFF2F6BE6.toInt(),
        popupText = 0xFF11162A.toInt(),
        popupHighlightText = WHITE,
        stripBackground = 0xFFEDF0F8.toInt(),
        stripText = 0xFF2A3350.toInt(),
        stripAccentText = 0xFF6B3FD1.toInt(),
        stripDivider = 0xFFD5DBEC.toInt(),
    )

    /** Material You theme from the system palette. */
    fun dynamic(dark: Boolean, amoled: Boolean, p: DynamicPalette): KeyboardTheme =
        if (dark) {
            val bg = if (amoled) BLACK else p.neutral1_900
            val special = if (amoled) p.neutral2_800 else p.neutral2_700
            KeyboardTheme(
                isDark = true,
                background = bg,
                keyFill = if (amoled) p.neutral1_900 else p.neutral1_800,
                keyFillPressed = p.neutral1_700,
                specialKeyFill = special,
                // a lighter tone of the special key fill, so a press is always visible whatever the wallpaper's palette
                specialKeyFillPressed = KeyboardTheme.lerpColor(special, p.neutral2_100, 0.18f),
                accentKeyFill = p.accent1_200,
                accentKeyFillPressed = p.accent1_100,
                keyText = p.neutral1_100,
                specialKeyText = p.neutral2_100,
                accentKeyText = p.accent1_800,
                hintText = p.neutral2_200,
                previewFill = p.neutral1_700,
                previewText = p.neutral1_50,
                popupFill = p.neutral1_800,
                popupHighlightFill = p.accent1_200,
                popupText = p.neutral1_100,
                popupHighlightText = p.accent1_800,
                stripBackground = bg,
                stripText = p.neutral2_100,
                stripAccentText = p.accent1_200,
                stripDivider = p.neutral1_800,
            )
        } else {
            KeyboardTheme(
                isDark = false,
                background = p.neutral1_100,
                keyFill = p.neutral1_0,
                keyFillPressed = p.neutral1_200,
                specialKeyFill = p.neutral2_200,
                specialKeyFillPressed = p.neutral1_300,
                accentKeyFill = p.accent1_600,
                accentKeyFillPressed = p.accent1_700,
                keyText = p.neutral1_900,
                specialKeyText = p.neutral1_900,
                accentKeyText = p.neutral1_0,
                hintText = p.neutral2_700,
                previewFill = p.neutral1_0,
                previewText = p.neutral1_900,
                popupFill = p.neutral1_0,
                popupHighlightFill = p.accent1_600,
                popupText = p.neutral1_900,
                popupHighlightText = p.neutral1_0,
                stripBackground = p.neutral1_100,
                stripText = p.neutral1_900,
                stripAccentText = p.accent1_700,
                stripDivider = p.neutral2_200,
            )
        }

    /**
     * The theme to use right now.
     *
     * @param mode user's light/dark/system choice
     * @param systemDark whether the system is in dark mode (used for [ThemeMode.SYSTEM])
     * @param useDynamic user wants Material You colours
     * @param amoled pure black background in dark mode
     * @param palette the system palette, or null where unavailable (before Android 12): then the Kaon palette is used
     */
    fun resolve(mode: ThemeMode, systemDark: Boolean, useDynamic: Boolean, amoled: Boolean, palette: DynamicPalette?): KeyboardTheme {
        val dark = when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> systemDark
        }
        return if (useDynamic && palette != null) dynamic(dark, amoled && dark, palette)
        else if (dark) kaonDark(amoled) else kaonLight()
    }

    /** WCAG relative luminance of an ARGB colour (alpha ignored). */
    fun luminance(color: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((color shr 16) and 0xFF) + 0.7152 * ch((color shr 8) and 0xFF) + 0.0722 * ch(color and 0xFF)
    }

    /** WCAG contrast ratio between two colours (1..21). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}
