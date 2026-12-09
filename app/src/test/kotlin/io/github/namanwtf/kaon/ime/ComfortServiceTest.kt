package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LightMode
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.settings.KaonPrefs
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

/** The comfort settings inside the real service: the lighter keyboard, the letter size and the language of each app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComfortServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))
    private val appLanguages get() = AppLanguages.from(app)

    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val panel get() = root.getChildAt(2) as EmojiPanelView
    private val strip: SuggestionStripView get() = findStrip(root)!!

    private fun findStrip(v: android.view.View): SuggestionStripView? {
        if (v is SuggestionStripView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findStrip(v.getChildAt(i))?.let { return it }
        return null
    }

    private val oldExecutor = EmojiHooks.executorFactory
    private val oldProbe = EmojiHooks.probeFactory

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(AppLanguages.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        EmojiHooks.executorFactory = { EmojiTestSupport.direct }
        EmojiHooks.probeFactory = { EmojiTestSupport.FakeProbe() }
        prefs = KaonPrefs.from(app)
        power.setIsPowerSaveMode(false)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        EmojiHooks.executorFactory = oldExecutor
        EmojiHooks.probeFactory = oldProbe
    }

    private fun boot() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    private fun startField(
        pkg: String = "some.app",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        imeOptions: Int = 0,
        fieldId: Int = 3,
    ) {
        val ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { this.inputType = inputType; this.imeOptions = imeOptions; this.fieldId = fieldId; packageName = pkg }, false)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // ---- the lighter keyboard ----

    @Test
    fun withBatterySaverOffEverythingIsAsIn0113() {
        prefs.sound = true
        boot()
        startField()
        assertFalse(keyboard.lightMode)
        assertTrue(keyboard.keyPreviewEnabled)
        assertTrue(keyboard.feedback.haptics)
        assertTrue(keyboard.feedback.sound)
        assertTrue(strip.longPressHaptics)
    }

    @Test
    fun batterySaverMakesTheKeyboardLighterAndOffKeepsItAsItWas() {
        prefs.sound = true
        power.setIsPowerSaveMode(true)
        boot()
        startField()
        assertTrue(keyboard.lightMode)
        assertFalse(keyboard.keyPreviewEnabled, "no key bubbles")
        assertFalse(keyboard.feedback.haptics, "no vibration")
        assertFalse(keyboard.feedback.sound, "no sound")
        assertFalse(strip.longPressHaptics, "no buzz on holding a suggestion")
        // the user's own choices are kept: Off restores them at once
        prefs.lightMode = LightMode.OFF.id
        idle()
        assertFalse(keyboard.lightMode)
        assertTrue(keyboard.keyPreviewEnabled && keyboard.feedback.haptics && keyboard.feedback.sound && strip.longPressHaptics)
        assertTrue(prefs.sound && prefs.haptics && prefs.keyPreview, "the settings themselves never change")
    }

    @Test
    fun holdingASuggestionBuzzesAsIn0113ExceptOnTheLighterKeyboard() {
        boot()
        startField()
        for (haptics in listOf(true, false)) for (light in listOf(LightMode.OFF, LightMode.ALWAYS)) {
            prefs.haptics = haptics
            prefs.lightMode = light.id
            idle()
            // 0.1.13 asked for the long-press buzz whatever "Vibrate on key press" was (the system setting decides): only the
            // lighter keyboard stops it
            assertEquals(light == LightMode.OFF, strip.longPressHaptics, "haptics=$haptics light=${light.id}")
        }
    }

    @Test
    fun alwaysIsLightWithoutBatterySaver() {
        prefs.lightMode = LightMode.ALWAYS.id
        boot()
        startField()
        assertTrue(keyboard.lightMode)
        assertFalse(keyboard.feedback.haptics)
    }

    @Test
    fun batterySaverTurnedOnIsSeenWhenTheNextFieldStarts() {
        boot()
        startField()
        assertFalse(keyboard.lightMode)
        power.setIsPowerSaveMode(true)
        startField(fieldId = 4)
        assertTrue(keyboard.lightMode)
    }

    // ---- letter size ----

    @Test
    fun theLetterSizeReachesTheKeysAndTheEmojiPanel() {
        boot()
        startField()
        assertEquals(100, keyboard.labelSizePercent)
        assertEquals(100, panel.labelSizePercent)
        prefs.keyLabelSize = 130
        idle()
        assertEquals(130, keyboard.labelSizePercent)
        assertEquals(130, panel.labelSizePercent)
    }

    // ---- the language of each app ----

    private fun twoLanguages() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        prefs.currentLayout = "en_qwerty"
    }

    @Test
    fun offByDefaultNothingIsRemembered() {
        twoLanguages()
        boot()
        startField("chat.app")
        service.onLanguageSwitch()
        assertEquals("de_qwertz", prefs.currentLayout)
        assertEquals(0, appLanguages.count())
        startField("mail.app")
        service.onLanguageSwitch()
        startField("chat.app")
        assertEquals("en_qwerty", prefs.currentLayout, "the keyboard keeps the last language, as in 0.1.13")
    }

    @Test
    fun eachAppOpensInItsOwnLanguage() {
        twoLanguages()
        prefs.rememberAppLanguage = true
        boot()
        startField("chat.app")
        service.onLanguageSwitch()
        assertEquals("de_qwertz", prefs.currentLayout)
        startField("mail.app")
        assertEquals("de_qwertz", prefs.currentLayout, "an app with nothing remembered keeps what is showing")
        service.onLanguageSwitch()
        assertEquals("en_qwerty", prefs.currentLayout)
        startField("chat.app")
        assertEquals("de_qwertz", prefs.currentLayout)
        startField("mail.app")
        assertEquals("en_qwerty", prefs.currentLayout)
        // only the app's name and the layout are kept
        assertEquals(listOf("mail.app" to "en_qwerty", "chat.app" to "de_qwertz"), appLanguages.all())
    }

    @Test
    fun incognitoAndPasswordFieldsNeitherRememberNorApply() {
        twoLanguages()
        prefs.rememberAppLanguage = true
        appLanguages.remember("chat.app", "de_qwertz")
        boot()
        // an incognito field of the app: the remembered language is not used, and a switch there is not kept
        startField("chat.app", imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertEquals("en_qwerty", prefs.currentLayout)
        service.onLanguageSwitch()
        startField("secret.app", imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        service.onLanguageSwitch()
        assertNull(appLanguages.languageFor("secret.app"))
        startField("bank.app", inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        service.onLanguageSwitch()
        assertNull(appLanguages.languageFor("bank.app"))
        // "Never learn" (Kaon's own incognito) too
        prefs.incognitoForce = true
        startField("notes.app")
        service.onLanguageSwitch()
        assertNull(appLanguages.languageFor("notes.app"))
        assertEquals(1, appLanguages.count())
    }

    @Test
    fun aLanguageNoLongerInUseIsNotOpened() {
        twoLanguages()
        prefs.rememberAppLanguage = true
        appLanguages.remember("chat.app", "fr_azerty")
        boot()
        startField("chat.app")
        assertEquals("en_qwerty", prefs.currentLayout)
    }

    @Test
    fun kaonsOwnSettingsAreNeverRemembered() {
        twoLanguages()
        prefs.rememberAppLanguage = true
        boot()
        startField(app.packageName)
        service.onLanguageSwitch()
        assertNull(appLanguages.languageFor(app.packageName))
    }
}
