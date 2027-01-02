package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.dictation.SpeechPackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.PackFlavor
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.screens.VoiceSetupScreen
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoicePackOffer
import io.github.namanwtf.kaon.ui.state.VoicePacks
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The download screens as a phone draws them, dark theme: Settings, Voice typing (the speech model with a voice pack missing,
 * nothing on the phone, everything on it), the voice setup screen, and Settings, Languages (a language ready, one missing
 * parts, one downloading). With `KAON_SCREENSHOTS` set to a directory the pictures are written there (`<prefix>-*.png`,
 * `KAON_SHOTS_PREFIX`, "after" by default); without it the screens are only drawn, which checks that they compose.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DownloadScreensShotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val prefix = System.getenv("KAON_SHOTS_PREFIX") ?: "after"

    @Before
    fun setUp() {
        prefs = KaonPrefs.from(context)
        prefs.resetAll()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = System.getenv("KAON_SCREENSHOTS") ?: return
        File(dir).mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, "$prefix-$name.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private class FakeSpeech(start: SpeechModelState = SpeechModelState.Missing) : SpeechModelHost {
        override var state: SpeechModelState by mutableStateOf(start)
        override fun download() {}
        override fun cancel() {}
        override fun remove() {}
        override fun dismiss() {}
        override fun refresh() {}
    }

    private class FakePacks(override val packs: List<PackRow>) : LanguagePacksHost {
        override fun download(id: String, thenAdd: String?) {}
        override fun cancel() {}
        override fun remove(id: String) {}
        override fun dismiss(id: String) {}
        override fun refresh() {}
    }

    private val mb = 1_048_576L

    /** The owner's phone: Hinglish, whose pack (hi-mr-ur) is 45 MB with the engine and the voice detectors, 41 MB alone. */
    private fun hinglish(state: SpeechModelState) = VoicePacks(
        listOf(VoicePackOffer("hi-mr-ur", listOf(SpeechPackCatalog.HINGLISH), 45, emptyList(), FakeSpeech(state), ownMegabytes = 41)),
        emptyList(),
    )

    private fun voice(name: String, speech: SpeechModelState, pack: SpeechModelState, accurate: SpeechModelState = SpeechModelState.Missing) {
        prefs.enabledLayouts = listOf("hi_latn_qwerty")
        val packs = hinglish(pack)
        val folds = io.github.namanwtf.kaon.ui.state.DisclosureState()
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.namanwtf.kaon.ui.state.LocalDisclosure provides folds) {
            KaonTheme(dark) {
                VoiceScreen(
                    rememberPrefsModel(prefs), VoiceAddonState.NOT_INSTALLED, canInstall = false, canOpenSetup = false,
                    onInstall = {}, onOpenSetup = {}, onBack = {},
                    builtIn = BuiltInVoice(FakeSpeech(speech), micGranted = true, onAllowMic = {}, onUninstallAddon = {},
                        accurate = FakeSpeech(accurate), packs = { packs }),
                )
            }
            }
        }
        shot(name)
    }

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    fun voiceWithTheSpeechModelAndNoPack() = voice("voice-model-no-pack", SpeechModelState.Ready(58 * mb), SpeechModelState.Missing)

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    fun voiceWithNothing() = voice("voice-nothing", SpeechModelState.Missing, SpeechModelState.Missing)

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    fun voiceWithEverything() = voice("voice-everything", SpeechModelState.Ready(58 * mb), SpeechModelState.Ready(45 * mb))

    @Test
    fun voiceSetup() {
        val packs = hinglish(SpeechModelState.Missing)
        rule.setContent {
            KaonTheme(dark) {
                VoiceSetupScreen(
                    micGranted = true, micBlocked = false, model = SpeechModelState.Missing, redownload = false,
                    onAllowMic = {}, onOpenAppSettings = {}, onDownload = {}, onCancelDownload = {}, onDismissError = {}, onClose = {},
                    packs = packs,
                )
            }
        }
        shot("voice-setup")
    }

    private fun rows(flavor: PackFlavor, state: (String) -> PackState): List<PackRow> =
        File("src/main/assets/" + flavor.asset).inputStream().use { LanguagePackCatalog.parse(it, flavor) }.packs.map { p ->
            PackRow(p.id, p.layouts, p.kinds, p.files.size, p.downloadBytes, p.diskBytes, state(p.id))
        }

    private val language get() = FakePacks(rows(PackFlavor.LANGUAGE) { PackState.Missing })
    private val predictions get() = FakePacks(rows(PackFlavor.PREDICTION) { if (it == "en") PackState.Ready(9 * mb) else PackState.Missing })
    private val emoji get() = FakePacks(rows(PackFlavor.EMOJI) { if (it == "hi") PackState.Downloading(4_000, 10_000) else PackState.Missing })

    /** English ready (its next-word model on the phone), German missing its parts, Hindi's emoji downloading, Bengali missing its pack. */
    @Test
    fun languages() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz", "hi_inscript", "bn_inscript")
        rule.setContent { KaonTheme(dark) { LanguagesScreen(rememberPrefsModel(prefs), language, predictions = predictions, emojiPacks = emoji) {} } }
        shot("languages")
    }

    /** The same, on a tall screen: everything down to the languages that are not in use. */
    @Test
    @Config(qualifiers = "w411dp-h2600dp-xxhdpi")
    fun languagesFull() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz", "hi_inscript", "bn_inscript")
        rule.setContent { KaonTheme(dark) { LanguagesScreen(rememberPrefsModel(prefs), language, predictions = predictions, emojiPacks = emoji) {} } }
        shot("languages-full")
    }

    /** Settings, Typing down to its per-language downloads ("Better suggestions", "Emoji in your languages"). */
    @Test
    @Config(qualifiers = "w411dp-h2600dp-xxhdpi")
    fun typingFull() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz", "hi_inscript", "bn_inscript")
        rule.setContent {
            KaonTheme(dark) { io.github.namanwtf.kaon.ui.screens.TypingScreen(rememberPrefsModel(prefs), predictions = predictions, emojiPacks = emoji) {} }
        }
        rule.onNode(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_predict_section))).performScrollTo()
        shot("typing-full")
    }

    /** "More voice options" opened (Manage): the speech model and the pack on the phone, the more accurate voice offered. */
    @Test
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    fun voiceOptionsOpen() {
        prefs.enabledLayouts = listOf("hi_latn_qwerty")
        val packs = hinglish(SpeechModelState.Ready(45 * mb))
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.namanwtf.kaon.ui.state.LocalDisclosure provides io.github.namanwtf.kaon.ui.state.DisclosureState.allOpen()) {
                KaonTheme(dark) {
                    VoiceScreen(
                        rememberPrefsModel(prefs), VoiceAddonState.NOT_INSTALLED, canInstall = false, canOpenSetup = false,
                        onInstall = {}, onOpenSetup = {}, onBack = {},
                        builtIn = BuiltInVoice(FakeSpeech(SpeechModelState.Ready(58 * mb)), micGranted = true, onAllowMic = {}, onUninstallAddon = {},
                            accurate = FakeSpeech(SpeechModelState.Missing), packs = { packs }),
                    )
                }
            }
        }
        shot("voice-options-open")
    }

    /** German's parts opened with Choose. */
    @Test
    fun languagesChooseOpen() {
        prefs.enabledLayouts = listOf("de_qwertz", "en_qwerty", "hi_inscript", "bn_inscript")
        rule.setContent { KaonTheme(dark) { LanguagesScreen(rememberPrefsModel(prefs), language, predictions = predictions, emojiPacks = emoji) {} } }
        rule.onAllNodes(androidx.compose.ui.test.hasText(context.getString(io.github.namanwtf.kaon.R.string.ui_lang_choose)))[0].performClick()
        shot("languages-choose-open")
    }
}
