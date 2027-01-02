package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.view.inputmethod.InputMethodSubtype.InputMethodSubtypeBuilder
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.settings.KaonPrefs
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
import kotlin.test.assertTrue

/** The language on the keyboard, in the settings and in the system's subtype list must not drift apart. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LanguageStateTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var keyboard: KeyboardView
    private lateinit var strip: SuggestionStripView
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz", "fr_azerty")
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        service.switchSubtype = { _, subtype -> told += subtype.getExtraValueOf("KeyboardLayoutSet"); systemHas(subtype) }
        shadowOf(imm).setInputMethodInfoList(listOf(ownInfo()))
        selected(kaonId)
        root = service.onCreateInputView() as ViewGroup
        keyboard = root.getChildAt(1) as KeyboardView
        strip = root.getChildAt(0) as SuggestionStripView
        startField(InputType.TYPE_CLASS_TEXT)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun startField(inputType: Int) {
        val ic = BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                }
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { this.inputType = inputType }, false)
    }

    private fun subtype(layout: String): InputMethodSubtype =
        InputMethodSubtypeBuilder().setSubtypeMode("keyboard").setSubtypeExtraValue("KeyboardLayoutSet=$layout").build()

    /** The system's callback is protected; this is what it calls. */
    private fun systemAnnounces(subtype: InputMethodSubtype) {
        val m = KaonInputMethodService::class.java.getDeclaredMethod("onCurrentInputMethodSubtypeChanged", InputMethodSubtype::class.java)
        m.isAccessible = true
        m.invoke(service, subtype)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // ---- Android's side: the keyboard's subtypes, the one Android has now, and what the keyboard told it ----

    private val imm get() = app.getSystemService(InputMethodManager::class.java)
    private val layouts = listOf("en_qwerty", "de_qwertz", "fr_azerty")

    /** What the keyboard told Android, in order (the layout of each subtype it switched to). */
    private val told = ArrayList<String>()

    private fun systemHas(subtype: InputMethodSubtype?) = shadowOf(imm).setCurrentInputMethodSubtype(subtype)

    /** This keyboard as Android lists it, with a subtype per layout (InputMethodInfo's constructor for that is hidden). */
    private fun ownInfo(): InputMethodInfo {
        val ri = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = app.packageName
                name = KaonInputMethodService::class.java.name
                applicationInfo = app.applicationInfo
            }
        }
        val c = InputMethodInfo::class.java.getConstructor(
            ResolveInfo::class.java, Boolean::class.javaPrimitiveType, String::class.java, List::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
        )
        return c.newInstance(ri, false, null, layouts.map(::subtype), 0, false)
    }

    private val kaonId get() = android.content.ComponentName(app.packageName, KaonInputMethodService::class.java.name).flattenToShortString()

    /** The keyboard Android has selected ([id], as its secure setting holds it). */
    private fun selected(id: String) {
        android.provider.Settings.Secure.putString(app.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, id)
    }

    /** The keyboard hidden (another keyboard used meanwhile, say) and shown again in a new field. */
    private fun shownAgain() {
        service.onWindowHidden()
        startField(InputType.TYPE_CLASS_TEXT)
    }

    /** The field has settled: past the moment the keyboard looks at Android's subtype. */
    private fun settled() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(KaonInputMethodService.SUBTYPE_CHECK_DELAY_MS + 50))
    private val shown get() = keyboard.currentLayout!!.id

    @Test
    fun theGlobeKeyCyclesAndStoresTheLanguage() {
        assertEquals("en_qwerty", shown)
        keyboard.listener!!.onLanguageSwitch()
        assertEquals("de_qwertz", shown)
        assertEquals("de_qwertz", prefs.currentLayout)
    }

    @Test
    fun theGlobeKeyIsUntouchedByTheSpaceBarWork() {
        // several enabled languages: the key is on the letters page and cycles
        assertTrue(keyboard.currentLayout!!.keys.any { it.type == io.github.namanwtf.kaon.keyboard.KeyType.LANGUAGE_SWITCH })
        keyboard.listener!!.onLanguageSwitch()
        assertEquals("de_qwertz", shown)
        // one enabled language: a tap has nowhere to go and the language stays
        prefs.enabledLayouts = listOf("de_qwertz")
        idle()
        keyboard.listener!!.onLanguageSwitch()
        assertEquals("de_qwertz", shown)
        // deliberate change: with one language the globe key is left out (as on other keyboards), unless the user keeps it
        assertFalse(keyboard.currentLayout!!.keys.any { it.type == io.github.namanwtf.kaon.keyboard.KeyType.LANGUAGE_SWITCH })
        prefs.oneLanguageGlobe = true
        idle()
        assertTrue(keyboard.currentLayout!!.keys.any { it.type == io.github.namanwtf.kaon.keyboard.KeyType.LANGUAGE_SWITCH }, "the key as on 0.1.6")
    }

    @Test
    fun aLanguageChosenInTheSettingsReachesTheOpenKeyboard() {
        prefs.currentLayout = "fr_azerty"
        idle()
        assertEquals("fr_azerty", shown)
    }

    @Test
    fun resetAllBringsTheOpenKeyboardBackToTheDefaultLanguage() {
        keyboard.listener!!.onLanguageSwitch()
        assertEquals("de_qwertz", shown)
        prefs.resetAll()
        idle()
        assertEquals("en_qwerty", shown, "the live language follows the reset")
        assertEquals("en_qwerty", prefs.currentLayout)
    }

    @Test
    fun aChoiceInTheSystemPickerSwitchesTheLanguage() {
        systemAnnounces(subtype("fr_azerty"))
        assertEquals("fr_azerty", shown)
        assertEquals("fr_azerty", prefs.currentLayout)
    }

    @Test
    fun theSystemsLateAnswerToAnEarlierGlobeTapIsNotTakenForAChoice() {
        keyboard.listener!!.onLanguageSwitch() // en -> de, announced to the system
        keyboard.listener!!.onLanguageSwitch() // de -> fr before the system answered the first one
        assertEquals("fr_azerty", shown)
        systemAnnounces(subtype("de_qwertz")) // the answer for the first tap arrives
        assertEquals("fr_azerty", shown, "the user's last tap wins")
        systemAnnounces(subtype("fr_azerty"))
        assertEquals("fr_azerty", shown)
    }

    /** The strip's and the whole keyboard's measured heights, in pixels, on a 1080 px wide screen. */
    private fun measured(): Pair<Int, Int> {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return strip.measuredHeight to root.measuredHeight
    }

    @Test
    fun theStripKeepsItsSpaceInFieldsWithoutSuggestions() {
        startField(InputType.TYPE_CLASS_TEXT)
        val (stripHeight, total) = measured()
        assertEquals(View.VISIBLE, strip.visibility, "a plain text field shows the strip")
        assertTrue(stripHeight > 0 && total > stripHeight)

        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        assertEquals(View.INVISIBLE, strip.visibility)
        assertEquals(stripHeight to total, measured(), "hidden but still measured: the keyboard keeps one height")

        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        assertEquals(View.INVISIBLE, strip.visibility)
        assertEquals(stripHeight to total, measured())
    }

    @Test
    fun shownAgainWithAStaleSubtypeTheKeyboardKeepsItsLanguageAndTellsAndroid() {
        keyboard.listener!!.onLanguageSwitch() // en -> de, told to Android
        assertEquals(listOf("de_qwertz"), told)
        settled()
        told.clear()
        // another keyboard was used; back on this one, Android has a subtype of its own choosing (the phone's language) and
        // does not say so: the keyboard keeps the user's language and tells Android once the field has settled
        systemHas(subtype("en_qwerty"))
        shownAgain()
        assertEquals("de_qwertz", shown)
        assertEquals(emptyList(), told, "not before the field has settled")
        settled()
        assertEquals(listOf("de_qwertz"), told)
        assertEquals("de_qwertz", shown)
        assertEquals("de_qwertz", prefs.currentLayout)
        // later, Android passes on a pick in its own picker: a change like any other, taken as before (telling Android the
        // keyboard's language just now opened no window in which Android's answers are ignored)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1600))
        systemAnnounces(subtype("en_qwerty").also(::systemHas))
        assertEquals("en_qwerty", shown)
        assertEquals("en_qwerty", prefs.currentLayout)
    }

    @Test
    fun aSubtypeChangeAndroidPassesOnAsTheKeyboardIsShownIsTakenAndNotToldBack() {
        systemHas(subtype("en_qwerty"))
        shownAgain()
        // the user picked French in Android's picker, and Android says so just after the field started
        systemAnnounces(subtype("fr_azerty").also(::systemHas))
        settled()
        assertEquals("fr_azerty", shown)
        assertEquals("fr_azerty", prefs.currentLayout)
        assertEquals(emptyList(), told)
    }

    @Test
    fun androidsSubtypeIsLookedAtOncePerShowingAndOnlyToldWhenItDiffers() {
        systemHas(subtype("en_qwerty"))
        shownAgain()
        settled()
        assertEquals(emptyList(), told, "Android already has the keyboard's language")
        // more fields while the keyboard stays on screen: no look at all, even with Android out of step
        systemHas(subtype("fr_azerty"))
        startField(InputType.TYPE_CLASS_TEXT)
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        settled()
        assertEquals(emptyList(), told)
        assertEquals("en_qwerty", shown)
    }

    @Test
    fun backFromAnotherKeyboardWithoutAHiddenWindowAndroidIsStillTold() {
        keyboard.listener!!.onLanguageSwitch() // en -> de, told to Android
        settled()
        told.clear()
        // a quick switch to another keyboard and back: Android unbinds and binds the editor again, resets its subtype to one of
        // its own choosing and never hides this keyboard's window (E2E, SubtypeFollowTest)
        service.onUnbindInput()
        systemHas(subtype("en_qwerty"))
        service.onBindInput()
        startField(InputType.TYPE_CLASS_TEXT)
        assertEquals("de_qwertz", shown)
        assertEquals(emptyList(), told, "not before the field has settled")
        settled()
        assertEquals(listOf("de_qwertz"), told)
        assertEquals("de_qwertz", prefs.currentLayout)
        // and once only: more fields in the same editor look no more
        told.clear()
        systemHas(subtype("fr_azerty"))
        startField(InputType.TYPE_CLASS_TEXT)
        settled()
        assertEquals(emptyList(), told)
    }

    @Test
    fun aFreshKeyboardDrawsTheStoredLanguageAndTellsAndroidNotTheOtherWayRound() {
        // the user chose German; Android, which made the keyboard anew, still has English
        prefs.currentLayout = "de_qwertz"
        idle()
        told.clear()
        systemHas(subtype("en_qwerty"))
        service.onDestroy()
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        service.switchSubtype = { _, subtype -> told += subtype.getExtraValueOf("KeyboardLayoutSet"); systemHas(subtype) }
        root = service.onCreateInputView() as ViewGroup
        keyboard = root.getChildAt(1) as KeyboardView
        startField(InputType.TYPE_CLASS_TEXT)
        assertEquals("de_qwertz", shown)
        settled()
        assertEquals(listOf("de_qwertz"), told)
        assertEquals("de_qwertz", prefs.currentLayout)
    }

    @Test
    fun aStoredLanguageTheKeyboardDidNotHearOfIsDrawnAtTheNextFieldAndToldToAndroid() {
        // stored while the keyboard was not listening (it was being made anew): the next field starts in it, not in the
        // language the keyboard had, and Android is told it
        settled()
        told.clear()
        systemHas(subtype("en_qwerty"))
        val listener = KaonInputMethodService::class.java.getDeclaredField("prefListener").apply { isAccessible = true }.get(service)
        val p = KaonInputMethodService::class.java.getDeclaredField("prefs").apply { isAccessible = true }.get(service) as KaonPrefs
        val remove = KaonPrefs::class.java.methods.first { it.name == "removeListener" }
        val add = KaonPrefs::class.java.methods.first { it.name == "addListener" }
        remove.invoke(p, listener)
        prefs.currentLayout = "fr_azerty"
        idle()
        add.invoke(p, listener)
        assertEquals("en_qwerty", shown, "nothing heard yet")
        shownAgain()
        assertEquals("fr_azerty", shown)
        settled()
        assertEquals(listOf("fr_azerty"), told)
        // and a pick in Android's picker afterwards is still taken and stored
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1600))
        systemAnnounces(subtype("de_qwertz").also(::systemHas))
        assertEquals("de_qwertz", shown)
        assertEquals("de_qwertz", prefs.currentLayout)
    }

    @Test
    fun androidIsNeverToldWhileAnotherKeyboardIsSelectedOrTheLockScreenIsHandedToOne() {
        keyboard.listener!!.onLanguageSwitch() // en -> de
        settled()
        told.clear()
        systemHas(subtype("en_qwerty"))
        // the user switched to another keyboard just as this one was shown: telling Android a subtype of this keyboard would
        // select it again
        shownAgain()
        selected("com.example.other/.OtherKeyboard")
        settled()
        assertEquals(emptyList(), told)
        // before the first unlock with "Work before first unlock" off, Kaon hands the field to another keyboard
        selected(kaonId)
        KaonInputMethodService::class.java.getDeclaredField("steppingAside").apply { isAccessible = true }.setBoolean(service, true) // its setter is the unlock check's
        shownAgain()
        settled()
        assertEquals(emptyList(), told)
        assertEquals("de_qwertz", shown)
    }

    @Test
    fun aLanguageChosenWhileTheKeyboardIsHiddenIsAnnouncedSoALateSystemAnswerCannotRevertIt() {
        service.onWindowHidden()
        prefs.currentLayout = "fr_azerty"
        idle()
        assertEquals("fr_azerty", shown)
        systemAnnounces(subtype("en_qwerty")) // the system still has the old subtype and says so
        assertEquals("fr_azerty", shown)
        assertEquals("fr_azerty", prefs.currentLayout)
    }
}
