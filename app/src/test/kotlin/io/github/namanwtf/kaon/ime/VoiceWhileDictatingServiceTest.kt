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

    /**
     * A field starts (a fresh EditorInfo, as when the app's field gets the focus): its own box, its selection as the box has it.
     * [fresh]: a new box (a new input connection) under the same id, as another chat's empty message box of the same app.
     */
    private fun open(
        fieldId: Int = 1,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        pkg: String = "some.app",
        fresh: Boolean = false,
        imeOptions: Int = 0,
        uid: Int? = APP_UID,
    ): EditorInfo {
        if (fresh) boxes.remove(fieldId)
        val box = boxes.getOrPut(fieldId) { BaseInputConnection(root, true) }
        connect(box)
        bind(uid)
        val e = box.editable!!
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            this.imeOptions = imeOptions
            packageName = pkg
            initialSelStart = Selection.getSelectionStart(e)
            initialSelEnd = Selection.getSelectionEnd(e)
        }
        service.onStartInputView(info, false)
        idle()
        return info
    }

    private fun text(fieldId: Int = 1) = boxes[fieldId]!!.editable.toString()

    /** The app the keyboard is bound to (InputMethodService.getCurrentInputBinding), with its user id; null: none known. */
    private fun bind(uid: Int?) {
        val binding = uid?.let { android.view.inputmethod.InputBinding(null, null, it, 1234) }
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputBinding" && f.type == android.view.inputmethod.InputBinding::class.java) {
                    f.isAccessible = true
                    f.set(service, binding)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputBinding field to set")
    }

    private fun letter(c: String) = io.github.namanwtf.kaon.keyboard.KeyDef(
        io.github.namanwtf.kaon.keyboard.KeyType.LETTER, c, c, c.uppercase(), c.uppercase(), emptyList(), emptyList(), 1f,
    )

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
    fun theThreeMinutesCountOncePerDictationNotPerShow() {
        startService()
        val info = open()
        listen()
        idleFor(KaonInputMethodService.KEEP_SCREEN_MAX_MS - 60_000)
        // the field restarts in place (the window rebuilt): the flag is let go and set again, the count goes on
        service.onFinishInputView(false)
        assertFalse(screenFlag())
        service.onStartInputView(info, true)
        idle()
        assertTrue(screenFlag())
        idleFor(61_000)
        assertFalse(screenFlag(), "three minutes from the tap, not from the last show")
    }

    @Test
    fun keepScreenOnOffNeverTouchesTheFlagAsIn0132() {
        KaonPrefs.from(app).voiceKeepScreenOn = false
        startService()
        open()
        service.onMic()
        idle()
        assertFalse(screenFlag())
        assertFalse(service.countingScreenOn, "not even the three-minute timer is posted")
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
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_finishing), strip.voice?.text, "it says it is finishing")
        assertFalse(screenFlag())
        final("Before the screen went off.")
        assertEquals("Before the screen went off. ", text(), "the same connection, nothing typed or moved: written by itself")
        assertNull(strip.voice)
    }

    /** The offer on the strip ("Insert what you said"), or null. */
    private fun offer(): io.github.namanwtf.kaon.keyboard.VoiceStripStatus? =
        strip.voice?.takeIf { it.actionLabel == app.getString(io.github.namanwtf.kaon.R.string.voice_held_insert) }

    /** Taps the strip's pill (as TalkBack or a finger would): [SuggestionStripView.onVoiceAction]. */
    private fun tapPill() {
        strip.onVoiceAction!!.invoke()
        idle()
    }

    private fun tapClose() {
        strip.onVoiceClose!!.invoke()
        idle()
    }

    @Test
    fun theWordsNeverGoIntoAnotherFieldByThemselvesButAreOfferedInTheSameApp() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true) // the user tapped another field
        open(fieldId = 2)
        final("For the first box.")
        assertEquals("", text(2), "never into another field by itself")
        assertEquals("\u201cFor the first box.\u201d", offer()?.text, "offered, so the user chooses")
        assertEquals("", text(1))
        service.onFinishInputView(true)
        open(fieldId = 3, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertEquals("", text(3), "nor a password field")
        assertNull(strip.voice, "and nothing is offered there")
        service.onFinishInputView(true)
        open(fieldId = 1) // back in the first one: a new input, so it is offered there too, not written
        assertEquals("", text(1))
        assertTrue(offer() != null)
        tapPill()
        assertEquals("For the first box. ", text(1), "a tap writes it where the user is")
        assertNull(strip.voice)
        assertEquals("", text(2))
    }

    @Test
    fun twoEmptyLookAlikeFieldsOfTheSameAppGetTheOfferNotTheWords() {
        // WhatsApp: speak in chat A, press Back, open chat B and tap its box (the same kind, id, app, options, an empty box)
        startService()
        open(fieldId = 1)
        listen()
        hide()
        service.onFinishInput() // chat A's box loses the input
        open(fieldId = 1, fresh = true) // chat B's box: a new connection that looks the same in every way
        final("For chat A.")
        assertEquals("", text(1), "never written into a look-alike")
        assertTrue(offer() != null)
        tapClose()
        assertNull(strip.voice, "dropped")
        service.onFinishInputView(true)
        open(fieldId = 1)
        assertNull(strip.voice, "and gone")
        assertEquals("", text(1))
    }

    @Test
    fun wordsArrivingAfterTheFieldWasTypedInAreOfferedNotWritten() {
        startService()
        val info = open()
        listen()
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_finishing), strip.voice?.text, "it says it is finishing")
        service.onText("x", letter("x"), false)
        idle()
        final("Late words.")
        assertEquals("x", text(), "not written over what the user typed meanwhile")
        assertTrue(offer() != null)
        service.onText("y", letter("y"), false)
        idle()
        assertNull(offer(), "typing puts the offer away")
        service.onStartInputView(info, true)
        idle()
        assertTrue(offer() != null, "and the field starting again brings it back")
        assertEquals("xy", text())
    }

    @Test
    fun aSelectionMovedMeanwhileGetsTheOfferNotTheWords() {
        startService()
        val info = open()
        ic.commitText("Hello", 1)
        service.onUpdateSelection(0, 0, 5, 5, -1, -1)
        listen()
        hide()
        Selection.setSelection(ic.editable!!, 0, 5) // the user selected the text (the app reports it)
        service.onStartInputView(info, false)
        service.onUpdateSelection(5, 5, 0, 5, -1, -1)
        idle()
        final("Replace me not.")
        assertEquals("Hello", text(), "the selection is not replaced by words the user did not ask for here")
        assertTrue(offer() != null)
        tapPill()
        assertEquals("Replace me not. ", text(), "a tap: as any dictation, over the selection")
    }

    @Test
    fun anotherAppGetsNoOffer() {
        startService()
        open(fieldId = 1, pkg = "some.app")
        listen()
        service.onFinishInputView(true)
        open(fieldId = 1, pkg = "other.app", fresh = true)
        final("Private.")
        assertEquals("", text(1))
        assertNull(strip.voice, "no offer in another app")
        service.onFinishInputView(true)
        open(fieldId = 2, pkg = "some.app")
        assertTrue(offer() != null, "back in the app it came from")
    }

    @Test
    fun noOfferInAnIncognitoOrNoSuggestionsFieldNorOverTheLockScreen() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        final("Words.")
        assertNull(strip.voice, "incognito field")
        service.onFinishInputView(true)
        open(fieldId = 3, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertNull(strip.voice, "no-suggestions field")
        service.onFinishInputView(true)
        val keyguard = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        keyguard.setIsDeviceLocked(true)
        keyguard.setKeyguardLocked(true)
        open(fieldId = 4)
        assertNull(strip.voice, "never before the phone is unlocked")
        keyguard.setIsDeviceLocked(false)
        keyguard.setKeyguardLocked(false)
        service.onWindowShown()
        idle()
        assertTrue(offer() != null, "offered once it is unlocked")
        assertEquals("", text(4))
    }

    /** What was learned from dictations and typing (the provider's commits). */
    private val learned = ArrayList<String>()

    private fun learning() {
        SuggestionProviders.factory = {
            object : SuggestionProvider by StubSuggestionProvider() {
                override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { learned += word }
            }
        }
    }

    private val privateDropped get() = app.getString(io.github.namanwtf.kaon.R.string.voice_held_private_dropped)

    @Test
    fun wordsFromAnIncognitoFieldAreNeverOfferedInANormalOneAndAreDroppedWithANotice() {
        // Chrome: an incognito tab (no personalised learning), then a normal tab of the same app
        learning()
        startService()
        open(fieldId = 1, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2, fresh = true)
        final("Incognito words.")
        assertEquals("", text(2))
        assertEquals(privateDropped, strip.voice?.text, "not offered: dropped, and said so")
        assertNull(offer())
        idleFor(KaonInputMethodService.HELD_EXPIRED_SHOWN_MS + 100)
        assertNull(strip.voice)
        service.onFinishInputView(true)
        open(fieldId = 1, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertEquals("", text(1), "gone: not written into a new connection of its own field either")
        assertTrue(learned.none { it.lowercase() in setOf("incognito", "words") }, "never learned: $learned")
    }

    @Test
    fun wordsFromAPrivateFieldStillGoBackIntoTheirOwnUntouchedFieldUnlearned() {
        learning()
        startService()
        val info = open(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        listen()
        hide()
        final("Secret plan.")
        service.onStartInputView(info, false)
        idle()
        assertEquals("Secret plan. ", text(), "the very same connection, untouched: written")
        assertTrue(learned.isEmpty(), "and never learned: $learned")
    }

    @Test
    fun wordsFromANoSuggestionsFieldAreNeverOffered() {
        startService()
        open(fieldId = 1, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        listen()
        hide()
        service.onFinishInput() // the field loses the input while the keyboard is away
        final("Code 1234.")
        open(fieldId = 2)
        assertEquals("", text(2))
        assertEquals(privateDropped, strip.voice?.text, "said once the keyboard is back")
        assertNull(offer())
    }

    @Test
    fun wordsSpokenWithKaonsIncognitoSwitchOnStayPrivateAfterItIsSwitchedOff() {
        learning()
        KaonPrefs.from(app).incognitoForce = true
        startService()
        open(fieldId = 1)
        listen()
        hide()
        final("Switch was on.")
        KaonPrefs.from(app).incognitoForce = false
        idle()
        // another field of the same app, now a learning one: nothing offered
        service.onFinishInput()
        open(fieldId = 2)
        assertEquals("", text(2))
        assertNull(offer())
        assertEquals(privateDropped, strip.voice?.text)
        assertTrue(learned.none { it.lowercase() in setOf("switch", "was", "on") }, "$learned")

        // and in its own untouched field it goes back, still not learned although the switch is off now
        KaonPrefs.from(app).incognitoForce = true
        idle()
        service.onFinishInputView(true)
        val again = open(fieldId = 3)
        listen()
        hide()
        final("Still private.")
        KaonPrefs.from(app).incognitoForce = false
        idle()
        service.onStartInputView(again, false)
        idle()
        assertEquals("Still private. ", text(3))
        assertTrue(learned.none { it.lowercase() in setOf("still", "private") }, "$learned")
    }

    @Test
    fun anUnknownOrDifferentUserIdGetsNoOffer() {
        startService()
        open(fieldId = 1, uid = APP_UID)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2, uid = WORK_UID) // the work profile's copy of the same app
        final("Personal words.")
        assertNull(offer(), "another user")
        service.onFinishInputView(true)
        open(fieldId = 3, uid = null)
        assertNull(offer(), "an unknown user is not the same user")
        service.onFinishInputView(true)
        open(fieldId = 4, uid = APP_UID)
        assertTrue(offer() != null, "the same user again")

        // the uid is the one read when the field started, not whoever is bound at the interruption
        service.onFinishInputView(true)
        tapClose()
        open(fieldId = 5, uid = null)
        listen()
        bind(APP_UID) // another client bound meanwhile (split screen)
        service.onFinishInputView(true)
        open(fieldId = 6, uid = APP_UID)
        final("Unknown source.")
        assertNull(offer(), "the source's own user id was unknown")
    }

    @Test
    fun theScreenGoingOffTakesTheOfferOffTheStrip() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true)
        val info = open(fieldId = 2)
        final("Not over the lock screen.")
        assertTrue(offer() != null)
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        assertNull(strip.voice, "no preview stays drawn while the screen is off")
        service.onStartInputView(info, true) // unlocked, the field back
        idle()
        assertTrue(offer() != null)
    }

    @Test
    fun becomingUnlockedKeepsTheWordsAndTheRules() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2)
        final("Held.")
        assertTrue(offer() != null)
        service.becomeUnlocked() // the keyboard was built after the first unlock: nothing to rebuild, nothing lost
        idle()
        assertTrue(offer() != null)
        assertEquals("", text(2))
        tapPill()
        assertEquals("Held. ", text(2))
    }

    @Test
    fun theOfferEndsAfterFiveMinutesAndSaysSo() {
        startService()
        open(fieldId = 1)
        listen()
        service.onFinishInputView(true)
        open(fieldId = 2)
        final("Old.")
        assertTrue(offer() != null)
        idleFor(KaonInputMethodService.HELD_KEEP_MS + 1000)
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_expired), strip.voice?.text, "not silent")
        idleFor(KaonInputMethodService.HELD_EXPIRED_SHOWN_MS + 100)
        assertNull(strip.voice)
        assertEquals("", text(2))
    }

    @Test
    fun aTapOnTheMicWhileFinishingAsksToDropOrWait() {
        startService()
        open()
        listen()
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        val starts = addon.received.count { it == VoiceProtocol.MSG_START }
        service.onMic()
        idle()
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_ask), strip.voice?.text)
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_drop_and_start), strip.voice?.actionLabel)
        assertEquals(starts, addon.received.count { it == VoiceProtocol.MSG_START }, "nothing started, nothing dropped")
        tapClose() // wait
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.voice_held_finishing), strip.voice?.text)
        final("Kept.")
        assertEquals("Kept. ", text(), "waiting kept the words")

        listen()
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        service.onMic()
        idle()
        tapPill() // drop it and start again
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received, "the old one is let go")
        assertEquals(io.github.namanwtf.kaon.dictation.DictationPhase.CONNECTING, strip.micPhase, "and a new one starts")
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

    private companion object {
        /** The user id of the app's fields (user 0), and of its work-profile copy (user 10). */
        const val APP_UID = 10_123
        const val WORK_UID = 1_010_123
    }

    // ---- "Show words as I speak" (after 0.1.36): the words heard so far in the field ----

    private fun partial(text: String) {
        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, text) }
        idle()
    }

    @Test
    fun theWordsHeardAreShownInTheFieldAndTheFinalTextTakesTheirPlace() {
        KaonPrefs.from(app).voiceLiveInText = true
        startService()
        open()
        listen()
        partial("hello wor")
        assertEquals("hello wor", text())
        partial("hello world")
        assertEquals("hello world", text())
        final("Hello world.")
        assertEquals("Hello world. ", text())
    }

    @Test
    fun offTheWordsStayOutOfTheFieldAsIn0136() {
        KaonPrefs.from(app).voiceLiveInText = false
        startService()
        open()
        listen()
        partial("hello wor")
        assertEquals("", text(), "only the strip shows them")
        final("Hello world.")
        assertEquals("Hello world. ", text())
    }

    @Test
    fun inAnIncognitoOrNoSuggestionsFieldTheWordsStayOnTheStrip() {
        KaonPrefs.from(app).voiceLiveInText = true
        startService()
        open(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        listen()
        partial("secret words")
        assertEquals("", text())
        final("Secret words.")
        assertEquals("Secret words. ", text(), "the final text is written as before")
    }

    @Test
    fun typingWhileTheWordsAreShownTakesThemOutAndTheKeyGoesWhereTheyWere() {
        KaonPrefs.from(app).voiceLiveInText = true
        startService()
        open()
        listen()
        partial("wrong words")
        service.onText("a", letter("a"), false)
        idle()
        assertEquals("a", text())
    }

    @Test
    fun hidingTheKeyboardTakesTheWordsShownOutAndTheHeldWordsStillGoIn() {
        KaonPrefs.from(app).voiceLiveInText = true
        startService()
        val info = open()
        listen()
        partial("words I")
        hide()
        assertEquals("", text(), "nothing half heard is left in the app")
        final("Words I said.")
        service.onStartInputView(info, false)
        idle()
        assertEquals("Words I said. ", text())
    }
}
