package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.settingAnchor

// The two shapes every optional download takes on the download screens (Voice typing, Languages): one card that says what is
// on the phone and offers the one recommended download, and, folded away under it, one quiet row per part, each with one
// action. Nothing here downloads by itself: the buttons do, on a tap.

/** One button of a download's row or card: [label] on the screen, [description] for TalkBack when the label alone is vague ("Remove"). */
/** One button of a download: [primary] is filled; [quiet] is a text button (a small link, such as "Manage"). */
internal class DownloadAction(val label: String, val onClick: () -> Unit, val description: String? = null, val primary: Boolean = false, val quiet: Boolean = false)

/**
 * The one card of a screen's downloads: [title], then one short [line] (a polite live region: TalkBack reads what changed), a
 * progress bar while something downloads ([progress]: its fraction, or null for "not known yet"; [busy] false: none), then
 * its buttons, the first [DownloadAction.primary] one filled.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadPlanCard(
    title: String,
    line: String,
    glyph: Glyph,
    colors: Pair<Color, Color>,
    actions: List<DownloadAction>,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    progress: Float? = null,
    note: String? = null,
) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.first).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GlyphIcon(glyph, colors.second, size = 28.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.second)
                Text(line, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colors.second)
            }
        }
        if (busy) {
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (note != null && note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = colors.second)
        if (actions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (a in actions) ActionButton(a, filled = a.primary)
            }
        }
    }
}

/**
 * One part of a download, as a row of a settings card: [title] (what it is, findable by settings search), [detail] (its size,
 * that it is on the phone, how far it is, or why it stopped), a progress bar while [busy], and its actions: one at the end of
 * the row, more under the text. [note]: the offline edition's list of files, under the detail.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadPartRow(
    title: String,
    detail: String,
    actions: List<DownloadAction>,
    busy: Boolean = false,
    progress: Float? = null,
    note: String? = null,
    modifier: Modifier = Modifier,
    start: Dp = 20.dp,
) {
    Column(
        modifier.fillMaxWidth().settingAnchor(title).heightIn(min = 64.dp).padding(start = start, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    detail, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (actions.size == 1) ActionButton(actions.single(), filled = false, text = true)
        }
        if (busy) {
            Row(Modifier.padding(end = 12.dp)) {
                if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        if (note != null && note.isNotEmpty()) {
            Text(note.trim(), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actions.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (a in actions) ActionButton(a, filled = false, text = true) }
        }
    }
}

@Composable
private fun ActionButton(a: DownloadAction, filled: Boolean, text: Boolean = false) {
    val m = if (a.description != null) Modifier.semantics { contentDescription = a.description } else Modifier
    when {
        text || a.quiet -> KaonTextButton(a.label, a.onClick, m)
        filled -> KaonButton(a.label, a.onClick, m)
        else -> KaonTonalButton(a.label, a.onClick, m)
    }
}
