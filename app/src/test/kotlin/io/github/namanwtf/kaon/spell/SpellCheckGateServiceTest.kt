package io.github.namanwtf.kaon.spell

import android.app.Application
import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.KaonInputMethodService
import io.github.namanwtf.kaon.ime.KaonPrediction
import io.github.namanwtf.kaon.ime.StubSuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionProviders
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real keyboard service tells the spell checker which fields are private (incognito, password, Kaon's incognito switch)
 * and whether it runs; nothing else, and the spell checker then answers nothing in such a field.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellCheckGateServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun field(inputType: Int, imeOptions: Int = 0) = EditorInfo().also {
        it.inputType = inputType
        it.imeOptions = imeOptions
        it.packageName = "com.example.chat"
    }

    @Test
    fun privateFieldsAreToldAndOthersAreNot() {
        val controller = Robolectric.buildService(KaonInputMethodService::class.java).create()
        val service = controller.get()
        val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        service.onStartInput(field(text), false)
        assertFalse(SpellCheckGate.privateField)
        service.onStartInput(field(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), false)
        assertTrue(SpellCheckGate.privateField, "an incognito field")
        service.onStartInput(field(text), false)
        assertFalse(SpellCheckGate.privateField)
        service.onStartInput(field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD), false)
        assertTrue(SpellCheckGate.privateField, "a password field")
        service.onStartInput(field(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD), false)
        assertTrue(SpellCheckGate.privateField, "a PIN field")
        KaonPrefs.from(app).incognitoForce = true
        service.onStartInput(field(text), false)
        assertTrue(SpellCheckGate.privateField, "Kaon's own incognito switch")
        KaonPrefs.from(app).incognitoForce = false
        service.onStartInput(field(text), false)
        assertFalse(SpellCheckGate.privateField)
        service.onStartInput(field(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), false)
        controller.destroy()
        assertFalse(SpellCheckGate.privateField, "no field of the keyboard is current once it has ended")
    }

    @Test
    fun theIncognitoSwitchChangedInTheMiddleOfAFieldShutsAndOpensTheGateAtOnce() {
        val controller = Robolectric.buildService(KaonInputMethodService::class.java).create()
        val service = controller.get()
        val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        service.onStartInput(field(text), false)
        assertFalse(SpellCheckGate.privateField)
        // the switch on (the settings screen, or the toolbar: both store it), no new field: shut before anything is posted
        KaonPrefs.from(app).incognitoForce = true
        assertTrue(SpellCheckGate.privateField, "Kaon's incognito switch turned on in the middle of a field")
        KaonPrefs.from(app).incognitoForce = false
        assertFalse(SpellCheckGate.privateField, "and off again")
        // a field that is private by itself stays shut when the switch goes off
        service.onStartInput(field(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), false)
        KaonPrefs.from(app).incognitoForce = true
        KaonPrefs.from(app).incognitoForce = false
        assertTrue(SpellCheckGate.privateField, "an incognito field is private whatever the switch")
        controller.destroy()
        assertFalse(SpellCheckGate.privateField)
    }

    @Test
    fun theCheckerAnswersNothingWhileTheGateIsShut() {
        val controller = Robolectric.buildService(KaonInputMethodService::class.java).create()
        controller.get().onStartInput(field(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), false)
        val lexicons = object : SpellLexicons {
            override fun enabledLanguages() = listOf("en")
            override fun lexicon(plan: SpellLanguages.Plan): SpellLexicon? = throw AssertionError("nothing may be looked up in a private field")
        }
        val checker = KaonSpellChecker(lexicons) // the default gate: SpellCheckGate
        assertTrue(checker.checkSentences(listOf("smple text"), "en_US", 5).single().isEmpty())
        controller.destroy()
    }
}
