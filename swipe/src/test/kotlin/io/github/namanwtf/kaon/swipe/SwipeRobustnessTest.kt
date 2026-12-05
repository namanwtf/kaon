/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.swipe.SwipeTestData.doubles
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/** Malformed input must never throw out of the engine (it runs inside the input method). */
class SwipeRobustnessTest {

    private val lexicon get() = SwipeTestData.enLexicon
    private val layout get() = SwipeTestData.goldenLayout

    /** The golden "hello" trace in the golden layout's normalised frame. */
    private fun helloTrace(): Triple<FloatArray, FloatArray, LongArray> {
        val c = SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }
            .first { it["name"]!!.jsonPrimitive.content == "model_hello" }
        val p = c["points"]!!.jsonObject
        val x = p["x"]!!.jsonArray.doubles()
        val y = p["y"]!!.jsonArray.doubles()
        val t = p["t"]!!.jsonArray.doubles()
        return Triple(FloatArray(x.size) { x[it].toFloat() }, FloatArray(y.size) { y[it].toFloat() }, LongArray(t.size) { t[it].toLong() })
    }

    @Test
    fun beamSurvivesNonFiniteEmissions() {
        val rnd = Random(5)
        val k = lexicon.alphabet.size
        val decoder = SwipeBeamDecoder(SwipeScoringParams.tunedV2(beamWidth = 20))
        repeat(50) { round ->
            val frames = 32
            val values = FloatArray(frames * (k + 1)) {
                when (rnd.nextInt(10)) {
                    0 -> Float.NaN
                    1 -> if (round % 2 == 0) Float.POSITIVE_INFINITY else Float.NEGATIVE_INFINITY
                    else -> -rnd.nextFloat() * 10f
                }
            }
            val res = decoder.decode(Emissions(values, frames, k + 1), lexicon, 5)
            assertTrue(res.size <= 5)
            assertTrue(res.all { it.score.isFinite() })
        }
        // all NaN
        val nan = FloatArray(32 * (k + 1)) { Float.NaN }
        decoder.decode(Emissions(nan, 32, k + 1), lexicon, 5)
    }

    @Test
    fun nanTouchPointsAreSkipped() {
        val engine = SwipeEngine.withModel(SwipeTestData.modelBytes)
        val (x, y, t) = helloTrace()
        val n = x.size
        val xs = FloatArray(n + 3)
        val ys = FloatArray(n + 3)
        val ts = LongArray(n + 3)
        var j = 0
        for (i in 0 until n) {
            if (i == 5 || i == 20 || i == 40) {
                xs[j] = Float.NaN; ys[j] = if (i == 20) Float.POSITIVE_INFINITY else 0.5f; ts[j] = t[i]; j++
            }
            xs[j] = x[i]; ys[j] = y[i]; ts[j] = t[i]; j++
        }
        val res = engine.decode(xs, ys, ts, j, layout, lexicon, 5)
        assertTrue("got ${res.map { it.surface }}", "hello" in res.take(3).map { it.surface })
        // nothing finite at all
        val all = FloatArray(10) { Float.NaN }
        assertTrue(engine.decode(all, all, LongArray(10) { it * 10L }, 10, layout, lexicon).isEmpty())
        engine.close()
    }

    @Test
    fun nonFiniteModelOutputFallsBackToGeometricForThatSwipe() {
        val nanModel = object : EmissionModel {
            override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions {
                val w = paddedLayout.numLetters + 1
                return Emissions(FloatArray(32 * w) { Float.NaN }, 32, w)
            }
        }
        val engine = SwipeEngine(nanModel)
        val (x, y, t) = helloTrace()
        val res = engine.decode(x, y, t, x.size, layout, lexicon, 5)
        assertTrue("geometric fallback should decode: ${res.map { it.surface }}", res.isNotEmpty())
        assertTrue(engine.usesNeuralModel)
    }

    @Test
    fun throwingModelIsDisabled() {
        val engine = SwipeEngine(object : EmissionModel {
            override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions =
                throw IllegalStateException("boom")
        })
        val (x, y, t) = helloTrace()
        assertTrue(engine.decode(x, y, t, x.size, layout, lexicon, 5).isNotEmpty())
        assertFalse(engine.usesNeuralModel)
    }

    @Test
    fun implausibleTimestampsStayBounded() {
        val (x, y, t) = helloTrace()
        // nanoseconds passed as milliseconds
        val ns = DoubleArray(t.size) { t[it] * 1_000_000.0 }
        val (hx, _) = SwipeFeaturizer.resampleTo60Hz(DoubleArray(x.size) { x[it].toDouble() }, DoubleArray(y.size) { y[it].toDouble() }, ns)
        assertEquals(SwipeFeaturizer.MAX_60HZ_SAMPLES, hx.size)
        val huge = DoubleArray(t.size) { if (it == t.size - 1) 1e300 else t[it].toDouble() }
        val f = SwipeFeaturizer.featurize(DoubleArray(x.size) { x[it].toDouble() }, DoubleArray(y.size) { y[it].toDouble() }, huge)
        assertTrue(f.all { it.isFinite() })

        val engine = SwipeEngine.geometricOnly()
        val nsTs = LongArray(t.size) { 1_700_000_000_000_000_000L + t[it] * 1_000_000L }
        engine.decode(x, y, nsTs, x.size, layout, lexicon, 5)
        // IntArray timestamps that would overflow when subtracted as Int
        val ints = IntArray(t.size) { if (it == 0) Int.MIN_VALUE else Int.MAX_VALUE - (t.size - it) }
        engine.decode(x, y, ints, x.size, layout, lexicon, 5)
        // n larger than the timestamp array
        assertTrue(engine.decode(x, y, LongArray(3), x.size, layout, lexicon, 5).isEmpty())
        assertTrue(engine.decode(x, y, IntArray(3), x.size, layout, lexicon, 5).isEmpty())
        // n larger than the coordinate arrays, negative n
        assertTrue(engine.decode(x, y, t, x.size + 10, layout, lexicon, 5).isEmpty())
        assertTrue(engine.decode(x, y, t, -1, layout, lexicon, 5).isEmpty())
        assertEquals(null, engine.lastDecodeError)
    }

    @Test
    fun closedOnnxModelDoesNotReopen() {
        val model = OnnxEmissionModel(SwipeTestData.modelBytes)
        model.ensureLoaded()
        model.close()
        try {
            model.emit(FloatArray(128), layout.padded)
            fail("expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
    }

    @Test
    fun geometricModelValidatesParameters() {
        for (bad in listOf({ GeometricEmissionModel(sigma = 0.0) }, { GeometricEmissionModel(stride = 0) })) {
            try {
                bad()
                fail("expected IllegalArgumentException")
            } catch (_: IllegalArgumentException) {
            }
        }
    }
}
