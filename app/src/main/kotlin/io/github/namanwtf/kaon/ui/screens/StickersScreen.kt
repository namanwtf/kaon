package io.github.namanwtf.kaon.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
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
import io.github.namanwtf.kaon.keyboard.stickers.StickerText
import io.github.namanwtf.kaon.keyboard.stickers.StickerText.Pack
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Glyph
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
    val t = stringArrayResource(R.array.sticker_texts)
    val p = stringArrayResource(R.array.sticker_pack_texts)
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<File?>(null) }
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val fetch = rememberFetch()
    val get = { fetch(host::download) }
    // Android's photo picker: no storage permission, only the pictures the user picks come back
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PICK_AT_ONCE)) { uris ->
        if (uris.isNotEmpty()) host.addOwn(uris)
    }
    val remove = stringResource(R.string.ui_learned_remove)

    SettingsScaffold(title = stringResource(R.string.stickers), onBack = onBack) {
        BodyNote(p[Pack.INTRO])
        PrefSwitchRow(model, R.string.ui_stickers_switch, KaonPrefs::stickers, summary = R.string.ui_stickers_switch_summary)

        val packTitle = stringResource(R.string.ui_stickers_pack)
        SectionTitle(packTitle, Modifier.settingAnchor(packTitle))
        val s = host.state
        val text = when (s) {
            WritingHelpState.Missing -> p.stickerLine(Pack.MISSING, host.packCount, mbText(host.packBytes))
            is WritingHelpState.Downloading -> downloadingText(packTitle, s.file, s.done, s.total)
            is WritingHelpState.Ready -> t.stickerLine(StickerText.STORED, mbText(s.bytes))
            WritingHelpState.NotPublished -> t[StickerText.NOT_PUBLISHED]
            is WritingHelpState.Failed -> p.stickerLine(Pack.FAILED, errorText(s.error))
        }
        PackStateCard(s, text, Glyph.LAYERS, host.packBytes > 0, { confirmDownload = true }, get, host::cancel, { confirmDelete = true }, host::dismiss)

        val ownTitle = stringResource(R.string.ui_stickers_own)
        SectionTitle(ownTitle, Modifier.settingAnchor(ownTitle))
        val own = host.own
        AddonCard(
            when {
                host.adding -> t[StickerText.ADDING]
                own.isEmpty() -> stringResource(R.string.ui_stickers_own_summary)
                else -> pluralStringResource(R.plurals.ui_stickers_own_count, own.size, own.size, StickerImport.MAX_OWN)
            },
            Glyph.PALETTE, MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface, live,
        ) {
            if (!host.adding && own.size < StickerImport.MAX_OWN) {
                KaonTonalButton(t[StickerText.ADD], { runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } })
            }
        }
        host.added?.let { r ->
            val parts = ArrayList<String>()
            if (r.added > 0) parts += pluralStringResource(R.plurals.ui_stickers_added, r.added, r.added)
            if (r.unreadable > 0) parts += pluralStringResource(R.plurals.ui_stickers_unreadable, r.unreadable, r.unreadable)
            if (r.full > 0) parts += t.stickerLine(StickerText.FULL, StickerImport.MAX_OWN)
            if (parts.isNotEmpty()) BodyNote(parts.joinToString(" "), live)
        }
        if (own.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                own.forEachIndexed { i, f -> OwnSticker(host, f, t.stickerLine(StickerText.OWN_ITEM, i + 1, own.size), remove) { removing = f } }
            }
        }
        BodyNote(t[StickerText.NOTE])
    }

    if (confirmDownload) {
        ConfirmDialog(
            p[Pack.CONFIRM_TITLE], p.stickerLine(Pack.CONFIRM_BODY, host.packCount, mbText(host.packBytes)) + whereToGet(host.releaseFiles),
            stringResource(R.string.ui_writing_confirm_yes), get,
        ) { confirmDownload = false }
    }
    if (confirmDelete) {
        val bytes = (host.state as? WritingHelpState.Ready)?.bytes ?: host.packBytes
        ConfirmDialog(t[StickerText.DELETE_TITLE], t.stickerLine(StickerText.DELETE_BODY, mbText(bytes)), stringResource(R.string.ui_writing_delete_yes), host::remove) {
            confirmDelete = false
        }
    }
    removing?.let { f ->
        ConfirmDialog(t[StickerText.REMOVE_TITLE], t[StickerText.REMOVE_BODY], remove, { host.removeOwn(f) }) { removing = null }
    }
}

/** One of the user's stickers: its picture (decoded off the main thread, small), a tap offers to remove it. */
@Composable
private fun OwnSticker(host: StickersHost, file: File, label: String, remove: String, onRemove: () -> Unit) {
    val px = with(LocalDensity.current) { THUMB.roundToPx() }
    val load = LocalLoadContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, file, px) { value = withContext(load) { host.thumbnail(file, px) } }
    Box(
        Modifier
            .size(THUMB)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // the picture drawn straight on the canvas, inset by 6 dp: no image composable for one bitmap
            .drawBehind {
                val b = bitmap ?: return@drawBehind
                val inset = 6.dp.toPx()
                drawIntoCanvas { it.nativeCanvas.drawBitmap(b, null, android.graphics.RectF(inset, inset, size.width - inset, size.height - inset), null) }
            }
            .clickable(role = Role.Button, onClickLabel = remove, onClick = onRemove)
            .semantics {
                contentDescription = label
                role = Role.Button
                onClick(remove) { onRemove(); true }
            },
    )
}

private fun Array<String>.stickerLine(index: Int, vararg args: Any): String = StickerText.format(this[index], args)

private val THUMB = 72.dp
private const val PICK_AT_ONCE = 20
