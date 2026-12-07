package io.github.namanwtf.kaon.keyboard.theme

/** The roundness of the keys. [DEFAULT] keeps each theme's own (the look of 0.1.8). */
enum class KeyCorners(val id: String, val fraction: Float?) {
    SQUARE("square", 0.08f),
    SMALL("small", 0.16f),
    DEFAULT("default", null),
    ROUND("round", 0.45f);

    companion object {
        fun fromId(id: String?): KeyCorners = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** The space between keys. [DEFAULT] keeps each theme's own, 5 dp (the look of 0.1.8). */
enum class KeyGap(val id: String, val dp: Float?) {
    TIGHT("tight", 3f),
    DEFAULT("default", null),
    WIDE("wide", 7f);

    companion object {
        fun fromId(id: String?): KeyGap = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** The shape options that apply on top of any theme. The defaults change nothing. */
data class KeyOptions(val borders: Boolean = false, val corners: KeyCorners = KeyCorners.DEFAULT, val gap: KeyGap = KeyGap.DEFAULT) {
    fun applyTo(t: KeyboardTheme): KeyboardTheme {
        var out = t
        corners.fraction?.let { out = out.copy(cornerRadiusFraction = it) }
        gap.dp?.let { out = out.copy(keyGapDp = it) }
        if (borders && out.keyBorderWidthDp <= 0f) {
            // a theme without an outline colour of its own (the looks of 0.1.8) gets a quiet one: its label colour, faint
            val colour = if (out.keyBorder != 0) out.keyBorder else KeyboardTheme.lerpColor(ThemeContrast.over(out.keyFill, out.background), out.keyText, 0.28f)
            out = out.copy(keyBorder = colour, keyBorderWidthDp = BORDER_DP)
        }
        return out
    }

    companion object {
        const val BORDER_DP = 1f
    }
}

/**
 * Everything the look depends on. [themeId] is the stored `keyboard_theme`: empty for a user who never chose one in the
 * gallery, who then gets exactly the look of 0.1.8, decided by `dynamic_color` and `amoled_black` as before.
 */
data class ThemeInputs(
    val themeId: String,
    val mode: ThemeMode,
    val systemDark: Boolean,
    val dynamicPref: Boolean,
    val amoled: Boolean,
    val palette: DynamicPalette?,
    val options: KeyOptions = KeyOptions(),
    val photo: Backdrop.Photo? = null,
)

/** Turns the stored choices into the [KeyboardTheme] the keyboard draws. Pure: unit tested without Android. */
object ThemeResolver {

    /** The gallery entry that the look of 0.1.8 is: Material You where it is on and the phone has it, else Kaon. */
    fun legacyId(dynamicPref: Boolean, palette: DynamicPalette?): String =
        if (dynamicPref && palette != null) ThemeGallery.MATERIAL_YOU else ThemeGallery.KAON

    /** The entry that is shown: the stored one if this phone can show it, else the 0.1.8 look the settings describe. */
    fun effectiveId(i: ThemeInputs): String {
        val chosen = ThemeGallery.byId(i.themeId)
        val sources = ThemeSources(i.palette, i.photo)
        return if (chosen != null && chosen.available(sources)) chosen.id else legacyId(i.dynamicPref, i.palette)
    }

    fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    fun resolve(i: ThemeInputs): KeyboardTheme {
        val theme = ThemeGallery.byId(effectiveId(i))!!
        val base = theme.build(isDark(i.mode, i.systemDark), i.amoled, ThemeSources(i.palette, i.photo))
        return i.options.applyTo(base)
    }
}
