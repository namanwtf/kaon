package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.ui.state.DownloadsHost
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.NoDownloads
import io.github.namanwtf.kaon.ui.state.NoLanguagePacks
import io.github.namanwtf.kaon.ui.state.NoTranslation
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.screens.TranslationScreen
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.components.SettingFocusAnnouncer
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.BackgroundScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.LearnedWordsScreen
import io.github.namanwtf.kaon.ui.screens.OwnWordsScreen
import io.github.namanwtf.kaon.ui.screens.LicencesScreen
import io.github.namanwtf.kaon.ui.screens.OnboardingScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.SearchScreen
import io.github.namanwtf.kaon.ui.screens.StatsScreen
import io.github.namanwtf.kaon.ui.screens.ThemePhotoTidy
import io.github.namanwtf.kaon.ui.screens.ThemesScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.DisclosureState
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.NavState
import io.github.namanwtf.kaon.ui.state.OnboardingState
import io.github.namanwtf.kaon.ui.state.OnboardingStep
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.LocalSettingFocus
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SearchItem
import io.github.namanwtf.kaon.ui.state.SettingFocus
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import io.github.namanwtf.kaon.ui.theme.KaonTheme

/** What the screens need from the platform; the activity implements it, tests can fake it. */
interface PlatformActions {
    /** Opens the system screen where keyboards are switched on. */
    fun openImeSettings()

    /** Shows the system keyboard picker. */
    fun showImePicker()

    fun openUrl(url: String)
    fun startIntent(intent: Intent)
}

private val NavSaver = listSaver<NavState, String>(save = { it.toIds() }, restore = { NavState.fromIds(it) })

/** The whole settings app: theme, navigation and the screens. */
@Composable
fun SettingsApp(
    prefs: KaonPrefs,
    uiPrefs: UiPrefs,
    imeStatus: ImeStatus,
    voiceState: VoiceAddonState,
    voice: VoiceAddonStatus,
    learned: LearnedDataActions,
    versionName: String,
    platform: PlatformActions,
    updates: UpdatesHost = NoUpdates,
    addonInstall: UpdatesHost = NoUpdates,
    /** How the search index is made when search is first opened; tests pass their own to see that nothing is built before. */
    searchSourceFactory: (Context, Boolean) -> SearchIndexSource = SearchIndexSource::forContext,
    stats: TypingStats = TypingStats.UNATTACHED,
    /** Voice typing built into the keyboard (the app passes it); null: Voice typing is the add-on's screen, as in 0.1.6. */
    builtInVoice: BuiltInVoice? = null,
    /** Settings, Translation's downloads, made when that screen first opens (the app passes the real one). */
    translation: () -> TranslationHost = { NoTranslation },
    /** Settings, Writing help's download, made when that screen first opens (the app passes the real one). */
    writingHelp: () -> io.github.namanwtf.kaon.ui.state.WritingHelpHost = { io.github.namanwtf.kaon.ui.state.NoWritingHelp },
    /** Settings, Stickers: the pack's download and the user's own stickers, made when that screen first opens. */
    stickers: () -> io.github.namanwtf.kaon.ui.state.StickersHost = { io.github.namanwtf.kaon.ui.state.NoStickers },
    /** Settings, Languages' language packs, made when that screen first opens (the app passes the real one). */
    languagePacks: () -> LanguagePacksHost = { NoLanguagePacks },
    /** Settings, Typing's "Better suggestions" downloads, made when that screen first opens (the app passes the real one). */
    predictionPacks: () -> LanguagePacksHost = { NoLanguagePacks },
    /** Settings, Typing's "Emoji in your languages" downloads, made when that screen first opens (the app passes the real one). */
    emojiPacks: () -> LanguagePacksHost = { NoLanguagePacks },
    /** Settings, Updates' list of what was downloaded, made when that screen first opens (the app passes the real one). */
    downloads: () -> DownloadsHost = { NoDownloads },
    /**
     * A layout whose language pack the keyboard asked to download (its notice's button, see ime/PackNotice): Settings,
     * Languages opens with that pack's confirmation. [onPackRequestShown] clears it once shown. Null: the settings as before.
     */
    packRequest: String? = null,
    onPackRequestShown: () -> Unit = {},
    /**
     * The keyboard's writing panel asked for writing help's download: Settings, Writing help opens with its confirmation.
     * [onWritingRequestShown] clears it once shown. False: the settings as before.
     */
    writingRequest: Boolean = false,
    onWritingRequestShown: () -> Unit = {},
    /** "Kaon in <language>" (docs/TRANSLATIONS.md), made when Languages opens or Home has one to offer (the app passes the real one). */
    uiPacks: () -> LanguagePacksHost = { NoLanguagePacks },
) {
    val model = rememberPrefsModel(prefs)
    val resetScope = androidx.compose.runtime.rememberCoroutineScope()
    val voiceInstallUrl = voice.installUrl()
    val systemDark = isSystemInDarkTheme()
    val spec = model.read { UiThemeSpec.resolve(themeMode, systemDark, dynamicColor, amoledBlack, Build.VERSION.SDK_INT) }

    KaonTheme(spec) {
        val background = MaterialTheme.colorScheme.background
        val view = LocalView.current
        SideEffect {
            // The window itself (behind the app), and the system bar icons, follow the app's own light/dark choice.
            val window = (view.context as? android.app.Activity)?.window
            if (window != null) {
                window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !spec.dark
                controller.isAppearanceLightNavigationBars = !spec.dark
            }
        }
        // Which collapsible groups are open is remembered in the settings app's own preferences; "show me this setting" (from
        // search) is saved with the navigation, so a fold, unfold or rotation does not lose it.
        val disclosure = remember(uiPrefs) { DisclosureState.of(uiPrefs) }
        val focus = rememberSaveable(saver = SettingFocus.Saver) { SettingFocus() }
        val focusNonce = focus.target?.nonce
        LaunchedEffect(focusNonce) {
            // a request that found no row (or was answered long ago) must not scroll a screen the user opens later
            if (focusNonce != null) {
                delay(FOCUS_LIFETIME_MS)
                focus.clear(focusNonce)
            }
        }
        // (the body below is deliberately not re-indented: other branches add screens to the `when`, and an untouched
        // indentation keeps those merges trivial)
        CompositionLocalProvider(LocalDisclosure provides disclosure, LocalSettingFocus provides focus) {
        Surface(color = background) {
            var nav by rememberSaveable(stateSaver = NavSaver) { mutableStateOf(NavState.initial(uiPrefs.onboardingDone)) }
            var searchQuery by rememberSaveable { mutableStateOf("") }
            // the keyboard's "download this language" button: straight to Languages, which shows the confirmation and clears
            // the request. During the onboarding it is dropped at once (it would otherwise pop up the next time Languages opens)
            LaunchedEffect(packRequest) {
                when {
                    packRequest == null -> {}
                    Route.ONBOARDING in nav.stack -> onPackRequestShown()
                    nav.stack.lastOrNull() != Route.LANGUAGES -> nav = nav.push(Route.LANGUAGES)
                }
            }
            // the writing panel's Download: straight to Writing help, which shows the confirmation and clears the request
            LaunchedEffect(writingRequest) {
                when {
                    !writingRequest -> {}
                    Route.ONBOARDING in nav.stack -> onWritingRequestShown()
                    nav.stack.lastOrNull() != Route.WRITING_HELP -> nav = nav.push(Route.WRITING_HELP)
                }
            }
            // The words typed in search are kept while a result is looked at (Back returns to the same results) and across a
            // fold or rotation, but not once Search itself has been left: the next visit starts empty.
            val searchOpen = Route.SEARCH in nav.stack
            LaunchedEffect(searchOpen) { if (!searchOpen) searchQuery = "" }
            val context = LocalContext.current
            val resources = LocalResources.current
            val voiceAvailable = builtInVoice != null || voiceState != VoiceAddonState.NOT_INSTALLED || voiceInstallUrl != null
            // built the first time search opens (off the main thread), never when the settings start
            val searchSource = remember(voiceAvailable, searchSourceFactory) { searchSourceFactory(context, voiceAvailable) }

            fun openResult(item: SearchItem) {
                // Open the folded group that holds it, or the switch that reveals it, then show the row after the screen is in.
                item.groupFor(prefs)?.let { disclosure.setOpen(it, true) }
                // a setting that is hidden until a switch is on: show the switch, and say what to do with it
                val hiddenBehindSwitch = item.revealedBy?.let { !it.prop.get(prefs) } == true
                val hint = if (hiddenBehindSwitch) resources.getString(R.string.ui_search_turn_on_to_see, item.title) else null
                item.anchorFor(prefs)?.let { focus.show(it, hint) }
                nav = nav.push(item.route)
            }
            // The step survives the activity being recreated (fold, unfold, rotation). The flow reacts to the system status
            // only when the status CHANGES (resume, window focus), exactly as before: a user who presses Back on a finished
            // step stays there. A restored step is only clamped to what the status allows, it is not advanced again.
            var stepOrdinal by rememberSaveable { mutableIntStateOf(OnboardingState().onStatus(imeStatus).index) }
            var onboarding by remember {
                val saved = OnboardingState(OnboardingStep.entries[stepOrdinal.coerceIn(0, OnboardingStep.entries.size - 1)], imeStatus)
                mutableStateOf(if (saved.step.ordinal > saved.furthest.ordinal) saved.copy(step = saved.furthest) else saved)
            }
            LaunchedEffect(imeStatus) {
                if (onboarding.status != imeStatus) onboarding = onboarding.onStatus(imeStatus)
                stepOrdinal = onboarding.index
            }

            fun leaveOnboarding() {
                uiPrefs.onboardingDone = true
                nav = nav.finishOnboarding()
                onboarding = OnboardingState().onStatus(imeStatus)
                stepOrdinal = onboarding.index
            }

            // Onboarding has its own handler for its steps (registered later, so it wins); on its first step, back leaves it:
            // to Home when it was opened from there, and out of the app only when it is the first-run root.
            BackHandler(enabled = nav.canPop) { nav = nav.pop() }
            ThemePhotoTidy(model, onThemePages = nav.top == Route.APPEARANCE || nav.top == Route.THEMES)

            AnimatedContent(
                targetState = nav,
                contentKey = { it.top },
                transitionSpec = { navTransition(initialState, targetState) },
                label = "nav",
            ) { state ->
                when (state.top) {
                    Route.HOME -> HomeScreen(
                        model, imeStatus, voiceState, voiceInstallUrl != null, versionName,
                        updateVersion = (updates.state as? UpdateState.Available)?.offer?.release?.version?.toString(),
                        voiceModelReady = builtInVoice?.let { it.speech.state is SpeechModelState.Ready },
                        translationLanguages = remember(nav) { io.github.namanwtf.kaon.translation.TranslationModels.installedLanguages(context).size },
                        writingHelpReady = remember(nav) { io.github.namanwtf.kaon.writing.WritingFiles.installed(context) },
                        translationOffer = remember { if (prefs.uiLanguageOffer) io.github.namanwtf.kaon.langpacks.UiPacks.offerFor(context) else null }?.let { id ->
                            { io.github.namanwtf.kaon.ui.screens.HomeTranslationOffer(model, remember(uiPacks) { uiPacks() }, id) }
                        },
                    ) { nav = nav.push(it) }
                    Route.ONBOARDING -> OnboardingScreen(
                        state = onboarding,
                        model = model,
                        onOpenImeSettings = platform::openImeSettings,
                        onShowPicker = platform::showImePicker,
                        onNext = { onboarding = onboarding.next(); stepOrdinal = onboarding.index },
                        onBack = { onboarding = onboarding.back(); stepOrdinal = onboarding.index },
                        onSkip = ::leaveOnboarding,
                        onFinish = ::leaveOnboarding,
                    )
                    Route.TYPING -> TypingScreen(
                        model, onOpenOwnWords = { nav = nav.push(Route.OWN_WORDS) }, predictions = remember(predictionPacks) { predictionPacks() },
                        emojiPacks = remember(emojiPacks) { emojiPacks() },
                        onOpenStickers = { nav = nav.push(Route.STICKERS) },
                    ) { nav = nav.pop() }
                    Route.OWN_WORDS -> OwnWordsScreen(model, learned) { nav = nav.pop() }
                    Route.GESTURES -> GesturesScreen(model) { nav = nav.pop() }
                    Route.APPEARANCE -> AppearanceScreen(model, onOpenThemes = { nav = nav.push(Route.THEMES) }) { nav = nav.pop() }
                    Route.THEMES -> ThemesScreen(model) { nav = nav.pop() }
                    Route.LANGUAGES -> LanguagesScreen(
                        model, remember(languagePacks) { languagePacks() }, packRequest = packRequest, onPackRequestShown = onPackRequestShown,
                        onOpenCustomLayouts = { nav = nav.push(Route.CUSTOM_LAYOUTS) }, uiPacks = remember(uiPacks) { uiPacks() },
                        // each language's next-word model and emoji suggestions are offered with it (made when this screen opens)
                        predictions = remember(predictionPacks) { predictionPacks() }, emojiPacks = remember(emojiPacks) { emojiPacks() },
                    ) { nav = nav.pop() }
                    Route.CUSTOM_LAYOUTS -> io.github.namanwtf.kaon.ui.screens.CustomLayoutsScreen(model) { nav = nav.pop() }
                    Route.VOICE -> VoiceScreen(
                        model = model,
                        state = voiceState,
                        canInstall = voiceInstallUrl != null,
                        canOpenSetup = voice.onboardingIntent() != null,
                        onInstall = { voiceInstallUrl?.let(platform::openUrl) },
                        onOpenSetup = { voice.onboardingIntent()?.let(platform::startIntent) },
                        onBack = { nav = nav.pop() },
                        addonInstall = addonInstall,
                        builtIn = builtInVoice,
                    )
                    Route.PRIVACY -> PrivacyScreen(model, learned, onOpenBackground = { nav = nav.push(Route.BACKGROUND) }, onOpenLearnedWords = { nav = nav.push(Route.LEARNED_WORDS) }) { nav = nav.pop() }
                    // "How you type" opens Typing, where the touch model is reset and both learning switches are
                    Route.LEARNED_WORDS -> LearnedWordsScreen(learned, onOpenTyping = { nav = nav.push(Route.TYPING) }) { nav = nav.pop() }
                    Route.BACKGROUND -> BackgroundScreen { nav = nav.pop() }
                    Route.SEARCH -> SearchScreen(searchQuery, { searchQuery = it }, searchSource, ::openResult) { nav = nav.pop() }
                    Route.STATS -> StatsScreen(stats, learned) { nav = nav.pop() }
                    Route.UPDATES -> UpdatesScreen(
                        updates, versionName, platform::openUrl, { nav = nav.pop() }, onOpenVoice = { nav = nav.push(Route.VOICE) },
                        downloads = remember(downloads) { downloads() },
                    )
                    Route.ABOUT -> AboutScreen(
                        versionName = versionName,
                        onOpenLicences = { nav = nav.push(Route.LICENCES) },
                        onOpenUrl = platform::openUrl,
                        // the photo theme's picture goes with the settings: nothing is kept that no setting uses
                        onReset = {
                            // App language goes back to the phone's too (on Android 13 and later Android's per-app language,
                            // docs/TRANSLATIONS.md); untouched when it is the phone's already
                            val ownLanguage = io.github.namanwtf.kaon.langpacks.UiPacks.choice(context).isNotEmpty()
                            prefs.resetAll()
                            if (ownLanguage) io.github.namanwtf.kaon.langpacks.UiPacks.choose(context, "")
                            io.github.namanwtf.kaon.ui.state.ThemeChoice.removePhoto(context, prefs)
                            // the remembered apps go with the switch (off by default), read and written off the main thread
                            resetScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { io.github.namanwtf.kaon.ime.AppLanguages.forgetIfOff(context, prefs) }
                                runCatching { io.github.namanwtf.kaon.ime.ClipboardHistoryStore.forgetIfOff(context, prefs) }
                            }
                        },
                        onBack = { nav = nav.pop() },
                    )
                    Route.LICENCES -> LicencesScreen(platform::openUrl) { nav = nav.pop() }
                    Route.TRANSLATION -> TranslationScreen(model, remember(translation) { translation() }) { nav = nav.pop() }
                    Route.WRITING_HELP -> io.github.namanwtf.kaon.ui.screens.WritingHelpScreen(
                        model, remember(writingHelp) { writingHelp() }, offerDownload = writingRequest, onOfferShown = onWritingRequestShown,
                    ) { nav = nav.pop() }
                    Route.STICKERS -> io.github.namanwtf.kaon.ui.screens.StickersScreen(model, remember(stickers) { stickers() }) { nav = nav.pop() }
                }
            }
        }
        SettingFocusAnnouncer(focus)
        }
    }
}

/**
 * How long a "show me this setting" request stays valid: the screen change (about 0.3 s), the scroll, and the highlight of
 * about three seconds (`GlowPlan`), with a little to spare. After that it is withdrawn, so that opening the screen later does
 * not scroll again.
 */
private const val FOCUS_LIFETIME_MS = 4_000L

/** Shared axis (x) between ordinary screens, fade through when the onboarding is involved. */
private fun navTransition(from: NavState, to: NavState): ContentTransform {
    val onboardingInvolved = from.top == Route.ONBOARDING || to.top == Route.ONBOARDING
    if (onboardingInvolved) {
        return (fadeIn(tween(210, delayMillis = 90)) + scaleIn(tween(210, delayMillis = 90), initialScale = 0.94f)) togetherWith
            fadeOut(tween(90))
    }
    val forward = to.stack.size >= from.stack.size
    val dir = if (forward) 1 else -1
    return (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { (it / 8) * dir } + fadeIn(tween(220, delayMillis = 90))) togetherWith
        (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -(it / 8) * dir } + fadeOut(tween(110)))
}
