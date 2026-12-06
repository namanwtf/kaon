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
