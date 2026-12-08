package io.github.namanwtf.kaon.ime

import android.text.InputType
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.EditingPanelView
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The editing keys, the toolbar's buttons and what they do, and the undo history's life with the field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditingToolsTest {
    private class Provider : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private class Host : EditingTools.Host {
        var emoji = 0
        var settings = 0
        var editing = 0
        var toolbar = 0
        override fun toggleEmoji() { emoji++ }
        override fun openSettings() { settings++ }
        override fun editingChanged() { editing++ }
        override fun toolbarChanged() { toolbar++ }
    }

    private var now = 10_000L
    private val logic = InputLogic(Provider(), Recorder()) { now }
    private val prefs = KaonPrefs(FakeSharedPreferences())
    private val host = Host()
    private val tools = EditingTools(ApplicationProvider.getApplicationContext(), logic, prefs, host)
    private val plain = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)
    private val multi = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0, null, 0)
    private val password = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, null, 0)

    private fun field(text: String = "", cursor: Int = text.length, profile: InputProfile = plain, same: Boolean = false): FakeTextEditor {
        val ed = FakeTextEditor(text, cursor)
        ed.capsEnabled = false
        logic.startInput(tools.wrap(ed, profile, same), profile)
        logic.onSelectionUpdate(cursor, cursor, -1, -1)
        return ed
    }

    private fun type(s: String) {
        for (c in s) {
            now += 120
            if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        }
    }

    private fun key(k: Int) = tools.onEditKey(k, 0)
    private fun FakeTextEditor.sel() = text.substring(selStart, selEnd)

    // ---- the editing keys ----

    @Test
    fun arrowsMoveTheCaretAndSelectModeSelects() {
        val ed = field("hello world", cursor = 5)
        key(EditingPanelView.KEY_RIGHT)
        key(EditingPanelView.KEY_RIGHT)
        assertEquals(7 to 7, ed.selStart to ed.selEnd)
        key(EditingPanelView.KEY_SELECT)
        assertTrue(tools.selectMode)
        key(EditingPanelView.KEY_RIGHT)
        key(EditingPanelView.KEY_RIGHT)
        assertEquals("or", ed.sel())
        key(EditingPanelView.KEY_END)
        assertEquals("orld", ed.sel())
        key(EditingPanelView.KEY_SELECT)
        assertFalse(tools.selectMode)
    }

    @Test
    fun upAndDownOnlyMoveInAFieldWithLines() {
        val one = field("one line", cursor = 3)
        key(EditingPanelView.KEY_DOWN)
        assertTrue(one.lineMoves.isEmpty())
        assertEquals(3, one.selStart)
        val many = field("a\nb", cursor = 1, profile = multi)
        key(EditingPanelView.KEY_DOWN)
        assertTrue(many.lineMoves.isNotEmpty() || many.selStart != 1, "the caret went a line down")
    }

    @Test
    fun homeAndEndGoToTheLineEdges() {
        val ed = field("one two", cursor = 3)
        key(EditingPanelView.KEY_HOME)
        assertEquals(0, ed.selStart)
        key(EditingPanelView.KEY_END)
        assertEquals(7, ed.selStart)
    }

    @Test
    fun selectWordAndSelectAllTurnSelectOn() {
        val ed = field("the quick fox", cursor = 6)
        key(EditingPanelView.KEY_SELECT_WORD)
        assertEquals("quick", ed.sel())
        assertTrue(tools.selectMode)
        key(EditingPanelView.KEY_SELECT)
        key(EditingPanelView.KEY_SELECT_ALL)
        assertEquals("the quick fox", ed.sel())
        assertTrue(tools.selectMode)
    }

    @Test
    fun copyUsesTheFieldsOwnCopyAndChangesNothing() {
        val ed = field("hello world", cursor = 0)
        key(EditingPanelView.KEY_COPY)
        assertNull(ed.clipboard, "nothing selected, nothing copied")
        ed.select(0, 5)
        logic.onSelectionUpdate(0, 5, -1, -1)
        key(EditingPanelView.KEY_COPY)
        assertEquals("hello", ed.clipboard)
        assertEquals("hello world", ed.text.toString())
        assertTrue(TextEditor.ACTION_COPY in ed.contextActions)
    }

    @Test
    fun cutCopiesThenDeletesAndCanBeUndone() {
        val ed = field("hello world", cursor = 0)
        ed.select(6, 11)
        logic.onSelectionUpdate(6, 11, -1, -1)
        key(EditingPanelView.KEY_CUT)
        assertEquals("world", ed.clipboard)
        assertEquals("hello |", ed.dump())
        assertTrue(logic.canUndo())
        assertTrue(logic.undo())
        assertEquals("hello world", ed.text.toString())
    }

    @Test
    fun pasteIsTheFieldsOwnPasteAndOneUndoStep() {
        val ed = field("ab", cursor = 1)
        ed.clipboard = "XYZ"
        key(EditingPanelView.KEY_PASTE)
        assertEquals("aXYZ|b", ed.dump())
        // the field tells where its caret went; that is when the history learns what was pasted
        logic.onSelectionUpdate(4, 4, -1, -1)
        assertTrue(logic.canUndo())
        assertTrue(logic.undo())
        assertEquals("ab", ed.text.toString())
        assertTrue(logic.redo())
        assertEquals("aXYZb", ed.text.toString())
    }

    @Test
    fun aFieldWithoutCopyAndPasteIsLeftAlone() {
        val ed = field("hello", cursor = 0)
        ed.contextMenuWorks = false
        ed.select(0, 5)
        logic.onSelectionUpdate(0, 5, -1, -1)
        key(EditingPanelView.KEY_CUT)
        assertEquals("hello", ed.text.toString(), "copy failed, so nothing is deleted")
    }

    @Test
    fun undoAndRedoKeysWork() {
        val ed = field()
        type("one two")
        key(EditingPanelView.KEY_UNDO)
        assertEquals("one |", ed.dump())
        key(EditingPanelView.KEY_REDO)
        assertEquals("one two|", ed.dump())
    }

    @Test
    fun deleteDeletesAndEndsSelecting() {
        val ed = field("abc")
        key(EditingPanelView.KEY_SELECT)
        key(EditingPanelView.KEY_LEFT)
        key(EditingPanelView.KEY_DELETE)
        assertEquals("ab|", ed.dump())
        assertFalse(tools.selectMode)
    }

    @Test
    fun abcClosesThePanel() {
        field()
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EDIT))
        assertTrue(tools.panelOpen)
        key(EditingPanelView.KEY_ABC)
        assertFalse(tools.panelOpen)
    }

    // ---- the field ----

    @Test
    fun aPasswordFieldHasNoHistory() {
        val ed = field(profile = password)
        type("secret")
        assertFalse(logic.canUndo())
        assertEquals("secret", ed.text.toString())
    }

    @Test
    fun aNewFieldClosesThePanelAndStartsANewHistory() {
        field()
        type("one two")
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EDIT))
        assertTrue(logic.canUndo())
        field()
        assertFalse(tools.panelOpen)
        assertFalse(logic.canUndo())
    }

    @Test
    fun theSameFieldKeepsItsHistoryAcrossARebuild() {
        val ed = field()
        type("one two")
        // the window was rebuilt (a fold): the field and its text are the same
        logic.startInput(tools.wrap(ed, plain, sameField = true), plain)
        assertTrue(logic.canUndo())
        assertTrue(logic.undo())
        assertEquals("one |", ed.dump())
    }

    @Test
    fun hidingTheKeyboardDropsTheHistoryAndThePanel() {
        val ed = field()
        type("one")
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EDIT))
        tools.hidden()
        assertFalse(tools.panelOpen)
        logic.startInput(tools.wrap(ed, plain, sameField = true), plain)
        assertFalse(logic.canUndo())
    }

    @Test
    fun theSelectionStateFollowsTheField() {
        field("hello")
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EDIT))
        val before = host.editing
        tools.onSelection(0, 3)
        assertTrue(tools.hasSelection)
        assertEquals(before + 1, host.editing)
        tools.onSelection(0, 3)
        assertEquals(before + 1, host.editing, "no change, no redraw")
        tools.onSelection(2, 2)
        assertFalse(tools.hasSelection)
    }

    // ---- the toolbar ----

    @Test
    fun theDefaultToolbarIsEditUndoRedoEmojiSettings() {
        field()
        val items = tools.toolbarItems()
        assertEquals(ToolbarChoice.DEFAULT.map { EditingTools.idOf(it) }, items.map { it.id })
        assertFalse(items[1].enabled, "nothing to undo yet")
        assertFalse(items[2].enabled)
        assertEquals(false, items[0].checked)
    }

    @Test
    fun theClassicToolbarIsExactlyEmojiAndSettings() {
        prefs.toolbarClassic = true
        prefs.toolbarItems = listOf(ToolbarChoice.PASTE)
        val items = tools.toolbarItems()
        assertEquals(listOf(EditingTools.idOf(ToolbarChoice.EMOJI), EditingTools.idOf(ToolbarChoice.SETTINGS)), items.map { it.id })
        assertTrue(items.all { it.enabled && it.checked == null })
        assertFalse(tools.toolbarIsLive())
    }

    @Test
    fun theChosenButtonsComeInTheChosenOrder() {
        prefs.toolbarItems = listOf(ToolbarChoice.SETTINGS, ToolbarChoice.PASTE, ToolbarChoice.INCOGNITO)
        assertEquals(
            listOf(ToolbarChoice.SETTINGS, ToolbarChoice.PASTE, ToolbarChoice.INCOGNITO).map { EditingTools.idOf(it) },
            tools.toolbarItems().map { it.id },
        )
    }

    @Test
    fun undoBecomesEnabledAfterTypingAndTheListIsReusedOtherwise() {
        field()
        val first = tools.toolbarItems()
        assertSame(first, tools.toolbarItems())
        type("hi ")
        val after = tools.toolbarItems()
        assertNotSame(first, after)
        assertTrue(after[1].enabled)
    }

    @Test
    fun undoFromTheToolbarKeepsItOpen() {
        val ed = field()
        type("one two")
        assertTrue(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.UNDO)))
        assertEquals("one |", ed.dump())
        assertTrue(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.REDO)))
        assertEquals("one two|", ed.dump())
    }

    @Test
    fun theSwitchesFlipTheirSettingsAndShowIt() {
        prefs.toolbarItems = listOf(ToolbarChoice.ONE_HANDED, ToolbarChoice.INCOGNITO)
        assertTrue(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.ONE_HANDED)))
        assertTrue(prefs.oneHanded)
        assertTrue(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.INCOGNITO)))
        assertTrue(prefs.incognitoForce)
        assertEquals(listOf(true, true), tools.toolbarItems().map { it.checked })
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.ONE_HANDED))
        assertFalse(prefs.oneHanded)
    }

    @Test
    fun editTogglesThePanelAndEmojiClosesIt() {
        field()
        assertFalse(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EDIT)))
        assertTrue(tools.panelOpen)
        assertEquals(true, tools.toolbarItems()[0].checked)
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.EMOJI))
        assertFalse(tools.panelOpen)
        assertEquals(1, host.emoji)
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.SETTINGS))
        assertEquals(1, host.settings)
    }

    @Test
    fun pasteFromTheToolbar() {
        val ed = field("a")
        ed.clipboard = "b"
        prefs.toolbarItems = listOf(ToolbarChoice.PASTE)
        assertFalse(tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.PASTE)))
        assertEquals("ab|", ed.dump())
    }

    // ---- the trackpad ----

    @Test
    fun aSelectingTrackpadDragSelectsAndAPlainOneDoesNot() {
        val ed = field("hello world", cursor = 11)
        tools.trackpadStart()
        assertFalse(tools.trackpadMove(-1, 0), "a plain drag is the caller's")
        tools.trackpadSelect()
        assertTrue(tools.trackpadMove(-3, 0))
        assertTrue(tools.trackpadMove(-2, 0))
        assertEquals("world", ed.sel())
        tools.trackpadEnd()
        tools.trackpadStart()
        assertFalse(tools.trackpadMove(1, 0))
    }

    @Test
    fun aSelectionCanBeTypedOverAndUndone() {
        val ed = field("hello world", cursor = 11)
        tools.trackpadStart()
        tools.trackpadSelect()
        tools.trackpadMove(-5, 0)
        tools.trackpadEnd()
        logic.onSelectionUpdate(6, 11, -1, -1)
        type("there")
        assertEquals("hello there", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("hello world", ed.text.toString())
    }
}
