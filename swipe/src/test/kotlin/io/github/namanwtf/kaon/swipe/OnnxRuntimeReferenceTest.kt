/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.swipe.SwipeTestData.doubles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The swipe encoder's outputs on fixed inputs, as the full ONNX Runtime computes them (Maven Central's library, every
 * operator): the reference that Kaon's own ONNX Runtime, built with the swipe model's operators only
 * (tools/onnxruntime/build.sh), is compared with on every ABI (tools/onnxruntime/reference_check.c, in CI's "ONNX Runtime"
 * workflow) and on the emulator (the app's OnnxRuntimeReferenceDeviceTest).
 *
 * This test runs the model here, with the desktop ONNX Runtime, and fails when its outputs are not the stored ones: a change
 * of the model, or of ONNX Runtime, then needs the reference written again, with
 *   ./gradlew :swipe:test --tests '*OnnxRuntimeReferenceTest*' -Pkaon.writeOrtReference=true
 * and the reduced runtime checked against it (a model that needs an operator tools/onnxruntime/ops.config lacks cannot load
 * there; tools/onnxruntime/check_ops.py names it).
 *
 * The file, [REFERENCE] (little endian): "KAONORT1", the number of cases (u32), and per case its name (u32 length, UTF-8), the
 * number of letters K (u32), frames F and width W = K + 1 (u32 each), the three inputs as the app passes them (features
 * f32[2 * 64], layout_keys f32[64 * 2], layout_mask u8[64]) and the emissions as the app reads them (f32[F * W]: the K letter
 * columns and the blank of each frame of `log_emissions`).
 */
class OnnxRuntimeReferenceTest {

    class Case(val name: String, val features: FloatArray, val layout: SwipeFeaturizer.PaddedLayout, val emissions: Emissions?)

    @Test
    fun theModelGivesTheReferenceOutputs() {
        val write = System.getProperty("kaon.writeOrtReference")
        val cases = inputs()
        OnnxEmissionModel(SwipeTestData.modelBytes).use { model ->
            val computed = cases.map { Case(it.name, it.features, it.layout, model.emit(it.features, it.layout)) }
            if (!write.isNullOrEmpty()) {
                File(write).writeBytes(encode(computed))
                println("wrote ${computed.size} cases to $write")
                return
            }
            val stored = decode(checkNotNull(javaClass.getResourceAsStream("/$REFERENCE")) { "missing $REFERENCE" }.readBytes())
            assertEquals("cases (written again with -Pkaon.writeOrtReference=true?)", stored.map { it.name }, computed.map { it.name })
            for ((s, c) in stored.zip(computed)) {
                assertTrue("${s.name}: other inputs", s.features.contentEquals(c.features) && s.layout.keys.contentEquals(c.layout.keys) &&
                    s.layout.mask.contentEquals(c.layout.mask))
                val diff = maxDifference(s.emissions!!, c.emissions!!)
                assertTrue("${s.name}: the emissions differ from the reference by $diff (more than $TOLERANCE): has the model " +
                    "changed? Write the reference again (see this class) and check the reduced ONNX Runtime", diff <= TOLERANCE)
            }
        }
    }

    @Test
    fun theReferenceCoversTheLayoutsAndStrokes() {
        val stored = decode(checkNotNull(javaClass.getResourceAsStream("/$REFERENCE")) { "missing $REFERENCE" }.readBytes())
        assertTrue(stored.size >= 12)
        assertEquals(setOf(10, 26, 33, 64), stored.map { it.layout.numLetters }.toSet())
    }

    companion object {
        const val REFERENCE = "swipe/ort/encoder_reference.bin"

        /**
         * The largest difference allowed between two runtimes' emissions (log probabilities): the same model on another CPU
         * rounds a little differently (Maven Central's full runtime on arm64, under qemu, is 1.5e-5 from this reference, made on
         * x86_64). A missing or wrong operator is far off, or does not load at all.
         */
        const val TOLERANCE = 1e-4f

        private const val MAGIC = "KAONORT1"

        fun maxDifference(a: Emissions, b: Emissions): Float {
            require(a.frames == b.frames && a.numClasses == b.numClasses) { "shapes ${a.frames}x${a.numClasses}, ${b.frames}x${b.numClasses}" }
            var d = 0f
            for (i in 0 until a.frames * a.numClasses) {
                val x = a.values[i]; val y = b.values[i]
                if (x.isNaN() || y.isNaN()) return Float.POSITIVE_INFINITY
                d = maxOf(d, kotlin.math.abs(x - y))
            }
            return d
        }

        /** The fixed inputs: the golden traces, two people's swipes, a straight line, on layouts of 10, 26, 33 and 64 keys. */
        fun inputs(): List<Case> {
            val out = ArrayList<Case>()
            val golden = SwipeTestData.goldenLayout
            val goldenPadded = SwipeFeaturizer.buildPaddedLayout(golden)
            val traces = ArrayList<Pair<String, FloatArray>>()
            for (c in SwipeTestData.golden["cases"]!!.jsonArray.map { it.jsonObject }) {
                val p = c["points"]!!.jsonObject
                val f = SwipeFeaturizer.featurize(p["x"]!!.jsonArray.doubles(), p["y"]!!.jsonArray.doubles(), p["t"]!!.jsonArray.doubles())
                traces.add(c["name"]!!.jsonPrimitive.content to f)
                out.add(Case("golden-" + c["name"]!!.jsonPrimitive.content, f, goldenPadded, null))
            }
            // people's swipes on the 360 px qwerty grid, in its normalised frame
            val grid = SwipeEngineTest.gridLayout()
            val gridPadded = SwipeFeaturizer.buildPaddedLayout(grid)
            for (line in SwipeTestData.resource("swipes.jsonl").lineSequence().filter { it.isNotBlank() }) {
                val o = Json.parseToJsonElement(line).jsonObject
                val curve = o["curve"]!!.jsonObject
                val x = curve["x"]!!.jsonArray.doubles().map { grid.normalizeX(it.toFloat()).toDouble() }.toDoubleArray()
                val y = curve["y"]!!.jsonArray.doubles().map { grid.normalizeY(it.toFloat()).toDouble() }.toDoubleArray()
                val f = SwipeFeaturizer.featurize(x, y, curve["t"]!!.jsonArray.doubles())
                out.add(Case("person-" + o["word"]!!.jsonPrimitive.content, f, gridPadded, null))
            }
            // a straight line across the middle, 300 ms
            val n = 20
            val line = SwipeFeaturizer.featurize(DoubleArray(n) { 0.05 + 0.9 * it / (n - 1) }, DoubleArray(n) { 0.5 }, DoubleArray(n) { 300.0 * it / (n - 1) })
            out.add(Case("line-qwerty", line, goldenPadded, null))
            // other key counts: the first ten letters, and grids of 33 and 64 keys (Cyrillic, digits), the most the encoder takes
            val ten = SwipeLayout(golden.letters.copyOf(10), golden.centersX.copyOf(10), golden.centersY.copyOf(10))
            val (first, firstFeatures) = traces.first()
            out.add(Case("subset10-$first", firstFeatures, SwipeFeaturizer.buildPaddedLayout(ten), null))
            out.add(Case("line-subset10", line, SwipeFeaturizer.buildPaddedLayout(ten), null))
            for ((count, letters) in listOf(33 to ('а'..'я').joinToString("") + "ё", 64 to ('a'..'z').joinToString("") + ('а'..'я').joinToString("") + "012345")) {
                require(letters.length == count)
                val cols = if (count == 33) 11 else 16
                val rows = (count + cols - 1) / cols
                val layout = SwipeLayout(letters.toCharArray(), FloatArray(count) { (it % cols + 0.5f) / cols }, FloatArray(count) { (it / cols + 0.5f) / rows })
                val padded = SwipeFeaturizer.buildPaddedLayout(layout)
                check(padded.numLetters == count)
                out.add(Case("grid$count-$first", firstFeatures, padded, null))
                out.add(Case("grid$count-line", line, padded, null))
            }
            return out
        }

        fun encode(cases: List<Case>): ByteArray {
            val size = 12 + cases.sumOf { 4 + it.name.toByteArray().size + 12 + 4 * 128 * 2 + 64 + 4 * it.emissions!!.frames * it.emissions.numClasses }
            val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            b.put(MAGIC.toByteArray()).putInt(cases.size)
            for (c in cases) {
                val name = c.name.toByteArray()
                val e = c.emissions!!
                b.putInt(name.size).put(name).putInt(c.layout.numLetters).putInt(e.frames).putInt(e.numClasses)
                c.features.forEach { b.putFloat(it) }
                c.layout.keys.forEach { b.putFloat(it) }
                c.layout.mask.forEach { b.put(if (it) 1 else 0) }
                for (i in 0 until e.frames * e.numClasses) b.putFloat(e.values[i])
            }
            check(!b.hasRemaining())
            return b.array()
        }

        fun decode(bytes: ByteArray): List<Case> {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(8).also { b.get(it) }
            require(String(magic) == MAGIC) { "not a reference file" }
            return List(b.int) {
                val name = String(ByteArray(b.int).also { b.get(it) })
                val k = b.int; val frames = b.int; val width = b.int
                require(width == k + 1) { "$name: width $width for $k letters" }
                val features = FloatArray(2 * SwipeFeaturizer.RESAMPLE_LENGTH) { b.float }
                val keys = FloatArray(2 * SwipeFeaturizer.MAX_KEYS) { b.float }
                val mask = BooleanArray(SwipeFeaturizer.MAX_KEYS) { b.get() != 0.toByte() }
                val e = Emissions(FloatArray(frames * width) { b.float }, frames, width)
                Case(name, features, SwipeFeaturizer.PaddedLayout(keys, mask, k), e)
            }.also { require(!b.hasRemaining()) { "trailing bytes" } }
        }
    }
}
