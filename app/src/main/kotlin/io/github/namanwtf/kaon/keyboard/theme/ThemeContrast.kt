package io.github.namanwtf.kaon.keyboard.theme

/**
 * The readability rules every theme of the gallery is held to, as data: [check] lists each pair of colours that is drawn one on
 * the other, worked out over every colour the background can take ([Backdrop.samples]) with translucent fills composited
 * the way the canvas does. `ThemeContrastTest` runs it over every theme and variant; docs/THEMES.md has the resulting table.
 */
object ThemeContrast {
    /** WCAG AA for body text: key labels, suggestions, popups. */
    const val TEXT = 4.5

    /** Secondary marks: the small hints on keys, text on a key while it is held down. */
    const val SECONDARY = 3.0

    /** One pair of colours and the weakest contrast it reaches anywhere on the backdrop. */
    data class Pair(val what: String, val ratio: Double, val required: Double) {
        val ok: Boolean get() = ratio + 1e-9 >= required
    }

    /** [fg] painted over the opaque [bg] (source-over, per channel, as Android blends). */
    fun over(fg: Int, bg: Int): Int {
        val a = (fg ushr 24) and 0xFF
        if (a == 255) return fg
        fun ch(shift: Int): Int {
            val f = (fg shr shift) and 0xFF
            val b = (bg shr shift) and 0xFF
            return (f * a + b * (255 - a) + 127) / 255
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The opaque colours a view can show under its fills: the background, or every sample of the backdrop. */
    fun grounds(t: KeyboardTheme): IntArray = t.backdrop?.samples ?: intArrayOf(t.background or (0xFF shl 24))

    /** Icons, and text drawn larger than body text (WCAG's non-text and large-text minimum). */
    const val ICON = 3.0

    /** The colours that sit right under a view of the column: the theme's background, or every sample of the backdrop. */
    private fun under(t: KeyboardTheme): IntArray = grounds(t)

    /** The weakest contrast of [text] over the layers [fills] (bottom first) composited on every ground of [t]. */
    fun weakest(t: KeyboardTheme, text: Int, vararg fills: Int): Double {
        var min = Double.MAX_VALUE
        for (ground in under(t)) {
            var surface = ground
            for (f in fills) surface = over(f, surface)
            min = minOf(min, KeyboardThemes.contrast(over(text, surface), surface))
        }
        return min
    }

    /**
     * The colour of the space bar's language name (or, with [minContrast] 3, of its layout variant): the key's text colour
     * blended into the key from [start] as far as needed to reach [minContrast] on the key over every ground, and no further.
     * An opaque key (every theme of 0.1.8) gives exactly the colour it always had.
     */
    fun spaceBarText(t: KeyboardTheme, start: Float, minContrast: Double): Int {
        val fills = under(t).map { over(t.keyFill, it) }
        // blend from the key as it looks over the ground the text is weakest on
        val base = fills.minBy { KeyboardThemes.contrast(t.keyText, it) }
        var f = start
        var c = KeyboardTheme.lerpColor(base, t.keyText, f)
        while (f < 1f && fills.any { KeyboardThemes.contrast(c, it) < minContrast }) {
            f = minOf(1f, f + 0.05f)
            c = KeyboardTheme.lerpColor(base, t.keyText, f)
        }
        return c
    }

    /** The space bar's language name and its layout variant (see [spaceBarText]). */
    fun spaceBarName(t: KeyboardTheme): Int = spaceBarText(t, 0.55f, TEXT)
    fun spaceBarVariant(t: KeyboardTheme): Int = spaceBarText(t, 0.40f, SECONDARY)

    /** [text] blended towards [towards] as far as needed to reach [required] over [fills] on every ground, and no further. */
    fun readable(t: KeyboardTheme, text: Int, towards: Int, required: Double, vararg fills: Int): Int {
        var f = 0f
        var c = text
        while (f < 1f && weakest(t, c, *fills) < required) {
            f = minOf(1f, f + 0.05f)
            c = KeyboardTheme.lerpColor(text, towards, f)
        }
        return c
    }

    /** Quiet words on the suggestion strip (incognito, "no results"): the hint colour, darkened or lightened until it reads. */
    fun stripHint(t: KeyboardTheme): Int = readable(t, t.hintText, t.stripText, TEXT, t.stripBackground)

    /** The placeholder in a field-like pill on the strip (emoji search): the hint colour, made readable on the pill. */
    fun fieldHint(t: KeyboardTheme): Int = readable(t, t.hintText, t.keyText, TEXT, t.stripBackground, t.keyFill)

    /** Section titles of the emoji panel: over a band of the strip's colour on a backdrop, else over the background. */
    fun panelHint(t: KeyboardTheme): Int =
        if (t.backdrop != null) stripHint(t) else readable(t, t.hintText, t.stripText, TEXT)

    /** The warm colour of the microphone key when dictation failed: whichever of the two reads better on the key. */
    fun micProblem(t: KeyboardTheme): Int {
        val preferred = if (t.isDark) WARM_DARK else WARM_LIGHT
        val other = if (t.isDark) WARM_LIGHT else WARM_DARK
        if (weakest(t, preferred, t.specialKeyFill) >= ICON) return preferred
        if (weakest(t, other, t.specialKeyFill) >= ICON) return other
        // neither reads on this key (a tinted glass key): the preferred one, moved towards the label colour until it does
        return readable(t, preferred, t.specialKeyText, ICON, t.specialKeyFill)
    }

    const val WARM_DARK = 0xFFFFA070.toInt()
    const val WARM_LIGHT = 0xFFC2410C.toInt()

    /**
     * Every text and icon the keyboard draws, with what it is drawn on, each at its weakest point. Text needs [TEXT] (4.5:1);
     * icons need [ICON] (3:1); three secondary marks need [SECONDARY] (3:1): the small long-press hints in a key's corner,
     * the layout variant after the language name on the space bar, and a label while its key is held down.
     */
    fun check(t: KeyboardTheme): List<Pair> {
        val strip = t.stripBackground
        val emojiHeaderGround = if (t.backdrop != null) intArrayOf(strip) else intArrayOf()
        fun p(what: String, required: Double, text: Int, vararg fills: Int) = Pair(what, weakest(t, text, *fills), required)
        return listOf(
            // the keys
            p("key label", TEXT, t.keyText, t.keyFill),
            p("modifier key label", TEXT, t.specialKeyText, t.specialKeyFill),
            p("enter key label", TEXT, t.accentKeyText, t.accentKeyFill),
            Pair("space bar language name", weakest(t, spaceBarName(t), t.keyFill), TEXT),
            Pair("space bar layout variant", weakest(t, spaceBarVariant(t), t.keyFill), SECONDARY),
            p("hint on a key", SECONDARY, t.hintText, t.keyFill),
            p("hint on a modifier key", SECONDARY, t.hintText, t.specialKeyFill),
            p("modifier icon", ICON, t.specialKeyText, t.specialKeyFill),
            p("enter icon", ICON, t.accentKeyText, t.accentKeyFill),
            Pair("microphone problem icon", weakest(t, micProblem(t), t.specialKeyFill), ICON),
            p("key label while pressed", SECONDARY, t.keyText, t.keyFillPressed),
            p("modifier label while pressed", SECONDARY, t.specialKeyText, t.specialKeyFillPressed),
            p("enter label while pressed", SECONDARY, t.accentKeyText, t.accentKeyFillPressed),
            // popups and the key preview
            p("popup", TEXT, t.popupText, t.popupFill),
            p("popup selection", TEXT, t.popupHighlightText, t.popupHighlightFill),
            p("key preview", TEXT, t.previewText, t.previewFill),
            // the suggestion strip
            p("suggestion", TEXT, t.stripText, strip),
            p("corrected suggestion", TEXT, t.stripAccentText, strip),
            p("suggestion while pressed", TEXT, t.stripText, strip, t.specialKeyFill),
            p("strip hint (incognito, no results)", TEXT, stripHint(t), strip),
            p("toolbar button label and icon", TEXT, t.specialKeyText, strip, t.specialKeyFill),
            p("copied-text chip", TEXT, t.stripText, strip, t.specialKeyFill),
            p("undo chip and voice button", TEXT, t.accentKeyText, strip, t.accentKeyFill),
            p("strip icon (microphone, more)", ICON, t.specialKeyText, strip),
            p("strip toggle icon", ICON, t.specialKeyText, strip, t.stripDivider),
            p("emoji search query", TEXT, t.keyText, strip, t.keyFill),
            p("emoji search placeholder", TEXT, fieldHint(t), strip, t.keyFill),
            p("emoji search cursor", ICON, t.stripAccentText, strip, t.keyFill),
            // the emoji panel
            p("emoji panel buttons", TEXT, t.specialKeyText, strip, t.specialKeyFill),
            p("emoji panel search", TEXT, fieldHint(t), strip, t.keyFill),
            p("emoji section title", TEXT, panelHint(t), *emojiHeaderGround),
        )
    }

    /** The weakest contrast of a key's label on its key, over the whole backdrop (the number the gallery promises). */
    fun keyLabel(t: KeyboardTheme): Double = check(t).first().ratio
}
