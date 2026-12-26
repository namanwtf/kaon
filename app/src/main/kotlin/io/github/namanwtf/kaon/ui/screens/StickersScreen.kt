package io.github.namanwtf.kaon.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.stickers.StickerImport
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.LocalLoadContext
import io.github.namanwtf.kaon.ui.state.StickersHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings, Stickers (docs/STICKERS.md): the *Stickers* switch, the optional sticker pack (Download after a prompt that names
 * its size and source, Delete once it is on the phone) and the user's own stickers, added from Android's photo picker (which
 * needs no permission: Kaon sees only the pictures picked) and removed with a tap. Nothing goes online by itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StickersScreen(model: PrefsModel, host: StickersHost, onBack: () -> Unit) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<File?>(null) }
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val fetch = rememberFetch()
    val get = { fetch(host::download) }
    // Android's photo picker: no storage permission, only the pictures the user picks come back
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PICK_AT_ONCE)) { uris ->
        if (uris.isNotEmpty()) host.addOwn(uris)
    }
    val pick = {
        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Unit
    }

    SettingsScaffold(title = stringResource(R.string.ui_stickers_title), onBack = onBack) {
        BodyNote(stringResource(R.string.ui_stickers_intro))
        PrefSwitchRow(model, R.string.ui_stickers_switch, KaonPrefs::stickers, summary = R.string.ui_stickers_switch_summary)

        val packTitle = stringResource(R.string.ui_stickers_section_pack)
        SectionTitle(packTitle, Modifier.settingAnchor(packTitle))
        when (val s = host.state) {
            WritingHelpState.Missing ->
                AddonCard(stringResource(R.string.ui_stickers_missing, host.packCount, mbText(host.packBytes)), Glyph.LAYERS, calm, Modifier) {
                    if (host.packBytes > 0) KaonTonalButton(stringResource(R.string.ui_writing_download), { confirmDownload = true })
                }
            is WritingHelpState.Downloading ->
                AddonCard(
                    downloadingText(stringResource(R.string.ui_stickers_pack), s.file, s.done, s.total),
                    Glyph.UPDATE, primary, live,
                    below = { LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) },
                ) { KaonTonalButton(stringResource(R.string.ui_writing_cancel), host::cancel) }
            is WritingHelpState.Ready ->
                AddonCard(stringResource(R.string.ui_stickers_stored, mbText(s.bytes)), Glyph.CHECK, good, Modifier) {
                    KaonTonalButton(stringResource(R.string.ui_writing_delete), { confirmDelete = true })
                }
            WritingHelpState.NotPublished ->
                AddonCard(stringResource(R.string.ui_stickers_not_published), Glyph.INFO, calm, live) {
                    KaonTonalButton(fetchLabel(R.string.ui_writing_check_again), get)
                    KaonTextButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
            is WritingHelpState.Failed ->
                AddonCard(stringResource(R.string.ui_stickers_failed, errorText(s.error)), Glyph.INFO, bad, live) {
                    KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                    KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
        }

        val ownTitle = stringResource(R.string.ui_stickers_section_own)
        SectionTitle(ownTitle, Modifier.settingAnchor(ownTitle))
        val own = host.own
        val full = own.size >= StickerImport.MAX_OWN
        AddonCard(
            when {
                host.adding -> stringResource(R.string.ui_stickers_adding)
                own.isEmpty() -> stringResource(R.string.ui_stickers_own_empty)
                else -> pluralStringResource(R.plurals.ui_stickers_own_count, own.size, own.size, StickerImport.MAX_OWN)
            },
            Glyph.PALETTE, calm, live,
        ) {
            if (!host.adding && !full) KaonTonalButton(stringResource(R.string.ui_stickers_add), pick)
        }
        host.added?.let { r ->
            val parts = ArrayList<String>()
            if (r.added > 0) parts += pluralStringResource(R.plurals.ui_stickers_added, r.added, r.added)
            if (r.unreadable > 0) parts += pluralStringResource(R.plurals.ui_stickers_unreadable, r.unreadable, r.unreadable)
            if (r.full > 0) parts += stringResource(R.string.ui_stickers_full, StickerImport.MAX_OWN)
            if (parts.isNotEmpty()) BodyNote(parts.joinToString(" "), live)
        }
        if (own.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                own.forEachIndexed { i, f -> OwnSticker(host, f, i + 1, own.size) { removing = f } }
            }
        }
        BodyNote(stringResource(R.string.ui_stickers_note))
    }

    if (confirmDownload) {
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text(stringResource(R.string.ui_stickers_confirm_title)) },
            text = { Text(stringResource(R.string.ui_stickers_confirm_body, host.packCount, mbText(host.packBytes)) + whereToGet(host.releaseFiles)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_writing_confirm_yes), {
                    confirmDownload = false
                    get()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), { confirmDownload = false }) },
        )
    }
    if (confirmDelete) {
        val bytes = (host.state as? WritingHelpState.Ready)?.bytes ?: host.packBytes
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.ui_stickers_delete_title)) },
            text = { Text(stringResource(R.string.ui_stickers_delete_body, mbText(bytes))) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_writing_delete_yes), {
                    confirmDelete = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), { confirmDelete = false }) },
        )
    }
    removing?.let { f ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.ui_stickers_remove_title)) },
            text = { Text(stringResource(R.string.ui_stickers_remove_body)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_stickers_remove_yes), {
                    removing = null
                    host.removeOwn(f)
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), { removing = null }) },
        )
    }
}

/** One of the user's stickers: its picture (decoded off the main thread, small), a tap offers to remove it. */
@Composable
private fun OwnSticker(host: StickersHost, file: File, n: Int, of: Int, onRemove: () -> Unit) {
    val px = with(LocalDensity.current) { THUMB.roundToPx() }
    val load = LocalLoadContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, file, px) { value = withContext(load) { host.thumbnail(file, px) } }
    val label = stringResource(R.string.ui_stickers_own_item, n, of)
    val remove = stringResource(R.string.ui_stickers_remove_yes)
    Box(
        Modifier
            .size(THUMB)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(role = Role.Button, onClickLabel = remove, onClick = onRemove)
            .semantics {
                contentDescription = label
                role = Role.Button
                onClick(remove) { onRemove(); true }
            },
    ) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(THUMB).padding(6.dp)) }
    }
}

private val THUMB = 72.dp
private const val PICK_AT_ONCE = 20
