package io.github.namanwtf.kaon.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.text.input.ImeAction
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

    private class Fake(words: List<String>, undone: List<Pair<String, String>> = emptyList(), fixed: List<Pair<String, String>> = emptyList()) : LearnedDataActions {
        val items = (
            words.map { LearnedWordItem(it, "en") } + undone.map { LearnedWordItem(it.first, "en", it.second) } +
                fixed.map { LearnedWordItem(it.first, "en", fixedTo = it.second) }
            ).toMutableList()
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
        var correctionsCleared = 0
        override fun clearCorrections(): DataActionResult {
            correctionsCleared++
            items.removeAll { it.fixedTo != null }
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

    private fun confirmRemove() =
        rule.onNode(hasText("Remove") and hasAnyAncestor(isDialog()))

    @Test
    fun listsSearchesAndRemovesOneWordAfterAskingAndNamingIt() {
        val fake = Fake(listOf("Kaon", "zorblax", "quuxify"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("3 learned words").assertExists()
        rule.onNodeWithText("Search learned words").performTextInput("zor")
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("quuxify").fetchSemanticsNodes().isEmpty(), "filtered out")
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        // the question names the word, and a cancel changes nothing
        rule.onNodeWithText("Remove zorblax?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(3, fake.items.size)
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        confirmRemove().performClick()
        rule.waitUntil(5_000) { fake.items.size == 2 }
        assertEquals(listOf("Kaon", "quuxify"), fake.items.map { it.word })
        // the message names the word and goes away by itself
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Removed zorblax.").fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(6_000)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Removed zorblax.").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun theSearchFieldEndsWithDoneNotSearch() {
        val fake = Fake(listOf("Kaon"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Kaon").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasImeAction(ImeAction.Done)).assertExists()
    }

    @Test
    fun undoneCorrectionsAreListedAndRemovedWithoutTheWord() {
        val fake = Fake(listOf("zorblax"), undone = listOf("cant" to "can't"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("cant \u2192 can't").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("1 learned word").assertExists()
        rule.onNodeWithText("1 correction you undid").assertExists()
        rule.onNodeWithText("Search learned words").performTextInput("can")
        rule.waitForIdle()
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.onNodeWithText("Remove cant \u2192 can't?").assertExists()
        confirmRemove().performClick()
        rule.waitUntil(5_000) { fake.items.size == 1 }
        assertEquals("zorblax", fake.items.single().word)
    }

    @Test
    fun yourCorrectionsAreListedApartAndRemovedOneByOne() {
        val fake = Fake(listOf("zorblax"), fixed = listOf("becuase" to "because", "teh" to "the"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("teh \u2192 the").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Your corrections").assertExists()
        rule.onNodeWithText("becuase \u2192 because").assertExists()
        rule.onNodeWithText("1 learned word").assertExists()
        rule.onNodeWithText("2 of your corrections").assertExists()
        rule.onNodeWithText("Search learned words").performTextInput("the")
        rule.waitForIdle()
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.onNodeWithText("Remove teh \u2192 the?").assertExists()
        confirmRemove().performClick()
        rule.waitUntil(5_000) { fake.items.size == 2 }
        assertEquals(listOf("zorblax", "becuase"), fake.items.map { it.word })
    }

    @Test
    fun allYourCorrectionsAreRemovedAfterAskingAndTheWordsStay() {
        val fake = Fake(listOf("zorblax"), undone = listOf("cant" to "can't"), fixed = listOf("becuase" to "because", "teh" to "the"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("teh \u2192 the").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Remove all corrections").performScrollTo().performClick()
        rule.onNodeWithText("Remove all your corrections?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(0, fake.correctionsCleared)
        rule.onNodeWithText("Remove all corrections").performScrollTo().performClick()
        rule.onNode(hasText("Remove all") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { fake.correctionsCleared == 1 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("teh \u2192 the").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("zorblax", "cant"), fake.items.map { it.word }, "the learned words and the undone corrections stay")
        assertTrue(rule.onAllNodesWithText("Remove all corrections").fetchSemanticsNodes().isEmpty(), "nothing left to remove")
    }

    @Test
    fun aSearchHidesRemoveAllCorrections() {
        val fake = Fake(listOf("zorblax"), fixed = listOf("becuase" to "because", "teh" to "the"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("teh \u2192 the").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Remove all corrections").assertExists()
        rule.onNodeWithText("Search learned words").performTextInput("teh")
        rule.waitForIdle()
        rule.onNodeWithText("teh \u2192 the").assertExists()
        assertTrue(
            rule.onAllNodesWithText("Remove all corrections").fetchSemanticsNodes().isEmpty(),
            "while a search shows only some, \"all\" would remove the hidden ones too",
        )
    }

    @Test
    fun aLongListOfWordsNeverHidesYourCorrections() {
        val fake = Fake((0 until 250).map { "w%03d".format(it) }, fixed = listOf("becuase" to "because", "teh" to "the"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("w000").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("teh \u2192 the").assertExists()
        rule.onNodeWithText("becuase \u2192 because").assertExists()
        rule.onNodeWithText("Showing the first 200.", substring = true).assertExists()
    }

    @Test
    fun saysItIsLoadingWhileTheListIsRead() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val slow = object : LearnedDataActions {
            override val isAvailable = true
            override fun learnedWords(): List<LearnedWordItem> {
                gate.await(10, java.util.concurrent.TimeUnit.SECONDS)
                return listOf(LearnedWordItem("zorblax", "en"))
            }
        }
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(slow) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Loading", substring = true).fetchSemanticsNodes().isNotEmpty() }
        gate.countDown()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("Loading", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun clearAllUsesTheWordingOfThePrivacyScreenAndAsksFirst() {
        val fake = Fake(listOf("Kaon", "zorblax"))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Kaon").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNodeWithText("Clear learned words?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(0, fake.cleared)
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNodeWithText("Clear").performClick()
        rule.waitUntil(5_000) { fake.cleared == 1 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Nothing learned yet.", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theQuestionAboutOneWordSurvivesAFoldOrAnUnfold() = runComposeUiTest {
        val fake = Fake(listOf("zorblax"))
        val restoration = StateRestorationTester(this)
        restoration.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Remove").performScrollTo().performClick()
        onNodeWithText("Remove zorblax?").assertExists()
        restoration.emulateSaveAndRestore()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Remove zorblax?").fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theSearchTextIsNotKeptOverAFoldOrAnUnfold() = runComposeUiTest {
        // deliberately changed in 0.1.9: the search may match a learned address or number, so it is not in the saved state
        val fake = Fake(listOf("Kaon", "zorblax"))
        val restoration = StateRestorationTester(this)
        restoration.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Search learned words").performTextInput("zor")
        waitForIdle()
        assertTrue(onAllNodesWithText("Kaon").fetchSemanticsNodes().isEmpty(), "filtered")
        restoration.emulateSaveAndRestore()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Kaon").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("zorblax").fetchSemanticsNodes().isNotEmpty(), "the whole list again")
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
