package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.stats.Counter
import io.github.namanwtf.kaon.stats.StatsFormat
import io.github.namanwtf.kaon.stats.StatsSnapshot
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.CoroutineContext

/** One small card of the grid: what it shows is a total, what it says is a label. */
private class StatCardSpec(val tag: String, val value: Long, @StringRes val label: Int)

/**
 * A number on one line that is never cut off: if it does not fit its width at the size of [style], it is drawn smaller until it
 * does (a safety net; the grid picks the number of columns and the short form so that this is rare).
 */
@Composable
private fun FitNumber(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    var scale by remember(text, style) { mutableFloatStateOf(1f) }
    val sized = if (scale >= 1f) style else style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)
    Text(
        text,
        modifier,
        color = color,
        style = sized,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { if (it.didOverflowWidth && scale > MIN_NUMBER_SCALE) scale *= 0.92f },
    )
}

private const val MIN_NUMBER_SCALE = 0.45f

/** Where [StatsScreen] counts the learned words: off the main thread, as they are in files. */
internal val StatsCountContext: CoroutineContext = Dispatchers.IO

/**
 * Settings, Typing stats: a few totals about how you type, kept on this phone (see [TypingStats]). A large card for the words
 * Kaon has learned (read from the learned words, not copied), the share of words typed by swiping with a thin bar, then a grid
 * of small cards. The grid is two columns, and one column where the font is large or the window narrow, so a number never has
 * to be squeezed. The numbers are read when the screen opens and again each time it comes back to the front; the master switch
 * and Reset are at the bottom. [countIn] is where the learned words are counted (tests count them in place).
 */
@Composable
fun StatsScreen(
    stats: TypingStats,
    learned: LearnedDataActions,
    countIn: CoroutineContext = StatsCountContext,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(stats.snapshot()) }
    var enabled by remember { mutableStateOf(stats.enabled) }
    var learnedCount by remember { mutableStateOf<Int?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    fun refresh() {
        snapshot = stats.snapshot()
        enabled = stats.enabled
        // the words are counted by the learned-words store, in files: asked off the main thread
        scope.launch { learnedCount = withContext(countIn) { runCatching { learned.learnedWordCount() }.getOrNull() } }
    }
    LaunchedEffect(stats, learned, countIn) { refresh() }
    // numbers are counted while another app is in front: read them again when this screen comes back
    val view = LocalView.current
    DisposableEffect(view, stats, learned, countIn) {
        val owner = view.findViewTreeLifecycleOwner()
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    val locale = locale()
    SettingsScaffold(stringResource(R.string.ui_stats_title), onBack) {
        when {
            !enabled -> Callout(
                text = stringResource(if (snapshot.isEmpty) R.string.ui_stats_off_empty else R.string.ui_stats_off),
                glyph = Glyph.INFO,
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
            snapshot.isEmpty -> BodyNote(stringResource(R.string.ui_stats_empty))
        }

        LearnedCard(learnedCount, locale)
        ShareCard(snapshot, locale)
        StatGrid(cards(snapshot), locale)
        BodyNote(stringResource(R.string.ui_stats_estimate_note))

        SectionTitle(stringResource(R.string.ui_stats_section_counting))
        SettingsGroup {
            SwitchRow(
                title = stringResource(R.string.ui_stats_switch),
                checked = enabled,
                onCheckedChange = {
                    stats.enabled = it
                    enabled = stats.enabled
                },
                summary = stringResource(R.string.ui_stats_switch_summary),
            )
            RowDivider()
            ActionRow(
                title = stringResource(R.string.ui_stats_reset),
                summary = stringResource(R.string.ui_stats_reset_summary),
                onClick = { confirmReset = true },
                destructive = true,
            )
        }

        SectionTitle(stringResource(R.string.ui_stats_kept_title))
        SettingsGroup {
            Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GlyphIcon(Glyph.SHIELD, MaterialTheme.colorScheme.primary, size = 28.dp)
                Text(
                    stringResource(R.string.ui_stats_kept_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.ui_stats_reset_confirm_title)) },
            text = { Text(stringResource(R.string.ui_stats_reset_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    stats.reset()
                    refresh()
                }) { Text(stringResource(R.string.ui_stats_reset_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

@Composable
private fun locale(): Locale {
    val config = LocalConfiguration.current
    return remember(config) { config.locales.get(0) ?: Locale.getDefault() }
}

/** The cards of the grid, in the order they are shown. The optional ones (see [Counter.optional]) only once they are above zero. */
private fun cards(s: StatsSnapshot): List<StatCardSpec> = buildList {
    add(StatCardSpec("words", s.wordsTyped, R.string.ui_stats_words))
    add(StatCardSpec("swiped", s[Counter.WORDS_SWIPED], R.string.ui_stats_swiped))
    add(StatCardSpec("picked", s[Counter.WORDS_PICKED], R.string.ui_stats_picked))
    add(StatCardSpec("flicked", s[Counter.WORDS_FLICKED], R.string.ui_stats_flicked))
    add(StatCardSpec("saved", s[Counter.TAPS_SAVED], R.string.ui_stats_saved))
    add(StatCardSpec("corrected", s[Counter.AUTOCORRECTED], R.string.ui_stats_corrected))
    add(StatCardSpec("undone", s[Counter.AUTOCORRECT_UNDONE], R.string.ui_stats_undone))
    if (s[Counter.EMOJI_PICKED] > 0) add(StatCardSpec("emoji", s[Counter.EMOJI_PICKED], R.string.ui_stats_emoji))
}

/** "Words learned": the large card, on the same card surface as every group in Settings ([SettingsGroup]); no accent colour. */
@Composable
private fun LearnedCard(count: Int?, locale: Locale) {
    val label = stringResource(R.string.ui_stats_learned)
    val shown = count?.let { StatsFormat.display(it.toLong(), locale) } ?: "–"
    val spoken = count?.let { StatsFormat.number(it.toLong(), locale) } ?: stringResource(R.string.ui_stats_unknown)
    val description = stringResource(R.string.ui_stats_card_a11y, spoken, label)
    SettingsGroup(Modifier.testTag("stat_learned").clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            FitNumber(shown, MaterialTheme.typography.displaySmall, MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.ui_stats_learned_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "Share of words by swiping": the percent and a thin bar in the app's one accent, the primary colour (as the sliders use it). */
@Composable
private fun ShareCard(s: StatsSnapshot, locale: Locale) {
    val label = stringResource(R.string.ui_stats_share)
    val percent = StatsFormat.percent(s.swipeShare, locale)
    val description = stringResource(R.string.ui_stats_card_a11y, percent, label)
    SettingsGroup(Modifier.testTag("stat_share").clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                FitNumber(percent, MaterialTheme.typography.headlineMedium, MaterialTheme.colorScheme.onSurface)
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LinearProgressIndicator(
                progress = { if (s.swipeShare <= 0.0) 0f else StatsFormat.percentValue(s.swipeShare) / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

/**
 * The small cards: two columns where the widest number a card can show (99,999: bigger ones use the short form) fits inside one
 * at the current font size, otherwise one column, where numbers up to 999,999 are written out.
 */
@Composable
private fun StatGrid(cards: List<StatCardSpec>, locale: Locale) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.headlineMedium
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val twoColumnInner = (maxWidth - CARD_GAP) / 2 - CARD_PADDING * 2
        val widest = remember(locale, style, density) {
            measurer.measure(StatsFormat.number(99_999, locale), style, maxLines = 1, softWrap = false).size.width
        }
        // two columns only where the widest number fits a card, and not at very large text, where one wide card reads better
        val columns = if (density.fontScale <= MAX_TWO_COLUMN_FONT_SCALE && with(density) { twoColumnInner.toPx() } >= widest) 2 else 1
        val compactFrom = if (columns == 2) 100_000L else StatsFormat.COMPACT_FROM
        Column(verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
            for (row in cards.chunked(columns)) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                ) {
                    for (card in row) StatCard(card, locale, compactFrom, Modifier.weight(1f).fillMaxHeight())
                    // a last card alone in its row keeps its width
                    if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                }
            }
        }
    }
}

private val CARD_GAP = 8.dp // the scaffold's own spacing between items
private const val MAX_TWO_COLUMN_FONT_SCALE = 1.5f
private val CARD_PADDING = 16.dp

@Composable
private fun StatCard(card: StatCardSpec, locale: Locale, compactFrom: Long, modifier: Modifier = Modifier) {
    val label = stringResource(card.label)
    val description = stringResource(R.string.ui_stats_card_a11y, StatsFormat.number(card.value, locale), label)
    SettingsGroup(modifier.testTag("stat_${card.tag}").clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.padding(CARD_PADDING).heightIn(min = 72.dp), verticalArrangement = Arrangement.Center) {
            FitNumber(StatsFormat.display(card.value, locale, compactFrom), MaterialTheme.typography.headlineMedium, MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
