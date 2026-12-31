package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.swipe.OnnxEmissionModel
import io.github.namanwtf.kaon.swipe.SwipeFeaturizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * The swipe encoder on the ONNX Runtime the APK carries (Kaon's, with the swipe model's operators only: tools/onnxruntime),
 * through the Java API and JNI library of Maven Central's onnxruntime-android, exactly as the keyboard runs it
 * ([OnnxEmissionModel]): the model loads (every operator it needs, after the graph optimisations, has its kernel) and its
 * outputs on the fixed inputs of the stored reference are those of the full ONNX Runtime
 * (swipe/src/test/resources/swipe/ort/encoder_reference.bin, written by the :swipe module's OnnxRuntimeReferenceTest, whose
 * comment describes the file). Runs on every emulator of the E2E workflow (x86_64), the 16 KB page one included. A model change
 * that needs an operator the runtime lacks fails here, loudly, instead of falling back to the geometric model on phones.
 */
@RunWith(AndroidJUnit4::class)
class OnnxRuntimeReferenceDeviceTest {

    private class Case(val name: String, val features: FloatArray, val layout: SwipeFeaturizer.PaddedLayout, val frames: Int, val width: Int, val emissions: FloatArray)

    private fun reference(): List<Case> {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("encoder_reference.bin").use { it.readBytes() }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(8).also { b.get(it) }
        assertEquals("KAONORT1", String(magic))
        return List(b.int) {
            val name = String(ByteArray(b.int).also { b.get(it) })
            val k = b.int; val frames = b.int; val width = b.int
            val features = FloatArray(2 * SwipeFeaturizer.RESAMPLE_LENGTH) { b.float }
            val keys = FloatArray(2 * SwipeFeaturizer.MAX_KEYS) { b.float }
            val mask = BooleanArray(SwipeFeaturizer.MAX_KEYS) { b.get() != 0.toByte() }
            Case(name, features, SwipeFeaturizer.PaddedLayout(keys, mask, k), frames, width, FloatArray(frames * width) { b.float })
        }.also { assertTrue("the file has bytes after its last case", !b.hasRemaining()) }
    }

    @Test
    fun theSwipeModelGivesTheFullRuntimesOutputs() {
        val cases = reference()
        assertTrue(cases.size >= 12)
        val model = OnnxEmissionModel(checkNotNull(OnnxEmissionModel.bundledModelBytes()) { "the bundled swipe model is missing" })
        model.use {
            // the session is created here: a kernel missing for an operator of the optimised graph throws
            it.ensureLoaded()
            var worst = 0f
            for (c in cases) {
                val e = it.emit(c.features, c.layout)
                assertEquals("${c.name}: frames", c.frames, e.frames)
                assertEquals("${c.name}: width", c.width, e.numClasses)
                var d = 0f
                for (i in 0 until c.frames * c.width) {
                    val x = e.values[i]
                    d = if (x.isNaN()) Float.POSITIVE_INFINITY else maxOf(d, abs(x - c.emissions[i]))
                }
                assertTrue("${c.name}: the emissions differ from the full runtime's by $d (more than $TOLERANCE)", d <= TOLERANCE)
                worst = maxOf(worst, d)
            }
            android.util.Log.i("KaonOnnxRuntime", "${cases.size} cases, largest difference $worst from the full runtime")
        }
    }

    private companion object {
        /** OnnxRuntimeReferenceTest.TOLERANCE (the :swipe module's test, not on this classpath). */
        const val TOLERANCE = 1e-4f
    }
}
