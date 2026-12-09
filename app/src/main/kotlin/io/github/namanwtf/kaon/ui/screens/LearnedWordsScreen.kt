package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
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
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.personal.PersonalValues
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import io.github.namanwtf.kaon.ui.state.PersonalItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** At most this many rows are drawn at once (the page is one scrolling column); the search field finds the rest. */
internal const val LEARNED_WORDS_SHOWN = 200

/**
 * The most of the user's own corrections the screen lists per language: a cap of their own, as many as the keyboard keeps
 * ([io.github.namanwtf.kaon.prediction.UserDictionary.Config.maxCorrections]), so a long list of learned words never hides one.
 */
internal const val LEARNED_FIXES_SHOWN = 300

/** The words in [all] that contain [query] (any case), best match order is the list order; [query] is trimmed. */
internal fun filterLearned(all: List<LearnedWordItem>, query: String): List<LearnedWordItem> {
    val q = query.trim()
    return if (q.isEmpty()) all else all.filter { it.word.contains(q, ignoreCase = true) || it.undoneTo?.contains(q, ignoreCase = true) == true || it.fixedTo?.contains(q, ignoreCase = true) == true }
}

/** What the line under the list says: a string resource and, if it has a placeholder, the word it names. */
private class LearnedMessage(val res: Int, val arg: String = "")

/** How long the "Removed" message stays. */
internal const val LEARNED_MESSAGE_MS = 4_000L

/** The entry without a language, how the user reads it: "zorblax", or "teh \u2192 the" for an undone correction or one of theirs. */
internal fun LearnedWordItem.label(): String = when {
    fixedTo != null -> "$word \u2192 $fixedTo"
    undoneTo != null -> "$word \u2192 $undoneTo"
    else -> word
}

/** A learned word the user writes with a capital (it is not in the dictionary): a name or a place, listed apart. */
internal fun LearnedWordItem.isName(): Boolean = undoneTo == null && fixedTo == null && word.firstOrNull()?.isUpperCase() == true

/** The learned personal details that contain [query] (any case); [query] is trimmed. */
internal fun filterPersonal(all: List<PersonalItem>, query: String): List<PersonalItem> {
    val q = query.trim()
    return if (q.isEmpty()) all else all.filter { it.value.contains(q, ignoreCase = true) }
}

/** A detail with most of it hidden (see [PersonalValues.mask]): what the list shows until it is tapped. */
internal fun PersonalItem.masked(): String = PersonalValues.mask(kind, value)

/** A random salt for [fingerprint], new in every process: a fingerprint saved by one process means nothing to another. */
private val FINGERPRINT_SALT: ByteArray = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }

/**
 * A short fingerprint of this detail (the first 16 bytes of SHA-256 over a per-process salt, the kind and the value, in hex):
 * enough to find it again in the list after a recreation, even when two values share a masked form or the list was reordered,
 * and not enough to recover the value.
 */
internal fun PersonalItem.fingerprint(): String {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    md.update(FINGERPRINT_SALT)
    md.update(kind.name.toByteArray(Charsets.UTF_8))
    md.update(0)
    md.update(value.toByteArray(Charsets.UTF_8))
    return md.digest().copyOf(16).joinToString("") { "%02x".format(it) }
}

/** The activity this context belongs to, if any. */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

private fun kindLabel(kind: PersonalKind): Int = when (kind) {
    PersonalKind.EMAIL -> R.string.ui_learned_kind_email
    PersonalKind.PHONE -> R.string.ui_learned_kind_phone
    PersonalKind.ADDRESS -> R.string.ui_learned_kind_address
}

/**
 * Settings > Privacy > See what Kaon has learned: by kind, names and places (learned words written with a capital), the other
 * words, the corrections the user undid, and the email addresses, phone numbers and postal addresses (hidden until tapped). A
 * line says where it is kept and what is never learned; a search field; a button to remove one entry (after a question that
 * names it) and one to clear everything learned. The open question survives the activity being recreated (fold, unfold,
 * rotation); the search text does not (it is never put in the saved state, as it may match an address or a number), and a
 * shown detail is hidden again then. The lists are read again from the keyboard's own stores, off
 * the main thread, and the screen says so while they are loading. With [onOpenTyping], a row "How you type" links to the
 * typing-style switches and their Reset in Typing (kept there, not repeated here).
 */
@Composable
fun LearnedWordsScreen(actions: LearnedDataActions, onOpenTyping: (() -> Unit)? = null, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus: FocusManager = LocalFocusManager.current
    var words by remember { mutableStateOf<List<LearnedWordItem>?>(null) }
    var failedToLoad by remember { mutableStateOf(false) }
    // not saved: the search may be (part of) a learned address or number, and what a recreation saves is kept by the system
    var query by remember { mutableStateOf("") }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    var confirmFixes by rememberSaveable { mutableStateOf(false) }
    // the entry the user is being asked about (empty word: none); three strings so that it survives a recreation
    var askWord by rememberSaveable { mutableStateOf("") }
    var askLanguage by rememberSaveable { mutableStateOf("") }
    var askUndoneTo by rememberSaveable { mutableStateOf("") }
    var askFixedTo by rememberSaveable { mutableStateOf("") }
    // the personal detail the user is being asked about (empty: none), saved as a fingerprint that cannot be turned back into
    // the value: what a recreation saves (the activity's saved state) must not hold the address or number
    var askPersonalId by rememberSaveable { mutableStateOf("") }
    var personal by remember { mutableStateOf<List<PersonalItem>>(emptyList()) }
    // the details shown in full; not saved, so a fold or unfold hides them again
    var revealed by remember { mutableStateOf(emptySet<PersonalItem>()) }
    // while one is shown in full, the window is secure: it stays out of the recent apps screenshot (and screenshots)
    val view = LocalView.current
    val secure = revealed.isNotEmpty()
    DisposableEffect(secure) {
        val window = if (secure) view.context.findActivity()?.window else null
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var message by remember { mutableStateOf<LearnedMessage?>(null) }

    val load = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current
    fun reload() {
        scope.launch {
            val list = withContext(load) { runCatching { actions.learnedWords() }.getOrNull() }
            val details = withContext(load) { runCatching { actions.personalDetails() }.getOrNull() }
            // either could not be read now: say so, rather than "Nothing learned yet"
            failedToLoad = list == null || details == null
            personal = details.orEmpty()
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
    val personalMatches = remember(personal, query) { filterPersonal(personal, query) }
    val languages = remember(all) { all?.map { it.language }?.distinct()?.size ?: 0 }
    val anything = all != null && (all.isNotEmpty() || personal.isNotEmpty())

    SettingsScaffold(stringResource(R.string.ui_learned_title), onBack) {
        BodyNote(stringResource(R.string.ui_learned_intro))
        if (all != null && anything) {
            val undone = all.count { it.undoneTo != null }
            val fixes = all.count { it.fixedTo != null }
            val learned = all.size - undone - fixes
            if (learned > 0) {
                BodyNote(
                    if (learned == 1) stringResource(R.string.ui_learned_count_one)
                    else stringResource(R.string.ui_learned_count, learned),
                )
            }
            if (fixes > 0) {
                BodyNote(
                    if (fixes == 1) stringResource(R.string.ui_learned_fixed_count_one)
                    else stringResource(R.string.ui_learned_fixed_count, fixes),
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
            failedToLoad && personal.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_unavailable))
            !anything -> BodyNote(stringResource(R.string.ui_learned_none))
            matches.isEmpty() && personalMatches.isEmpty() -> BodyNote(stringResource(R.string.ui_learned_no_match))
            else -> {
                if (failedToLoad) BodyNote(stringResource(R.string.ui_learned_unavailable))
                // at most LEARNED_WORDS_SHOWN rows of words in all, split by kind; the user's own corrections have a cap of their
                // own, so the words never hide one
                val others = matches.filter { it.fixedTo == null }
                val shown = others.take(LEARNED_WORDS_SHOWN)
                val sections = listOf(
                    R.string.ui_learned_section_names to shown.filter { it.isName() },
                    R.string.ui_learned_section_words to shown.filter { it.undoneTo == null && !it.isName() },
                    R.string.ui_learned_section_fixed to matches.filter { it.fixedTo != null }.take(LEARNED_FIXES_SHOWN * languages.coerceAtLeast(1)),
                    R.string.ui_learned_section_undone to shown.filter { it.undoneTo != null },
                )
                for ((title, items) in sections) {
                    if (items.isEmpty()) continue
                    SectionTitle(stringResource(title))
                    SettingsGroup {
                        for ((i, item) in items.withIndex()) {
                            if (i > 0) RowDivider()
                            LearnedRow(item, showLanguage = languages > 1) {
                                askWord = item.word
                                askLanguage = item.language
                                askUndoneTo = item.undoneTo.orEmpty()
                                askFixedTo = item.fixedTo.orEmpty()
                            }
                        }
                    }
                    // not while a search shows only some of them: "all" would remove the ones it hides too
                    if (title == R.string.ui_learned_section_fixed && query.isBlank()) {
                        SettingsGroup {
                            ActionRow(
                                title = stringResource(R.string.ui_learned_fixed_delete_all),
                                summary = stringResource(R.string.ui_learned_fixed_delete_all_summary),
                                onClick = { confirmFixes = true },
                                destructive = true,
                            )
                        }
                    }
                }
                if (others.size > LEARNED_WORDS_SHOWN) BodyNote(stringResource(R.string.ui_learned_shown, LEARNED_WORDS_SHOWN))
                if (personalMatches.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.ui_learned_section_personal))
                    BodyNote(stringResource(R.string.ui_learned_personal_hint))
                    SettingsGroup {
                        for ((i, item) in personalMatches.withIndex()) {
                            if (i > 0) RowDivider()
                            PersonalRow(
                                item,
                                shown = item in revealed,
                                onToggle = { revealed = if (item in revealed) revealed - item else revealed + item },
                            ) {
                                askPersonalId = item.fingerprint()
                            }
                        }
                    }
                }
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
        // how the user types (where taps land, names after a word) has its switches and its Reset in Typing: a link, not a copy.
        // Without [onOpenTyping] (previews) nothing is drawn here, not even an empty group
        if (onOpenTyping != null) {
            SettingsGroup {
                ActionRow(
                    title = stringResource(R.string.ui_learned_style),
                    summary = stringResource(R.string.ui_learned_style_summary),
                    onClick = onOpenTyping,
                )
            }
        }
        if (anything) {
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
        val item = LearnedWordItem(askWord, askLanguage, askUndoneTo.ifEmpty { null }, askFixedTo.ifEmpty { null })
        AlertDialog(
            onDismissRequest = { askWord = "" },
            title = { Text(stringResource(R.string.ui_learned_remove_title, item.label())) },
            text = {
                Text(
                    stringResource(
                        when {
                            item.fixedTo != null -> R.string.ui_learned_remove_fixed_body
                            item.undoneTo != null -> R.string.ui_learned_remove_undone_body
                            else -> R.string.ui_learned_remove_body
                        },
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

    val askItem = if (askPersonalId.isEmpty()) null else personal.firstOrNull { it.fingerprint() == askPersonalId }
    if (askItem != null) {
        val item: PersonalItem = askItem
        val close = {
            askPersonalId = ""
        }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.ui_learned_remove_title, item.masked())) },
            text = { Text(stringResource(R.string.ui_learned_remove_personal_body)) },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { actions.forgetPersonal(item) }.getOrElse { DataActionResult.Failed } }
                        message = LearnedMessage(
                            if (r is DataActionResult.Done) R.string.ui_learned_removed_named else R.string.ui_learned_remove_failed_named,
                            item.masked(),
                        )
                        revealed = revealed - item
                        reload()
                    }
                }) { Text(stringResource(R.string.ui_learned_remove)) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    if (confirmFixes) {
        AlertDialog(
            onDismissRequest = { confirmFixes = false },
            title = { Text(stringResource(R.string.ui_learned_fixed_delete_all_title)) },
            text = { Text(stringResource(R.string.ui_learned_fixed_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmFixes = false
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { actions.clearCorrections() }.getOrElse { DataActionResult.Failed } }
                        message = LearnedMessage(if (r is DataActionResult.Done) R.string.ui_learned_fixed_cleared else R.string.ui_learned_fixed_clear_failed)
                        reload()
                    }
                }) { Text(stringResource(R.string.ui_learned_fixed_delete_all_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmFixes = false }) { Text(stringResource(R.string.ui_cancel)) } },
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
                        revealed = emptySet()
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

/**
 * One learned email address, phone number or address: hidden ([PersonalValues.mask]) until the row is tapped, which shows it
 * in full (and a second tap hides it again); what it is under it; and its Remove button.
 */
@Composable
private fun PersonalRow(item: PersonalItem, shown: Boolean, onToggle: () -> Unit, onRemove: () -> Unit) {
    val kind = stringResource(kindLabel(item.kind))
    val description = stringResource(R.string.ui_learned_remove_personal_description, kind.lowercase(), item.masked())
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(if (shown) R.string.ui_learned_hide else R.string.ui_learned_show), onClick = onToggle)
            .heightIn(min = 64.dp)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (shown) item.value else item.masked(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (shown) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(kind, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = description }) {
            Text(stringResource(R.string.ui_learned_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}
