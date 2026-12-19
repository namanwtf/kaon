package io.github.namanwtf.kaon.ui.screens

import android.content.Intent
import android.content.res.Resources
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
import androidx.compose.runtime.rememberUpdatedState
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
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.LocalLoadContext
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A layout being edited: [id] null for a new one; [original] is what it was when the editor opened (to ask before leaving). */
internal class Editing(val id: String?, val draft: LayoutDraft, val original: LayoutDraft) {
    fun with(next: LayoutDraft) = Editing(id, next, original)
}

/** A message under the buttons: a string and its arguments. */
private class Note(val text: Int, vararg val args: Any)

// what the buttons of a saved layout and of a key do
private const val EDIT = 0
private const val SHARE = 1
private const val SAVE_FILE = 2
private const val DELETE = 3
private const val NARROWER = 4
private const val WIDER = 5
private const val LEFT = 6
private const val RIGHT = 7
private const val REMOVE = 8
private const val ADD_KEY = 9
private const val ADD_GAP = 10

/**
 * Settings, Languages, Your own layouts (docs/MULTILANGUAGE.md, "Your own layouts"): the user's layouts with Edit, Share, Save to
 * a file and Delete; New layout (a copy of any built-in layout) and Import a layout file. The editor opens on this screen. The
 * built-in layouts and the files are read off the main thread; nothing is sent anywhere unless the user taps Share and picks an
 * app.
 */
@Composable
fun CustomLayoutsScreen(model: PrefsModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val load = LocalLoadContext.current
    val store = remember { CustomLayoutStore.of(context) }
    val assets = remember { AssetLayoutSource(context.assets) }

    var reloads by remember { mutableIntStateOf(0) }
    // the built-in language layouts by name (read once), and the user's own
    var bases by remember { mutableStateOf<List<KeyboardLayout>?>(null) }
    var saved by remember { mutableStateOf<List<Pair<String, LayoutDraft>>>(emptyList()) }
    LaunchedEffect(reloads) {
        val known = bases
        val (b, s) = withContext(load) {
            val b = known ?: runCatching { LayoutRepository(assets).let { r -> r.languages().map { r.get(it.first) } } }.getOrDefault(emptyList())
            b to runCatching { store?.list() }.getOrNull().orEmpty()
        }
        bases = b
        saved = s
    }
    var editing by rememberSaveable(stateSaver = EditingSaver) { mutableStateOf<Editing?>(null) }
    var note by remember { mutableStateOf<Note?>(null) }
    var pickBase by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var exportText by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = exportText
        exportText = null
        if (uri != null && text != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()); true } }.getOrNull() == true
            }
            note = Note(if (ok) R.string.ui_cl_file_saved else R.string.ui_cl_write_failed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { readLayoutFile(context, uri, bases.orEmpty().map { it.id }.toSet()) }
            if (result is LayoutFile.Result.Read) {
                note = null
                editing = Editing(null, result.draft, result.draft)
            } else {
                note = refusedNote(result as? LayoutFile.Result.Refused)
            }
        }
    }

    val current = editing
    if (current != null) {
        // still reading the built-in layouts (after a rotation): the editor comes once they are read
        val all = bases ?: return
        val base = all.firstOrNull { it.id == current.draft.base }
        if (base == null) {
            editing = null
            return
        }
        LayoutEditor(
            model = model,
            editing = current,
            base = base,
            saving = saving,
            onChange = { editing = current.with(it) },
            onSave = {
                if (!saving) {
                    // one save at a time: a second tap cannot make a second copy
                    saving = true
                    val draft = current.draft.renamed(current.draft.name.trim())
                    scope.launch {
                        val id = withContext(Dispatchers.IO) { runCatching { store?.save(draft, current.id) }.getOrNull() }
                        note = when {
                            id != null -> Note(R.string.ui_cl_saved)
                            current.id == null && saved.size >= LayoutLimits.MAX_LAYOUTS -> Note(R.string.ui_cl_too_many, LayoutLimits.MAX_LAYOUTS)
                            else -> Note(R.string.ui_cl_write_failed)
                        }
                        if (id != null) {
                            editing = null
                            reloads++
                        }
                        saving = false
                    }
                }
            },
            onClose = { editing = null },
        )
        return
    }

    val names = bases.orEmpty().associate { it.id to it.name }
    SettingsScaffold(stringResource(R.string.ui_cl_title), onBack) {
        BodyNote(stringResource(R.string.ui_cl_intro))
        if (saved.isNotEmpty()) {
            val enabled = model.read { enabledLayouts }
            SettingsGroup {
                saved.forEachIndexed { index, (id, draft) ->
                    if (index > 0) RowDivider()
                    SavedLayoutRow(draft.name, names[draft.base] ?: draft.base, id in enabled) { action ->
                        when (action) {
                            EDIT -> editing = Editing(id, draft, draft)
                            SHARE -> runCatching {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, draft.name)
                                    .putExtra(Intent.EXTRA_TEXT, LayoutFile.write(draft))
                                context.startActivity(Intent.createChooser(send, null))
                            }
                            SAVE_FILE -> {
                                exportText = LayoutFile.write(draft)
                                runCatching { exportLauncher.launch(fileName(draft.name)) }
                            }
                            else -> confirmDelete = id
                        }
                    }
                }
            }
        }
        SettingsGroup {
            ActionRow(stringResource(R.string.ui_cl_new), null, {
                if (saved.size >= LayoutLimits.MAX_LAYOUTS) note = Note(R.string.ui_cl_too_many, LayoutLimits.MAX_LAYOUTS) else pickBase = true
            })
            RowDivider()
            // any type: a file sent by mail or chat often loses its type on the way
            ActionRow(stringResource(R.string.ui_cl_import), null, { runCatching { importLauncher.launch(arrayOf("text/plain", "*/*")) } })
        }
        note?.let { n -> BodyNote(stringResource(n.text, *n.args), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }

    if (pickBase) {
        LayoutDialog(R.string.ui_cl_pick_base, onDismiss = { pickBase = false }, text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (b in bases.orEmpty()) {
                    Text(
                        b.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                pickBase = false
                                scope.launch {
                                    val text = withContext(Dispatchers.IO) { assets.read(b.id) } ?: return@launch
                                    val language = SpaceBarText.languageOf(b.name)
                                    val name = newName(language, saved.map { it.second.name }.toSet()) { res.getString(R.string.ui_cl_default_name, it) }
                                    val draft = runCatching { LayoutDraft.copyOf(b.id, text, name) }.getOrNull() ?: return@launch
                                    note = null
                                    editing = Editing(null, draft, draft)
                                }
                            }
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                    )
                }
            }
        })
    }

    confirmDelete?.let { id ->
        val draft = saved.firstOrNull { it.first == id }?.second
        if (draft == null) {
            confirmDelete = null
        } else {
            LayoutDialog(
                res.getString(R.string.ui_cl_delete_title, draft.name),
                body = res.getString(R.string.ui_cl_delete_body, names[draft.base] ?: draft.base),
                yes = R.string.key_delete,
                onDismiss = { confirmDelete = null },
            ) {
                confirmDelete = null
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { UserLayouts.delete(context, model.prefs, id) } }
                    reloads++
                }
            }
        }
    }
}

/** A dialog with a title, a text or [text], Cancel and (with [onYes]) a button [yes]. */
@Composable
private fun LayoutDialog(
    title: Any,
    body: String? = null,
    yes: Int = 0,
    onDismiss: () -> Unit,
    text: (@Composable () -> Unit)? = null,
    onYes: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (title is Int) stringResource(title) else title.toString()) },
        text = text ?: body?.let { { Text(it) } },
        confirmButton = { if (onYes != null) TextButton(onClick = onYes) { Text(stringResource(yes)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) } },
    )
}

/** "English (Custom)", or "English (Custom) 2" and on when that name is taken ([named] makes the first). */
internal fun newName(language: String, taken: Set<String>, named: (String) -> String): String {
    val first = named(language)
    return (sequenceOf(first) + (2..LayoutLimits.MAX_LAYOUTS + 1).asSequence().map { "$first $it" }).firstOrNull { it !in taken } ?: first
}

/** A file name for a layout: its name without characters file systems refuse, and [LayoutFile.EXTENSION]. */
internal fun fileName(name: String): String {
    val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(LayoutLimits.MAX_NAME_LENGTH)
    return clean.ifEmpty { "layout" } + LayoutFile.EXTENSION
}

private fun readLayoutFile(context: android.content.Context, uri: Uri, bases: Set<String>): LayoutFile.Result? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { LayoutFile.read(it) { id -> id in bases } }
}.getOrNull()

private fun refusedNote(r: LayoutFile.Result.Refused?): Note = when {
    r?.reason == LayoutFile.Reason.NEWER -> Note(R.string.ui_cl_import_newer)
    r?.reason == LayoutFile.Reason.BAD_LINE && r.line > 0 -> Note(R.string.ui_cl_import_line, r.line)
    else -> Note(R.string.ui_cl_import_failed)
}

/** A row of buttons, each telling [onAction] its action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(actions: List<Pair<Int, Int>>, onAction: (Int) -> Unit) {
    FlowRow {
        for ((label, action) in actions) KaonTextButton(stringResource(label), { onAction(action) })
    }
}

private val SAVED_ACTIONS = listOf(R.string.ui_cl_edit to EDIT, R.string.ui_cl_share to SHARE, R.string.ui_cl_save_file to SAVE_FILE, R.string.key_delete to DELETE)

@Composable
private fun SavedLayoutRow(name: String, madeFrom: String, inUse: Boolean, onAction: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.ui_cl_made_from, madeFrom), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (inUse) Text(stringResource(R.string.ui_cl_in_use), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Buttons(SAVED_ACTIONS, onAction)
    }
}

// ---- the editor ----

@Composable
private fun LayoutEditor(
    model: PrefsModel,
    editing: Editing,
    base: KeyboardLayout,
    saving: Boolean,
    onChange: (LayoutDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val res = LocalResources.current
    val draft = editing.draft
    val problems = remember(draft) { LayoutRules.validate(draft, base) }
    val preview = remember(draft) { CustomLayoutCompiler.parse(editing.id ?: PREVIEW_ID, draft, base) }
    val lastGood = remember { mutableStateOf<KeyboardLayout?>(null) }
    SideEffect { if (preview != null) lastGood.value = preview }
    var selRow by rememberSaveable { mutableIntStateOf(-1) }
    var selKey by rememberSaveable { mutableIntStateOf(-1) }
    val selected = if (selRow in draft.rows.indices && selKey in draft.rows[selRow].indices) selRow to selKey else null
    var askDiscard by remember { mutableStateOf(false) }
    val leave: () -> Unit = { if (editing.id == null || draft != editing.original) askDiscard = true else onClose() }
    BackHandler(onBack = leave)

    fun select(r: Int, k: Int) {
        selRow = r
        selKey = k
    }

    fun act(action: Int) {
        val (r, k) = selected ?: return
        val key = draft.rows[r][k]
        when (action) {
            NARROWER, WIDER -> {
                val (min, max) = LayoutRules.widthRange(key.kind)
                onChange(draft.withKey(r, k, key.copy(width = widthStep(key.effectiveWidth, if (action == WIDER) WIDTH_STEP else -WIDTH_STEP, min, max))))
            }
            LEFT, RIGHT -> {
                val d = if (action == RIGHT) 1 else -1
                onChange(draft.moveKey(r, k, d))
                select(r, (k + d).coerceIn(0, draft.rows[r].size - 1))
            }
            REMOVE -> {
                onChange(draft.removeKey(r, k))
                select(-1, -1)
            }
            else -> {
                onChange(draft.insertKey(r, k + 1, if (action == ADD_GAP) DraftKey(DraftKind.GAP, width = 0.5f) else DraftKey.character("")))
                select(r, k + 1)
            }
        }
    }

    SettingsScaffold(
        draft.name.ifBlank { res.getString(R.string.ui_cl_new) },
        onBack = leave,
        pinned = {
            (preview ?: lastGood.value)?.let { layout ->
                LayoutPreview(model, layout, SpaceBarText.languageOf(base.name)) { key -> if (preview != null) positionOf(layout, key)?.let { (r, k) -> select(r, k) } }
            }
        },
    ) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { onChange(draft.renamed(it.replace('\n', ' '))) },
            label = { Text(stringResource(R.string.ui_cl_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        SettingsGroup {
            val hasNumbers = draft.hasNumberRow(base.digits)
            SwitchRow(
                title = stringResource(R.string.ui_number_row),
                checked = hasNumbers,
                enabled = hasNumbers || draft.rows.size < LayoutLimits.MAX_ROWS,
                onCheckedChange = { on ->
                    onChange(if (on) draft.withNumberRow(base.digits) else draft.withoutNumberRow(base.digits))
                    select(-1, -1)
                },
            )
        }
        BodyNote(stringResource(R.string.ui_cl_tap_hint))
        draft.rows.forEachIndexed { r, row ->
            RowEditor(r, row, selected?.takeIf { it.first == r }?.second) { k ->
                when {
                    k >= 0 -> select(r, k)
                    k == ADD_TO_ROW -> {
                        onChange(draft.insertKey(r, row.size, DraftKey.character("")))
                        select(r, row.size)
                    }
                    else -> {
                        onChange(draft.removeRow(r))
                        select(-1, -1)
                    }
                }
            }
        }
        if (draft.rows.size < LayoutLimits.MAX_ROWS) {
            KaonTextButton(stringResource(R.string.ui_cl_add_row), {
                val at = (draft.rows.size - 2).coerceAtLeast(-1) // above the row of the space bar
                onChange(draft.insertRow(at, DraftKey.character("")))
                select(at + 1, 0)
            })
        }
        selected?.let { (r, k) ->
            KeyEditor(res, r, k, draft.rows[r][k], draft.rows[r].count { it.kind != DraftKind.GAP } >= LayoutLimits.MAX_KEYS_PER_ROW,
                onChange = { onChange(draft.withKey(r, k, it)) }, onAction = ::act)
        }
        if (problems.isNotEmpty()) {
            Callout(
                (listOf(res.getString(R.string.ui_cl_problems)) + problems.take(6).map { "• " + problemText(res, it) }).joinToString("\n"),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            KaonTextButton(stringResource(R.string.ui_cancel), leave)
            // a layout with a problem is never saved
            KaonButton(stringResource(R.string.ui_own_save), onSave, enabled = problems.isEmpty() && !saving)
        }
    }

    if (askDiscard) LayoutDialog(R.string.ui_cl_discard, yes = R.string.ui_cl_leave, onDismiss = { askDiscard = false }) {
        askDiscard = false
        onClose()
    }
}

private const val PREVIEW_ID = "preview"
private const val ADD_TO_ROW = -1
private const val REMOVE_ROW = -2

/** Where [key] (a key of [layout], as the view reports it) is in the rows: the draft has the same rows, gaps included. */
internal fun positionOf(layout: KeyboardLayout, key: KeyDef): Pair<Int, Int>? {
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d === key) return r to k
    // a special key reported without its object: the first of its kind
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d.type == key.type && key.type != KeyType.LETTER && key.type != KeyType.TEXT) return r to k
    for ((r, row) in layout.rows.withIndex()) for ((k, d) in row.keys.withIndex()) if (d.type == key.type && d.text == key.text) return r to k
    return null
}

/** A row's keys as buttons; [onTap] gets the key's index, [ADD_TO_ROW] or [REMOVE_ROW]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowEditor(index: Int, row: List<DraftKey>, selected: Int?, onTap: (Int) -> Unit) {
    val res = LocalResources.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ui_cl_row, index + 1), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEachIndexed { k, key -> KeyChip(chipLabel(key), keyName(res, key), selected == k) { onTap(k) } }
            if (row.count { it.kind != DraftKind.GAP } < LayoutLimits.MAX_KEYS_PER_ROW) {
                KeyChip("+", res.getString(R.string.ui_cl_add_key), false) { onTap(ADD_TO_ROW) }
            }
        }
        if (row.none { it.kind.isSpecial }) KaonTextButton(stringResource(R.string.ui_cl_remove_row, index + 1), { onTap(REMOVE_ROW) })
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

/** What each [DraftKind] is called (TalkBack, the key editor, problems), in the kinds' order. */
private val KIND_NAMES = intArrayOf(
    R.string.ui_cl_character, R.string.ui_cl_key_gap, R.string.key_shift, R.string.key_delete, R.string.key_enter,
    R.string.key_space, R.string.key_language, R.string.key_comma, R.string.key_period, R.string.key_symbols,
)

/** What the button of each [DraftKind] shows when it has no character of its own, in the kinds' order. */
private val KIND_LABELS = arrayOf("?", "·", "⇧", "⌫", "⏎", "␣", "◍", ",", ".", "?123")

/** The text on the button of a key: its character (a lone mark on a dotted circle), or the sign of its kind. */
private fun chipLabel(key: DraftKey): String = when {
    key.main.isEmpty() || key.kind.isSpecial && key.kind != DraftKind.COMMA && key.kind != DraftKind.PERIOD -> KIND_LABELS[key.kind.ordinal]
    DraftTokens.isMark(key.main.codePointAt(0)) -> "\u25CC" + key.main
    else -> key.main
}

/** What a key is called: its character, or the name of its kind. */
private fun keyName(res: Resources, key: DraftKey): String =
    if (key.kind == DraftKind.CHARACTER && key.main.isNotEmpty()) key.main else res.getString(KIND_NAMES[key.kind.ordinal])

/** What the user types is kept in its composed form (é as one character), as the keyboard types it. */
private fun composed(s: String): String = Normalizer.normalize(s.trim(), Normalizer.Form.NFC)

@Composable
private fun KeyEditor(res: Resources, row: Int, index: Int, key: DraftKey, rowFull: Boolean, onChange: (DraftKey) -> Unit, onAction: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(res.getString(R.string.ui_cl_key_title, index + 1, row + 1) + " · " + keyName(res, key), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        val at = row to index
        if (key.kind == DraftKind.CHARACTER) {
            KeyField(R.string.ui_cl_character, key.main, at) { onChange(key.copy(main = composed(it))) }
            KeyField(R.string.ui_cl_shifted, key.shifted.orEmpty(), at) { onChange(key.copy(shifted = composed(it).ifEmpty { null })) }
        }
        if (key.kind == DraftKind.CHARACTER || key.kind == DraftKind.COMMA || key.kind == DraftKind.PERIOD) {
            KeyField(R.string.ui_cl_popups, key.popups.joinToString(" "), at) { text ->
                onChange(key.copy(popups = text.split(' ', '\t').map { composed(it) }.filter { it.isNotEmpty() }))
            }
        }
        if (key.kind.isSpecial) BodyNote(stringResource(R.string.ui_cl_special_note))
        Text(res.getString(R.string.ui_cl_width, DraftTokens.number(key.effectiveWidth)), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
        Buttons(
            buildList {
                add(R.string.ui_cl_narrower to NARROWER)
                add(R.string.ui_cl_wider to WIDER)
                add(R.string.ui_cl_move_left to LEFT)
                add(R.string.ui_cl_move_right to RIGHT)
                if (!key.kind.isSpecial) add(R.string.ui_cl_remove_key to REMOVE)
                if (!rowFull) {
                    add(R.string.ui_cl_add_key to ADD_KEY)
                    add(R.string.ui_cl_add_gap to ADD_GAP)
                }
            },
            onAction,
        )
    }
}

/** A field of the key editor: keeps what is typed while the key is selected (a half-typed list is not tidied under the cursor). */
@Composable
private fun KeyField(label: Int, value: String, key: Any, onValue: (String) -> Unit) {
    var text by remember(key) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onValue(it)
        },
        label = { Text(stringResource(label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

private const val WIDTH_STEP = 0.25f

/** [width] moved by [delta] to the next multiple of the step, inside [min]..[max]. */
internal fun widthStep(width: Float, delta: Float, min: Float, max: Float): Float {
    val at = width / WIDTH_STEP
    val next = if (delta > 0) (Math.floor(at + 1e-3) + 1).toFloat() * WIDTH_STEP else (Math.ceil(at - 1e-3) - 1).toFloat() * WIDTH_STEP
    return next.coerceIn(min, max)
}

/** Why [p] keeps the layout from being saved, in one line. */
private fun problemText(res: Resources, p: LayoutProblem): String {
    val key = res.getString(R.string.ui_cl_key_title, p.key + 1, p.row + 1)
    return when (p.kind) {
        LayoutProblem.Kind.NAME -> res.getString(R.string.ui_cl_p_name, LayoutLimits.MAX_NAME_LENGTH)
        LayoutProblem.Kind.LAYOUT -> res.getString(R.string.ui_cl_p_layout, LayoutLimits.MAX_ROWS, LayoutLimits.MAX_KEYS)
        LayoutProblem.Kind.ROW -> res.getString(R.string.ui_cl_p_row, p.row + 1, LayoutLimits.MAX_KEYS_PER_ROW, LayoutLimits.MAX_ROW_WIDTH.toInt())
        LayoutProblem.Kind.KEY -> res.getString(R.string.ui_cl_p_key, key)
        LayoutProblem.Kind.DUPLICATE -> res.getString(R.string.ui_cl_p_duplicate, key)
        LayoutProblem.Kind.SPECIAL -> res.getString(R.string.ui_cl_p_special, res.getString(KIND_NAMES[(p.what ?: DraftKind.SPACE).ordinal]))
    }
}

/**
 * The real keyboard view drawing the layout being edited, with the user's theme and key size, as Settings' keyboard preview
 * does, and [language] on the space bar. It types nothing: a tap on a key reports which key it was, so that the editor selects it.
 */
@Composable
private fun LayoutPreview(model: PrefsModel, layout: KeyboardLayout, language: String, onKey: (KeyDef) -> Unit) {
    val context = LocalContext.current
    val description = stringResource(R.string.ui_cl_tap_hint)
    val tapped = rememberUpdatedState(onKey)
    val shown = rememberUpdatedState(layout)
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
                    if (kv.spaceLabel != language) kv.setSpaceBar(language, "", "")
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

/** Keeps a layout being edited across a rotation as its file text ([LayoutFile]); a draft that does not read back reopens as it was first. */
internal val EditingSaver: Saver<Editing?, Any> = Saver(
    save = { e -> e?.let { arrayListOf(it.id ?: "", LayoutFile.write(it.draft), LayoutFile.write(it.original)) } },
    restore = { v ->
        val l = v as? List<*>
        fun read(i: Int) = (l?.getOrNull(i) as? String)?.let { (LayoutFile.parse(it) { true } as? LayoutFile.Result.Read)?.draft }
        val original = read(2) ?: return@Saver null
        Editing((l?.getOrNull(0) as? String)?.takeIf { CustomLayoutIds.isCustom(it) }, read(1) ?: original, original)
    },
)
