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
import android.text.Selection
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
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
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * While dictating (after 0.1.32), on the real service with a fake Kaon Voice add-on: the screen kept on, the stop button set
 * from the setting, and what was heard kept when the dictation is interrupted (the screen goes off, the keyboard hides, the
 * field is left) and written into its own field only. With each switch off, the keyboard of 0.1.32.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class VoiceWhileDictatingServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val signature = "aa11bb22"
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var keyboard: KeyboardView
    private lateinit var strip: SuggestionStripView
    private lateinit var addon: FakeAddon

    /** One text box per field id; a field that comes back is the same box (its text and selection kept). */
    private val boxes = HashMap<Int, BaseInputConnection>()
    private lateinit var ic: BaseInputConnection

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

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        install(app.packageName)
        KaonPrefs.from(app).voiceUseAddon = true
        install(VoiceProtocol.ADDON_PACKAGE, service = true)
        addon = FakeAddon()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.SERVICE_CLASS), addon.binder)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun install(pkg: String, service: Boolean = false) {
        val appInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = appInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(signature))
            if (service) {
                services = arrayOf(android.content.pm.ServiceInfo().apply {
                    name = VoiceProtocol.SERVICE_CLASS
                    packageName = pkg
                    applicationInfo = appInfo
                })
            }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        keyboard = find(root, KeyboardView::class.java)
        strip = find(root, SuggestionStripView::class.java)
    }

    private fun <T : View> find(group: ViewGroup, type: Class<T>): T {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (type.isInstance(c)) return type.cast(c)!!
        }
        error("no ${type.simpleName}")
    }

    private fun connect(box: BaseInputConnection) {
        ic = box
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, box)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputConnection field to set")
    }

    /** A field starts (a fresh EditorInfo, as when the app's field gets the focus): its own box, its selection as the box has it. */
    private fun open(fieldId: Int = 1, inputType: Int = InputType.TYPE_CLASS_TEXT): EditorInfo {
        val box = boxes.getOrPut(fieldId) { BaseInputConnection(root, true) }
        connect(box)
        val e = box.editable!!
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            packageName = "some.app"
            initialSelStart = Selection.getSelectionStart(e)
            initialSelEnd = Selection.getSelectionEnd(e)
        }
        service.onStartInputView(info, false)
        idle()
        return info
    }

    private fun text(fieldId: Int = 1) = boxes[fieldId]!!.editable.toString()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun listen() {
        service.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
    }

    private fun final(text: String) {
        addon.send(VoiceProtocol.EVT_FINAL) { putString(VoiceProtocol.KEY_TEXT, text) }
        addon.send(VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, 0) }
        idle()
    }

    /** The keyboard is hidden (back, or the app hid it) while its field stays: Android finishes the views, then hides the window. */
    private fun hide() {
        service.onFinishInputView(false)
        service.onWindowHidden()
        idle()
    }

    private fun screenFlag(): Boolean =
        (service.window!!.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0

    // ---- the screen kept on ----

    @Test
    fun theScreenIsKeptOnFromTheTapUntilTheTextIsWritten() {
        startService()
        open()
        assertFalse(screenFlag(), "not before a dictation")
        service.onMic()
        idle()
        assertTrue(screenFlag(), "starting")
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertTrue(screenFlag(), "recording")
        service.onMic() // stop: the text is being written
        idle()
        assertTrue(screenFlag(), "turning the speech into text")
        final("Hello there.")
        assertFalse(screenFlag(), "let go of at once when it ends")
        assertEquals("Hello there. ", text())
    }

    @Test
    fun theScreenIsLetGoOfWhenTheKeyboardHidesTheFieldFinishesAProblemShowsOrTheServiceEnds() {
        startService()
        open()
        listen()
        assertTrue(screenFlag())
        hide()
        assertFalse(screenFlag(), "hidden")
        final("x")

        open()
        listen()
        service.onFinishInputView(true)
        assertFalse(screenFlag(), "the field finished")

        open()
        service.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_ERROR) { putInt(VoiceProtocol.KEY_ERROR, io.github.namanwtf.kaon.voiceclient.VoiceError.MIC_FAILED.code) }
        idle()
        assertFalse(screenFlag(), "a problem shown")

        open()
        listen()
        assertTrue(screenFlag())
        val window = service.window!!.window!!
        service.onDestroy()
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, "the service ended")
    }

    @Test
    fun theScreenIsNotKeptOnForMoreThanThreeMinutes() {
        startService()
        open()
        service.onMic() // an add-on that never says it records is given up after 8 s; this one does, then never ends
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        idleFor(KaonInputMethodService.KEEP_SCREEN_MAX_MS - 1000)
        assertTrue(screenFlag())
        idleFor(2000)
        assertFalse(screenFlag(), "a safety net, should an engine never end")
    }

    @Test
    fun keepScreenOnOffNeverTouchesTheFlagAsIn0132() {
        KaonPrefs.from(app).voiceKeepScreenOn = false
        startService()
        open()
        service.onMic()
        idle()
        assertFalse(screenFlag())
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertFalse(screenFlag())
        assertFalse(service.keepingScreenOn)
        final("x")
        assertFalse(screenFlag())
    }

    @Test
    fun switchingTheSettingOffWhileDictatingLetsGoAtOnce() {
        startService()
        open()
        listen()
        assertTrue(screenFlag())
        KaonPrefs.from(app).voiceKeepScreenOn = false
        idle()
        assertFalse(screenFlag())
    }

    // ---- the stop button ----

    @Test
    fun theStopButtonFollowsItsSettingAndThePhaseReachesTheStripAndTheKey() {
        startService()
        open()
        assertTrue(strip.stopButton)
        assertTrue(keyboard.micStopGlyph)
        listen()
        assertEquals(io.github.namanwtf.kaon.dictation.DictationPhase.LISTENING, strip.micPhase)
        assertTrue(strip.micActive)
        KaonPrefs.from(app).voiceStopButton = false
        idle()
        assertFalse(strip.stopButton, "off: the strip's mic of 0.1.32")
        assertFalse(keyboard.micStopGlyph, "off: the mic key of 0.1.32")
    }

    // ---- what was heard, when the dictation is interrupted ----

    @Test
    fun hidingTheKeyboardWhileSpeakingKeepsTheWordsAndWritesThemWhenTheFieldIsBack() {
        startService()
        val info = open()
        listen()
        hide()
        assertTrue(VoiceProtocol.MSG_STOP in addon.received, "the microphone stops, as on a tap")
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received, "nothing is thrown away")
        assertNull(strip.voice, "nothing is shown")
        final("Words I said.")
        assertEquals("", text(), "not written while the keyboard is away")
        // shown again in the same field (the system hands the same EditorInfo back)
        service.onStartInputView(info, false)
        idle()
        assertEquals("Words I said. ", text())
        // and the next tap dictates as usual
        listen()
        service.onMic()
        idle()
        final("More.")
        assertEquals("Words I said. More. ", text())
    }

    @Test
    fun wordsThatArriveAfterTheFieldIsBackGoStraightIn() {
        startService()
        val info = open()
        listen()
        hide()
        service.onStartInputView(info, false)
        idle()
        assertEquals("", text())
        final("Later.")
        assertEquals("Later. ", text())
    }

    @Test
    fun theScreenGoingOffWithTheKeyboardStillUpWritesTheWordsAtOnce() {
        startService()
        open()
        listen()
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        assertTrue(VoiceProtocol.MSG_STOP in addon.received)
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received)
        assertNull(strip.voice)
        assertFalse(screenFlag())
        final("Before the screen went off.")
        assertEquals("Before the screen went off. ", text())
    }

    @Test
    fun theWordsNeverGoIntoAnotherFieldButWaitForTheirOwn() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true) // the user tapped another field
        open(fieldId = 2)
        final("For the first box.")
        assertEquals("", text(2), "never into another field")
        assertNull(strip.voice)
        service.onFinishInputView(true)
        open(fieldId = 3, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertEquals("", text(3), "nor a password field")
        service.onFinishInputView(true)
        open(fieldId = 1) // back in the first one, as it was left
        assertEquals("For the first box. ", text(1))
        assertEquals("", text(2))
    }

    @Test
    fun aFieldThatChangedMeanwhileIsNotTakenForTheSameOne() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2)
        final("Unsure.")
        service.onFinishInputView(true)
        // the same kind, id and app, but the app changed its text meanwhile (another row of a list): unsure is no
        boxes[1]!!.commitText("other", 1)
        open(fieldId = 1)
        assertEquals("other", text(1))
    }

    @Test
    fun theWordsAreForgottenAfterFiveMinutes() {
        startService()
        val info = open()
        listen()
        hide()
        final("Old.")
        idleFor(KaonInputMethodService.HELD_KEEP_MS + 1000)
        service.onStartInputView(info, false)
        idle()
        assertEquals("", text())
    }

    @Test
    fun anInterruptionWhileStartingIsACancelAsBefore() {
        startService()
        open()
        service.onMic()
        idle()
        hide()
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received, "nothing was recorded yet")
    }

    @Test
    fun keepInterruptedOffThrowsTheWordsAwayAsIn0132() {
        KaonPrefs.from(app).voiceKeepInterrupted = false
        startService()
        val info = open()
        listen()
        hide()
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
        assertFalse(VoiceProtocol.MSG_STOP in addon.received)
        service.onStartInputView(info, false)
        idle()
        assertEquals("", text())

        // the screen going off, as in 0.1.32
        listen()
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        assertNull(strip.voice)
        assertFalse(VoiceProtocol.MSG_STOP in addon.received)
    }

    @Test
    fun aDictationInAPrivateFieldLearnsNothingWhenItsWordsComeBack() {
        val learned = ArrayList<String>()
        SuggestionProviders.factory = {
            object : SuggestionProvider by StubSuggestionProvider() {
                override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { learned += word }
            }
        }
        startService()
        val info = open(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        listen()
        hide()
        final("secret words")
        service.onStartInputView(info, false)
        idle()
        assertEquals("secret words ", text())
        assertEquals(emptyList(), learned, "as for any dictation in such a field: nothing learned")
    }

    @Test
    fun aDictationInAPlainFieldIsLearnedAsAnyDictationWhenItsWordsComeBack() {
        val learned = ArrayList<String>()
        SuggestionProviders.factory = {
            object : SuggestionProvider by StubSuggestionProvider() {
                override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { learned += word }
            }
        }
        startService()
        val info = open()
        listen()
        hide()
        final("plain words")
        service.onStartInputView(info, false)
        idle()
        assertTrue(learned.containsAll(listOf("plain", "words")), "the same as a dictation that was not interrupted: $learned")
    }
}
