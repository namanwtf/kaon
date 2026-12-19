package io.github.namanwtf.kaon.ui.components

import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore
import io.github.namanwtf.kaon.keyboard.custom.UserLayouts
import io.github.namanwtf.kaon.keyboard.OneHandedMode
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.ui.screens.splitVerdictHere

/**
 * The real Kaon keyboard view, embedded, drawn with the user's current settings: theme, key height, one-handed mode,
 * number row, key preview, haptics and sound, split where the keyboard splits on this screen (the split keyboard's decision
 * for the screen the settings are open on). It is not connected to a text field: tapping keys shows the press
 * animation, preview bubble and feedback so the settings can be felt.
 */
@Composable
fun KeyboardPreview(model: PrefsModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // the user's own layouts too: the one open may be one of them
    val repo = remember(CustomLayoutStore.version) { UserLayouts.repository(context) }
    val description = stringResource(R.string.ui_preview_description)
    // The frame behind the keyboard takes the keyboard's own background so the corners do not flash a different colour.
    val target = model.read { SystemPalette.resolve(context, this) }
    // the frame follows the keyboard frame by frame as it fades to a new theme (not the new theme at once, which would jump)
    val shown = remember { mutableStateOf<KeyboardTheme?>(null) }
    val theme = shown.value ?: target
    val split = splitVerdictHere(model).verdict.splits

    Box(
        modifier
            .fillMaxWidth()
            // the theme's backdrop (a gradient, a texture, the user's photo) is drawn here, behind the clear keyboard view
            .keyboardBackground(theme, RoundedCornerShape(24.dp))
            .semantics { contentDescription = description }
            // room above the top row for the key preview bubbles, which rise out of the view
            // (the insets also keep the view's square corners inside the card's rounded ones; same colour, so no seam)
            .padding(start = 8.dp, end = 8.dp, top = 28.dp, bottom = 12.dp),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { ctx ->
                KeyboardView(ctx).also { kv ->
                    kv.themeObserver = { t -> shown.value = t }
                    kv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
            },
            update = { kv ->
                // the previews of the top row draw outside the view: do not clip them to it
                (kv.parent as? ViewGroup)?.apply {
                    clipChildren = false
                    clipToPadding = false
                }
                model.read {
                    kv.keyPreviewEnabled = keyPreview
                    kv.longPressDelayMs = longPressDelayMs.toLong()
                    kv.fasterBackspace = fasterBackspace
                    kv.heightPercent = keyHeightPercent
                    kv.labelSizePercent = keyLabelSize
                    kv.digitHintsVisible = topRowNumberHints
                    kv.oneHanded = when {
                        !oneHanded -> OneHandedMode.OFF
                        oneHandedRight -> OneHandedMode.RIGHT
                        else -> OneHandedMode.LEFT
                    }
                    kv.feedback.haptics = haptics
                    kv.feedback.strength = vibrationStrength
                    kv.feedback.sound = sound
                    kv.feedback.volume = soundVolume
                    // the bottom row as the keyboard shows it: the globe and the language's name with two or more languages,
                    // the emoji key where the mic key was while the mic is in the suggestion bar
                    val enabled = enabledLayouts.mapNotNull { repo.getOrNull(it) }.filter { it.isLetterPage }
                    val languageKey = languageKeyShown(enabled.size)
                    val layout = repo.resolve(currentLayout, LayerKind.LETTERS, FieldVariant.TEXT, numberRow, emojiKey = emojiKey, languageKey = languageKey)
                    // The label goes first: setting it invalidates the space key using the geometry of the layout that
                    // is current, which only exists once the view has been measured with that layout.
                    val text = when {
                        !languageKey -> SpaceBarText("", "", "")
                        spaceBarFullName -> SpaceBarText.full(layout)
                        else -> SpaceBarText.of(layout, enabled) { repo.getOrNull(it)?.name }
                    }
                    if (kv.spaceLabel != text.language || kv.spaceVariant != text.variant) kv.setSpaceBar(text.language, text.variant, "")
                    val wasSplit = kv.isSplit
                    kv.splitRepeatMiddle = splitRepeatMiddle
                    kv.splitGap = io.github.namanwtf.kaon.keyboard.SplitGap.fromId(splitGap)
                    kv.setSplit(split)
                    kv.setLayout(layout)
                    // the split was changed outside a measure: measure again to show it
                    if (kv.isSplit != wasSplit) kv.requestLayout()
                    kv.setTheme(SystemPalette.resolve(context, this), animate = true)
                }
            },
        )
    }
}
