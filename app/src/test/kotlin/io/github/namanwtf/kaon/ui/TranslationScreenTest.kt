package io.github.namanwtf.kaon.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.TranslationScreen
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.TranslationLanguage
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings, Translation before the model release exists: a calm note, not an error, and nothing done without a tap. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TranslationScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private class Host : TranslationHost {
        val downloads = ArrayList<String>()
        val dismissed = ArrayList<String>()
        override val supported = true
        override val languages = ModelCatalog.BUILT_IN.languages.mapIndexed { i, l ->
            TranslationLanguage(l.code, l.downloadBytes, l.diskBytes, if (i == 0) LanguageModelState.NotPublished else LanguageModelState.Missing)
        }
        override fun download(code: String) { downloads += code }
        override fun cancel() {}
        override fun remove(code: String) {}
        override fun dismiss(code: String) { dismissed += code }
        override fun refresh() {}
    }

    @Test
    fun downloadsThatAreNotPublishedYetAreSaidCalmlyAndCheckedAgainOnlyOnATap() {
        val host = Host()
        val prefs = KaonPrefs(FakeSharedPreferences())
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { TranslationScreen(rememberPrefsModel(prefs), host) {} } }
        rule.waitForIdle()
        val note = rule.onAllNodesWithText("language downloads are not available yet", substring = true)
        assertEquals(1, note.fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("the download stopped", substring = true).fetchSemanticsNodes().size, "not shown as a failure")
        assertEquals(emptyList(), host.downloads, "nothing is asked of the network by itself")
        rule.onAllNodesWithText("Check again")[0].performScrollTo().performClick()
        assertEquals(listOf(host.languages[0].code), host.downloads)
        rule.onAllNodesWithText("Dismiss")[0].performScrollTo().performClick()
        assertEquals(listOf(host.languages[0].code), host.dismissed)
    }

    /** The keyboard's languages first, in their order, then the others by name; the names say which Chinese, and Filipino. */
    @Test
    fun theKeyboardsLanguagesComeFirstThenTheOthersByName() {
        fun lang(code: String) = TranslationLanguage(code, 1, 1, LanguageModelState.Missing)
        val all = listOf("hi", "es", "ja", "zh", "zh_hant", "tl", "de").map(::lang)
        val ordered = io.github.namanwtf.kaon.ui.screens.inSettingsOrder(all, listOf("ja", "en", "de", "ja")) {
            io.github.namanwtf.kaon.ime.TranslateBar.nameOf(it)
        }
        assertEquals(listOf("ja", "de", "zh", "zh_hant", "tl", "hi", "es"), ordered.map { it.code })
        assertEquals("Chinese (Simplified)", io.github.namanwtf.kaon.ime.TranslateBar.nameOf("zh"))
        assertEquals("Chinese (Traditional)", io.github.namanwtf.kaon.ime.TranslateBar.nameOf("zh_hant"))
        assertEquals("Filipino", io.github.namanwtf.kaon.ime.TranslateBar.nameOf("tl"))
        assertEquals("Japanese", io.github.namanwtf.kaon.ime.TranslateBar.nameOf("ja"))
    }
}
