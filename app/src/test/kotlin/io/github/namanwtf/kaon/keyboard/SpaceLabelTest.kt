package io.github.namanwtf.kaon.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceLabelTest {
    /** Every character is 10 wide, which keeps the arithmetic obvious. */
    private val measure: (String) -> Float = { it.length * 10f }

    @Test fun fullNameWhenItFits() {
        assertEquals("English (QWERTY)", SpaceLabel.fit("English (QWERTY)", 160f, measure))
    }

    @Test fun dropsTheBracketedPartWhenTheFullNameIsTooWide() {
        assertEquals("English", SpaceLabel.fit("English (QWERTY)", 100f, measure))
    }

    @Test fun cutsWithAnEllipsisWhenEvenTheShortNameIsTooWide() {
        val out = SpaceLabel.fit("Deutsch (QWERTZ)", 40f, measure)
        assertEquals("Deu…", out)
        assertTrue(measure(out) <= 40f)
    }

    @Test fun neverWiderThanTheSpaceGiven() {
        for (w in 0..200 step 5) {
            val out = SpaceLabel.fit("Bulgarian (phonetic)", w.toFloat(), measure)
            assertTrue("width $w gave '$out'", measure(out) <= w)
        }
    }

    @Test fun nothingWhenThereIsNoRoom() {
        assertEquals("", SpaceLabel.fit("English", 5f, measure))
        assertEquals("", SpaceLabel.fit("", 100f, measure))
        assertEquals("", SpaceLabel.fit("English", 0f, measure))
    }
}
