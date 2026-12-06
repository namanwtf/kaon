package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The vertical plan of a letter key: letter, digit and flick word never overlap, at any key height. */
class KeyTextPlanTest {
    private val ink = KeyTextPlan.LATIN

    private class Bands(val digit: ClosedFloatingPointRange<Float>?, val letter: ClosedFloatingPointRange<Float>, val hint: ClosedFloatingPointRange<Float>?)

    private fun bands(p: KeyTextPlan, hasDigit: Boolean): Bands = Bands(
        if (hasDigit) (p.digitBaseline - ink.digitAbove * p.digitSize)..p.digitBaseline else null,
        (p.letterBaseline - ink.letterAbove * p.letterSize)..(p.letterBaseline + ink.letterBelow * p.letterSize),
        if (p.hintFits) (p.hintBaseline - ink.hintAbove * p.hintSize)..(p.hintBaseline + ink.hintBelow * p.hintSize) else null,
    )

    private fun disjoint(a: ClosedFloatingPointRange<Float>, b: ClosedFloatingPointRange<Float>) = a.endInclusive <= b.start || b.endInclusive <= a.start

    @Test fun neverOverlapsOnAnyKeyHeightDensityOrScale() {
        var fitted = 0
        var dropped = 0
        for (density in listOf(1f, 2f, 2.625f, 3f, 3.5f)) for (scale in 60..150 step 5) for (boost in listOf(1f, 1.14f, 1.25)) for (gapDp in listOf(2f, 5f, 8f)) {
            val rowH = 52f * density * scale / 100f * boost.toFloat()
            val keyH = rowH - gapDp * density
            for (hasDigit in listOf(false, true)) for (wantHint in listOf(false, true)) {
                val p = KeyTextPlan().also { it.compute(keyH, density, rowH * 0.40f, wantHint, hasDigit, ink) }
                val b = bands(p, hasDigit)
                assertTrue(b.letter.start >= 0f && b.letter.endInclusive <= keyH, "letter inside the key")
                b.digit?.let { assertTrue(disjoint(it, b.letter), "digit vs letter d=$density s=$scale $it ${b.letter}"); assertTrue(it.start >= 0f) }
                b.hint?.let {
                    assertTrue(disjoint(it, b.letter), "hint vs letter d=$density s=$scale $it ${b.letter}")
                    assertTrue(it.endInclusive <= keyH, "hint inside the key")
                    b.digit?.let { dg -> assertTrue(disjoint(it, dg)) }
                    assertTrue(p.hintSize >= minOf(KeyTextPlan.MIN_HINT_DP * density, rowH * 0.4f * KeyTextPlan.HINT_RATIO) - 0.01f, "hint stays readable")
                }
                if (wantHint) { if (p.hintFits) fitted++ else dropped++ } else assertFalse(p.hintFits)
            }
        }
        println("KEYTEXTPLAN fitted=$fitted dropped=$dropped")
        assertTrue(fitted > dropped, "the hint fits on almost every real key size")
    }

    @Test fun theShippedDefaultKeyHasRoomForAll() {
        val density = 2.625f
        val rowH = 52f * density
        val p = KeyTextPlan().also { it.compute(rowH - 5f * density, density, rowH * 0.4f, true, true, ink) }
        assertTrue(p.hintFits)
        assertEquals(rowH * 0.4f, p.letterSize, 0.01f, "the letter keeps its size")
    }

    @Test fun aVeryShortKeyDropsTheHintAndCentresTheLetter() {
        val density = 1f
        val p = KeyTextPlan().also { it.compute(20f, density, 15f, true, false, ink) }
        assertFalse(p.hintFits)
        assertEquals(10f, p.letterBaseline - (ink.letterAbove - ink.letterBelow) * 0.5f * p.letterSize - 0f - ink.letterBelow * p.letterSize * 0f, 2.5f)
    }
}
