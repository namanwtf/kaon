package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState

// Settings, Languages (docs/MULTILANGUAGE.md, "Downloads per language"): each layout in use says in one line whether its
// language has everything it can download (its language pack, its next-word model, its emoji suggestions), or offers all of it
// with one button and one size; "Choose" opens the parts, each with its own action. Nothing is downloaded before a tap.

/** What one part of a language is: its language pack, its next-word model ("Better suggestions"), its emoji suggestions. */
internal enum class LanguagePartKind { LANGUAGE, PREDICTION, EMOJI }

/** One download a layout's language can have, from the [host] that owns it, as [row] says it is now. */
internal class LanguagePart(val kind: LanguagePartKind, val host: LanguagePacksHost, val row: PackRow, private val layout: String) {
    private val ready = row.state as? PackState.Ready

    /** On the phone as far as this layout needs it (a Latin-letters layout: with its table). */
    val have: Boolean get() = if (kind == LanguagePartKind.LANGUAGE) row.readyFor(layout) else ready != null

    /** What a newer release added to it, offered on a tap (not while the last try said it is not published, or stopped). */
    val update: Long get() = ready?.takeIf { it.error == null && !it.notPublished }?.update ?: 0

    /** Bytes to download to have everything of it: what is missing of a pack on the phone, else all of it. */
    val toGet: Long
        get() = when {
            have -> update
            ready != null -> ready.update.takeIf { it > 0 } ?: row.downloadBytes
            else -> row.downloadBytes
        }

    val wanted: Boolean get() = toGet > 0 && row.state !is PackState.Downloading && !problem

    val busy: Boolean get() = row.state is PackState.Downloading

    /** The last try stopped or found it not published: said until dismissed (a pack on the phone keeps working). */
    val problem: Boolean
        get() = row.state is PackState.Failed || row.state == PackState.NotPublished ||
            (ready != null && !have && (ready.error != null || ready.notPublished))

    /** Room it takes on the phone now. */
    val stored: Long get() = ready?.bytes ?: 0

    /** The same download for another layout of the same language. */
    fun same(other: LanguagePart) = other.host === host && other.row.id == row.id
}

/** The parts the layout [layout] can have: its language pack, its language's next-word model, its emoji suggestions (each only where it exists). */
internal fun languageParts(layout: String, packs: LanguagePacksHost, predictions: LanguagePacksHost, emoji: LanguagePacksHost): List<LanguagePart> {
    val base = CustomLayoutIds.baseOf(layout)
    val language = KdicDictionaries.languageOf(layout)
    return listOfNotNull(
        packs.packOf(layout)?.let { LanguagePart(LanguagePartKind.LANGUAGE, packs, it, layout) },
        predictions.packs.firstOrNull { it.id == language }?.let { LanguagePart(LanguagePartKind.PREDICTION, predictions, it, layout) },
        emoji.packs.firstOrNull { base in it.layouts }?.let { LanguagePart(LanguagePartKind.EMOJI, emoji, it, layout) },
    )
}

@Composable
internal fun partName(kind: LanguagePartKind): String = when (kind) {
    LanguagePartKind.LANGUAGE -> stringResource(R.string.ui_lang_part_language)
    LanguagePartKind.PREDICTION -> stringResource(R.string.ui_pack_part_prediction).replaceFirstChar { it.uppercase() }
    LanguagePartKind.EMOJI -> stringResource(R.string.ui_pack_part_emojiwords).replaceFirstChar { it.uppercase() }
}

/**
 * Under a layout's name in "In use": one line about its language's downloads ([parts]) with one action. Downloading: how far,
 * with Cancel. Stopped: why, with Try again. Something missing: "Get everything for Hindi, 3.2 MB" (after a confirmation that
 * names each part). All there: "Ready, 3.2 MB on this phone". "Choose" opens the parts, each with Download or Delete.
 */
@Composable
internal fun LanguageDownloadsLine(name: String, parts: List<LanguagePart>) {
    if (parts.isEmpty()) return
    var open by rememberSaveable(name) { mutableStateOf(false) }
    var confirmAll by rememberSaveable(name) { mutableStateOf(false) }
    val fetch = rememberFetch()
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val busy = parts.firstOrNull { it.busy }
    val problem = parts.firstOrNull { it.problem }
    val wanted = parts.filter { it.wanted }
    // one download at a time per kind: a part whose kind is busy with another language is left for the next tap
    val canGet = wanted.any { !it.host.busy }
    val choose = @Composable { ChooseButton(name, open) { open = !open } }
    Column(Modifier.fillMaxWidth()) {
        when {
            busy != null -> {
                val s = busy.row.state as PackState.Downloading
                Text(downloadingText(name, s.file, s.done, s.total), live, style = small, color = dim)
                LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    KaonTextButton(stringResource(R.string.ui_pack_cancel), { parts.filter { it.busy }.forEach { it.host.cancel() } })
                    choose()
                }
            }
            problem != null -> {
                Text(problemText(name, problem), live, style = small, color = dim)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!problem.host.busy) KaonTextButton(fetchLabel(R.string.ui_upd_try_again), { fetch { problem.host.download(problem.row.id, null) } })
                    KaonTextButton(stringResource(R.string.ui_upd_dismiss), { problem.host.dismiss(problem.row.id) })
                    choose()
                }
            }
            wanted.isNotEmpty() -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val label = stringResource(R.string.ui_lang_get_all, name, mbText(wanted.filter { !it.host.busy }.ifEmpty { wanted }.sumOf { it.toGet }).replace(' ', '\u00A0'))
                Box(Modifier.weight(1f)) {
                    if (canGet) KaonTonalButton(label, { confirmAll = true }) else Text(label, style = small, color = dim)
                }
                choose()
            }
            else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_lang_ready, mbText(parts.sumOf { it.stored })), Modifier.weight(1f), style = small, color = dim)
                choose()
            }
        }
        if (open) for (part in parts) LanguagePartRow(name, part)
    }
    if (confirmAll) {
        val get = parts.filter { it.wanted && !it.host.busy }
        val lines = get.map { "• " + partName(it.kind) + ": " + mbText(it.toGet) }
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.ui_lang_get_all_title, name)) },
            text = {
                Text(
                    lines.joinToString("\n") + "\n\n" +
                        stringResource(R.string.ui_lang_get_all_body) + whereToGet(get.flatMap { it.row.releaseFiles }.distinct()),
                )
            },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_pack_get_yes), {
                    confirmAll = false
                    fetch { get.forEach { it.host.download(it.row.id, null) } }
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), { confirmAll = false }) },
        )
    }
}

@Composable
private fun ChooseButton(name: String, open: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.ui_lang_choose_description, name)
    val state = stringResource(if (open) R.string.ui_group_expanded else R.string.ui_group_collapsed)
    KaonTextButton(stringResource(R.string.ui_lang_choose), onClick, Modifier.semantics { contentDescription = "$description, $state" })
}

@Composable
private fun problemText(name: String, part: LanguagePart): String {
    val s = part.row.state
    val error = (s as? PackState.Failed)?.error ?: (s as? PackState.Ready)?.error
    return when {
        error != null -> stringResource(R.string.ui_pack_failed, name, errorText(error))
        part.kind == LanguagePartKind.LANGUAGE -> stringResource(R.string.ui_pack_not_published, name)
        else -> stringResource(R.string.ui_predict_not_published, name)
    }
}

/** One part of a language, opened by "Choose": its size or that it is on the phone, with Download, Delete (asked first), Cancel or Try again. */
@Composable
private fun LanguagePartRow(name: String, part: LanguagePart) {
    var confirmDelete by rememberSaveable(name + part.kind) { mutableStateOf(false) }
    val fetch = rememberFetch()
    val title = partName(part.kind)
    val get = { fetch { part.host.download(part.row.id, null) } }
    val row = part.row
    val actions = ArrayList<DownloadAction>()
    val detail: String
    when (val s = row.state) {
        is PackState.Downloading -> {
            detail = downloadingText(name, s.file, s.done, s.total)
            actions += DownloadAction(stringResource(R.string.ui_pack_cancel), part.host::cancel)
        }
        is PackState.Failed, PackState.NotPublished -> {
            detail = problemText(name, part)
            if (!part.host.busy) actions += DownloadAction(fetchLabel(R.string.ui_upd_try_again), get)
            actions += DownloadAction(stringResource(R.string.ui_upd_dismiss), { part.host.dismiss(row.id) })
        }
        is PackState.Ready -> {
            val extra = when {
                s.update <= 0 -> ""
                s.error != null -> "\n" + stringResource(R.string.ui_pack_update_failed, packParts(s.missing), errorText(s.error))
                s.notPublished -> "\n" + stringResource(R.string.ui_pack_update_not_published, packParts(s.missing))
                else -> "\n" + stringResource(R.string.ui_pack_update, packParts(s.missing), mbText(s.update))
            }
            detail = stringResource(R.string.ui_lang_part_ready, mbText(s.bytes)) + extra
            if (s.update > 0 && !part.host.busy) {
                val label = when {
                    s.error != null -> fetchLabel(R.string.ui_upd_try_again)
                    s.notPublished -> fetchLabel(R.string.ui_translate_check_again)
                    else -> stringResource(R.string.ui_pack_download)
                }
                actions += DownloadAction(label, get, "$label, $title, $name")
            }
            actions += DownloadAction(stringResource(R.string.ui_pack_delete), { confirmDelete = true }, stringResource(R.string.ui_pack_delete) + ", $title, $name")
        }
        else -> {
            detail = stringResource(R.string.ui_lang_part_missing, mbText(row.downloadBytes), mbText(row.diskBytes))
            if (!part.host.busy) actions += DownloadAction(stringResource(R.string.ui_pack_download), get, stringResource(R.string.ui_pack_download) + ", $title, $name")
        }
    }
    DownloadPartRow(title, detail, actions, busy = part.busy, progress = (row.state as? PackState.Downloading)?.fraction, start = 0.dp)
    if (confirmDelete) {
        when (part.kind) {
            LanguagePartKind.LANGUAGE -> PackDeleteDialog(row, onYes = { confirmDelete = false; part.host.remove(row.id) }, onNo = { confirmDelete = false })
            LanguagePartKind.PREDICTION -> PredictionDeleteDialog(row, PREDICTION_TEXTS, onYes = { confirmDelete = false; part.host.remove(row.id) }, onNo = { confirmDelete = false })
            LanguagePartKind.EMOJI -> PredictionDeleteDialog(row, EMOJI_TEXTS, onYes = { confirmDelete = false; part.host.remove(row.id) }, onNo = { confirmDelete = false })
        }
    }
}
