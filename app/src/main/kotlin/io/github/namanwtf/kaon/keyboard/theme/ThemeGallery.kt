package io.github.namanwtf.kaon.keyboard.theme

/** The groups of the theme gallery, in the order the picker shows them. */
enum class ThemeFamily { KAON, MATERIAL_YOU, SOLID, GRADIENT, BLACK, HIGH_CONTRAST, NATURE, PHOTO }

/** Whether a theme follows the light/dark choice, always has one look, or takes its look from the user's photo. */
enum class ThemeLook { FOLLOWS_MODE, ALWAYS_LIGHT, ALWAYS_DARK, FROM_PHOTO }

/** What a theme needs from the phone before it can be shown. */
enum class ThemeNeeds { NOTHING, WALLPAPER_COLOURS, PHOTO }

/** What a theme is built from: the system palette (Android 12+) and the user's photo, when there are. */
class ThemeSources(val palette: DynamicPalette?, val photo: Backdrop.Photo?)

/**
 * One entry of the gallery. [id] is what is stored (`keyboard_theme`): never rename one. [build] makes the light or dark
 * variant; a theme with one look ignores the argument. [blackable] themes take "Pure black" in their dark variant.
 */
class GalleryTheme(
    val id: String,
    val family: ThemeFamily,
    val look: ThemeLook,
    val needs: ThemeNeeds = ThemeNeeds.NOTHING,
    val blackable: Boolean = false,
    private val make: (dark: Boolean, amoled: Boolean, sources: ThemeSources) -> KeyboardTheme,
) {
    /** Whether this phone can show it (Material You needs Android 12, the photo theme a photo). */
    fun available(sources: ThemeSources): Boolean = when (needs) {
        ThemeNeeds.NOTHING -> true
        ThemeNeeds.WALLPAPER_COLOURS -> sources.palette != null
        ThemeNeeds.PHOTO -> sources.photo != null
    }

    /** The variant for [dark] (ignored by a theme with one look), with pure black where it applies. */
    fun build(dark: Boolean, amoled: Boolean, sources: ThemeSources): KeyboardTheme {
        val d = when (look) {
            ThemeLook.FOLLOWS_MODE -> dark
            ThemeLook.ALWAYS_LIGHT -> false
            ThemeLook.ALWAYS_DARK -> true
            ThemeLook.FROM_PHOTO -> true // decided by the photo itself
        }
        return make(d, amoled && d && blackable, sources)
    }
}

/**
 * The curated themes: calm, readable (every label at least WCAG AA 4.5:1 on its key, see [ThemeContrast]) and cheap to draw.
 * Kaon's own look stays the default; [KAON] and [MATERIAL_YOU] are exactly the two looks of 0.1.8.
 */
object ThemeGallery {
    const val KAON = "kaon"
    const val MATERIAL_YOU = "material_you"
    const val PHOTO = "photo"

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    /** The colours that make a theme; [derive] works out the pressed, popup, preview and strip colours from them. */
    private class Tones(
        val bg: Int,
        val key: Int,
        val special: Int,
        val accent: Int,
        val onKey: Int,
        val onSpecial: Int,
        val onAccent: Int,
        val hint: Int,
        val stripAccent: Int,
        val border: Int,
        val strip: Int = bg,
        val stripText: Int = onSpecial,
        /** Opaque colour of the popups and the preview; by default the key over the background. */
        val popup: Int = ThemeContrast.over(key, bg),
        val borderDp: Float = 0f,
    )

    private fun lerp(a: Int, b: Int, t: Float) = KeyboardTheme.lerpColor(a, b, t)

    private fun derive(dark: Boolean, t: Tones, backdrop: Backdrop? = null): KeyboardTheme {
        val pressTo = if (dark) WHITE else BLACK
        return KeyboardTheme(
            isDark = dark,
            background = t.bg,
            keyFill = t.key,
            keyFillPressed = lerp(t.key, t.onKey, 0.18f),
            specialKeyFill = t.special,
            specialKeyFillPressed = lerp(t.special, t.onSpecial, 0.2f),
            accentKeyFill = t.accent,
            accentKeyFillPressed = lerp(t.accent, pressTo, 0.2f),
            keyText = t.onKey,
            specialKeyText = t.onSpecial,
            accentKeyText = t.onAccent,
            hintText = t.hint,
            previewFill = lerp(t.popup, t.onKey, if (dark) 0.1f else 0f),
            previewText = t.onKey,
            popupFill = t.popup,
            popupHighlightFill = ThemeContrast.over(t.accent, t.popup),
            popupText = t.onKey,
            popupHighlightText = t.onAccent,
            stripBackground = t.strip,
            stripText = t.stripText,
            stripAccentText = t.stripAccent,
            stripDivider = ThemeContrast.over(t.special, t.bg),
            backdrop = backdrop,
            keyBorder = t.border,
            keyBorderWidthDp = t.borderDp,
        )
    }

    /** A colour with [alpha] (0..1). */
    private fun a(color: Int, alpha: Float) = Backdrop.withAlpha(color, alpha)

    private fun c(v: Long) = v.toInt()

    /** Pure black under the keys and the strip of a dark variant; the keys keep their colours. */
    private fun black(t: KeyboardTheme): KeyboardTheme = t.copy(background = BLACK, stripBackground = BLACK)

    private fun pair(id: String, family: ThemeFamily, light: Tones, dark: Tones) =
        GalleryTheme(id, family, ThemeLook.FOLLOWS_MODE, blackable = true) { d, amoled, _ ->
            if (d) derive(true, dark).let { if (amoled) black(it) else it } else derive(false, light)
        }

    private fun single(id: String, family: ThemeFamily, dark: Boolean, tones: Tones, backdrop: Backdrop? = null) =
        GalleryTheme(id, family, if (dark) ThemeLook.ALWAYS_DARK else ThemeLook.ALWAYS_LIGHT) { _, _, _ -> derive(dark, tones, backdrop) }

    // ---- Material You variants: the same wallpaper colours, other tones ----

    private fun vibrant(dark: Boolean, p: DynamicPalette): KeyboardTheme = if (dark) {
        derive(true, Tones(
            bg = p.accent1_900, key = p.accent2_800, special = p.accent2_700, accent = p.accent3_200,
            onKey = p.accent2_50, onSpecial = p.accent2_100, onAccent = p.accent3_800, hint = p.accent2_200,
            stripAccent = p.accent3_200, border = p.accent2_600, stripText = p.accent2_100,
        ))
    } else {
        derive(false, Tones(
            bg = p.accent1_200, key = p.accent1_50, special = p.accent2_100, accent = p.accent1_600,
            onKey = p.accent1_900, onSpecial = p.accent2_900, onAccent = p.neutral1_0, hint = p.accent2_700,
            stripAccent = p.accent3_800, border = p.accent1_300, stripText = p.accent1_900,
        ))
    }

    private fun muted(dark: Boolean, p: DynamicPalette): KeyboardTheme = if (dark) {
        derive(true, Tones(
            bg = p.neutral2_900, key = p.neutral2_800, special = p.neutral2_700, accent = p.accent2_200,
            onKey = p.neutral1_100, onSpecial = p.neutral2_100, onAccent = p.accent2_800, hint = p.neutral2_200,
            stripAccent = p.accent2_200, border = p.neutral2_600, stripText = p.neutral2_100,
        ))
    } else {
        derive(false, Tones(
            bg = p.neutral2_100, key = p.neutral2_50, special = p.neutral2_200, accent = p.accent2_600,
            onKey = p.neutral1_900, onSpecial = p.neutral2_900, onAccent = p.neutral1_0, hint = p.neutral2_700,
            stripAccent = p.accent2_800, border = p.neutral1_300, stripText = p.neutral1_900,
        ))
    }

    private fun dynamicVariant(id: String, f: (Boolean, DynamicPalette) -> KeyboardTheme) =
        GalleryTheme(id, ThemeFamily.MATERIAL_YOU, ThemeLook.FOLLOWS_MODE, ThemeNeeds.WALLPAPER_COLOURS, blackable = true) { d, amoled, s ->
            val p = s.palette
            if (p == null) {
                if (d) KeyboardThemes.kaonDark(amoled) else KeyboardThemes.kaonLight()
            } else f(d, p).let { if (amoled) black(it) else it }
        }

    // ---- Kaon violet: the brand palette with violet in front ----

    private fun kaonViolet(dark: Boolean, amoled: Boolean): KeyboardTheme = if (dark) {
        KeyboardThemes.kaonDark(amoled).copy(
            accentKeyFill = KeyboardThemes.VIOLET,
            accentKeyFillPressed = c(0xFFB892FF),
            popupHighlightFill = KeyboardThemes.VIOLET,
            stripAccentText = c(0xFF8FB3FF),
        )
    } else {
        KeyboardThemes.kaonLight().copy(
            accentKeyFill = c(0xFF6B3FD1),
            accentKeyFillPressed = c(0xFF5A2FBF),
            popupHighlightFill = c(0xFF6B3FD1),
            stripAccentText = c(0xFF2558C8),
        )
    }

    // ---- the photo theme: frosted keys in the photo's own colours ----

    /**
     * The colours over the user's photo, taken from the photo: its average colour, dimmed as it is drawn, decides light or
     * dark frosted keys and gives every colour its hue (the keys, the strip, a solid Enter). They read over any photo: the
     * contrast rules are worked out over black and over white dimmed by the least dim there is (see [Backdrop.Photo.samples]).
     */
    internal fun photoLook(p: Backdrop.Photo?): KeyboardTheme {
        val avg = p?.dimmedAverage ?: c(0xFF3A3A3A)
        val hsl = Hsl.of(avg)
        val h = hsl[0]
        val s = hsl[1]
        val soft = minOf(s, 0.28f)
        val vivid = s.coerceIn(0.35f, 0.7f)
        val light = KeyboardThemes.luminance(avg) >= PHOTO_LIGHT_FROM
        // what any photo can show under the keys: black, and white dimmed by this photo's dim
        val grounds = (p ?: Backdrop.Photo("", 0L, PhotoLimits.MIN_DIM, PhotoBlur.LIGHT)).samples
        fun on(fill: Int) = grounds.map { ThemeContrast.over(fill, it) }

        /** The photo's hue at lightness [from], moved by [step] until [ok] (the contrast it is needed for) holds. */
        fun tone(sat: Float, from: Float, step: Float, ok: (Int) -> Boolean): Int {
            var l = from
            var col = Hsl.rgb(h, sat, l)
            while (!ok(col) && l in 0.02f..0.98f) {
                l += step
                col = Hsl.rgb(h, sat, l.coerceIn(0f, 1f))
            }
            return col
        }
        fun reads(text: Int, surfaces: List<Int>, need: Double = PHOTO_MARGIN) = surfaces.all { KeyboardThemes.contrast(text, it) >= need }

        val tones = if (light) {
            val strip = a(Hsl.rgb(h, soft, 0.94f), 0.82f)
            val onAccent = WHITE
            Tones(
                bg = avg, key = a(Hsl.rgb(h, minOf(s, 0.2f), 0.97f), 0.86f), special = a(Hsl.rgb(h, soft, 0.84f), 0.9f),
                accent = tone(vivid, 0.32f, -0.02f) { reads(onAccent, listOf(it)) }, onKey = Hsl.rgb(h, 0.25f, 0.09f),
                onSpecial = Hsl.rgb(h, 0.25f, 0.13f), onAccent = onAccent, hint = Hsl.rgb(h, 0.15f, 0.30f),
                stripAccent = tone(0.6f, 0.28f, -0.02f) { reads(it, on(strip)) }, border = a(BLACK, 0.16f),
                strip = strip, stripText = Hsl.rgb(h, 0.25f, 0.10f), popup = Hsl.rgb(h, minOf(s, 0.15f), 0.98f),
                borderDp = 1f,
            )
        } else {
            val strip = a(Hsl.rgb(h, soft, 0.08f), 0.8f)
            val onAccent = Hsl.rgb(h, 0.5f, 0.11f)
            Tones(
                bg = avg, key = a(Hsl.rgb(h, soft, 0.13f), 0.74f), special = a(Hsl.rgb(h, soft, 0.07f), 0.82f),
                accent = tone(vivid, 0.76f, 0.02f) { reads(onAccent, listOf(it)) }, onKey = Hsl.rgb(h, 0.15f, 0.97f),
                onSpecial = Hsl.rgb(h, 0.12f, 0.92f), onAccent = onAccent, hint = Hsl.rgb(h, 0.12f, 0.80f),
                stripAccent = tone(0.65f, 0.80f, 0.02f) { reads(it, on(strip)) }, border = a(WHITE, 0.22f), strip = strip,
                stripText = WHITE, popup = Hsl.rgb(h, minOf(s, 0.2f), 0.16f),
                // dark glass vanishes over the darkest parts of a picture: a faint light rim keeps every key findable
                borderDp = 1f,
            )
        }
        return derive(!light, tones, p)
    }

    /** The contrast the photo's own tones are made to reach: AA with a little to spare for rounding. */
    private const val PHOTO_MARGIN = 4.6

    /** From this luminance of the photo (as it is drawn) on, its keys are light frosted glass with dark labels. */
    internal const val PHOTO_LIGHT_FROM = 0.3

    private val photoTheme = GalleryTheme(PHOTO, ThemeFamily.PHOTO, ThemeLook.FROM_PHOTO, ThemeNeeds.PHOTO) { _, _, s -> photoLook(s.photo) }

    /** Every theme, in the order of the picker. */
    val all: List<GalleryTheme> = listOf(
        // Kaon's own
        GalleryTheme(KAON, ThemeFamily.KAON, ThemeLook.FOLLOWS_MODE, blackable = true) { d, amoled, _ ->
            if (d) KeyboardThemes.kaonDark(amoled) else KeyboardThemes.kaonLight()
        },
        GalleryTheme("kaon_violet", ThemeFamily.KAON, ThemeLook.FOLLOWS_MODE, blackable = true) { d, amoled, _ -> kaonViolet(d, amoled) },

        // Material You: the look of 0.1.8, then two other readings of the same wallpaper colours
        GalleryTheme(MATERIAL_YOU, ThemeFamily.MATERIAL_YOU, ThemeLook.FOLLOWS_MODE, ThemeNeeds.WALLPAPER_COLOURS, blackable = true) { d, amoled, s ->
            val p = s.palette
            if (p == null) (if (d) KeyboardThemes.kaonDark(amoled) else KeyboardThemes.kaonLight()) else KeyboardThemes.dynamic(d, amoled, p)
        },
        dynamicVariant("material_you_vibrant", ::vibrant),
        dynamicVariant("material_you_muted", ::muted),

        // solid colours, each with a light and a dark variant
        pair("graphite", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFE9EAEC), key = WHITE, special = c(0xFFD3D5DA), accent = c(0xFF3C4048), onKey = c(0xFF1B1D21),
                onSpecial = c(0xFF2B2E35), onAccent = WHITE, hint = c(0xFF6B7079), stripAccent = c(0xFF44497A), border = c(0xFFC4C7CD)),
            dark = Tones(bg = c(0xFF141619), key = c(0xFF2C2F35), special = c(0xFF3C4048), accent = c(0xFFD5D9E0), onKey = c(0xFFEEEFF1),
                onSpecial = c(0xFFD8DBE1), onAccent = c(0xFF141619), hint = c(0xFFA0A5AE), stripAccent = c(0xFFB8C2FF), border = c(0xFF4C5059)),
        ),
        pair("sage", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFE6ECE3), key = c(0xFFF8FBF6), special = c(0xFFCFDACB), accent = c(0xFF4C6B4F), onKey = c(0xFF1A2419),
                onSpecial = c(0xFF2C3A2B), onAccent = WHITE, hint = c(0xFF5F6E5D), stripAccent = c(0xFF35603B), border = c(0xFFBCCAB8)),
            dark = Tones(bg = c(0xFF0E1D14), key = c(0xFF1A3A26), special = c(0xFF284733), accent = c(0xFF8FD3A0), onKey = c(0xFFE3F2E7),
                onSpecial = c(0xFFC8E0CF), onAccent = c(0xFF0B1F12), hint = c(0xFF94B49D), stripAccent = c(0xFFA6E0B3), border = c(0xFF3A5E46)),
        ),
        pair("rose", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFF6E9EC), key = c(0xFFFFFAFB), special = c(0xFFEBD3D9), accent = c(0xFF9C3F5C), onKey = c(0xFF2A1419),
                onSpecial = c(0xFF4A2A33), onAccent = WHITE, hint = c(0xFF7E5D66), stripAccent = c(0xFF8E3352), border = c(0xFFE0C3CB)),
            dark = Tones(bg = c(0xFF220E19), key = c(0xFF3C1B2E), special = c(0xFF51263E), accent = c(0xFFF0A8C8), onKey = c(0xFFF8E6EF),
                onSpecial = c(0xFFE8CADA), onAccent = c(0xFF2E0E21), hint = c(0xFFBD98AC), stripAccent = c(0xFFF5B8D3), border = c(0xFF6A3A55)),
        ),
        pair("sand", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFF1EADF), key = c(0xFFFFFCF7), special = c(0xFFE2D6C4), accent = c(0xFF8A5A2B), onKey = c(0xFF2A2016),
                onSpecial = c(0xFF46392A), onAccent = WHITE, hint = c(0xFF7A6A57), stripAccent = c(0xFF7D4F22), border = c(0xFFD9CBB6)),
            dark = Tones(bg = c(0xFF20160B), key = c(0xFF3A2915), special = c(0xFF4C371F), accent = c(0xFFEDC08C), onKey = c(0xFFF6EBDD),
                onSpecial = c(0xFFE4D2BC), onAccent = c(0xFF2E1D0A), hint = c(0xFFB59E80), stripAccent = c(0xFFF2CC9E), border = c(0xFF665038)),
        ),
        pair("ocean", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFE4EEF3), key = c(0xFFF9FCFE), special = c(0xFFCBDDE7), accent = c(0xFF1F6A8A), onKey = c(0xFF0F222B),
                onSpecial = c(0xFF23404E), onAccent = WHITE, hint = c(0xFF5A7380), stripAccent = c(0xFF185A76), border = c(0xFFBCD2DD)),
            dark = Tones(bg = c(0xFF051827), key = c(0xFF0D2F47), special = c(0xFF16405D), accent = c(0xFF7CCBEE), onKey = c(0xFFE2F0F7),
                onSpecial = c(0xFFC3DCEA), onAccent = c(0xFF04213A), hint = c(0xFF88A9BD), stripAccent = c(0xFF92D8F5), border = c(0xFF2A5A7A)),
        ),

        pair("plum", ThemeFamily.SOLID,
            light = Tones(bg = c(0xFFEDE5F3), key = c(0xFFFCFAFE), special = c(0xFFDACCE8), accent = c(0xFF6A3C8C), onKey = c(0xFF221830),
                onSpecial = c(0xFF3A2A4C), onAccent = WHITE, hint = c(0xFF6C5F7A), stripAccent = c(0xFF5E2F82), border = c(0xFFD0C0E0)),
            dark = Tones(bg = c(0xFF180E26), key = c(0xFF2D1C45), special = c(0xFF3E295C), accent = c(0xFFCFB2F7), onKey = c(0xFFF2EAFC),
                onSpecial = c(0xFFDDCEF0), onAccent = c(0xFF22103A), hint = c(0xFFAE9DC8), stripAccent = c(0xFFD9C2FA), border = c(0xFF56427C)),
        ),

        // soft gradients behind glass keys
        single("aurora", ThemeFamily.GRADIENT, dark = true,
            Tones(bg = c(0xFF17153A), key = a(WHITE, 0.12f), special = a(WHITE, 0.2f), accent = c(0xFF8EA8FF), onKey = c(0xFFF2F4FF),
                onSpecial = c(0xFFE2E6FA), onAccent = c(0xFF0B1030), hint = c(0xFFB4BCDD), stripAccent = c(0xFFC9B8FF), border = a(WHITE, 0.28f),
                strip = a(BLACK, 0.12f), stripText = c(0xFFE8EBFA), popup = c(0xFF262A4A)),
            Backdrop.Gradient(listOf(c(0xFF0B1030), c(0xFF2A1856), c(0xFF0E3B4F)), 120),
        ),
        single("dawn", ThemeFamily.GRADIENT, dark = false,
            Tones(bg = c(0xFFF4DCE4), key = a(WHITE, 0.74f), special = a(c(0xFFB79CCB), 0.62f), accent = c(0xFF7E3F9A), onKey = c(0xFF2A1E33),
                onSpecial = c(0xFF3D2F4A), onAccent = WHITE, hint = c(0xFF6E5E7A), stripAccent = c(0xFF6E2F8A), border = a(c(0xFF7E5E8E), 0.35f),
                strip = a(WHITE, 0.2f), stripText = c(0xFF3D2F4A), popup = WHITE),
            Backdrop.Gradient(listOf(c(0xFFFDE2D3), c(0xFFF6D3E6), c(0xFFDCD6F7)), 120),
        ),
        single("lagoon", ThemeFamily.GRADIENT, dark = true,
            Tones(bg = c(0xFF0A3440), key = a(WHITE, 0.12f), special = a(WHITE, 0.2f), accent = c(0xFF6FE0D0), onKey = c(0xFFEAFBFA),
                onSpecial = c(0xFFD3EEF0), onAccent = c(0xFF04262E), hint = c(0xFFA9CDD2), stripAccent = c(0xFF8BEADD), border = a(WHITE, 0.28f),
                strip = a(BLACK, 0.12f), stripText = c(0xFFE0F4F5), popup = c(0xFF16414C)),
            Backdrop.Gradient(listOf(c(0xFF04262E), c(0xFF0A3F4A), c(0xFF12294F)), 90),
        ),
        single("haze", ThemeFamily.GRADIENT, dark = false,
            Tones(bg = c(0xFFDDEDF2), key = a(WHITE, 0.74f), special = a(c(0xFF8FB8BF), 0.62f), accent = c(0xFF1C6E63), onKey = c(0xFF13262A),
                onSpecial = c(0xFF233B40), onAccent = WHITE, hint = c(0xFF557074), stripAccent = c(0xFF175E54), border = a(c(0xFF4E7A80), 0.3f),
                strip = a(WHITE, 0.2f), stripText = c(0xFF233B40), popup = WHITE),
            Backdrop.Gradient(listOf(c(0xFFDDF3EA), c(0xFFDCEBF8), c(0xFFE8E4F8)), 120),
        ),

        // pure black for OLED screens
        single("black", ThemeFamily.BLACK, dark = true,
            Tones(bg = BLACK, key = c(0xFF141414), special = c(0xFF222222), accent = c(0xFFEDEDED), onKey = c(0xFFF2F2F2),
                onSpecial = c(0xFFD6D6D6), onAccent = BLACK, hint = c(0xFF9A9A9A), stripAccent = c(0xFF9EC1FF), border = c(0xFF333333))),
        single("black_outline", ThemeFamily.BLACK, dark = true,
            // the outlines are the look; Enter alone is filled, in a deep blue, so it reads as a key and not as a lone glyph
            Tones(bg = BLACK, key = BLACK, special = BLACK, accent = c(0xFF17305C), onKey = c(0xFFEDEDED), onSpecial = c(0xFFBDBDBD),
                onAccent = c(0xFFD6E3FF), hint = c(0xFF8A8A8A), stripAccent = c(0xFF8AB4FF), border = c(0xFF3D3D3D),
                popup = c(0xFF1C1C1C), borderDp = 1f)),

        // high contrast, for accessibility: AAA everywhere, every key outlined
        pair("high_contrast", ThemeFamily.HIGH_CONTRAST,
            light = Tones(bg = WHITE, key = WHITE, special = c(0xFFE6E6E6), accent = c(0xFF0039A6), onKey = BLACK, onSpecial = BLACK,
                onAccent = WHITE, hint = c(0xFF3A3A3A), stripAccent = c(0xFF0039A6), border = BLACK, stripText = BLACK, borderDp = 1.5f),
            dark = Tones(bg = BLACK, key = BLACK, special = c(0xFF1F1F1F), accent = c(0xFFFFD600), onKey = WHITE, onSpecial = WHITE,
                onAccent = BLACK, hint = c(0xFFCCCCCC), stripAccent = c(0xFFFFD600), border = WHITE, stripText = WHITE, popup = c(0xFF141414), borderDp = 1.5f),
        ),
        single("high_contrast_yellow", ThemeFamily.HIGH_CONTRAST, dark = true,
            Tones(bg = BLACK, key = BLACK, special = c(0xFF1A1A1A), accent = c(0xFFFFE45C), onKey = c(0xFFFFE45C), onSpecial = c(0xFFFFE45C),
                onAccent = BLACK, hint = c(0xFFD9C653), stripAccent = WHITE, border = c(0xFFFFE45C), stripText = c(0xFFFFE45C),
                popup = c(0xFF141414), borderDp = 1.5f)),

        // nature and texture, drawn in code
        single("dunes", ThemeFamily.NATURE, dark = false,
            Tones(bg = c(0xFFEEDDC4), key = a(WHITE, 0.66f), special = a(c(0xFFC9A273), 0.6f), accent = c(0xFF8E5226), onKey = c(0xFF2E2117),
                onSpecial = c(0xFF3A2A1B), onAccent = WHITE, hint = c(0xFF6E5842), stripAccent = c(0xFF7A4520), border = a(c(0xFF8A6A48), 0.35f),
                strip = a(WHITE, 0.25f), stripText = c(0xFF3A2A1B), popup = c(0xFFFFF8EE)),
            Backdrop.Pattern(PatternKind.DUNES, listOf(c(0xFFF4E7D3), c(0xFFE9D3B4)), c(0xFFB98A55), 0.35f),
        ),
        single("starlight", ThemeFamily.NATURE, dark = true,
            Tones(bg = c(0xFF0F0F2E), key = a(c(0xFF1E2442), 0.8f), special = a(c(0xFF2A3156), 0.85f), accent = c(0xFFB9C4FF),
                onKey = c(0xFFEEF0FF), onSpecial = c(0xFFDCE0F8), onAccent = c(0xFF101436), hint = c(0xFFA9B0D6), stripAccent = c(0xFFFFE6A8),
                border = a(WHITE, 0.22f), strip = a(c(0xFF070B1E), 0.72f), stripText = c(0xFFE6E8F8), popup = c(0xFF242B4D)),
            Backdrop.Pattern(PatternKind.STARLIGHT, listOf(c(0xFF070B1E), c(0xFF1A1440)), WHITE, 0.6f),
        ),
        single("tide", ThemeFamily.NATURE, dark = true,
            Tones(bg = c(0xFF08354A), key = a(c(0xFF041C27), 0.72f), special = a(c(0xFF0F3E52), 0.82f), accent = c(0xFF7FD6E3),
                onKey = c(0xFFE6F6FA), onSpecial = c(0xFFD0ECF2), onAccent = c(0xFF062A3A), hint = c(0xFF9CC4CF), stripAccent = c(0xFF9FE6F0),
                border = a(WHITE, 0.22f), strip = a(c(0xFF062A3A), 0.6f), stripText = c(0xFFE0F2F6), popup = c(0xFF123F52)),
            Backdrop.Pattern(PatternKind.TIDE, listOf(c(0xFF062A3A), c(0xFF0A4058)), c(0xFF5FB7C9), 0.35f),
        ),
        single("linen", ThemeFamily.NATURE, dark = false,
            Tones(bg = c(0xFFF2EDE2), key = a(WHITE, 0.82f), special = a(c(0xFFCDBF9F), 0.9f), accent = c(0xFF56653A), onKey = c(0xFF2A261E),
                onSpecial = c(0xFF3A352B), onAccent = WHITE, hint = c(0xFF6F6756), stripAccent = c(0xFF4C5A31), border = a(c(0xFF8C7F66), 0.35f),
                strip = a(WHITE, 0.0f), stripText = c(0xFF3A352B), popup = c(0xFFFFFDF8)),
            Backdrop.Pattern(PatternKind.LINEN, listOf(c(0xFFF5F1E8), c(0xFFEFE9DC)), c(0xFF8C7F66), 0.18f),
        ),

        // the user's own photo
        photoTheme,
    )

    private val byId: Map<String, GalleryTheme> = all.associateBy { it.id }

    fun byId(id: String?): GalleryTheme? = id?.let { byId[it] }

    /** The themes of one family, in order. */
    fun family(f: ThemeFamily): List<GalleryTheme> = all.filter { it.family == f }
}

/** Limits of the photo theme that the colours above are worked out for. */
object PhotoLimits {
    const val MIN_DIM = 20
    const val MAX_DIM = 80
    const val DEFAULT_DIM = 40
}

/** Hue, saturation and lightness of sRGB colours, in plain Kotlin (the gallery is unit tested without Android). */
internal object Hsl {
    /** [h] in degrees 0..360, [s] and [l] 0..1. */
    fun of(color: Int): FloatArray {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2f
        val d = max - min
        if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - kotlin.math.abs(2f * l - 1f))
        val h = when (max) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    fun rgb(h: Float, s: Float, l: Float): Int {
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
