package io.github.namanwtf.kaon.ime

import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.ToolbarItem
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The toolbar's Writing help button (docs/WRITING_HELP.md). Off is exact: without the download, or with the *Writing help
 * button* switch off (the service then never sets [EditingTools.writingOffered]), the toolbar is button for button that of
 * 0.1.36, in both of its forms and with the Clipboard and Translate buttons there or not, and a tap on its id does nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WritingToolbarTest {
    private class Provider : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private class Host : EditingTools.Host {
        var writing = 0
        var translate = 0
        override fun toggleEmoji() {}
        override fun openSettings() {}
        override fun editingChanged() {}
        override fun toolbarChanged() {}
        override fun toggleTranslate() { translate++ }
        override fun toggleWriting() { writing++ }
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val logic = InputLogic(Provider(), Recorder()) { 10_000L }
    private val prefs = KaonPrefs(FakeSharedPreferences()).also { it.toolbarButton = true }
    private val host = Host()

    private fun ToolbarItem.key() = listOf(id, label, iconRes, enabled, checked)

    /** The buttons of 0.1.36: the user's choice or the classic pair, then Clipboard and Translate where they are offered. */
    private fun v0136(classic: Boolean, clipboard: Boolean, translate: Boolean): List<List<Any?>> {
        val base = if (classic) {
            listOf(
                listOf(EditingTools.idOf(ToolbarChoice.EMOJI), context.getString(R.string.toolbar_emoji), R.drawable.ic_tb_emoji, true, null),
                listOf(EditingTools.idOf(ToolbarChoice.SETTINGS), context.getString(R.string.toolbar_settings), R.drawable.ic_tb_settings, true, null),
            )
        } else {
            EditingTools(context, logic, prefs, host).toolbarItems().map { it.key() }
                .also { list -> assertEquals(prefs.toolbarItems.map(EditingTools::idOf), list.map { it[0] }) }
        }
        val clip = if (clipboard) listOf(listOf<Any?>(EditingTools.CLIPBOARD_ID, context.getString(R.string.toolbar_clipboard), R.drawable.ic_tb_clipboard, true, false)) else emptyList()
        val tr = if (translate) listOf(listOf<Any?>(EditingTools.TRANSLATE_ID, context.getString(R.string.toolbar_translate), R.drawable.ic_tb_translate, true, false)) else emptyList()
        return base + clip + tr
    }

    private fun tools(clipboard: Boolean, translate: Boolean) = EditingTools(context, logic, prefs, host).also {
        it.clipboardOffered = clipboard
        it.translateOffered = translate
    }

    @Test
    fun offIsExactlyTheToolbarOf0136() {
        assertTrue(KaonPrefs.Defaults.WRITING_HELP_BUTTON, "the switch is on by default, and changes nothing until writing help is downloaded")
        for (classic in listOf(false, true)) for (clipboard in listOf(false, true)) for (translate in listOf(false, true)) {
            prefs.toolbarClassic = classic
            val t = tools(clipboard, translate)
            assertFalse(t.writingOffered, "nothing offers it by itself")
            val items = t.toolbarItems()
            assertEquals(v0136(classic, clipboard, translate), items.map { it.key() }, "classic=$classic clipboard=$clipboard translate=$translate")
            assertTrue(items.none { it.id == EditingTools.WRITING_ID })
            assertFalse(t.onToolbarItem(EditingTools.WRITING_ID))
            assertEquals(0, host.writing)
            assertEquals(clipboard || translate || !classic && prefs.toolbarItems.any { it != ToolbarChoice.EMOJI && it != ToolbarChoice.SETTINGS && it != ToolbarChoice.PASTE }, t.toolbarIsLive())
        }
    }

    @Test
    fun offeredTheButtonComesLastAndOpensThePanel() {
        for (classic in listOf(false, true)) for (translate in listOf(false, true)) {
            prefs.toolbarClassic = classic
            val before = v0136(classic, clipboard = false, translate = translate)
            val t = tools(clipboard = false, translate = translate)
            t.writingOffered = true
            val items = t.toolbarItems()
            assertEquals(before, items.dropLast(1).map { it.key() }, "the other buttons stay as they were (classic=$classic)")
            val b = items.last()
            assertEquals(EditingTools.WRITING_ID, b.id)
            assertEquals(context.getString(R.string.toolbar_writing), b.label)
            assertEquals(R.drawable.ic_tb_writing, b.iconRes)
            assertEquals(false, b.checked)
            assertTrue(t.toolbarIsLive())
            t.writingOpen = true
            assertEquals(true, t.toolbarItems().last().checked, "the button shows the panel is open")
            val taps = host.writing
            assertFalse(t.onToolbarItem(EditingTools.WRITING_ID), "the toolbar closes over the strip, the panel is above it")
            assertEquals(taps + 1, host.writing)
            assertEquals(0, host.translate)
        }
    }

    /** *First when text is selected*: the button comes first while text is selected, last again after; off is exactly last. */
    @Test
    fun withTextSelectedTheButtonComesFirstOnlyWithItsSwitch() {
        for (first in listOf(false, true)) {
            prefs.toolbarClassic = false
            val t = tools(clipboard = true, translate = true)
            t.writingOffered = true
            t.writingFirst = first
            val last = t.toolbarItems().map { it.key() }
            assertEquals(EditingTools.WRITING_ID, last.last()[0])
            t.onSelection(2, 6)
            val selected = t.toolbarItems().map { it.key() }
            if (first) {
                assertEquals(listOf(last.last()) + last.dropLast(1), selected, "Writing help moves to the front, the rest keep their order")
            } else {
                assertEquals(last, selected, "off: the toolbar of 0.1.37, selection or not")
            }
            t.onSelection(6, 6)
            assertEquals(last, t.toolbarItems().map { it.key() }, "back at the end once nothing is selected")
        }
        // without the download nothing is offered, so nothing moves
        val t = tools(clipboard = false, translate = false)
        t.writingFirst = true
        t.onSelection(0, 3)
        assertTrue(t.toolbarItems().none { it.id == EditingTools.WRITING_ID })
    }

    @Test
    fun theButtonsIdIsNoneOfTheOthers() {
        val ids = ToolbarChoice.ALL.map(EditingTools::idOf) + EditingTools.TRANSLATE_ID + EditingTools.CLIPBOARD_ID
        assertTrue(ids.none { it == EditingTools.WRITING_ID })
    }
}
