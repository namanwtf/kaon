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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.KeyboardSplitStatus
import io.github.namanwtf.kaon.keyboard.ScreenShape
import io.github.namanwtf.kaon.keyboard.ScreenShapes
import io.github.namanwtf.kaon.keyboard.SplitDecision
import io.github.namanwtf.kaon.keyboard.SplitGap
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.keyboard.SplitSizing
import io.github.namanwtf.kaon.keyboard.SplitVerdict
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.components.PrefsModel
import kotlin.math.abs
import kotlin.math.roundToInt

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
                SplitStatusLine(model)
            }
            val gap = model.read { SplitGap.fromId(splitGap) }
            SplitSketch(split = mode != SplitMode.OFF, gap = gap)
            RowDivider()
            // without a split there is no middle: the choice stays where it is, dimmed
            val gapTitle = stringResource(R.string.ui_ap_split_gap)
            Column(
                Modifier.settingAnchor(gapTitle).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val dim = if (mode == SplitMode.OFF) 0.5f else 1f
                Text(gapTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim))
                Text(
                    stringResource(R.string.ui_ap_split_gap_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim),
                )
                SegmentedChoice(
                    options = listOf(
                        SplitGap.NARROW to stringResource(R.string.ui_split_gap_narrow),
                        SplitGap.MEDIUM to stringResource(R.string.ui_split_gap_medium),
                        SplitGap.WIDE to stringResource(R.string.ui_split_gap_wide),
                    ),
                    selected = gap,
                    onSelect = { model.prefs.splitGap = it.id },
                    enabled = mode != SplitMode.OFF,
                )
            }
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

/** How the keyboard stands on the screen the settings are open on, for one-handed mode and the big-screen width. */
enum class SplitHere {
    /** Whole: one-handed mode and the width apply as they say. */
    WHOLE,

    /**
     * Split by Automatic: the width is dimmed (it has no effect here), one-handed mode stays usable, because it is what the
     * keyboard does where it is whole, on the cover screen, and that is where the user sets it.
     */
    SPLIT_AUTOMATIC,

    /** Split by "Always on big screens": one-handed mode and the width have no effect here, both are dimmed. */
    SPLIT_ALWAYS;

    val splits: Boolean get() = this != WHOLE
}

/** What the keyboard does on the screen the settings are open on, why, and that screen's shape. */
class SplitHereVerdict(val verdict: SplitVerdict, val screen: ScreenShape)

/**
 * Whether the keyboard would split on the screen the settings are open on: the same decision the keyboard makes
 * ([SplitDecision]), from the whole display (the keyboard always spans it, [ScreenShapes]), not from the settings' own window,
 * which is smaller in split screen or a free-form window. An estimate: the keyboard's own decision is [KeyboardSplitStatus].
 */
@Composable
fun splitVerdictHere(model: PrefsModel): SplitHereVerdict {
    val mode = model.read { SplitMode.fromId(splitKeyboard) }
    val c = LocalConfiguration.current // read again after a fold, an unfold, a rotation or a new display size
    val context = LocalContext.current
    val screen = remember(c, context) { ScreenShapes.of(context) }
    return SplitHereVerdict(SplitDecision.decide(mode, screen), screen)
}

/** [splitVerdictHere] for the one-handed and width settings: where it splits they are dimmed (as [SplitHere] says), with the reason. */
@Composable
fun splitHere(model: PrefsModel): SplitHere {
    if (!splitVerdictHere(model).verdict.splits) return SplitHere.WHOLE
    return if (model.read { SplitMode.fromId(splitKeyboard) } == SplitMode.AUTO) SplitHere.SPLIT_AUTOMATIC else SplitHere.SPLIT_ALWAYS
}

/** The keyboard's last decision ([KeyboardSplitStatus.last]), followed as it changes, while this is on screen. */
@Composable
private fun keyboardLastDecision(): KeyboardSplitStatus.Decision? {
    var last by remember { mutableStateOf(KeyboardSplitStatus.last) }
    DisposableEffect(Unit) {
        val listener = { last = KeyboardSplitStatus.last }
        listener() // a decision made before this was composed
        KeyboardSplitStatus.listen(listener)
        onDispose { KeyboardSplitStatus.stopListening(listener) }
    }
    return last
}

/**
 * One quiet, read-only line. What the keyboard really decided the last time it was measured: "The keyboard last decided:
 * split (690 × 829 dp)." Before the keyboard has been shown since the app started, or after the setting was changed since,
 * the decision for the screen the settings are open on, labelled as an estimate. With a display size other than the default,
 * the size at the default display size follows, which is what the decision uses.
 */
@Composable
private fun SplitStatusLine(model: PrefsModel) {
    val mode = model.read { SplitMode.fromId(splitKeyboard) }
    val last = keyboardLastDecision()
    val line = if (last != null && last.mode == mode) {
        val screen = last.screen
        if (screen == null) stringResource(R.string.ui_split_last_no_size, verdictWords(last.verdict))
        else stringResource(R.string.ui_split_last, verdictWords(last.verdict), sizeWords(screen))
    } else {
        val here = splitVerdictHere(model)
        stringResource(R.string.ui_split_estimate, verdictWords(here.verdict), sizeWords(here.screen))
    }
    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun sizeWords(s: ScreenShape): String = when {
    !s.known -> stringResource(R.string.ui_split_here_size_unknown)
    abs(s.sizeScale - 1f) < 0.01f -> stringResource(R.string.ui_split_here_size, s.widthDp.roundToInt(), s.heightDp.roundToInt())
    else -> stringResource(
        R.string.ui_split_here_size_scaled, s.widthDp.roundToInt(), s.heightDp.roundToInt(),
        (s.widthDp * s.sizeScale).roundToInt(), (s.heightDp * s.sizeScale).roundToInt(),
    )
}

@Composable
private fun verdictWords(verdict: SplitVerdict): String = stringResource(
    when (verdict) {
        SplitVerdict.SPLIT -> R.string.ui_split_here_split
        SplitVerdict.OFF -> R.string.ui_split_here_off
        SplitVerdict.PHONE_SIZED -> R.string.ui_split_here_phone
        SplitVerdict.TABLET_UPRIGHT -> R.string.ui_split_here_tablet_upright
        SplitVerdict.TOO_NARROW -> R.string.ui_split_here_narrow
        SplitVerdict.UNKNOWN -> R.string.ui_split_here_unknown
    },
)

/** A small sketch of a wide screen with the keyboard at the bottom, whole or in two halves at the edges. */
@Composable
private fun SplitSketch(split: Boolean, gap: SplitGap, modifier: Modifier = Modifier) {
    val windowDp = 667f // an unfolded inner screen held upright, where the three spaces differ
    // each half's share of the width, with the chosen space between the halves; whole: the centred keyboard of 600 dp
    val halfShare by animateFloatAsState(SplitSizing.halfDp(windowDp, gap) / windowDp, label = "splitSketchGap")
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
