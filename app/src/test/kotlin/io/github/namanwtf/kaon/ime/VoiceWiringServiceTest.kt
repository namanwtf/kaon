package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The input method service with the dictation wired in, on a simulated phone with a fake Kaon Voice add-on: when the mic
 * key exists, what the strip says, and that a dictation never outlives its field. (The text going into the field is
 * tested on [InputLogic]; the real microphone cannot be tested without a device.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class VoiceWiringServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val signature = "aa11bb22"
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var keyboard: KeyboardView
    private lateinit var strip: SuggestionStripView

    private fun install(pkg: String, sig: String = signature) {
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(sig))
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        // these tests are about the mic key on the bottom row: since the mic moved to the suggestion bar by default, that key
        // is what "Mic in the suggestion bar" off gives (SuggestionBarServiceTest covers the mic on the strip)
        KaonPrefs.from(app).stripMic = false
        SuggestionProviders.factory = { StubSuggestionProvider() }
        install(app.packageName)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun startService(inputType: Int = InputType.TYPE_CLASS_TEXT): EditorInfo {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        keyboard = findView(root, KeyboardView::class.java)
        strip = findView(root, SuggestionStripView::class.java)
        return field(inputType)
    }

    private fun field(inputType: Int, fieldId: Int = 0, restarting: Boolean = false): EditorInfo {
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
        }
        attachInputConnection()
        service.onStartInputView(info, restarting)
        return info
    }

    /** The service reads `currentInputConnection`; a simulated phone has no editor, so hand it a plain connection. */
    private fun attachInputConnection() {
        val ic = android.view.inputmethod.BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && android.view.inputmethod.InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputConnection field to set")
    }

    private fun <T : View> findView(group: ViewGroup, type: Class<T>): T {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (type.isInstance(c)) return type.cast(c)!!
        }
        error("no ${type.simpleName}")
    }

    private fun hasMicKey() = keyboard.currentLayout!!.keys.any { it.type == KeyType.MIC }

    // ---- the key ----

    @Test
    fun noMicKeyWithoutTheAddon() {
        startService()
        assertFalse(hasMicKey(), "a missing add-on shows no dead key")
    }

    @Test
    fun theMicKeyAppearsOnceTheAddonIsInstalled() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        assertTrue(hasMicKey())
    }

    @Test
    fun anAddonSignedWithAnotherKeyStillShowsTheKeySoTheUserLearnsWhy() {
        install(VoiceProtocol.ADDON_PACKAGE, "ffee0011")
        startService()
        assertTrue(hasMicKey())
        keyboard.listener!!.onMic()
        assertNotNull(strip.voice)
        assertEquals("Get add-on", strip.voice!!.actionLabel)
    }

    @Test
    fun anAddonInstalledMeanwhileShowsUpWithTheNextFieldNotOnEveryTypingSetting() {
        startService()
        assertFalse(hasMicKey())
        install(VoiceProtocol.ADDON_PACKAGE)
        val prefs = KaonPrefs.from(app)
        prefs.numberRow = !prefs.numberRow
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(hasMicKey(), "the package lookup is not repeated for every setting change")
        field(InputType.TYPE_CLASS_TEXT)
        assertTrue(hasMicKey(), "a new field looks again")
    }

    @Test
    fun theSettingSwitchesTheKeyOffAndOn() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        val prefs = KaonPrefs.from(app)
        prefs.voiceKey = false
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(hasMicKey())
        prefs.voiceKey = true
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(hasMicKey())
    }

    @Test
    fun noMicKeyInPasswordEmailUrlAndNumberFields() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        for ((name, type) in mapOf(
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "url" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "number" to InputType.TYPE_CLASS_NUMBER,
            "phone" to InputType.TYPE_CLASS_PHONE,
        )) {
            field(type)
            assertFalse(hasMicKey(), name)
        }
        field(InputType.TYPE_CLASS_TEXT)
        assertTrue(hasMicKey(), "and it is back in a plain field")
    }

    // ---- a dictation, with a fake add-on service ----

    private class FakeAddon {
        var client: Messenger? = null
        val received = ArrayList<Int>()
        val binder = Messenger(Handler(Looper.getMainLooper()) { msg ->
            received += msg.what
            if (msg.what == VoiceProtocol.MSG_START) client = msg.replyTo
            true
        }).binder

        fun send(what: Int, fill: Bundle.() -> Unit = {}) {
            val m = Message.obtain(null, what)
            m.data = Bundle().apply(fill)
            client!!.send(m)
        }
    }

    private fun withFakeAddon(): FakeAddon {
        install(VoiceProtocol.ADDON_PACKAGE)
        val fake = FakeAddon()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.SERVICE_CLASS), fake.binder)
        return fake
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun tappingTheKeyStartsListeningAndTheStripShowsIt() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertTrue(VoiceProtocol.MSG_START in addon.received)
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertEquals("Listening\u2026", strip.voice?.text)
        assertEquals(View.VISIBLE, strip.visibility, "the strip shows even where suggestions are off")

        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "hello wor") }
        idle()
        assertEquals("hello wor", strip.voice?.text)
        assertTrue(strip.voice!!.transcript)
    }

    @Test
    fun theSecondTapStopsAndTheEndRemovesTheStatus() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        keyboard.listener!!.onMic()
        idle()
        assertTrue(VoiceProtocol.MSG_STOP in addon.received)
        assertEquals("Writing it down\u2026", strip.voice?.text)
        addon.send(VoiceProtocol.EVT_FINAL) { putString(VoiceProtocol.KEY_TEXT, "Hello there.") }
        addon.send(VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, 0) }
        idle()
        assertNull(strip.voice)
    }

    @Test
    fun aMicrophonePermissionProblemOffersTheAddonSetup() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_ERROR) { putInt(VoiceProtocol.KEY_ERROR, 11) }
        idle()
        assertEquals("Allow the microphone in Kaon Voice.", strip.voice?.text)
        assertEquals("Open", strip.voice?.actionLabel)
    }

    @Test
    fun aDictationNeverOutlivesItsFieldOrTheKeyboardWindow() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertNotNull(strip.voice)

        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) // a new field starts
        idle()
        assertNull(strip.voice, "the dictation was cancelled by the new field")
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received, "and the add-on was told to stop recording")

        field(InputType.TYPE_CLASS_TEXT)
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        service.onWindowHidden()
        idle()
        assertNull(strip.voice, "hiding the keyboard stops it")
    }

    @Test
    fun typingWhileListeningCancelsTheDictation() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        keyboard.listener!!.onText("a", keyboard.currentLayout!!.keys.first { it.type == KeyType.LETTER }, false)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun theKeyboardNeverRecordsOnItsOwn() {
        withFakeAddon()
        startService()
        idle()
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "nothing is bound until the user taps the mic key")
    }

    private fun listenInField(addon: FakeAddon, fieldId: Int) {
        startService()
        field(InputType.TYPE_CLASS_TEXT, fieldId)
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertNotNull(strip.voice)
    }

    @Test
    fun aRestartOfTheSameFieldKeepsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 7, restarting = true)
        idle()
        assertNotNull(strip.voice, "the app only re-read its state")
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aRestartInAnotherFieldIdCancelsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 8, restarting = true)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aRestartWithAnotherInputTypeCancelsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, fieldId = 7, restarting = true)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }
}
