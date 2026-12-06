package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The emoji key and the comma's settings gear on a real view: they do what they show and never type anything. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PopupActionKeyTest {
    private val layout = SwipeTestSupport.repo.resolve(
        "en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false, emojiKey = true, languageKey = false, commaActions = listOf(PopupActions.SETTINGS),
    )

    private class Recorder : KeyboardListener {
        val texts = ArrayList<String>()
        val actions = ArrayList<String>()
        var emoji = 0
        override fun onText(text: String, key: KeyDef, fromPopup: Boolean) { texts += text }
        override fun onDelete(repeatCount: Int) {}
        override fun onSpace() {}
        override fun onEnter() {}
        override fun onLayerSwitch(target: LayerKind) {}
        override fun onLanguageSwitch() {}
        override fun onLanguagePicker() {}
        override fun onShiftChanged(state: ShiftState) {}
        override fun onOneHandedExit() {}
        override fun onEmojiKey() { emoji++ }
        override fun onPopupAction(action: String) { actions += action }
    }

    private fun attached(): KeyboardView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = KeyboardView(activity)
        activity.setContentView(view)
        view.setLayout(layout)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun centreOf(view: KeyboardView, type: KeyType): Pair<Float, Float> {
        val i = layout.keys.indexOfFirst { it.type == type }
        val r = Rect()
        assertTrue(view.keyRect(i, r))
        return r.exactCenterX() to r.exactCenterY()
    }

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test
    fun tappingTheEmojiKeyAsksForThePanel() {
        val view = attached()
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.EMOJI)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(1, rec.emoji)
        assertTrue(rec.texts.isEmpty())
    }

    @Test
    fun holdingTheCommaAndLettingGoTypesAComma() {
        val view = attached()
        view.longPressDelayMs = 300
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.COMMA)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(listOf(","), rec.texts)
        assertTrue(rec.actions.isEmpty(), "an action needs the finger to move onto it: ${rec.actions}")
    }

    @Test
    fun slidingOntoTheGearOpensTheSettingsAndTypesNothing() {
        val view = attached()
        view.longPressDelayMs = 300
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.COMMA)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        // the open popup draws its gear (an icon, not the private-use character)
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val r = Rect()
        assertTrue(view.keyRect(layout.keys.indexOfFirst { it.type == KeyType.COMMA }, r))
        val gearX = x + 3 * maxOf(r.width(), r.height()) // past the last cell: the nearest cell is the gear, after the comma
        touch(view, MotionEvent.ACTION_MOVE, gearX, y)
        touch(view, MotionEvent.ACTION_UP, gearX, y)
        assertEquals(listOf(PopupActions.SETTINGS), rec.actions)
        assertTrue(rec.texts.isEmpty(), "an action is never typed: ${rec.texts}")
    }

    @Test
    fun aScreenReaderOffersTheCommaActionsByName() {
        val view = attached()
        val rec = Recorder().also { view.listener = it }
        val i = layout.keys.indexOfFirst { it.type == KeyType.COMMA }
        val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(view)!!.getAccessibilityNodeProvider(view)!!
        val node = provider.createAccessibilityNodeInfo(i)!!
        val custom = node.actionList.filter { it.id == KeyboardView.ACTION_POPUP_FIRST }
        assertEquals(listOf("Settings"), custom.map { it.label.toString() })
        assertTrue(provider.performAction(i, KeyboardView.ACTION_POPUP_FIRST, null))
        assertEquals(listOf(PopupActions.SETTINGS), rec.actions)
        assertTrue(rec.texts.isEmpty())
        assertTrue(node.actionList.none { it.id == KeyboardView.ACTION_POPUP_FIRST + 2 }, "only the actions the key offers")
    }

    @Test
    fun aQuickTapOnTheCommaStillTypesAComma() {
        val view = attached()
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.COMMA)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(listOf(","), rec.texts)
        assertTrue(rec.actions.isEmpty())
    }

    @Test
    fun aScreenReaderNamesTheEmojiKey() {
        val view = attached()
        val i = layout.keys.indexOfFirst { it.type == KeyType.EMOJI }
        val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(view)!!.getAccessibilityNodeProvider(view)!!
        assertEquals("Emoji", provider.createAccessibilityNodeInfo(i)!!.contentDescription.toString())
    }
}
