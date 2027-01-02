package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.screens.VoiceSetupScreen
import io.github.namanwtf.kaon.ui.screens.VoiceSetupStep
import io.github.namanwtf.kaon.ui.screens.voiceSetupStep
import io.github.namanwtf.kaon.ui.screens.voiceSummary
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateError
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Voice typing built in: the setup screen the mic key opens (microphone, then the model download, then ready) and Settings,
 * Voice typing with the speech model card and the add-on note. On the outer screen of the foldable; the wide inner screen is
 * covered by the "keeps a readable width" layout and by the e2e smoke test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class VoiceSetupScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val theme = UiThemeSpec(dark = false, dynamic = false, amoled = false)
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    private class FakeSpeech(start: SpeechModelState = SpeechModelState.Missing) : SpeechModelHost {
        override var state: SpeechModelState by mutableStateOf(start)
        val calls = ArrayList<String>()
        override fun download() { calls += "download" }
        override fun cancel() { calls += "cancel" }
        override fun remove() { calls += "remove" }
        override fun dismiss() { calls += "dismiss" }
        override fun refresh() { calls += "refresh" }
    }

    private fun gone(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty()

    @Test
    fun theStepsGoMicrophoneThenDownloadThenReady() {
        val ready = SpeechModelState.Ready(60_000_000)
        assertEquals(VoiceSetupStep.MICROPHONE, voiceSetupStep(false, false, SpeechModelState.Missing, false))
        assertEquals(VoiceSetupStep.MICROPHONE, voiceSetupStep(false, false, ready, false), "the permission first, also with the model there")
        assertEquals(VoiceSetupStep.MICROPHONE_BLOCKED, voiceSetupStep(false, true, SpeechModelState.Missing, false))
        assertEquals(VoiceSetupStep.DOWNLOAD, voiceSetupStep(true, false, SpeechModelState.Missing, false))
        assertEquals(VoiceSetupStep.DOWNLOAD, voiceSetupStep(true, false, SpeechModelState.Downloading(1, 2), false))
        assertEquals(VoiceSetupStep.DOWNLOAD, voiceSetupStep(true, false, ready, true), "a model that did not load is offered again")
        assertEquals(VoiceSetupStep.READY, voiceSetupStep(true, false, ready, false))
        // an engine switched off after a crash comes before everything else: nothing else would help
        assertEquals(VoiceSetupStep.ENGINE_OFF, voiceSetupStep(false, false, SpeechModelState.Missing, false, engineOff = true))
        assertEquals(VoiceSetupStep.ENGINE_OFF, voiceSetupStep(true, false, ready, false, engineOff = true))
    }

    private class Taps {
        val list = ArrayList<String>()
    }

    private fun setup(
        mic: Boolean,
        blocked: Boolean,
        speech: FakeSpeech,
        taps: Taps,
        redownload: Boolean = false,
        engineOff: Boolean = false,
        addon: Boolean = false,
    ) {
        rule.setContent {
            KaonTheme(theme) {
                VoiceSetupScreen(
                    micGranted = mic, micBlocked = blocked, model = speech.state, redownload = redownload,
                    onAllowMic = { taps.list += "allow" }, onOpenAppSettings = { taps.list += "settings" },
                    onDownload = { taps.list += "download" }, onCancelDownload = { taps.list += "cancel" },
                    onDismissError = { taps.list += "dismiss" }, onClose = { taps.list += "close" },
                    engineOff = engineOff, onRetryEngine = { taps.list += "retry" },
                    addonOffered = addon, onUseAddon = { taps.list += "addon" },
                )
            }
        }
    }

    @Test
    fun anEngineSwitchedOffAfterACrashSaysSoAndOffersTryAgain() {
        val taps = Taps()
        setup(mic = true, blocked = false, FakeSpeech(SpeechModelState.Ready(60_000_000)), taps, engineOff = true)
        rule.onNodeWithText("Voice typing stopped working").assertExists()
        rule.onNodeWithText("switched it off to keep the keyboard working", substring = true).assertExists()
        rule.onNodeWithText("Try again").performClick()
        rule.onNodeWithText("Close").performClick()
        assertEquals(listOf("retry", "close"), taps.list)
    }

    @Test
    fun someoneWithTheAddonIsOfferedToUseItForNowOnTheMicrophoneAndDownloadSteps() {
        val taps = Taps()
        val speech = FakeSpeech()
        var mic by mutableStateOf(false)
        rule.setContent {
            KaonTheme(theme) {
                VoiceSetupScreen(
                    micGranted = mic, micBlocked = false, model = speech.state, redownload = false,
                    onAllowMic = {}, onOpenAppSettings = {}, onDownload = {}, onCancelDownload = {}, onDismissError = {}, onClose = {},
                    addonOffered = true, onUseAddon = { taps.list += "addon" },
                )
            }
        }
        rule.onNodeWithText("Use the Kaon Voice app for now").performClick()
        mic = true
        rule.waitForIdle()
        rule.onNodeWithText("Download the speech model?").assertExists()
        rule.onNodeWithText("Use the Kaon Voice app for now").performClick()
        assertEquals(listOf("addon", "addon"), taps.list)
        speech.state = SpeechModelState.Downloading(1, 2)
        rule.waitForIdle()
        assertTrue(gone("Use the Kaon Voice app for now"), "not while the download runs")
    }

    @Test
    fun forSomeoneWithTheAddonTheFirstScreenShowsUseTheAppForNowAtOnce() {
        // 0.1.6 add-on users are not switched to the add-on (the built-in voice typing is the way), but its way out is on the
        // first screen they see, without scrolling: the microphone step, or the settings-page step when Android will not ask
        val taps = Taps()
        var blocked by mutableStateOf(false)
        rule.setContent {
            KaonTheme(theme) {
                VoiceSetupScreen(
                    micGranted = false, micBlocked = blocked, model = SpeechModelState.Missing, redownload = false,
                    onAllowMic = {}, onOpenAppSettings = {}, onDownload = {}, onCancelDownload = {}, onDismissError = {}, onClose = {},
                    addonOffered = true, onUseAddon = { taps.list += "addon" },
                )
            }
        }
        rule.onNodeWithText("Allow").assertIsDisplayed()
        rule.onNodeWithText("Use the Kaon Voice app for now").assertIsDisplayed().performClick()
        blocked = true
        rule.waitForIdle()
        rule.onNodeWithText("Open settings").assertIsDisplayed()
        rule.onNodeWithText("Use the Kaon Voice app for now").assertIsDisplayed().performClick()
        assertEquals(listOf("addon", "addon"), taps.list)
    }

    @Test
    fun withoutAnAddonNothingIsOffered() {
        setup(mic = true, blocked = false, FakeSpeech(), Taps())
        assertTrue(gone("Kaon Voice app"))
    }

    @Test
    fun theMicrophoneStepSaysWhyAndOffersAllowOrNotNow() {
        val taps = Taps()
        setup(mic = false, blocked = false, FakeSpeech(), taps)
        rule.onNodeWithText("Kaon needs the microphone", substring = true).assertExists()
        rule.onNodeWithText("never leaves this phone", substring = true).assertExists()
        rule.onNodeWithText("Allow").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(listOf("allow", "close"), taps.list)
        assertTrue(gone("Download"), "no download before the microphone is allowed")
    }

    @Test
    fun whenAndroidWillNotAskAgainTheAppSettingsAreOffered() {
        val taps = Taps()
        setup(mic = false, blocked = true, FakeSpeech(), taps)
        rule.onNodeWithText("Android will not ask again", substring = true).assertExists()
        rule.onNodeWithText("Open settings").performClick()
        assertEquals(listOf("settings"), taps.list)
    }

    @Test
    fun theDownloadStepSaysWhatHowBigFromWhereAndWifi() {
        val taps = Taps()
        val speech = FakeSpeech()
        setup(mic = true, blocked = false, speech, taps)
        rule.onNodeWithText("Download the speech model?").assertExists()
        rule.onNodeWithText("about 57 MB", substring = true).assertExists()
        rule.onNodeWithText("once from its release page on GitHub", substring = true).assertExists()
        rule.onNodeWithText("keeps it on this phone", substring = true).assertExists()
        rule.onNodeWithText("Wi-Fi is recommended", substring = true).assertExists()
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("download", "close"), taps.list)
    }

    private fun offer(pack: String, languages: List<String>, mb: Int, own: Int, host: FakeSpeech) =
        io.github.namanwtf.kaon.ui.state.VoicePackOffer(pack, languages, mb, emptyList(), host, own)

    private fun withPacks(speech: FakeSpeech, packs: io.github.namanwtf.kaon.ui.state.VoicePacks, taps: Taps, detect: Boolean = false) {
        rule.setContent {
            KaonTheme(theme) {
                VoiceSetupScreen(
                    micGranted = true, micBlocked = false, model = speech.state, redownload = false,
                    onAllowMic = {}, onOpenAppSettings = {}, onDownload = { taps.list += "model" }, onCancelDownload = {},
                    onDismissError = {}, onClose = { taps.list += "close" }, packs = packs, detectLanguage = detect,
                )
            }
        }
    }

    /**
     * Every language has a pack: one sentence and one Download button for it, with its real size; the speech model alone stays a
     * quiet second choice (changed on purpose after 0.1.39: the step reads like Settings, Voice typing, one recommended download).
     */
    @Test
    fun withEveryLanguageCoveredThePackIsTheOneDownloadAndTheSpeechModelAQuietSecondChoice() {
        val taps = Taps()
        val hindi = FakeSpeech()
        withPacks(FakeSpeech(), io.github.namanwtf.kaon.ui.state.VoicePacks(listOf(offer("hi-mr-ur", listOf("hi", "hinglish"), 47, 41, hindi)), emptyList()), taps)
        rule.onNodeWithText("Voice typing for your languages").assertExists()
        rule.onNodeWithText("Voice typing for Hindi, Hinglish needs about 47 MB of files", substring = true).assertExists()
        rule.onNodeWithText("keeps them on this phone", substring = true).assertExists()
        rule.onNodeWithText("Download (47 MB)").performClick()
        assertEquals(listOf("download"), hindi.calls)
        rule.onNodeWithText("Speech model instead (57 MB)").performScrollTo().performClick()
        assertEquals(listOf("model"), taps.list)
        hindi.state = SpeechModelState.Ready(47_000_000)
        rule.waitForIdle()
        rule.onNodeWithText("Voice typing is ready").assertExists()
    }

    @Test
    fun twoPacksAreOneDownloadWithTheirSizeCountedOnce() {
        val a = FakeSpeech()
        val b = FakeSpeech()
        withPacks(FakeSpeech(), io.github.namanwtf.kaon.ui.state.VoicePacks(listOf(offer("hi-mr-ur", listOf("hi"), 47, 41, a), offer("en-es-it-pt", listOf("en"), 41, 35, b)), emptyList()), Taps())
        rule.onNodeWithText("Voice typing for Hindi, English needs about 82 MB of files", substring = true).assertExists()
        rule.onNodeWithText("Download (82 MB)").performClick()
        assertEquals(listOf("download"), a.calls)
        assertEquals(listOf("download"), b.calls)
    }

    /**
     * Some languages have a pack: still one sentence and one button, for the pack and the speech model together (Kaon picks per
     * language; changed on purpose after 0.1.39: they were two rows with a button each). Progress is one line for both.
     */
    @Test
    fun withSomeLanguagesCoveredThePackAndTheSpeechModelAreOneDownload() {
        val taps = Taps()
        val hindi = FakeSpeech()
        val model = FakeSpeech()
        withPacks(model, io.github.namanwtf.kaon.ui.state.VoicePacks(listOf(offer("hi-mr-ur", listOf("hi"), 47, 41, hindi)), listOf("cy")), taps)
        rule.onNodeWithText("Voice typing for Hindi, Welsh needs about 104 MB of files", substring = true).assertExists()
        assertTrue(gone("Speech model instead"), "the speech model is part of the download already")
        rule.onNodeWithText("Download (104 MB)").performClick()
        assertEquals(listOf("download"), hindi.calls)
        assertEquals(listOf("model"), taps.list)
        hindi.state = SpeechModelState.Downloading(10, 40)
        model.state = SpeechModelState.Downloading(10, 60)
        rule.waitForIdle()
        rule.onNodeWithText("Getting voice typing ready for Hindi, Welsh… 20%").assertExists()
        hindi.state = SpeechModelState.Ready(47_000_000)
        model.state = SpeechModelState.Missing
        rule.waitForIdle()
        rule.onNodeWithText("Voice typing for Welsh needs about 57 MB of files", substring = true).assertExists()
        assertTrue(gone("Voice typing is ready"), "Welsh still needs the speech model")
    }

    /**
     * Detect the language on, only packs: as in 0.1.39 the speech model is not asked for. The one download is the pack, the
     * sentence about detecting is said once, and the speech model stays the quiet second choice.
     */
    @Test
    fun detectingTheLanguageWithOnlyPacksDoesNotAskForTheSpeechModel() {
        val taps = Taps()
        val hindi = FakeSpeech()
        withPacks(FakeSpeech(), io.github.namanwtf.kaon.ui.state.VoicePacks(listOf(offer("hi-mr-ur", listOf("hi"), 47, 41, hindi)), emptyList()), taps, detect = true)
        rule.onNodeWithText("Voice typing for Hindi needs about 47 MB of files", substring = true).assertExists()
        rule.onNodeWithText("Kaon listens for the language of the keyboard you are typing on", substring = true).assertExists()
        rule.onNodeWithText("Download (47 MB)").performClick()
        assertEquals(listOf("download"), hindi.calls)
        assertTrue(taps.list.isEmpty(), "the speech model is not part of the download")
        rule.onNodeWithText("Speech model instead (57 MB)").performScrollTo().assertExists()
        hindi.state = SpeechModelState.Ready(47_000_000)
        rule.waitForIdle()
        rule.onNodeWithText("Voice typing is ready").assertExists()
    }

    /** "Voice packs" off (no packs passed): exactly the download step of 0.1.38. */
    @Test
    fun withoutPacksTheDownloadStepIsThatOf0138() {
        withPacks(FakeSpeech(), io.github.namanwtf.kaon.ui.state.VoicePacks.NONE, Taps())
        rule.onNodeWithText("Download the speech model?").assertExists()
        assertTrue(gone("voice pack"))
    }

    @Test
    fun progressCancelFailureAndReady() {
        val taps = Taps()
        val speech = FakeSpeech(SpeechModelState.Downloading(15_000_000, 60_000_000))
        var mic by mutableStateOf(true)
        rule.setContent {
            KaonTheme(theme) {
                VoiceSetupScreen(mic, false, speech.state, false, {}, {}, { taps.list += "download" }, { taps.list += "cancel" }, { taps.list += "dismiss" }, { taps.list += "close" })
            }
        }
        rule.onNodeWithText("Downloading the speech model… 25%").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), taps.list)

        speech.state = SpeechModelState.Failed(UpdateError(ErrorKind.CHECKSUM_MISMATCH, "ggml-base-q5_1.bin"))
        rule.waitForIdle()
        rule.onNodeWithText("did not match the speech model", substring = true).assertExists()
        rule.onNodeWithText("Update Kaon", substring = true).assertExists()
        assertTrue(gone("Try again later"), "a checksum mismatch does not go away by waiting")
        rule.onNodeWithText("Try again").performClick()
        assertEquals("download", taps.list.last())

        speech.state = SpeechModelState.Failed(UpdateError(ErrorKind.STORAGE, "space"))
        rule.waitForIdle()
        rule.onNodeWithText("not enough free space", substring = true).assertExists()

        speech.state = SpeechModelState.Ready(60_000_000)
        rule.waitForIdle()
        rule.onNodeWithText("Voice typing is ready").assertExists()
        rule.onNodeWithText("Done").performClick()
        assertEquals("close", taps.list.last())
    }

    @Test
    fun aDamagedModelIsOfferedAgain() {
        val taps = Taps()
        setup(mic = true, blocked = false, FakeSpeech(SpeechModelState.Ready(60_000_000)), taps, redownload = true)
        rule.onNodeWithText("could not be loaded", substring = true).assertExists()
        rule.onNodeWithText("Download").performClick()
        assertEquals(listOf("download"), taps.list)
    }

    // ---- Settings, Voice typing ----

    private fun settings(state: VoiceAddonState, speech: FakeSpeech, mic: Boolean = true, taps: Taps = Taps(), engineOff: Boolean = false) {
        // a fresh state of the folded groups: LocalDisclosure's default is one object for the whole test run
        val folds = io.github.namanwtf.kaon.ui.state.DisclosureState()
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.namanwtf.kaon.ui.state.LocalDisclosure provides folds) {
            KaonTheme(theme) {
                VoiceScreen(
                    rememberPrefsModel(prefs), state, canInstall = true, canOpenSetup = true,
                    onInstall = { taps.list += "page" }, onOpenSetup = { taps.list += "addon-setup" }, onBack = {}, addonInstall = NoUpdates,
                    builtIn = BuiltInVoice(
                        speech, mic, onAllowMic = { taps.list += "mic" }, onUninstallAddon = { taps.list += "uninstall" },
                        engineOff = engineOff, onRetryEngine = { taps.list += "retry" },
                    ),
                )
            }
            }
        }
    }

    @Test
    fun settingsSayWhenTheEngineIsOffAndTryAgainClearsIt() {
        val taps = Taps()
        settings(VoiceAddonState.NOT_INSTALLED, FakeSpeech(SpeechModelState.Ready(59_707_625)), taps = taps, engineOff = true)
        rule.onNodeWithText("Voice typing stopped working", substring = true).assertExists()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("retry"), taps.list)
    }

    @Test
    fun withoutEngineTroubleThereIsNoTryAgain() {
        settings(VoiceAddonState.NOT_INSTALLED, FakeSpeech(SpeechModelState.Ready(59_707_625)))
        assertTrue(gone("stopped working"))
    }

    @Test
    fun aNewUserSeesTheModelDownloadAndNoAddonInstall() {
        val speech = FakeSpeech()
        val taps = Taps()
        settings(VoiceAddonState.NOT_INSTALLED, speech, mic = false, taps = taps)
        rule.onNodeWithText("Voice typing is built into Kaon", substring = true).assertExists()
        // one card, one recommended download (changed on purpose after 0.1.39: it was "Download speech model" on its own card)
        rule.onNodeWithText("Voice typing for your languages").assertExists()
        rule.onNodeWithText("Download (57 MB)").performClick()
        assertEquals(listOf("download"), speech.calls)
        rule.onNodeWithText("Allow microphone").performScrollTo().performClick()
        assertEquals(listOf("mic"), taps.list)
        assertTrue(gone("Download add-on"), "the add-on is no longer offered to people who do not have it")
        assertTrue(gone("Kaon Voice add-on"))
        // the existing voice settings are all still there
        rule.onNodeWithText("Microphone key").performScrollTo().assertExists()
        rule.onNodeWithText("Show words while you speak").performScrollTo().assertExists()
        rule.onNodeWithText("Detect the language").performScrollTo().assertExists()
    }

    @Test
    fun aReadyModelCanBeRemovedAfterAConfirmation() {
        val speech = FakeSpeech(SpeechModelState.Ready(59_707_625))
        settings(VoiceAddonState.NOT_INSTALLED, speech)
        rule.onNodeWithText("Ready. Works without the internet.").assertExists()
        assertTrue(gone("Allow microphone"), "no microphone card once it is allowed")
        // the removal is under "More voice options" (Manage opens it), with its size
        rule.onNodeWithText("Manage").performClick()
        rule.onNodeWithText("On this phone, 57 MB").performScrollTo().assertExists()
        rule.onNodeWithContentDescription("Remove speech model").performScrollTo().performClick()
        assertTrue(speech.calls.isEmpty(), "not on the first tap")
        rule.onNode(androidx.compose.ui.test.hasText("Remove") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        assertEquals(listOf("remove"), speech.calls)
    }

    @Test
    fun withTheModelReadyAnInstalledAddonCanBeUninstalled() {
        val taps = Taps()
        settings(VoiceAddonState.READY, FakeSpeech(SpeechModelState.Ready(59_707_625)), taps = taps)
        rule.onNodeWithText("the Kaon Voice add-on is no longer used", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Uninstall Kaon Voice").performScrollTo().performClick()
        assertEquals(listOf("uninstall"), taps.list)
        assertTrue(gone("Check for add-on update"))
    }

    @Test
    fun withoutTheModelTheDownloadComesFirstAndTheAddonCanBeUsedForNowIfChosen() {
        // changed on purpose: the add-on used to be "kept using" silently; now the built-in download comes first and the add-on
        // is used only when chosen here or on the setup screen
        val taps = Taps()
        settings(VoiceAddonState.NEEDS_SETUP, FakeSpeech(), taps = taps)
        val download = rule.onNodeWithText("Download (57 MB)").fetchSemanticsNode().boundsInRoot.top
        val addonNote = rule.onNodeWithText("can use the Kaon Voice add-on you have installed", substring = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(download < addonNote, "the built-in download card is above the add-on")
        assertEquals(false, prefs.voiceUseAddon)
        rule.onNodeWithText("Use Kaon Voice for now").performScrollTo().performClick()
        assertEquals(true, prefs.voiceUseAddon)
        rule.onNodeWithText("Open add-on setup").performScrollTo().performClick()
        assertEquals(listOf("addon-setup"), taps.list)
        assertTrue(gone("Uninstall Kaon Voice"))
    }

    @Test
    fun theHomeRowNeverCallsVoiceReadyThroughTheAddonWhileTheModelIsMissing() {
        val ready = io.github.namanwtf.kaon.R.string.ui_nav_voice_builtin_ready
        val setup = io.github.namanwtf.kaon.R.string.ui_nav_voice_builtin_setup
        val forNow = io.github.namanwtf.kaon.R.string.ui_nav_voice_builtin_addon
        assertEquals(ready, voiceSummary(true, VoiceAddonState.READY, true, addonChosen = true))
        assertEquals(setup, voiceSummary(false, VoiceAddonState.READY, true, addonChosen = false), "the owner's case: points at the download")
        assertEquals(forNow, voiceSummary(false, VoiceAddonState.READY, true, addonChosen = true))
        assertEquals(setup, voiceSummary(false, VoiceAddonState.NEEDS_SETUP, true, addonChosen = true))
        assertEquals(setup, voiceSummary(false, VoiceAddonState.NOT_INSTALLED, true, addonChosen = true))
        val text = ApplicationProvider.getApplicationContext<Context>().getString(forNow)
        assertTrue("Download the speech model" in text, "even then the row names the built-in path: $text")
        assertEquals(io.github.namanwtf.kaon.R.string.ui_nav_voice_ready, voiceSummary(null, VoiceAddonState.READY, true, false), "without voice built in: as in 0.1.6")
    }

    @Test
    fun aDownloadShowsProgressAndCanBeCancelled() {
        val speech = FakeSpeech(SpeechModelState.Downloading(30_000_000, 60_000_000))
        settings(VoiceAddonState.NOT_INSTALLED, speech)
        rule.onNodeWithText("Getting it ready… 50%").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), speech.calls)
    }
}
