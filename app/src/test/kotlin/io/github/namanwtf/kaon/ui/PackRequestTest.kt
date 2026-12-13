package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.packName
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * The keyboard's pack notice opens Settings, Languages at the pack's confirmation (ime/PackNotice): the dialog comes once, and
 * nothing is downloaded before its Download is tapped. A pack already there (or on its way) opens no dialog.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PackRequestTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Packs(var state: PackState) : LanguagePacksHost {
        val downloads = ArrayList<String>()
        override val packs: List<PackRow>
            get() = listOf(PackRow("bn", listOf("bn_inscript", "bn_translit_qwerty"), listOf(PackFileKind.DICTIONARY, PackFileKind.TRANSLIT), 4, 700_000, 2_000_000, state))
        override fun download(id: String, thenAdd: String?) { downloads += id }
        override fun cancel() {}
        override fun remove(id: String) {}
        override fun dismiss(id: String) {}
        override fun refresh() {}
    }

    private fun show(packs: Packs, request: String?, shown: () -> Unit = {}) {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = KaonPrefs.from(context)
        prefs.enabledLayouts = listOf("en_qwerty", "bn_translit_qwerty")
        rule.setContent {
            KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) {
                LanguagesScreen(rememberPrefsModel(prefs), packs, packRequest = request, onPackRequestShown = shown) {}
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun theRequestOpensThePacksConfirmationAndOnlyItsTapDownloads() {
        val packs = Packs(PackState.Missing)
        var shown = 0
        show(packs, "bn_translit_qwerty") { shown++ }
        val title = context.getString(R.string.ui_pack_get_title, packName("bn"))
        rule.onNodeWithText(title).assertExists()
        assertEquals(1, shown, "the request is used once")
        assertEquals(emptyList(), packs.downloads, "nothing before the tap")
        rule.onNode(hasText(context.getString(R.string.ui_pack_get_yes)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(listOf("bn"), packs.downloads)
        rule.onAllNodesWithText(title).assertCountEquals(0)
    }

    @Test
    fun aPackAlreadyThereOpensNoDialog() {
        val packs = Packs(PackState.Ready(2_000_000))
        show(packs, "bn_translit_qwerty")
        rule.onAllNodesWithText(context.getString(R.string.ui_pack_get_title, packName("bn"))).assertCountEquals(0)
        assertEquals(emptyList(), packs.downloads)
    }

    @Test
    fun aRequestDuringTheOnboardingIsDroppedNotKeptForLater() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(UiPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        var request by mutableStateOf<String?>("bn_translit_qwerty")
        var shown = 0
        val packs = Packs(PackState.Missing)
        rule.setContent {
            SettingsApp(
                prefs = KaonPrefs.from(context),
                uiPrefs = UiPrefs.from(context),
                imeStatus = ImeStatus(enabled = true, selected = true),
                voiceState = VoiceAddonState.NOT_INSTALLED,
                voice = object : VoiceAddonStatus { override fun state() = VoiceAddonState.NOT_INSTALLED },
                learned = NoLearnedData,
                versionName = "test",
                platform = object : PlatformActions {
                    override fun openImeSettings() {}
                    override fun showImePicker() {}
                    override fun openUrl(url: String) {}
                    override fun startIntent(intent: Intent) {}
                },
                languagePacks = { packs },
                packRequest = request,
                onPackRequestShown = { shown++; request = null },
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText("Try it out").assertExists() // the first-run setup stays where it is
        assertEquals(1, shown, "the request is cleared at once")
        assertEquals(null, request)
        rule.onAllNodesWithText(context.getString(R.string.ui_pack_get_title, packName("bn"))).assertCountEquals(0)
        assertEquals(emptyList(), packs.downloads)
    }
}
