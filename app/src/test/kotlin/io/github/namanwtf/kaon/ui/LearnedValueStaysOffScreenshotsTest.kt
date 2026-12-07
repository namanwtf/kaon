package io.github.namanwtf.kaon.ui

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.ui.screens.LearnedWordsScreen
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
import kotlin.test.assertEquals

/** While a learned email address, phone number or address is shown in full, the window is secure: not in the recents screenshot. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LearnedValueStaysOffScreenshotsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val email = PersonalItem(PersonalKind.EMAIL, "naman@gmail.com")

    private val actions = object : LearnedDataActions {
        override val isAvailable = true
        override fun learnedWords(): List<LearnedWordItem> = emptyList()
        override fun personalDetails(): List<PersonalItem> = listOf(email)
    }

    private fun exists(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun secure(): Boolean = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun theWindowIsSecureOnlyWhileAValueIsShownInFull() {
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { LearnedWordsScreen(actions) {} } }
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        assertEquals(false, secure(), "masked: an ordinary window")
        rule.onNodeWithText("n***@gmail.com").performScrollTo().performClick()
        rule.waitUntil(5_000) { exists("naman@gmail.com") }
        rule.waitForIdle()
        assertEquals(true, secure(), "shown in full: kept out of the recent apps screenshot")
        rule.onNodeWithText("naman@gmail.com").performClick()
        rule.waitUntil(5_000) { exists("n***@gmail.com") }
        rule.waitForIdle()
        assertEquals(false, secure(), "hidden again")
    }
}
