package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState

/** The words of a section of downloads per language ([BetterSuggestionsSection]): string resources, in this order. */
internal class PackTexts(
    val section: Int, val intro: Int, val none: Int, val offer: Int, val ready: Int, val failed: Int, val notPublished: Int,
    val getTitle: Int, val getBody: Int, val deleteTitle: Int, val deleteBody: Int,
)

/** "Better suggestions": the next-word models. */
internal val PREDICTION_TEXTS = PackTexts(
    R.string.ui_predict_section, R.string.ui_predict_intro, R.string.ui_predict_none, R.string.ui_predict_offer, R.string.ui_predict_ready,
    R.string.ui_predict_failed, R.string.ui_predict_not_published, R.string.ui_predict_get_title, R.string.ui_predict_get_body,
    R.string.ui_predict_delete_title, R.string.ui_predict_delete_body,
)

/** "Emoji in your languages": the phrase and topic emoji of languages other than English (docs/EMOJI.md). */
internal val EMOJI_TEXTS = PackTexts(
    R.string.ui_emojipack_section, R.string.ui_emojipack_intro, R.string.ui_emojipack_none, R.string.ui_emojipack_offer, R.string.ui_emojipack_ready,
    R.string.ui_emojipack_failed, R.string.ui_predict_not_published, R.string.ui_emojipack_get_title, R.string.ui_emojipack_get_body,
    R.string.ui_emojipack_delete_title, R.string.ui_emojipack_delete_body,
)

/**
 * Settings, Typing, "Better suggestions" (docs/PREDICTION_PACKS.md): the optional next-word model of each language the user
 * types in that has one, downloaded only on a tap, deletable here and in What's downloaded. Nothing is downloaded by itself;
 * without a model the keyboard suggests exactly as before. With [EMOJI_TEXTS], the same for "Emoji in your languages"
 * (docs/EMOJI.md): a language's lists are offered when one of its layouts is on.
 */
@Composable
internal fun BetterSuggestionsSection(model: PrefsModel, host: LanguagePacksHost, texts: PackTexts = PREDICTION_TEXTS) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    val layouts = model.read { enabledLayouts }
    val languages = layouts.map(KdicDictionaries::languageOf).distinct()
    val bases = if (texts === PREDICTION_TEXTS) emptySet() else layouts.map(io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds::baseOf).toSet()
    val rows = host.packs.filter {
        (if (texts === PREDICTION_TEXTS) it.id in languages else it.layouts.any(bases::contains)) ||
            it.state is PackState.Ready || it.state is PackState.Downloading
    }
    var confirmGet by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    // the offline edition: Android's file picker first (see rememberFetch); the standard edition downloads at once
    val fetch = rememberFetch()
    val title = stringResource(texts.section)
    AnchoredSection(title) {
        SectionTitle(title)
        Text(
            stringResource(if (rows.isEmpty()) texts.none else texts.intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (rows.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in rows) PredictionPackCard(row, host, texts, onGet = { confirmGet = row.id }, onDelete = { confirmDelete = row.id })
            }
        }
    }
    confirmGet?.let { id ->
        val pack = host.packs.firstOrNull { it.id == id }
        if (pack == null) confirmGet = null else PredictionConfirmDialog(pack, texts, onYes = {
            confirmGet = null
            fetch { host.download(pack.id, null) }
        }, onNo = { confirmGet = null })
    }
    confirmDelete?.let { id ->
        val pack = host.packs.firstOrNull { it.id == id }
        if (pack == null) confirmDelete = null else PredictionDeleteDialog(pack, texts, onYes = {
            confirmDelete = null
            host.remove(id)
        }, onNo = { confirmDelete = null })
    }
}

/** One language's model: what downloading it costs, how far a download is, why it stopped, or that it is on the phone. */
@Composable
internal fun PredictionPackCard(pack: PackRow, host: LanguagePacksHost, texts: PackTexts, onGet: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val name = packName(pack.id)
    val fetch = rememberFetch()
    val again = { fetch { host.download(pack.id, null) } }
    when (val s = pack.state) {
        is PackState.Downloading -> AddonCard(
            downloadingText(name, s.file, s.done, s.total), Glyph.UPDATE, primary, live,
            below = { LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) },
        ) { KaonTonalButton(stringResource(R.string.ui_pack_cancel), host::cancel) }
        is PackState.Failed -> AddonCard(stringResource(texts.failed, name, errorText(s.error)), Glyph.INFO, bad, live) {
            if (!host.busy) KaonButton(fetchLabel(R.string.ui_upd_try_again), again)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        PackState.NotPublished -> AddonCard(stringResource(texts.notPublished, name), Glyph.INFO, calm, live) {
            if (!host.busy) KaonTonalButton(fetchLabel(R.string.ui_translate_check_again), again)
            KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        is PackState.Ready -> {
            // kept from an earlier Kaon in an older release's version (it is used as it is): the newer one, on a tap only
            val error = s.error
            val update = when {
                s.update <= 0 -> ""
                error != null -> "\n" + stringResource(R.string.ui_pack_update_failed, packParts(s.missing), errorText(error))
                s.notPublished -> "\n" + stringResource(R.string.ui_pack_update_not_published, packParts(s.missing))
                else -> "\n" + stringResource(R.string.ui_pack_update, packParts(s.missing), mbText(s.update))
            }
            AddonCard(stringResource(texts.ready, name, mbText(s.bytes)) + update, Glyph.CHECK, calm, Modifier) {
                if (s.update > 0 && !host.busy) {
                    val label = when {
                        error != null -> R.string.ui_upd_try_again
                        s.notPublished -> R.string.ui_translate_check_again
                        else -> R.string.ui_pack_download
                    }
                    KaonTextButton(if (label == R.string.ui_pack_download) stringResource(label) else fetchLabel(label), onGet)
                }
                KaonTextButton(stringResource(R.string.ui_pack_delete), onDelete)
            }
        }
        else -> AddonCard(
            stringResource(texts.offer, name, mbText(pack.downloadBytes), mbText(pack.diskBytes)), Glyph.UPDATE, calm, Modifier,
        ) {
            if (!host.busy) KaonTonalButton(stringResource(R.string.ui_pack_download), onGet)
        }
    }
}

@Composable
private fun PredictionConfirmDialog(pack: PackRow, texts: PackTexts, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(texts.getTitle, packName(pack.id))) },
        text = { Text(stringResource(texts.getBody, mbText(pack.downloadBytes), mbText(pack.diskBytes)) + whereToGet(pack.releaseFiles)) },
        confirmButton = { KaonTextButton(stringResource(R.string.ui_pack_get_yes), onYes) },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), onNo) },
    )
}

@Composable
private fun PredictionDeleteDialog(pack: PackRow, texts: PackTexts, onYes: () -> Unit, onNo: () -> Unit) {
    val bytes = (pack.state as? PackState.Ready)?.bytes ?: pack.diskBytes
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(texts.deleteTitle, packName(pack.id))) },
        text = { Text(stringResource(texts.deleteBody, mbText(bytes))) },
        confirmButton = { KaonTextButton(stringResource(R.string.ui_pack_delete), onYes) },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), onNo) },
    )
}
