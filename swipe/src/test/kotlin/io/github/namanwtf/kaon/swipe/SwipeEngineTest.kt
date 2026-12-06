/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.swipe.SwipeTestData.doubles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end decoding with the bundled encoder over the 50k-word English test lexicon. */
class SwipeEngineTest {

    @Test
    fun theBundledEncoderIsTheOneThatModelSha256Names() {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(SwipeTestData.modelBytes)
        assertEquals(OnnxEmissionModel.MODEL_SHA256, digest.joinToString("") { "%02x".format(it) })
    }

    companion object {
        private val engine by lazy { SwipeEngine.withModel(SwipeTestData.modelBytes) }

        @JvmStatic
        @AfterClass
        fun tearDown() = engine.close()

        /** Pixel layout matching the 360 px wide `qwerty_english` grid of the swipes.jsonl traces. */
        fun gridLayout(): SwipeLayout {
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            val offsets = floatArrayOf(0f, 18f, 54f)
            val letters = StringBuilder()
            val l = ArrayList<Float>(); val t = ArrayList<Float>(); val r = ArrayList<Float>(); val b = ArrayList<Float>()
            for ((row, keys) in rows.withIndex()) {
                for ((i, ch) in keys.withIndex()) {
                    letters.append(ch)
                    l.add(offsets[row] + 36f * i); r.add(offsets[row] + 36f * (i + 1))
                    t.add(62f * row); b.add(62f * (row + 1))
                }
            }
            return SwipeLayout.fromKeyRects(letters.toString().toCharArray(), l.toFloatArray(), t.toFloatArray(), r.toFloatArray(), b.toFloatArray())
        }
    }

    private fun top(cands: List<SwipeCandidate>, k: Int) = cands.take(k).map { it.surface }

    @Test
    fun goldenTracesDecodeToTheirWord() {
        val cases = SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }
            .filter { it["kind"]!!.jsonPrimitive.content == "beam" }
        assertEquals(4, cases.size)
        for (c in cases) {
            val word = c["name"]!!.jsonPrimitive.content.removePrefix("model_")
            val p = c["points"]!!.jsonObject
            val x = p["x"]!!.jsonArray.doubles()
            val y = p["y"]!!.jsonArray.doubles()
            val t = p["t"]!!.jsonArray.doubles()
            val n = x.size
            val result = engine.decode(
                FloatArray(n) { x[it].toFloat() }, FloatArray(n) { y[it].toFloat() }, LongArray(n) { t[it].toLong() }, n,
                SwipeTestData.goldenLayout, SwipeTestData.enLexicon, 6,
            )
            assertTrue("$word: got ${top(result, 6)}", word in top(result, 3))
        }
        assertTrue("neural model must be in use: ${engine.neuralFailure}", engine.usesNeuralModel)
    }

    @Test
    fun recordedTracesDecodeToTheirWord() {
        val layout = gridLayout()
        for (line in SwipeTestData.resource("swipes.jsonl").lines().filter { it.isNotBlank() }) {
            val o = Json.parseToJsonElement(line).jsonObject
            val word = o["word"]!!.jsonPrimitive.content
            val curve = o["curve"]!!.jsonObject
            val x = curve["x"]!!.jsonArray.doubles()
            val y = curve["y"]!!.jsonArray.doubles()
            val t = curve["t"]!!.jsonArray.doubles()
            val n = x.size
            val result = engine.decode(
                FloatArray(n) { x[it].toFloat() }, FloatArray(n) { y[it].toFloat() }, IntArray(n) { t[it].toInt() }, n,
                layout, SwipeTestData.enLexicon, 6,
            )
            assertTrue("$word: got ${top(result, 6)}", word in top(result, 3))
        }
    }

    @Test
    fun tapsAreNotDecoded() {
        val layout = gridLayout()
        val lex = SwipeTestData.enLexicon
        // two samples
        assertTrue(engine.decode(floatArrayOf(10f, 200f), floatArrayOf(10f, 10f), longArrayOf(0, 50), 2, layout, lex).isEmpty())
        // a short wiggle inside one key
        val xs = floatArrayOf(100f, 105f, 110f, 104f, 101f)
        val ys = floatArrayOf(90f, 92f, 95f, 93f, 90f)
        assertTrue(engine.decode(xs, ys, longArrayOf(0, 10, 20, 30, 40), 5, layout, lex).isEmpty())
    }

    @Test
    fun isTapAgreesWithTheDecoderAboutShortStrokes() {
        val layout = gridLayout()
        val kw = layout.keyWidth
        fun line(len: Float, n: Int = 10) = FloatArray(n) { 50f + len * it / (n - 1) } to FloatArray(n) { 40f }
        val (sx, sy) = line(kw * 1.1f)
        assertTrue("1.1 key widths is under the limit", SwipeEngine.isTap(sx, sy, sx.size, layout))
        val (lx, ly) = line(kw * 1.3f)
        assertFalse("1.3 key widths is a swipe", SwipeEngine.isTap(lx, ly, lx.size, layout))
        assertTrue("two samples are a tap", SwipeEngine.isTap(lx, ly, 2, layout))
        val nan = lx.copyOf().also { it[3] = Float.NaN }
        assertFalse("a non-finite sample is skipped, the rest still counts", SwipeEngine.isTap(nan, ly, nan.size, layout))
    }

    @Test
    fun brokenModelFallsBackToGeometric() {
        val broken = SwipeEngine.withModel(ByteArray(100) { 1 })
        val layout = gridLayout()
        // straight line t -> h -> e is not quite "the", so use waypoints: t(162,31) h(216,93) e(90,31)
        val xs = floatArrayOf(162f, 180f, 200f, 216f, 190f, 150f, 120f, 90f)
        val ys = floatArrayOf(31f, 50f, 75f, 93f, 75f, 55f, 40f, 31f)
        val ts = LongArray(xs.size) { it * 40L }
        val result = broken.decode(xs, ys, ts, xs.size, layout, SwipeTestData.enLexicon)
        assertFalse(broken.usesNeuralModel)
        assertNotNull(broken.neuralFailure)
        assertTrue("got ${top(result, 6)}", "the" in top(result, 3))
        broken.close()
    }

    @Test
    fun lexiconWithDifferentColumnOrderStillDecodes() {
        // golden layout is alphabetical, the lexicon is built in qwerty order
        val lex = SwipeLexiconBuilder.build(SwipeTestData.qwertyLetters, listOf("hello" to 160, "help" to 150, "jello" to 100))
        val c = SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }.first { it["name"]!!.jsonPrimitive.content == "model_hello" }
        val p = c["points"]!!.jsonObject
        val x = p["x"]!!.jsonArray.doubles()
        val y = p["y"]!!.jsonArray.doubles()
        val t = p["t"]!!.jsonArray.doubles()
        val n = x.size
        val result = engine.decode(
            FloatArray(n) { x[it].toFloat() }, FloatArray(n) { y[it].toFloat() }, LongArray(n) { t[it].toLong() }, n,
            SwipeTestData.goldenLayout, lex, 3,
        )
        assertEquals("hello", result.first().surface)
    }
}
