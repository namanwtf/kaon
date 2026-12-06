package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** At most this many rows are drawn at once (the page is one scrolling column); the search field finds the rest. */
internal const val LEARNED_WORDS_SHOWN = 200

/** The words in [all] that contain [query] (any case), best match order is the list order; [query] is trimmed. */
internal fun filterLearned(all: List<LearnedWordItem>, query: String): List<LearnedWordItem> {
    val q = query.trim()
    return if (q.isEmpty()) all else all.filter { it.word.contains(q, ignoreCase = true) }
}

/**
 * Settings > Privacy > See learned words: the words the keyboard has learned, a search field, a button to remove one word and
 * one to delete all learned data. The search text and the confirmation survive the activity being recreated (fold, unfold,
 * rotation); the list is read again from the keyboard's own store, off the main thread.
 */
@Composable
fun LearnedWordsScreen(actions: LearnedDataActions, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf<List<LearnedWordItem>?>(null) }
    var failedToLoad by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }

    fun reload() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { actions.learnedWords() }.getOrNull() }
            failedToLoad = list == null
            words = list ?: emptyList()
        }
    }
    LaunchedEffect(actions) { reload() }

    val all = words
    val matches = remember(all, query) { all?.let { filterLearned(it, query) }.orEmpty() }
    val languages = remember(all) { all?.map { it.language }?.distinct()?.size ?: 0 }

    SettingsScaffold(stringResource(R.string.ui_learned_title), onBack) {
        BodyNote(stringResource(R.string.ui_learned_intro))
        if (all != null && all.isNotEmpty()) {
            BodyNote(
                if (all.size == 1) stringResource(R.string.ui_learned_count_one)
                else stringResource(R.string.ui_learned_count, all.size),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.ui_learned_search)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        when {
            all == null -> Unit
            failedToLoad -> BodyNote(stringResource(R.string.ui_learned_unavailable))
            all.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_none))
            matches.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_no_match))
            else -> {
                SettingsGroup {
                    val shown = matches.take(LEARNED_WORDS_SHOWN)
                    for ((i, item) in shown.withIndex()) {
                        if (i > 0) RowDivider()
                        LearnedRow(item, showLanguage = languages > 1) {
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { runCatching { actions.forget(item) }.getOrElse { DataActionResult.Failed } }
                                message = if (r is DataActionResult.Done) R.string.ui_learned_removed else R.string.ui_learned_remove_failed
                                reload()
                            }
                        }
                    }
                }
                if (matches.size > LEARNED_WORDS_SHOWN) BodyNote(stringResource(R.string.ui_learned_shown, LEARNED_WORDS_SHOWN))
            }
        }
        AnimatedVisibility(message != null) {
            Callout(
                text = message?.let { stringResource(it) }.orEmpty(),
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
                        message = if (r is DataActionResult.Done) R.string.ui_learned_removed else R.string.ui_learned_remove_failed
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
    val description = stringResource(R.string.ui_learned_remove_description, item.word)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (showLanguage) item.word + "  ·  " + item.language else item.word,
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
