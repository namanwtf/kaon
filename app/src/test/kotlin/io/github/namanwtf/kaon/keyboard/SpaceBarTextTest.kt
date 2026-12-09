package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.theme.DynamicPalette
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpaceBarTextTest {
    private fun layout(id: String) = SwipeTestSupport.repo.get(id)
    private val measure: (String) -> Float = { it.length * 10f }

    @Test fun oneLanguageShowsOnlyItsName() {
        val t = SpaceBarText.of(layout("en_qwerty"), listOf(layout("en_qwerty")))
        assertEquals("English", t.language); assertEquals("", t.variant); assertEquals("QWERTY", t.layoutName)
        assertEquals("English", t.full)
    }

    @Test fun twoLanguagesShowTheirOwnNamesAndNoLayout() {
        val en = layout("en_qwerty"); val de = layout("de_qwertz"); val hi = layout("hi_inscript")
        assertEquals("English", SpaceBarText.of(en, listOf(en, de)).full)
        assertEquals("Deutsch", SpaceBarText.of(de, listOf(en, de)).full)
        assertEquals("हिन्दी", SpaceBarText.of(hi, listOf(en, hi)).full)
        assertEquals("InScript, experimental", SpaceBarText.of(hi, listOf(en, hi)).layoutName)
    }

    @Test fun twoLayoutsOfOneLanguageShowTheLayoutToo() {
        val q = layout("en_qwerty"); val d = layout("en_dvorak")
        assertEquals("English · QWERTY", SpaceBarText.of(q, listOf(q, d)).full)
        assertEquals("English · Dvorak", SpaceBarText.of(d, listOf(q, d)).full)
        assertEquals("Dvorak", SpaceBarText.of(d, listOf(q, d)).variant)
    }

    @Test fun aRegionInBracketsIsPartOfTheLanguageNotALayout() {
        val pt = layout("pt_qwerty")
        val t = SpaceBarText.of(pt, listOf(pt))
        assertEquals("Português (Brasil)", t.language); assertEquals("", t.variant); assertEquals("", t.layoutName)
        assertEquals("Português (Brasil)", SpaceBarText.of(pt, listOf(pt, layout("en_qwerty"))).full)
        // real layout words are still layouts
        assertEquals("Русский", SpaceBarText.languageOf("Русский (ЙЦУКЕН)")); assertEquals("ЙЦУКЕН", SpaceBarText.layoutOf("Русский (ЙЦУКЕН)"))
        assertEquals("Български", SpaceBarText.languageOf("Български (БДС, experimental)"))
        assertEquals("Türkçe", SpaceBarText.languageOf("Türkçe (Q)"))
        assertEquals("Íslenska", SpaceBarText.languageOf("Íslenska (QWERTY, experimental)"))
        assertEquals("English", SpaceBarText.languageOf("English (Dvorak)"))
    }

    @Test fun hindiInLatinLettersSaysHindiAndItsWayOfTyping() {
        // "Hindi (Latin → देवनागरी)": the bracket is how it is typed, not a region, so the space bar says the language
        assertEquals("Hindi", SpaceBarText.languageOf("Hindi (Latin → देवनागरी)"))
        assertEquals("Latin → देवनागरी", SpaceBarText.layoutOf("Hindi (Latin → देवनागरी)"))
        val t = layout("hi_translit_qwerty")
        assertEquals("Hindi", SpaceBarText.of(t, listOf(t)).full)
        // the names of the other Hindi layouts read as before
        assertEquals("Hinglish", SpaceBarText.languageOf("Hinglish"))
        assertEquals("हिन्दी", SpaceBarText.languageOf("हिन्दी (InScript, experimental)"))
        assertEquals("Português (Brasil)", SpaceBarText.languageOf("Português (Brasil)"))
    }

    @Test fun twoLayoutsOfOneLanguageAreDistinguishableEvenWithoutABracketOnOne() {
        val both = listOf("el_greek" to "Ελληνικά", "el_qwerty" to "Ελληνικά (QWERTY)")
        assertEquals("Ελληνικά", SpaceBarText.ofNames("el_greek", "Ελληνικά", both).full)
        assertEquals("Ελληνικά · QWERTY", SpaceBarText.ofNames("el_qwerty", "Ελληνικά (QWERTY)", both).full)
        // same name on both: the id tells them apart
        val same = listOf("el_greek" to "Ελληνικά", "el_polytonic" to "Ελληνικά")
        assertEquals("Ελληνικά · Greek", SpaceBarText.ofNames("el_greek", "Ελληνικά", same).full)
        assertEquals("Ελληνικά · Polytonic", SpaceBarText.ofNames("el_polytonic", "Ελληνικά", same).full)
    }

    @Test fun theOlderLookIsTheWholeLayoutName() {
        assertEquals("English (QWERTY)", SpaceBarText.full(layout("en_qwerty")).full)
    }

    @Test fun everyShippedLayoutHasALanguageAndNoBrackets() {
        for (id in listOf("en_qwerty", "en_dvorak", "de_qwertz", "fr_azerty", "ru_jcuken", "hi_inscript", "ar_standard", "he_standard")) {
            val t = SpaceBarText.of(layout(id), listOf(layout(id)))
            assertTrue(t.language.isNotEmpty() && '(' !in t.language && ')' !in t.language, id)
        }
    }

    // ---- fitting ----

    @Test fun bothPartsFitWhenThereIsRoom() {
        val f = SpaceLabel.fitBoth("English", "Dvorak", 400f, measure, measure)
        assertEquals("English", f.main); assertEquals("Dvorak", f.variant)
    }

    @Test fun aNarrowBarCutsTheNameButKeepsTheLayout() {
        val f = SpaceLabel.fitBoth("English", "Dvorak", 120f, measure, measure)
        assertTrue(f.variant.isNotEmpty(), "the layout is what tells them apart")
        assertTrue(measure(f.main) + measure(SpaceBarText.SEPARATOR) + measure(f.variant) <= 120f)
    }

    @Test fun aVeryNarrowBarLeavesTheLayoutOutBeforeShowingNothing() {
        val f = SpaceLabel.fitBoth("English", "Dvorak", 50f, measure, measure)
        assertTrue(measure(f.main) + (if (f.variant.isEmpty()) 0f else measure(SpaceBarText.SEPARATOR) + measure(f.variant)) <= 50f)
    }

    @Test fun longNamesNeverOverflow() {
        for (w in 0..400 step 10) for (name in listOf("Português", "हिन्दी", "Bahasa Indonesia", "Српски (ћирилица) са дугим именом", "A")) {
            val f = SpaceLabel.fitBoth(name, "Dvorak", w.toFloat(), measure, measure)
            val used = measure(f.main) + (if (f.variant.isEmpty()) 0f else measure(SpaceBarText.SEPARATOR) + measure(f.variant))
            assertTrue(used <= w + 0.01f, "$name at $w used $used")
        }
    }

    // ---- colours ----

    private fun allThemes(): List<Pair<String, KeyboardTheme>> {
        val palettes = listOf(
            DynamicPalette(
                neutral1_0 = 0xFFFFFFFF.toInt(), neutral1_10 = 0xFFFBFDF8.toInt(), neutral1_50 = 0xFFF0F2EC.toInt(),
                neutral1_100 = 0xFFE2E4DE.toInt(), neutral1_200 = 0xFFC6C9C3.toInt(), neutral1_300 = 0xFFAAADA8.toInt(),
                neutral1_700 = 0xFF454843.toInt(), neutral1_800 = 0xFF2F312D.toInt(), neutral1_900 = 0xFF1A1C19.toInt(),
                neutral2_100 = 0xFFDDE5DB.toInt(), neutral2_200 = 0xFFC1C9BF.toInt(), neutral2_700 = 0xFF414942.toInt(),
                neutral2_800 = 0xFF2B322B.toInt(), accent1_100 = 0xFFB8F0B8.toInt(), accent1_200 = 0xFF9DD49E.toInt(),
                accent1_600 = 0xFF3A6A3E.toInt(), accent1_700 = 0xFF215129.toInt(), accent1_800 = 0xFF0B3A15.toInt(),
            ),
        )
        return listOf("dark" to KeyboardThemes.kaonDark(), "amoled" to KeyboardThemes.kaonDark(amoled = true), "light" to KeyboardThemes.kaonLight()) +
            palettes.flatMap { p ->
                listOf(
                    "dynamic dark" to KeyboardThemes.dynamic(true, false, p), "dynamic amoled" to KeyboardThemes.dynamic(true, true, p),
                    "dynamic light" to KeyboardThemes.dynamic(false, false, p),
                )
            }
    }

    @Test fun theSpaceBarTextIsReadableAndCalmInEveryTheme() {
        for ((name, t) in allThemes()) {
            val main = KeyboardThemes.contrast(SpaceBarColors.main(t), t.keyFill)
            val variant = KeyboardThemes.contrast(SpaceBarColors.variant(t), t.keyFill)
            val full = KeyboardThemes.contrast(t.keyText, t.keyFill)
            println("SPACECONTRAST $name main=%.1f variant=%.1f keyText=%.1f".format(main, variant, full))
            assertTrue(main >= SpaceBarColors.MAIN_CONTRAST - 0.01, "$name main $main")
            assertTrue(variant >= SpaceBarColors.VARIANT_CONTRAST - 0.01, "$name variant $variant")
            assertTrue(variant <= main + 0.01, "$name: the layout is lighter than the name")
            assertTrue(main <= full + 0.01, "$name: calmer than the key's own text")
        }
    }
}
