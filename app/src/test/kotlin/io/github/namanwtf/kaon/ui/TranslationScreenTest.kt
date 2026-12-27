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
import io.github.namanwtf.kaon.ui.state.TranslationEngineInfo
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

    /**
     * A phone updated from 0.1.37 with translate-engine-1: Hindi is ready, the engine card offers the faster engine quietly, and
     * it comes only after a tap and a confirmation that names it with its size.
     */
    @Test
    fun theOlderEngineKeepsWorkingAndTheUpdateIsOfferedQuietly() {
        var updates = 0
        val host = object : TranslationHost {
            override val supported = true
            override val languages = ModelCatalog.BUILT_IN.languages.map { l ->
                TranslationLanguage(
                    l.code, l.downloadBytes, l.diskBytes,
                    if (l.code == "hi") LanguageModelState.Ready(l.diskBytes) else LanguageModelState.Missing,
                    runsOnOlderEngine = ModelCatalog.BUILT_IN.inFirstRelease(l.code),
                )
            }
            override val engine = TranslationEngineInfo(
                "arm64-v8a", "libkaontranslate-arm64-v8a.so", 7_885_864, onPhone = true, diskBytes = 7_884_856, release = "translate-engine-2", older = true,
            )
            override fun download(code: String) {}
            override fun updateEngine() { updates++ }
            override fun cancel() {}
            override fun remove(code: String) {}
            override fun dismiss(code: String) {}
            override fun refresh() {}
        }
        val prefs = KaonPrefs(FakeSharedPreferences())
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { TranslationScreen(rememberPrefsModel(prefs), host) {} } }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("Faster language switching: 7.6 MB update", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, updates, "never by itself")
        rule.onAllNodesWithText("Update")[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("Update the translation engine?").fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("Translation engine (arm64-v8a), 7.6 MB", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, updates)
        rule.onNode(androidx.compose.ui.test.hasText("Download") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(1, updates)
        // a first-release language brings no engine with engine-1 on the phone; a new one brings the update with it
        val hi = host.languages.single { it.code == "hi" }
        val ja = host.languages.single { it.code == "ja" }
        assertEquals(false, host.engine.comesWith(host.languages.single { it.code == "ta" }))
        assertEquals(true, host.engine.comesWith(ja))
        assertEquals(true, hi.runsOnOlderEngine)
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
