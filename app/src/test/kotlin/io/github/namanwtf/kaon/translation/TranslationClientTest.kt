package io.github.namanwtf.kaon.translation

import android.app.Application
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The keyboard's side of the translation service: when the service's process dies, nothing keeps it running. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationClientTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val component = ComponentName(app, TranslationService::class.java)
    private val received = ArrayList<Int>()
    private val service = Messenger(Handler(Looper.getMainLooper()) { msg -> received += msg.data.getInt(TranslationProtocol.KEY_ID); true })
    private val answers = ArrayList<TranslationProtocol.Answer>()

    private fun client(): TranslationClient {
        shadowOf(app).setComponentNameAndServiceForBindService(component, service.binder)
        return TranslationClient(app) { answers += it }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun aDeadServiceIsUnboundAtOnceSoItsProcessIsNotStartedAgainAndTheNextRequestBindsAnew() {
        val c = client()
        val first = c.translate("hello", "en", "hi")
        idle()
        assertEquals(1, shadowOf(app).boundServiceConnections.size, "bound on the first request")
        assertEquals(listOf(first), received, "and the request reached the service")
        val connection = shadowOf(app).boundServiceConnections.single()
        // the :translate process crashes, or the low-memory killer ends it
        connection.onServiceDisconnected(component)
        idle()
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty(), "unbound: Android must not restart an empty process for it")
        assertTrue(connection in shadowOf(app).unboundServiceConnections)
        assertEquals(listOf(first), answers.map { it.id })
        assertEquals(TranslationProtocol.Kind.FAILED, answers.single().kind, "the waiting request is answered, not left waiting")
        // the next translation binds again
        val second = c.translate("hello again", "en", "hi")
        idle()
        assertEquals(1, shadowOf(app).boundServiceConnections.size)
        assertEquals(listOf(first, second), received)
        c.release()
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty())
    }

    @Test
    fun theServiceIsLetGoAMinuteAfterTheLastAnswer() {
        val c = client()
        c.translate("hello", "en", "hi")
        idle()
        c.cancel()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TranslationClient.IDLE_MS - 1))
        assertEquals(1, shadowOf(app).boundServiceConnections.size, "still bound just before the minute")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2))
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty(), "unbound after it")
    }

    @Test
    fun whichPhonesRunTheEngineAndWhichAreShortOfMemory() {
        assertTrue(TranslationModels.supported(28, true, "arm64-v8a"))
        assertTrue(TranslationModels.supported(34, true, "x86_64"))
        assertTrue(!TranslationModels.supported(27, true, "arm64-v8a"), "Android 8")
        assertTrue(!TranslationModels.supported(34, false, "arm64-v8a"), "the 32-bit APK")
        assertTrue(!TranslationModels.supported(34, true, null), "a 32-bit phone")
        assertTrue(!TranslationModels.supported(34, true, "armeabi-v7a"), "installed as 32-bit ARM")
        // the ABI is the app's own (where Android put its native code), not the phone's first: an x86-64 machine running ARM
        // apps through a translation layer, with Kaon installed as arm64-v8a, loads the arm64-v8a engine
        assertEquals("arm64-v8a", TranslationModels.processAbi("/data/app/~~x/io.github.namanwtf.kaon-y/lib/arm64", listOf("x86_64", "arm64-v8a")))
        assertEquals("x86_64", TranslationModels.processAbi("/data/app/~~x/io.github.namanwtf.kaon-y/lib/x86_64", listOf("x86_64")))
        assertEquals("armeabi-v7a", TranslationModels.processAbi("/data/app/k/lib/arm", listOf("arm64-v8a")))
        assertEquals(null, TranslationModels.processAbi("/data/app/k/lib/mips64", listOf("arm64-v8a")))
        assertEquals("x86_64", TranslationModels.processAbi(null, listOf("x86_64", "arm64-v8a")), "no installed app (a test): the phone's")
        val gb = 1024L * 1024 * 1024
        assertTrue(TranslationModels.lowMemory(true, 8 * gb), "Android's low-RAM flag")
        assertTrue(TranslationModels.lowMemory(false, 2 * gb), "2 GB in all")
        assertTrue(!TranslationModels.lowMemory(false, 3 * gb))
        assertTrue(!TranslationModels.lowMemory(false, 0), "unknown: not counted as low")
    }
}
