package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.voice.engine.ModelSource
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Voice typing's native library on a real (emulated) device, inside the keyboard app: it loads (the ABI, the 16 KB page
 * alignment, the C++ runtime and every symbol the JNI layer needs are there) and its entry points fail safely on input that is
 * not a model. Runs on every emulator of the E2E workflow, including the one with 16 KB memory pages. No model, no network.
 */
@RunWith(AndroidJUnit4::class)
class NativeVoiceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theLibraryLoadsAndAnEmptyPathIsRefusedWithoutACrash() {
        // the first use loads libkaonwhisper.so (System.loadLibrary in WhisperNative) and calls initFromFile("")
        assertNull(WhisperContext.load(ModelSource.File("")))
        assertNull(WhisperContext.load(ModelSource.File(""), flashAttention = true))
        assertNull(SileroVad.load(ModelSource.File("")))
    }

    @Test
    fun aMissingFileAndAFileThatIsNotAModelAreRefusedWithoutACrash() {
        val missing = File(context.cacheDir, "no-such-model.bin").apply { delete() }
        assertNull(WhisperContext.load(ModelSource.File(missing.path)))
        val junk = File(context.cacheDir, "not-a-model.bin")
        try {
            junk.writeBytes(ByteArray(4096) { (it * 31).toByte() })
            assertNull("whisper.cpp rejects a file without its magic number", WhisperContext.load(ModelSource.File(junk.path)))
            assertNull(SileroVad.load(ModelSource.File(junk.path)))
        } finally {
            junk.delete()
        }
        assertTrue("the process is still alive and the library still answers", WhisperContext.load(ModelSource.File("")) == null)
    }
}
