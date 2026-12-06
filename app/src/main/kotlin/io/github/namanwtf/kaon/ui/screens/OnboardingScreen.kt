package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphBadge
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.ScreenPadding
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.OnboardingState
import io.github.namanwtf.kaon.ui.state.OnboardingStep

/** The first-run guide: turn Kaon on, switch to it, try it, then pick a look and the gestures. */
@Composable
fun OnboardingScreen(
    state: OnboardingState,
    model: PrefsModel,
    onOpenImeSettings: () -> Unit,
    onShowPicker: () -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onFinish: () -> Unit,
) {
    BackHandler(enabled = state.index > 0, onBack = onBack)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = ScreenPadding),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.ui_ob_progress, state.index + 1, state.stepCount),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KaonTextButton(stringResource(R.string.ui_ob_skip), onSkip)
            }
            Stepper(state)
            Spacer(Modifier.height(12.dp))

            AnimatedContent(
                targetState = state.step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { (it / 8) * dir } +
                        fadeIn(tween(220, delayMillis = 90))) togetherWith
                        (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -(it / 8) * dir } +
                            fadeOut(tween(110)))
                },
                label = "onboardingStep",
            ) { step ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (step) {
                        OnboardingStep.ENABLE -> EnableStep(state, onOpenImeSettings)
                        OnboardingStep.SWITCH -> SwitchStep(state, onShowPicker)
                        OnboardingStep.TRY -> TryStep(state)
                        OnboardingStep.CUSTOMISE -> CustomiseStep(model)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (state.index > 0) {
                    KaonTonalButton(stringResource(R.string.ui_ob_back), onBack)
                } else {
                    Spacer(Modifier.height(1.dp))
                }
                if (state.isLast) {
                    KaonButton(stringResource(R.string.ui_ob_finish), onFinish)
                } else {
                    KaonButton(stringResource(R.string.ui_ob_next), onNext, enabled = state.canAdvance)
                }
            }
        }
    }
}

@Composable
private fun Stepper(state: OnboardingState) {
    val names = listOf(
        stringResource(R.string.ui_ob_step_enable),
        stringResource(R.string.ui_ob_step_switch),
        stringResource(R.string.ui_ob_step_try),
        stringResource(R.string.ui_ob_step_customise),
    )
    val description = stringResource(R.string.ui_ob_progress, state.index + 1, state.stepCount) + ": " + names[state.index]
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (i in 0 until state.stepCount) {
            val color by animateColorAsState(
                if (i <= state.index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                label = "stepper",
            )
            Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun StepHeader(glyph: Glyph, title: Int, body: Int) {
    GlyphBadge(glyph)
    Text(
        stringResource(title),
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.semantics { heading() },
    )
    Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DoneNote(text: Int) {
    Callout(
        text = stringResource(text),
        glyph = Glyph.CHECK,
        container = MaterialTheme.colorScheme.tertiaryContainer,
        content = MaterialTheme.colorScheme.onTertiaryContainer,
    )
}

@Composable
private fun EnableStep(state: OnboardingState, onOpen: () -> Unit) {
    StepHeader(Glyph.KEYBOARD, R.string.ui_ob_enable_title, R.string.ui_ob_enable_body)
    if (state.status.enabled) DoneNote(R.string.ui_ob_enable_done)
    else KaonButton(stringResource(R.string.ui_ob_enable_button), onOpen)
}

@Composable
private fun SwitchStep(state: OnboardingState, onShowPicker: () -> Unit) {
    StepHeader(Glyph.LAYERS, R.string.ui_ob_switch_title, R.string.ui_ob_switch_body)
    if (state.status.selected) DoneNote(R.string.ui_ob_switch_done)
    else KaonButton(stringResource(R.string.ui_ob_switch_button), onShowPicker)
}

@Composable
private fun TryStep(state: OnboardingState) {
    StepHeader(Glyph.GESTURE, R.string.ui_ob_try_title, R.string.ui_ob_try_body)
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
        label = { Text(stringResource(R.string.ui_ob_try_label)) },
        minLines = 3,
        supportingText = if (!state.status.selected) {
            { Text(stringResource(R.string.ui_ob_try_not_ready)) }
        } else {
            null
        },
    )
}

@Composable
private fun CustomiseStep(model: PrefsModel) {
    StepHeader(Glyph.PALETTE, R.string.ui_ob_custom_title, R.string.ui_ob_custom_body)
    SettingsGroup {
        androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            SegmentedChoice(
                options = listOf(
                    ThemeMode.SYSTEM to stringResource(R.string.ui_theme_system),
                    ThemeMode.LIGHT to stringResource(R.string.ui_theme_light),
                    ThemeMode.DARK to stringResource(R.string.ui_theme_dark),
                ),
                selected = model.read { themeMode },
                onSelect = { model.prefs.themeMode = it },
            )
        }
    }
    SettingsGroup {
        val on = model.read { gestureFlickUp && gestureSwipeDownSymbols && gestureTrackpad }
        SwitchRow(
            title = stringResource(R.string.ui_ob_gestures),
            summary = stringResource(R.string.ui_ob_gestures_summary),
            checked = on,
            onCheckedChange = { v -> setAllGestures(model.prefs, v) },
        )
    }
}

/**
 * The first-run switch covers the gestures that cannot delete text. "Swipe left to delete words" is
 * not part of it: it stays what the user set in the Gestures settings (off unless they turned it on).
 */
internal fun setAllGestures(prefs: KaonPrefs, enabled: Boolean) {
    prefs.gestureFlickUp = enabled
    prefs.gestureSwipeDownSymbols = enabled
    prefs.gestureTrackpad = enabled
}
