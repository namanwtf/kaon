package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A user of 0.1.8 on the unfolded inner screen who chose one-handed mode, or a big-screen width other than Comfortable: after
 * the update, with "Split keyboard" untouched (Automatic), the keyboard is exactly where 0.1.8 put it. A user who chose
 * neither gets the split.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h829dp")
class SplitUpgradeServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private class Shown(val split: Boolean, val left: Int, val right: Int, val keys: List<Rect>)

    /** What the keyboard shows with only the keys of 0.1.8 stored ([stored]), plus [extra]. */
    private fun show(stored: Map<String, Any>, extra: Map<String, String> = emptyMap()): Shown {
        val e = app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear()
        for ((k, v) in stored + extra) if (v is Boolean) e.putBoolean(k, v) else e.putString(k, v as String)
        e.commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).themeMode = ThemeMode.LIGHT
        val service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        val root = service.onCreateInputView() as ViewGroup
        val text: Editable = Editable.Factory.getInstance().newEditable("")
        val ic = object : BaseInputConnection(root, true) { override fun getEditable(): Editable = text }
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) { f.isAccessible = true; f.set(service, ic) }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, false)
        val w = (690 * app.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val kv = root.getChildAt(1) as KeyboardView
        val keys = kv.currentLayout!!.keys.indices.map { i -> Rect().also { kv.keyRect(i, it); it.offset(kv.left, 0) } }
        return Shown(kv.isSplit, kv.left, kv.right, keys)
    }

    @Test
    fun oneHandedModeAndAChosenWidthKeepThePlacementOf018() {
        val choices = listOf(
            mapOf("one_handed" to true, "one_handed_side" to "left", "big_screen_width" to "left"),
            mapOf("one_handed" to true, "one_handed_side" to "right"),
            mapOf("big_screen_width" to "right"),
            mapOf("big_screen_width" to "full"),
        )
        for (stored in choices) {
            val now = show(stored)
            val before = show(stored, mapOf(KaonPrefs.Keys.SPLIT_KEYBOARD to "off")) // Off is the keyboard of 0.1.8
            assertFalse(now.split, "$stored: whole")
            assertEquals(before.left, now.left, "$stored")
            assertEquals(before.right, now.right, "$stored")
            assertEquals(before.keys, now.keys, "$stored: every key where 0.1.8 put it")
        }
    }

    @Test
    fun nothingChosenGetsTheSplit() {
        assertTrue(show(emptyMap()).split)
        assertTrue(show(mapOf("one_handed" to false, "big_screen_width" to "comfortable")).split)
    }
}
