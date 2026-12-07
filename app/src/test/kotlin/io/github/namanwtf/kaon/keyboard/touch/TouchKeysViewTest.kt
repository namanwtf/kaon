package io.github.namanwtf.kaon.keyboard.touch

import android.view.MotionEvent
import io.github.namanwtf.kaon.gesture.GestureRig
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** "Learn how you type" through the real keyboard view: its taps teach the model, and a learned edge holds while the finger moves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TouchKeysViewTest {
    private fun rig() = GestureRig(swipeTyping = false)

    /** A model where every letter's taps land far right, so the edges between letters sit a quarter key to the right. */
    private fun shifted(r: GestureRig): Pair<TouchKeys, TouchModel> {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.recording = true
        r.view.touchKeys = t
        val p = model.profile(assertNotNull(t.currentProfile))
        for (k in r.layout.keys) if (k.type == io.github.namanwtf.kaon.keyboard.KeyType.LETTER) repeat(200) { model.learn(p, k.text, 0.4f, 0f) }
        return t to model
    }

    @Test
    fun aPressOnAMovedEdgeStaysOnItsKeyWhenTheFingerMovesALittle() {
        val r = rig()
        val (t, _) = shifted(r)
        val f = r.indexOfLetter("f")
        val g = r.indexOfLetter("g")
        val rf = r.rect(f)
        val rg = r.rect(g)
        val x = (rf.right + rg.left) / 2f + 0.18f * rg.width() // inside g's rectangle, on f's side of the learned edge
        val y = rf.exactCenterY()
        assertEquals(f, t.keyAt(x, y))
        val finger = GestureRig.Finger(0, x, y)
        r.send(1000, 1000, MotionEvent.ACTION_DOWN, listOf(finger))
        for (i in 1..6) {
            finger.x = x + (i % 2) // a finger resting on the glass trembles by a pixel
            r.send(1000, 1000L + 30 * i, MotionEvent.ACTION_MOVE, listOf(finger))
        }
        r.send(1000, 1250, MotionEvent.ACTION_UP, listOf(finger))
        assertEquals(listOf("f"), r.events.texts, "the key that went down is the key typed")
    }

    /**
     * The edge between "e" and "d", moved down by taps that land low: a press just above it is "e", and a finger trembling by a
     * pixel across it stays on "e" (the slop is measured from the learned edge, not from the key's drawn rectangle). On the
     * outer screen's width and on the wider inner one.
     */
    private fun pressJustAboveTheLearnedEdge(widthPx: Int): List<String> {
        val r = GestureRig(swipeTyping = false, widthPx = widthPx)
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.recording = true
        r.view.touchKeys = t
        val p = model.profile(assertNotNull(t.currentProfile))
        for (k in r.layout.keys) if (k.type == io.github.namanwtf.kaon.keyboard.KeyType.LETTER) repeat(200) { model.learn(p, k.text, 0f, 0.45f) }
        val e = r.indexOfLetter("e")
        val d = r.indexOfLetter("d")
        val re = r.rect(e)
        val rd = r.rect(d)
        val x = (rd.left + rd.right) / 2f
        var y = re.exactCenterY()
        while (t.keyAt(x, y) == e) y += 1f
        assertEquals(d, t.keyAt(x, y), "the learned edge")
        assertTrue(y > rd.top + 2, "the edge moved into d's rectangle")
        val y0 = y - 1f // a pixel above the learned edge
        assertEquals(e, t.keyAt(x, y0))
        val finger = GestureRig.Finger(0, x, y0)
        r.send(1000, 1000, MotionEvent.ACTION_DOWN, listOf(finger))
        for (i in 1..6) {
            finger.y = y0 + (i % 2) * 2f // across the edge and back
            r.send(1000, 1000L + 30 * i, MotionEvent.ACTION_MOVE, listOf(finger))
        }
        finger.y = y0 + 2f
        r.send(1000, 1250, MotionEvent.ACTION_UP, listOf(finger))
        return r.events.texts
    }

    @Test
    fun aFingerTremblingAcrossAMovedEdgeStaysOnItsKey() {
        assertEquals(listOf("e"), pressJustAboveTheLearnedEdge(1080), "outer screen")
        assertEquals(listOf("e"), pressJustAboveTheLearnedEdge(1600), "inner screen")
    }

    @Test
    fun aSlideStillMovesThePressToTheNextKey() {
        val r = rig()
        shifted(r)
        val f = r.indexOfLetter("f")
        val h = r.indexOfLetter("h")
        val (x0, y0) = r.centre(f)
        val (x1, _) = r.centre(h)
        val finger = GestureRig.Finger(0, x0, y0)
        r.send(1000, 1000, MotionEvent.ACTION_DOWN, listOf(finger))
        for (i in 1..10) {
            finger.x = x0 + (x1 - x0) * i / 10f
            r.send(1000, 1000L + 40 * i, MotionEvent.ACTION_MOVE, listOf(finger))
        }
        r.send(1000, 1500, MotionEvent.ACTION_UP, listOf(finger))
        assertEquals(listOf("h"), r.events.texts)
    }

    @Test
    fun tapsOnTheViewTeachTheModel() {
        val r = rig()
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.recording = true
        r.view.touchKeys = t
        for (c in "hello") r.tap(r.indexOfLetter(c.toString()))
        assertEquals("hello", r.events.texts.joinToString(""))
        t.onWordEnded("hello", asTyped = true, known = true)
        r.tap(r.indexOfLetter("a"))
        assertEquals(5L, model.totalTaps, "the five taps of the word, once the next word began")
        assertTrue(model.find(t.currentProfile!!) != null)
    }
}
