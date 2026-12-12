package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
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
import kotlin.test.assertNotNull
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
    // the toolbar on, with its default buttons (Undo among them): where the keyboard keeps an undo history
    private val prefs = KaonPrefs(FakeSharedPreferences()).also { it.toolbarButton = true }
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
    fun cutIsTheFieldsOwnCutAndCanBeUndone() {
        val ed = field("hello world", cursor = 0)
        ed.select(6, 11)
        logic.onSelectionUpdate(6, 11, -1, -1)
        key(EditingPanelView.KEY_CUT)
        assertTrue(TextEditor.ACTION_CUT in ed.contextActions, "the field's own cut")
        assertEquals("world", ed.clipboard)
        assertEquals("hello |", ed.dump())
        // the field tells where its caret went: that is when the history learns what was cut
        logic.onSelectionUpdate(6, 6, -1, -1)
        assertTrue(logic.canUndo())
        assertTrue(logic.undo())
        assertEquals("hello world", ed.text.toString())
    }

    @Test
    fun aCutTheAppRefusesDeletesNothing() {
        val ed = field("one two ")
        type("three")
        ed.refusesCut = true // a field that will not copy (a password shown as text, an app's own rule): it does not cut either
        logic.edit { it.setSelection(0, 3) }
        logic.onSelectionUpdate(0, 3, -1, -1)
        key(EditingPanelView.KEY_CUT)
        assertEquals("one two three", ed.text.toString())
        assertNull(ed.clipboard)
        // the field says nothing (nothing changed); the next edit finds the selection where it was, and the history goes on
        assertTrue(logic.canUndo())
    }

    @Test
    fun aWordTypedOverASelectionWhoseCutWasRefusedIsOneUndoStep() {
        val ed = field("say hi there")
        for (c in " ok") {
            type(c.toString())
            logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        }
        ed.refusesCut = true
        logic.edit { it.setSelection(4, 6) }
        logic.onSelectionUpdate(4, 6, -1, -1)
        key(EditingPanelView.KEY_CUT)
        // the field did nothing and says nothing: the next letter finds "hi" still selected, and types over it
        for (c in "yo") {
            type(c.toString())
            logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        }
        assertEquals("say yo there ok", ed.text.toString(), ed.dump())
        assertTrue(logic.undo(), ed.dump())
        assertEquals("say hi there ok", ed.text.toString(), "the whole word and what it replaced: ${ed.dump()}")
    }

    @Test
    fun aCutBeforeTheFieldSaysWhereItsCaretWentIsStillOneUndoStep() {
        val ed = field("keep this word")
        logic.edit { it.setSelection(5, 10) }
        key(EditingPanelView.KEY_CUT)
        assertEquals("keep |word", ed.dump())
        type("x")
        assertTrue(logic.undo())
        assertEquals("keep |word", ed.dump())
        assertTrue(logic.undo())
        assertEquals("keep this word", ed.text.toString())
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
        assertEquals("hello", ed.text.toString(), "the field has no cut, so nothing is deleted")
    }

    @Test
    fun aPasteWithNothingToPasteKeepsTheHistoryAndTheWord() {
        val ed = field()
        for (c in "one two ") {
            type(c.toString())
            logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        }
        assertTrue(logic.canUndo())
        ed.clipboard = null
        key(EditingPanelView.KEY_PASTE)
        // nothing changed in the field, so it reports nothing
        type("x")
        assertTrue(logic.canUndo(), "a paste that did nothing kept the history")
        assertTrue(logic.isComposing, "and the word typed after it is a word")
        assertTrue(logic.undo())
        assertEquals("one two |", ed.dump())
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
    fun aTranslationReplacingTheFieldIsOneUndoStepAndUndoBringsTheTextBack() {
        val ed = field()
        type("hola mundo")
        val source = assertNotNull(logic.fieldText(2000))
        assertTrue(logic.replaceWithTranslation(source, "hello world"))
        assertEquals("hello world|", ed.dump())
        assertTrue(logic.canUndo())
        key(EditingPanelView.KEY_UNDO)
        assertEquals("hola mundo|", ed.dump(), "one Undo gives back what was typed")
        key(EditingPanelView.KEY_REDO)
        assertEquals("hello world|", ed.dump(), "and Redo the translation")
    }

    @Test
    fun undoingATranslatedSelectionBringsTheSelectedWordsBack() {
        val ed = field("say hola mundo now", cursor = 4)
        ed.setSelection(4, 14)
        logic.onSelectionUpdate(4, 14, -1, -1)
        val source = assertNotNull(logic.fieldText(2000))
        assertTrue(source.selection)
        assertTrue(logic.replaceWithTranslation(source, "hello world"))
        assertEquals("say hello world| now", ed.dump())
        key(EditingPanelView.KEY_UNDO)
        assertEquals("say hola mundo now", ed.text.toString(), "Undo puts the selected words back")
    }

    @Test
    fun aSelectionThatMovedUnreportedIsTypedOverWhereItIsNotSelectedAgainWhereItWas() {
        val ed = field("hola mundo hola mundo", cursor = 0)
        ed.setSelection(0, 10)
        logic.onSelectionUpdate(0, 10, -1, -1)
        val source = assertNotNull(logic.fieldText(2000))
        assertEquals(0, source.selectionStart)
        // the app selects the same words further on and says nothing: the keyboard still counts the selection at 0
        ed.setSelection(11, 21)
        assertTrue(logic.replaceWithTranslation(source, "hello world"))
        assertEquals("hola mundo hello world", ed.text.toString(), "the selection the field has is replaced, not the first words")
    }

    @Test
    fun aSelectionReadSomewhereElseIsNotSelectedAgain() {
        val ed = field("hola mundo hola mundo", cursor = 0)
        ed.setSelection(0, 10)
        logic.onSelectionUpdate(0, 10, -1, -1)
        val source = assertNotNull(logic.fieldText(2000))
        // the user selects the same words further on: the field says so, and the text read began elsewhere
        ed.setSelection(11, 21)
        logic.onSelectionUpdate(11, 21, -1, -1)
        assertTrue(logic.replaceWithTranslation(source, "hello world"))
        assertEquals("hola mundo hello world", ed.text.toString())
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
    fun noHistoryWhereNothingIsLearnedOrUndoCannotBeReached() {
        val incognito = InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0)
        val noSuggestions = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0, null, 0)
        val url = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, 0, null, 0)
        for (p in listOf(incognito, noSuggestions, url)) {
            field(profile = p)
            type("hi ")
            assertFalse(logic.canUndo(), "nothing held in $p")
            // Undo and Redo stay on the toolbar, greyed, as in any field with nothing to take back
            val shown = tools.toolbarItems().filter { it.id == EditingTools.idOf(ToolbarChoice.UNDO) || it.id == EditingTools.idOf(ToolbarChoice.REDO) }
            assertEquals(2, shown.size, "$p")
            assertTrue(shown.none { it.enabled }, "greyed in $p")
            val ed = FakeTextEditor()
            assertTrue(tools.wrap(ed, p, false) === ed, "no history in $p")
        }
        prefs.incognitoForce = true
        field()
        type("secret ")
        assertFalse(logic.canUndo(), "the incognito switch")
        prefs.incognitoForce = false
        prefs.toolbarClassic = true
        assertTrue(tools.wrap(FakeTextEditor(), plain, false) is FakeTextEditor, "the 0.1.13 toolbar has no Undo")
        prefs.toolbarClassic = false
        prefs.toolbarItems = listOf(ToolbarChoice.EMOJI, ToolbarChoice.PASTE)
        assertTrue(tools.wrap(FakeTextEditor(), plain, false) is FakeTextEditor, "no Undo, Redo or editing keys chosen")
        prefs.toolbarItems = listOf(ToolbarChoice.EDIT)
        assertTrue(tools.wrap(FakeTextEditor(), plain, false) is EditHistory, "the editing keys have Undo")
        prefs.toolbarButton = false
        assertTrue(tools.wrap(FakeTextEditor(), plain, false) is FakeTextEditor, "no toolbar at all")
    }

    @Test
    fun theIncognitoButtonShutsTheSpellCheckerAtOnce() {
        field()
        io.github.namanwtf.kaon.spell.SpellCheckGate.fieldStarted(false)
        prefs.toolbarItems = ToolbarChoice.DEFAULT + ToolbarChoice.INCOGNITO
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.INCOGNITO))
        assertTrue(prefs.incognitoForce)
        assertTrue(io.github.namanwtf.kaon.spell.SpellCheckGate.privateField, "the spell checker answers nothing from now on")
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.INCOGNITO))
        io.github.namanwtf.kaon.spell.SpellCheckGate.fieldStarted(false)
    }

    @Test
    fun theIncognitoButtonForgetsTheHistoryAtOnce() {
        val ed = field()
        prefs.toolbarItems = ToolbarChoice.DEFAULT + ToolbarChoice.INCOGNITO
        type("one ")
        assertTrue(logic.canUndo())
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.INCOGNITO))
        assertFalse(logic.canUndo())
        type("two ")
        assertFalse(logic.canUndo(), "nothing typed while incognito is held")
        assertEquals("one two ", ed.text.toString())
        tools.onToolbarItem(EditingTools.idOf(ToolbarChoice.INCOGNITO))
        type("three")
        assertTrue(logic.undo())
        assertEquals("one two |", ed.dump())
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
    fun theArrowsFollowTheTextAtTheCaretNotTheLanguage() {
        val ed = field("abc def", cursor = 3)
        logic.rtl = true // a right-to-left language, but the text at the caret runs left to right
        key(EditingPanelView.KEY_RIGHT)
        assertEquals(4, ed.selStart, "right is forwards in left-to-right text")
        val he = field("\u05D0\u05D1\u05D2 \u05D3", cursor = 2)
        logic.rtl = false
        key(EditingPanelView.KEY_RIGHT)
        assertEquals(1, he.selStart, "right is backwards in Hebrew text")
        key(EditingPanelView.KEY_LEFT)
        key(EditingPanelView.KEY_LEFT)
        assertEquals(3, he.selStart)
    }

    @Test
    fun aHeldArrowKeepsTheDirectionOfItsPress() {
        // the caret in Hebrew just after Latin text: a held right arrow goes on backwards in the text, past the Latin's edge
        val ed = field("abc \u05D0\u05D1\u05D2", cursor = 5)
        logic.rtl = false
        tools.onEditKey(EditingPanelView.KEY_RIGHT, 0)
        assertEquals(4, ed.selStart)
        val directionReads = ed.calls.count { it == "textBefore:32" }
        assertTrue(directionReads > 0)
        tools.onEditKey(EditingPanelView.KEY_RIGHT, 1)
        tools.onEditKey(EditingPanelView.KEY_RIGHT, 2)
        assertEquals(2, ed.selStart, "the repeats go the way the press went")
        assertEquals(directionReads, ed.calls.count { it == "textBefore:32" }, "the direction is not asked again on every repeat")
        // a new press asks again: in Latin text, right is forwards
        tools.onEditKey(EditingPanelView.KEY_RIGHT, 0)
        assertEquals(3, ed.selStart)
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
