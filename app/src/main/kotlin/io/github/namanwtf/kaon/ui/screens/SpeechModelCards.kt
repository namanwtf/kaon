package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.SpeechModelState

/**
 * Settings, Voice typing: the speech model (not on the phone with "Download speech model", downloading with progress and
 * Cancel, on the phone with "Remove speech model", or why the last download stopped) and, when Kaon may not use the
 * microphone yet, a card that asks for it. Nothing here goes online by itself: only the Download button does.
 *
 * Under it, "More accurate voice" ([AccurateVoiceCard]): the optional larger model, offered once the speech model is there.
 */
@Composable
internal fun SpeechModelCards(builtIn: BuiltInVoice) {
    val host = builtIn.speech
    val state = host.state
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    // the offline edition: Android's file picker first, then the same "download" from the files picked (see rememberFetch)
    val fetch = rememberFetch()
    val get = { fetch(host::download) }

    SectionTitle(stringResource(R.string.ui_voice_section_model))
    if (builtIn.engineOff) {
        AddonCard(
            stringResource(R.string.ui_voice_engine_off_title) + "\n" + stringResource(R.string.ui_voice_engine_off_body),
            Glyph.INFO,
            bad,
            live,
        ) { KaonButton(stringResource(R.string.ui_voice_engine_off_retry), builtIn.onRetryEngine) }
    }
    when (state) {
        SpeechModelState.Missing ->
            AddonCard(stringResource(R.string.ui_voice_model_missing, VoiceModels.APPROX_MEGABYTES) + whereToGet(speechFiles()), Glyph.MIC, primary, live) {
                KaonButton(stringResource(R.string.ui_voice_model_download), get)
            }
        is SpeechModelState.Downloading -> {
            val fraction = state.fraction
            val text = if (fraction == null) stringResource(R.string.ui_vsetup_downloading_unknown)
            else stringResource(R.string.ui_vsetup_downloading, (fraction * 100).toInt())
            AddonCard(text, Glyph.UPDATE, primary, live, below = {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }) { KaonTonalButton(stringResource(R.string.ui_vsetup_cancel), host::cancel) }
        }
        is SpeechModelState.Ready ->
            AddonCard(stringResource(R.string.ui_voice_model_ready, "%.0f".format(state.bytes / 1_048_576.0)), Glyph.CHECK, good, live) {
                KaonTonalButton(stringResource(R.string.ui_voice_model_remove), { confirmRemove = true })
            }
        is SpeechModelState.Failed ->
            AddonCard(speechErrorText(state), Glyph.INFO, bad, live) {
                KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
            }
    }
    if (!builtIn.micGranted) {
        AddonCard(stringResource(R.string.ui_voice_mic_needed), Glyph.MIC, calm, Modifier) {
            KaonTonalButton(stringResource(R.string.ui_voice_mic_allow), builtIn.onAllowMic)
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.ui_voice_model_remove)) },
            text = {
                val withAccurate = builtIn.accurate.state is SpeechModelState.Ready
                Text(stringResource(if (withAccurate) R.string.ui_voice_model_remove_confirm_accurate else R.string.ui_voice_model_remove_confirm, VoiceModels.APPROX_MEGABYTES))
            },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_voice_model_remove_yes), {
                    confirmRemove = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), { confirmRemove = false }) },
        )
    }
}

/**
 * "More accurate voice": the optional larger speech model ([BuiltInVoice.accurate]), with its size on the Download button's card,
 * progress and Cancel while it downloads, Remove when it is on the phone, and "not available yet" when its release is not
 * published (the tap's download answers HTTP 404). Offered only when this build pins one ([VoiceModels.ACCURATE_OFFERED]), and
 * downloadable once the base model is on the phone: it is used in its place, never alone.
 */
@Composable
internal fun AccurateVoiceCard(builtIn: BuiltInVoice) {
    if (!VoiceModels.ACCURATE_OFFERED) return
    val host = builtIn.accurate
    val state = host.state
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val mb = VoiceModels.ACCURATE_MEGABYTES
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    // the offline edition: Android's file picker first, then the same "download" from the files picked (see rememberFetch)
    val fetch = rememberFetch()
    val get = { fetch(host::download) }

    val title = stringResource(R.string.ui_voice_accurate_title)
    AnchoredSection(title) {
        SectionTitle(title)
        when (state) {
            SpeechModelState.Missing ->
                if (builtIn.speech.state is SpeechModelState.Ready) {
                    AddonCard(stringResource(R.string.ui_voice_accurate_offer, mb) + whereToGet(accurateFiles()), Glyph.MIC, primary, live) {
                        KaonTonalButton(stringResource(R.string.ui_voice_accurate_download), get)
                    }
                } else {
                    AddonCard(stringResource(R.string.ui_voice_accurate_needs_base, mb), Glyph.INFO, calm, Modifier) {}
                }
            is SpeechModelState.Downloading -> {
                val fraction = state.fraction
                val text = if (fraction == null) stringResource(R.string.ui_vsetup_downloading_unknown)
                else stringResource(R.string.ui_voice_accurate_downloading, (fraction * 100).toInt())
                AddonCard(text, Glyph.UPDATE, primary, live, below = {
                    if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }) { KaonTonalButton(stringResource(R.string.ui_vsetup_cancel), host::cancel) }
            }
            is SpeechModelState.Ready ->
                AddonCard(stringResource(R.string.ui_voice_accurate_ready, "%.0f".format(state.bytes / 1_048_576.0)), Glyph.CHECK, good, live) {
                    KaonTonalButton(stringResource(R.string.ui_voice_accurate_remove), { confirmRemove = true })
                }
            is SpeechModelState.Failed ->
                if (state.error.kind == io.github.namanwtf.kaon.updater.ErrorKind.HTTP && state.error.detail == "404") {
                    AddonCard(stringResource(R.string.ui_voice_accurate_not_published), Glyph.INFO, calm, live) {
                        KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                    }
                } else {
                    val text = if (state.error.kind == io.github.namanwtf.kaon.updater.ErrorKind.STORAGE && state.error.detail == "space")
                        stringResource(R.string.ui_voice_accurate_err_space, mb) else speechErrorText(state)
                    AddonCard(text, Glyph.INFO, bad, live) {
                        KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                        KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                    }
                }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.ui_voice_accurate_remove)) },
            text = { Text(stringResource(R.string.ui_voice_accurate_remove_confirm, mb)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_voice_model_remove_yes), {
                    confirmRemove = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), { confirmRemove = false }) },
        )
    }
}

/** Voice typing's two model files as the offline edition names them: assets of the release voice-models-1. */
internal fun speechFiles(): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    listOf(io.github.namanwtf.kaon.updater.VoiceModelSource.SPEECH, io.github.namanwtf.kaon.updater.VoiceModelSource.VAD)
        .map { io.github.namanwtf.kaon.ui.state.ReleaseFile(it, io.github.namanwtf.kaon.updater.VoiceModelSource.TAG) }

/** The more accurate model's file as the offline edition names it: the asset of the release its catalog names (voicemodels.tsv). */
internal fun accurateFiles(): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    listOf(io.github.namanwtf.kaon.ui.state.ReleaseFile(VoiceModels.ACCURATE_FILE, VoiceModels.ACCURATE_TAG))

/**
 * "Voice packs" (docs/VOICE.md): the switch ([KaonPrefs.voicePacks]; off, every language is dictated with Whisper as in 0.1.38),
 * then, while it is on, one card per pack that one of the user's languages can use (its languages and size; Download, progress
 * and Cancel, Remove, or "not available yet" while its release is not published), and a calm line naming the user's languages
 * that have no pack and stay on Whisper. A pack is downloadable once the speech model is on the phone, as the more accurate
 * voice: it is used next to it, for its own languages only.
 */
@Composable
internal fun VoicePacksCard(model: io.github.namanwtf.kaon.ui.components.PrefsModel, builtIn: BuiltInVoice) {
    val packs = builtIn.packs()
    val title = stringResource(R.string.ui_voice_packs_title)
    AnchoredSection(title) {
        SectionTitle(title)
        io.github.namanwtf.kaon.ui.components.SettingsGroup {
            io.github.namanwtf.kaon.ui.components.PrefSwitchRow(
                model, R.string.ui_voice_packs, io.github.namanwtf.kaon.settings.KaonPrefs::voicePacks, summary = R.string.ui_voice_packs_summary,
            )
        }
        if (!model.read { voicePacks }) return@AnchoredSection
        for (offer in packs.offers) VoicePackCard(builtIn, offer)
        if (packs.whisperOnly.isNotEmpty()) {
            io.github.namanwtf.kaon.ui.components.BodyNote(
                stringResource(R.string.ui_voice_packs_whisper, voiceLanguageNames(packs.whisperOnly)),
            )
        }
    }
}

@Composable
private fun VoicePackCard(builtIn: BuiltInVoice, offer: io.github.namanwtf.kaon.ui.state.VoicePackOffer) {
    val host = offer.host
    val state = host.state
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val names = voiceLanguageNames(offer.languages)
    var confirmRemove by rememberSaveable(offer.pack) { mutableStateOf(false) }
    val fetch = rememberFetch()
    val get = { fetch(host::download) }
    when (state) {
        SpeechModelState.Missing ->
            if (builtIn.speech.state is SpeechModelState.Ready) {
                AddonCard(stringResource(R.string.ui_voice_pack_offer, names, offer.megabytes) + whereToGet(offer.files), Glyph.MIC, primary, live) {
                    KaonTonalButton(fetchLabel(R.string.ui_voice_pack_download), get)
                }
            } else {
                AddonCard(stringResource(R.string.ui_voice_pack_needs_base, names, offer.megabytes), Glyph.INFO, calm, Modifier) {}
            }
        is SpeechModelState.Downloading -> {
            val fraction = state.fraction
            val text = if (fraction == null) stringResource(R.string.ui_vsetup_downloading_unknown)
            else stringResource(R.string.ui_voice_pack_downloading, names, (fraction * 100).toInt())
            AddonCard(text, Glyph.UPDATE, primary, live, below = {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }) { KaonTonalButton(stringResource(R.string.ui_vsetup_cancel), host::cancel) }
        }
        is SpeechModelState.Ready ->
            AddonCard(stringResource(R.string.ui_voice_pack_ready, names, "%.0f".format(state.bytes / 1_048_576.0)), Glyph.CHECK, good, live) {
                KaonTonalButton(stringResource(R.string.ui_voice_pack_remove), { confirmRemove = true })
            }
        is SpeechModelState.Failed ->
            if (state.error.kind == io.github.namanwtf.kaon.updater.ErrorKind.HTTP && state.error.detail == "404") {
                AddonCard(stringResource(R.string.ui_voice_pack_not_published, names), Glyph.INFO, calm, live) {
                    KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
            } else {
                val text = if (state.error.kind == io.github.namanwtf.kaon.updater.ErrorKind.STORAGE && state.error.detail == "space")
                    stringResource(R.string.ui_voice_pack_err_space, offer.megabytes) else speechErrorText(state)
                AddonCard(text, Glyph.INFO, bad, live) {
                    KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                    KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
            }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.ui_voice_pack_remove)) },
            text = { Text(stringResource(R.string.ui_voice_pack_remove_confirm, names, offer.megabytes)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_voice_model_remove_yes), {
                    confirmRemove = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), { confirmRemove = false }) },
        )
    }
}

/** Dictation languages' names in the phone's language ("Hindi, Hinglish": the Hinglish layout's is "Hinglish"), joined. */
@Composable
internal fun voiceLanguageNames(codes: List<String>): String {
    val hinglish = stringResource(R.string.ui_voice_packs_hinglish)
    return codes.joinToString { code ->
        if (code == io.github.namanwtf.kaon.dictation.SpeechPackCatalog.HINGLISH) hinglish
        else {
            // a `lang` key with a script or region ("sr-Latn", "zh-TW") is named with it: "Serbian (Latin)", "Chinese (Taiwan)"
            val locale = java.util.Locale.forLanguageTag(when (code) { "no" -> "nb"; "tl" -> "fil"; else -> code })
            (if ('-' in code) locale.displayName else locale.displayLanguage).ifEmpty { code }
        }
    }
}
