package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.gestures.GestureSensitivity
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.RowDef
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Swipe down, measured on a phone (a 411 dp wide screen at 420 dpi, keys about 47 dp high) the way a thumb does it: what
 * motion types the key's number or symbol, in every setup it has to work in (swipe typing on and off, flick up on and off,
 * each sensitivity), and what motion still types the letter. The numbers here are the ones the Gestures page and
 * GESTURES.md give.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-420dpi")
class SwipeDownMotionTest {

    /** The top row's digit, a middle-row and a bottom-row symbol of the symbols page at the same place. */
    private val expected = listOf("e" to "symbol:3", "p" to "symbol:0", "a" to "symbol:@", "l" to "symbol:)", "z" to "symbol:*", "m" to "symbol:?")

    private fun rig(swipeTyping: Boolean, flickUp: Boolean, sensitivity: GestureSensitivity) =
        GestureRig(swipeTyping = swipeTyping, config = GestureRig.SHIPPED.copy(flickUp = flickUp, sensitivity = sensitivity))

    private fun flick(r: GestureRig, letter: String, heights: Float, ms: Long): String {
        r.events.log.clear()
        r.dragFrom(r.indexOfLetter(letter), 0f, heights, durationMs = ms)
        return r.events.log.joinToString(",")
    }

    @Test
    fun theKeysAreAboutAsHighAsOnAPhone() {
        val r = rig(swipeTyping = true, flickUp = true, sensitivity = GestureSensitivity.NORMAL)
        val dp = r.keyHeight / r.context.resources.displayMetrics.density
        kotlin.test.assertTrue(dp in 40f..56f, "a key is $dp dp high")
    }

    @Test
    fun aQuickFlickOfTwoThirdsOfAKeyOrMoreTypesTheSymbolInEverySetup() {
        // the motion the Gestures page describes: about two thirds of a key or more, quickly, at the shipped sensitivity
        // (the heights are the key's own, as drawn: the rectangle the gesture rules measure)
        for (swipe in listOf(true, false)) for (flickUp in listOf(true, false)) {
            val r = rig(swipe, flickUp, GestureSensitivity.NORMAL)
            for ((heights, ms) in listOf(0.7f to 80L, 1f to 100L, 1.2f to 100L, 1f to 200L, 1.5f to 150L)) {
                for ((letter, out) in expected) {
                    assertEquals(out, flick(r, letter, heights, ms), "swipe=$swipe flickUp=$flickUp ${heights}H in $ms ms on $letter")
                }
            }
        }
    }

    @Test
    fun theSensitivityMovesHowFarTheFlickMustGo() {
        for (swipe in listOf(true, false)) {
            val light = rig(swipe, true, GestureSensitivity.LIGHT)
            for ((letter, out) in expected) assertEquals(out, flick(light, letter, 0.6f, 80), "light: 0.6H on $letter")
            val firm = rig(swipe, true, GestureSensitivity.FIRM)
            for ((letter, out) in expected) {
                assertEquals(out, flick(firm, letter, 1f, 100), "firm: a whole key on $letter")
                assertEquals(out, flick(firm, letter, 0.8f, 90), "firm: 0.8 of a key on $letter")
                assertEquals("text:$letter", flick(firm, letter, 0.7f, 80), "firm: 0.7H is a tap on $letter")
            }
        }
    }

    @Test
    fun halfAKeyOrASlowSlideTypesTheLetter() {
        for (swipe in listOf(true, false)) for (sensitivity in GestureSensitivity.entries) {
            val r = rig(swipe, true, sensitivity)
            for ((letter, _) in expected) {
                assertEquals("text:$letter", flick(r, letter, 0.4f, 60), "$sensitivity swipe=$swipe: 0.4H on $letter")
                assertEquals("text:$letter", flick(r, letter, 0.5f, 60), "$sensitivity swipe=$swipe: 0.5H on $letter")
                val slow = flick(r, letter, 0.8f, 400)
                assertEquals(true, slow.startsWith("text:") && "symbol:" !in slow, "$sensitivity swipe=$swipe: a slow slide on $letter gave $slow")
            }
        }
    }

    @Test
    fun theTopRowStillTypesItsDigitWhenTheNumberHintsAreNotShown() {
        // the corner digits can be hidden; swipe down does not read the drawing, and without the hint at all it takes the
        // digit at the same place of the symbols page
        val r = rig(swipeTyping = true, flickUp = true, sensitivity = GestureSensitivity.NORMAL)
        val bare = r.layout.withRows(r.layout.rows.map { row -> RowDef(row.keys.map { it.copy(hint = null) }) })
        r.showLayout(bare)
        assertEquals(0, r.layout.keys.count { it.hint != null })
        for ((letter, digit) in listOf("q" to "1", "e" to "3", "p" to "0")) {
            assertEquals("symbol:$digit", flick(r, letter, 1f, 100), "$letter without its hint")
        }
        assertEquals("symbol:@", flick(r, "a", 1f, 100))
        assertEquals(KeyType.LETTER, r.layout.keys[r.indexOfLetter("q")].type)
    }

    @Test
    fun theGesturesPageSaysHowToDoIt() {
        val summary = GestureRig().context.getString(io.github.namanwtf.kaon.R.string.ui_g_symbols_summary)
        for (words in listOf("flick it down quickly", "two thirds of a key", "Light", "Firm", "1 to 0", "A slow slide types a letter")) {
            kotlin.test.assertTrue(words in summary, "'$words' is not in: $summary")
        }
    }
}
