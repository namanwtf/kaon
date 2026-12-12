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
 * The toolbar's Translate button (docs/TRANSLATE.md). Off is exact: without a downloaded language, or with the *Translate
 * button* switch off (the service then never sets [EditingTools.translateOffered]), the toolbar is button for button that of
 * 0.1.30, in both of its forms, and a tap on the button's id does nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslateToolbarTest {
    private class Provider : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private class Host : EditingTools.Host {
        var translate = 0
        override fun toggleEmoji() {}
        override fun openSettings() {}
        override fun editingChanged() {}
        override fun toolbarChanged() {}
        override fun toggleTranslate() { translate++ }
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val logic = InputLogic(Provider(), Recorder()) { 10_000L }
    private val prefs = KaonPrefs(FakeSharedPreferences()).also { it.toolbarButton = true }
    private val host = Host()

    private fun tools() = EditingTools(context, logic, prefs, host)

    private fun ToolbarItem.key() = listOf(id, label, iconRes, enabled, checked)

    /** The buttons of 0.1.30: the user's choice in its order, or the classic pair. */
    private fun v0130(): List<List<Any?>> = if (prefs.toolbarClassic) {
        listOf(
            listOf(EditingTools.idOf(ToolbarChoice.EMOJI), context.getString(R.string.toolbar_emoji), R.drawable.ic_tb_emoji, true, null),
            listOf(EditingTools.idOf(ToolbarChoice.SETTINGS), context.getString(R.string.toolbar_settings), R.drawable.ic_tb_settings, true, null),
        )
    } else {
        tools().toolbarItems().map { it.key() }.also { list -> assertEquals(prefs.toolbarItems.map(EditingTools::idOf), list.map { it[0] }) }
    }

    @Test
    fun offIsExactlyTheToolbarOf0130() {
        assertTrue(KaonPrefs.Defaults.TRANSLATE_BUTTON, "the switch is on by default, and changes nothing until a language is downloaded")
        for (classic in listOf(false, true)) {
            prefs.toolbarClassic = classic
            val t = tools()
            assertFalse(t.translateOffered, "nothing offers it by itself")
            val items = t.toolbarItems()
            assertEquals(v0130(), items.map { it.key() }, "classic=$classic")
            assertTrue(items.none { it.id == EditingTools.TRANSLATE_ID })
            // a tap on the id while it is not offered does nothing at all
            assertFalse(t.onToolbarItem(EditingTools.TRANSLATE_ID))
            assertEquals(0, host.translate)
        }
        prefs.toolbarClassic = false
        assertEquals(tools().toolbarIsLive(), !prefs.toolbarClassic && prefs.toolbarItems.any { it != ToolbarChoice.EMOJI && it != ToolbarChoice.SETTINGS && it != ToolbarChoice.PASTE })
    }

    @Test
    fun offeredTheButtonComesLastAndOpensTheBar() {
        for (classic in listOf(false, true)) {
            prefs.toolbarClassic = classic
            val before = v0130()
            val t = tools()
            t.translateOffered = true
            val items = t.toolbarItems()
            assertEquals(before, items.dropLast(1).map { it.key() }, "the other buttons stay as they were (classic=$classic)")
            val b = items.last()
            assertEquals(EditingTools.TRANSLATE_ID, b.id)
            assertEquals(context.getString(R.string.toolbar_translate), b.label)
            assertEquals(false, b.checked)
            assertTrue(t.toolbarIsLive())
            t.translateOpen = true
            assertEquals(true, t.toolbarItems().last().checked, "the button shows the bar is open")
            val taps = host.translate
            assertFalse(t.onToolbarItem(EditingTools.TRANSLATE_ID), "the toolbar closes over the strip, the bar is above it")
            assertEquals(taps + 1, host.translate)
        }
    }

    @Test
    fun theButtonsIdIsNoneOfTheUsersButtons() {
        assertTrue(ToolbarChoice.ALL.map(EditingTools::idOf).none { it == EditingTools.TRANSLATE_ID })
    }
}
