package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import org.junit.After
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The swipe settings say, calmly, when the neural swipe model is off on this phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SwipeDecoderNoteTest {
    @get:Rule
    val rule = createComposeRule()

    private class Fixed(private val s: NeuralStatus) : NeuralGuard {
        override fun mayUseNeural() = s == NeuralStatus.AVAILABLE
        override fun status() = s
        override val proven = false
        override fun beginFirstUse() {}
        override fun endFirstUse(ran: Boolean) {}
    }

    @After
    fun tearDown() = NeuralGuards.install(null)

    private fun show(s: NeuralStatus) {
        NeuralGuards.install(Fixed(s))
        val prefs = KaonPrefs.from(ApplicationProvider.getApplicationContext<Context>())
        prefs.swipeTyping = true // the note is about the model of a swipe typing that is on
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { GesturesScreen(rememberPrefsModel(prefs)) {} } }
    }

    @Test
    fun theNoteIsShownWhereTheCpuIsNotTrusted() {
        show(NeuralStatus.CPU_UNSUPPORTED)
        awaitNote()
        rule.onNodeWithText("Using the simple decoder on this phone", substring = true).assertExists()
    }

    private fun awaitNote() {
        // the guard is asked off the main thread
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Using the simple decoder on this phone", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun theNoteIsShownAfterACrash() {
        show(NeuralStatus.DISABLED_AFTER_CRASH)
        awaitNote()
        rule.onNodeWithText("Using the simple decoder on this phone", substring = true).assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SwipeDecoderNoteAbsentTest {
    @get:Rule
    val rule = createComposeRule()

    @After
    fun tearDown() = NeuralGuards.install(null)

    @Test
    fun noNoteWhereTheModelIsAvailable() {
        NeuralGuards.install(object : NeuralGuard {
            override fun mayUseNeural() = true
            override val proven = true
            override fun beginFirstUse() {}
            override fun endFirstUse(ran: Boolean) {}
        })
        val prefs = KaonPrefs.from(ApplicationProvider.getApplicationContext<Context>())
        prefs.swipeTyping = true
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { GesturesScreen(rememberPrefsModel(prefs)) {} } }
        rule.waitForIdle()
        Thread.sleep(500) // the guard answers on another thread; AVAILABLE shows nothing either way, this only gives a wrong answer time to arrive
        rule.waitForIdle()
        rule.onNodeWithText("Using the simple decoder on this phone", substring = true).assertDoesNotExist()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SwipeOffHintTest {
    @get:Rule
    val rule = createComposeRule()

    @After
    fun tearDown() = NeuralGuards.install(null)

    @Test
    fun theSwitchSaysItIsOffByDefaultAndTheHintGoesWhenItIsOn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = KaonPrefs.from(context)
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { GesturesScreen(rememberPrefsModel(prefs)) {} } }
        val hint = "Off by default for now: turn it on to swipe across the letters."
        rule.onNodeWithText(hint).assertExists()
        rule.onAllNodes(isToggleable())[0].performClick() // the first switch of the screen is swipe typing
        rule.waitForIdle()
        assertTrue(prefs.swipeTyping, "the row turns swipe typing on")
        rule.onNodeWithText(hint).assertDoesNotExist()
    }
}
