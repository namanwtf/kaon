package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.SettingsLearnedDataActions
import io.github.namanwtf.kaon.ime.LearnedDataActions
import io.github.namanwtf.kaon.ui.screens.LicencesScreen
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.DictionaryNotice
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The dictionary attribution (CC BY-SA 4.0 and the other source terms) must be reachable from the licences screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DictionaryNoticeTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun theShippedNoticeNamesEverySourceAndItsLicence() {
        val text = DictionaryNotice.load(context)
        for (needle in listOf("CC BY-SA 4.0", "wordfreq", "Google Books", "LDNOOBW", "CC BY 4.0", "SCOWL", "Kevin Atkinson", "SUBTLEX", "Wolf Garbe", "pyspellchecker", "Common Voice", "Universal Dependencies", "Hinglish-TOP", "Apache License",
            "Grant of Copyright License", "END OF TERMS AND CONDITIONS", "never_next_langs.txt")) {
            assertTrue(needle in text, "the notice must mention $needle")
        }
        assertFalse("\n   " in text, "continuation lines are joined for the narrow screen")
    }

    @Test
    fun licencesScreenShowsTheDictionaryNotice() {
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { LicencesScreen({}, {}) } }
        rule.onNodeWithText("Dictionary sources and licences").performScrollTo().assertExists()
        rule.onNodeWithText("Creative Commons Attribution-ShareAlike 4.0", substring = true).performScrollTo().assertExists()
        rule.onAllNodesWithText("Google Books", substring = true).assertCountEquals(2) // the credits list and the notice
    }

    @Test
    fun reflowJoinsContinuationLinesAndKeepsItems() {
        val raw = "Title\n=====\n\nSome text that\ncontinues here.\n\n1. First item\n   goes on\n   - sub item\n   continues\n2. Second\n"
        assertEquals("Title =====\n\nSome text that continues here.\n\n1. First item goes on\n- sub item continues\n2. Second", DictionaryNotice.reflow(raw))
    }

    @Test
    fun settingsActionsReportResultsAndHideExceptions() {
        val ok = object : LearnedDataActions {
            override fun learnedWordCount() = 3
            override fun clearAll() {}
            override fun exportTo(out: OutputStream) { out.write(1) }
            override fun importFrom(input: InputStream) = 2
        }
        val a = SettingsLearnedDataActions(ok)
        assertTrue(a.isAvailable)
        assertEquals(3, a.learnedWordCount())
        assertEquals(DataActionResult.Done(), a.clear())
        assertEquals(DataActionResult.Done(), a.export(ByteArrayOutputStream()))
        assertEquals(DataActionResult.Done("2 words"), a.import(ByteArrayInputStream(ByteArray(0))))
        val broken = object : LearnedDataActions {
            override fun learnedWordCount(): Int = error("x")
            override fun clearAll() = error("x")
            override fun exportTo(out: OutputStream) = error("x")
            override fun importFrom(input: InputStream): Int = throw IllegalArgumentException("damaged")
        }
        val b = SettingsLearnedDataActions(broken)
        assertEquals(null, b.learnedWordCount())
        assertEquals(DataActionResult.Failed, b.clear())
        assertEquals(DataActionResult.Failed, b.export(ByteArrayOutputStream()))
        assertEquals(DataActionResult.Failed, b.import(ByteArrayInputStream(ByteArray(0))))
    }
}
