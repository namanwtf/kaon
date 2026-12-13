package io.github.namanwtf.kaon.e2e

import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translateengine.BergamotEngine
import io.github.namanwtf.kaon.translation.TranslationClient
import io.github.namanwtf.kaon.translation.TranslationModels
import io.github.namanwtf.kaon.translation.TranslationProtocol
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The translation engine as the app gets it since it left the APK (docs/TRANSLATE.md, "The engine is a download"): the pinned
 * x86_64 `libkaontranslate.so` that E2E's engine job built, put where a download puts it (the app's private no-backup folder,
 * `translate/engine/`, with its pin note, read-only), checked against the pin compiled into the app and loaded from there with
 * System.load. Run on API 34, API 36 and API 36 with 16 KB pages: proof that Android lets an app map code from its own data
 * folder (SELinux lets untrusted_app map app_data_file executable; only running such a file as a program is refused) and that
 * the library's 16 KB alignment holds. With the English to Hindi model there too, a sentence goes through the app's
 * TranslationService in its own process, exactly as the keyboard's Translate bar sends it.
 *
 * The files come in the test APK's assets (app/build.gradle.kts, translateFilesForDeviceTests), never the app's. Without the
 * engine the test is skipped, unless the instrumentation argument kaonEngine=true (E2E) makes that a failure.
 */
@RunWith(AndroidJUnit4::class)
class TranslationEngineDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val testAssets = instrumentation.context.assets
    private val required = InstrumentationRegistry.getArguments().getString("kaonEngine") == "true"

    private fun engineAsset(): ByteArray? = try {
        testAssets.open("translate-engine/libkaontranslate-x86_64.so").use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    private fun install(store: EngineStore, bytes: ByteArray) {
        store.remove()
        store.dir.mkdirs()
        store.file!!.writeBytes(bytes)
        File(store.dir, store.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(store.pin!!.sha256)
        assertTrue(store.file!!.setReadOnly())
    }

    private fun readyEngine(): File {
        val bytes = engineAsset()
        if (required) assertNotNull("the engine job's library must be in the test APK (kaonEngine=true)", bytes)
        assumeTrue("no translation engine in the test APK (tools/translate/build_engine.sh x86_64)", bytes != null)
        assumeTrue("the emulators are x86_64", TranslationModels.engineAbi() == "x86_64")
        val store = TranslationModels.engine(context)
        assertEquals("the app pins the x86_64 engine", "libkaontranslate-x86_64.so", store.pin?.name)
        install(store, bytes!!)
        assertTrue(store.installed())
        val verified = store.verifiedFile()
        assertNotNull("the library built in CI is byte for byte the pinned one", verified)
        return verified!!
    }

    @After
    fun cleanUp() {
        TranslationModels.engine(context).let { it.dir.walkBottomUp().forEach { f -> f.setWritable(true) }; it.remove() }
        TranslationModels.store(context).remove("hi")
        TranslationModels.changed()
    }

    @Test
    fun theDownloadedEngineLoadsFromTheAppsPrivateFolder() {
        val lib = readyEngine()
        val pageSize = Os.sysconf(OsConstants._SC_PAGESIZE)
        Log.i(TAG, "API ${Build.VERSION.SDK_INT}, page size $pageSize: loading ${lib.absolutePath} (${lib.length()} bytes)")
        assertTrue("in the app's own data folder: ${lib.absolutePath}", lib.absolutePath.contains("/${context.packageName}/no_backup/translate/engine/"))
        val engine = BergamotEngine(TranslationModels.store(context), libraryPath = lib.absolutePath)
        assertTrue("System.load of the verified file in the app's data folder", engine.available())
        Log.i(TAG, "loaded on API ${Build.VERSION.SDK_INT} with $pageSize-byte pages")
        engine.close()
    }

    @Test
    fun aChangedByteIsRefusedBeforeAnythingLoadsIt() {
        val bytes = engineAsset()
        assumeTrue(bytes != null && TranslationModels.engineAbi() == "x86_64")
        val pin = TranslationModels.engine(context).pin!!
        val tampered = EngineStore(File(context.cacheDir, "engine-tampered"), pin)
        install(tampered, bytes!!.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() })
        assertTrue("same size, same note", tampered.installed())
        assertNull("the full hash refuses it", tampered.verifiedFile())
        tampered.dir.walkBottomUp().forEach { it.setWritable(true) }
        tampered.root.deleteRecursively()
        assertFalse(tampered.root.exists())
    }

    @Test
    fun aSentenceIsTranslatedByTheServiceWithTheDownloadedEngine() {
        readyEngine()
        val names = testAssets.list("translate-models/en-hi").orEmpty()
        assumeTrue("no English to Hindi model in the test APK (tools/translate/fetch_test_model.sh)", names.isNotEmpty())
        val store = TranslationModels.store(context)
        val dir = store.dir(Direction("en", "hi")).apply { mkdirs() }
        for (n in names) testAssets.open("translate-models/en-hi/$n").use { input -> File(dir, n).outputStream().use { input.copyTo(it) } }
        assertTrue(store.installed(Direction("en", "hi")))
        TranslationModels.changed()

        val done = CountDownLatch(1)
        var answer: TranslationProtocol.Answer? = null
        lateinit var client: TranslationClient
        instrumentation.runOnMainSync {
            client = TranslationClient(context) { a -> answer = a; done.countDown() }
            client.translate("Thank you for your help.", "en", "hi")
        }
        assertTrue("an answer within two minutes", done.await(120, TimeUnit.SECONDS))
        instrumentation.runOnMainSync { client.release() }
        val a = answer!!
        Log.i(TAG, "TranslationService on API ${Build.VERSION.SDK_INT}: ${a.kind} in ${a.millis} ms: ${a.text}")
        assertEquals(TranslationProtocol.Kind.DONE, a.kind)
        assertTrue(a.text, a.text.any { it in 'ऀ'..'ॿ' })
    }

    private companion object {
        const val TAG = "KaonEngine"
    }
}
