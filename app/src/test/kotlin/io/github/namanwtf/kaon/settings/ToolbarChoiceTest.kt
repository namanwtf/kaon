package io.github.namanwtf.kaon.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ToolbarChoiceTest {
    @Test
    fun neverSetIsTheDefaultAndEmptyIsEmpty() {
        assertEquals(ToolbarChoice.DEFAULT, ToolbarChoice.parse(null))
        assertEquals(emptyList(), ToolbarChoice.parse(""))
    }

    @Test
    fun unknownAndRepeatedIdsAreSkipped() {
        assertEquals(listOf("undo", "emoji"), ToolbarChoice.parse("undo, rocket,emoji,undo"))
    }

    @Test
    fun formatAndParseRoundTrip() {
        val items = listOf("settings", "paste", "edit")
        assertEquals(items, ToolbarChoice.parse(ToolbarChoice.format(items)))
        assertEquals("edit,undo,redo,emoji,settings", ToolbarChoice.format(ToolbarChoice.DEFAULT))
    }

    @Test
    fun moveStaysInTheList() {
        val l = listOf(ToolbarChoice.EDIT, ToolbarChoice.UNDO, ToolbarChoice.EMOJI)
        assertEquals(listOf("undo", "edit", "emoji"), ToolbarChoice.move(l, "undo", -1))
        assertEquals(l, ToolbarChoice.move(l, "edit", -1))
        assertEquals(listOf("undo", "emoji", "edit"), ToolbarChoice.move(l, "edit", 5))
        assertEquals(l, ToolbarChoice.move(l, "paste", 1))
    }

    @Test
    fun aButtonSwitchedOnGoesToItsPlace() {
        val l = listOf(ToolbarChoice.EDIT, ToolbarChoice.EMOJI, ToolbarChoice.SETTINGS)
        assertEquals(listOf("edit", "paste", "emoji", "settings"), ToolbarChoice.toggle(l, ToolbarChoice.PASTE, true))
        assertEquals(listOf("edit", "settings"), ToolbarChoice.toggle(l, ToolbarChoice.EMOJI, false))
        assertEquals(l, ToolbarChoice.toggle(l, "rocket", true))
        assertEquals(l, ToolbarChoice.toggle(l, ToolbarChoice.EDIT, true))
    }

    @Test
    fun theClassicPairIsThe0113Toolbar() {
        assertEquals(listOf("emoji", "settings"), ToolbarChoice.CLASSIC)
        assertFalse(ToolbarChoice.DEFAULT.any { it !in ToolbarChoice.ALL })
    }

    @Test
    fun prefsDefaultToTheDefaultChoice() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems)
        assertFalse(prefs.toolbarClassic)
        prefs.toolbarItems = listOf(ToolbarChoice.PASTE)
        assertEquals(listOf("paste"), prefs.toolbarItems)
    }
}
