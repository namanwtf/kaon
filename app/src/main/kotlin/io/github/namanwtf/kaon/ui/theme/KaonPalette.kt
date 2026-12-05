package io.github.namanwtf.kaon.ui.theme

/**
 * The Kaon colours as plain ARGB ints (so the contrast of every text/background pair can be unit tested without
 * Compose). [KaonColorSchemes] turns them into Material 3 colour schemes.
 */
object KaonPalette {
    // Brand
    const val NAVY = 0xFF070A14.toInt()
    const val BLUE = 0xFF4F8BFF.toInt()
    const val VIOLET = 0xFFA06BFF.toInt()

    /** One set of colours for one look; every field is a role of the Material 3 scheme. */
    data class Set(
        val dark: Boolean,
        val primary: Int, val onPrimary: Int, val primaryContainer: Int, val onPrimaryContainer: Int,
        val secondary: Int, val onSecondary: Int, val secondaryContainer: Int, val onSecondaryContainer: Int,
        val tertiary: Int, val onTertiary: Int, val tertiaryContainer: Int, val onTertiaryContainer: Int,
        val error: Int, val onError: Int, val errorContainer: Int, val onErrorContainer: Int,
        val background: Int, val onBackground: Int,
        val surface: Int, val onSurface: Int, val onSurfaceVariant: Int,
        val surfaceDim: Int, val surfaceBright: Int,
        val containerLowest: Int, val containerLow: Int, val container: Int, val containerHigh: Int, val containerHighest: Int,
        val outline: Int, val outlineVariant: Int,
        val inverseSurface: Int, val inverseOnSurface: Int, val inversePrimary: Int,
    ) {
        /** Pairs (foreground, background, minimum contrast ratio) that must stay readable. */
        fun textPairs(): List<Triple<Int, Int, Double>> = listOf(
            Triple(onPrimary, primary, 4.5),
            Triple(onPrimaryContainer, primaryContainer, 4.5),
            Triple(onSecondary, secondary, 4.5),
            Triple(onSecondaryContainer, secondaryContainer, 4.5),
            Triple(onTertiary, tertiary, 4.5),
            Triple(onTertiaryContainer, tertiaryContainer, 4.5),
            Triple(onError, error, 4.5),
            Triple(onErrorContainer, errorContainer, 4.5),
            Triple(onBackground, background, 7.0),
            Triple(onSurface, surface, 7.0),
            Triple(onSurface, container, 7.0),
            Triple(onSurface, containerHighest, 7.0),
            Triple(onSurfaceVariant, background, 4.5),
            Triple(onSurfaceVariant, container, 4.5),
            Triple(onSurfaceVariant, containerHighest, 4.5),
            Triple(primary, background, 4.5),
            Triple(primary, container, 4.5),
            Triple(secondary, container, 4.5),
            Triple(tertiary, container, 4.5),
            Triple(inverseOnSurface, inverseSurface, 7.0),
        )
    }

    val dark = Set(
        dark = true,
        primary = BLUE, onPrimary = 0xFF04112B.toInt(),
        primaryContainer = 0xFF16336E.toInt(), onPrimaryContainer = 0xFFD9E5FF.toInt(),
        secondary = VIOLET, onSecondary = 0xFF1B0A3B.toInt(),
        secondaryContainer = 0xFF37227A.toInt(), onSecondaryContainer = 0xFFEADFFF.toInt(),
        tertiary = 0xFF4FD1B5.toInt(), onTertiary = 0xFF03271F.toInt(),
        tertiaryContainer = 0xFF0F4A3E.toInt(), onTertiaryContainer = 0xFFBFF3E6.toInt(),
        error = 0xFFFF7A88.toInt(), onError = 0xFF3A0610.toInt(),
        errorContainer = 0xFF5C1522.toInt(), onErrorContainer = 0xFFFFD9DD.toInt(),
        background = NAVY, onBackground = 0xFFE8ECF8.toInt(),
        surface = NAVY, onSurface = 0xFFE8ECF8.toInt(), onSurfaceVariant = 0xFFA9B3D2.toInt(),
        surfaceDim = NAVY, surfaceBright = 0xFF1E2640.toInt(),
        containerLowest = 0xFF05070F.toInt(), containerLow = 0xFF0C1020.toInt(), container = 0xFF111729.toInt(),
        containerHigh = 0xFF171E34.toInt(), containerHighest = 0xFF1E2640.toInt(),
        outline = 0xFF6D79A3.toInt(), outlineVariant = 0xFF2A3352.toInt(),
        inverseSurface = 0xFFE8ECF8.toInt(), inverseOnSurface = 0xFF111729.toInt(), inversePrimary = 0xFF2F6BE6.toInt(),
    )

    /** Dark with a pure black background; the cards step up from black. */
    val amoled = dark.copy(
        background = 0xFF000000.toInt(), surface = 0xFF000000.toInt(), surfaceDim = 0xFF000000.toInt(),
        containerLowest = 0xFF000000.toInt(), containerLow = 0xFF06080E.toInt(), container = 0xFF0C0F18.toInt(),
        containerHigh = 0xFF131722.toInt(), containerHighest = 0xFF1A1F2E.toInt(),
        outlineVariant = 0xFF232A42.toInt(),
    )

    val light = Set(
        dark = false,
        primary = 0xFF2A62DA.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFD9E5FF.toInt(), onPrimaryContainer = 0xFF0A1F4F.toInt(),
        secondary = 0xFF6B3FD1.toInt(), onSecondary = 0xFFFFFFFF.toInt(),
        secondaryContainer = 0xFFEADFFF.toInt(), onSecondaryContainer = 0xFF2A0F66.toInt(),
        tertiary = 0xFF0B6B58.toInt(), onTertiary = 0xFFFFFFFF.toInt(),
        tertiaryContainer = 0xFFC4F2E6.toInt(), onTertiaryContainer = 0xFF00382D.toInt(),
        error = 0xFFB3261E.toInt(), onError = 0xFFFFFFFF.toInt(),
        errorContainer = 0xFFFFDAD6.toInt(), onErrorContainer = 0xFF410002.toInt(),
        background = 0xFFF5F7FC.toInt(), onBackground = 0xFF11162A.toInt(),
        surface = 0xFFF5F7FC.toInt(), onSurface = 0xFF11162A.toInt(), onSurfaceVariant = 0xFF454F73.toInt(),
        surfaceDim = 0xFFDCE1EF.toInt(), surfaceBright = 0xFFFFFFFF.toInt(),
        containerLowest = 0xFFFFFFFF.toInt(), containerLow = 0xFFF0F3FA.toInt(), container = 0xFFEAEEF8.toInt(),
        containerHigh = 0xFFE3E8F4.toInt(), containerHighest = 0xFFDBE1F0.toInt(),
        outline = 0xFF6F7899.toInt(), outlineVariant = 0xFFC9D0E4.toInt(),
        inverseSurface = 0xFF1B2238.toInt(), inverseOnSurface = 0xFFE8ECF8.toInt(), inversePrimary = 0xFF9DBDFF.toInt(),
    )
}
