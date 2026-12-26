package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchHit
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SearchItem
import io.github.namanwtf.kaon.ui.state.SearchResults
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingsIndex

/**
 * Search over every setting. [query] lives with the navigation (so it survives a fold, unfold or rotation and is still there
 * when you come back from a result); [onOpen] is called with the result the user chose.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    source: SearchIndexSource,
    onOpen: (SearchItem) -> Unit,
    onBack: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var index by remember(source) { mutableStateOf(source.ready) }
    LaunchedEffect(source) { if (index == null) index = source.load() }
    // coming back from a result with a query in the box must not pop the keyboard up again
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    SettingsScaffold(stringResource(R.string.ui_search_title), onBack) {
        OutlinedTextField(
            value = query,
            onValueChange = { onQueryChange(it.take(SettingsIndex.MAX_QUERY)) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
            placeholder = { Text(stringResource(R.string.ui_search_hint)) },
            leadingIcon = { GlyphIcon(Glyph.SEARCH, MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ui_search_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        )

        val current = index
        val terms = remember(query) { SettingsIndex.terms(query) }
        when {
            terms.isEmpty() -> Suggestions(onQueryChange)
            current == null -> Unit // the index is built in a moment, the first time only
            else -> {
                // thirty at first; the rest on request, with the real number said either way
                var limit by rememberSaveable(query) { mutableIntStateOf(SettingsIndex.MAX_RESULTS) }
                val found = remember(current, query, limit) { current.find(query, limit) }
                Results(found, query, onShowAll = { limit = Int.MAX_VALUE }) {
                    focusManager.clearFocus()
                    onOpen(it)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(onPick: (String) -> Unit) {
    BodyNote(stringResource(R.string.ui_search_intro))
    SectionTitle(stringResource(R.string.ui_search_try))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        for (word in listOf(R.string.ui_search_try_1, R.string.ui_search_try_2, R.string.ui_search_try_3, R.string.ui_search_try_4)) {
            val text = stringResource(word)
            SuggestionChip(onClick = { onPick(text) }, label = { Text(text) })
        }
    }
}

@Composable
private fun Results(found: SearchResults, query: String, onShowAll: () -> Unit, onOpen: (SearchItem) -> Unit) {
    val resources = LocalContext.current.resources
    val hits = found.hits
    // announced by TalkBack as the list changes while typing
    val count = when {
        hits.isEmpty() -> stringResource(R.string.ui_search_none, query.trim())
        found.total > hits.size -> stringResource(R.string.ui_search_count_of, hits.size, found.total)
        else -> resources.getQuantityString(R.plurals.ui_search_count, hits.size, hits.size)
    }
    BodyNote(count, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (hits.isEmpty()) {
        BodyNote(stringResource(R.string.ui_search_none_hint))
        return
    }
    SettingsGroup {
        hits.forEachIndexed { i, hit ->
            if (i > 0) RowDivider()
            ResultRow(hit, onOpen)
        }
    }
    if (found.total > hits.size) {
        TextButton(onClick = onShowAll, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_search_show_all, found.total)) }
    }
}

@Composable
private fun ResultRow(hit: SearchHit, onOpen: (SearchItem) -> Unit) {
    val item = hit.item
    val place = stringResource(screenTitle(item))
    val open = stringResource(R.string.ui_search_open_in, place)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = open) { onOpen(item) }
            .heightIn(min = 64.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            highlight(item.title, hit.titleMarks),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        item.summary?.let {
            Text(
                highlight(it, hit.summaryMarks),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (item.kind == SettingEntry.Kind.PAGE) stringResource(R.string.ui_search_screen) else place,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** The name of the screen a result lives on. */
@StringRes
private fun screenTitle(item: SearchItem): Int = when (item.route) {
    Route.TYPING -> R.string.ui_typing_title
    Route.GESTURES -> R.string.ui_gestures_title
    Route.APPEARANCE -> R.string.ui_appearance_title
    Route.THEMES -> R.string.ui_th_title
    Route.LANGUAGES -> R.string.ui_lang_title
    Route.VOICE -> R.string.ui_voice_title
    Route.PRIVACY -> R.string.ui_privacy_title
    Route.BACKGROUND -> R.string.ui_bg_title
    Route.STATS -> R.string.ui_stats_title
    Route.LEARNED_WORDS -> R.string.ui_learned_title
    Route.OWN_WORDS -> R.string.ui_own_title
    Route.TRANSLATION -> R.string.ui_translate_title
    Route.CUSTOM_LAYOUTS -> R.string.ui_cl_title
    Route.WRITING_HELP -> R.string.ui_writing_title
    Route.STICKERS -> R.string.ui_stickers_title
    Route.UPDATES -> R.string.ui_upd_title
    Route.ABOUT -> R.string.ui_about_title
    Route.LICENCES -> R.string.ui_licences_title
    Route.HOME, Route.ONBOARDING, Route.SEARCH -> R.string.app_name
}

@Composable
private fun highlight(text: String, marks: List<IntRange>): AnnotatedString {
    if (marks.isEmpty()) return AnnotatedString(text)
    val colour: Color = MaterialTheme.colorScheme.primary
    return remember(text, marks, colour) {
        buildAnnotatedString {
            append(text)
            for (m in marks) {
                if (m.first >= 0 && m.last < text.length) addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colour), m.first, m.last + 1)
            }
        }
    }
}
