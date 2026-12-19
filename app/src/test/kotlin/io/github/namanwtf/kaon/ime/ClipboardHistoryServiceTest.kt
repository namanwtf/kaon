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
 * of before); on, what is copied is kept, sealed, and pasted from the panel; never from private fields nor before the unlock;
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

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun startService(inputType: Int = InputType.TYPE_CLASS_TEXT) {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        field(inputType)
    }

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1, imeOptions: Int = 0) {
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
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
    }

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
        assertFalse(historyFile.exists(), "nothing is kept")
        assertFalse(historyFile.parentFile!!.exists(), "not even the folder")
    }

    @Test
    fun onWhatIsCopiedIsKeptSealedAndPastedFromThePanel() {
        prefs.clipboardHistory = true
        copy("meet at the station")
        startService()
        val button = assertNotNull(clipboardButton(), "a Clipboard button on the toolbar")
        assertEquals(app.getString(io.github.namanwtf.kaon.R.string.toolbar_clipboard), button.label)
        assertTrue(PopupActions.CLIPBOARD in commaActions(), "and on the comma's long press")
        assertTrue(historyFile.isFile)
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
    }

    @Test
    fun sensitiveClipsAndClipsSeenInPrivateFieldsAreNeverKept() {
        prefs.clipboardHistory = true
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
        assertTrue(historyFile.isFile)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 11)
        field(fieldId = 12)
        openPanel()
        assertEquals(emptyList(), clipPanel!!.clipsShown.map { it.text })
    }

    @Test
    fun switchedOffTheHistoryIsDeletedAndTheButtonGoes() {
        prefs.clipboardHistory = true
        copy("meet at the station")
        startService()
        assertTrue(historyFile.isFile)
        prefs.clipboardHistory = false
        idle()
        assertFalse(historyFile.exists(), "deleted at once")
        assertNull(clipboardButton())
        field(fieldId = 2)
        assertFalse(historyFile.exists())
        // on again: an empty history (nothing old comes back), and the clip seen before is not read again
        prefs.clipboardHistory = true
        idle()
        field(fieldId = 3)
        openPanel()
        assertEquals(emptyList(), clipPanel!!.clipsShown.map { it.text })
    }

    @Test
    fun beforeTheFirstUnlockNothingIsReadOrKept() {
        prefs.clipboardHistory = true
        idle()
        locked(true)
        copy("meet at the station")
        startService()
        assertNull(clipboardButton())
        assertFalse(PopupActions.CLIPBOARD in commaActions())
        assertNull(clipPanel)
        assertTrue(AppStorage.lockedAccesses.isEmpty(), "${AppStorage.lockedAccesses}")
        locked(false)
        assertFalse(historyFile.exists())
    }
}
