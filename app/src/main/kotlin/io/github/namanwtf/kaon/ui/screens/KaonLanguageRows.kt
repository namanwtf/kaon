package io.github.namanwtf.kaon.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.langpacks.UiPacks
import io.github.namanwtf.kaon.langpacks.UiResources
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState

/**
 * The screens' direction while a translation is in use ([UiResources]): right to left for Arabic, Persian, Urdu and Hebrew
 * even when Android's own language is another (an Android before 13 told so in Settings). Without one, nothing changes.
 */
@Composable
fun TranslatedDirection(content: @Composable () -> Unit) {
    val ui = LocalResources.current as? UiResources
    if (ui == null) content() else CompositionLocalProvider(LocalLayoutDirection provides if (ui.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, content = content)
}

/** A translation's name: the language's own ("Español"). */
internal fun uiPackName(pack: PackRow): String = UiPacks.nameOf(pack.layouts.firstOrNull() ?: pack.id)

/**
 * Settings, Languages, "Kaon's language" (docs/TRANSLATIONS.md): App language (the phone's, English, or a translation; one
 * that is not on the phone downloads on the tap that picks it), the translation in use with what it takes (Download, Delete),
 * and whether Home suggests the phone's language. Nothing is downloaded by itself.
 */
@Composable
internal fun KaonLanguageSection(model: PrefsModel, host: LanguagePacksHost) {
    val context = LocalContext.current
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    val choice = remember { UiPacks.choice(context) }
    val phone = remember { UiPacks.phoneLocale(context) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val fetch = rememberFetch()
    // the translation the screens use or would use: the one chosen, or the phone's language's
    val phonePack = remember { runCatching { UiPacks.packOf(phone, UiPacks.catalog(context)) }.getOrNull() }
    val shownId = when (choice) {
        "en" -> null
        "" -> phonePack
        else -> choice
    }
    val shown = host.packs.firstOrNull { it.id == shownId }
    val title = stringResource(R.string.ui_applang_section)
    AnchoredSection(title) {
        SectionTitle(title)
        SettingsGroup {
            ActionRow(stringResource(R.string.ui_applang_title), choiceName(choice, phone.toLanguageTag(), host), { choosing = true })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_applang_suggest, KaonPrefs::uiLanguageOffer, summary = R.string.ui_applang_suggest_summary)
        }
        if (shown != null) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { UiPackCard(shown, host) }
    }
    if (choosing) {
        val options = listOf("", "en") + host.packs.sortedBy { uiPackName(it) }.map { it.id }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.ui_applang_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (id in options) {
                        val pack = host.packs.firstOrNull { it.id == id }
                        val label = when {
                            pack == null -> choiceName(id, phone.toLanguageTag(), host)
                            pack.state is PackState.Ready -> uiPackName(pack)
                            else -> stringResource(R.string.ui_applang_size, uiPackName(pack), sizeText(pack.downloadBytes))
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = id == choice, role = Role.RadioButton, onClick = {
                                choosing = false
                                if (id != choice) {
                                    if (pack != null && pack.state !is PackState.Ready && pack.state !is PackState.Downloading && !host.busy) {
                                        fetch {
                                            host.download(id, null)
                                            UiPacks.choose(context, id)
                                        }
                                    } else {
                                        UiPacks.choose(context, id)
                                    }
                                }
                            }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = id == choice, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { KaonTextButton(stringResource(R.string.ui_pack_cancel), { choosing = false }) },
        )
    }
}

/** What App language says it is: the phone's (with its language), English, or a language by its own name. */
@Composable
private fun choiceName(choice: String, phoneTag: String, host: LanguagePacksHost): String = when (choice) {
    "" -> stringResource(R.string.ui_applang_phone, UiPacks.nameOf(phoneTag))
    "en" -> stringResource(R.string.ui_applang_english)
    else -> host.packs.firstOrNull { it.id == choice }?.let(::uiPackName) ?: UiPacks.nameOf(choice)
}

@Composable
private fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/**
 * A translation: the offer ("Kaon in Español, 41 kB download", one tap), its download, why it stopped, or that it is on the
 * phone (Delete). [onNotNow]: Home's offer, which "Not now" turns off ("Suggest Kaon in the phone's language").
 */
@Composable
internal fun UiPackCard(pack: PackRow, host: LanguagePacksHost, onNotNow: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val name = uiPackName(pack)
    val fetch = rememberFetch()
    val get = { fetch { host.download(pack.id, null) } }
    when (val s = pack.state) {
        is PackState.Downloading -> AddonCard(
            downloadingText(name, s.file, s.done, s.total), Glyph.UPDATE, colors.secondaryContainer to colors.onSecondaryContainer, live,
            below = { LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) },
        ) { KaonTonalButton(stringResource(R.string.ui_pack_cancel), host::cancel) }
        is PackState.Failed -> AddonCard(stringResource(R.string.ui_applang_failed, name, errorText(s.error)), Glyph.INFO, colors.errorContainer to colors.onErrorContainer, live) {
            if (!host.busy) KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        PackState.NotPublished -> AddonCard(stringResource(R.string.ui_applang_not_published, name), Glyph.INFO, calm, live) {
            KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(pack.id) })
        }
        is PackState.Ready -> AddonCard(stringResource(R.string.ui_applang_ready, name, sizeText(s.bytes)), Glyph.CHECK, calm, Modifier) {
            KaonTextButton(stringResource(R.string.ui_pack_delete), { host.remove(pack.id) })
        }
        else -> AddonCard(
            stringResource(R.string.ui_applang_offer, name, sizeText(pack.downloadBytes)) + "\n" +
                stringResource(R.string.ui_applang_offer_note, name) + whereToGet(pack.releaseFiles),
            Glyph.GLOBE, calm, Modifier,
        ) {
            if (!host.busy) KaonButton(fetchLabel(R.string.ui_pack_download), get)
            if (onNotNow != null) KaonTextButton(stringResource(R.string.ui_vsetup_not_now), onNotNow)
        }
    }
}

/**
 * Home's offer of the phone's language ([id], from [UiPacks.offerFor]): shown until it is on the phone, or until "Not now"
 * turns "Suggest Kaon in the phone's language" off.
 */
@Composable
internal fun HomeTranslationOffer(model: PrefsModel, host: LanguagePacksHost, id: String) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    val pack = host.packs.firstOrNull { it.id == id } ?: return
    if (!model.read { uiLanguageOffer } || pack.state is PackState.Ready) return
    UiPackCard(pack, host, onNotNow = { model.prefs.uiLanguageOffer = false })
}
