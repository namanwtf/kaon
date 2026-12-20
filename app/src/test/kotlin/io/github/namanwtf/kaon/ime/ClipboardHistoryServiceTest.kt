package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import android.os.UserManager
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.directboot.BeforeUnlock
import io.github.namanwtf.kaon.keyboard.ClipboardPanelView
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.PopupActions
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.vault.SealedFormat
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
 * The clipboard history in the real service: off by default and then exactly 0.1.33 (no button, no panel, no file, the comma
 * of before); on, what is copied is held for the visit, sealed when the keyboard is hidden, and pasted from the panel; never
 * from private fields (also reached by an input restart), over the lock screen, across users, nor before the unlock;
 * switched off, deleted.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClipboardHistoryServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private var ic: BaseInputConnection? = null
    private val strictBefore = AppStorage.strict

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val clipPanel: ClipboardPanelView? get() = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ClipboardPanelView>().firstOrNull()
    private val historyFile get() = ClipboardHistoryStore.fileOf(app)

    @Before
    fun setUp() {
        AppStorage.strict = true
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        ClipboardHistoryStore.testWorker = java.util.concurrent.Executor { it.run() }
        prefs = KaonPrefs.from(app)
        prefs.toolbarButton = true
        prefs.clipboardSuggest = false // the chip is another feature: kept out of the way
        historyFile.delete()
    }

    @After
    fun tearDown() {
        locked(false)
        keyguard(false)
        ClipboardHistoryStore.testWorker = null
        AppStorage.strict = strictBefore
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        runCatching { ClipboardHistoryStore.deleteHistory(app) }
    }

    private fun locked(on: Boolean) {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(!on)
        AppStorage.resetForTests()
    }

    private fun keyguard(on: Boolean) {
        val k = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        k.setIsDeviceLocked(on)
        k.setKeyguardLocked(on)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The user turns it on in the settings: its mark, then the switch. */
    private fun turnOn() {
        ClipboardHistoryStore.markOn(app)
        prefs.clipboardHistory = true
    }

    private fun startService(inputType: Int = InputType.TYPE_CLASS_TEXT, uid: Int? = OWNER_APP) {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        bind(uid)
        field(inputType)
    }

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

    /** The keyboard is hidden (the visit ends), then shown again in a new field. */
    private fun hideAndShow(fieldId: Int) {
        service.onFinishInputView(true)
        service.onWindowHidden()
        idle()
        service.onWindowShown()
        field(fieldId = fieldId)
    }

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1, imeOptions: Int = 0, restarting: Boolean = false) {
        val c = BaseInputConnection(root, true)
        ic = c
        var k: Class<*>? = service.javaClass
        while (k != null) {
            for (f in k.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, c)
            }
            k = k.superclass
        }
        val info = EditorInfo().apply { this.inputType = inputType; this.fieldId = fieldId; this.imeOptions = imeOptions; packageName = "chat.app" }
        service.onStartInput(info, restarting)
        service.onStartInputView(info, restarting)
        idle()
    }

    private fun shown(): List<String> = clipPanel?.clipsShown.orEmpty().map { it.text }

    private val clipboard get() = app.getSystemService(ClipboardManager::class.java)
    private var copies = 0

    private fun copy(text: String, agoMs: Long = 5_000, sensitive: Boolean = false) {
        val clip = ClipData.newPlainText("t", text)
        if (sensitive) clip.description.extras = android.os.PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        clipboard.setPrimaryClip(clip)
        copies++
        ClipDescription::class.java.getMethod("setTimestamp", Long::class.javaPrimitiveType).invoke(clipboard.primaryClipDescription, System.currentTimeMillis() - agoMs + copies)
    }

    private fun clipboardButton() = strip.toolbarItems.firstOrNull { it.id == EditingTools.CLIPBOARD_ID }

    private fun openPanel() {
        strip.onToolbarItem!!.invoke(EditingTools.CLIPBOARD_ID)
        idle()
    }

    private fun commaActions(): List<String> = keyboard.currentLayout!!.keys.first { it.type == io.github.namanwtf.kaon.keyboard.KeyType.COMMA }.popups.filter(PopupActions::isAction)

    @Test
    fun offByDefaultTheKeyboardIsThatOf0133() {
        assertFalse(KaonPrefs.Defaults.CLIPBOARD_HISTORY)
        assertEquals("1h", KaonPrefs.Defaults.CLIPBOARD_HISTORY_KEEP)
        copy("meet at the station")
        startService()
        // the toolbar's buttons, the views and the comma are those of before
        assertNull(clipboardButton())
        assertEquals(prefs.toolbarItems.map(EditingTools::idOf), strip.toolbarItems.map { it.id })
        assertNull(clipPanel, "no panel is made")
        assertEquals(4, root.childCount, "strip, keys, emoji panel, editing keys: as in 0.1.33")
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        field(fieldId = 2)
        copy("another note")
        field(fieldId = 3)
        hideAndShow(fieldId = 4)
        assertFalse(historyFile.exists(), "nothing is kept")
        assertFalse(historyFile.parentFile!!.exists(), "not even the folder")
        assertNull(clipPanel)
    }

    @Test
    fun onWhatIsCopiedIsKeptSealedAndPastedFromThePanel() {
        turnOn()
        copy("meet at the station")
        startService()
        val button = assertNotNull(clipboardButton(), "a Clipboard button on the toolbar")
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.toolbar_clipboard), button.label)
        assertTrue(PopupActions.CLIPBOARD in commaActions(), "and on the comma's long press")
        assertFalse(historyFile.exists(), "held in memory while the keyboard is shown")
        hideAndShow(fieldId = 2)
        assertTrue(historyFile.isFile, "sealed when the keyboard was hidden")
        assertTrue(SealedFormat.isSealed(historyFile.readBytes()))
        assertFalse("station" in String(historyFile.readBytes(), Charsets.ISO_8859_1))
        // copied while the keyboard is open: seen when the panel opens
        copy("second note", agoMs = 1_000)
        openPanel()
        val panel = assertNotNull(clipPanel)
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, keyboard.visibility, "in place of the keys")
        assertEquals(listOf("second note", "meet at the station"), panel.clipsShown.map { it.text })
        assertEquals(true, clipboardButton()?.checked)
        // TalkBack: every part says what it does, and to which clip
        val descriptions = ArrayList<String>()
        fun walk(v: View) {
            v.contentDescription?.let { descriptions += it.toString() }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(panel)
        assertTrue("Pin: second note" in descriptions && "Delete: second note" in descriptions && "Back to letters" in descriptions, "$descriptions")
        // a tap pastes, never learned, and the keys come back
        panel.listener!!.onPaste(panel.clipsShown.first { it.text == "meet at the station" })
        idle()
        assertEquals("meet at the station", ic!!.getTextBeforeCursor(100, 0).toString())
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, keyboard.visibility)
        // pin and delete
        openPanel()
        panel.listener!!.onPin(panel.clipsShown.first { it.text == "meet at the station" }, true)
        idle()
        assertEquals("meet at the station", panel.clipsShown.first().text, "pinned first")
        assertTrue(panel.clipsShown.first().pinned)
        panel.listener!!.onDelete(panel.clipsShown.first { it.text == "second note" })
        idle()
        assertEquals(listOf("meet at the station"), panel.clipsShown.map { it.text })
        panel.listener!!.onClearAll()
        idle()
        assertEquals(listOf("meet at the station"), panel.clipsShown.map { it.text }, "Clear all keeps the pinned clip")
        panel.listener!!.onClose()
        idle()
        assertEquals(View.VISIBLE, keyboard.visibility)
        assertTrue(panel.clipsShown.isEmpty(), "a closed panel holds no clip")
    }

    @Test
    fun theClipsLeaveMemoryWhenThePanelClosesTheKeyboardHidesOrTheSwitchGoesOff() {
        turnOn()
        copy("meet at the station")
        startService()
        openPanel()
        val panel = assertNotNull(clipPanel)
        assertEquals(listOf("meet at the station"), shown())
        service.onFinishInputView(true)
        service.onWindowHidden()
        idle()
        assertTrue(panel.clipsShown.isEmpty(), "hidden")
        assertEquals(0, ((panel.getChildAt(1) as ViewGroup).getChildAt(0) as ViewGroup).childCount, "no row left")
        service.onWindowShown()
        field(fieldId = 2)
        openPanel()
        assertEquals(listOf("meet at the station"), shown(), "read back from its file")
        panel.setTheme(io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes.kaonDark())
        prefs.clipboardHistory = false
        idle()
        assertTrue(panel.clipsShown.isEmpty(), "switched off")
        panel.setTheme(io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes.kaonDark())
        assertTrue(panel.clipsShown.isEmpty(), "a new theme brings nothing back")
    }

    @Test
    fun aClipClearedFromTheClipboardBeforeTheKeyboardHidesIsNotKept() {
        turnOn()
        copy("pa55 word from a manager")
        startService()
        openPanel()
        assertEquals(listOf("pa55 word from a manager"), shown(), "offered while the keyboard is up")
        clipPanel!!.listener!!.onClose()
        clipboard.clearPrimaryClip() // the manager's timer
        service.onFinishInputView(true)
        service.onWindowHidden()
        idle()
        assertFalse(historyFile.exists(), "a clip the clipboard lost is never sealed")
        service.onWindowShown()
        field(fieldId = 2)
        openPanel()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun anInputRestartIntoAPasswordBoxDropsTheClipCopiedForIt() {
        turnOn()
        startService()
        // a web page's sign-in form: the user name box, then the same view restarts its input for the password box
        copy("pa55 word from a manager")
        field(fieldId = 2)
        openPanel()
        assertEquals(listOf("pa55 word from a manager"), shown())
        clipPanel!!.listener!!.onClose()
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, fieldId = 2, restarting = true)
        assertNull(clipboardButton())
        field(fieldId = 2, restarting = true)
        hideAndShow(fieldId = 3)
        val sealed = ClipboardHistoryStore.forApp(app, { true }) { it.run() }
        sealed.refresh(3_600_000L)
        assertTrue(sealed.clips.isEmpty(), "never sealed (the file holds only its time stamp, not to take it again)")
        openPanel()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun aKeptClipGoesWhenARestartedFieldIsPrivateAndARestartInTheSameFieldReadsNothing() {
        turnOn()
        copy("meet at the station")
        startService()
        hideAndShow(fieldId = 2)
        assertTrue(historyFile.isFile)
        // the same field restarting (an app re-reading its state): no new look
        copy("copied meanwhile", agoMs = 1_000)
        field(fieldId = 2, restarting = true)
        openPanel()
        assertEquals(listOf("copied meanwhile", "meet at the station"), shown(), "seen only when the panel opened")
        clipPanel!!.listener!!.onClose()
        // the restart makes the field private (incognito): the clip on the clipboard now goes, from the visit and the file
        copy("meet at the station") // the same text copied again: a new clip
        field(fieldId = 2)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 2, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, restarting = true)
        field(fieldId = 2, restarting = true)
        hideAndShow(fieldId = 4)
        openPanel()
        assertEquals(listOf("meet at the station"), shown(), "the old clip of that text stays; the visit's clips went")
    }

    @Test
    fun aKeptClipOnTheClipboardWhenARestartBringsAPasswordBoxGoes() {
        turnOn()
        copy("meet at the station")
        startService()
        hideAndShow(fieldId = 2)
        assertTrue(historyFile.isFile)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 2, restarting = true)
        field(fieldId = 2, restarting = true)
        openPanel()
        assertTrue(shown().isEmpty(), "probably about to be pasted into that password box")
        clipPanel!!.listener!!.onClose()
        hideAndShow(fieldId = 3)
        openPanel()
        assertTrue(shown().isEmpty(), "and gone from the file")
    }

    @Test
    fun onCarriedFromAnotherPhoneIsOffUntilTurnedOnHere() {
        // Android 12's device-to-device transfer carries the settings, not no_backup: the switch on, no mark
        prefs.clipboardHistory = true
        copy("meet at the station")
        startService()
        idle()
        assertFalse(prefs.clipboardHistory, "the switch goes back off")
        assertNull(clipboardButton())
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        hideAndShow(fieldId = 2)
        assertFalse(historyFile.exists(), "nothing was kept")
        assertNull(clipPanel)
        // turned on here, it works (also with the keyboard running)
        turnOn()
        idle()
        field(fieldId = 3)
        assertNotNull(clipboardButton())
        copy("now it counts", agoMs = 1_000)
        openPanel()
        assertEquals(listOf("now it counts", "meet at the station"), shown(), "seen for the first time now")
        // and switched off, the mark goes with the history: on again only by the user's own tap
        clipPanel!!.listener!!.onClose()
        prefs.clipboardHistory = false
        idle()
        assertFalse(historyFile.parentFile!!.exists())
        prefs.clipboardHistory = true
        idle()
        assertFalse(prefs.clipboardHistory)
    }

    /** A field that gets only onStartInput: the keyboard is not shown in it (a hardware keyboard, a password manager's own). */
    private fun startOnly(inputType: Int, fieldId: Int) {
        service.onStartInput(EditorInfo().apply { this.inputType = inputType; this.fieldId = fieldId; packageName = "chat.app" }, false)
        idle()
        service.onFinishInput()
    }

    private fun sealedClips(): List<String> {
        val st = ClipboardHistoryStore.forApp(app, { true }) { it.run() }
        st.refresh(3_600_000L)
        return st.clips.map { it.text }
    }

    @Test
    fun aClipCopiedForAPasswordBoxTheKeyboardIsNotShownInIsNeverKept() {
        turnOn()
        copy("BlueSky Ocean seven")
        startService() // the user name box: taken
        service.onFinishInputView(true)
        service.onWindowHidden()
        idle()
        assertFalse(historyFile.exists(), "the newest clip of a visit waits in memory for the next field")
        startOnly(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 2)
        assertTrue(sealedClips().isEmpty(), "the password box started: dropped, never sealed")
        service.onWindowShown()
        field(fieldId = 3)
        openPanel()
        assertTrue(shown().isEmpty(), "and never taken again")
    }

    @Test
    fun aClipKeptAtTheNextFieldIsForgottenWhenAPasswordBoxStartsWithoutTheKeyboard() {
        turnOn()
        copy("BlueSky Ocean seven")
        startService()
        service.onFinishInputView(true)
        service.onWindowHidden()
        idle()
        startOnly(InputType.TYPE_CLASS_TEXT, fieldId = 2) // another box, not private: kept now
        assertEquals(listOf("BlueSky Ocean seven"), sealedClips())
        startOnly(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, fieldId = 3)
        assertTrue(sealedClips().isEmpty(), "it may still be on the clipboard for that box: forgotten, no clipboard read")
    }

    @Test
    fun lockedWithThePanelOpenAndNoScreenOffItClosesAndDoesNothing() {
        turnOn()
        copy("meet at the station")
        startService()
        openPanel()
        val panel = assertNotNull(clipPanel)
        val clip = panel.clipsShown.single()
        keyguard(true)
        panel.listener!!.onPin(clip, true)
        idle()
        assertEquals(View.GONE, panel.visibility)
        assertTrue(panel.clipsShown.isEmpty())
        panel.listener!!.onDelete(clip)
        panel.listener!!.onClearAll()
        idle()
        keyguard(false)
        field(fieldId = 2)
        openPanel()
        assertEquals(listOf("meet at the station"), shown(), "not deleted")
        assertFalse(clipPanel!!.clipsShown.single().pinned, "not pinned")
    }

    @Test
    fun neverOverTheLockScreen() {
        turnOn()
        copy("meet at the station")
        startService()
        openPanel()
        assertEquals(View.VISIBLE, clipPanel!!.visibility)
        // the screen goes off: the panel closes, and lets go of its clips
        keyguard(true)
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as io.github.namanwtf.kaon.keyboard.BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(io.github.namanwtf.kaon.keyboard.BigScreenFrame.SCREEN_OFF_CONFIRM_MS + 10))
        assertEquals(View.GONE, clipPanel!!.visibility)
        assertTrue(clipPanel!!.clipsShown.isEmpty())
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(true)
        // a field over the lock screen (a reply from a notification): no button, no comma entry, no panel, nothing taken
        copy("copied while locked", agoMs = 1_000)
        field(fieldId = 2)
        assertNull(clipboardButton())
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        service.onPopupAction(PopupActions.CLIPBOARD)
        idle()
        assertTrue(clipPanel!!.visibility != View.VISIBLE)
        // a stale panel's paste does nothing while locked
        clipPanel!!.listener!!.onPaste(HistoryClip("meet at the station", 1, 1, 0))
        idle()
        assertEquals("", ic!!.getTextBeforeCursor(100, 0).toString())
        keyguard(false)
        field(fieldId = 3)
        openPanel()
        assertEquals(listOf("copied while locked", "meet at the station"), shown(), "taken once unlocked")
    }

    @Test
    fun aClipIsOfferedOnlyToTheUserOrProfileItWasCopiedIn() {
        turnOn()
        copy("personal note")
        startService()
        hideAndShow(fieldId = 2)
        // a work profile's app (user 10)
        bind(10 * 100_000 + 123)
        field(fieldId = 3)
        openPanel()
        assertTrue(shown().isEmpty(), "the personal clip is not offered in the work profile")
        clipPanel!!.listener!!.onPaste(HistoryClip("personal note", 1, 1, 0))
        idle()
        assertEquals("", ic!!.getTextBeforeCursor(100, 0).toString(), "nor pasted there")
        copy("work note", agoMs = 1_000)
        field(fieldId = 4)
        openPanel()
        assertEquals(listOf("work note"), shown())
        clipPanel!!.listener!!.onClose()
        hideAndShow(fieldId = 5)
        bind(OWNER_APP)
        field(fieldId = 6)
        openPanel()
        assertEquals(listOf("personal note"), shown())
        // an app of unknown user: no history at all
        clipPanel!!.listener!!.onClose()
        bind(null)
        field(fieldId = 7)
        assertNull(clipboardButton())
    }

    @Test
    fun sensitiveClipsAndClipsSeenInPrivateFieldsAreNeverKept() {
        turnOn()
        copy("correct horse battery staple", sensitive = true)
        startService()
        copy("482913") // looks like a code
        field(fieldId = 2)
        // copied, then the keyboard opens in a password field: probably that password; never kept, not later either
        copy("the password words")
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 3)
        assertNull(clipboardButton(), "no history in a password field")
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        field(fieldId = 4)
        copy("seen in incognito")
        field(InputType.TYPE_CLASS_TEXT, fieldId = 5, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertNull(clipboardButton(), "nor in an incognito field")
        field(fieldId = 6)
        copy("seen with no suggestions")
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 7)
        copy("with Never learn on")
        prefs.incognitoForce = true
        idle()
        field(fieldId = 8)
        assertNull(clipboardButton(), "nor with Never learn on")
        prefs.incognitoForce = false
        idle()
        field(fieldId = 9)
        openPanel()
        assertEquals(emptyList(), clipPanel!!.clipsShown.map { it.text })
        // and a clip that was kept goes when it is on the clipboard as the keyboard opens in a password field
        clipPanel!!.listener!!.onClose()
        copy("kept for now")
        field(fieldId = 10)
        hideAndShow(fieldId = 13)
        assertTrue(historyFile.isFile)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 11)
        field(fieldId = 12)
        openPanel()
        assertEquals(emptyList(), clipPanel!!.clipsShown.map { it.text })
    }

    @Test
    fun switchedOffTheHistoryIsDeletedAndTheButtonGoes() {
        turnOn()
        copy("meet at the station")
        startService()
        hideAndShow(fieldId = 4)
        assertTrue(historyFile.isFile)
        prefs.clipboardHistory = false
        idle()
        assertFalse(historyFile.exists(), "deleted at once")
        assertFalse(historyFile.parentFile!!.exists(), "and its folder")
        assertNull(clipboardButton())
        field(fieldId = 2)
        assertFalse(historyFile.exists())
        // on again: an empty history (nothing old comes back), and the clip seen before is not read again
        turnOn()
        idle()
        field(fieldId = 3)
        openPanel()
        assertEquals(emptyList(), clipPanel!!.clipsShown.map { it.text })
    }

    @Test
    fun beforeTheFirstUnlockNothingIsReadOrKept() {
        turnOn()
        idle()
        locked(true)
        copy("meet at the station")
        startService()
        assertNull(clipboardButton())
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        assertNull(clipPanel)
        assertTrue(AppStorage.lockedAccesses.isEmpty(), "${AppStorage.lockedAccesses}")
        service.onWindowHidden()
        idle()
        locked(false)
        assertFalse(historyFile.exists())
    }

    private companion object {
        /** An app of the phone's owner (user 0). */
        const val OWNER_APP = 10_123
    }
}
