package io.github.namanwtf.kaon.voice

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Binder
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.Transcription
import io.github.namanwtf.kaon.voice.service.VoiceService
import io.github.namanwtf.kaon.voice.session.AudioSource
import io.github.namanwtf.kaon.voice.session.DictationSession
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voice.text.DictationTextCleaner
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol as P
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The service's security and lifecycle rules, with a real [DictationSession] on fake audio and a fake model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: VoiceService

    private val keyboard = 10_001
    private val secondKeyboard = 10_002
    private val stranger = 10_003
    /** Signed with the add-on's key, but not the keyboard (another app of the same developer, or a leaked key). */
    private val sameKeyOtherApp = 10_004
    /** Owns the keyboard package name but is signed with another key (a spoofed or re-signed keyboard). */
    private val wrongKeyKeyboard = 10_005
    /** A shared uid: the keyboard plus another package, signed with the add-on's key. */
    private val sharedUidKeyboard = 10_006
    /** A shared uid that includes the keyboard package but is signed with another key. */
    private val sharedUidWrongKey = 10_007
    private val trustedUids = setOf(keyboard, secondKeyboard, sameKeyOtherApp, sharedUidKeyboard)
    private val packages = mapOf(
        keyboard to arrayOf("io.github.namanwtf.kaon"),
        secondKeyboard to arrayOf("io.github.namanwtf.kaon.debug"),
        stranger to arrayOf("com.example.stranger"),
        sameKeyOtherApp to arrayOf("com.example.samekey"),
        wrongKeyKeyboard to arrayOf("io.github.namanwtf.kaon"),
        sharedUidKeyboard to arrayOf("com.example.sibling", "io.github.namanwtf.kaon"),
        sharedUidWrongKey to arrayOf("com.example.sibling", "io.github.namanwtf.kaon"),
    )

    /** Blocks in read() until abort() or stop(), like a quiet microphone. */
    private class QuietMic : AudioSource {
        private val unblock = CountDownLatch(1)
        @Volatile var aborted = false
        @Volatile var released = false
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int { unblock.await(); return 0 }
        override fun abort() { aborted = true; unblock.countDown() }
        override fun stop() { released = true; unblock.countDown() }
    }

    private class Model : Recognizer {
        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int) =
            Transcription("", language)
        override fun cancel() {}
        override fun abort(ticket: Int) {}
        override fun close() {}
    }

    private val mics = CopyOnWriteArrayList<QuietMic>()
    private val configs = CopyOnWriteArrayList<SessionConfig>()
    private var haveModel = true

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        service = Robolectric.setupService(VoiceService::class.java)
        service.trust = { it in trustedUids }
        service.packagesOf = { packages[it] }
        service.sessionFactory = { _, config, listener ->
            if (!haveModel) null else {
                configs += config
                val mic = QuietMic().also { mics += it }
                DictationSession(config, mic, EnergyVad(512), { Model() }, DictationTextCleaner { raw, _ -> raw }, listener)
            }
        }
    }

    @After fun tearDown() {
        mics.forEach { it.abort() }
    }

    /** A client: a reply messenger plus the events it received. */
    private class Client {
        val events = CopyOnWriteArrayList<Message>()
        val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> events += Message.obtain(m); true })
        fun whats() = events.map { it.what }
        fun errors() = events.filter { it.what == P.EVT_ERROR }.map { VoiceError.fromCode(it.data.getInt(P.KEY_ERROR)) }
        fun endReasons() = events.filter { it.what == P.EVT_ENDED }.map { EndReason.fromCode(it.data.getInt(P.KEY_REASON)) }
    }

    /** A reply target whose process is gone: every send throws DeadObjectException. */
    private fun deadMessenger() = Messenger(object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = throw DeadObjectException()
    })

    private fun msg(uid: Int, what: Int, replyTo: Messenger?, options: DictationOptions? = null): Message =
        Message.obtain(null, what).also {
            it.sendingUid = uid
            it.replyTo = replyTo
            if (options != null) it.data = options.toBundle()
        }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            if (cond()) return
            Thread.sleep(10)
        }
        idle()
        assertTrue(cond(), "timed out waiting for: $what")
    }

    private fun startOk(c: Client, uid: Int = keyboard, options: DictationOptions = DictationOptions()) {
        service.handle(msg(uid, P.MSG_START, c.messenger, options))
        waitFor("ready") { P.EVT_READY in c.whats() }
    }

    // --- trust -----------------------------------------------------------------------------------------

    @Test fun untrustedCallersGetNoReplyAndNoSession() {
        val c = Client()
        service.handle(msg(stranger, P.MSG_START, c.messenger, DictationOptions()))
        service.handle(msg(stranger, P.MSG_QUERY_STATUS, c.messenger))
        service.handle(msg(stranger, P.MSG_STOP, c.messenger))
        idle()
        assertTrue(c.events.isEmpty(), "an untrusted caller must not even be answered: ${c.whats()}")
        assertTrue(mics.isEmpty(), "no session may be created for an untrusted caller")
    }

    @Test fun anAppSignedWithTheSameKeyThatIsNotTheKeyboardIsIgnored() {
        val c = Client()
        service.handle(msg(sameKeyOtherApp, P.MSG_START, c.messenger, DictationOptions()))
        service.handle(msg(sameKeyOtherApp, P.MSG_QUERY_STATUS, c.messenger))
        idle()
        assertTrue(c.events.isEmpty(), "only the keyboard is served: ${c.whats()}")
        assertTrue(mics.isEmpty())
    }

    @Test fun aUidThatOwnsTheKeyboardPackageButIsNotSignedLikeTheAddonIsIgnored() {
        val c = Client()
        service.handle(msg(wrongKeyKeyboard, P.MSG_START, c.messenger, DictationOptions()))
        service.handle(msg(wrongKeyKeyboard, P.MSG_QUERY_STATUS, c.messenger))
        idle()
        assertTrue(c.events.isEmpty(), "the package name alone proves nothing, the signature must match: ${c.whats()}")
        assertTrue(mics.isEmpty())
    }

    @Test fun aSharedUidThatIncludesTheKeyboardIsServedWhenSignedLikeTheAddon() {
        val c = Client()
        startOk(c, uid = sharedUidKeyboard)
        assertTrue(P.EVT_READY in c.whats())
    }

    @Test fun aSharedUidThatIncludesTheKeyboardIsIgnoredWhenNotSignedLikeTheAddon() {
        val c = Client()
        service.handle(msg(sharedUidWrongKey, P.MSG_QUERY_STATUS, c.messenger))
        idle()
        assertTrue(c.events.isEmpty())
    }

    @Test fun aUidWithoutKnownPackagesIsIgnored() {
        val c = Client()
        service.packagesOf = { null }
        service.handle(msg(keyboard, P.MSG_QUERY_STATUS, c.messenger))
        idle()
        assertTrue(c.events.isEmpty())
    }

    @Test fun theDebugKeyboardIsServedToo() {
        val c = Client()
        startOk(c, uid = secondKeyboard)
        assertTrue(P.EVT_READY in c.whats())
    }

    @Test fun aFloodFromAStrangerCostsOneCheckNotOnePerMessage() {
        val c = Client()
        repeat(500) { service.handle(msg(stranger, P.MSG_QUERY_STATUS, c.messenger)) }
        idle()
        assertEquals(1, service.checks, "the verdict is cached per uid")
        assertTrue(c.events.isEmpty())
    }

    @Test fun theKeyboardsVerdictIsCachedToo() {
        val c = Client()
        startOk(c)
        repeat(50) { service.handle(msg(keyboard, P.MSG_QUERY_STATUS, c.messenger)) }
        idle()
        assertEquals(1, service.checks)
    }

    @Test fun theVerdictsAreForgottenWhenTheLastClientUnbinds() {
        val c = Client()
        service.handle(msg(stranger, P.MSG_QUERY_STATUS, c.messenger))
        service.onUnbind(Intent())
        service.handle(msg(stranger, P.MSG_QUERY_STATUS, c.messenger))
        assertEquals(2, service.checks)
    }

    @Test fun aFloodOfDistinctUidsDoesNotGrowTheCacheWithoutBound() {
        val c = Client()
        repeat(1000) { service.handle(msg(20_000 + it, P.MSG_QUERY_STATUS, c.messenger)) }
        assertEquals(1000, service.checks)
        assertTrue(service.cachedVerdicts <= 64, "cache size ${service.cachedVerdicts}")
        assertTrue(c.events.isEmpty())
    }

    @Test fun anUntrustedCallerThatSendsAndDiesCannotDisturbTheKeyboardsSession() {
        val kb = Client()
        startOk(kb)
        service.handle(msg(stranger, P.MSG_START, deadMessenger(), DictationOptions()))
        service.handle(msg(stranger, P.MSG_CANCEL, deadMessenger()))
        service.handle(msg(stranger, P.MSG_QUERY_STATUS, deadMessenger()))
        idle()
        assertFalse(mics.single().aborted, "the keyboard's microphone must keep running")
        assertTrue(kb.endReasons().isEmpty())
    }

    @Test fun aTrustedSecondCallerWithADeadReplyTargetDoesNotCancelTheRunningSession() {
        val kb = Client()
        startOk(kb)
        service.handle(msg(secondKeyboard, P.MSG_START, deadMessenger(), DictationOptions()))
        idle()
        assertFalse(mics.single().aborted)
    }

    // --- reject paths ----------------------------------------------------------------------------------

    @Test fun aSecondDictationIsRefusedAsBusyAndOnlyTheSecondCallerHearsIt() {
        val first = Client()
        val second = Client()
        startOk(first)
        service.handle(msg(secondKeyboard, P.MSG_START, second.messenger, DictationOptions()))
        idle()
        assertEquals(listOf(VoiceError.BUSY), second.errors())
        assertEquals(listOf(EndReason.ERROR), second.endReasons())
        assertTrue(first.errors().isEmpty())
        assertEquals(1, mics.size)
        assertFalse(mics.single().aborted)
    }

    @Test fun missingMicrophonePermissionIsReportedWithoutCreatingASession() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val c = Client()
        service.handle(msg(keyboard, P.MSG_START, c.messenger, DictationOptions()))
        idle()
        assertEquals(listOf(VoiceError.MIC_PERMISSION), c.errors())
        assertTrue(mics.isEmpty())
    }

    @Test fun noModelIsReported() {
        haveModel = false
        val c = Client()
        service.handle(msg(keyboard, P.MSG_START, c.messenger, DictationOptions()))
        idle()
        assertEquals(listOf(VoiceError.NO_MODEL), c.errors())
        assertEquals(listOf(EndReason.ERROR), c.endReasons())
    }

    @Test fun aFactoryThatThrowsIsReportedAsAnInternalError() {
        service.sessionFactory = { _, _, _ -> throw IllegalStateException("native library missing") }
        val c = Client()
        service.handle(msg(keyboard, P.MSG_START, c.messenger, DictationOptions()))
        idle()
        assertEquals(listOf(VoiceError.INTERNAL), c.errors())
        assertEquals(listOf(EndReason.ERROR), c.endReasons())
        // and the slot is not stuck
        service.sessionFactory = { _, config, listener ->
            DictationSession(config, QuietMic().also { mics += it }, EnergyVad(512), { Model() }, DictationTextCleaner { raw, _ -> raw }, listener)
        }
        startOk(Client())
    }

    @Test fun anUnknownProtocolVersionIsRefused() {
        val c = Client()
        val m = msg(keyboard, P.MSG_START, c.messenger, DictationOptions())
        m.data.putInt(P.KEY_VERSION, P.VERSION + 1)
        service.handle(m)
        idle()
        assertEquals(listOf(VoiceError.VERSION_MISMATCH), c.errors())
        assertTrue(mics.isEmpty())
    }

    @Test fun optionsAreSanitised() {
        val c = Client()
        startOk(c, options = DictationOptions(language = "../../x", maxSeconds = 100_000, threads = 99, prompt = "  "))
        val cfg = configs.single()
        assertEquals(P.LANGUAGE_AUTO, cfg.language)
        assertEquals(300, cfg.maxSeconds)
        assertEquals(8, cfg.threads)
        assertNull(cfg.prompt)
        assertEquals(true, cfg.quietSpeech, "the add-on hears quieter speech by default")
        assertNull(cfg.textLanguage, "no text language unless the keyboard sends one")
    }

    @Test fun theKeyboardsQuietSpeechChoiceReachesTheSession() {
        val c = Client()
        startOk(c, options = DictationOptions(quietSpeech = false))
        assertEquals(false, configs.single().quietSpeech)
    }

    @Test fun theKeyboardsTextLanguageReachesTheSessionAndIsSanitised() {
        val c = Client()
        startOk(c, options = DictationOptions(language = "en", textLanguage = "hinglish"))
        assertEquals("hinglish", configs.single().textLanguage)
        assertEquals("en", configs.single().language)
    }

    @Test fun aBadTextLanguageIsDropped() {
        startOk(Client(), options = DictationOptions(textLanguage = "../../x"))
        assertNull(configs.single().textLanguage)
    }

    // --- cancel / stop ---------------------------------------------------------------------------------

    @Test fun cancelFromTheStartingClientEndsTheSessionAndReleasesTheMicrophone() {
        val c = Client()
        startOk(c)
        service.handle(msg(keyboard, P.MSG_CANCEL, c.messenger))
        waitFor("ended") { c.endReasons().isNotEmpty() }
        assertEquals(listOf(EndReason.CANCELLED), c.endReasons())
        assertTrue(mics.single().aborted)
        assertTrue(mics.single().released)
    }

    @Test fun cancelFromASecondKeyboardOrAnotherReplyTargetIsIgnored() {
        val c = Client()
        startOk(c)
        service.handle(msg(secondKeyboard, P.MSG_CANCEL, c.messenger)) // right target, wrong uid
        service.handle(msg(keyboard, P.MSG_CANCEL, Client().messenger)) // right uid, wrong target
        service.handle(msg(keyboard, P.MSG_CANCEL, null))
        idle()
        assertFalse(mics.single().aborted)
        assertTrue(c.endReasons().isEmpty())
    }

    @Test fun theSlotIsFreedWhenTheSessionEndsSoARestartIsNotBusy() {
        val c = Client()
        startOk(c)
        service.handle(msg(keyboard, P.MSG_CANCEL, c.messenger))
        waitFor("ended") { c.endReasons().isNotEmpty() }
        idle()
        val again = Client()
        startOk(again)
        assertTrue(again.errors().isEmpty())
        assertEquals(2, mics.size)
    }

    @Test fun whenTheLastClientUnbindsTheSessionIsCancelled() {
        val c = Client()
        startOk(c)
        service.onUnbind(Intent())
        waitFor("ended") { c.endReasons().isNotEmpty() }
        assertTrue(mics.single().aborted)
    }

    @Test fun aSessionWhoseOwnClientIsGoneCancelsItself() {
        service.handle(msg(keyboard, P.MSG_START, deadMessenger(), DictationOptions()))
        waitFor("session cancelled after the first failed reply") { mics.isNotEmpty() && mics.single().aborted }
        waitFor("microphone released") { mics.single().released }
    }
}
