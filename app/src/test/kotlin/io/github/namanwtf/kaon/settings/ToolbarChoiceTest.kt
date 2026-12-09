package io.github.namanwtf.kaon.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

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

    @Test
    fun theParsedChoiceIsReusedUntilTheSettingChanges() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        prefs.toolbarItems = listOf(ToolbarChoice.UNDO, ToolbarChoice.EMOJI)
        val first = prefs.toolbarItems
        assertSame(first, prefs.toolbarItems, "asked after every key: not parsed again")
        prefs.toolbarItems = listOf(ToolbarChoice.REDO)
        assertEquals(listOf("redo"), prefs.toolbarItems)
    }

    // ---- the upgrade from 0.1.13 ----

    @Test
    fun aUserWhoHadTheToolbarOnKeepsExactlyItsTwoButtons() {
        val file = FakeSharedPreferences()
        file.edit().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, true).apply() // all 0.1.13 stored
        val prefs = KaonPrefs(file)
        prefs.migrate()
        assertEquals(listOf(ToolbarChoice.EMOJI, ToolbarChoice.SETTINGS), prefs.toolbarItems)
        assertTrue(prefs.toolbarButton)
        assertFalse(prefs.toolbarClassic, "their own buttons, which they can change: not the classic switch")
    }

    @Test
    fun aNewInstallGetsTheNewDefault() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        prefs.migrate()
        prefs.toolbarButton = true // switched on later, in the settings
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems)
        prefs.migrate()
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems, "the upgrade is done once, before the switch was stored")
    }

    @Test
    fun aUserWhoSwitchedTheToolbarOnAndOffAgainGetsItsTwoButtonsBack() {
        // 0.1.13 stores the switch only once it is touched: stored off is a user who had it on, then switched it off
        val off = FakeSharedPreferences()
        off.edit().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, false).apply()
        KaonPrefs(off).migrate()
        val p = KaonPrefs(off)
        assertFalse(p.toolbarButton)
        p.toolbarButton = true
        assertEquals(listOf(ToolbarChoice.EMOJI, ToolbarChoice.SETTINGS), p.toolbarItems, "the toolbar they knew")
    }

    @Test
    fun resetAllKeepsTheSettingsUpToDate() {
        val file = FakeSharedPreferences()
        val p = KaonPrefs(file)
        p.migrate() // a current install
        p.toolbarButton = true
        p.toolbarItems = listOf(ToolbarChoice.PASTE)
        p.resetAll()
        assertEquals(KaonPrefs.CURRENT_PREFS_VERSION, file.getInt(KaonPrefs.PREFS_VERSION, 0), "nothing left to bring up to date")
        p.toolbarButton = true // switched on again after the reset, in the same settings session
        assertEquals(ToolbarChoice.DEFAULT, p.toolbarItems)
        KaonPrefs(file).migrate() // the next start of the keyboard or the settings
        assertEquals(ToolbarChoice.DEFAULT, KaonPrefs(file).toolbarItems, "the toolbar the user had before the restart")
        // a reset before the first start of this version (an older one's settings) leaves nothing to upgrade either
        val old = FakeSharedPreferences()
        old.edit().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, true).apply()
        KaonPrefs(old).resetAll()
        KaonPrefs(old).migrate()
        val q = KaonPrefs(old)
        q.toolbarButton = true
        assertEquals(ToolbarChoice.DEFAULT, q.toolbarItems)
    }

    @Test
    fun theUpgradeRunsOnceAndKeepsAChoiceAlreadyMade() {
        val file = FakeSharedPreferences()
        file.edit().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, true).apply()
        val prefs = KaonPrefs(file)
        prefs.migrate()
        prefs.toolbarItems = ToolbarChoice.DEFAULT // the user picks the new buttons afterwards
        prefs.migrate()
        KaonPrefs(file).migrate()
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems, "done once: never undone")
        assertEquals(KaonPrefs.CURRENT_PREFS_VERSION, file.getInt(KaonPrefs.PREFS_VERSION, 0))
        assertFalse(KaonPrefs.PREFS_VERSION in KaonPrefs.Keys.ALL, "not a setting")
        // a choice stored before the upgrade (a 0.1.14 test build) is kept as it is
        val chosen = FakeSharedPreferences()
        chosen.edit().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, true).putString(KaonPrefs.Keys.TOOLBAR_ITEMS, "paste").apply()
        KaonPrefs(chosen).migrate()
        assertEquals(listOf(ToolbarChoice.PASTE), KaonPrefs(chosen).toolbarItems)
    }
}
