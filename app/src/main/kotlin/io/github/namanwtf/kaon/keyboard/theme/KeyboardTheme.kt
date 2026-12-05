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
) {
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
)
