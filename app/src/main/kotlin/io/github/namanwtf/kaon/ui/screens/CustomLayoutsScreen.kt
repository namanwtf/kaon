package io.github.namanwtf.kaon.ui.screens

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardListener
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutCompiler
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore
import io.github.namanwtf.kaon.keyboard.custom.DraftKey
import io.github.namanwtf.kaon.keyboard.custom.DraftKind
import io.github.namanwtf.kaon.keyboard.custom.DraftTokens
import io.github.namanwtf.kaon.keyboard.custom.LayoutDraft
import io.github.namanwtf.kaon.keyboard.custom.LayoutFile
import io.github.namanwtf.kaon.keyboard.custom.LayoutLimits
import io.github.namanwtf.kaon.keyboard.custom.LayoutProblem
import io.github.namanwtf.kaon.keyboard.custom.LayoutRules
import io.github.namanwtf.kaon.keyboard.custom.UserLayouts
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.LocalLoadContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A layout being edited: [id] null for a new one; [original] is what it was when the editor opened (to ask before leaving). */
internal class Editing(val id: String?, val draft: LayoutDraft, val original: LayoutDraft) {
    fun with(next: LayoutDraft) = Editing(id, next, original)
}

/** A message under the buttons: a string with its arguments. */
private class Note(val text: Int, val args: List<Any> = emptyList())

/**
 * Settings, Languages, Your own layouts (docs/MULTILANGUAGE.md, "Your own layouts"): the user's layouts with Edit, Share, Save to
 * a file and Delete; New layout (a copy of any built-in layout) and Import a layout file. The editor opens on this screen. Files
 * are read and written off the main thread; nothing is sent anywhere unless the user taps Share and picks an app.
 */
@Composable
fun CustomLayoutsScreen(model: PrefsModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val load = LocalLoadContext.current
    val store = remember { CustomLayoutStore.of(context) }
    val builtIn = remember { LayoutRepository(AssetLayoutSource(context.assets)) }
    val bases = remember { builtIn.languages() }
    val baseIds = remember(bases) { bases.map { it.first }.toSet() }
    val baseNames = remember(bases) { bases.toMap() }

    var reloads by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf<List<Pair<String, LayoutDraft>>>(emptyList()) }
    LaunchedEffect(reloads) { saved = withContext(load) { runCatching { store?.list() }.getOrNull().orEmpty() } }
    var editing by rememberSaveable(stateSaver = EditingSaver) { mutableStateOf<Editing?>(null) }
    var note by remember { mutableStateOf<Note?>(null) }
    var pickBase by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var exportText by rememberSaveable { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = exportText
        exportText = null
        if (uri != null && text != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)); true } ?: false }.getOrDefault(false)
            }
            note = Note(if (ok) R.string.ui_cl_file_saved else R.string.ui_cl_file_failed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { readLayoutFile(context, uri, baseIds) }
            when (result) {
                null -> note = Note(R.string.ui_cl_import_failed)
                is LayoutFile.Result.Read -> {
                    note = Note(R.string.ui_cl_imported)
                    editing = Editing(null, result.draft, result.draft)
                }
                is LayoutFile.Result.Refused -> note = refusedNote(result)
            }
        }
    }

    fun share(draft: LayoutDraft) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, draft.name)
            .putExtra(Intent.EXTRA_TEXT, LayoutFile.write(draft))
        runCatching { context.startActivity(Intent.createChooser(send, resources.getString(R.string.ui_cl_share_title))) }
    }

    val current = editing
    if (current != null) {
        val base = remember(current.draft.base) { builtIn.getOrNull(current.draft.base)?.takeIf { it.isLetterPage } }
        if (base == null) {
            editing = null
            return
        }
        LayoutEditor(
            model = model,
            editing = current,
            base = base,
            onChange = { editing = current.with(it) },
            onSave = {
                val draft = current.draft.renamed(current.draft.name.trim())
                scope.launch {
                    val id = withContext(Dispatchers.IO) { runCatching { store?.save(draft, current.id) }.getOrNull() }
                    note = when {
                        id == null && current.id == null && saved.size >= LayoutLimits.MAX_LAYOUTS -> Note(R.string.ui_cl_too_many, listOf(LayoutLimits.MAX_LAYOUTS))
                        id == null -> Note(R.string.ui_cl_save_failed)
                        id in model.prefs.enabledLayouts -> Note(R.string.ui_cl_saved_in_use)
                        else -> Note(R.string.ui_cl_saved)
                    }
                    if (id != null) {
                        editing = null
                        reloads++
                    }
                }
            },
            onClose = { editing = null },
        )
        return
    }

    SettingsScaffold(stringResource(R.string.ui_cl_title), onBack) {
        BodyNote(stringResource(R.string.ui_cl_intro))
        SectionTitle(stringResource(R.string.ui_cl_yours))
        if (saved.isEmpty()) {
            BodyNote(stringResource(R.string.ui_cl_none))
        } else {
            val enabled = model.read { enabledLayouts }
            SettingsGroup {
                saved.forEachIndexed { index, (id, draft) ->
                    if (index > 0) RowDivider()
                    SavedLayoutRow(
                        name = draft.name,
                        madeFrom = baseNames[draft.base] ?: draft.base,
                        inUse = id in enabled,
                        onEdit = { editing = Editing(id, draft, draft) },
                        onShare = { share(draft) },
                        onSaveFile = {
                            exportText = LayoutFile.write(draft)
                            runCatching { exportLauncher.launch(fileName(draft.name)) }
                        },
                        onDelete = { confirmDelete = id },
                    )
                }
            }
        }
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.ui_cl_new),
                summary = stringResource(R.string.ui_cl_new_summary),
                onClick = {
                    if (saved.size >= LayoutLimits.MAX_LAYOUTS) {
                        note = Note(R.string.ui_cl_too_many, listOf(LayoutLimits.MAX_LAYOUTS))
                    } else {
                        pickBase = true
                    }
                },
            )
            RowDivider()
            ActionRow(
                title = stringResource(R.string.ui_cl_import),
                summary = stringResource(R.string.ui_cl_import_summary),
                // any type: a file sent by mail or chat often loses its type on the way
                onClick = { runCatching { importLauncher.launch(arrayOf("text/plain", "*/*")) } },
            )
        }
        note?.let { n ->
            BodyNote(stringResource(n.text, *n.args.toTypedArray()), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }

    if (pickBase) {
        AlertDialog(
            onDismissRequest = { pickBase = false },
            title = { Text(stringResource(R.string.ui_cl_pick_base)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    for ((id, name) in bases) {
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    pickBase = false
                                    val text = AssetLayoutSource(context.assets).read(id) ?: return@clickable
                                    val names = saved.map { it.second.name }.toSet()
                                    val name = newName(
                                        SpaceBarText.languageOf(name), names,
                                        { lang -> resources.getString(R.string.ui_cl_default_name, lang) },
                                        { lang, n -> resources.getString(R.string.ui_cl_default_name_n, lang, n) },
                                    )
                                    val draft = runCatching { LayoutDraft.copyOf(id, text, name) }.getOrNull() ?: return@clickable
                                    note = null
                                    editing = Editing(null, draft, draft)
                                }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickBase = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    confirmDelete?.let { id ->
        val draft = saved.firstOrNull { it.first == id }?.second
        if (draft == null) {
            confirmDelete = null
        } else {
            AlertDialog(
                onDismissRequest = { confirmDelete = null },
                title = { Text(stringResource(R.string.ui_cl_delete_title, draft.name)) },
                text = { Text(stringResource(R.string.ui_cl_delete_body, baseNames[draft.base] ?: draft.base)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = null
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { UserLayouts.delete(context, model.prefs, id) } }
                            reloads++
                        }
                    }) { Text(stringResource(R.string.ui_cl_delete)) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.ui_cancel)) } },
            )
        }
    }
}

/** "English (Custom)", or "English (Custom 2)" and on when that name is taken ([single] and [numbered] make the names). */
internal fun newName(language: String, taken: Set<String>, single: (String) -> String, numbered: (String, Int) -> String): String {
    val first = single(language)
    if (first !in taken) return first
    for (n in 2..LayoutLimits.MAX_LAYOUTS + 1) {
        val name = numbered(language, n)
        if (name !in taken) return name
    }
    return first
}

/** A file name for a layout: its name without characters file systems refuse, and [LayoutFile.EXTENSION]. */
internal fun fileName(name: String): String {
    val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(LayoutLimits.MAX_NAME_LENGTH)
    return (clean.ifEmpty { "layout" }) + LayoutFile.EXTENSION
}

private fun readLayoutFile(context: android.content.Context, uri: Uri, bases: Set<String>): LayoutFile.Result? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { LayoutFile.read(it) { id -> id in bases } }
}.getOrNull()

private fun refusedNote(r: LayoutFile.Result.Refused): Note = when (r.reason) {
    LayoutFile.Reason.TOO_BIG -> Note(R.string.ui_cl_import_too_big)
    LayoutFile.Reason.NOT_TEXT -> Note(R.string.ui_cl_import_not_text)
    LayoutFile.Reason.NOT_A_LAYOUT -> Note(R.string.ui_cl_import_not_layout)
    LayoutFile.Reason.NEWER_VERSION -> Note(R.string.ui_cl_import_newer)
    LayoutFile.Reason.BAD_HEADER -> Note(R.string.ui_cl_import_header)
    LayoutFile.Reason.UNKNOWN_BASE -> Note(R.string.ui_cl_import_base, listOf(r.detail.take(40)))
    LayoutFile.Reason.TOO_MANY_ROWS -> Note(R.string.ui_cl_import_rows, listOf(LayoutLimits.MAX_ROWS))
    LayoutFile.Reason.BAD_KEY -> Note(R.string.ui_cl_import_key, listOf(r.line))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedLayoutRow(
    name: String,
    madeFrom: String,
    inUse: Boolean,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onSaveFile: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.ui_cl_made_from, madeFrom), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (inUse) Text(stringResource(R.string.ui_cl_in_use), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        FlowRow {
            KaonTextButton(stringResource(R.string.ui_cl_edit), onEdit)
            KaonTextButton(stringResource(R.string.ui_cl_share), onShare)
            KaonTextButton(stringResource(R.string.ui_cl_save_file), onSaveFile)
            KaonTextButton(stringResource(R.string.ui_cl_delete), onDelete)
        }
    }
}

// ---- the editor ----

@Composable
private fun LayoutEditor(
    model: PrefsModel,
    editing: Editing,
    base: KeyboardLayout,
    onChange: (LayoutDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val draft = editing.draft
    val problems = remember(draft) { LayoutRules.validate(draft, base) }
    val preview = remember(draft) { CustomLayoutCompiler.parse(editing.id ?: PREVIEW_ID, draft, base) }
    val lastGood = remember { mutableStateOf<KeyboardLayout?>(null) }
    SideEffect { if (preview != null) lastGood.value = preview }
    var selRow by rememberSaveable { mutableIntStateOf(-1) }
    var selKey by rememberSaveable { mutableIntStateOf(-1) }
    val selected = if (selRow in draft.rows.indices && selKey in draft.rows[selRow].indices) selRow to selKey else null
    var askDiscard by remember { mutableStateOf(false) }
    val changed = editing.id == null || draft != editing.original
    val leave: () -> Unit = {
        if (changed) {
            askDiscard = true
        } else {
            onClose()
        }
    }
    BackHandler(onBack = leave)

    fun select(r: Int, k: Int) {
        selRow = r
        selKey = k
    }

    SettingsScaffold(
        stringResource(if (editing.id == null) R.string.ui_cl_editor_new else R.string.ui_cl_editor_edit),
        onBack = leave,
        pinned = {
            (preview ?: lastGood.value)?.let { layout ->
                LayoutPreview(model, layout) { key -> if (preview != null) positionOf(layout, key)?.let { (r, k) -> select(r, k) } }
            }
        },
    ) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { onChange(draft.renamed(it.replace('\n', ' '))) },
            label = { Text(stringResource(R.string.ui_cl_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        SettingsGroup {
            val hasNumbers = draft.hasNumberRow(base.digits)
            SwitchRow(
                title = stringResource(R.string.ui_cl_number_row),
                summary = stringResource(R.string.ui_cl_number_row_summary),
                checked = hasNumbers,
                enabled = hasNumbers || draft.rows.size < LayoutLimits.MAX_ROWS,
                onCheckedChange = { on ->
                    onChange(if (on) draft.withNumberRow(base.digits) else draft.withoutNumberRow(base.digits))
                    select(-1, -1)
                },
            )
        }
        BodyNote(stringResource(R.string.ui_cl_editor_tap_hint))
        draft.rows.forEachIndexed { r, row ->
            RowEditor(
                index = r,
                row = row,
                selected = selected?.takeIf { it.first == r }?.second,
                onSelect = { k -> select(r, k) },
                onAdd = {
                    onChange(draft.insertKey(r, row.size, DraftKey.character("")))
                    select(r, row.size)
                },
                onRemoveRow = if (row.none { it.kind.isSpecial } && draft.rows.size > 1) {
                    {
                        onChange(draft.removeRow(r))
                        select(-1, -1)
                    }
                } else {
                    null
                },
            )
        }
        if (draft.rows.size < LayoutLimits.MAX_ROWS) {
            KaonTextButton(stringResource(R.string.ui_cl_add_row), {
                val at = (draft.rows.size - 2).coerceAtLeast(-1) // above the row of the space bar
                onChange(draft.insertRow(at, DraftKey.character("")))
                select(at + 1, 0)
            })
        }
        selected?.let { (r, k) ->
            KeyEditor(
                row = r,
                index = k,
                key = draft.rows[r][k],
                rowFull = draft.rows[r].count { it.kind != DraftKind.GAP } >= LayoutLimits.MAX_KEYS_PER_ROW,
                onChange = { onChange(draft.withKey(r, k, it)) },
                onMove = { delta ->
                    onChange(draft.moveKey(r, k, delta))
                    select(r, (k + delta).coerceIn(0, draft.rows[r].size - 1))
                },
                onRemove = {
                    onChange(draft.removeKey(r, k))
                    select(-1, -1)
                },
                onAddAfter = { key ->
                    onChange(draft.insertKey(r, k + 1, key))
                    select(r, k + 1)
                },
            )
        }
        if (problems.isNotEmpty()) {
            val lines = problems.distinct().take(6).map { problemText(it) }
            Callout(
                stringResource(R.string.ui_cl_problems) + "\n" + lines.joinToString("\n") { "• $it" },
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            KaonTextButton(stringResource(R.string.ui_cancel), leave)
            // a layout with a problem is never saved
            KaonButton(stringResource(R.string.ui_cl_save), onSave, enabled = problems.isEmpty())
        }
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.ui_cl_discard_title)) },
            text = { Text(stringResource(R.string.ui_cl_discard_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.ui_cl_discard_yes)) }
            },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

private const val PREVIEW_ID = "preview"

/** Where [key] (a key of [layout], as the view reports it) is in the rows: the draft has the same rows, gaps included. */
internal fun positionOf(layout: KeyboardLayout, key: KeyDef): Pair<Int, Int>? {
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d === key) return r to k
    // a special key reported without its object: the first of its kind
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d.type == key.type && key.type != KeyType.LETTER && key.type != KeyType.TEXT) return r to k
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d.type == key.type && d.text == key.text) return r to k
    return null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowEditor(
    index: Int,
    row: List<DraftKey>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRemoveRow: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ui_cl_row, index + 1), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEachIndexed { k, key ->
                KeyChip(chipLabel(key), keyDescription(key), selected = selected == k) { onSelect(k) }
            }
            if (row.count { it.kind != DraftKind.GAP } < LayoutLimits.MAX_KEYS_PER_ROW) {
                KeyChip("+", stringResource(R.string.ui_cl_add_key, index + 1), selected = false, onClick = onAdd)
            }
        }
        if (onRemoveRow != null) KaonTextButton(stringResource(R.string.ui_cl_remove_row, index + 1), onRemoveRow)
    }
}

@Composable
private fun KeyChip(label: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .widthIn(min = 40.dp)
            .heightIn(min = 48.dp)
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh, shape)
            .border(if (selected) 2.dp else 0.dp, if (selected) scheme.primary else scheme.surfaceContainerHigh, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                this.selected = selected
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (selected) scheme.onPrimaryContainer else scheme.onSurface)
    }
}

private fun chipLabel(key: DraftKey): String = when (key.kind) {
    DraftKind.CHARACTER -> when {
        key.main.isEmpty() -> "?"
        DraftTokens.isMark(key.main.codePointAt(0)) -> "\u25CC" + key.main
        else -> key.main
    }
    DraftKind.GAP -> "·"
    DraftKind.SHIFT -> "⇧"
    DraftKind.DELETE -> "⌫"
    DraftKind.ENTER -> "⏎"
    DraftKind.SPACE -> "␣"
    DraftKind.LANGUAGE -> "◍"
    DraftKind.COMMA -> key.main.ifEmpty { "," }
    DraftKind.PERIOD -> key.main.ifEmpty { "." }
    DraftKind.SYMBOLS -> "?123"
}

@Composable
private fun keyDescription(key: DraftKey): String = when (key.kind) {
    DraftKind.CHARACTER -> key.main.ifEmpty { stringResource(R.string.ui_cl_key_empty) }
    DraftKind.GAP -> stringResource(R.string.ui_cl_key_gap)
    DraftKind.SHIFT -> stringResource(R.string.ui_cl_key_shift)
    DraftKind.DELETE -> stringResource(R.string.ui_cl_key_delete)
    DraftKind.ENTER -> stringResource(R.string.ui_cl_key_enter)
    DraftKind.SPACE -> stringResource(R.string.ui_cl_key_space)
    DraftKind.LANGUAGE -> stringResource(R.string.ui_cl_key_language)
    DraftKind.COMMA -> stringResource(R.string.ui_cl_key_comma)
    DraftKind.PERIOD -> stringResource(R.string.ui_cl_key_period)
    DraftKind.SYMBOLS -> stringResource(R.string.ui_cl_key_symbols)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyEditor(
    row: Int,
    index: Int,
    key: DraftKey,
    rowFull: Boolean,
    onChange: (DraftKey) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onAddAfter: (DraftKey) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.ui_cl_key_title, index + 1, row + 1) + " · " + keyDescription(key),
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
        )
        // the fields keep what is typed while the key is selected (a half-typed list is not tidied under the cursor)
        if (key.kind == DraftKind.CHARACTER) {
            var main by remember(row, index) { mutableStateOf(key.main) }
            OutlinedTextField(
                value = main,
                onValueChange = {
                    main = it
                    onChange(key.copy(main = it.trim()))
                },
                label = { Text(stringResource(R.string.ui_cl_character)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            var shifted by remember(row, index) { mutableStateOf(key.shifted.orEmpty()) }
            OutlinedTextField(
                value = shifted,
                onValueChange = {
                    shifted = it
                    onChange(key.copy(shifted = it.trim().ifEmpty { null }))
                },
                label = { Text(stringResource(R.string.ui_cl_shifted)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (key.kind == DraftKind.CHARACTER || key.kind == DraftKind.COMMA || key.kind == DraftKind.PERIOD) {
            var popups by remember(row, index) { mutableStateOf(key.popups.joinToString(" ")) }
            OutlinedTextField(
                value = popups,
                onValueChange = {
                    popups = it
                    onChange(key.copy(popups = it.split(Regex("\\s+")).filter { p -> p.isNotEmpty() }))
                },
                label = { Text(stringResource(R.string.ui_cl_popups)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (key.kind.isSpecial) BodyNote(stringResource(R.string.ui_cl_special_note))
        val (min, max) = when (key.kind) {
            DraftKind.CHARACTER -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_CHARACTER_WIDTH
            DraftKind.GAP -> 0.25f to LayoutLimits.MAX_GAP
            else -> LayoutLimits.MIN_WIDTH to LayoutLimits.MAX_SPECIAL_WIDTH
        }
        val width = key.effectiveWidth
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_cl_width_value, DraftTokens.number(width)), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            KaonTextButton(stringResource(R.string.ui_cl_narrower), { onChange(key.copy(width = widthStep(width, -WIDTH_STEP, min, max))) })
            KaonTextButton(stringResource(R.string.ui_cl_wider), { onChange(key.copy(width = widthStep(width, WIDTH_STEP, min, max))) })
        }
        FlowRow {
            KaonTextButton(stringResource(R.string.ui_cl_move_left), { onMove(-1) })
            KaonTextButton(stringResource(R.string.ui_cl_move_right), { onMove(1) })
            if (!key.kind.isSpecial) KaonTextButton(stringResource(R.string.ui_cl_remove_key), onRemove)
            if (!rowFull) {
                KaonTextButton(stringResource(R.string.ui_cl_add_after), { onAddAfter(DraftKey.character("")) })
                KaonTextButton(stringResource(R.string.ui_cl_add_gap_after), { onAddAfter(DraftKey(DraftKind.GAP, width = 0.5f)) })
            }
        }
    }
}

private const val WIDTH_STEP = 0.25f

/** [width] moved by [delta] to the next multiple of the step, inside [min]..[max]. */
internal fun widthStep(width: Float, delta: Float, min: Float, max: Float): Float {
    val at = width / WIDTH_STEP
    val next = if (delta > 0) (Math.floor(at + 1e-3) + 1).toFloat() * WIDTH_STEP else (Math.ceil(at - 1e-3) - 1).toFloat() * WIDTH_STEP
    return next.coerceIn(min, max)
}

@Composable
private fun problemText(p: LayoutProblem): String {
    val key = p.key + 1
    val row = p.row + 1
    return when (p.kind) {
        LayoutProblem.Kind.UNKNOWN_BASE -> stringResource(R.string.ui_cl_p_base)
        LayoutProblem.Kind.NAME_EMPTY -> stringResource(R.string.ui_cl_p_name_empty)
        LayoutProblem.Kind.NAME_TOO_LONG -> stringResource(R.string.ui_cl_p_name_long, LayoutLimits.MAX_NAME_LENGTH)
        LayoutProblem.Kind.NAME_CHARACTERS -> stringResource(R.string.ui_cl_p_name_chars)
        LayoutProblem.Kind.NO_ROWS -> stringResource(R.string.ui_cl_p_no_rows)
        LayoutProblem.Kind.TOO_MANY_ROWS -> stringResource(R.string.ui_cl_p_rows, LayoutLimits.MAX_ROWS)
        LayoutProblem.Kind.EMPTY_ROW -> stringResource(R.string.ui_cl_p_empty_row, row)
        LayoutProblem.Kind.TOO_MANY_KEYS_IN_ROW -> stringResource(R.string.ui_cl_p_row_keys, row, LayoutLimits.MAX_KEYS_PER_ROW)
        LayoutProblem.Kind.TOO_MANY_KEYS -> stringResource(R.string.ui_cl_p_keys, LayoutLimits.MAX_KEYS)
        LayoutProblem.Kind.ROW_TOO_WIDE -> stringResource(R.string.ui_cl_p_row_wide, row)
        LayoutProblem.Kind.WIDTH -> stringResource(R.string.ui_cl_p_width, key, row)
        LayoutProblem.Kind.EMPTY_KEY -> stringResource(R.string.ui_cl_p_empty_key, key, row)
        LayoutProblem.Kind.CHARACTER -> stringResource(R.string.ui_cl_p_character, key, row)
        LayoutProblem.Kind.SHIFTED -> stringResource(R.string.ui_cl_p_shifted, key, row)
        LayoutProblem.Kind.POPUP_COUNT -> stringResource(R.string.ui_cl_p_popup_count, key, row, LayoutLimits.MAX_POPUPS)
        LayoutProblem.Kind.POPUP -> stringResource(R.string.ui_cl_p_popup, key, row)
        LayoutProblem.Kind.MISSING_KEY -> stringResource(R.string.ui_cl_p_missing, kindName(p.what))
        LayoutProblem.Kind.DUPLICATE_KEY -> stringResource(R.string.ui_cl_p_duplicate_key, kindName(p.what))
        LayoutProblem.Kind.DUPLICATE_LETTER -> stringResource(R.string.ui_cl_p_duplicate_letter, key, row)
        LayoutProblem.Kind.NO_LETTERS -> stringResource(R.string.ui_cl_p_no_letters)
        LayoutProblem.Kind.DOES_NOT_PARSE -> stringResource(R.string.ui_cl_p_parse)
    }
}

@Composable
private fun kindName(kind: DraftKind?): String = if (kind == null) "" else keyDescription(DraftKey(kind))

/**
 * The real keyboard view drawing the layout being edited, with the user's theme and key size, as Settings' keyboard preview
 * does. It types nothing: a tap on a key reports which key it was, so that the editor selects it.
 */
@Composable
private fun LayoutPreview(model: PrefsModel, layout: KeyboardLayout, onKey: (KeyDef) -> Unit) {
    val context = LocalContext.current
    val description = stringResource(R.string.ui_cl_editor_preview)
    val tapped = androidx.compose.runtime.rememberUpdatedState(onKey)
    val shown = androidx.compose.runtime.rememberUpdatedState(layout)
    val drawn = remember { arrayOfNulls<KeyboardLayout>(1) }
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(20.dp))
            .semantics { contentDescription = description }
            .padding(start = 6.dp, end = 6.dp, top = 24.dp, bottom = 8.dp),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { ctx ->
                KeyboardView(ctx).also { kv ->
                    kv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    kv.listener = object : KeyboardListener {
                        fun pick(type: KeyType) {
                            shown.value.keys.firstOrNull { it.type == type }?.let { tapped.value(it) }
                        }
                        override fun onText(text: String, key: KeyDef, fromPopup: Boolean) = tapped.value(key)
                        override fun onDelete(repeatCount: Int) { if (repeatCount == 0) pick(KeyType.DELETE) }
                        override fun onSpace() = pick(KeyType.SPACE)
                        override fun onEnter() = pick(KeyType.ENTER)
                        override fun onLayerSwitch(target: LayerKind) = pick(KeyType.LAYER_SWITCH)
                        override fun onLanguageSwitch() = pick(KeyType.LANGUAGE_SWITCH)
                        override fun onLanguagePicker() {}
                        override fun onShiftChanged(state: ShiftState) = pick(KeyType.SHIFT)
                        override fun onOneHandedExit() {}
                    }
                }
            },
            update = { kv ->
                (kv.parent as? ViewGroup)?.apply {
                    clipChildren = false
                    clipToPadding = false
                }
                model.read {
                    kv.keyPreviewEnabled = keyPreview
                    kv.heightPercent = keyHeightPercent
                    kv.labelSizePercent = keyLabelSize
                    kv.digitHintsVisible = topRowNumberHints
                    val text = SpaceBarText.full(layout)
                    if (kv.spaceLabel != text.language) kv.setSpaceBar(text.language, "", "")
                    val before = drawn[0]
                    kv.setLayout(layout)
                    drawn[0] = layout
                    if (before == null || before.rows.size != layout.rows.size) kv.requestLayout()
                    kv.setTheme(SystemPalette.resolve(context, this), animate = false)
                }
            },
        )
    }
}

// ---- keeping a layout being edited across a rotation ----

private const val FIELD = '\u001F'
private const val ITEM = '\u001E'
private const val NONE = "\u0000"

private fun encodeKey(k: DraftKey): String =
    listOf(k.kind.name, k.main, k.shifted ?: NONE, k.popups.joinToString(ITEM.toString()), k.width?.toString() ?: NONE).joinToString(FIELD.toString())

private fun decodeKey(s: String): DraftKey? {
    val f = s.split(FIELD)
    if (f.size != 5) return null
    val kind = runCatching { DraftKind.valueOf(f[0]) }.getOrNull() ?: return null
    return DraftKey(kind, f[1], f[2].takeIf { it != NONE }, if (f[3].isEmpty()) emptyList() else f[3].split(ITEM), f[4].takeIf { it != NONE }?.toFloatOrNull())
}

private fun encodeDraft(d: LayoutDraft): ArrayList<String> =
    arrayListOf(d.name, d.base, d.rows.size.toString()).apply { for (row in d.rows) add(row.joinToString("\n") { encodeKey(it) }) }

private fun decodeDraft(l: List<String>): LayoutDraft? {
    if (l.size < 3) return null
    val n = l[2].toIntOrNull() ?: return null
    if (l.size != 3 + n) return null
    val rows = l.drop(3).map { r -> if (r.isEmpty()) emptyList() else r.split('\n').map { decodeKey(it) ?: return null } }
    return LayoutDraft(l[0], l[1], rows)
}

internal val EditingSaver: Saver<Editing?, Any> = Saver(
    save = { e ->
        e?.let { arrayListOf<Any>(it.id ?: "", encodeDraft(it.draft), encodeDraft(it.original)) }
    },
    restore = { v ->
        val l = v as? List<*> ?: return@Saver null
        val id = (l.getOrNull(0) as? String)?.takeIf { CustomLayoutIds.isCustom(it) }
        @Suppress("UNCHECKED_CAST")
        val draft = (l.getOrNull(1) as? List<String>)?.let { decodeDraft(it) } ?: return@Saver null
        @Suppress("UNCHECKED_CAST")
        val original = (l.getOrNull(2) as? List<String>)?.let { decodeDraft(it) } ?: draft
        Editing(id, draft, original)
    },
)
