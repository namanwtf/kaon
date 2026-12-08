/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The same swipe on the same keys gives the same words whatever the keyboard's size and place: the one-handed keyboard (smaller,
 * moved to a side), an unfolded foldable (wider and taller), a keyboard lower on the screen. The decoder works in the frame of
 * the letter keys, so only the frame may change, never the answer.
 */
class SwipeGeometryInvarianceTest {

    private fun layout(originX: Float, originY: Float, width: Float, height: Float): SwipeLayout {
        val n = SwipeTestData.goldenLayout
        return SwipeLayout(n.letters, n.centersX, n.centersY, originX, originY, width, height, width / 10f)
    }

    @Test
    fun scaledAndMovedKeyboardsDecodeTheSameWords() {
        val phone = layout(0f, 0f, 1080f, 480f)
        val frames = listOf(
            layout(216f, 40f, 864f, 384f), // one-handed: 0.8, to the right, a little lower
            layout(0f, 0f, 1800f, 560f), // unfolded: wider, a little taller
            layout(30f, 900f, 1020f, 470f), // lower on a tall screen, with side margins
        )
        val gen = SyntheticSwipes(phone, 515L, 0.18, 0.0)
        for (word in listOf("hello", "people", "this", "keyboard", "world", "different")) {
            val t = gen.generate(word)!!
            val base = engine.decode(t.xs, t.ys, t.ts, t.size, phone, SwipeTestData.enLexicon, 3).map { it.surface }
            assertTrue("$word on the phone: $base", word in base)
            for (f in frames) {
                val xs = FloatArray(t.size) { f.originX + t.xs[it] / phone.width * f.width }
                val ys = FloatArray(t.size) { f.originY + t.ys[it] / phone.height * f.height }
                val got = engine.decode(xs, ys, t.ts, t.size, f, SwipeTestData.enLexicon, 3).map { it.surface }
                assertEquals("$word on ${f.width} x ${f.height} at ${f.originX},${f.originY}", base, got)
            }
        }
    }

    companion object {
        private val engine by lazy { SwipeEngine.withModel(SwipeTestData.modelBytes) }

        @JvmStatic
        @AfterClass
        fun tearDown() = engine.close()
    }
}
