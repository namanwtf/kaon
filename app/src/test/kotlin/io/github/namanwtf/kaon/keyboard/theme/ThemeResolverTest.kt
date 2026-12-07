package io.github.namanwtf.kaon.keyboard.theme

import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The step from 0.1.8 to 0.1.9: a user who never opens the gallery sees exactly the look they had, whatever their light/dark,
 * Material You and pure black settings; the gallery shows that look as the matching entry. And the stored ids.
 */
class ThemeResolverTest {
    private val palettes: List<DynamicPalette?> = listOf(null, TonalPalettes.palette(250.0), TonalPalettes.palette(30.0, vivid = false))

    private fun everyOldChoice(block: (ThemeMode, Boolean, Boolean, Boolean, DynamicPalette?) -> Unit) {
        for (mode in ThemeMode.entries) for (systemDark in listOf(false, true)) for (dynamic in listOf(false, true))
            for (amoled in listOf(false, true)) for (p in palettes) block(mode, systemDark, dynamic, amoled, p)
    }

    @Test
    fun withNoGalleryChoiceTheLookIsExactlyThatOf018() {
        var cases = 0
        everyOldChoice { mode, systemDark, dynamic, amoled, p ->
            val old = KeyboardThemes.resolve(mode, systemDark, dynamic, amoled, p)
            val now = ThemeResolver.resolve(ThemeInputs("", mode, systemDark, dynamic, amoled, p))
            assertEquals(old, now, "mode=$mode systemDark=$systemDark dynamic=$dynamic amoled=$amoled palette=${p != null}")
            cases++
        }
        assertEquals(3 * 2 * 2 * 2 * 3, cases)
    }

    @Test
    fun theOldChoiceIsShownAsTheMatchingGalleryEntryAndPickingItChangesNothing() {
        everyOldChoice { mode, systemDark, dynamic, amoled, p ->
            val inputs = ThemeInputs("", mode, systemDark, dynamic, amoled, p)
            val id = ThemeResolver.effectiveId(inputs)
            assertEquals(if (dynamic && p != null) ThemeGallery.MATERIAL_YOU else ThemeGallery.KAON, id)
            // choosing that entry in the gallery keeps the look exactly
            assertEquals(ThemeResolver.resolve(inputs), ThemeResolver.resolve(inputs.copy(themeId = id)))
        }
    }

    @Test
    fun theDefaultKeyOptionsChangeNothing() {
        for (g in ThemeGallery.all) for (dark in listOf(false, true)) {
            val t = g.build(dark, false, ThemeSources(TonalPalettes.palette(140.0), null))
            assertEquals(t, KeyOptions().applyTo(t), g.id)
        }
        val kaon = KeyboardThemes.kaonDark()
        assertEquals(0.28f, kaon.cornerRadiusFraction)
        assertEquals(5f, kaon.keyGapDp)
        assertEquals(0f, kaon.keyBorderWidthDp)
        assertNull(kaon.backdrop)
    }

    @Test
    fun keyOptionsShapeTheKeys() {
        val t = KeyOptions(borders = true, corners = KeyCorners.ROUND, gap = KeyGap.WIDE).applyTo(KeyboardThemes.kaonLight())
        assertEquals(0.45f, t.cornerRadiusFraction)
        assertEquals(7f, t.keyGapDp)
        assertEquals(KeyOptions.BORDER_DP, t.keyBorderWidthDp)
        assertNotEquals(0, t.keyBorder)
        assertEquals(3f, KeyOptions(gap = KeyGap.TIGHT).applyTo(t).keyGapDp)
        assertEquals(0.08f, KeyOptions(corners = KeyCorners.SQUARE).applyTo(t).cornerRadiusFraction)
        // a theme that always outlines keeps its own outline with borders off
        val hc = ThemeGallery.byId("high_contrast")!!.build(true, false, ThemeSources(null, null))
        assertEquals(1.5f, KeyOptions(borders = false).applyTo(hc).keyBorderWidthDp)
        assertEquals(1.5f, KeyOptions(borders = true).applyTo(hc).keyBorderWidthDp)
    }

    @Test
    fun aThemeThePhoneCannotShowFallsBackToTheLookTheOtherSettingsDescribe() {
        // Material You on a phone before Android 12, the photo theme with the photo gone, an id from a later version
        for (id in listOf(ThemeGallery.MATERIAL_YOU, "material_you_muted", ThemeGallery.PHOTO, "a_theme_of_0_2_0")) {
            val i = ThemeInputs(id, ThemeMode.DARK, false, dynamicPref = true, amoled = false, palette = null)
            assertEquals(ThemeGallery.KAON, ThemeResolver.effectiveId(i), id)
            assertEquals(KeyboardThemes.kaonDark(), ThemeResolver.resolve(i), id)
        }
        val photo = Backdrop.Photo("/p.jpg", 7L, 40, PhotoBlur.LIGHT)
        val withPhoto = ThemeInputs(ThemeGallery.PHOTO, ThemeMode.LIGHT, false, false, false, null, photo = photo)
        assertEquals(ThemeGallery.PHOTO, ThemeResolver.effectiveId(withPhoto))
        assertEquals(photo, ThemeResolver.resolve(withPhoto).backdrop)
        assertTrue(ThemeResolver.resolve(withPhoto).isDark, "the photo theme is always dark")
    }

    @Test
    fun themesWithTwoLooksFollowTheModeAndTheOthersSaySo() {
        for (g in ThemeGallery.all) {
            val light = g.build(false, false, ThemeSources(TonalPalettes.palette(200.0), Backdrop.Photo("/p", 1, 40, PhotoBlur.LIGHT)))
            val dark = g.build(true, false, ThemeSources(TonalPalettes.palette(200.0), Backdrop.Photo("/p", 1, 40, PhotoBlur.LIGHT)))
            when (g.look) {
                ThemeLook.FOLLOWS_MODE -> { assertFalse(light.isDark, g.id); assertTrue(dark.isDark, g.id) }
                ThemeLook.ALWAYS_LIGHT -> { assertEquals(light, dark, g.id); assertFalse(light.isDark, g.id) }
                ThemeLook.ALWAYS_DARK -> { assertEquals(light, dark, g.id); assertTrue(light.isDark, g.id) }
            }
        }
    }

    @Test
    fun pureBlackAppliesToTheDarkVariantsThatTakeIt() {
        for (g in ThemeGallery.all.filter { it.blackable }) {
            val t = g.build(true, true, ThemeSources(TonalPalettes.palette(60.0), null))
            assertEquals(0xFF000000.toInt(), t.background, g.id)
            assertEquals(0xFF000000.toInt(), t.stripBackground, g.id)
            assertEquals(g.build(false, false, ThemeSources(TonalPalettes.palette(60.0), null)), g.build(false, true, ThemeSources(TonalPalettes.palette(60.0), null)), "${g.id}: black only in dark")
        }
        // a theme with a backdrop is never blacked out
        assertTrue(ThemeGallery.all.filter { it.blackable }.none { it.build(true, false, ThemeSources(null, null)).backdrop != null })
    }

    // ---- serialization: what is stored ----

    /** The stored ids of 0.1.9. An id is stored in the user's settings: it may be added to, never renamed or removed. */
    private val ids019 = listOf(
        "kaon", "kaon_violet", "material_you", "material_you_vibrant", "material_you_muted", "graphite", "sage", "rose", "sand",
        "ocean", "aurora", "dawn", "lagoon", "haze", "black", "black_outline", "high_contrast", "high_contrast_yellow", "dunes",
        "starlight", "tide", "linen", "photo",
    )

    @Test
    fun theStoredIdsAreStableUniqueAndPlain() {
        val ids = ThemeGallery.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "an id is used twice")
        for (id in ids019) assertTrue(id in ids, "the stored id '$id' of 0.1.9 is gone")
        for (id in ids) assertTrue(Regex("[a-z][a-z0-9_]*").matches(id), id)
        for (id in ids) assertEquals(id, ThemeGallery.byId(id)!!.id)
        assertNull(ThemeGallery.byId(""))
        assertNull(ThemeGallery.byId(null))
        assertTrue(ids.size in 16..24, "${ids.size} themes")
        for (f in ThemeFamily.entries) assertTrue(ThemeGallery.family(f).isNotEmpty(), "$f is empty")
        assertEquals(ThemeGallery.KAON, ThemeGallery.all.first().id, "Kaon's own look comes first")
    }

    @Test
    fun optionIdsRoundTripAndUnknownOnesMeanTheDefault() {
        for (c in KeyCorners.entries) assertEquals(c, KeyCorners.fromId(c.id))
        for (g in KeyGap.entries) assertEquals(g, KeyGap.fromId(g.id))
        for (b in PhotoBlur.entries) assertEquals(b, PhotoBlur.fromId(b.id))
        assertEquals(KeyCorners.DEFAULT, KeyCorners.fromId("oval"))
        assertEquals(KeyGap.DEFAULT, KeyGap.fromId(null))
        assertEquals(PhotoBlur.LIGHT, PhotoBlur.fromId("x"))
        assertEquals(listOf("square", "small", "default", "round"), KeyCorners.entries.map { it.id })
        assertEquals(listOf("tight", "default", "wide"), KeyGap.entries.map { it.id })
        assertEquals(listOf("light", "medium", "strong"), PhotoBlur.entries.map { it.id })
    }

    @Test
    fun theNewPreferencesHaveTheirDefaultsRoundTripAndClamp() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        assertEquals("", prefs.keyboardTheme)
        assertFalse(prefs.keyBorders)
        assertEquals("default", prefs.keyCorners)
        assertEquals("default", prefs.keyGap)
        assertEquals(40, prefs.photoDim)
        assertEquals("light", prefs.photoBlur)
        prefs.keyboardTheme = "dunes"; prefs.keyBorders = true; prefs.keyCorners = "round"; prefs.keyGap = "wide"
        prefs.photoDim = 55; prefs.photoBlur = "strong"
        assertEquals("dunes", prefs.keyboardTheme); assertTrue(prefs.keyBorders); assertEquals("round", prefs.keyCorners)
        assertEquals("wide", prefs.keyGap); assertEquals(55, prefs.photoDim); assertEquals("strong", prefs.photoBlur)
        prefs.photoDim = 5
        assertEquals(KaonPrefs.MIN_PHOTO_DIM, prefs.photoDim)
        prefs.photoDim = 99
        assertEquals(KaonPrefs.MAX_PHOTO_DIM, prefs.photoDim)
        assertEquals(PhotoLimits.MIN_DIM, KaonPrefs.MIN_PHOTO_DIM)
        assertEquals(PhotoLimits.MAX_DIM, KaonPrefs.MAX_PHOTO_DIM)
        assertEquals(PhotoLimits.DEFAULT_DIM, KaonPrefs.Defaults.PHOTO_DIM)
    }

    @Test
    fun aBackdropIsBlendedAtTheHalfwayPointAndOutlinesFade() {
        val a = KeyboardThemes.kaonDark()
        val b = ThemeGallery.byId("aurora")!!.build(true, false, ThemeSources(null, null))
        assertNull(KeyboardTheme.blend(a, b, 0.4f).backdrop)
        assertEquals(b.backdrop, KeyboardTheme.blend(a, b, 0.6f).backdrop)
        assertEquals(0, b.paintedBackground, "a view leaves the backdrop showing")
        assertEquals(a.background, a.paintedBackground, "and paints its background in the themes of 0.1.8")
    }
}
