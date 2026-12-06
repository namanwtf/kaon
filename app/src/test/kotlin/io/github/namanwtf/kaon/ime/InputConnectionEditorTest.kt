package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.SurroundingText
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The real [InputConnectionEditor] against a small model of a text field, through a real [InputConnection] interface:
 * where the caret really is, what it is told, which key events it sends.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InputConnectionEditorTest {

    /** A text field: the text, its real selection, and a log of what the keyboard asked of it. */
    private class Field(var text: String, var selStart: Int, var selEnd: Int = selStart) {
        val keys = ArrayList<KeyEvent>()
        val selections = ArrayList<Pair<Int, Int>>()
        val regions = ArrayList<Pair<Int, Int>>()
        var selectedTextCalls = 0
        var surroundingCalls = 0
        var surroundingWorks = true

        val connection: InputConnection = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, m, a ->
            when (m.name) {
                "getSurroundingText" -> {
                    surroundingCalls++
                    if (!surroundingWorks) return@newProxyInstance null
                    val before = a[0] as Int
                    val after = a[1] as Int
                    val from = maxOf(0, selStart - before)
                    val to = minOf(text.length, selEnd + after)
                    SurroundingText(text.substring(from, to), selStart - from, selEnd - from, from)
                }
                "getTextBeforeCursor" -> text.substring(maxOf(0, selStart - (a[0] as Int)), selStart)
                "getTextAfterCursor" -> text.substring(selEnd, minOf(text.length, selEnd + (a[0] as Int)))
                "getSelectedText" -> {
                    selectedTextCalls++
                    if (selStart == selEnd) null else text.substring(selStart, selEnd)
                }
                "setSelection" -> {
                    selStart = a[0] as Int
                    selEnd = a[1] as Int
                    selections += selStart to selEnd
                    true
                }
                "setComposingRegion" -> {
                    regions += (a[0] as Int) to (a[1] as Int)
                    true
                }
                "sendKeyEvent" -> {
                    keys += a[0] as KeyEvent
                    true
                }
                else -> when (m.returnType) {
                    java.lang.Boolean.TYPE -> true
                    Integer.TYPE -> 0
                    else -> null
                }
            }
        } as InputConnection
    }

    private val body = "the quick brown fox jumps over the lazy dog"

    private fun expected(e: InputConnectionEditor): List<Int>? {
        val out = IntArray(4)
        return if (e.expectedSelection(out)) out.toList() else null
    }

    // ---- H1: the caret the trackpad starts from ----

    @Test
    fun aStaleInitialSelectionDoesNotSendTheCaretBackToTheStart() {
        // the field was attached with the caret at 0, the user typed on, hid the keyboard and showed it again
        val field = Field(body, 20)
        val e = InputConnectionEditor(field.connection, 0, 0, 0)
        assertTrue(e.moveCursorBy(3))
        assertEquals(listOf(23 to 23), field.selections, "the caret moves three from where it really is, not from 0")
        assertEquals(listOf(23, 23, -1, -1), expected(e))
    }

    @Test
    fun theCaretIsReadOnceNotOnEveryStep() {
        val field = Field(body, 20)
        val e = InputConnectionEditor(field.connection, 0, 0, 0)
        e.moveCursorBy(1)
        e.moveCursorBy(1)
        e.moveCursorBy(-3)
        assertEquals(listOf(21 to 21, 22 to 22, 19 to 19), field.selections)
        assertEquals(1, field.surroundingCalls)
    }

    @Test
    fun anEditorThatWasToldNothingFindsTheCaretInTheField() {
        val field = Field(body, 10)
        val e = InputConnectionEditor(field.connection, 0)
        assertEquals(null, expected(e))
        assertTrue(e.moveCursorBy(-2))
        assertEquals(listOf(8 to 8), field.selections)
    }

    @Test
    fun aSelectionInTheFieldIsLeftToTheArrowKeys() {
        val field = Field(body, 4, 9)
        val e = InputConnectionEditor(field.connection, 0, 4, 4)
        assertFalse(e.moveCursorBy(2))
        assertTrue(field.selections.isEmpty())
    }

    @Test
    fun aFieldThatCannotSayWhereItsCaretIsKeepsWhatWeKnow() {
        val field = Field(body, 20).also { it.surroundingWorks = false }
        val e = InputConnectionEditor(field.connection, 0, 20, 20)
        assertTrue(e.moveCursorBy(2))
        assertEquals(listOf(22 to 22), field.selections)
    }

    @Test
    fun beforeAndroid12TheCaretIsOnlyAsGoodAsWhatWasTracked() {
        val field = Field(body, 20)
        val e = InputConnectionEditor(field.connection, 0, 20, 20, apiLevel = 30)
        assertTrue(e.moveCursorBy(1))
        assertEquals(0, field.surroundingCalls)
        val unknown = InputConnectionEditor(field.connection, 0, -1, -1, apiLevel = 30)
        assertFalse(unknown.moveCursorBy(1), "no position: the arrow keys are used")
    }

    @Test
    fun anEditorForAnInfoSeenBeforeStartsWithoutAPosition() {
        val field = Field(body, 20)
        val again = InputConnectionEditor.forField(field.connection, 0, 0, 0, freshInfo = false, apiLevel = 30)
        assertEquals(null, expected(again))
        val fresh = InputConnectionEditor.forField(field.connection, 0, 7, 7, freshInfo = true, apiLevel = 30)
        assertEquals(listOf(7, 7, -1, -1), expected(fresh))
    }

    @Test
    fun theSlideOnTheSpaceBarMovesFromTheRealCaretAfterAReshow() {
        for (api in listOf(30, 35)) {
            val field = Field(body, 20)
            // EditorInfo.initialSelStart is 0: the info is the one of the first attach of this field
            val editor = InputConnectionEditor.forField(field.connection, InputType.TYPE_CLASS_TEXT, 0, 0, freshInfo = false, apiLevel = api)
            val logic = InputLogic(StubSuggestionProvider(), object : InputLogic.Listener {
                override fun onSuggestions(candidates: List<Candidate>) {}
                override fun onAutoShift(shift: AutoShift) {}
            })
            logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
            logic.moveCursor(3)
            logic.moveCursor(2)
            val sent = field.keys.count { it.action == KeyEvent.ACTION_DOWN }
            if (api >= 31) {
                assertEquals(listOf(23 to 23, 25 to 25), field.selections, "API $api")
                assertEquals(0, sent)
            } else {
                // no position known: the arrow keys do it (the field moves its own caret)
                assertTrue(field.selections.isEmpty(), "API $api")
                assertEquals(5, sent)
            }
        }
    }

    // ---- selection tracking saves asking ----

    @Test
    fun aTrackedSelectionIsNotAskedForAgain() {
        val field = Field(body, 20)
        val e = InputConnectionEditor(field.connection, 0, 20, 20)
        assertFalse(e.hasSelection())
        assertEquals(0, field.selectedTextCalls)
        e.syncSelection(4, 9, -1, -1)
        assertTrue(e.hasSelection())
        assertEquals(0, field.selectedTextCalls)
        // not tracked (an editor action was run): ask the field
        e.performEditorAction(EditorInfo.IME_ACTION_DONE)
        field.selStart = 4
        field.selEnd = 9
        assertTrue(e.hasSelection())
        assertEquals(1, field.selectedTextCalls)
    }

    // ---- M6: key events of a soft keyboard ----

    @Test
    fun keyEventsAreMarkedAsComingFromASoftKeyboardThatDoesNotLeaveTouchMode() {
        val field = Field(body, 20)
        val e = InputConnectionEditor(field.connection, 0, 20, 20)
        e.sendBackspace()
        e.sendEnter()
        e.sendForwardDelete()
        e.moveCursor(-2, extend = false)
        e.moveCursor(1, extend = true)
        e.moveCursorLines(-1)
        assertEquals(2 * (1 + 1 + 1 + 2 + 1 + 1), field.keys.size)
        val wanted = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        for (k in field.keys) {
            assertEquals(wanted, k.flags and wanted, "flags of $k")
            assertEquals(KeyCharacterMap.VIRTUAL_KEYBOARD, k.deviceId)
        }
        val shifted = field.keys.filter { it.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT }
        assertTrue(shifted.all { it.isShiftPressed })
        assertEquals(listOf(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_FORWARD_DEL), field.keys.filter { it.action == KeyEvent.ACTION_DOWN }.take(3).map { it.keyCode })
    }

    // ---- M5: composing region instead of delete and retype ----

    @Test
    fun aWordBeforeTheCaretBecomesComposingWhereItStands() {
        val field = Field("say hello", 9)
        val e = InputConnectionEditor(field.connection, 0, 9, 9)
        assertTrue(e.setComposingRegionBefore("hello"))
        assertEquals(listOf(4 to 9), field.regions)
        assertEquals(listOf(9, 9, 4, 9), expected(e))
    }

    @Test
    fun theWordIsNotReopenedWhenTheFieldHoldsSomethingElseOrTheCaretIsElsewhere() {
        val field = Field("say hello", 9)
        val e = InputConnectionEditor(field.connection, 0, 9, 9)
        assertFalse(e.setComposingRegionBefore("help!"))
        field.selStart = 6
        field.selEnd = 6
        assertFalse(e.setComposingRegionBefore("hello"), "the editor thought the caret was at 9")
        field.selStart = 4
        field.selEnd = 9
        assertFalse(e.setComposingRegionBefore("hello"), "text is selected")
        assertTrue(field.regions.isEmpty())
        assertFalse(InputConnectionEditor(field.connection, 0, 9, 9, apiLevel = 30).setComposingRegionBefore("hello"))
    }
}
