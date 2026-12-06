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

    @Test fun neverSplitsAHindiConjunctOrAnEmoji() {
        val hindi = "\u0939\u093F\u0928\u094D\u0926\u0940" // हिन्दी
        for (w in 0..80 step 5) {
            val out = SpaceLabel.fit(hindi, w.toFloat(), measure)
            assertTrue("width $w gave '$out'", measure(out) <= w)
            val body = out.removeSuffix("\u2026")
            // a cut never leaves a virama, or the start of a combining sequence, dangling at the end
            assertTrue("'$out' ends mid-cluster", body.isEmpty() || body.last() != '\u094D')
        }
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 Kaon"
        for (w in 0..120 step 5) {
            val out = SpaceLabel.fit(family, w.toFloat(), measure)
            assertTrue(out.none { Character.isHighSurrogate(it) } || !out.removeSuffix("\u2026").endsWith("\uD83D"))
        }
    }

    @Test fun labelStartingWithABracketIsStillFitted() {
        assertEquals("(QWERTY)", SpaceLabel.fit("(QWERTY)", 100f, measure))
        assertTrue(measure(SpaceLabel.fit("(QWERTY)", 40f, measure)) <= 40f)
    }
}
