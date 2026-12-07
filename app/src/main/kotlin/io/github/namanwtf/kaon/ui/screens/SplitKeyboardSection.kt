package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.SplitDecision
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.keyboard.SplitSizing
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.PrefsModel

/**
 * Appearance > Split keyboard: Automatic, Always on big screens, Off; a sketch of the choice; and "Repeat the middle keys".
 * See docs/BIG_SCREENS.md.
 */
@Composable
fun SplitKeyboardSection(model: PrefsModel) {
    AnchoredSection(stringResource(R.string.ui_ap_split)) {
        SectionTitle(stringResource(R.string.ui_ap_split))
        SettingsGroup {
            val mode = model.read { SplitMode.fromId(splitKeyboard) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ui_ap_split_summary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SegmentedChoice(
                    options = listOf(
                        SplitMode.AUTO to stringResource(R.string.ui_split_auto),
                        SplitMode.BIG_SCREENS to stringResource(R.string.ui_split_big_screens),
                        SplitMode.OFF to stringResource(R.string.ui_split_off),
                    ),
                    selected = mode,
                    onSelect = { model.prefs.splitKeyboard = it.id },
                )
            }
            SplitSketch(split = mode != SplitMode.OFF)
            RowDivider()
            // without a split there is no middle to repeat: the switch stays where it is, dimmed
            PrefSwitchRow(
                model, R.string.ui_ap_split_repeat, KaonPrefs::splitRepeatMiddle,
                summary = R.string.ui_ap_split_repeat_summary,
                enabled = mode != SplitMode.OFF,
            )
        }
    }
}

/**
 * Whether the keyboard is split on the screen the settings are open on: the same decision the keyboard makes from the same
 * window size (the settings and the keyboard share the screen). One-handed mode is dimmed then, with the reason.
 */
@Composable
fun splitOnThisScreen(model: PrefsModel): Boolean {
    val mode = model.read { SplitMode.fromId(splitKeyboard) }
    val c = LocalConfiguration.current
    return SplitDecision.shouldSplit(mode, c.screenWidthDp.toFloat(), c.screenHeightDp.toFloat(), c.smallestScreenWidthDp)
}

/** A small sketch of a wide screen with the keyboard at the bottom, whole or in two halves at the edges. */
@Composable
private fun SplitSketch(split: Boolean, modifier: Modifier = Modifier) {
    val windowDp = 840f
    // each half's share of the width; whole: the centred keyboard of the default width
    val halfShare = SplitSizing.halfDp(windowDp) / windowDp
    val shown by animateFloatAsState(if (split) 1f else 0f, label = "splitSketch")
    val description = stringResource(
        R.string.ui_split_sketch,
        stringResource(if (split) R.string.ui_split_sketch_split else R.string.ui_split_sketch_whole),
    )
    val screen = MaterialTheme.colorScheme.surfaceContainerHighest
    val keys = MaterialTheme.colorScheme.primary
    val key = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(112.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { contentDescription = description },
    ) {
        drawRoundRect(screen, size = size, cornerRadius = CornerRadius(12.dp.toPx()))
        val pad = 6.dp.toPx()
        val usableW = size.width - 2 * pad
        val boardH = size.height * 0.46f
        val top = size.height - pad - boardH
        val rows = 4
        val columns = 5
        val gap = 2.dp.toPx()
        val rowH = (boardH - gap * (rows + 1)) / rows
        // whole: one block of ten columns in the middle; split: its two halves slide to the edges
        val wholeW = usableW * (600f / windowDp)
        val halfW = (wholeW / 2f) + (usableW * halfShare - wholeW / 2f) * shown
        val wholeLeft = pad + (usableW - wholeW) / 2f
        val leftX = wholeLeft + (pad - wholeLeft) * shown
        val rightX = (wholeLeft + wholeW / 2f) + ((pad + usableW - halfW) - (wholeLeft + wholeW / 2f)) * shown
        for (x in floatArrayOf(leftX, rightX)) {
            drawRoundRect(keys, Offset(x, top), Size(halfW, boardH), CornerRadius(6.dp.toPx()))
            val keyW = (halfW - gap * (columns + 1)) / columns
            for (r in 0 until rows) for (c in 0 until columns) {
                drawRoundRect(key, Offset(x + gap + c * (keyW + gap), top + gap + r * (rowH + gap)), Size(keyW, rowH), CornerRadius(2.dp.toPx()))
            }
        }
    }
}
