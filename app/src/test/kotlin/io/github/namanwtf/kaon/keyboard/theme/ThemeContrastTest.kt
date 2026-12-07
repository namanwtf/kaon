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

    /** Photos of every kind: black, white, grey, and strong colours all round the wheel, light and dark; every dim and blur. */
    private val photos: List<Backdrop.Photo> = buildList {
        val averages = listOf(0xFF000000, 0xFFFFFFFF, 0xFF808080, 0xFF6E6E6E, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00,
            0xFF00FFFF, 0xFFFF00FF, 0xFFF4C27A, 0xFF1B3A5C, 0xFF9ED0F0, 0xFF3C6E2E, 0xFFE8D8C8, 0xFF402010).map { it.toInt() }
        for (avg in averages) for (dim in listOf(PhotoLimits.MIN_DIM, 30, PhotoLimits.DEFAULT_DIM, 60, PhotoLimits.MAX_DIM)) for (blur in PhotoBlur.entries) {
            add(Backdrop.Photo("/nowhere/photo.jpg", 1L, dim, blur, avg))
        }
    }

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
            val pictures = if (g.needs == ThemeNeeds.PHOTO) photos else listOf(photo)
            for ((pName, p) in sources) for ((oi, o) in options.withIndex()) for (ph in pictures) {
                val t = o.applyTo(g.build(dark, amoled, ThemeSources(p, ph)))
                val photoName = if (g.needs == ThemeNeeds.PHOTO) " photo=#%06X dim=${ph.dimPercent} ${ph.blur}".format(ph.average and 0xFFFFFF) else ""
                put("${g.id} dark=$dark black=$amoled $pName options=$oi$photoName", t)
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
        // the extremes of a bright photo dimmed by MIN_DIM are black and 80 % white: both are among the samples the rules use
        // (a dark photo is dimmed further even at MIN_DIM, see PhotoDim, so its lightest sample is darker still)
        val t = ThemeGallery.byId(ThemeGallery.PHOTO)!!.build(true, false, ThemeSources(null, photo.copy(average = 0xFFF0F0F0.toInt())))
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

    @Test
    fun thePhotoThemeTakesItsLookFromThePhoto() {
        fun look(avg: Long, dim: Int = PhotoLimits.DEFAULT_DIM) = ThemeGallery.photoLook(Backdrop.Photo("/p", 1L, dim, PhotoBlur.LIGHT, avg.toInt()))
        assertTrue(!look(0xFFF2F2F2, PhotoLimits.MIN_DIM).isDark, "a bright photo gets light frosted keys")
        assertTrue(look(0xFF202020).isDark, "a dark photo gets dark frosted keys")
        assertTrue(!look(0xFFF2F2F2, PhotoLimits.MAX_DIM).isDark, "a bright photo stays light glass at the most dim (see below)")
        // the Enter key and the strip take the photo's hue
        for ((avg, hue) in listOf(0xFF2060C0 to 215f, 0xFFC03020 to 5f, 0xFF30A040 to 128f)) {
            val t = look(avg)
            val enter = Hsl.of(t.accentKeyFill)
            val d = kotlin.math.abs(enter[0] - hue).let { minOf(it, 360f - it) }
            assertTrue(d < 20f, "#%X: Enter hue ${enter[0]}, photo $hue".format(avg))
            assertTrue((t.accentKeyFill ushr 24) == 0xFF, "Enter is solid")
            val strip = Hsl.of(t.stripBackground)
            val ds = kotlin.math.abs(strip[0] - hue).let { minOf(it, 360f - it) }
            assertTrue(ds < 25f && strip[1] > 0.1f, "#%X: the strip is tinted from the photo".format(avg))
        }
        // more opaque keys than the first photo theme (0.45): the photo shows through, the labels never compete with it
        assertTrue((look(0xFF202020).keyFill ushr 24) >= (0.7f * 255).toInt())
        assertTrue((look(0xFFF2F2F2, PhotoLimits.MIN_DIM).keyFill ushr 24) >= (0.7f * 255).toInt())
    }

    /** Photo averages from black to white in many hues, with the borderline ones around [PhotoDim.LIGHT_FROM] among them. */
    private fun photoAverages(): List<Int> {
        val out = ArrayList<Int>()
        for (hue in listOf(0f, 30f, 60f, 120f, 180f, 220f, 280f, 330f)) for (sat in listOf(0f, 0.35f, 0.8f)) {
            for (l in 0..20) out += Hsl.rgb(hue, sat, l / 20f)
        }
        // greys on both sides of the light/dark line, a step apart
        for (v in 150..190) out += (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        return out
    }

    @Test
    fun thePhotoKeepsItsLightOrDarkKeysAcrossTheWholeDimSliderAndEveryRuleHolds() {
        val bad = ArrayList<String>()
        for (avg in photoAverages()) {
            val looks = HashSet<Boolean>()
            var lastKeep = 2f
            for (dim in PhotoLimits.MIN_DIM..PhotoLimits.MAX_DIM) {
                val p = Backdrop.Photo("/p", 1L, dim, PhotoBlur.LIGHT, avg)
                val t = ThemeGallery.photoLook(p)
                looks += t.isDark
                val name = "#%08X dim $dim".format(avg)
                // the slider only darkens, a little at each step: nothing jumps while it is dragged
                if (p.keep > lastKeep + 1e-6f) bad += "$name: lighter than at the dim before"
                if (lastKeep <= 1f && lastKeep - p.keep > 0.011f) bad += "$name: jumps by ${lastKeep - p.keep}"
                lastKeep = p.keep
                val ground = KeyboardThemes.luminance(p.dimmedAverage)
                if (!t.isDark && ground < PhotoDim.LIGHT_FLOOR - 0.01) bad += "$name: light keys over a ground of %.3f".format(ground)
                if (t.isDark && ground > PhotoDim.DARK_CEILING + 0.01) bad += "$name: dark keys over a ground of %.3f".format(ground)
                for (rule in ThemeContrast.check(t)) if (!rule.ok) bad += "$name: ${rule.what} %.2f:1 (needs %.1f)".format(rule.ratio, rule.required)
            }
            if (looks.size != 1) bad += "#%08X: light and dark keys within one photo".format(avg)
        }
        assertTrue(bad.isEmpty(), bad.size.toString() + " problems:\n" + bad.take(40).joinToString("\n"))
        // both looks occur, and the line between them is the photo's own brightness
        assertTrue(!ThemeGallery.photoLook(Backdrop.Photo("/p", 1L, 80, PhotoBlur.LIGHT, 0xFFEFEFEF.toInt())).isDark)
        assertTrue(ThemeGallery.photoLook(Backdrop.Photo("/p", 1L, 20, PhotoBlur.LIGHT, 0xFF505050.toInt())).isDark)
    }

    @Test
    fun aBrightPhotoAtTheMiddleDimIsLightGlassOverALightGround() {
        // the case that looked muddy: a bright photo at dim 40 once got dark glass over grey
        for (avg in listOf(0xFFE8E4DC, 0xFFBFD8F0, 0xFFF4E0B0)) {
            val p = Backdrop.Photo("/p", 1L, 40, PhotoBlur.LIGHT, avg.toInt())
            val t = ThemeGallery.photoLook(p)
            assertTrue(!t.isDark, "#%X: light glass".format(avg))
            assertTrue(KeyboardThemes.luminance(p.dimmedAverage) >= PhotoDim.LIGHT_FLOOR)
        }
    }

    @Test
    fun theDarkSolidColoursAreEachTheirOwnColour() {
        val dark = ThemeGallery.family(ThemeFamily.SOLID).map { it.id to it.build(true, false, ThemeSources(null, null)) }
        for ((i, a) in dark.withIndex()) for (b in dark.drop(i + 1)) {
            val d = distance(a.second.keyFill, b.second.keyFill)
            assertTrue(d >= 24.0, "${a.first} and ${b.first}: key colours too alike (%.1f)".format(d))
        }
        // each is tinted, keys and background, in a hue of its own (but graphite, which is the grey one)
        val tinted = dark.filter { it.first != "graphite" }
        for ((id, t) in tinted) {
            assertTrue(Hsl.of(t.keyFill)[1] >= 0.25f, "$id: the dark keys are tinted (${Hsl.of(t.keyFill)[1]})")
            assertTrue(Hsl.of(t.background)[1] >= 0.25f, "$id: the dark background is tinted (${Hsl.of(t.background)[1]})")
        }
        for ((i, a) in tinted.withIndex()) for (b in tinted.drop(i + 1)) {
            val h = kotlin.math.abs(Hsl.of(a.second.background)[0] - Hsl.of(b.second.background)[0]).let { minOf(it, 360f - it) }
            assertTrue(h >= 30f, "${a.first} and ${b.first}: backgrounds of one hue (%.0f degrees apart)".format(h))
        }
    }

    /** Distance between two colours in RGB (0..441): enough to tell side by side at a glance from about 24. */
    private fun distance(a: Int, b: Int): Double {
        fun d(s: Int) = (((a shr s) and 0xFF) - ((b shr s) and 0xFF)).toDouble()
        return kotlin.math.sqrt(d(16) * d(16) + d(8) * d(8) + d(0) * d(0))
    }

    @Test
    fun theModifierKeysOfTheLightGlassThemesStandApartFromTheLetters() {
        for (id in listOf("dawn", "haze", "dunes", "linen")) {
            val t = ThemeGallery.byId(id)!!.build(false, false, ThemeSources(null, null))
            for (g in ThemeContrast.grounds(t)) {
                val letter = ThemeContrast.over(t.keyFill, g)
                val modifier = ThemeContrast.over(t.specialKeyFill, g)
                val c = KeyboardThemes.contrast(letter, modifier)
                assertTrue(c >= 1.3, "$id: modifiers and letters look alike (%.2f)".format(c))
            }
        }
    }

    @Test
    fun theEnterKeyIsAShapeNotOnlyAGlyphInEveryTheme() {
        // Enter is filled differently from the letter keys beside it on every ground, and from the ground itself unless its
        // outline draws the shape (an outlined theme over a photo patch of Enter's own colour)
        for ((name, t) in variants()) {
            for (g in ThemeContrast.grounds(t)) {
                val enter = ThemeContrast.over(t.accentKeyFill, g)
                val letter = ThemeContrast.over(t.keyFill, g)
                val besideKeys = KeyboardThemes.contrast(enter, letter)
                assertTrue(besideKeys >= 1.25, "$name: Enter looks like a letter key (%.2f)".format(besideKeys))
                val onGround = KeyboardThemes.contrast(enter, g)
                assertTrue(onGround >= 1.25 || t.keyBorderWidthDp > 0f, "$name: Enter melts into the background (%.2f)".format(onGround))
            }
        }
    }
}
