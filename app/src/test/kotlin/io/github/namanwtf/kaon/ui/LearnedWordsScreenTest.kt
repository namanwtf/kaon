package io.github.namanwtf.kaon.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.StateRestorationTester
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.namanwtf.kaon.ui.screens.LearnedWordsScreen
import io.github.namanwtf.kaon.ui.screens.filterLearned
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The learned-words list: search, remove one, delete all, and the search text surviving a fold or unfold. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LearnedWordsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    private class Fake(words: List<String>) : LearnedDataActions {
        val items = words.map { LearnedWordItem(it, "en") }.toMutableList()
        var cleared = 0
        override val isAvailable = true
        override fun learnedWords(): List<LearnedWordItem> = items.toList()
        override fun forget(item: LearnedWordItem): DataActionResult =
            if (items.remove(item)) DataActionResult.Done() else DataActionResult.Failed
        override fun clear(): DataActionResult {
            cleared++
            items.clear()
            return DataActionResult.Done()
        }
    }

    @Test
    fun filterIgnoresCaseAndSurroundingSpaces() {
        val all = listOf("Kaon", "kaleidoscope", "zorblax").map { LearnedWordItem(it, "en") }
        assertEquals(listOf("Kaon", "kaleidoscope"), filterLearned(all, " KA ").map { it.word })
        assertEquals(3, filterLearned(all, "").size)
        assertEquals(0, filterLearned(all, "q").size)
    }

    @Test
    fun listsSearchesAndRemovesOneWord() {
        val fake = Fake(listOf("Kaon", "zorblax", "quuxify"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("3 learned words").assertExists()
        rule.onNodeWithText("Search learned words").performTextInput("zor")
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("quuxify").fetchSemanticsNodes().isEmpty(), "filtered out")
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.items.size == 2 }
        assertEquals(listOf("Kaon", "quuxify"), fake.items.map { it.word })
    }

    @Test
    fun deleteAllAsksFirst() {
        val fake = Fake(listOf("Kaon", "zorblax"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Kaon").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Delete all learned data").performScrollTo().performClick()
        rule.onNodeWithText("Delete all learned data?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(0, fake.cleared)
        rule.onNodeWithText("Delete all learned data").performScrollTo().performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntil(5_000) { fake.cleared == 1 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Nothing learned yet.", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theSearchTextSurvivesAFoldOrAnUnfold() = runComposeUiTest {
        val fake = Fake(listOf("Kaon", "zorblax"))
        val restoration = StateRestorationTester(this)
        restoration.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Search learned words").performTextInput("zor")
        waitForIdle()
        restoration.emulateSaveAndRestore()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Kaon").fetchSemanticsNodes().isEmpty(), "still filtered after the restore")
    }

    @Test
    fun saysWhatToDoWhenThereIsNothing() {
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(Fake(emptyList())) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Nothing learned yet.", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aListThatCannotBeReadSaysSo() {
        val broken = object : LearnedDataActions {
            override val isAvailable = true
            override fun learnedWords(): List<LearnedWordItem>? = throw IllegalStateException("secret-detail")
        }
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(broken) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("cannot be listed", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("secret-detail", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
