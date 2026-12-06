package io.github.namanwtf.kaon.ui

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
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AboutScreen
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.GesturesScreen
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.LicencesScreen
import io.github.namanwtf.kaon.ui.screens.OnboardingScreen
import io.github.namanwtf.kaon.ui.screens.PrivacyScreen
import io.github.namanwtf.kaon.ui.screens.StatsScreen
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.VoiceScreen
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.NavState
import io.github.namanwtf.kaon.ui.state.OnboardingState
import io.github.namanwtf.kaon.ui.state.OnboardingStep
import io.github.namanwtf.kaon.ui.state.Route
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
    stats: TypingStats = TypingStats.UNATTACHED,
) {
    val model = rememberPrefsModel(prefs)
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
        Surface(color = background) {
            var nav by rememberSaveable(stateSaver = NavSaver) { mutableStateOf(NavState.initial(uiPrefs.onboardingDone)) }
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
                    Route.TYPING -> TypingScreen(model) { nav = nav.pop() }
                    Route.GESTURES -> GesturesScreen(model) { nav = nav.pop() }
                    Route.APPEARANCE -> AppearanceScreen(model) { nav = nav.pop() }
                    Route.LANGUAGES -> LanguagesScreen(model) { nav = nav.pop() }
                    Route.VOICE -> VoiceScreen(
                        model = model,
                        state = voiceState,
                        canInstall = voiceInstallUrl != null,
                        canOpenSetup = voice.onboardingIntent() != null,
                        onInstall = { voiceInstallUrl?.let(platform::openUrl) },
                        onOpenSetup = { voice.onboardingIntent()?.let(platform::startIntent) },
                        onBack = { nav = nav.pop() },
                    )
                    Route.PRIVACY -> PrivacyScreen(model, learned) { nav = nav.pop() }
                    Route.STATS -> StatsScreen(stats, learned) { nav = nav.pop() }
                    Route.UPDATES -> UpdatesScreen(updates, versionName, platform::openUrl) { nav = nav.pop() }
                    Route.ABOUT -> AboutScreen(
                        versionName = versionName,
                        onOpenLicences = { nav = nav.push(Route.LICENCES) },
                        onOpenUrl = platform::openUrl,
                        onReset = { prefs.resetAll() },
                        onBack = { nav = nav.pop() },
                    )
                    Route.LICENCES -> LicencesScreen(platform::openUrl) { nav = nav.pop() }
                }
            }
        }
    }
}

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
