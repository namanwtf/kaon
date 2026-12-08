package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.LearnedWordsScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.filterPersonal
import io.github.namanwtf.kaon.ui.screens.fingerprint
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import io.github.namanwtf.kaon.ui.state.PersonalItem
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "What Kaon has learned": words by kind, and the learned email addresses, phone numbers and addresses, hidden until tapped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LearnedPersonalScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val light = UiThemeSpec(dark = false, dynamic = false, amoled = false)

    private class Fake(words: List<String>, details: List<PersonalItem>, val detailsReadable: Boolean = true) : LearnedDataActions {
        val items = words.map { LearnedWordItem(it, "en") }.toMutableList()
        val personal = details.toMutableList()
        var personalCleared = 0
        var cleared = 0
        override val isAvailable = true
        override fun learnedWords(): List<LearnedWordItem> = items.toList()
        override fun forget(item: LearnedWordItem): DataActionResult =
            if (items.remove(item)) DataActionResult.Done() else DataActionResult.Failed
        override fun clear(): DataActionResult {
            cleared++
            items.clear()
            personal.clear()
            return DataActionResult.Done()
        }
        override fun personalDetails(): List<PersonalItem>? = if (detailsReadable) personal.toList() else null
        override fun forgetPersonal(item: PersonalItem): DataActionResult =
            if (personal.remove(item)) DataActionResult.Done() else DataActionResult.Failed
        override fun clearPersonal(): DataActionResult {
            personalCleared++
            personal.clear()
            return DataActionResult.Done()
        }
    }

    private val email = PersonalItem(PersonalKind.EMAIL, "naman@gmail.com")
    private val phone = PersonalItem(PersonalKind.PHONE, "+91 98765 43210")
    private val address = PersonalItem(PersonalKind.ADDRESS, "12 MG Road\nBengaluru 560001")

    private fun exists(text: String, substring: Boolean = false) =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun wordsAreGroupedIntoNamesAndPlacesAndWords() {
        val fake = Fake(listOf("Pune", "Kaon", "zorblax"), emptyList())
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("zorblax") }
        rule.onNodeWithText("Names and places").assertExists()
        rule.onNodeWithText("Words").assertExists()
        rule.onNodeWithText("3 learned words").assertExists()
        assertFalse(exists("Email addresses, phone numbers and addresses"), "no empty section")
    }

    @Test
    fun personalDetailsAreHiddenUntilTappedAndHiddenAgainWithASecondTap() {
        val fake = Fake(listOf("zorblax"), listOf(email, phone, address))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.onNodeWithText("Email addresses, phone numbers and addresses").assertExists()
        rule.onNodeWithText("+91 ••••• •3210").assertExists()
        rule.onNodeWithText("1• M• R••• B•••••••• 5•••••").assertExists()
        assertFalse(exists("naman@gmail.com"))
        assertFalse(exists("+91 98765 43210"))
        rule.onNodeWithText("Email address").assertExists()
        rule.onNodeWithText("Phone number").assertExists()
        rule.onNodeWithText("n***@gmail.com").performScrollTo().performClick()
        rule.waitUntil(5_000) { exists("naman@gmail.com") }
        assertFalse(exists("+91 98765 43210"), "only the one tapped")
        rule.onNodeWithText("naman@gmail.com").performClick()
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        assertFalse(exists("naman@gmail.com"))
    }

    @Test
    fun aPersonalDetailIsRemovedAfterAskingWithItHidden() {
        val fake = Fake(emptyList(), listOf(email))
        rule.setContent { KaonTheme(light) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        assertFalse(exists("Nothing learned yet."), "personal details alone are something learned")
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.onNodeWithText("Remove n***@gmail.com?").assertExists()
        rule.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { fake.personal.isEmpty() }
        rule.waitUntil(5_000) { exists("Removed n***@gmail.com.") }
    }

    @Test
    fun searchFindsPersonalDetailsToo() {
        val fake = Fake(listOf("zorblax"), listOf(email, phone))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.onNodeWithText("Search learned words").performTextInput("gmail")
        rule.waitForIdle()
        assertTrue(exists("n***@gmail.com"))
        assertFalse(exists("+91 ••••• •3210"))
        assertFalse(exists("zorblax"))
    }

    @Test
    fun clearAllForgetsPersonalDetailsToo() {
        val fake = Fake(listOf("zorblax"), listOf(email))
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNode(hasText("Clear") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { fake.cleared == 1 }
        rule.waitUntil(5_000) { !exists("n***@gmail.com") }
    }

    @Test
    fun howYouTypeIsALinkToTypingOnlyWhenGiven() {
        var opened = 0
        var link by androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)
        val fake = Fake(listOf("zorblax"), emptyList())
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake, onOpenTyping = link) {} } }
        rule.waitUntil(5_000) { exists("zorblax") }
        assertFalse(exists("How you type"))
        link = { opened++ }
        rule.onNodeWithText("How you type").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun filterPersonalIgnoresCase() {
        assertEquals(listOf(email), filterPersonal(listOf(email, phone), " GMAIL "))
        assertEquals(2, filterPersonal(listOf(email, phone), "").size)
    }

    @Test
    fun privacyHasTheSwitchAndADeleteThatAsksFirst() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = KaonPrefs.from(context)
        prefs.learnPersonal = true
        val fake = Fake(listOf("zorblax"), listOf(email))
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(prefs), fake, onOpenBackground = {}) {} } }
        rule.onNodeWithText("Learn email addresses, phone numbers and addresses").performScrollTo().performClick()
        rule.waitForIdle()
        assertFalse(prefs.learnPersonal)
        assertEquals(listOf(email), fake.personal, "switching off deletes nothing")
        rule.onNodeWithText("Delete email addresses, phone numbers and addresses").performScrollTo().performClick()
        rule.onNodeWithText("Delete learned email addresses, phone numbers and addresses?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(0, fake.personalCleared)
        rule.onNodeWithText("Delete email addresses, phone numbers and addresses").performScrollTo().performClick()
        rule.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { fake.personalCleared == 1 }
        assertEquals(listOf("zorblax"), fake.items.map { it.word }, "the words are kept")
        rule.waitUntil(5_000) { exists("Deleted.") }
        prefs.learnPersonal = true
    }

    @Test
    fun theSavedStateHoldsNoSearchText() {
        val registry = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        val fake = Fake(emptyList(), listOf(email, phone))
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides registry) {
                KaonTheme(dark) { LearnedWordsScreen(fake) {} }
            }
        }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.onNodeWithText("Search learned words").performTextInput("naman@gma")
        rule.onNodeWithText("Search learned words").performTextInput("98765")
        rule.waitForIdle()
        val saved = deep(rule.runOnIdle { registry.performSave() })
        assertFalse("naman" in saved || "98765" in saved, "the search text, which matches a learned detail, is not saved: $saved")
    }

    @Test
    fun theSavedStateHoldsNoLearnedValueWhileARemovalIsAsked() {
        val registry = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        val fake = Fake(emptyList(), listOf(email, phone))
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides registry) {
                KaonTheme(dark) { LearnedWordsScreen(fake) {} }
            }
        }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.onAllNodesWithText("Remove")[1].performScrollTo().performClick()
        rule.onNodeWithText("Remove +91 ••••• •3210?").assertExists()
        rule.waitForIdle()
        val saved = deep(rule.runOnIdle { registry.performSave() })
        assertFalse("98765" in saved || "43210" in saved, saved)
        assertFalse("naman@gmail.com" in saved, saved)
        assertFalse("•3210" in saved || "n***" in saved, "not even the masked form is saved: $saved")
        val ask = phone.fingerprint()
        assertTrue(ask in saved, "the question is saved by a fingerprint of the detail: $saved")
        assertEquals(32, ask.length)
        assertTrue(ask.all { it in "0123456789abcdef" })
    }

    @Test
    fun aRestoredQuestionRemovesTheDetailItWasAskedAboutEvenWhenTheListChangedOrder() {
        val nikhil = PersonalItem(PersonalKind.EMAIL, "nikhil@gmail.com")
        val fake = Fake(emptyList(), listOf(email, nikhil))
        val tester = StateRestorationTester(rule)
        tester.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("n***@gmail.com").fetchSemanticsNodes().size == 2 }
        rule.onAllNodesWithText("Remove")[1].performScrollTo().performClick() // nikhil@gmail.com, the second
        rule.onNodeWithText("Remove n***@gmail.com?").assertExists()
        fake.personal.reverse() // the list is read again in another order after the restore (a value learned meanwhile)
        tester.emulateSavedInstanceStateRestore()
        rule.waitUntil(5_000) { exists("Remove n***@gmail.com?") }
        rule.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { fake.personal.size == 1 }
        assertEquals(listOf(email), fake.personal, "the one asked about went, not the one now in its place")
    }

    @Test
    fun personalDetailsThatCannotBeReadAreSaidToBeUnavailableNotNone() {
        val fake = Fake(emptyList(), emptyList(), detailsReadable = false)
        rule.setContent { KaonTheme(dark) { LearnedWordsScreen(fake) {} } }
        rule.waitUntil(5_000) { exists("What Kaon has learned cannot be listed right now.") }
        assertFalse(exists("Nothing learned yet.", substring = true))
    }

    /** Everything in a saved state, as text (maps and lists opened). */
    private fun deep(v: Any?): String = when (v) {
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { "${it.key}=${deep(it.value)}" }
        is Iterable<*> -> v.joinToString(",", "[", "]") { deep(it) }
        is Array<*> -> v.joinToString(",", "[", "]") { deep(it) }
        else -> v.toString()
    }
}
