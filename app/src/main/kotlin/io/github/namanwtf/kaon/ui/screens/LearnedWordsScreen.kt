package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** At most this many rows are drawn at once (the page is one scrolling column); the search field finds the rest. */
internal const val LEARNED_WORDS_SHOWN = 200

/** The words in [all] that contain [query] (any case), best match order is the list order; [query] is trimmed. */
internal fun filterLearned(all: List<LearnedWordItem>, query: String): List<LearnedWordItem> {
    val q = query.trim()
    return if (q.isEmpty()) all else all.filter { it.word.contains(q, ignoreCase = true) || it.undoneTo?.contains(q, ignoreCase = true) == true }
}

/** What the line under the list says: a string resource and, if it has a placeholder, the word it names. */
private class LearnedMessage(val res: Int, val arg: String = "")

/** How long the "Removed" message stays. */
internal const val LEARNED_MESSAGE_MS = 4_000L

/** The entry without a language, how the user reads it: "zorblax", or "teh \u2192 the" for an undone correction. */
internal fun LearnedWordItem.label(): String = if (undoneTo == null) word else "$word \u2192 $undoneTo"

/**
 * Settings > Privacy > See learned words: the words the keyboard has learned and the corrections the user undid, a search
 * field, a button to remove one entry (after a question that names it) and one to clear everything learned. The search text
 * and the open question survive the activity being recreated (fold, unfold, rotation); the list is read again from the
 * keyboard's own store, off the main thread, and says so while it is loading.
 */
@Composable
fun LearnedWordsScreen(actions: LearnedDataActions, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus: FocusManager = LocalFocusManager.current
    var words by remember { mutableStateOf<List<LearnedWordItem>?>(null) }
    var failedToLoad by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    // the entry the user is being asked about (empty word: none); three strings so that it survives a recreation
    var askWord by rememberSaveable { mutableStateOf("") }
    var askLanguage by rememberSaveable { mutableStateOf("") }
    var askUndoneTo by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<LearnedMessage?>(null) }

    fun reload() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { actions.learnedWords() }.getOrNull() }
            failedToLoad = list == null
            words = list ?: emptyList()
        }
    }
    LaunchedEffect(actions) { reload() }
    // the message goes away by itself
    LaunchedEffect(message) {
        if (message != null) {
            delay(LEARNED_MESSAGE_MS)
            message = null
        }
    }

    val all = words
    val matches = remember(all, query) { all?.let { filterLearned(it, query) }.orEmpty() }
    val languages = remember(all) { all?.map { it.language }?.distinct()?.size ?: 0 }

    SettingsScaffold(stringResource(R.string.ui_learned_title), onBack) {
        BodyNote(stringResource(R.string.ui_learned_intro))
        if (all != null && all.isNotEmpty()) {
            val undone = all.count { it.undoneTo != null }
            val learned = all.size - undone
            if (learned > 0) {
                BodyNote(
                    if (learned == 1) stringResource(R.string.ui_learned_count_one)
                    else stringResource(R.string.ui_learned_count, learned),
                )
            }
            if (undone > 0) {
                BodyNote(
                    if (undone == 1) stringResource(R.string.ui_learned_undone_count_one)
                    else stringResource(R.string.ui_learned_undone_count, undone),
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.ui_learned_search)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
        }
        when {
            all == null -> BodyNote(stringResource(R.string.ui_learned_loading), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            failedToLoad -> BodyNote(stringResource(R.string.ui_learned_unavailable))
            all.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_none))
            matches.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_no_match))
            else -> {
                SettingsGroup {
                    val shown = matches.take(LEARNED_WORDS_SHOWN)
                    for ((i, item) in shown.withIndex()) {
                        if (i > 0) RowDivider()
                        LearnedRow(item, showLanguage = languages > 1) {
                            askWord = item.word
                            askLanguage = item.language
                            askUndoneTo = item.undoneTo.orEmpty()
                        }
                    }
                }
                if (matches.size > LEARNED_WORDS_SHOWN) BodyNote(stringResource(R.string.ui_learned_shown, LEARNED_WORDS_SHOWN))
            }
        }
        AnimatedVisibility(message != null) {
            Callout(
                text = message?.let { if (it.arg.isEmpty()) stringResource(it.res) else stringResource(it.res, it.arg) }.orEmpty(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (all != null && all.isNotEmpty()) {
            SettingsGroup {
                ActionRow(
                    title = stringResource(R.string.ui_learned_delete_all),
                    summary = stringResource(R.string.ui_learned_delete_all_summary),
                    onClick = { confirmAll = true },
                    destructive = true,
                )
            }
        }
    }

    if (askWord.isNotEmpty()) {
        val item = LearnedWordItem(askWord, askLanguage, askUndoneTo.ifEmpty { null })
        AlertDialog(
            onDismissRequest = { askWord = "" },
            title = { Text(stringResource(R.string.ui_learned_remove_title, item.label())) },
            text = {
                Text(
                    stringResource(
                        if (item.undoneTo == null) R.string.ui_learned_remove_body else R.string.ui_learned_remove_undone_body,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askWord = ""
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { actions.forget(item) }.getOrElse { DataActionResult.Failed } }
                        message = LearnedMessage(
                            if (r is DataActionResult.Done) R.string.ui_learned_removed_named else R.string.ui_learned_remove_failed_named,
                            item.label(),
                        )
                        reload()
                    }
                }) { Text(stringResource(R.string.ui_learned_remove)) }
            },
            dismissButton = { TextButton(onClick = { askWord = "" }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.ui_learned_delete_all_title)) },
            text = { Text(stringResource(R.string.ui_learned_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { actions.clear() }.getOrElse { DataActionResult.Failed } }
                        message = LearnedMessage(if (r is DataActionResult.Done) R.string.ui_learned_cleared else R.string.ui_learned_clear_failed)
                        query = ""
                        reload()
                    }
                }) { Text(stringResource(R.string.ui_learned_delete_all_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

@Composable
private fun LearnedRow(item: LearnedWordItem, showLanguage: Boolean, onRemove: () -> Unit) {
    val description = stringResource(R.string.ui_learned_remove_description, item.label())
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (showLanguage) item.label() + "  ·  " + item.language else item.label(),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = description }) {
            Text(stringResource(R.string.ui_learned_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}
