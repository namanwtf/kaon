/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.swipe.SwipeTestData.doubles
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parity with the reference featurizer and beam decoder, using the golden fixture
 * `swipe/ctc_golden.json` (frozen outputs of the reference implementation).
 */
class SwipeGoldenParityTest {

    private val cases = SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }

    private fun points(c: JsonObject): Triple<DoubleArray, DoubleArray, DoubleArray> {
        val p = c["points"]!!.jsonObject
        return Triple(p["x"]!!.jsonArray.doubles(), p["y"]!!.jsonArray.doubles(), p["t"]!!.jsonArray.doubles())
    }

    @Test
    fun featurizerIsBitIdenticalToReference() {
        var checked = 0
        // every case carries points + features, featurize and beam cases alike
        for (c in cases) {
            val name = c["name"]!!.jsonPrimitive.content
            val (x, y, t) = points(c)
            val out = SwipeFeaturizer.featurize(x, y, t)
            val expected = c["features"]!!.jsonArray.doubles()
            assertEquals("$name: length", expected.size, out.size)
            for (k in out.indices) {
                // stored value is a float32 widened to double, so this is an exact comparison
                assertEquals("$name: feature[$k]", expected[k].toFloat(), out[k], 0f)
            }
            checked++
        }
        assertTrue(checked >= 6)
    }

    @Test
    fun beamMatchesReferenceTopK() {
        var checked = 0
        for (c in cases) {
            if (c["kind"]!!.jsonPrimitive.content != "beam") continue
            val name = c["name"]!!.jsonPrimitive.content
            val alphabet = c["alphabet"]!!.jsonPrimitive.content.toCharArray()
            val frames = c["frames"]!!.jsonPrimitive.int
            val numClasses = c["numClasses"]!!.jsonPrimitive.int
            val rows = c["emissions"]!!.jsonArray
            val values = FloatArray(frames * numClasses)
            for (f in 0 until frames) {
                val row = rows[f].jsonArray
                for (k in 0 until numClasses) values[f * numClasses + k] = row[k].jsonPrimitive.double.toFloat()
            }
            val lexicon = SwipeLexiconBuilder.build(
                alphabet,
                c["lexicon"]!!.jsonArray.map { e -> e.jsonArray.let { it[0].jsonPrimitive.content to it[1].jsonPrimitive.double.toInt() } },
            )
            val p = c["params"]!!.jsonObject
            val params = SwipeScoringParams(
                gamma = p["gamma"]!!.jsonPrimitive.double,
                lambda = p["lambda"]!!.jsonPrimitive.double,
                beta = p["beta"]!!.jsonPrimitive.double,
                gammaPrune = p["gammaPrune"]!!.jsonPrimitive.double,
                betaPrune = p["betaPrune"]!!.jsonPrimitive.double,
                beamWidth = p["beamWidth"]!!.jsonPrimitive.int,
            )
            val topK = p["topK"]!!.jsonPrimitive.int
            val got = SwipeBeamDecoder(params).decode(Emissions(values, frames, numClasses), lexicon, topK)
            val expected = c["topk"]!!.jsonArray.map { it.jsonArray }
            assertEquals("$name: words", expected.map { it[0].jsonPrimitive.content }, got.map { it.surface })
            for (k in got.indices) {
                assertEquals("$name: score[$k]", expected[k][1].jsonPrimitive.double, got[k].score, 1e-4)
            }
            checked++
        }
        assertTrue(checked >= 4)
    }
}
