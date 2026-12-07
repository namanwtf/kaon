package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickPredictors
import io.github.namanwtf.kaon.gesture.FlickWord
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

/** The flick-up words of an open field must appear when the setting that needs them is switched on, not only at the next field. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FlickPrepareOnSettingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var prefs: KaonPrefs
    private val prepared = ArrayList<String>()
    private val fillEveryKey = ArrayList<Boolean>()

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        FlickPredictors.factory = {
            object : FlickPredictor {
                override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = emptyList()
                override fun prepare(languageId: String) {
                    prepared += languageId
                }
                override fun setFillEveryKey(on: Boolean) {
                    fillEveryKey += on
                }
            }
        }
        prefs = KaonPrefs.from(app)
        prefs.gestureFlickUp = false
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        val root = service.onCreateInputView() as ViewGroup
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
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }, false)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        FlickPredictors.factory = { KaonPrediction.flickPredictor(it) }
    }

    @Test
    fun switchingFlickWordsOnInAnOpenFieldPreparesThePredictor() {
        assertEquals(emptyList(), prepared, "off: nothing was prepared when the field started")
        prefs.gestureFlickUp = true
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("en_qwerty"), prepared)
        prefs.gestureFlickUpHints = false // another setting: no second preparation
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("en_qwerty"), prepared)
    }

    @Test
    fun theFillEveryKeySettingReachesThePredictor() {
        assertEquals(false, fillEveryKey.last(), "off by default: the contextual words")
        prefs.gestureFlickFillEveryKey = true
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, fillEveryKey.last())
        prefs.gestureFlickFillEveryKey = false
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, fillEveryKey.last())
    }

    @Test
    fun switchingSuggestionsOnInAnOpenFieldPreparesThePredictorToo() {
        prefs.gestureFlickUp = true
        prefs.suggestions = false
        shadowOf(Looper.getMainLooper()).idle()
        prepared.clear()
        prefs.suggestions = true
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("en_qwerty"), prepared)
    }
}
