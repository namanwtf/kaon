package io.github.namanwtf.kaon.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.Transliteration
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore
import io.github.namanwtf.kaon.keyboard.custom.UserLayouts
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.MinTarget
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.LayoutSelection
import io.github.namanwtf.kaon.ui.state.NoLanguagePacks
import io.github.namanwtf.kaon.ui.state.PackState

/** The language layouts as (id, display name): the shipped ones (the layout assets) and the user's own (none: exactly the shipped ones). */
@Composable
fun rememberLanguageLayouts(): List<Pair<String, String>> {
    val context = LocalContext.current
    return remember(CustomLayoutStore.version) { UserLayouts.repository(context).languages() }
}

/** True if the switches of "Hindi (Latin → देवनागरी)" are shown: one of the [enabled] layouts is that layout. */
internal fun showsTranslitSwitches(enabled: List<String>): Boolean = enabled.any { Transliteration.isLayout(it) }

/**
 * True if "Type in several languages at once" is shown: two of the [enabled] layouts are of different languages written with
 * the same letters, the only case in which the switch changes anything (`KdicDictionaries.mixPartners`). With one language,
 * or languages of different alphabets, the row is not shown (search still finds it, and lands here).
 */
internal fun showsMixSwitch(enabled: List<String>): Boolean =
    enabled.map { KdicDictionaries.languageOf(it) }.distinct().groupingBy { KdicDictionaries.scriptOf(it) }.eachCount().values.any { it >= 2 }

/**
 * Settings, Languages. [packs]: the language packs (docs/MULTILANGUAGE.md, "Language packs"): a layout added after 0.1.30 is
 * switched on only once its pack is downloaded, after a confirmation that names what comes; with [NoLanguagePacks] (previews,
 * tests) every layout switches on as before.
 */
@Composable
fun LanguagesScreen(
    model: PrefsModel,
    packs: LanguagePacksHost = NoLanguagePacks,
    /** A layout in use whose pack the keyboard's notice asked for: its confirmation opens (once; [onPackRequestShown]). */
    packRequest: String? = null,
    onPackRequestShown: () -> Unit = {},
    /** Opens Your own layouts (the layout editor). */
    onOpenCustomLayouts: () -> Unit = {},
    /** "Kaon in <language>" (docs/TRANSLATIONS.md): the translations of Kaon's own texts. */
    uiPacks: LanguagePacksHost = NoLanguagePacks,
    /** The next-word models ("Better suggestions", docs/PREDICTION_PACKS.md): part of each language's downloads here. */
    predictions: LanguagePacksHost = NoLanguagePacks,
    /** The emoji suggestions per language (docs/EMOJI.md): part of each language's downloads here. */
    emojiPacks: LanguagePacksHost = NoLanguagePacks,
    onBack: () -> Unit,
) {
    DisposableEffect(packs, predictions, emojiPacks) {
        packs.refresh()
        if (predictions !== packs) predictions.refresh()
        if (emojiPacks !== packs && emojiPacks !== predictions) emojiPacks.refresh()
        onDispose {}
    }
    var confirmAdd by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmGet by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(packRequest) {
        if (packRequest != null) {
            // only a layout that needs a pack, and only while it is not on its way or there already
            val pack = packs.packOf(packRequest)
            if (pack != null && !pack.readyFor(packRequest) && pack.state !is PackState.Downloading && !packs.busy) confirmGet = packRequest
            onPackRequestShown()
        }
    }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    // the offline edition: Android's file picker first, then the pack "downloads" from the files picked (see rememberFetch)
    val fetch = rememberFetch()
    val languages = rememberLanguageLayouts()
    val names = remember(languages) { languages.toMap() }
    val known = remember(languages) { languages.map { it.first } }
    val selection = LayoutSelection.of(known, model.read { enabledLayouts })
    val current = model.read { currentLayout }

    fun commit(next: LayoutSelection) {
        model.prefs.enabledLayouts = next.enabled
        model.prefs.currentLayout = next.startLayout(model.prefs.currentLayout)
    }

    SettingsScaffold(stringResource(R.string.ui_lang_title), onBack) {
        BodyNote(stringResource(R.string.ui_lang_intro))

        AnchoredSection(stringResource(R.string.ui_lang_in_use)) {
        SectionTitle(stringResource(R.string.ui_lang_in_use))
        SettingsGroup(Modifier.animateContentSize()) {
            // each language's downloads once: a second layout of the same language with the same parts says nothing more
            val shown = ArrayList<LanguagePart>()
            selection.enabled.forEachIndexed { index, id ->
                if (index > 0) RowDivider()
                val name = names[id] ?: id
                val parts = languageParts(id, packs, predictions, emojiPacks)
                val repeat = parts.isNotEmpty() && parts.all { p -> shown.any { it.same(p) && it.have == p.have } }
                shown += parts
                EnabledLayoutRow(
                    name = name,
                    downloads = { if (!repeat) LanguageDownloadsLine(downloadsLanguageName(id, name), parts) },
                    lastUsed = id == selection.startLayout(current),
                    canMoveUp = selection.canMoveUp(id),
                    canMoveDown = selection.canMoveDown(id),
                    canRemove = selection.canDisable(id),
                    onUp = { commit(selection.moveUp(id)) },
                    onDown = { commit(selection.moveDown(id)) },
                    onRemove = { commit(selection.toggle(id)) },
                )
            }
        }
        }
        if (selection.enabled.size == 1) BodyNote(stringResource(R.string.ui_lang_last_cannot))
        SettingsGroup {
            if (showsMixSwitch(selection.enabled)) {
                PrefSwitchRow(model, R.string.ui_lang_mix, KaonPrefs::mixLanguages, summary = R.string.ui_lang_mix_summary)
                RowDivider()
            }
            PrefSwitchRow(model, R.string.ui_lang_one_globe, KaonPrefs::oneLanguageGlobe, summary = R.string.ui_lang_one_globe_summary)
        }
        // the switches of "Hindi (Latin → देवनागरी)" (they change nothing on any other layout): shown only while that layout is
        // in use, so the screen is as before for everyone else (search still finds them, and lands here, where it can be added)
        if (showsTranslitSwitches(selection.enabled)) {
            SectionTitle(stringResource(R.string.ui_translit_heading))
            SettingsGroup {
                PrefSwitchRow(model, R.string.ui_translit_space, KaonPrefs::translitSpace, summary = R.string.ui_translit_space_summary)
                RowDivider()
                PrefSwitchRow(model, R.string.ui_translit_swipe, KaonPrefs::translitSwipe, summary = R.string.ui_translit_swipe_summary)
            }
        }
        // the Vietnamese layout's Telex switch: shown only while that layout is in use (search finds it all the same)
        if (io.github.namanwtf.kaon.ime.VietnameseTelex.LAYOUT in selection.enabled) {
            SectionTitle(stringResource(R.string.ui_vi_heading))
            SettingsGroup {
                PrefSwitchRow(model, R.string.ui_vietnamese_telex, KaonPrefs::vietnameseTelex, summary = R.string.ui_vietnamese_telex_summary)
            }
        }
        // the switches of the Japanese and Chinese layouts: shown only while one of them is in use (search finds them all the same)
        val converting = selection.enabled.filter { io.github.namanwtf.kaon.ime.cjk.Cjk.converts(it) }
        if (converting.isNotEmpty()) {
            SectionTitle(stringResource(R.string.ui_cjk_heading))
            SettingsGroup {
                PrefSwitchRow(model, R.string.ui_cjk_learn, KaonPrefs::cjkLearn, summary = R.string.ui_cjk_learn_summary)
                if (converting.any { io.github.namanwtf.kaon.ime.cjk.Cjk.conversionLanguage(it) == "zh" }) {
                    RowDivider()
                    PrefSwitchRow(model, R.string.ui_zh_shortcuts, KaonPrefs::zhShortcuts, summary = R.string.ui_zh_shortcuts_summary)
                }
            }
        }
        AppLanguageSection(model)
        // the language of Kaon's own texts (docs/TRANSLATIONS.md)
        KaonLanguageSection(model, uiPacks)
        // the layout editor: a screen of its own (docs/MULTILANGUAGE.md, "Your own layouts")
        SettingsGroup {
            ActionRow(stringResource(R.string.ui_cl_title), null, onOpenCustomLayouts)
        }

        val more = selection.disabled
        if (more.isNotEmpty()) {
            SectionTitle(stringResource(R.string.ui_lang_more))
            SettingsGroup(Modifier.animateContentSize()) {
                more.forEachIndexed { index, id ->
                    if (index > 0) RowDivider()
                    val name = names[id] ?: id
                    val pack = packs.packOf(id)
                    if (pack == null || pack.readyFor(id)) {
                        SwitchRow(
                            title = name,
                            checked = false,
                            onCheckedChange = { commit(selection.toggle(id)) },
                        )
                    } else {
                        // its language pack first: the layout is added once the download is complete
                        PackLayoutCard(name, id, pack, packs) { confirmAdd = id }
                    }
                }
            }
        }

        // the packs on the phone of languages not in use, with Delete (those in use are under "Choose" of their layout)
        val stored = packs.packs.filter { p -> p.state is PackState.Ready && selection.enabled.none { packs.packOf(it)?.id == p.id } }
        if (stored.isNotEmpty()) {
            SectionTitle(stringResource(R.string.ui_pack_section))
            SettingsGroup {
                stored.forEachIndexed { index, pack ->
                    if (index > 0) RowDivider()
                    val ready = pack.state as PackState.Ready
                    val bytes = ready.bytes
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(packName(pack.id), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                stringResource(R.string.ui_pack_stored, packParts(ready.stored(pack.kinds)).replaceFirstChar { it.uppercase() }, mbText(bytes)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            // downloaded from an older release: what a newer one added (the next-word table), on a tap; or that the
                            // last try found it not published yet, or stopped
                            if (ready.update > 0) {
                                val error = ready.error
                                Text(
                                    when {
                                        error != null -> stringResource(R.string.ui_pack_update_failed, packParts(ready.missing), errorText(error))
                                        ready.notPublished -> stringResource(R.string.ui_pack_update_not_published, packParts(ready.missing))
                                        else -> stringResource(R.string.ui_pack_update, packParts(ready.missing), mbText(ready.update))
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (ready.update > 0 && !packs.busy) {
                            val label = when {
                                ready.error != null -> R.string.ui_upd_try_again
                                ready.notPublished -> R.string.ui_translate_check_again
                                else -> R.string.ui_pack_download
                            }
                            KaonTextButton(if (label == R.string.ui_pack_download) stringResource(label) else fetchLabel(label), { fetch { packs.download(pack.id, null) } })
                        }
                        KaonTextButton(stringResource(R.string.ui_pack_delete), { confirmDelete = pack.id })
                    }
                }
            }
        }
    }

    confirmAdd?.let { id ->
        val pack = packs.packOf(id)
        if (pack == null) {
            confirmAdd = null
        } else {
            PackConfirmDialog(names[id] ?: id, pack, adding = true, onYes = {
                confirmAdd = null
                fetch { packs.download(pack.id, id) }
            }, onNo = { confirmAdd = null })
        }
    }
    confirmGet?.let { id ->
        val pack = packs.packOf(id)
        if (pack == null) {
            confirmGet = null
        } else {
            PackConfirmDialog(packName(pack.id), pack, adding = false, onYes = {
                confirmGet = null
                fetch { packs.download(pack.id, null) }
            }, onNo = { confirmGet = null })
        }
    }
    confirmDelete?.let { id ->
        val pack = packs.packs.firstOrNull { it.id == id }
        if (pack == null) {
            confirmDelete = null
        } else {
            PackDeleteDialog(pack, onYes = {
                confirmDelete = null
                packs.remove(id)
            }, onNo = { confirmDelete = null })
        }
    }
}

@Composable
private fun EnabledLayoutRow(
    name: String,
    downloads: @Composable () -> Unit = {},
    lastUsed: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().settingAnchor(name).padding(bottom = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (lastUsed) {
                    Text(
                        stringResource(R.string.ui_lang_last_used),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            RowIconButton(Icons.Filled.KeyboardArrowUp, canMoveUp, onUp, stringResource(R.string.ui_lang_move_up, name))
            RowIconButton(Icons.Filled.KeyboardArrowDown, canMoveDown, onDown, stringResource(R.string.ui_lang_move_down, name))
            RowIconButton(Icons.Filled.Close, canRemove, onRemove, stringResource(R.string.ui_lang_remove, name))
        }
        // the language's downloads under the whole row, full width: one line, one action, and Choose
        Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp)) { downloads() }
    }
}

/** The name a layout's downloads are said for: its language ("Hindi"), or the layout's own name when that is unknown. */
internal fun downloadsLanguageName(layout: String, layoutName: String): String {
    val language = KdicDictionaries.languageOf(layout)
    val name = java.util.Locale.forLanguageTag(language).getDisplayLanguage(java.util.Locale.getDefault())
    return if (name.isBlank() || name == language) layoutName else name.replaceFirstChar { it.titlecase(java.util.Locale.getDefault()) }
}

@Composable
private fun RowIconButton(icon: ImageVector, enabled: Boolean, onClick: () -> Unit, description: String) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(MinTarget)) {
        Icon(icon, contentDescription = description)
    }
}
