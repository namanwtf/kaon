package io.github.namanwtf.kaon.keyboard.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The text colours worked out from a theme rather than stored in it: the space bar's language name, the quiet words of the
 * suggestion bar and the emoji panel's section titles. On a backdrop they are read over every colour it can show; on the
 * opaque themes of 0.1.8 they stay what they were wherever that already read.
 */
class ThemeTextColoursTest {
    private val sources = ThemeSources(TonalPalettes.palette(250.0), Backdrop.Photo("/p", 1L, PhotoLimits.MIN_DIM, PhotoBlur.LIGHT, 0xFFF0F0F0.toInt()))

    private fun every(): List<Pair<String, KeyboardTheme>> = ThemeGallery.all.flatMap { g ->
        listOf(false, true).map { d -> "${g.id} dark=$d" to g.build(d, false, sources) }
    }

    /** What 0.1.8 drew on the space bar: the label blended into the key's fill, read against the fill alone. */
    private fun old(t: KeyboardTheme, start: Float, need: Double): Int {
        var f = start
        var c = KeyboardTheme.lerpColor(t.keyFill, t.keyText, f)
        while (f < 1f && KeyboardThemes.contrast(c, t.keyFill) < need) {
            f = minOf(1f, f + 0.05f)
            c = KeyboardTheme.lerpColor(t.keyFill, t.keyText, f)
        }
        return c
    }

    @Test
    fun theLanguageNameOnTheSpaceBarReadsOverEveryBackdrop() {
        for ((name, t) in every()) {
            val c = ThemeContrast.weakest(t, ThemeContrast.spaceBarName(t), t.keyFill)
            assertTrue(c >= ThemeContrast.TEXT, "$name: space bar name %.2f".format(c))
        }
        // what was there before: read against a translucent key's own colour, not what shows through it, it fell short
        val short = every().filter { (_, t) -> t.backdrop != null && ThemeContrast.weakest(t, old(t, 0.55f, 4.5), t.keyFill) < ThemeContrast.TEXT }
        assertTrue(short.isNotEmpty(), "the 0.1.8 rule read on every backdrop: this test would prove nothing")
    }

    @Test
    fun theSpaceBarOfAnOpaqueThemeIsExactlyAsIn018() {
        val opaque = listOf(KeyboardThemes.kaonLight(), KeyboardThemes.kaonDark(), KeyboardThemes.kaonDark(true)) +
            TonalPalettes.samples.values.flatMap { listOf(KeyboardThemes.dynamic(false, false, it), KeyboardThemes.dynamic(true, false, it)) }
        for (t in opaque) {
            assertEquals(old(t, 0.55f, 4.5), ThemeContrast.spaceBarName(t))
            assertEquals(old(t, 0.40f, 3.0), ThemeContrast.spaceBarVariant(t))
        }
    }

    @Test
    fun theQuietWordsOfTheBarAndTheEmojiTitlesReachAa() {
        for ((name, t) in every()) {
            assertTrue(ThemeContrast.weakest(t, ThemeContrast.stripHint(t), t.stripBackground) >= ThemeContrast.TEXT, "$name: bar hint")
            assertTrue(ThemeContrast.weakest(t, ThemeContrast.fieldHint(t), t.stripBackground, t.keyFill) >= ThemeContrast.TEXT, "$name: search placeholder")
            val titles = if (t.backdrop != null) ThemeContrast.weakest(t, ThemeContrast.panelHint(t), t.stripBackground)
            else ThemeContrast.weakest(t, ThemeContrast.panelHint(t))
            assertTrue(titles >= ThemeContrast.TEXT, "$name: emoji section title %.2f".format(titles))
        }
        // Kaon light's hint grey was 4.1:1 on its bar: it is darkened as far as AA needs, no further
        val kaon = KeyboardThemes.kaonLight()
        assertTrue(KeyboardThemes.contrast(kaon.hintText, kaon.stripBackground) < ThemeContrast.TEXT)
        val hint = ThemeContrast.stripHint(kaon)
        assertTrue(KeyboardThemes.contrast(hint, kaon.stripBackground) < 5.2, "only as far as needed")
        // a hint that already reads is kept as it is
        val hc = ThemeGallery.byId("high_contrast")!!.build(true, false, sources)
        assertEquals(hc.hintText, ThemeContrast.stripHint(hc))
    }
}
