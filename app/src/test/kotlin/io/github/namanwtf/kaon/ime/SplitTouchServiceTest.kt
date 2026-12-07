package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SplitLayouts
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.keyboard.touch.TouchKeys
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Learn how you type" with the split keyboard in the keyboard service: unfolded, the touch model uses the split keyboard's
 * own profile (layout, geometry variant and width); a fold and an unfold rebuild the view and each screen gets its profile
 * back as it was; password and incognito fields record nothing on the split keyboard either.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w840dp-h700dp")
class SplitTouchServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private val text: Editable = Editable.Factory.getInstance().newEditable("")
    private val store get() = TouchModelStore.get(app)

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).themeMode = ThemeMode.LIGHT
        store.loadNow()
        store.reset()
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        store.reset()
    }

    private fun keyboard() = root.getChildAt(1) as KeyboardView
    private fun touch(): TouchKeys = assertNotNull(keyboard().touchKeys)

    private fun startField(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) {
        val ic = object : BaseInputConnection(root, true) {
            override fun getEditable(): Editable = text
        }
        var c: Class<*>? = service.javaClass
        var set = false
        while (c != null && !set) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true; f.set(service, ic); set = true
            }
            c = c.superclass
        }
        check(set)
        service.onStartInputView(
            EditorInfo().apply { this.inputType = inputType; this.imeOptions = imeOptions; fieldId = 3; packageName = "some.app" },
            false,
        )
    }

    private fun screen(widthDp: Int, heightDp: Int, first: Boolean = false) {
        if (!first) {
            RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp")
            service.onConfigurationChanged(Configuration(app.resources.configuration))
        }
        root = service.onCreateInputView() as ViewGroup
        startField()
        measure(widthDp)
    }

    private fun measure(widthDp: Int) {
        val w = (widthDp * app.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    /** The profile the keyboard on screen learns under, as the split keyboard's contract names it. */
    private fun expected(): String {
        val kv = keyboard()
        val width = kv.width / app.resources.displayMetrics.density
        return TouchKeys.profileNameFor(kv.currentLayout!!.id, width, kv.geometryVariant)
    }

    private fun learn(profile: String, dy: Float) {
        val m = store.model
        val p = m.profile(profile)
        for (c in "qwertyuiopasdfghjklzxcvbnm") repeat(20) { m.learn(p, c.toString(), 0f, dy) }
    }

    @Test
    fun eachScreenKeepsItsOwnProfileThroughFoldsAndUnfolds() {
        screen(840, 700, first = true)
        assertTrue(keyboard().isSplit)
        val split = assertNotNull(touch().currentProfile)
        assertEquals(expected(), split)
        assertTrue(split.contains("|${SplitLayouts.VARIANT_SPLIT_REPEAT}."), split)
        learn(split, 0.3f)
        val splitTaps = store.model.find(split)!!.taps

        screen(411, 891) // folded: the cover screen, a new view, whole
        assertFalse(keyboard().isSplit)
        val outer = assertNotNull(touch().currentProfile)
        assertEquals(expected(), outer)
        assertTrue(outer.contains("|${SplitLayouts.VARIANT_FULL}."), outer)
        assertNotEquals(split, outer)
        learn(outer, -0.3f)

        screen(840, 700) // unfolded again
        assertTrue(keyboard().isSplit)
        assertEquals(split, touch().currentProfile, "the split profile again")
        assertEquals(splitTaps, store.model.find(split)!!.taps)
        screen(411, 891)
        assertEquals(outer, touch().currentProfile, "and the cover screen's")
        assertEquals(TouchModelStore.Summary(2, 2L * 26 * 20), store.summary(), "two keyboards in the settings")
    }

    @Test
    fun theProfileFollowsTheFieldsKeys() {
        screen(840, 700, first = true)
        val text = touch().currentProfile
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        measure(840)
        assertTrue(keyboard().isSplit)
        assertEquals(expected(), touch().currentProfile)
        assertNotEquals(text, touch().currentProfile, "an email field's keys are another arrangement")
        startField()
        measure(840)
        assertEquals(text, touch().currentProfile)
    }

    /** Taps the letters of [word] on the keyboard on screen, with real touches (the first copy of a repeated key). */
    private fun tapWord(word: String) {
        val kv = keyboard()
        var t = 50_000L
        for (c in word) {
            val l = kv.currentLayout!!
            val i = l.keys.indices.first { l.keys[it].type == KeyType.LETTER && l.keys[it].text.equals(c.toString(), ignoreCase = true) }
            val r = Rect().also { assertTrue(kv.keyRect(i, it)) }
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val e = MotionEvent.obtain(t, if (action == MotionEvent.ACTION_UP) t + 40 else t, action, r.exactCenterX() + 3f, r.exactCenterY(), 0)
                kv.dispatchTouchEvent(e)
                e.recycle()
            }
            t += 400
        }
    }

    @Test
    fun passwordAndIncognitoFieldsRecordNothingOnTheSplitKeyboard() {
        screen(840, 700, first = true)
        for ((what, field) in listOf(
            "a password field" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) to 0,
            "an incognito field" to InputType.TYPE_CLASS_TEXT to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        ).map { (a, b) -> a.first to (a.second to b) }) {
            startField(field.first, field.second)
            measure(840)
            assertTrue(keyboard().isSplit, what)
            assertFalse(touch().recording, what)
            tapWord("hello")
            touch().onWordEnded("hello", asTyped = true, known = true)
            tapWord("world")
            touch().onInputFinished()
            assertTrue(store.model.isEmpty, "$what: nothing learned")
        }
        KaonPrefs.from(app).incognitoForce = true
        startField()
        measure(840)
        assertFalse(touch().recording, "the keyboard's own incognito switch")
        tapWord("hello")
        touch().onWordEnded("hello", asTyped = true, known = true)
        tapWord("world")
        touch().onInputFinished()
        assertTrue(store.model.isEmpty, "incognito switch: nothing learned")
    }

    @Test
    fun aViewLeftBehindByAFoldDoesNotTakeTheTouchModelBack() {
        screen(840, 700, first = true)
        val oldRoot = root
        val oldKeyboard = keyboard()
        screen(411, 891) // folded: a new view
        val outer = assertNotNull(touch().currentProfile)
        // the old view is measured once more, at another width, while its window goes away
        val w = (700 * app.resources.displayMetrics.density).toInt()
        oldRoot.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        oldRoot.layout(0, 0, oldRoot.measuredWidth, oldRoot.measuredHeight)
        assertEquals(outer, touch().currentProfile, "the keyboard on screen keeps its profile and its keys")
        assertEquals(null, oldKeyboard.touchKeys)
    }
}
