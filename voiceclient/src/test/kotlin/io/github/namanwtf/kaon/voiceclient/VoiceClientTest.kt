package io.github.namanwtf.kaon.voiceclient

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceClientTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val keyboardSignature = "aa11bb22"

    @Before fun installKeyboard() {
        install(app.packageName, keyboardSignature)
    }

    private fun install(pkg: String, signature: String, readsTextLanguage: Boolean? = null) {
        val appInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = appInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(signature))
            // the add-on's service, with the capability <meta-data> of the add-ons that read the text language
            services = arrayOf(ServiceInfo().apply {
                name = VoiceProtocol.SERVICE_CLASS
                packageName = pkg
                applicationInfo = appInfo
                if (readsTextLanguage != null) metaData = Bundle().apply { putBoolean(VoiceProtocol.META_TEXT_LANGUAGE, readsTextLanguage) }
            })
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private class Events : VoiceClient.Callback {
        val log = mutableListOf<String>()
        override fun onReady() { log += "ready" }
        override fun onSpeechStarted() { log += "speech" }
        override fun onPartial(text: String) { log += "partial:$text" }
        override fun onFinal(text: String, language: String?, utterance: Int) { log += "final:$text:$language:$utterance" }
        override fun onLevel(level: Float) { log += "level:$level" }
        override fun onError(error: VoiceError, message: String?) { log += "error:$error" }
        override fun onEnded(reason: EndReason) { log += "ended:$reason" }
    }

    /** A stand-in for the add-on's VoiceService: records what it receives and plays a scripted answer. */
    private class FakeService(private val script: (Message, Messenger) -> Unit) {
        val received = mutableListOf<Int>()
        var startBundle: Bundle? = null
        val binder = Messenger(Handler(Looper.getMainLooper()) { msg ->
            received += msg.what
            if (msg.what == VoiceProtocol.MSG_START) startBundle = Bundle(msg.data)
            msg.replyTo?.let { script(msg, it) }
            true
        }).binder
    }

    private fun send(to: Messenger, what: Int, fill: Bundle.() -> Unit = {}) {
        val m = Message.obtain(null, what)
        m.data = Bundle().apply(fill)
        to.send(m)
    }

    private fun bindFake(pkg: String, service: FakeService) {
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(pkg, VoiceProtocol.SERVICE_CLASS), service.binder)
    }

    @Test fun notInstalledMeansUnavailableAndStartReportsIt() {
        val client = VoiceClient(app)
        assertEquals(VoiceClient.Availability.NOT_INSTALLED, client.availability())
        assertFalse(client.isAvailable())
        val ev = Events()
        assertFalse(client.start(DictationOptions(), ev))
        idle()
        assertEquals(listOf("error:ADDON_MISSING", "ended:ERROR"), ev.log)
        assertFalse(client.isActive)
    }

    @Test fun addonSignedWithAnotherCertificateIsNotTrusted() {
        install(VoiceProtocol.ADDON_PACKAGE, "cc33dd44")
        val client = VoiceClient(app)
        assertEquals(VoiceClient.Availability.SIGNATURE_MISMATCH, client.availability())
        assertNull(client.resolvePackage())
        val ev = Events()
        assertFalse(client.start(DictationOptions(), ev))
        idle()
        assertEquals(listOf("error:ADDON_UNTRUSTED", "ended:ERROR"), ev.log)
    }

    @Test fun addonWithTheSameCertificateIsAvailable() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val client = VoiceClient(app)
        assertTrue(client.isAvailable())
        assertEquals(VoiceProtocol.ADDON_PACKAGE, client.resolvePackage())
    }

    @Test fun debugAddonIsFoundToo() {
        install(VoiceProtocol.ADDON_DEBUG_PACKAGE, keyboardSignature)
        assertEquals(VoiceProtocol.ADDON_DEBUG_PACKAGE, VoiceClient(app).resolvePackage())
    }

    @Test fun aMatchingBuildWinsOverAMismatchingOne() {
        install(VoiceProtocol.ADDON_PACKAGE, "cc33dd44")
        install(VoiceProtocol.ADDON_DEBUG_PACKAGE, keyboardSignature)
        assertEquals(VoiceProtocol.ADDON_DEBUG_PACKAGE, VoiceClient(app).resolvePackage())
    }

    @Test fun fullDictationDeliversEventsInOrderAndUnbinds() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val service = FakeService { msg, reply ->
            if (msg.what == VoiceProtocol.MSG_START) {
                send(reply, VoiceProtocol.EVT_READY)
                send(reply, VoiceProtocol.EVT_SPEECH_START)
                send(reply, VoiceProtocol.EVT_LEVEL) { putFloat(VoiceProtocol.KEY_LEVEL, 0.5f) }
                send(reply, VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "hel") }
                send(reply, VoiceProtocol.EVT_FINAL) {
                    putString(VoiceProtocol.KEY_TEXT, "Hello.")
                    putString(VoiceProtocol.KEY_DETECTED_LANGUAGE, "en")
                    putInt(VoiceProtocol.KEY_UTTERANCE, 1)
                }
                send(reply, VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, EndReason.DONE.code) }
            }
        }
        bindFake(VoiceProtocol.ADDON_PACKAGE, service)
        val client = VoiceClient(app)
        val ev = Events()
        assertTrue(client.start(DictationOptions(language = "hi", partials = false, threads = 3, prompt = "Naman"), ev))
        idle()
        assertEquals(
            listOf("ready", "speech", "level:0.5", "partial:hel", "final:Hello.:en:1", "ended:DONE"),
            ev.log,
        )
        assertFalse(client.isActive, "the binding is released when the dictation ends")
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)

        // the options reached the service
        val b = service.startBundle!!
        assertEquals(VoiceProtocol.VERSION, b.getInt(VoiceProtocol.KEY_VERSION))
        assertEquals("hi", b.getString(VoiceProtocol.KEY_LANGUAGE))
        assertFalse(b.getBoolean(VoiceProtocol.KEY_PARTIALS))
        assertEquals(3, b.getInt(VoiceProtocol.KEY_THREADS))
        assertEquals("Naman", b.getString(VoiceProtocol.KEY_PROMPT))
    }

    @Test fun errorsFromTheServiceReachTheCallback() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        bindFake(VoiceProtocol.ADDON_PACKAGE, FakeService { msg, reply ->
            if (msg.what == VoiceProtocol.MSG_START) {
                send(reply, VoiceProtocol.EVT_ERROR) {
                    putInt(VoiceProtocol.KEY_ERROR, VoiceError.MIC_PERMISSION.code)
                    putString(VoiceProtocol.KEY_MESSAGE, "open Kaon Voice")
                }
                send(reply, VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, EndReason.ERROR.code) }
            }
        })
        val client = VoiceClient(app)
        val ev = Events()
        client.start(DictationOptions(), ev)
        idle()
        assertEquals(listOf("error:MIC_PERMISSION", "ended:ERROR"), ev.log)
    }

    @Test fun stopAndCancelAreForwardedToTheService() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val service = FakeService { _, _ -> }
        bindFake(VoiceProtocol.ADDON_PACKAGE, service)
        val client = VoiceClient(app)
        client.start(DictationOptions(), Events())
        idle()
        client.stop()
        idle()
        client.cancel()
        idle()
        assertEquals(listOf(VoiceProtocol.MSG_START, VoiceProtocol.MSG_STOP, VoiceProtocol.MSG_CANCEL), service.received)
    }

    @Test fun startWhileActiveIsRefused() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        bindFake(VoiceProtocol.ADDON_PACKAGE, FakeService { _, _ -> })
        val client = VoiceClient(app)
        assertTrue(client.start(DictationOptions(), Events()))
        assertFalse(client.start(DictationOptions(), Events()))
    }

    @Test fun releaseUnbindsWithoutCallbacks() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val service = FakeService { _, _ -> }
        bindFake(VoiceProtocol.ADDON_PACKAGE, service)
        val client = VoiceClient(app)
        val ev = Events()
        client.start(DictationOptions(), ev)
        idle()
        client.release()
        idle()
        assertFalse(client.isActive)
        assertEquals(emptyList(), ev.log)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
        // Another client may keep the add-on bound, so unbinding is not enough: the cancel is sent explicitly.
        assertEquals(listOf(VoiceProtocol.MSG_START, VoiceProtocol.MSG_CANCEL), service.received)
    }

    @Test fun aDictationThatEndedOnItsOwnIsNotCancelledAgainOnUnbind() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        val service = FakeService { msg, reply ->
            if (msg.what == VoiceProtocol.MSG_START) {
                send(reply, VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, EndReason.DONE.code) }
            }
        }
        bindFake(VoiceProtocol.ADDON_PACKAGE, service)
        val client = VoiceClient(app)
        client.start(DictationOptions(), Events())
        idle()
        assertEquals(listOf(VoiceProtocol.MSG_START), service.received)
    }

    @Test fun statusQueryRoundTrip() {
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature)
        bindFake(VoiceProtocol.ADDON_PACKAGE, FakeService { msg, reply ->
            if (msg.what == VoiceProtocol.MSG_QUERY_STATUS) {
                send(reply, VoiceProtocol.EVT_STATUS) {
                    putBoolean(VoiceProtocol.KEY_MODEL_READY, true)
                    putString(VoiceProtocol.KEY_MODEL_NAME, "Whisper base")
                    putBoolean(VoiceProtocol.KEY_MIC_GRANTED, false)
                }
            }
        })
        var status: AddonStatus? = null
        VoiceClient(app).queryStatus { status = it }
        idle()
        assertEquals(AddonStatus(true, "Whisper base", false), status)
    }

    @Test fun optionsRoundTripThroughABundle() {
        val o = DictationOptions(language = "hi", partials = false, continuous = true, maxSeconds = 90, threads = 2, prompt = "x")
        assertEquals(o, DictationOptions.fromBundle(o.toBundle()))
        assertEquals(DictationOptions(), DictationOptions.fromBundle(null))
        assertEquals(DictationOptions(), DictationOptions.fromBundle(DictationOptions().toBundle()))
        val quiet = DictationOptions(quietSpeech = false)
        assertEquals(quiet, DictationOptions.fromBundle(quiet.toBundle()))
    }

    @Test fun aKeyboardThatDoesNotSendQuietSpeechGetsItOn() {
        // a bundle from a keyboard older than the option: no key, so the add-on keeps "Hear quieter speech" on
        val old = DictationOptions(language = "en").toBundle().apply { remove(VoiceProtocol.KEY_QUIET_SPEECH) }
        assertEquals(true, DictationOptions.fromBundle(old).quietSpeech)
        assertEquals(true, DictationOptions().quietSpeech)
    }

    @Test fun theTextLanguageRoundTripsAndIsLeftOutWhenNotSet() {
        val hinglish = DictationOptions(language = "en", prompt = "haan bhai", textLanguage = "hinglish")
        assertEquals(hinglish, DictationOptions.fromBundle(hinglish.toBundle()))
        assertEquals("hinglish", hinglish.toBundle().getString(VoiceProtocol.KEY_TEXT_LANGUAGE))
        // a keyboard that does not set it sends the same bundle as before the option existed
        assertFalse(DictationOptions(language = "hi").toBundle().containsKey(VoiceProtocol.KEY_TEXT_LANGUAGE))
        assertNull(DictationOptions.fromBundle(DictationOptions(language = "hi").toBundle()).textLanguage)
    }

    @Test fun theLayoutsLocaleNeverGoesToTheAddon() {
        // only the keyboard's own engine reads it (voice packs): the add-on gets the same bundle as without it
        val withLocale = DictationOptions(language = "zh", locale = "zh-TW").toBundle()
        val without = DictationOptions(language = "zh").toBundle()
        assertEquals(without.keySet(), withLocale.keySet())
        assertNull(DictationOptions.fromBundle(withLocale).locale)
    }

    @Test fun onlyAnAddonWhoseServiceSaysSoReadsTheTextLanguage() {
        assertFalse(VoiceClient(app).readsTextLanguage(), "no add-on")
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature) // 0.1.13's: no <meta-data>
        assertFalse(VoiceClient(app).readsTextLanguage())
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature, readsTextLanguage = false)
        assertFalse(VoiceClient(app).readsTextLanguage())
        install(VoiceProtocol.ADDON_PACKAGE, keyboardSignature, readsTextLanguage = true)
        assertTrue(VoiceClient(app).readsTextLanguage())
    }

    @Test fun anAddonSignedByAnotherKeyIsNotAskedAboutTheTextLanguage() {
        install(VoiceProtocol.ADDON_PACKAGE, "cc33dd44", readsTextLanguage = true)
        assertFalse(VoiceClient(app).readsTextLanguage())
    }

    @Test fun errorAndReasonCodesRoundTrip() {
        VoiceError.entries.forEach { assertEquals(it, VoiceError.fromCode(it.code)) }
        EndReason.entries.forEach { assertEquals(it, EndReason.fromCode(it.code)) }
        assertEquals(VoiceError.INTERNAL, VoiceError.fromCode(12345))
        assertEquals(VoiceError.entries.size, VoiceError.entries.map { it.code }.toSet().size, "codes are unique")
    }

    @Test fun installIntentOpensTheReleasesPage() {
        val i = VoiceClient.installIntent()
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("https://github.com/namanwtf/kaon/releases/latest", i.dataString)
        val o = VoiceClient.onboardingIntent()
        assertEquals(VoiceProtocol.ONBOARDING_CLASS, o.component?.className)
        assertEquals(VoiceProtocol.ADDON_PACKAGE, o.component?.packageName)
    }
}
