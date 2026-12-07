package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.text.Editable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.SplitLayouts
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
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
import kotlin.test.assertTrue

/**
 * Folding and unfolding with the split keyboard: the system builds the input view again for each screen; the new view is
 * split on the unfolded screen and whole on the cover screen, on the page the user was on, and the text typed so far stays.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w840dp-h700dp")
class SplitRecreationTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private val text: Editable = Editable.Factory.getInstance().newEditable("")

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).themeMode = ThemeMode.LIGHT
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun keyboard() = root.getChildAt(1) as KeyboardView

    /** The same editor all along, as an app's text field outlives the keyboard's window. */
    private fun startField(restarting: Boolean = false) {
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
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, restarting)
    }

    /** The system rebuilds the window for a screen of [widthDp] x [heightDp]. */
    private fun screen(widthDp: Int, heightDp: Int) {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp")
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField()
        measure(widthDp)
    }

    private fun measure(widthDp: Int) {
        val w = (widthDp * app.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun type(s: String) {
        val kv = keyboard()
        for (ch in s) {
            val key = kv.currentLayout!!.keys.first { it.type == KeyType.LETTER && it.text == ch.toString() }
            kv.listener!!.onText(ch.toString(), key, false)
        }
    }

    @Test
    fun foldingAndUnfoldingSwitchesBetweenSplitAndWholeAndKeepsTheTextAndThePage() {
        root = service.onCreateInputView() as ViewGroup
        startField()
        measure(840)
        assertTrue(keyboard().isSplit, "the unfolded screen splits by default (Automatic)")
        val variant = keyboard().geometryVariant
        val ids = keyboard().currentLayout!!.keys.indices.map { keyboard().touchKeyId(it) }
        type("hel")

        screen(411, 891) // folded: the cover screen
        assertFalse(keyboard().isSplit, "whole on the cover screen")
        type("lo")
        keyboard().listener!!.onLayerSwitch(LayerKind.SYMBOLS1)

        screen(840, 700) // unfolded again
        assertTrue(keyboard().isSplit)
        keyboard().listener!!.onLayerSwitch(LayerKind.LETTERS)
        measure(840)
        assertEquals(variant, keyboard().geometryVariant, "a new view on the same screen: the same variant")
        assertEquals(ids, keyboard().currentLayout!!.keys.indices.map { keyboard().touchKeyId(it) }, "and the same touch ids")
        keyboard().listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        measure(840)
        assertEquals(LayerKind.SYMBOLS1, keyboard().currentLayout!!.kind, "still on the symbols page, split")
        assertEquals("hello", text.toString().trim())
    }

    @Test
    fun offKeepsTheUnfoldedScreenWhole() {
        KaonPrefs.from(app).splitKeyboard = "off"
        root = service.onCreateInputView() as ViewGroup
        startField()
        measure(840)
        assertFalse(keyboard().isSplit)
        assertTrue(keyboard().geometryVariant.startsWith(SplitLayouts.VARIANT_FULL + "."), keyboard().geometryVariant)
    }

    @Test
    fun theSettingsApplyToAKeyboardOnScreen() {
        root = service.onCreateInputView() as ViewGroup
        startField()
        measure(840)
        assertTrue(keyboard().isSplit)
        val prefs = KaonPrefs.from(app)
        prefs.splitRepeatMiddle = false
        prefs.splitKeyboard = "off"
        startField(restarting = true)
        measure(840)
        assertFalse(keyboard().isSplit, "Off makes it whole at once")
        prefs.splitKeyboard = "big_screens"
        startField(restarting = true)
        measure(840)
        assertTrue(keyboard().geometryVariant.startsWith(SplitLayouts.VARIANT_SPLIT + "."), "split again, without repeating the middle keys")
    }
}
