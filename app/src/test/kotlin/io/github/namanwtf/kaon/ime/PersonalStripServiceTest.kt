package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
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
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * In the real service: an email field, where the strip is otherwise left empty, shows it with the learned addresses; the
 * switch off brings back the empty strip of 0.1.8; and the chips are still there after a fold or unfold.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PersonalStripServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    private val strip get() = root.getChildAt(0) as SuggestionStripView

    private val email = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        val store = KaonPrediction.personalDetails(app)
        store.clear()
        store.loaded()
        repeat(2) { store.observe(PersonalKind.EMAIL, "naman@example.com") }
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        KaonPrediction.personalDetails(app).clear()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The learned values the strip shows now, as chips. */
    private fun chips(): List<String> {
        val f = SuggestionStripView::class.java.getDeclaredField("candidates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val shown = f.get(strip) as List<Candidate>
        return shown.filter { it.kind == CandidateKind.PERSONAL }.map { it.text }
    }

    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    private fun field(inputType: Int, fieldId: Int = 1) {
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
        service.onStartInputView(EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            imeOptions = EditorInfo.IME_ACTION_NEXT
            packageName = "mail.app"
        }, false)
        idle()
    }

    @Test
    fun anEmailFieldShowsTheStripWithTheLearnedAddresses() {
        startService()
        field(email)
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(listOf("naman@example.com"), chips())
        field(InputType.TYPE_CLASS_NUMBER, fieldId = 2)
        assertEquals(View.INVISIBLE, strip.visibility, "a number field: nothing to offer, the strip is empty as before")
        assertEquals(emptyList(), chips())
        field(email, fieldId = 3)
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(listOf("naman@example.com"), chips())
    }

    @Test
    fun whileThePhoneIsLockedNothingIsOffered() {
        val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        shadowOf(keyguard).setKeyguardLocked(true)
        try {
            startService()
            field(email)
            assertEquals(emptyList(), chips())
            assertEquals(View.INVISIBLE, strip.visibility, "as in a field with nothing to offer")
            shadowOf(keyguard).setKeyguardLocked(false)
            field(email, fieldId = 2)
            assertEquals(listOf("naman@example.com"), chips())
        } finally {
            shadowOf(keyguard).setKeyguardLocked(false)
        }
    }

    @Test
    fun theStripSurvivesAFoldOrUnfold() {
        startService()
        field(email)
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        field(email)
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(listOf("naman@example.com"), chips())
    }

    @Test
    fun switchedOffTheEmailFieldIsAsIn018() {
        prefs.learnPersonal = false
        startService()
        field(email)
        assertEquals(View.INVISIBLE, strip.visibility)
        assertEquals(emptyList(), chips())
        prefs.learnPersonal = true
        idle()
        field(email, fieldId = 2)
        assertEquals(View.VISIBLE, strip.visibility, "switched on again: offered at the next field")
        assertEquals(listOf("naman@example.com"), chips())
    }
}
