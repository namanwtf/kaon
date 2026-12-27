package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import java.util.Locale

/** The language of a pack by its name in the phone's language: "Bengali", "Croatian", "Serbian (Latin)". */
internal fun packName(id: String): String {
    val name = Locale.forLanguageTag(id).getDisplayName(Locale.getDefault())
    return if (name.isBlank() || name == id) id else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

/** What a pack holds, in words: "dictionary, Latin-letters table, Latin-letters rules and emoji names". */
@Composable
internal fun packParts(kinds: List<PackFileKind>): String {
    val words = kinds.map {
        when (it) {
            PackFileKind.DICTIONARY -> stringResource(R.string.ui_pack_part_dictionary)
            PackFileKind.NEXT_WORDS -> stringResource(R.string.ui_pack_part_nextword)
            PackFileKind.TRANSLIT -> stringResource(R.string.ui_pack_part_translit)
            PackFileKind.RULES -> stringResource(R.string.ui_pack_part_rules)
            PackFileKind.EMOJI -> stringResource(R.string.ui_pack_part_emoji)
            PackFileKind.PREDICTION -> stringResource(R.string.ui_pack_part_prediction)
            PackFileKind.EMOJI_WORDS -> stringResource(R.string.ui_pack_part_emojiwords)
            // a translation (PackFileKind.UI) is never part of a language pack: never shown here
            PackFileKind.UI -> stringResource(R.string.ui_pack_part_prediction)
        }
    }
    val and = stringResource(R.string.ui_pack_and)
    return if (words.size <= 1) words.joinToString() else words.dropLast(1).joinToString(", ") + " $and " + words.last()
}

/** "Bengali: dictionary, ... and emoji names, 0.7 MB to download (2.7 MB on this phone), from github.com/namanwtf/kaon (...)". */
@Composable
internal fun packPartText(pack: PackRow): String {
    // a pack partly on the phone (downloaded from an older release): only what is missing comes
    val ready = pack.state as? PackState.Ready
    return if (ready != null && ready.update > 0) {
        stringResource(R.string.ui_pack_add_part, packName(pack.id), packParts(ready.missing), mbText(ready.update), mbText(pack.diskBytes))
    } else {
        stringResource(R.string.ui_pack_add_part, packName(pack.id), packParts(pack.kinds), mbText(pack.downloadBytes), mbText(pack.diskBytes))
    }
}

/**
 * The row of a layout whose language pack is not on the phone, under "More layouts": while its pack downloads, the file and
 * how far it is with Cancel; after a failure, why, with Try again; otherwise the layout's name and what adding it downloads.
 */
@Composable
internal fun PackLayoutCard(name: String, layout: String, pack: PackRow, host: LanguagePacksHost, onAdd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    // the offline edition: Android's file picker first (see rememberFetch); the standard edition downloads at once
    val fetch = rememberFetch()
    val again = { fetch { host.download(pack.id, layout) } }
    when (val s = pack.state) {
        is PackState.Downloading -> AddonCard(
            downloadingText(name, s.file, s.done, s.total), Glyph.UPDATE, primary, live,
            below = { LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) },
        ) { KaonTonalButton(stringResource(R.string.ui_pack_cancel), host::cancel) }
        is PackState.Failed -> AddonCard(stringResource(R.string.ui_pack_failed, name, errorText(s.error)), Glyph.INFO, bad, live) {
            if (!host.busy) KaonButton(fetchLabel(R.string.ui_upd_try_again), again)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        PackState.NotPublished -> AddonCard(stringResource(R.string.ui_pack_not_published, name), Glyph.INFO, calm, live) {
            if (!host.busy) KaonTonalButton(fetchLabel(R.string.ui_translate_check_again), again)
            KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        // the pack is on the phone, but not what this layout needs (a Latin-letters table a newer release added): the last try
        // found it not published yet, or stopped
        is PackState.Ready -> {
            val error = s.error
            when {
                error != null -> AddonCard(stringResource(R.string.ui_pack_failed, name, errorText(error)), Glyph.INFO, bad, live) {
                    if (!host.busy) KaonButton(fetchLabel(R.string.ui_upd_try_again), again)
                    KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
                }
                s.notPublished -> AddonCard(stringResource(R.string.ui_pack_not_published, name), Glyph.INFO, calm, live) {
                    if (!host.busy) KaonTonalButton(fetchLabel(R.string.ui_translate_check_again), again)
                    KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
                }
                else -> AddonCard(stringResource(R.string.ui_pack_needs_download, name) + "\n" + packPartText(pack), Glyph.GLOBE, calm, Modifier) {
                    if (!host.busy) KaonTonalButton(stringResource(R.string.ui_pack_add_yes), onAdd)
                }
            }
        }
        else -> AddonCard(
            stringResource(R.string.ui_pack_needs_download, name) + "\n" + packPartText(pack),
            Glyph.GLOBE, calm, Modifier,
        ) {
            if (!host.busy) KaonTonalButton(stringResource(R.string.ui_pack_add_yes), onAdd)
        }
    }
}

/**
 * The confirmation before a pack is downloaded: names exactly what comes (the pack's parts, sizes and source). [adding]: the
 * layout is switched on once the download is complete.
 */
@Composable
internal fun PackConfirmDialog(layoutName: String, pack: PackRow, adding: Boolean, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(if (adding) R.string.ui_pack_add_title else R.string.ui_pack_get_title, layoutName)) },
        text = { Text("• " + packPartText(pack) + "\n" + stringResource(R.string.ui_pack_add_body) + whereToGet(pack.releaseFiles)) },
        confirmButton = { KaonTextButton(stringResource(if (adding) R.string.ui_pack_add_yes else R.string.ui_pack_get_yes), onYes) },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), onNo) },
    )
}

/** The confirmation before a pack is deleted. */
@Composable
internal fun PackDeleteDialog(pack: PackRow, onYes: () -> Unit, onNo: () -> Unit) {
    val bytes = (pack.state as? PackState.Ready)?.bytes ?: pack.diskBytes
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(R.string.ui_pack_delete_title, packName(pack.id))) },
        text = { Text(stringResource(R.string.ui_pack_delete_body, mbText(bytes))) },
        confirmButton = { KaonTextButton(stringResource(R.string.ui_pack_delete), onYes) },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), onNo) },
    )
}
