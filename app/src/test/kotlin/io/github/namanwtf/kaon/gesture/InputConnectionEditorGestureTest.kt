package io.github.namanwtf.kaon.gesture

import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import io.github.namanwtf.kaon.ime.InputConnectionEditor
import java.lang.reflect.Proxy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The real editor's line moves, which build key events and so need the Android classes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InputConnectionEditorGestureTest {
    private val keys = ArrayList<Int>()

    private fun connection(): InputConnection =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, m, args ->
            if (m.name == "sendKeyEvent") {
                val e = args!![0] as KeyEvent
                if (e.action == KeyEvent.ACTION_DOWN) keys += e.keyCode
                true
            } else when (m.returnType) {
                java.lang.Boolean.TYPE -> true
                Integer.TYPE -> 0
                else -> null
            }
        } as InputConnection

    @Test
    fun theRealEditorMovesLinesWithUpAndDownKeys() {
        val e = InputConnectionEditor(connection(), 0, 4, 4)
        e.moveCursorLines(-2)
        e.moveCursorLines(1)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN), keys)
        assertFalse(e.expectedSelection(IntArray(4)), "after key presses the position is unknown until the field reports it")
    }
}
