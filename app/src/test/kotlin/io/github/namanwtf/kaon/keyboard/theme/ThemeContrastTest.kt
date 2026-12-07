package io.github.namanwtf.kaon.keyboard.theme

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every theme of the gallery, in every variant it can show (light and dark, pure black, every key option, Material You with
 * wallpapers all round the colour wheel, the photo at the lightest dim allowed), passes [ThemeContrast]: key labels at least
 * WCAG AA 4.5:1 against their key over the whole backdrop, and the other pairs as listed there.
 */
class ThemeContrastTest {

    private val photo = Backdrop.Photo("/nowhere/photo.jpg", 1L, PhotoLimits.MIN_DIM, PhotoBlur.LIGHT)

    /** Every variant: name to theme. */
    private fun variants(): Map<String, KeyboardTheme> = buildMap {
        val palettes = TonalPalettes.samples.entries.map { it.key to it.value } + listOf<Pair<String, DynamicPalette?>>("no palette" to null)
        val options = listOf(
            KeyOptions(),
            KeyOptions(borders = true, corners = KeyCorners.ROUND, gap = KeyGap.WIDE),
            KeyOptions(borders = true, corners = KeyCorners.SQUARE, gap = KeyGap.TIGHT),
        )
        for (g in ThemeGallery.all) for (dark in listOf(false, true)) for (amoled in listOf(false, true)) {
            val sources = if (g.needs == ThemeNeeds.WALLPAPER_COLOURS) palettes else listOf("" to null)
            for ((pName, p) in sources) for ((oi, o) in options.withIndex()) {
                val t = o.applyTo(g.build(dark, amoled, ThemeSources(p, photo)))
                put("${g.id} dark=$dark black=$amoled $pName options=$oi", t)
            }
        }
    }

    @Test
    fun everyKeyLabelOfEveryThemeIsAtLeastAaOnItsKey() {
        val bad = ArrayList<String>()
        for ((name, t) in variants()) {
            val label = ThemeContrast.keyLabel(t)
            if (label < ThemeContrast.TEXT) bad += "$name: key label %.2f:1".format(label)
        }
        assertTrue(bad.isEmpty(), "key labels below 4.5:1:\n" + bad.joinToString("\n"))
    }

    @Test
    fun everyRuleHoldsForEveryThemeAndVariant() {
        val bad = ArrayList<String>()
        for ((name, t) in variants()) for (p in ThemeContrast.check(t)) {
            if (!p.ok) bad += "$name: ${p.what} %.2f:1 (needs %.1f)".format(p.ratio, p.required)
        }
        assertTrue(bad.isEmpty(), bad.size.toString() + " pairs below their rule:\n" + bad.take(80).joinToString("\n"))
    }

    @Test
    fun thePhotoThemeStaysReadableAtTheLightestDimWhateverThePhoto() {
        // the extremes of a photo dimmed by MIN_DIM are black and 80 % white: both are among the samples the rules use
        val t = ThemeGallery.byId(ThemeGallery.PHOTO)!!.build(true, false, ThemeSources(null, photo))
        val samples = t.backdrop!!.samples
        assertTrue(samples.contains(0xFF000000.toInt()))
        val lightest = samples.maxOf { (it shr 16) and 0xFF }
        assertTrue(lightest >= 255 * (100 - PhotoLimits.MIN_DIM) / 100 - 1, "lightest sample $lightest")
        assertTrue(ThemeContrast.check(t).all { it.ok })
    }

    @Test
    fun popupsAndPreviewsAreOpaqueSoTheyNeverShowTheKeysBehind() {
        for ((name, t) in variants()) {
            for ((what, c) in listOf("popup" to t.popupFill, "popup selection" to t.popupHighlightFill, "preview" to t.previewFill)) {
                assertTrue((c ushr 24) == 0xFF, "$name: $what is see-through")
            }
        }
    }

    @Test
    fun aPressedKeyLooksDifferentInEveryTheme() {
        for ((name, t) in variants()) {
            assertTrue(t.keyFill != t.keyFillPressed && t.specialKeyFill != t.specialKeyFillPressed && t.accentKeyFill != t.accentKeyFillPressed, name)
        }
    }

    @Test
    fun theKeysStandOutFromTheBackgroundOrAreOutlined() {
        // a key must be findable: a fill that differs from what is behind it, or an outline
        for ((name, t) in variants()) {
            if (t.keyBorderWidthDp > 0f) continue
            for (g in ThemeContrast.grounds(t)) {
                val key = ThemeContrast.over(t.keyFill, g)
                assertTrue(KeyboardThemes.contrast(key, g) >= 1.08, "$name: keys melt into the background (%.2f)".format(KeyboardThemes.contrast(key, g)))
            }
        }
    }

    @Test
    fun theDarkFlagMatchesTheColours() {
        // the navigation bar's icons and the warm mic colour follow it
        for ((name, t) in variants()) {
            val dark = KeyboardThemes.luminance(ThemeContrast.over(t.keyFill, ThemeContrast.grounds(t)[0])) < 0.3
            assertTrue(dark == t.isDark, name)
        }
    }
}
