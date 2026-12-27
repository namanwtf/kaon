package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.WritingHelpScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.WritingHelpHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings, Writing help's download card, drawn by the card it shares with the sticker pack (PackCards): the choice of model
 * (Download for the small one, Larger model; on the phone, the other model in its place) is still there, and cancelling the
 * question goes back to the model on the phone while confirming downloads the one chosen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WritingHelpScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val theme = UiThemeSpec(dark = false, dynamic = false, amoled = false)

    private class Host(override val state: WritingHelpState, override val usingLarger: Boolean = false) : WritingHelpHost {
        val calls = ArrayList<String>()
        override val supported = true
        override val abi = "arm64-v8a"
        override val downloadBytes = 110_000_000L
        override val modelBytes = 105_000_000L
        override val engineBytes = 5_000_000L
        override val diskBytes = 110_000_000L
        override val modelMissing = state !is WritingHelpState.Ready
        override val engineMissing = state !is WritingHelpState.Ready
        override val largerBytes = 230_000_000L
        override var larger = false
        override fun select(larger: Boolean) {
            this.larger = larger
            calls += "select $larger"
        }
        override fun download() { calls += "download larger=$larger" }
        override fun cancel() { calls += "cancel" }
        override fun remove() { calls += "remove" }
        override fun dismiss() { calls += "dismiss" }
        override fun refresh() {}
    }

    private fun show(host: Host) {
        rule.setContent { KaonTheme(theme) { WritingHelpScreen(rememberPrefsModel(KaonPrefs.from(context)), host) {} } }
    }

    @Test
    fun withNothingOnThePhoneBothModelsAreOfferedAndCancelGoesBack() {
        val host = Host(WritingHelpState.Missing)
        show(host)
        val larger = context.getString(R.string.ui_writing_larger)
        rule.onNodeWithText(context.getString(R.string.ui_writing_download)).performScrollTo()
        rule.onNodeWithText(larger).performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.ui_writing_cancel)).performClick()
        assertEquals(listOf("select true", "select false"), host.calls, "Cancel goes back to the model on the phone (none: the small one)")
        rule.onNodeWithText(larger).performScrollTo().performClick()
        rule.onAllNodesWithText(context.getString(R.string.ui_writing_confirm_yes))[1].performClick()
        assertEquals(listOf("select true", "select false", "select true", "download larger=true"), host.calls, "the model chosen is downloaded")
    }

    @Test
    fun theSmallModelOnThePhoneOffersDeleteAndTheLargerOne() {
        val host = Host(WritingHelpState.Ready(110_000_000L))
        show(host)
        rule.onNodeWithText(context.getString(R.string.ui_writing_delete)).performScrollTo()
        rule.onNodeWithText(context.getString(R.string.ui_writing_larger)).performScrollTo().performClick()
        assertEquals(listOf("select true"), host.calls)
    }

    @Test
    fun theLargerModelOnThePhoneOffersTheSmallOne() {
        val host = Host(WritingHelpState.Ready(235_000_000L), usingLarger = true)
        show(host)
        rule.onNodeWithText(context.getString(R.string.ui_writing_smaller)).performScrollTo().performClick()
        assertEquals(listOf("select false"), host.calls)
        assertTrue(rule.onAllNodesWithText(context.getString(R.string.ui_writing_larger)).fetchSemanticsNodes().isEmpty())
    }
}
