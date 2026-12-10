package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.os.UserManager
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.directboot.BeforeUnlock
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The keyboard before the first unlock after a restart, in the real service: it types with the look and layout the user chose
 * while nothing of the app's credential-encrypted storage is opened (a test build throws on any such access, see [AppStorage])
 * and nothing is written anywhere; nothing typed is learned; it becomes the full keyboard once the phone is unlocked, in place;
 * and with "Work before first unlock after a restart" off it hands the field to another keyboard as Android did for 0.1.25.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DirectBootServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val strictBefore = AppStorage.strict
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var ic: BaseInputConnection

    /** Every word handed to a suggestion provider to learn, and by which one. */
    private val learned = mutableListOf<String>()
    private val made = mutableListOf<String>()

    private inner class Recording(private val name: String) : SuggestionProvider by StubSuggestionProvider() {
        init { made += name }
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { learned += "$name:$word" }
        override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) { learned += "$name:$word" }
    }

    @Before
    fun setUp() {
        AppStorage.strict = true
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        KaonInputMethodService.steppedAside = false // a new start of the phone
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME).edit().clear().commit()
        SuggestionProviders.factory = { Recording("full") }
        SuggestionProviders.beforeUnlock = { Recording("beforeUnlock") }
        // the user's settings, as stored while the phone was unlocked: their look and layout, and their private choices
        val p = KaonPrefs.from(app)
        p.enabledLayouts = listOf("de_qwertz")
        p.currentLayout = "de_qwertz"
        p.keyHeightPercent = 130
        p.incognitoForce = false
        p.learnPersonal = true
        p.voiceKey = true
        idle()
    }

    @After
    fun tearDown() {
        locked(false)
        AppStorage.strict = strictBefore
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        SuggestionProviders.beforeUnlock = { KaonPrediction.suggestionProviderBeforeUnlock(it) }
    }

    private fun locked(on: Boolean) {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(!on)
        AppStorage.resetForTests()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val keyboard get() = root.getChildAt(1) as KeyboardView

    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1): EditorInfo {
        ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        val info = EditorInfo().apply { this.inputType = inputType; this.fieldId = fieldId; packageName = "chat.app" }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
        return info
    }

    private fun typeText(s: String) {
        for (ch in s) {
            if (ch == ' ') keyboard.listener!!.onSpace() else keyboard.listener!!.onText(ch.toString(), KeyDef.text(KeyType.TEXT, ch.toString()), false)
        }
        idle()
    }

    private fun text(): String = ic.getTextBeforeCursor(500, 0).toString()

    /** Every file of the app (both storages), with its size and time: nothing may be written before the unlock. */
    private fun files(): Map<String, Pair<Long, Long>> {
        val roots = listOf(app.filesDir.parentFile!!, app.createDeviceProtectedStorageContext().dataDir) + listOfNotNull(app.externalCacheDir?.parentFile)
        return roots.distinct().flatMap { r -> r.walkTopDown().filter(File::isFile).toList() }.associate { it.path to (it.length() to it.lastModified()) }
    }

    /** The view the service shows now (it makes new ones when it becomes the full keyboard). */
    private fun shownRoot(): ViewGroup {
        val f = KaonInputMethodService::class.java.getDeclaredField("container").apply { isAccessible = true }
        return f.get(service) as ViewGroup
    }

    private fun ime(pkg: String, cls: String, system: Boolean): InputMethodInfo =
        InputMethodInfo(pkg, cls, cls, null).also { if (system) it.serviceInfo.applicationInfo.flags = it.serviceInfo.applicationInfo.flags or ApplicationInfo.FLAG_SYSTEM }

    /** An input method with these subtypes (a keyboard, a voice input, ...), built as Android builds one from its manifest. */
    private fun ime(pkg: String, cls: String, system: Boolean, vararg subtypes: android.view.inputmethod.InputMethodSubtype): InputMethodInfo {
        val ri = android.content.pm.ResolveInfo().apply {
            serviceInfo = android.content.pm.ServiceInfo().apply {
                packageName = pkg
                name = cls
                applicationInfo = ApplicationInfo().apply { packageName = pkg; flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0 }
            }
        }
        // the constructor Android's own tests use (hidden): ResolveInfo, isAuxIme, settings activity, subtypes, default res id, ...
        val c = InputMethodInfo::class.java.declaredConstructors.first { k ->
            val t = k.parameterTypes
            t.size >= 6 && t[0] == android.content.pm.ResolveInfo::class.java && t[1] == Boolean::class.javaPrimitiveType && t[3] == List::class.java &&
                t[4] == Int::class.javaPrimitiveType && t.drop(5).all { it == Boolean::class.javaPrimitiveType }
        }
        c.isAccessible = true
        val args: List<Any?> = listOf<Any?>(ri, false, null, subtypes.toList(), 0) + List(c.parameterTypes.size - 5) { false }
        return c.newInstance(*args.toTypedArray()) as InputMethodInfo
    }

    private fun subtype(mode: String, auxiliary: Boolean = false) =
        android.view.inputmethod.InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeMode(mode).setIsAuxiliary(auxiliary).build()

    private fun enabledKeyboards(vararg list: InputMethodInfo) {
        shadowOf(app.getSystemService(InputMethodManager::class.java)).setEnabledInputMethodInfoList(list.toList())
    }

    // ---- before the unlock ----

    @Test
    fun beforeTheUnlockItTypesWithTheChosenLookAndLayoutAndOpensNothingOfTheAppsStorage() {
        val before = files()
        locked(true)
        startService()
        field()
        assertTrue(service.beforeUnlock)
        assertFalse(service.steppingAside)
        assertEquals(listOf("beforeUnlock"), made, "the suggestions from the dictionaries in the APK only")
        assertEquals("de_qwertz", keyboard.currentLayout!!.id, "the language the user chose")
        assertEquals(130, keyboard.heightPercent, "and their key height")
        typeText("hallo welt 123 ")
        assertEquals("hallo welt 123 ", text())
        assertTrue(keyboard.currentLayout!!.keys.none { it.type == KeyType.MIC }, "no voice typing before the unlock")
        service.onFinishInputView(true)
        service.onFinishInput()
        service.onWindowHidden()
        service.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        service.onDestroy()
        idle()
        assertEquals(emptyList(), AppStorage.lockedAccesses, "nothing of the credential-encrypted storage was opened")
        assertEquals(before, files(), "not a file was written, in either storage")
    }

    @Test
    fun nothingTypedBeforeTheUnlockIsLearnedNorCounted() {
        locked(true)
        startService()
        field()
        typeText("zorbleflux zorbleflux the ")
        keyboard.listener!!.onSpace()
        idle()
        assertEquals(emptyList(), learned, "everything typed before the unlock is incognito")
        // the password box of the lock screen: never learned either
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 2)
        typeText("secret1 ")
        assertEquals(emptyList(), learned)
        assertEquals(emptyList(), AppStorage.lockedAccesses)
    }

    @Test
    fun withTheRealDictionariesItStillOpensNothingAndWritesNothing() {
        SuggestionProviders.beforeUnlock = { KaonPrediction.suggestionProviderBeforeUnlock(it) }
        val before = files()
        locked(true)
        startService()
        field()
        typeText("guten morgen ")
        typeText("hal")
        assertEquals("guten morgen hal", text())
        service.onDestroy()
        idle()
        assertEquals(emptyList(), AppStorage.lockedAccesses)
        assertEquals(before, files())
    }

    @Test
    fun theSettingsAndVoiceTypingCannotOpenBeforeTheUnlock() {
        locked(true)
        startService()
        field()
        shadowOf(app).clearNextStartedActivities()
        service.onPopupAction(io.github.namanwtf.kaon.keyboard.PopupActions.SETTINGS)
        service.onMic()
        idle()
        assertEquals(null, shadowOf(app).nextStartedActivity, "nothing that is not direct boot aware is started")
        assertEquals(emptyList(), AppStorage.lockedAccesses)
        // after the unlock the same action opens them, as before
        locked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_UNLOCKED))
        idle()
        service.onPopupAction(io.github.namanwtf.kaon.keyboard.PopupActions.SETTINGS)
        assertTrue(shadowOf(app).nextStartedActivity != null)
    }

    // ---- the unlock ----

    @Test
    fun theUnlockMakesItTheFullKeyboardInPlace() {
        locked(true)
        startService()
        field()
        typeText("vor ")
        val oldKeyboard = keyboard
        locked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_UNLOCKED))
        idle()
        assertFalse(service.beforeUnlock, "the full keyboard once the phone is unlocked")
        assertEquals(listOf("beforeUnlock", "full"), made)
        root = shownRoot()
        assertNotSame(oldKeyboard, keyboard, "new views, shown at once")
        assertEquals("vor ", text(), "what was typed stays")
        typeText("danach ")
        assertEquals("vor danach ", text(), "the same field goes on, on the new keyboard")
        assertTrue(learned.isNotEmpty() && learned.all { it.startsWith("full:") }, "learning as the user chose, after the unlock only: $learned")
        assertTrue(learned.none { it.endsWith(":vor") })
        assertEquals(emptyList(), AppStorage.lockedAccesses)
    }

    @Test
    fun aFieldStartedAfterTheUnlockGetsTheFullKeyboardWithoutTheBroadcast() {
        locked(true)
        startService()
        field()
        locked(false) // the broadcast not seen (yet)
        root = service.onCreateInputView() as ViewGroup
        field(fieldId = 2)
        assertFalse(service.beforeUnlock)
        assertEquals(listOf("beforeUnlock", "full"), made)
        root = shownRoot()
        typeText("hallo ")
        assertEquals("hallo ", text())
        assertEquals(listOf("full:hallo"), learned)
    }

    @Test
    fun afterTheUnlockTheSettingsAreTheUsersOwnAgain() {
        locked(true)
        startService()
        field()
        locked(false)
        // a setting changed after the unlock, in the settings screens: the keyboard follows it (it reads the real file now)
        app.sendBroadcast(Intent(Intent.ACTION_USER_UNLOCKED))
        idle()
        KaonPrefs.from(app).keyHeightPercent = 90
        idle()
        assertEquals(90, (shownRoot().getChildAt(1) as KeyboardView).heightPercent)
        assertEquals(90, AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME).getInt(KaonPrefs.Keys.KEY_HEIGHT_PERCENT, -1), "and the copy too")
    }

    @Test
    fun startedAfterTheUnlockItIsTheFullKeyboardFromTheStart() {
        startService()
        field()
        assertFalse(service.beforeUnlock)
        assertEquals(listOf("full"), made)
        typeText("hallo ")
        assertEquals(listOf("full:hallo"), learned)
    }

    // ---- "Work before first unlock after a restart" off ----

    @Test
    fun offTheHandOverWaitsUntilTheKeyboardIsShownSoTheOtherOneIsShownInItsPlace() {
        KaonPrefs.from(app).workBeforeUnlock = false
        idle()
        enabledKeyboards(
            ime(app.packageName, KaonInputMethodService::class.java.name, system = false),
            ime("com.phone.keyboard", "com.phone.keyboard.LatinIme", system = true),
        )
        locked(true)
        startService()
        val asked = mutableListOf<String>()
        service.switchKeyboard = { asked += it }
        // a field is focused but no keyboard is shown yet (Android would not show the other keyboard for a switch made now)
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 1; packageName = "com.android.systemui" }
        service.onStartInput(info, false)
        idle()
        assertEquals(emptyList(), asked, "not before the keyboard is shown")
        // the keyboard is shown: right after, the other keyboard takes its place
        service.onStartInputView(info, false)
        assertEquals(emptyList(), asked, "not in the middle of the start")
        idle()
        assertEquals(listOf("com.phone.keyboard/.LatinIme"), asked)
    }

    @Test
    fun offItHandsTheFieldToAnotherKeyboardPreferringTheSystemsOwn() {
        KaonPrefs.from(app).workBeforeUnlock = false
        idle()
        enabledKeyboards(
            ime(app.packageName, KaonInputMethodService::class.java.name, system = false),
            ime("com.other.keyboard", "com.other.keyboard.Ime", system = false),
            ime("com.phone.keyboard", "com.phone.keyboard.LatinIme", system = true),
        )
        locked(true)
        startService()
        val asked = mutableListOf<String>()
        service.switchKeyboard = { asked += it }
        field()
        assertTrue(service.steppingAside)
        assertEquals(listOf("com.phone.keyboard/.LatinIme"), asked)
        field(fieldId = 2)
        assertEquals(1, asked.size, "asked once")
        // and what shows meanwhile is the plain keyboard with every default: none of the user's settings was kept for it
        assertEquals(KaonPrefs.Defaults.CURRENT_LAYOUT, keyboard.currentLayout!!.id)
        assertEquals(KaonPrefs.Defaults.KEY_HEIGHT_PERCENT, keyboard.heightPercent)
        assertEquals(emptyList(), AppStorage.lockedAccesses)
        // after the unlock it is Kaon, in full, as before
        locked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_UNLOCKED))
        idle()
        assertFalse(service.steppingAside)
        assertFalse(service.beforeUnlock)
    }

    @Test
    fun offItNeverHandsOverToAnInputMethodThatCannotType() {
        KaonPrefs.from(app).workBeforeUnlock = false
        idle()
        enabledKeyboards(
            ime(app.packageName, KaonInputMethodService::class.java.name, system = false),
            // a voice input that came with the phone: it cannot type a password, and would hand the field back
            ime("com.phone.voice", "com.phone.voice.VoiceIme", true, subtype("voice", auxiliary = true)),
            ime("com.phone.pen", "com.phone.pen.HandwritingIme", true, subtype("keyboard", auxiliary = true)),
            ime("com.other.keyboard", "com.other.keyboard.Ime", false, subtype("keyboard"), subtype("voice", auxiliary = true)),
        )
        locked(true)
        startService()
        val asked = mutableListOf<String>()
        service.switchKeyboard = { asked += it }
        field()
        assertEquals(listOf("com.other.keyboard/.Ime"), asked, "the one that can type, though not the phone's own")
        // with only input methods that cannot type, Kaon stays (as when it is the only keyboard)
        assertEquals(null, KaonInputMethodService.handOverTo(listOf(
            ime("com.phone.voice", "com.phone.voice.VoiceIme", true, subtype("voice", auxiliary = true)),
            ime("com.phone.voice2", "com.phone.voice2.VoiceIme", true, subtype("voice")),
        ), app.packageName))
        // one that declares no subtypes is a keyboard
        assertEquals("com.plain/.Ime", KaonInputMethodService.handOverTo(listOf(ime("com.plain", "com.plain.Ime", false)), app.packageName)?.id)
    }

    @Test
    fun offAKeyboardBroughtBackBeforeTheUnlockIsNotHandedOverAgain() {
        KaonPrefs.from(app).workBeforeUnlock = false
        idle()
        enabledKeyboards(
            ime(app.packageName, KaonInputMethodService::class.java.name, system = false),
            ime("com.phone.keyboard", "com.phone.keyboard.LatinIme", system = true),
        )
        locked(true)
        startService()
        val asked = mutableListOf<String>()
        service.switchKeyboard = { asked += it }
        field()
        assertEquals(1, asked.size)
        service.onDestroy()
        // the user picks Kaon again on the lock screen: Android starts a new service in the same process
        startService()
        service.switchKeyboard = { asked += it }
        field()
        assertEquals(1, asked.size, "handed over once per start of the phone, not once per service")
        assertTrue(service.steppingAside)
        typeText("pin1234")
        assertEquals("pin1234", text())
    }

    @Test
    fun anUnlockThatComesAfterTheServiceEndedDoesNothing() {
        locked(true)
        startService()
        field()
        service.onDestroy()
        locked(false)
        service.becomeUnlocked() // as a post of the unlock broadcast that runs after the end
        idle()
        assertTrue(service.beforeUnlock, "not built again")
        assertEquals(listOf("beforeUnlock"), made)
    }

    @Test
    fun offWithNoOtherKeyboardItStaysWithEveryDefaultSoThePhoneCanBeUnlocked() {
        KaonPrefs.from(app).workBeforeUnlock = false
        idle()
        enabledKeyboards(ime(app.packageName, KaonInputMethodService::class.java.name, system = false))
        locked(true)
        startService()
        val asked = mutableListOf<String>()
        service.switchKeyboard = { asked += it }
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertEquals(emptyList(), asked)
        typeText("pin1234")
        assertEquals("pin1234", text())
        assertEquals(KaonPrefs.Defaults.CURRENT_LAYOUT, keyboard.currentLayout!!.id)
        assertEquals(emptyList(), learned)
        assertEquals(emptyList(), AppStorage.lockedAccesses)
    }
}
