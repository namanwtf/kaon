package io.github.namanwtf.kaon.keyboard.custom

import android.app.Application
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
import io.github.namanwtf.kaon.ime.KaonInputMethodService
import io.github.namanwtf.kaon.ime.KaonPrediction
import io.github.namanwtf.kaon.ime.StubSuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionProviders
import io.github.namanwtf.kaon.ime.swipe.SwipeLayouts
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
 * A custom layout on the real keyboard: swipe typing reads its key geometry; the service shows it, follows an edit and a
 * delete (to its base layout); before the first unlock after a restart it types the base layout and opens nothing of the app's
 * credential-encrypted storage, and the custom layout comes back once the phone is unlocked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomLayoutKeyboardTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val strictBefore = AppStorage.strict
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        AppStorage.strict = true
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        File(app.filesDir, CustomLayoutStore.DIR).deleteRecursively()
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        SuggestionProviders.beforeUnlock = { StubSuggestionProvider() }
    }

    @After
    fun tearDown() {
        locked(false)
        File(app.filesDir, CustomLayoutStore.DIR).deleteRecursively()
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

    /** English with q replaced by a wide ŋ, and ø at the end of the top row. */
    private fun myEnglish(top: String = "ŋ"): LayoutDraft {
        val d = LayoutDraft.copyOf("en_qwerty", AssetLayoutSource(app.assets).read("en_qwerty")!!, "English (Custom)")
        return d.withKey(0, 0, DraftKey.character(top, width = 2f)).insertKey(0, 10, DraftKey.character("ø"))
    }

    private fun saveAndUse(draft: LayoutDraft): String {
        val id = CustomLayoutStore.of(app)!!.save(draft)!!
        val p = KaonPrefs.from(app)
        p.enabledLayouts = listOf("en_qwerty", id)
        p.currentLayout = id
        idle()
        return id
    }

    // ---- swipe typing reads the edited geometry ----

    @Test
    fun swipeTypingGetsTheKeysOfTheCustomLayout() {
        val id = CustomLayoutStore.of(app)!!.save(myEnglish())!!
        val layout = UserLayouts.repository(app).get(id)
        var seen: LetterKeyGeometry? = null
        val view = KeyboardView(app)
        view.swipeHost = object : SwipeTypingHost {
            override fun isEnabled() = true
            override fun onLetterKeys(geometry: LetterKeyGeometry) { seen = geometry }
            override fun onStrokeStart(x: Float, y: Float, timeMs: Long) {}
            override fun onStrokePoint(x: Float, y: Float, timeMs: Long) {}
            override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean = false
            override fun onStrokeCancel() {}
        }
        view.setLayout(layout)
        view.measure(View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val g = assertNotNull(seen, "the view published its letter keys")
        assertEquals(id, g.layoutId)
        assertEquals(layout.letters, g.letters)
        assertEquals("ŋ", g.letters[0])
        assertEquals("ø", g.letters[10])
        assertFalse("q" in g.letters)
        val wide = g.right[0] - g.left[0]
        val normal = g.right[1] - g.left[1]
        assertTrue(wide > normal * 1.8f, "the wider key is wider for swipe typing too: $wide vs $normal")
        val swipe = assertNotNull(SwipeLayouts.fromGeometry(g), "swipe typing can use it")
        assertTrue('ŋ' in swipe.letters && 'ø' in swipe.letters && 'q' !in swipe.letters, "the swipe engine's keys are the custom layout's")
    }

    // ---- before the first unlock ----

    @Test
    fun beforeTheUnlockACustomLayoutReadsAsItsBaseAndNothingIsOpened() {
        val id = CustomLayoutStore.of(app)!!.save(myEnglish())!!
        locked(true)
        val source = UserLayouts.source(app)
        assertEquals(AssetLayoutSource(app.assets).ids(), source.ids(), "the user's own layouts are not listed")
        assertEquals(AssetLayoutSource(app.assets).read("en_qwerty"), source.read(id))
        assertEquals(null, CustomLayoutStore.of(app))
        assertEquals(emptyList(), AppStorage.lockedAccesses)
    }

    // ---- the keyboard ----

    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    private fun field() {
        val ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 1; packageName = "chat.app" }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
    }

    private fun shownKeyboard(): KeyboardView {
        val f = KaonInputMethodService::class.java.getDeclaredField("container").apply { isAccessible = true }
        return (f.get(service) as ViewGroup).getChildAt(1) as KeyboardView
    }

    private fun topRow(): List<String> = shownKeyboard().currentLayout!!.rows[0].keys.map { it.text }

    @Test
    fun theKeyboardTypesTheCustomLayoutFollowsAnEditAndFallsBackToTheBaseOnDelete() {
        val id = saveAndUse(myEnglish())
        startService()
        field()
        assertEquals(id, shownKeyboard().currentLayout!!.id)
        assertEquals("ŋ", topRow().first())
        assertEquals("ø", topRow().last())
        // edited in Settings while the keyboard is up
        CustomLayoutStore.of(app)!!.save(myEnglish(top = "þ"), id)
        idle()
        assertEquals("þ", topRow().first())
        // deleted: its base takes its place, in the settings and on the keyboard
        UserLayouts.delete(app, KaonPrefs.from(app), id)
        idle()
        val p = KaonPrefs.from(app)
        assertEquals(listOf("en_qwerty"), p.enabledLayouts)
        assertEquals("en_qwerty", p.currentLayout)
        field()
        assertEquals("en_qwerty", shownKeyboard().currentLayout!!.id)
        assertEquals("q", topRow().first())
        service.onDestroy()
    }

    @Test
    fun beforeTheUnlockTheKeyboardTypesTheBaseLayoutAndTheCustomOneAfter() {
        val id = saveAndUse(myEnglish())
        locked(true)
        startService()
        field()
        assertTrue(service.beforeUnlock)
        assertEquals(id, shownKeyboard().currentLayout!!.id, "the layout the user chose, as far as it can be read")
        assertEquals("q", topRow().first(), "its base layout's keys")
        assertEquals(emptyList(), AppStorage.lockedAccesses, "nothing of the credential-encrypted storage was opened")
        locked(false)
        service.becomeUnlocked()
        idle()
        field()
        assertEquals("ŋ", topRow().first(), "the user's own keys once the phone is unlocked")
        service.onDestroy()
    }
}
