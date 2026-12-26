package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.swipe.SwipeHandOffset
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * "Learn where you swipe" pairs each stroke with the word kept like "Record my swipes", through a second [SwipeRecorder] that
 * never asks the field where a word starts; both are told every outcome ([SwipeOutcomesPair]).
 */
class SwipeOutcomesPairTest {

    private val layout = SwipeLayout("abc".toCharArray(), floatArrayOf(0.2f, 0.5f, 0.8f), floatArrayOf(0.5f, 0.5f, 0.5f), 0f, 0f, 300f, 100f, 100f)

    private fun stroke(r: SwipeRecorder, dy: Float = 0f) =
        r.onStroke(floatArrayOf(60f, 150f, 240f), floatArrayOf(50f + dy, 50f + dy, 50f + dy), longArrayOf(5, 25, 45), 3, layout, "en_qwerty", "en", listOf("abc"))

    @Test
    fun eitherAloneOrBothAndNone() {
        val a = SwipeRecorder { }
        val b = SwipeRecorder { }
        assertNull(SwipeOutcomesPair.of(null, null))
        assertSame(a, SwipeOutcomesPair.of(a, null))
        assertSame(b, SwipeOutcomesPair.of(null, b))
        assertTrue(SwipeOutcomesPair.of(a, b) is SwipeOutcomesPair)
    }

    @Test
    fun bothAreToldAndListeningIsEither() {
        val recorded = ArrayList<SwipeRecord>()
        val learned = ArrayList<SwipeRecord>()
        val recorder = SwipeRecorder { recorded += it }
        val offsets = SwipeRecorder(needsPlaces = false) { learned += it }
        val pair = SwipeOutcomesPair.of(recorder, offsets)!!
        assertFalse(pair.listening, "both off")
        offsets.enabled = true
        assertFalse(pair.listening, "the offsets never need where a word starts")
        recorder.enabled = true
        assertTrue(pair.listening)
        recorder.enabled = false
        // a swipe kept as its word: handed to the one that is on, with the stroke as drawn
        stroke(recorder)
        stroke(offsets, dy = 20f)
        pair.swipeCommitted("abc", recordable = true, at = -1)
        pair.swipeKept()
        pair.wordFinished("next", recordable = true, at = -1)
        pair.fieldEnded()
        assertTrue(recorded.isEmpty(), "off records nothing")
        assertEquals(listOf("abc"), learned.map { it.word })
        val o = SwipeHandOffset.measure(learned[0].xs, learned[0].ys, learned[0].xs.size, learned[0].layout(), "abc")!!
        assertEquals(0f, o[0], 1e-3f)
        // one row of keys: a row counts as tall as a key is wide (0.3 of the 100 px box), so 20 px is two thirds of a row
        assertEquals(20f / 30f, o[1], 0.01f)
        // a field that may not be recorded teaches nothing
        learned.clear()
        stroke(offsets)
        pair.swipeCommitted("abc", recordable = false, at = -1)
        pair.swipeKept()
        pair.fieldEnded()
        assertTrue(learned.isEmpty())
    }
}
