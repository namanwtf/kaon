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
import io.github.namanwtf.kaon.personal.PersonalKind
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

/**
 * In the real service: switching the language inside an address field does not count what is half typed there ("221B Baker")
 * as a use of a personal detail; only leaving the field (or its action) counts the value it then holds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersonalLanguageSwitchTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).enabledLayouts = listOf("en_qwerty", "de_qwertz")
        val store = KaonPrediction.personalDetails(app)
        store.clear()
        store.loaded()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        KaonPrediction.personalDetails(app).clear()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val logic: InputLogic
        get() = KaonInputMethodService::class.java.getDeclaredField("logic").apply { isAccessible = true }.get(service) as InputLogic

    private fun setLanguage(id: String) {
        KaonInputMethodService::class.java.getDeclaredMethod("setLanguage", String::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(service, id, false)
        idle()
    }

    private fun openAddressField(fieldId: Int) {
        val c = BaseInputConnection(root, true)
        var k: Class<*>? = service.javaClass
        outer@ while (k != null) {
            for (f in k.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, c)
                    break@outer
                }
            }
            k = k.superclass
        }
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS
            this.fieldId = fieldId
            imeOptions = EditorInfo.IME_ACTION_NEXT
            packageName = "shop.app"
        }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
        idle()
    }

    @Test
    fun aLanguageSwitchInsideTheFieldCountsNoUse() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        for (visit in 1..2) {
            openAddressField(visit)
            type("221B Baker")
            setLanguage(if (visit == 1) "de_qwertz" else "en_qwerty") // the globe key, in the middle of the address
            type(" Street")
            service.onFinishInputView(true)
            service.onFinishInput()
            idle()
        }
        val learned = KaonPrediction.personalDetails(app).all().filter { it.kind == PersonalKind.ADDRESS }.map { it.value }
        assertEquals(listOf("221B Baker Street"), learned, "the half-typed address was not counted at the switch")
    }
}
