package io.github.namanwtf.kaon.keyboard.touch

import android.view.MotionEvent
import io.github.namanwtf.kaon.gesture.GestureRig
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spatial auto-correct's record of where each letter was tapped ([WordTaps]), through the real keyboard view: per letter,
 * relative to the key as drawn (whole, split with both copies of G, number row), only for plain taps, forgotten with the word.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w840dp-h700dp")
class WordTapsTest {
    private var time = 100_000L

    private fun rig(split: Boolean, widthPx: Int = 840) = GestureRig(swipeTyping = false, widthPx = widthPx).also {
        if (split) {
            it.view.setSplit(true)
            it.layoutView()
        }
    }

    private fun attach(r: GestureRig, model: TouchModel = TouchModel { 20000L }): Pair<TouchKeys, WordTaps> {
        val t = TouchKeys(model)
        val w = WordTaps()
        t.wordTaps = w
        r.view.touchKeys = t
        return t to w
    }

    private val GestureRig.shown: KeyboardLayout get() = view.currentLayout!!

    private fun GestureRig.key(text: String, copy: Int = 0): Int =
        shown.keys.indices.filter { shown.keys[it].type == KeyType.LETTER && shown.keys[it].text == text }[copy]

    private fun GestureRig.tapAt(x: Float, y: Float) {
        val f = GestureRig.Finger(0, x, y)
        send(time, time, MotionEvent.ACTION_DOWN, listOf(f))
        send(time, time + 40, MotionEvent.ACTION_UP, listOf(f))
        time += 500
    }

    /**
     * A tap [dx] key widths right of the centre of [key], then the typing logic adds its letter to [word] (of the typing
     * logic's word generation [generation]).
     */
    private fun GestureRig.type(w: WordTaps, word: StringBuilder, key: Int, dx: Float = 0f, generation: Int = 0) {
        val r = rect(key)
        tapAt(r.exactCenterX() + dx * r.width(), r.exactCenterY())
        val text = shown.keys[key].text
        w.onLetter(generation, word, text)
        word.append(text)
    }

    @Test
    fun eachTappedLetterIsKeptRelativeToItsKeyAndJudgedAgainstItsNeighbours() {
        val r = rig(split = false, widthPx = 1080)
        val (_, w) = attach(r)
        assertTrue(w.keysKnown >= 26)
        val word = StringBuilder()
        r.type(w, word, r.key("t"))
        r.type(w, word, r.key("h"))
        r.type(w, word, r.key("w"), dx = 0.45f) // on the edge towards e
        assertEquals(3, w.tapsInWord)
        val e = w.evidence
        assertEquals("thw", (0 until e.length).map { e.letterAt(it) }.joinToString(""))
        assertEquals(0f, e.penalty(2, 'w'))
        assertTrue(e.penalty(2, 'e') < e.penalty(2, 'q'), "e is nearer than q: ${e.penalty(2, 'e')} / ${e.penalty(2, 'q')}")
        assertTrue(e.penalty(0, 'y') > e.penalty(2, 'e'), "a tap in the middle of t is far from y")
        // backspace forgets the last letter's tap; the word's end forgets them all
        w.truncate(2)
        assertEquals(2, w.evidence.length)
        w.clear()
        assertEquals(0, w.evidence.length)
    }

    @Test
    fun aLetterWithoutAPlainTapHasNoPosition() {
        val r = rig(split = false, widthPx = 1080)
        val (_, w) = attach(r)
        val word = StringBuilder()
        r.type(w, word, r.key("t"))
        // a long-press letter, a flick or a swipe: no tap was reported for it
        w.onLetter(0, word, "é")
        word.append("é")
        assertTrue(w.evidence.penalty(1, 'e').isNaN())
        // a tap on a key that is not a letter (the shift) types no letter of the word
        r.tapAt(r.centre(r.shown.keys.indexOfFirst { it.type == KeyType.SHIFT }).first, r.centre(r.shown.keys.indexOfFirst { it.type == KeyType.SHIFT }).second)
        w.onLetter(0, word, "x")
        word.append("x")
        assertTrue(w.evidence.penalty(2, 'z').isNaN())
        // a tapped letter whose key typed something else (the logic was told another letter) is not taken for it
        r.tapAt(r.centre(r.key("q")).first, r.centre(r.key("q")).second)
        w.onLetter(0, word, "a")
        assertTrue(w.evidence.penalty(3, 's').isNaN())
        assertEquals(1, w.tapsInWord)
    }

    @Test
    fun theWordChangedUnderItsTapsKeepsNoStalePositions() {
        val r = rig(split = false, widthPx = 1080)
        val (_, w) = attach(r)
        val word = StringBuilder()
        r.type(w, word, r.key("c"))
        r.type(w, word, r.key("a"))
        // the logic replaced the word by another one (a swipe, a word put back: a new generation) and goes on typing it
        val other = StringBuilder("dog")
        r.type(w, other, r.key("s"), generation = 1)
        assertEquals(4, w.evidence.length)
        assertEquals("dogs", (0 until 4).map { w.evidence.letterAt(it) }.joinToString(""))
        assertTrue(w.evidence.penalty(0, 'c').isNaN())
        assertEquals(0f, w.evidence.penalty(3, 's'))
        // the same letters put back are another word too: "od" typed with the d on the edge of f, then an "od" put back
        val od = StringBuilder()
        r.type(w, od, r.key("o"), generation = 2)
        r.type(w, od, r.key("d"), dx = 0.45f, generation = 2)
        assertEquals(2, w.tapsInWord)
        r.type(w, StringBuilder("od"), r.key("s"), generation = 3)
        assertTrue(w.evidence.penalty(1, 'f').isNaN(), "the put-back d has no tap")
        assertEquals(1, w.tapsInWord)
    }

    @Test
    fun onASplitKeyboardEachCopyOfAKeyIsJudgedByItsOwnHalf() {
        val r = rig(split = true)
        val (_, w) = attach(r)
        val left = r.key("g", 0)
        val right = r.key("g", 1)
        assertTrue(r.rect(right).exactCenterX() > r.view.width / 2f)
        // the left edge of the right-hand g: f is across the gap, h is beside it
        var word = StringBuilder()
        r.type(w, word, right, dx = -0.45f)
        val farF = w.evidence.penalty(0, 'f')
        val nearH = w.evidence.penalty(0, 'h')
        assertTrue(nearH < farF, "h $nearH, f $farF")
        w.clear()
        // the right edge of the left-hand g: h is across the gap, f beside it
        word = StringBuilder()
        r.type(w, word, left, dx = 0.45f)
        assertTrue(w.evidence.penalty(0, 'f') < w.evidence.penalty(0, 'h'))
        // the view laid out again mid-word without the word ending (here the split switched off on the view itself; in the
        // keyboard a fold or the split setting restarts the input, which ends the word): the taps stay, on the same letters
        r.view.setSplit(false)
        r.layoutView()
        assertEquals(1, w.tapsInWord)
        assertEquals(0f, w.evidence.penalty(0, 'g'))
    }

    @Test
    fun theNumberRowAndOtherPagesAreJudgedAsDrawn() {
        val r = rig(split = false, widthPx = 1080)
        val (_, w) = attach(r)
        val withNumbers = r.repo.resolve("en_qwerty", io.github.namanwtf.kaon.keyboard.LayerKind.LETTERS, io.github.namanwtf.kaon.keyboard.FieldVariant.TEXT, true)
        r.showLayout(withNumbers)
        assertTrue(w.keysKnown >= 26)
        val word = StringBuilder()
        r.type(w, word, r.key("q"))
        assertEquals(1, w.tapsInWord)
        // the symbols page has no letters: nothing is judged by position there
        r.showLayer(io.github.namanwtf.kaon.keyboard.LayerKind.SYMBOLS1)
        assertEquals(0, w.keysKnown)
    }

    @Test
    fun whatLearnHowYouTypeLearnedIsUsedOnlyWhileItIsOn() {
        val model = TouchModel { 20000L }
        val r = rig(split = false, widthPx = 1080)
        val (t, w) = attach(r, model)
        t.recording = true
        assertFalse(w.usesLearned)
        // learn a few words typed low on their keys
        repeat(6) {
            for (c in "the") {
                val rc = r.rect(r.key(c.toString()))
                r.tapAt(rc.exactCenterX(), rc.exactCenterY() + 0.3f * rc.height())
            }
            t.onWordEnded("the", asTyped = true, known = true)
            w.clear()
        }
        t.onInputFinished()
        // the next touch-down reads the model again
        r.tapAt(r.centre(r.key("a")).first, r.centre(r.key("a")).second)
        assertTrue(w.usesLearned)
        t.enabled = false
        assertFalse(w.usesLearned)
    }

    @Test
    fun aLayoutPassLeavesTheModelAsItWas() {
        var day = 20000L
        val model = TouchModel { day }
        val r = rig(split = false, widthPx = 1080)
        val (t, w) = attach(r, model)
        t.recording = true
        repeat(6) {
            for (c in "the") {
                val rc = r.rect(r.key(c.toString()))
                r.tapAt(rc.exactCenterX(), rc.exactCenterY() + 0.3f * rc.height())
            }
            t.onWordEnded("the", asTyped = true, known = true)
            w.clear()
        }
        t.onInputFinished()
        model.profile("another keyboard")
        val names = model.profileNames
        val version = model.version
        assertEquals(2, names.size)
        // days later, pages shown and laid out again without a touch: the model is not looked up (no ageing, no change of
        // which profile was used last), as in 0.1.9, whatever spatial auto-correct does
        day += 30
        r.showLayer(io.github.namanwtf.kaon.keyboard.LayerKind.SYMBOLS1)
        r.showLayer(io.github.namanwtf.kaon.keyboard.LayerKind.LETTERS)
        r.layoutView()
        assertEquals(names, model.profileNames)
        assertEquals(version, model.version)
        assertFalse(w.usesLearned)
        // the next touch-down reads it, as it always did, and the word's taps get the learned shapes
        r.tapAt(r.centre(r.key("a")).first, r.centre(r.key("a")).second)
        assertTrue(w.usesLearned)
    }
}
