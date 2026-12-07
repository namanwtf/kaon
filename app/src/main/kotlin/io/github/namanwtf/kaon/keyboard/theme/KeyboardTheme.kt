package io.github.namanwtf.kaon.keyboard.theme

/** How the keyboard decides between its light and dark look. */
enum class ThemeMode(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * Every colour and shape the keyboard and its suggestion strip are drawn with. Colours are ARGB ints.
 * Built by [KeyboardThemes]; the view animates between two of them with [blend].
 */
data class KeyboardTheme(
    val isDark: Boolean,
    val background: Int,
    val keyFill: Int,
    val keyFillPressed: Int,
    /** Shift, delete, symbols and language keys. */
    val specialKeyFill: Int,
    val specialKeyFillPressed: Int,
    /** The enter key. */
    val accentKeyFill: Int,
    val accentKeyFillPressed: Int,
    val keyText: Int,
    val specialKeyText: Int,
    val accentKeyText: Int,
    val hintText: Int,
    val previewFill: Int,
    val previewText: Int,
    val popupFill: Int,
    val popupHighlightFill: Int,
    val popupText: Int,
    val popupHighlightText: Int,
    val stripBackground: Int,
    val stripText: Int,
    val stripAccentText: Int,
    val stripDivider: Int,
    /** Corner radius of keys as a fraction of the key height (0..0.5). */
    val cornerRadiusFraction: Float = 0.28f,
    /** Gap between keys in dp. */
    val keyGapDp: Float = 5f,
    /** Typeface family name for [android.graphics.Typeface.create], null for the default. */
    val fontFamily: String? = "sans-serif",
    /**
     * A picture behind the whole keyboard area (a gradient, a pattern drawn in code, the user's photo), or null for the plain
     * [background] of every theme up to 0.1.8. With a backdrop, [background] is the colour that stands for it (the navigation
     * bar below Android 15, contrast checks) and the views leave their own background clear ([paintedBackground]).
     */
    val backdrop: Backdrop? = null,
    /** Outline of the keys, drawn only when [keyBorderWidthDp] is above zero. */
    val keyBorder: Int = 0,
    /** Width of the key outline in dp; 0 draws none (the look of 0.1.8). */
    val keyBorderWidthDp: Float = 0f,
) {
    /** What a view paints under its keys: the background, or nothing where the keyboard's backdrop shows through. */
    val paintedBackground: Int get() = if (backdrop == null) background else 0

    /** The colour of the navigation bar under the keyboard (below Android 15): the backdrop's bottom edge, or the background. */
    val navigationBarColor: Int get() = backdrop?.bottomColor ?: background

    companion object {
        /** Linear blend of two themes (shape values switch at the half way point). */
        fun blend(a: KeyboardTheme, b: KeyboardTheme, t: Float): KeyboardTheme {
            if (t <= 0f) return a
            if (t >= 1f) return b
            fun c(x: Int, y: Int) = lerpColor(x, y, t)
            return KeyboardTheme(
                isDark = if (t < 0.5f) a.isDark else b.isDark,
                background = c(a.background, b.background),
                keyFill = c(a.keyFill, b.keyFill),
                keyFillPressed = c(a.keyFillPressed, b.keyFillPressed),
                specialKeyFill = c(a.specialKeyFill, b.specialKeyFill),
                specialKeyFillPressed = c(a.specialKeyFillPressed, b.specialKeyFillPressed),
                accentKeyFill = c(a.accentKeyFill, b.accentKeyFill),
                accentKeyFillPressed = c(a.accentKeyFillPressed, b.accentKeyFillPressed),
                keyText = c(a.keyText, b.keyText),
                specialKeyText = c(a.specialKeyText, b.specialKeyText),
                accentKeyText = c(a.accentKeyText, b.accentKeyText),
                hintText = c(a.hintText, b.hintText),
                previewFill = c(a.previewFill, b.previewFill),
                previewText = c(a.previewText, b.previewText),
                popupFill = c(a.popupFill, b.popupFill),
                popupHighlightFill = c(a.popupHighlightFill, b.popupHighlightFill),
                popupText = c(a.popupText, b.popupText),
                popupHighlightText = c(a.popupHighlightText, b.popupHighlightText),
                stripBackground = c(a.stripBackground, b.stripBackground),
                stripText = c(a.stripText, b.stripText),
                stripAccentText = c(a.stripAccentText, b.stripAccentText),
                stripDivider = c(a.stripDivider, b.stripDivider),
                cornerRadiusFraction = if (t < 0.5f) a.cornerRadiusFraction else b.cornerRadiusFraction,
                keyGapDp = if (t < 0.5f) a.keyGapDp else b.keyGapDp,
                fontFamily = if (t < 0.5f) a.fontFamily else b.fontFamily,
                backdrop = if (t < 0.5f) a.backdrop else b.backdrop,
                keyBorder = c(a.keyBorder, b.keyBorder),
                keyBorderWidthDp = if (t < 0.5f) a.keyBorderWidthDp else b.keyBorderWidthDp,
            )
        }

        /** Per-channel linear interpolation of two ARGB colours. */
        fun lerpColor(a: Int, b: Int, t: Float): Int {
            val ia = (t * 256f).toInt().coerceIn(0, 256)
            val ra = 256 - ia
            val alpha = (((a ushr 24) and 0xFF) * ra + ((b ushr 24) and 0xFF) * ia + 128) shr 8
            val red = (((a shr 16) and 0xFF) * ra + ((b shr 16) and 0xFF) * ia + 128) shr 8
            val green = (((a shr 8) and 0xFF) * ra + ((b shr 8) and 0xFF) * ia + 128) shr 8
            val blue = ((a and 0xFF) * ra + (b and 0xFF) * ia + 128) shr 8
            return (alpha.coerceAtMost(255) shl 24) or (red.coerceAtMost(255) shl 16) or (green.coerceAtMost(255) shl 8) or blue.coerceAtMost(255)
        }
    }
}

/**
 * Material You colours read from the system (`android.R.color.system_*`, Android 12+). Only the tones the keyboard uses.
 * Built on the Android side, so the theme maths stays testable.
 */
data class DynamicPalette(
    val neutral1_0: Int,
    val neutral1_10: Int,
    val neutral1_50: Int,
    val neutral1_100: Int,
    val neutral1_200: Int,
    val neutral1_300: Int,
    val neutral1_700: Int,
    val neutral1_800: Int,
    val neutral1_900: Int,
    val neutral2_100: Int,
    val neutral2_200: Int,
    val neutral2_700: Int,
    val neutral2_800: Int,
    val accent1_100: Int,
    val accent1_200: Int,
    val accent1_600: Int,
    val accent1_700: Int,
    val accent1_800: Int,
    // More tones for the tonal variants of the gallery (0.1.9). Each defaults to the nearest tone above, so a palette built the
    // 0.1.8 way still makes every variant (only less varied).
    val neutral1_400: Int = neutral1_300,
    val neutral2_50: Int = neutral1_50,
    val neutral2_600: Int = neutral2_700,
    val neutral2_900: Int = neutral1_900,
    val accent1_50: Int = accent1_100,
    val accent1_300: Int = accent1_200,
    val accent1_900: Int = accent1_800,
    val accent2_50: Int = accent1_50,
    val accent2_100: Int = accent1_100,
    val accent2_200: Int = accent1_200,
    val accent2_600: Int = accent1_600,
    val accent2_700: Int = accent1_700,
    val accent2_800: Int = accent1_800,
    val accent2_900: Int = accent1_900,
    val accent3_100: Int = accent1_100,
    val accent3_200: Int = accent1_200,
    val accent3_600: Int = accent1_600,
    val accent3_800: Int = accent1_800,
)
