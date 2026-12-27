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
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.state.WritingHelpState

/**
 * The card of an optional download in its [state] (writing help, the sticker pack): [text] says it, the colours and the buttons
 * follow the state. Missing: Download ([onDownload], which asks first) when [canDownload]; downloading: the progress and Cancel;
 * on the phone: Delete ([onDelete], which asks first); not published yet (said calmly, as a fact, not as a fault; checked
 * again only on a tap) and failed: [get] again or Dismiss. [extra]: more buttons of the download after Download (when
 * [canDownload]) and after Delete, such as writing help's choice of model.
 */
@Composable
internal fun PackStateCard(
    state: WritingHelpState,
    text: String,
    glyph: Glyph,
    canDownload: Boolean,
    onDownload: () -> Unit,
    get: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (state) {
        WritingHelpState.Missing ->
            AddonCard(text, glyph, calm, Modifier) {
                if (canDownload) {
                    KaonTonalButton(stringResource(R.string.ui_writing_download), onDownload)
                    extra()
                }
            }
        is WritingHelpState.Downloading ->
            AddonCard(
                text, Glyph.UPDATE, colors.secondaryContainer to colors.onSecondaryContainer, live,
                below = { LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth()) },
            ) { KaonTonalButton(stringResource(R.string.ui_writing_cancel), onCancel) }
        is WritingHelpState.Ready ->
            AddonCard(text, Glyph.CHECK, colors.tertiaryContainer to colors.onTertiaryContainer, Modifier) {
                KaonTonalButton(stringResource(R.string.ui_writing_delete), onDelete)
                extra()
            }
        WritingHelpState.NotPublished ->
            AddonCard(text, Glyph.INFO, calm, live) {
                KaonTonalButton(fetchLabel(R.string.ui_writing_check_again), get)
                KaonTextButton(stringResource(R.string.ui_upd_dismiss), onDismiss)
            }
        is WritingHelpState.Failed ->
            AddonCard(text, Glyph.INFO, colors.errorContainer to colors.onErrorContainer, live) {
                KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                KaonTonalButton(stringResource(R.string.ui_upd_dismiss), onDismiss)
            }
    }
}

/**
 * A question before something is downloaded or deleted: [yes] closes it and does [onYes]; Cancel (or a tap outside) closes it
 * and does [onCancel].
 */
@Composable
internal fun ConfirmDialog(title: String, text: String, yes: String, onYes: () -> Unit, onCancel: () -> Unit = {}, onDismiss: () -> Unit) {
    val cancel = {
        onDismiss()
        onCancel()
    }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            KaonTextButton(yes, {
                onDismiss()
                onYes()
            })
        },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), cancel) },
    )
}
