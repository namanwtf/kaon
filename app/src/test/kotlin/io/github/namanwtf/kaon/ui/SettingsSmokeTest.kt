package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.OnboardingScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.OnboardingState
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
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
 * Renders the real screens under Robolectric and pokes them. Not a replacement for looking at them on a device.
 * Set the environment variable `KAON_SCREENSHOTS` to a directory to also write PNGs of what was drawn.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsSmokeTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var prefs: KaonPrefs
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val light = UiThemeSpec(dark = false, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    private fun shot(name: String) {
        val dir = System.getenv("KAON_SCREENSHOTS") ?: return
        File(dir).mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun homeListsEverySection() {
        rule.setContent {
            KaonTheme(dark) {
                HomeScreen(rememberPrefsModel(prefs), ImeStatus.NONE, VoiceAddonState.NOT_INSTALLED, false, "1.0", onNavigate = {})
            }
        }
        for (t in listOf("Typing", "Gestures and swipe typing", "Appearance", "Languages and layouts", "Voice typing", "Privacy", "Updates", "About")) {
            rule.onNodeWithText(t).assertExists()
        }
        rule.onNodeWithText("Continue setup").assertExists()
        shot("home_dark")
    }

    @Test
    fun typingSwitchesWriteThroughToThePrefs() {
        rule.setContent { KaonTheme(light) { TypingScreen(rememberPrefsModel(prefs)) {} } }
        val node = rule.onNodeWithText("Auto-correct")
        node.assertExists()
        assertTrue(prefs.autoCorrect)
        node.performClick()
        rule.waitForIdle()
        assertTrue(!prefs.autoCorrect, "the row click turns auto-correct off")
        shot("typing_light")
    }

    @Test
    fun gesturesScreenShowsAllGesturesAndTheirSwitches() {
        rule.setContent { KaonTheme(dark) { GesturesScreen(rememberPrefsModel(prefs)) {} } }
        assertTrue(rule.onAllNodesWithText("Swipe typing").fetchSemanticsNodes().size >= 2, "heading and card title")
        rule.onNodeWithText("Flick up for a prediction").assertExists()
        shot("gestures_dark")
    }

    @Test
    fun voiceScreenOffersTheDownloadButtonAndTheBrowserPageOnlyWhenMissing() {
        var pages = 0
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.NOT_INSTALLED, canInstall = true, canOpenSetup = false, onInstall = { pages++ }, onOpenSetup = {}, onBack = {}) }
        }
        rule.onNodeWithText("Download add-on (about 60 MB)").assertExists()
        rule.onNodeWithText("Open the download page instead").performClick()
        assertEquals(1, pages)
        shot("voice_dark")
    }

    @Test
    fun privacyActionsSayWhenTheyAreNotAvailableYet() {
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(prefs), NoLearnedData, onOpenBackground = {}) {} } }
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNodeWithText("Not available in this version yet.").assertExists()
        shot("privacy_dark")
    }

    @Test
    fun incognitoSwitchIsBoundToThePref() {
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(prefs), NoLearnedData, onOpenBackground = {}) {} } }
        rule.onNodeWithText("Never learn").performClick()
        rule.waitForIdle()
        assertTrue(prefs.incognitoForce)
    }

    @Test
    fun onboardingFirstStepWaitsForTheUser() {
        rule.setContent {
            KaonTheme(dark) {
                OnboardingScreen(OnboardingState(), rememberPrefsModel(prefs), {}, {}, {}, {}, {}, {})
            }
        }
        rule.onNodeWithText("Turn Kaon on").assertExists()
        rule.onNodeWithText("Open keyboard settings").assertExists()
        shot("onboarding_dark")
    }

    @Test
    fun aboutShowsTheVersionAndLicence() {
        rule.setContent { KaonTheme(light) { AboutScreen("0.1.0-test", {}, {}, {}, {}) } }
        rule.onNodeWithText("Version 0.1.0-test").assertExists()
        shot("about_light")
    }

    @Test
    fun appearanceEmbedsTheRealKeyboardAndBindsItsControls() {
        rule.setContent { KaonTheme(dark) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Key height").assertExists()
        rule.onNodeWithText("Light").performClick()
        rule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, prefs.themeMode)
        rule.onNodeWithText("One-handed mode").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(prefs.oneHanded)
        // the gallery is on its own page now (changed on purpose, 0.1.9 review): Appearance keeps a short theme row
        rule.onNodeWithText("All themes").performScrollTo().assertExists()
        shot("appearance")
    }

    @Test
    fun themesPinsTheRealKeyboardAboveTheGalleryKeysAndPhoto() {
        rule.setContent { KaonTheme(dark) { io.github.namanwtf.kaon.ui.screens.ThemesScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Themes").assertExists()
        rule.onNodeWithText("Theme gallery").performScrollTo().assertExists()
        rule.onNodeWithText("Key borders").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(prefs.keyBorders)
        rule.onNodeWithText("Your photo").performScrollTo().assertExists()
        shot("themes")
    }

    @Test
    fun languagesListsShippedLayoutsAndKeepsOneOn() {
        rule.setContent { KaonTheme(dark) { LanguagesScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Deutsch", substring = true).assertExists()
        // scrolled to: the screen has one more row above the list since the globe setting
        rule.onNodeWithText("Deutsch", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(2, prefs.enabledLayouts.size, prefs.enabledLayouts.toString())
        shot("languages")
    }

    @Test
    fun voiceScreenMakesNoClaimsWhenTheAddonIsNotAvailable() {
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.NOT_INSTALLED, canInstall = false, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {}) }
        }
        rule.onNodeWithText("Voice typing is not available in this build.", substring = true).assertExists()
        assertTrue(rule.onAllNodesWithText("Download add-on", substring = true).fetchSemanticsNodes().isEmpty(), "no dead download button")
        assertTrue(rule.onAllNodesWithText("microphone", substring = true).fetchSemanticsNodes().isEmpty(), "no microphone claims")
        shot("voice_unavailable")
    }

    @Test
    fun voiceScreenMentionsTheMicrophoneKeyOnlyWhenReady() {
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.READY, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {}) }
        }
        rule.onNodeWithText("The add-on is ready.", substring = true).assertExists()
    }

    @Test
    fun voiceScreenExplainsAnAddonThatIsNotSignedLikeTheKeyboardAndLinksToTheRelease() {
        var pages = 0
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.UNTRUSTED, canInstall = true, canOpenSetup = false, onInstall = { pages++ }, onOpenSetup = {}, onBack = {}) }
        }
        rule.onNodeWithText("signed with a different key", substring = true).assertExists()
        rule.onNodeWithText("Uninstall the old add-on", substring = true).assertExists()
        assertTrue(rule.onAllNodesWithText("Download add-on", substring = true).fetchSemanticsNodes().isEmpty(), "a download cannot replace an add-on with another key")
        rule.onNodeWithText("Open the download page instead").performClick()
        assertEquals(1, pages)
        assertTrue(rule.onAllNodesWithText("Open add-on setup").fetchSemanticsNodes().isEmpty(), "no setup screen of an add-on we do not trust")
    }

    @Test
    fun voiceScreenSendsAnInstalledAddonToItsSetupWhenItNeedsIt() {
        var opens = 0
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.NEEDS_SETUP, canInstall = true, canOpenSetup = true, onInstall = {}, onOpenSetup = { opens++ }, onBack = {}) }
        }
        rule.onNodeWithText("Open add-on setup").performClick()
        assertEquals(1, opens)
        assertTrue(rule.onAllNodesWithText("Download add-on", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun voiceScreenExplainsTheAddonAndWhatTheKeyboardDoesNotHave() {
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.NOT_INSTALLED, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {}) }
        }
        rule.onNodeWithText("separate, optional add-on", substring = true).assertExists()
        rule.onNodeWithText("The keyboard has no microphone access.", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("the update check and the add-on download", substring = true).assertExists()
        rule.onNodeWithText("Nothing is requested before you tap.", substring = true).assertExists()
    }

    @Test
    fun voiceSwitchesAreBoundToThePrefsAndDefaultSensibly() {
        rule.setContent {
            KaonTheme(dark) { VoiceScreen(rememberPrefsModel(prefs), VoiceAddonState.READY, canInstall = true, canOpenSetup = false, onInstall = {}, onOpenSetup = {}, onBack = {}) }
        }
        assertTrue(prefs.voiceKey)
        assertTrue(prefs.voiceLiveText)
        assertTrue(!prefs.voiceAutoLanguage, "a fixed language is the default: faster and more reliable")
        rule.onNodeWithText("Microphone key").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(!prefs.voiceKey)
        rule.onNodeWithText("Show words while you speak").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(!prefs.voiceLiveText)
        rule.onNodeWithText("Detect the language").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(prefs.voiceAutoLanguage)
    }

    @Test
    fun homeSaysWhenTheAddonDoesNotMatch() {
        rule.setContent {
            KaonTheme(dark) { HomeScreen(rememberPrefsModel(prefs), ImeStatus.NONE, VoiceAddonState.UNTRUSTED, true, "1.0", onNavigate = {}) }
        }
        rule.onNodeWithText("Add-on does not match this keyboard").assertExists()
    }

    @Test
    fun aThrowingClearShowsTheGenericFailureNotTheExceptionText() {
        val throwing = object : LearnedDataActions {
            override val isAvailable = true
            override fun clear(): DataActionResult = throw IllegalStateException("secret-internal-detail")
        }
        rule.setContent { KaonTheme(dark) { PrivacyScreen(rememberPrefsModel(prefs), throwing, onOpenBackground = {}) {} } }
        rule.onNodeWithText("Clear learned words").performScrollTo().performClick()
        rule.onNodeWithText("Clear", substring = false).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("That did not work.").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("secret-internal-detail", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
