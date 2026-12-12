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
        assertTrue(TranslationModels.supported(28, true, listOf("arm64-v8a")))
        assertTrue(TranslationModels.supported(34, true, listOf("x86_64", "arm64-v8a")))
        assertTrue(!TranslationModels.supported(27, true, listOf("arm64-v8a")), "Android 8")
        assertTrue(!TranslationModels.supported(34, false, listOf("arm64-v8a")), "the 32-bit APK")
        assertTrue(!TranslationModels.supported(34, true, emptyList()), "a 32-bit phone")
        val gb = 1024L * 1024 * 1024
        assertTrue(TranslationModels.lowMemory(true, 8 * gb), "Android's low-RAM flag")
        assertTrue(TranslationModels.lowMemory(false, 2 * gb), "2 GB in all")
        assertTrue(!TranslationModels.lowMemory(false, 3 * gb))
        assertTrue(!TranslationModels.lowMemory(false, 0), "unknown: not counted as low")
    }
}
