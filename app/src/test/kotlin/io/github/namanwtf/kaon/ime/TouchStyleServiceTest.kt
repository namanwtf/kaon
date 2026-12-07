package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * "Learn how you type" in the keyboard service: taps are recorded only in fields where words are learned, never in password,
 * incognito or no-suggestion fields; the setting switches both the learned key edges and the recording; a rebuilt view (fold,
 * unfold, rotation) keeps the same model.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TouchStyleServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        TouchModelStore.get(app).reset()
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun keyboard(group: ViewGroup = root) = group.getChildAt(1) as KeyboardView

    private fun attachInputConnection() {
        val ic = BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputConnection field to set")
    }

    private fun startField(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) {
        val info = EditorInfo().apply { this.inputType = inputType; this.imeOptions = imeOptions; fieldId = 3; packageName = "some.app" }
        attachInputConnection()
        service.onStartInputView(info, false)
    }

    @Test
    fun tapsAreRecordedOnlyWhereWordsAreLearned() {
        startField()
        val touch = assertNotNull(keyboard().touchKeys)
        assertTrue(touch.enabled && touch.recording, "a plain text field")

        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(touch.recording, "a password field")
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        assertFalse(touch.recording, "a visible password field")
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        assertFalse(touch.recording, "a web password field")
        startField(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(touch.recording, "an incognito field")
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertFalse(touch.recording, "a field that wants no suggestions")
        startField(InputType.TYPE_CLASS_NUMBER)
        assertFalse(touch.recording, "a number field")

        KaonPrefs.from(app).incognitoForce = true
        startField()
        assertFalse(touch.recording, "the keyboard's own incognito switch")
        KaonPrefs.from(app).incognitoForce = false
        startField()
        assertTrue(touch.recording)
    }

    @Test
    fun offUsesTheKeysOf018AndRecordsNothing() {
        KaonPrefs.from(app).learnTouch = false
        startField()
        val touch = assertNotNull(keyboard().touchKeys)
        assertFalse(touch.enabled, "the plain key edges")
        assertFalse(touch.recording, "nothing is learned")
        KaonPrefs.from(app).learnTouch = true
        startField()
        assertTrue(touch.enabled && touch.recording)
    }

    @Test
    fun aRebuiltViewKeepsTheSameModel() {
        startField()
        val touch = keyboard().touchKeys
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        val second = service.onCreateInputView() as ViewGroup
        assertSame(touch, keyboard(second).touchKeys, "the fold or unfold does not lose what was learned")
        assertEquals(0L, TouchModelStore.get(app).summary().taps)
    }
}
