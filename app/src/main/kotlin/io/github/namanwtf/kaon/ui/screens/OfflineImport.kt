package io.github.namanwtf.kaon.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.EditionPreview
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.updates.ImportedFiles

/**
 * This is the offline edition (docs/UPDATES.md, "The offline edition"): no internet permission; its "downloads" import files the
 * user picked. [Edition.OFFLINE] of the build; tests provide true to see that edition's screens.
 */
val LocalOfflineEdition = staticCompositionLocalOf { Edition.OFFLINE }

/**
 * Whether these screens are the offline edition's: [Edition.OFFLINE], or in debug and QA builds what [LocalOfflineEdition]
 * says (tests). In a release build both are constants, so the other edition's branches are removed from the APK.
 */
@Composable
@ReadOnlyComposable
internal fun offlineEdition(): Boolean = Edition.OFFLINE || (EditionPreview.ALLOWED && LocalOfflineEdition.current)

/**
 * What a Download button runs. The standard edition: the action itself, at once (exactly as before). The offline edition:
 * Android's file picker first (any number of files, no permission needed); once files were picked they are handed to
 * [ImportedFiles] and the action runs, and the download it starts is served from them, each file checked against its pin.
 * Picking nothing runs nothing.
 */
@Composable
internal fun rememberFetch(): (() -> Unit) -> Unit {
    if (!offlineEdition()) return remember { { action -> action() } }
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val then = pending
        pending = null
        if (uris.isNotEmpty()) {
            ImportedFiles.add(context.applicationContext.contentResolver, uris)
            then?.invoke()
        }
    }
    return remember(picker) {
        { action ->
            pending = action
            // the files have no common type (.bin, .gz, .so): every file can be picked, only the pins decide
            if (runCatching { picker.launch(arrayOf("*/*")) }.isFailure) pending = null
        }
    }
}

/**
 * The offline edition's note in a download's confirmation: which files to get, from which Kaon release on GitHub, and what
 * happens to them. Empty in the standard edition.
 */
@Composable
internal fun whereToGet(files: List<ReleaseFile>): String {
    if (!offlineEdition() || files.isEmpty()) return ""
    val parts = ArrayList<String>()
    for ((release, group) in files.groupBy { it.release }) {
        val also = group.mapNotNull { it.alsoIn }.distinct()
        parts += stringResource(R.string.ui_offline_from_release, release) +
            (if (also.isNotEmpty()) " " + stringResource(R.string.ui_offline_also_in, also.joinToString()) else "") +
            group.joinToString("") { "\n• " + it.name }
    }
    return "\n\n" + stringResource(R.string.ui_offline_where) + "\n\n" + parts.joinToString("\n\n") + "\n\n" + stringResource(R.string.ui_offline_how)
}

/** The label of a Download button: "Import files" in the offline edition. */
@Composable
internal fun fetchLabel(standard: Int): String =
    stringResource(if (offlineEdition()) R.string.ui_offline_import else standard)
