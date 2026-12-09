package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.shortcuts.OwnWord
import io.github.namanwtf.kaon.shortcuts.OwnWords
import io.github.namanwtf.kaon.shortcuts.TextShortcut
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.Reveal
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** At most this many rows of each list are drawn at once (the page is one scrolling column); the search field finds the rest. */
internal const val OWN_SHOWN = 200

/** From this many entries on, the screen offers a search field. */
internal const val OWN_SEARCH_FROM = 12

/** The shortcuts and words that contain [query] (any case, in the shortcut, its text or the word); [query] is trimmed. */
internal fun filterOwn(all: OwnWords, query: String): Pair<List<TextShortcut>, List<OwnWord>> {
    val q = query.trim()
    if (q.isEmpty()) return all.shortcuts to all.words
    return all.shortcuts.filter { it.trigger.contains(q, ignoreCase = true) || it.expansion.contains(q, ignoreCase = true) } to
        all.words.filter { it.word.contains(q, ignoreCase = true) }
}

/** How a dictionary language reads in a list: "All languages", "English", "Hindi (Latin)". */
internal fun ownLanguageLabel(language: String, all: String, display: Locale = Locale.getDefault()): String {
    if (language == OwnWords.ALL_LANGUAGES) return all
    val name = Locale.forLanguageTag(language).getDisplayName(display)
    return if (name.isBlank() || name == language) language else name.replaceFirstChar { it.titlecase(display) }
}

/** The languages an entry can be for: every language, then the languages of the layouts in use (and [also], if not one of them). */
internal fun ownLanguages(layouts: List<String>, also: String = OwnWords.ALL_LANGUAGES): List<String> {
    val list = ArrayList<String>()
    list += OwnWords.ALL_LANGUAGES
    for (l in layouts) {
        val lang = KdicDictionaries.languageOf(l)
        if (lang !in list) list += lang
    }
    if (also !in list) list += also
    return list
}

/** The message for a [OwnWords.Problem]. */
private fun problemText(p: OwnWords.Problem): Int = when (p) {
    OwnWords.Problem.NO_TRIGGER -> R.string.ui_own_problem_no_trigger
    OwnWords.Problem.BAD_TRIGGER -> R.string.ui_own_problem_bad_trigger
    OwnWords.Problem.NO_EXPANSION -> R.string.ui_own_problem_no_expansion
    OwnWords.Problem.BAD_EXPANSION -> R.string.ui_own_problem_bad_expansion
    OwnWords.Problem.SECRET -> R.string.ui_own_problem_secret
    OwnWords.Problem.NO_WORD -> R.string.ui_own_problem_no_word
    OwnWords.Problem.BAD_WORD -> R.string.ui_own_problem_bad_word
    OwnWords.Problem.DUPLICATE -> R.string.ui_own_problem_duplicate
    OwnWords.Problem.FULL, OwnWords.Problem.BAD_LANGUAGE -> R.string.ui_own_problem_full
}

/** Problems that are only "not typed yet": the Save button waits, but nothing is shown in red. */
private val NOT_YET = setOf(OwnWords.Problem.NO_TRIGGER, OwnWords.Problem.NO_EXPANSION, OwnWords.Problem.NO_WORD)

private class OwnMessage(val res: Int, val arg: String = "")

/** What the editor is editing: nothing, a shortcut or a word. Saved by name, so that it survives a recreation. */
private const val EDIT_NONE = ""
private const val EDIT_SHORTCUT = "s"
private const val EDIT_WORD = "w"

/**
 * Settings > Typing > Your words and shortcuts: the switches of the text shortcuts, the shortcuts ("omw" for "On my way!") and
 * the words the user added by hand, each with its language, each editable (tap it) and removable (after a question that names
 * it), and a button to delete them all. Kept in the sealed file of [io.github.namanwtf.kaon.shortcuts.OwnWordsStore], read and
 * written off the main thread. The editor and the open question survive the activity being recreated (fold, unfold, rotation);
 * the search text does not.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnWordsScreen(model: PrefsModel, actions: LearnedDataActions, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var own by remember { mutableStateOf<OwnWords?>(null) }
    var failed by remember { mutableStateOf(false) }
    // the file is there but can never be read: only "Delete all" helps
    var unreadable by remember { mutableStateOf(false) }
    // a save in flight (the editor stays open until it is written), and one that failed (said in the editor)
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<OwnMessage?>(null) }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    // the editor: what it edits, its fields, and the entry it replaces (an empty original: a new one)
    var edit by rememberSaveable { mutableStateOf(EDIT_NONE) }
    var fieldA by rememberSaveable { mutableStateOf("") }
    var fieldB by rememberSaveable { mutableStateOf("") }
    var fieldLanguage by rememberSaveable { mutableStateOf(OwnWords.ALL_LANGUAGES) }
    var origA by rememberSaveable { mutableStateOf("") }
    var origB by rememberSaveable { mutableStateOf("") }
    var origLanguage by rememberSaveable { mutableStateOf(OwnWords.ALL_LANGUAGES) }
    // counts the editors opened: a save closes only the editor it was made in, not one opened while it was written
    var editorSerial by rememberSaveable { mutableStateOf(0) }
    // the entry the user is being asked to remove (EDIT_NONE: none)
    var ask by rememberSaveable { mutableStateOf(EDIT_NONE) }
    var askA by rememberSaveable { mutableStateOf("") }
    var askB by rememberSaveable { mutableStateOf("") }
    var askLanguage by rememberSaveable { mutableStateOf("") }

    val load = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current
    fun reload() {
        scope.launch {
            val (read, bad) = withContext(load) {
                val r = runCatching { actions.ownWords() }.getOrNull()
                r to (r == null && actions.ownWordsUnreadable())
            }
            failed = read == null
            unreadable = bad
            own = read ?: OwnWords.EMPTY
        }
    }
    LaunchedEffect(actions) { reload() }
    LaunchedEffect(message) {
        if (message != null) {
            delay(LEARNED_MESSAGE_MS)
            message = null
        }
    }
    fun change(done: OwnMessage, block: (OwnWords) -> OwnWords, after: (Boolean) -> Unit = {}) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { actions.changeOwnWords(block) }.getOrElse { DataActionResult.Failed } }
            val ok = r is DataActionResult.Done
            message = if (ok) done else OwnMessage(R.string.ui_own_failed)
            after(ok)
            reload()
        }
    }
    fun openEditor(kind: String, a: String = "", b: String = "", language: String = OwnWords.ALL_LANGUAGES, original: Boolean = false) {
        edit = kind
        editorSerial++
        saving = false
        saveFailed = false
        fieldA = a
        fieldB = b
        fieldLanguage = language
        origA = if (original) a else ""
        origB = if (original) b else ""
        origLanguage = language
    }

    val layouts = model.read { enabledLayouts }
    val all = own
    val total = all?.let { it.shortcuts.size + it.words.size } ?: 0
    val (shortcuts, words) = remember(all, query) { all?.let { filterOwn(it, query) } ?: (emptyList<TextShortcut>() to emptyList()) }
    val allLabel = stringResource(R.string.ui_own_all_languages)
    // the language is shown when it is not "all", or when the user types in more than one language
    val manyLanguages = ownLanguages(layouts).size > 2

    // the editor (open in place of the row it edits, or of the Add row): what it would break, and how to save it
    val editingShortcut = edit == EDIT_SHORTCUT
    val replacingS = if (editingShortcut && origA.isNotEmpty()) TextShortcut(origA, origB, origLanguage) else null
    val replacingW = if (edit == EDIT_WORD && origA.isNotEmpty()) OwnWord(origA, origLanguage) else null
    val problem = when {
        all == null || edit == EDIT_NONE -> null
        editingShortcut -> all.checkShortcut(TextShortcut(fieldA, fieldB, fieldLanguage), replacingS)
        else -> all.checkWord(OwnWord(fieldA, fieldLanguage), replacingW)
    }
    val closeEditor = {
        edit = EDIT_NONE
        editorSerial++
        saving = false
        saveFailed = false
    }
    // the editor stays open, with what was typed, until the change is written; a failure is said in it
    val save = {
        val name = fieldA.trim()
        val block: (OwnWords) -> OwnWords = if (editingShortcut) {
            val sc = TextShortcut(fieldA, fieldB, fieldLanguage)
            val replacing = replacingS
            { it.withShortcut(sc, replacing) }
        } else {
            val w = OwnWord(fieldA, fieldLanguage)
            val replacing = replacingW
            { it.withWord(w, replacing) }
        }
        saving = true
        saveFailed = false
        val serial = editorSerial
        change(OwnMessage(R.string.ui_own_saved, name), block) { ok ->
            if (serial == editorSerial) {
                saving = false
                if (ok) {
                    edit = EDIT_NONE
                } else {
                    saveFailed = true
                    message = null // said in the editor, where the user is looking
                }
            }
        }
    }
    val editor: @Composable () -> Unit = {
        OwnEditor(
            shortcut = editingShortcut,
            adding = origA.isEmpty(),
            a = fieldA,
            b = fieldB,
            language = fieldLanguage,
            languages = ownLanguages(layouts, also = fieldLanguage),
            allLabel = allLabel,
            problem = problem,
            saving = saving,
            saveFailed = saveFailed,
            onA = { fieldA = it.take(if (editingShortcut) OwnWords.MAX_TRIGGER + 8 else 64) },
            onB = { fieldB = it.take(OwnWords.MAX_EXPANSION + 1) },
            onLanguage = { fieldLanguage = it },
            onCancel = closeEditor,
            onSave = save,
        )
    }

    SettingsScaffold(stringResource(R.string.ui_own_title), onBack) {
        BodyNote(stringResource(R.string.ui_own_intro))
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_text_shortcuts, KaonPrefs::textShortcuts, summary = R.string.ui_text_shortcuts_summary)
            Reveal(model.read { textShortcuts }) {
                RowDivider()
                PrefSwitchRow(model, R.string.ui_shortcuts_on_space, KaonPrefs::shortcutsOnSpace, summary = R.string.ui_shortcuts_on_space_summary)
            }
        }
        if (total >= OWN_SEARCH_FROM) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.ui_own_search)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
        }
        when {
            all == null -> BodyNote(stringResource(R.string.ui_own_loading), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            unreadable -> BodyNote(stringResource(R.string.ui_own_unreadable))
            failed -> BodyNote(stringResource(R.string.ui_own_unavailable))
            query.isNotBlank() && shortcuts.isEmpty() && words.isEmpty() -> BodyNote(stringResource(R.string.ui_own_no_match))
        }
        SectionTitle(stringResource(R.string.ui_own_section_shortcuts))
        SettingsGroup {
            for ((i, s) in shortcuts.take(OWN_SHOWN).withIndex()) {
                if (i > 0) RowDivider()
                if (editingShortcut && origA == s.trigger && origLanguage == s.language) {
                    editor()
                    continue
                }
                OwnRow(
                    title = s.trigger,
                    detail = s.expansion,
                    language = if (s.language != OwnWords.ALL_LANGUAGES || manyLanguages) ownLanguageLabel(s.language, allLabel) else null,
                    onEdit = { openEditor(EDIT_SHORTCUT, s.trigger, s.expansion, s.language, original = true) },
                    onRemove = { ask = EDIT_SHORTCUT; askA = s.trigger; askB = s.expansion; askLanguage = s.language },
                )
            }
            if (all != null && !failed && all.shortcuts.isEmpty()) {
                Text(
                    stringResource(R.string.ui_own_none_shortcuts),
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (shortcuts.isNotEmpty() || (all != null && all.shortcuts.isEmpty())) RowDivider()
            if (editingShortcut && origA.isEmpty()) editor() else ActionRow(
                title = stringResource(R.string.ui_own_add_shortcut),
                summary = stringResource(R.string.ui_own_add_shortcut_summary),
                onClick = { openEditor(EDIT_SHORTCUT) },
                enabled = all != null && !failed,
            )
        }
        if (shortcuts.size > OWN_SHOWN) BodyNote(stringResource(R.string.ui_own_shown, OWN_SHOWN))
        SectionTitle(stringResource(R.string.ui_own_section_words))
        SettingsGroup {
            for ((i, w) in words.take(OWN_SHOWN).withIndex()) {
                if (i > 0) RowDivider()
                if (edit == EDIT_WORD && origA == w.word && origLanguage == w.language) {
                    editor()
                    continue
                }
                OwnRow(
                    title = w.word,
                    detail = null,
                    language = if (w.language != OwnWords.ALL_LANGUAGES || manyLanguages) ownLanguageLabel(w.language, allLabel) else null,
                    onEdit = { openEditor(EDIT_WORD, w.word, "", w.language, original = true) },
                    onRemove = { ask = EDIT_WORD; askA = w.word; askB = ""; askLanguage = w.language },
                )
            }
            if (all != null && !failed && all.words.isEmpty()) {
                Text(
                    stringResource(R.string.ui_own_none_words),
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (words.isNotEmpty() || (all != null && all.words.isEmpty())) RowDivider()
            if (edit == EDIT_WORD && origA.isEmpty()) editor() else ActionRow(
                title = stringResource(R.string.ui_own_add_word),
                summary = stringResource(R.string.ui_own_add_word_summary),
                onClick = { openEditor(EDIT_WORD) },
                enabled = all != null && !failed,
            )
        }
        if (words.size > OWN_SHOWN) BodyNote(stringResource(R.string.ui_own_shown, OWN_SHOWN))
        AnimatedVisibility(message != null) {
            Callout(
                text = message?.let { if (it.arg.isEmpty()) stringResource(it.res) else stringResource(it.res, it.arg) }.orEmpty(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }
        BodyNote(stringResource(R.string.ui_own_privacy))
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.ui_own_delete_all),
                summary = stringResource(R.string.ui_own_delete_all_summary),
                onClick = { confirmAll = true },
                destructive = true,
                // also when the file cannot be read: deleting it is the way out
                enabled = total > 0 || failed,
            )
        }
    }

    if (ask != EDIT_NONE) {
        val shortcut = ask == EDIT_SHORTCUT
        val close = { ask = EDIT_NONE }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.ui_own_remove_title, askA)) },
            text = { Text(stringResource(R.string.ui_own_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    val s = TextShortcut(askA, askB, askLanguage)
                    val w = OwnWord(askA, askLanguage)
                    change(OwnMessage(R.string.ui_own_removed, askA), { if (shortcut) it.withoutShortcut(s) else it.withoutWord(w) })
                    close()
                }) { Text(stringResource(R.string.ui_learned_remove)) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.ui_own_delete_all_title)) },
            text = { Text(stringResource(if (failed) R.string.ui_own_delete_all_body_unread else R.string.ui_own_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { actions.clearOwnWords() }.getOrElse { DataActionResult.Failed } }
                        message = OwnMessage(if (r is DataActionResult.Done) R.string.ui_own_cleared else R.string.ui_own_failed)
                        query = ""
                        reload()
                    }
                }) { Text(stringResource(R.string.ui_own_delete_all_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

/**
 * The editor of a shortcut or a word, in place of its row (or of the Add row): the shortcut and its text (or the word), the
 * language when there is a choice to make, what may not be added said under the field it concerns, and Cancel and Save. Nothing
 * is said in red before something is typed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnEditor(
    shortcut: Boolean,
    adding: Boolean,
    a: String,
    b: String,
    language: String,
    languages: List<String>,
    allLabel: String,
    problem: OwnWords.Problem?,
    saving: Boolean,
    saveFailed: Boolean,
    onA: (String) -> Unit,
    onB: (String) -> Unit,
    onLanguage: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val shown = problem?.takeIf { it !in NOT_YET }
    val onSecond = shown == OwnWords.Problem.NO_EXPANSION || shown == OwnWords.Problem.BAD_EXPANSION || shown == OwnWords.Problem.SECRET
    val onFirst = shown != null && !onSecond
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(
                when {
                    shortcut && adding -> R.string.ui_own_add_shortcut
                    shortcut -> R.string.ui_own_edit_shortcut
                    adding -> R.string.ui_own_add_word
                    else -> R.string.ui_own_edit_word
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            value = a,
            onValueChange = onA,
            modifier = Modifier.fillMaxWidth().focusRequester(first),
            singleLine = true,
            label = { Text(stringResource(if (shortcut) R.string.ui_own_field_trigger else R.string.ui_own_field_word)) },
            isError = onFirst,
            supportingText = if (onFirst) ({ Text(stringResource(problemText(shown!!))) }) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = if (shortcut) ImeAction.Next else ImeAction.Done),
        )
        if (shortcut) {
            OutlinedTextField(
                value = b,
                onValueChange = onB,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 5,
                label = { Text(stringResource(R.string.ui_own_field_expansion)) },
                isError = onSecond,
                supportingText = if (onSecond) ({ Text(stringResource(problemText(shown!!))) }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        }
        // one language in use and the entry for all of them: no choice to make, nothing shown
        if (languages.size > 2 || language != OwnWords.ALL_LANGUAGES) {
            Text(stringResource(R.string.ui_own_language), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in languages) {
                    FilterChip(selected = l == language, onClick = { onLanguage(l) }, label = { Text(ownLanguageLabel(l, allLabel)) })
                }
            }
        }
        if (saveFailed) {
            Text(
                stringResource(R.string.ui_own_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.ui_cancel)) }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSave, enabled = problem == null && !saving) { Text(stringResource(R.string.ui_own_save)) }
        }
    }
}

/** One shortcut (its text under it) or word, with its language when that matters: tap to edit, and its Remove button. */
@Composable
private fun OwnRow(title: String, detail: String?, language: String?, onEdit: () -> Unit, onRemove: () -> Unit) {
    val editLabel = stringResource(R.string.ui_own_edit_description, title)
    val removeLabel = stringResource(R.string.ui_own_remove_description, title)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = editLabel, onClick = onEdit)
            .heightIn(min = 56.dp)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (language != null) {
                Text(language, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = removeLabel }) {
            Text(stringResource(R.string.ui_learned_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}
