package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.TranslateBar
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.translate.LanguagePairs
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.TranslationEngineInfo
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.TranslationLanguage

/**
 * Settings, Translation (docs/TRANSLATE.md): the languages that can be downloaded (each with English, both ways), what each
 * costs, and Delete for those on the phone; the engine once it is there; and the *Translate button* switch. Nothing goes online
 * by itself: only Download, after a prompt that names every file group, its size and where it comes from, does.
 */
@Composable
fun TranslationScreen(model: PrefsModel, host: TranslationHost, onBack: () -> Unit) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirmDownload by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteEngine by rememberSaveable { mutableStateOf(false) }
    var confirmUpdateEngine by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val engine = host.engine
    // the offline edition: Android's file picker first, then the "download" from the files picked (see rememberFetch)
    val fetch = rememberFetch()

    SettingsScaffold(title = stringResource(R.string.ui_translate_title), onBack = onBack) {
        BodyNote(stringResource(R.string.ui_translate_intro))
        if (!host.supported) {
            Callout(text = stringResource(R.string.ui_translate_unsupported), glyph = Glyph.INFO, container = bad.first, content = bad.second)
        }

        SectionTitle(stringResource(R.string.ui_translate_section_keyboard))
        PrefSwitchRow(model, R.string.ui_translate_button, KaonPrefs::translateButton, summary = R.string.ui_translate_button_summary)

        val languagesTitle = stringResource(R.string.ui_translate_section_languages)
        SectionTitle(languagesTitle, Modifier.settingAnchor(languagesTitle))
        val busy = host.busy
        // the languages the keyboard types first (the ones most likely wanted), then the others by name: 48 are offered
        val typed = model.read { enabledLayouts }.mapNotNull { LanguagePairs.languageOf(KdicDictionaries.languageOf(it)) }
        for (lang in inSettingsOrder(host.languages, typed)) {
            val name = TranslateBar.nameOf(lang.code)
            when (val s = lang.state) {
                // the models are on the phone but not the engine (deleted, not published yet, or another one pinned by an
                // update): what they take, what the engine costs, and both ways out
                LanguageModelState.Missing -> if (lang.modelsOnPhone) {
                    AddonCard(
                        stringResource(R.string.ui_translate_language_needs_engine, name, mbText(lang.modelsBytes), mbText(engine?.bytes ?: 0L)),
                        Glyph.GLOBE, calm, Modifier,
                    ) {
                        if (host.supported && !busy) KaonTonalButton(stringResource(R.string.ui_translate_download_engine), { confirmDownload = lang.code })
                        KaonTextButton(stringResource(R.string.ui_translate_delete), { confirmDelete = lang.code })
                    }
                } else {
                    AddonCard(
                        stringResource(R.string.ui_translate_language_missing, name, mb(lang.downloadBytes), mb(lang.diskBytes)),
                        Glyph.GLOBE, calm, Modifier,
                    ) {
                        if (host.supported && !busy) KaonTonalButton(stringResource(R.string.ui_translate_download), { confirmDownload = lang.code })
                    }
                }
                is LanguageModelState.Downloading ->
                    AddonCard(
                        downloadingText(name, s.file, s.done, s.total),
                        Glyph.UPDATE, primary, live,
                        below = { LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth()) },
                    ) { KaonTonalButton(stringResource(R.string.ui_translate_cancel), host::cancel) }
                is LanguageModelState.Ready ->
                    AddonCard(stringResource(R.string.ui_translate_language_stored, name, lang.files, mbText(s.bytes)), Glyph.CHECK, good, Modifier) {
                        KaonTonalButton(stringResource(R.string.ui_translate_delete), { confirmDelete = lang.code })
                    }
                // the release is not published yet: said calmly, as a fact, not as a fault; checked again only on a tap
                LanguageModelState.NotPublished ->
                    AddonCard(stringResource(R.string.ui_translate_not_published, name), Glyph.INFO, calm, live) {
                        if (!busy) KaonTonalButton(fetchLabel(R.string.ui_translate_check_again), { fetch { host.download(lang.code) } })
                        KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(lang.code) })
                    }
                // the models came, the engine's release is not published yet: the same calm, with Delete for the models
                LanguageModelState.EngineNotPublished ->
                    AddonCard(stringResource(R.string.ui_translate_engine_not_published, name), Glyph.INFO, calm, live) {
                        if (!busy) KaonTonalButton(fetchLabel(R.string.ui_translate_check_again), { fetch { host.download(lang.code) } })
                        KaonTextButton(stringResource(R.string.ui_translate_delete), { confirmDelete = lang.code })
                        KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(lang.code) })
                    }
                is LanguageModelState.Failed ->
                    AddonCard(stringResource(R.string.ui_translate_failed, name, errorText(s.error)), Glyph.INFO, bad, live) {
                        if (!busy) KaonButton(fetchLabel(R.string.ui_upd_try_again), { fetch { host.download(lang.code) } })
                        KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(lang.code) })
                    }
            }
        }
        // the engine, once it is on the phone: what it is, the room it takes, and Delete. The older engine of 0.1.37 keeps
        // working; this build's engine is offered quietly beside it, fetched only on a tap
        if (engine != null && engine.onPhone) {
            val stored = stringResource(R.string.ui_translate_engine_stored, engine.abi, mbText(engine.diskBytes))
            val engineName = stringResource(R.string.ui_translate_engine_name)
            when (val u = engine.update) {
                is LanguageModelState.Downloading ->
                    AddonCard(
                        downloadingText(engineName, u.file, u.done, u.total), Glyph.UPDATE, primary, live,
                        below = { LinearProgressIndicator(progress = { u.percent / 100f }, modifier = Modifier.fillMaxWidth()) },
                    ) { KaonTonalButton(stringResource(R.string.ui_translate_cancel), host::cancel) }
                LanguageModelState.NotPublished ->
                    AddonCard(stored + "\n" + stringResource(R.string.ui_translate_engine_update_not_published), Glyph.INFO, calm, live) {
                        KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(TranslationHost.ENGINE) })
                    }
                is LanguageModelState.Failed ->
                    AddonCard(stored + "\n" + stringResource(R.string.ui_translate_failed, engineName, errorText(u.error)), Glyph.INFO, calm, live) {
                        if (!busy) KaonTonalButton(fetchLabel(R.string.ui_upd_try_again), { confirmUpdateEngine = true })
                        KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(TranslationHost.ENGINE) })
                    }
                else ->
                    AddonCard(
                        if (engine.older) stored + "\n" + stringResource(R.string.ui_translate_engine_update, mbText(engine.bytes)) else stored,
                        Glyph.CHECK, good, Modifier,
                    ) {
                        if (engine.older && host.supported && !busy) {
                            KaonTonalButton(fetchLabel(R.string.ui_translate_engine_update_button), { confirmUpdateEngine = true })
                        }
                        if (!busy) KaonTextButton(stringResource(R.string.ui_translate_delete), { confirmDeleteEngine = true })
                    }
            }
        }
        BodyNote(stringResource(R.string.ui_translate_models_note))
    }

    confirmDownload?.let { code ->
        val lang = host.languages.firstOrNull { it.code == code }
        if (lang == null) {
            confirmDownload = null
        } else {
            AlertDialog(
                onDismissRequest = { confirmDownload = null },
                title = { Text(stringResource(R.string.ui_translate_confirm_title, TranslateBar.nameOf(code))) },
                text = { Text(confirmText(lang, engine) + whereToGet(importFiles(lang, engine))) },
                confirmButton = {
                    KaonTextButton(stringResource(R.string.ui_translate_confirm_yes), {
                        confirmDownload = null
                        fetch { host.download(code) }
                    })
                },
                dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmDownload = null }) },
            )
        }
    }
    confirmDelete?.let { code ->
        val lang: TranslationLanguage? = host.languages.firstOrNull { it.code == code }
        val bytes = (lang?.state as? LanguageModelState.Ready)?.bytes ?: lang?.modelsBytes?.takeIf { it > 0 } ?: lang?.diskBytes ?: 0
        // the last language on the phone takes the engine with it: nothing else could use it
        val last = host.languages.count { it.state is LanguageModelState.Ready } == 1 && lang?.state is LanguageModelState.Ready
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.ui_translate_delete_title, TranslateBar.nameOf(code))) },
            text = {
                Text(
                    if (last && engine != null && engine.onPhone) stringResource(R.string.ui_translate_delete_body_last, mbText(bytes), mbText(engine.diskBytes))
                    else stringResource(R.string.ui_translate_delete_body, mb(bytes.toLong())),
                )
            },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_translate_delete_yes), {
                    confirmDelete = null
                    host.remove(code)
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmDelete = null }) },
        )
    }
    if (confirmUpdateEngine && engine != null) {
        AlertDialog(
            onDismissRequest = { confirmUpdateEngine = false },
            title = { Text(stringResource(R.string.ui_translate_engine_update_title)) },
            text = { Text(updateText(engine) + whereToGet(listOf(io.github.namanwtf.kaon.ui.state.ReleaseFile(engine.name, engine.release)))) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_translate_confirm_yes), {
                    confirmUpdateEngine = false
                    fetch { host.updateEngine() }
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmUpdateEngine = false }) },
        )
    }
    if (confirmDeleteEngine) {
        AlertDialog(
            onDismissRequest = { confirmDeleteEngine = false },
            title = { Text(stringResource(R.string.ui_translate_engine_delete_title)) },
            text = { Text(stringResource(R.string.ui_translate_engine_delete_body, mbText(engine?.diskBytes ?: 0))) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_translate_delete_yes), {
                    confirmDeleteEngine = false
                    host.removeEngine()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmDeleteEngine = false }) },
        )
    }
}

/**
 * The confirmation of a translation download, naming every part (docs/TRANSLATE.md): the language's model files with their
 * size and source, and the engine when it comes with them; then the total and where the files are kept.
 */
@Composable
internal fun confirmText(lang: TranslationLanguage, engine: TranslationEngineInfo?): String {
    val name = TranslateBar.nameOf(lang.code)
    val parts = ArrayList<String>()
    var total = 0L
    var disk = 0L
    if (!lang.modelsOnPhone) {
        parts += stringResource(R.string.ui_translate_part_models, name, lang.files, mbText(lang.downloadBytes))
        total += lang.downloadBytes
        disk += lang.diskBytes
    }
    if (engine != null && engine.comesWith(lang)) {
        parts += stringResource(R.string.ui_translate_part_engine, engine.abi, mbText(engine.bytes))
        total += engine.bytes
        disk += engine.bytes
    }
    return (parts.map { "• $it" } + stringResource(R.string.ui_translate_confirm_total, mbText(total), mbText(disk))).joinToString("\n")
}

/**
 * The confirmation of the engine's update: what it changes (translation already works), the engine with its size and source,
 * and the total. The languages are not touched.
 */
@Composable
internal fun updateText(engine: TranslationEngineInfo): String =
    stringResource(R.string.ui_translate_engine_update_note) + "\n\n• " +
        stringResource(R.string.ui_translate_part_engine, engine.abi, mbText(engine.bytes)) + "\n" +
        stringResource(R.string.ui_translate_confirm_total, mbText(engine.bytes), mbText(engine.bytes))

/** "Hindi: downloading model.enhi.intgemm.alphas.bin.gz, 3.2 MB of 36.5 MB": the file being fetched, and how far it is. */
@Composable
internal fun downloadingText(name: String, file: String?, done: Long, total: Long): String =
    if (file != null) stringResource(R.string.ui_download_progress_file, name, file, mbText(done), mbText(total))
    else stringResource(R.string.ui_download_progress, name, mbText(done), mbText(total))

/**
 * The order of Settings, Translation's languages: those of [keyboard] (the codes of the keyboard's languages, in their order)
 * first, then the rest by their name in the phone's language. It does not change while the screen is open (a download does
 * not move a row).
 */
internal fun inSettingsOrder(languages: List<TranslationLanguage>, keyboard: List<String>, name: (String) -> String = TranslateBar::nameOf): List<TranslationLanguage> {
    val first = keyboard.distinct()
    val collator = java.text.Collator.getInstance()
    return languages.sortedWith(
        compareBy<TranslationLanguage> { first.indexOf(it.code).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            .thenComparator { a, b -> collator.compare(name(a.code), name(b.code)) },
    )
}

/** Megabytes, rounded up (a language is never shown as smaller than it is). */
internal fun mb(bytes: Long): Int = ((bytes + 1_048_575) / 1_048_576).toInt()

/** Megabytes with one decimal, rounded up ("0.7 MB", "7.8 MB", "29.0 MB"): what the download rows and dialogs show. */
internal fun mbText(bytes: Long): String {
    val tenths = (bytes.coerceAtLeast(0) * 10 + 1_048_575) / 1_048_576
    return "${tenths / 10}.${tenths % 10} MB"
}

/** What the offline edition imports for [lang]: its model files unless they are on the phone, and the engine unless it is. */
internal fun importFiles(lang: TranslationLanguage, engine: TranslationEngineInfo?): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    (if (lang.modelsOnPhone) emptyList() else lang.releaseFiles) +
        listOfNotNull(
            engine?.takeIf { it.comesWith(lang) }?.let {
                // a first-release language takes the older engine too while this one is not there (no engine on the phone)
                io.github.namanwtf.kaon.ui.state.ReleaseFile(it.name, it.release, it.olderRelease?.takeIf { _ -> !it.onPhone && lang.runsOnOlderEngine })
            },
        )
