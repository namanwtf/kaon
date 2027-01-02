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
 * The row of a layout whose language pack is not on the phone, under "More layouts": its name and one line with one action.
 * Not there: what adding it downloads, with "Download and add" (which asks first, naming each part). Downloading: the file and
 * how far, with Cancel. Stopped: why, with Try again. Not published yet: said calmly, with Check again.
 */
@Composable
internal fun PackLayoutCard(name: String, layout: String, pack: PackRow, host: LanguagePacksHost, onAdd: () -> Unit) {
    // the offline edition: Android's file picker first (see rememberFetch); the standard edition downloads at once
    val fetch = rememberFetch()
    val again = { fetch { host.download(pack.id, layout) } }
    val dismiss = DownloadAction(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
    val tryAgain = fetchLabel(R.string.ui_upd_try_again)
    val failed = { _: io.github.namanwtf.kaon.updater.UpdateError ->
        listOfNotNull(DownloadAction(tryAgain, again).takeIf { !host.busy }, dismiss)
    }
    val offer = @Composable {
        val add = stringResource(R.string.ui_pack_add_yes)
        DownloadPartRow(
            name, stringResource(R.string.ui_lang_more_missing, mbText((pack.state as? PackState.Ready)?.update?.takeIf { it > 0 } ?: pack.downloadBytes)),
            if (host.busy) emptyList() else listOf(DownloadAction(stringResource(R.string.ui_lang_add), onAdd, "$add, $name")),
        )
    }
    when (val s = pack.state) {
        is PackState.Downloading -> DownloadPartRow(
            name, downloadingText(name, s.file, s.done, s.total),
            listOf(DownloadAction(stringResource(R.string.ui_pack_cancel), host::cancel)), busy = true, progress = s.fraction,
        )
        is PackState.Failed -> DownloadPartRow(name, stringResource(R.string.ui_pack_failed, name, errorText(s.error)), failed(s.error))
        PackState.NotPublished -> DownloadPartRow(
            name, stringResource(R.string.ui_pack_not_published, name),
            listOfNotNull(DownloadAction(fetchLabel(R.string.ui_translate_check_again), again).takeIf { !host.busy }, dismiss),
        )
        // the pack is on the phone, but not what this layout needs (a Latin-letters table a newer release added): the last try
        // found it not published yet, or stopped
        is PackState.Ready -> {
            val error = s.error
            when {
                error != null -> DownloadPartRow(name, stringResource(R.string.ui_pack_failed, name, errorText(error)), failed(error))
                s.notPublished -> DownloadPartRow(
                    name, stringResource(R.string.ui_pack_not_published, name),
                    listOfNotNull(DownloadAction(fetchLabel(R.string.ui_translate_check_again), again).takeIf { !host.busy }, dismiss),
                )
                else -> offer()
            }
        }
        else -> offer()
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
