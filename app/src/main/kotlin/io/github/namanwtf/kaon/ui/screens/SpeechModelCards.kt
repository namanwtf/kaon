package io.github.namanwtf.kaon.ui.screens

import androidx.compose.material3.AlertDialog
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
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.DisclosureGroup
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.SettingGroups
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.VoicePackOffer
import io.github.namanwtf.kaon.ui.state.VoicePacks
import io.github.namanwtf.kaon.ui.state.VoicePlan
import io.github.namanwtf.kaon.updater.ErrorKind

// Settings, Voice typing (docs/VOICE.md, "Downloads"): one card, "Voice typing for your languages", that says what is on the
// phone and offers the one download Kaon recommends for the user's languages ([VoicePlan]), and under it, folded away, "More
// voice options": a row per download (the speech model, each voice pack, the more accurate voice) with its one action, and the
// "Use voice packs" switch. Nothing here goes online by itself: only a button does, on a tap.

/** The cards about the engine itself, above the downloads: it is off after a crash on this phone (with Try again). */
@Composable
internal fun VoiceEngineCard(builtIn: BuiltInVoice) {
    if (!builtIn.engineOff) return
    val colors = MaterialTheme.colorScheme
    AddonCard(
        stringResource(R.string.ui_voice_engine_off_title) + "\n" + stringResource(R.string.ui_voice_engine_off_body),
        Glyph.INFO,
        colors.errorContainer to colors.onErrorContainer,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) { KaonButton(stringResource(R.string.ui_voice_engine_off_retry), builtIn.onRetryEngine) }
}

/** While Kaon may not use the microphone yet: a calm card that asks for it (the setup screen asks Android). */
@Composable
internal fun VoiceMicCard(builtIn: BuiltInVoice) {
    if (builtIn.micGranted) return
    val colors = MaterialTheme.colorScheme
    AddonCard(stringResource(R.string.ui_voice_mic_needed), Glyph.MIC, colors.surfaceContainer to colors.onSurface, Modifier) {
        KaonTonalButton(stringResource(R.string.ui_voice_mic_allow), builtIn.onAllowMic)
    }
}

/** The plan of the screen: what Kaon recommends for the user's languages, with the switches as they are now. */
@Composable
internal fun rememberVoicePlan(model: PrefsModel, speech: SpeechModelHost, packs: VoicePacks): VoicePlan =
    VoicePlan.of(speech, packs, packsOn = model.read { voicePacks }, detectLanguage = model.read { voiceAutoLanguage })

/**
 * "Voice typing for your languages": one card. Missing: one line and one Download button with the size of everything the
 * user's languages need (shared files once). Downloading: how far, with Cancel. Stopped: why, with Try again. All there: a calm
 * "Ready" line and Manage, which opens "More voice options".
 */
@Composable
internal fun VoiceLanguagesCard(model: PrefsModel, builtIn: BuiltInVoice) {
    val packs = builtIn.packs()
    val plan = rememberVoicePlan(model, builtIn.speech, packs)
    val speech = builtIn.speech.state
    val colors = MaterialTheme.colorScheme
    val fetch = rememberFetch()
    val disclosure = LocalDisclosure.current
    val title = stringResource(R.string.ui_vsetup_packs_title)
    val running = plan.running
    val failed = plan.failed
    val anchor = Modifier.settingAnchor(title)
    when {
        running.isNotEmpty() -> DownloadPlanCard(
            title, planProgressText(plan), Glyph.UPDATE, colors.secondaryContainer to colors.onSecondaryContainer,
            listOf(DownloadAction(stringResource(R.string.ui_vsetup_cancel), { running.forEach { it.host.cancel() } })),
            busy = true, progress = plan.fraction, modifier = anchor,
        )
        failed != null -> DownloadPlanCard(
            title, planErrorText(failed), Glyph.INFO, colors.errorContainer to colors.onErrorContainer,
            listOfNotNull(
                DownloadAction(fetchLabel(R.string.ui_upd_try_again), { fetch { plan.get.forEach { if (!it.host.state.busy) it.host.download() } } }, primary = true)
                    .takeIf { !notPublished(failed.host.state) },
                DownloadAction(stringResource(R.string.ui_upd_dismiss), { plan.get.forEach { if (it.host.state is SpeechModelState.Failed) it.host.dismiss() } }),
            ),
            modifier = anchor,
        )
        plan.ready -> DownloadPlanCard(
            title, planReadyText(plan), Glyph.CHECK, colors.tertiaryContainer to colors.onTertiaryContainer,
            listOf(DownloadAction(stringResource(R.string.ui_voice_plan_manage), { disclosure.setOpen(SettingGroups.VOICE_MORE, true) }, quiet = true)),
            modifier = anchor,
        )
        else -> DownloadPlanCard(
            title, planMissingText(plan, speech), Glyph.MIC, colors.secondaryContainer to colors.onSecondaryContainer,
            listOf(DownloadAction(planButtonLabel(plan.megabytes), { fetch { plan.get.forEach { if (!it.host.state.busy) it.host.download() } } }, primary = true)),
            note = whereToGet(planFiles(plan)).trim(), modifier = anchor,
        )
    }
}

/** The label of the one Download button: "Download (45 MB)" ("Import files (45 MB)" in the offline edition). */
@Composable
internal fun planButtonLabel(megabytes: Int): String = stringResource(R.string.ui_voice_plan_button, fetchLabel(R.string.ui_vsetup_download), megabytes)

/** The files of what the plan still needs, as the offline edition names them (none in the standard edition's build). */
internal fun planFiles(plan: VoicePlan): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    plan.get.flatMap { if (it is VoicePlan.Item.Pack) it.offer.files else speechFiles() }.distinct()

@Composable
private fun planNames(codes: List<String>): String? = codes.takeIf { it.isNotEmpty() }?.let { voiceLanguageNames(it) }

@Composable
internal fun planMissingText(plan: VoicePlan, speech: SpeechModelState): String {
    if (plan.onlyBetter(speech)) return stringResource(R.string.ui_voice_plan_better, planNames(plan.missingFor).orEmpty())
    val missing = planNames(plan.missingFor)
    return when {
        // everything but "Detect the language" works with the packs on the phone
        missing == null && plan.languages.isNotEmpty() -> stringResource(R.string.ui_voice_plan_detect)
        missing == null -> stringResource(R.string.ui_voice_plan_missing_any)
        else -> stringResource(R.string.ui_voice_plan_missing, missing)
    }
}

@Composable
private fun planReadyText(plan: VoicePlan): String =
    planNames(plan.languages)?.let { stringResource(R.string.ui_voice_plan_ready, it) } ?: stringResource(R.string.ui_voice_plan_ready_any)

@Composable
internal fun planProgressText(plan: VoicePlan): String {
    val langs = planNames(plan.missingFor) ?: planNames(plan.languages)
    val fraction = plan.fraction
    return when {
        langs == null && fraction == null -> stringResource(R.string.ui_voice_row_downloading_unknown)
        langs == null -> stringResource(R.string.ui_voice_row_downloading, (fraction!! * 100).toInt())
        fraction == null -> stringResource(R.string.ui_voice_plan_downloading_unknown, langs)
        else -> stringResource(R.string.ui_voice_plan_downloading, langs, (fraction * 100).toInt())
    }
}

private fun notPublished(state: SpeechModelState): Boolean =
    state is SpeechModelState.Failed && state.error.kind == ErrorKind.HTTP && state.error.detail == "404"

/** Why a recommended download stopped, in one plain sentence. */
@Composable
internal fun planErrorText(item: VoicePlan.Item): String {
    val state = item.host.state as SpeechModelState.Failed
    if (item is VoicePlan.Item.Pack) {
        val names = voiceLanguageNames(item.offer.languages)
        if (notPublished(state)) return stringResource(R.string.ui_voice_pack_not_published, names)
        if (state.error.kind == ErrorKind.STORAGE && state.error.detail == "space") return stringResource(R.string.ui_voice_pack_err_space, item.offer.megabytes)
    }
    return speechErrorText(state)
}

/**
 * "More voice options", folded away (the state is remembered; settings search opens it): one row per download with its one
 * action (Download, Cancel, Remove after a confirmation, Try again), the languages no voice pack serves, and the "Use voice
 * packs" switch ([KaonPrefs.voicePacks], unchanged: off, every language is dictated with the speech model as in 0.1.38).
 */
@Composable
internal fun MoreVoiceOptions(model: PrefsModel, builtIn: BuiltInVoice) {
    val packs = builtIn.packs()
    val packsOn = model.read { voicePacks }
    DisclosureGroup(
        id = SettingGroups.VOICE_MORE,
        title = stringResource(R.string.ui_voice_more_title),
        summary = stringResource(R.string.ui_voice_more_summary),
    ) {
        SettingsGroup {
            SpeechModelRow(builtIn)
            if (packsOn) {
                for (offer in packs.offers) {
                    RowDivider()
                    VoicePackRow(offer, packs, builtIn.speech.state)
                }
            }
            if (VoiceModels.ACCURATE_OFFERED) {
                RowDivider()
                AccurateVoiceRow(builtIn)
            }
        }
        if (packsOn && packs.whisperOnly.isNotEmpty()) BodyNote(stringResource(R.string.ui_voice_packs_whisper, voiceLanguageNames(packs.whisperOnly)))
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_voice_packs, KaonPrefs::voicePacks, summary = R.string.ui_voice_packs_summary_short)
        }
    }
}

/** What a download row says and does in each state; [missing] and [onGet] for the state before the tap. */
@Composable
private fun SpeechPartRow(
    title: String,
    host: SpeechModelHost,
    missing: String,
    getLabel: String,
    removeLabel: String,
    onRemove: () -> Unit,
    files: List<io.github.namanwtf.kaon.ui.state.ReleaseFile>,
    canGet: Boolean = true,
    spaceText: String? = null,
    notPublishedText: String = stringResource(R.string.ui_voice_row_not_published),
) {
    val fetch = rememberFetch()
    val get = { fetch(host::download) }
    when (val state = host.state) {
        SpeechModelState.Missing -> DownloadPartRow(
            title, missing,
            if (canGet) listOf(DownloadAction(fetchLabel(R.string.ui_vsetup_download), get, getLabel)) else emptyList(),
            note = if (canGet) whereToGet(files) else null,
        )
        is SpeechModelState.Downloading -> {
            val fraction = state.fraction
            DownloadPartRow(
                title,
                if (fraction == null) stringResource(R.string.ui_voice_row_downloading_unknown) else stringResource(R.string.ui_voice_row_downloading, (fraction * 100).toInt()),
                listOf(DownloadAction(stringResource(R.string.ui_vsetup_cancel), host::cancel)),
                busy = true, progress = fraction,
            )
        }
        is SpeechModelState.Ready -> DownloadPartRow(
            title, stringResource(R.string.ui_voice_row_ready, "%.0f".format(state.bytes / 1_048_576.0)),
            listOf(DownloadAction(stringResource(R.string.ui_voice_model_remove_yes), onRemove, removeLabel)),
        )
        is SpeechModelState.Failed ->
            if (notPublished(state)) {
                DownloadPartRow(title, notPublishedText, listOf(DownloadAction(stringResource(R.string.ui_upd_dismiss), host::dismiss)))
            } else {
                val text = if (spaceText != null && state.error.kind == ErrorKind.STORAGE && state.error.detail == "space") spaceText else speechErrorText(state)
                DownloadPartRow(
                    title, text,
                    listOf(
                        DownloadAction(fetchLabel(R.string.ui_upd_try_again), get),
                        DownloadAction(stringResource(R.string.ui_upd_dismiss), host::dismiss),
                    ),
                    note = whereToGet(files),
                )
            }
    }
}

@Composable
private fun SpeechModelRow(builtIn: BuiltInVoice) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    SpeechPartRow(
        stringResource(R.string.ui_voice_section_model), builtIn.speech,
        missing = stringResource(R.string.ui_voice_row_model, VoiceModels.APPROX_MEGABYTES),
        getLabel = stringResource(R.string.ui_voice_model_download),
        removeLabel = stringResource(R.string.ui_voice_model_remove),
        onRemove = { confirm = true },
        files = speechFiles(),
        notPublishedText = stringResource(R.string.ui_vsetup_err_missing),
    )
    if (confirm) {
        val withAccurate = builtIn.accurate.state is SpeechModelState.Ready
        RemoveDialog(
            stringResource(R.string.ui_voice_model_remove),
            stringResource(if (withAccurate) R.string.ui_voice_model_remove_confirm_accurate else R.string.ui_voice_model_remove_confirm, VoiceModels.APPROX_MEGABYTES),
            onYes = builtIn.speech::remove, onDone = { confirm = false },
        )
    }
}

/** A pack's size on its own row: with the engine and voice detectors while no other pack brought them (less what the speech model shares). */
private fun packMegabytes(offer: VoicePackOffer, packs: VoicePacks, speech: SpeechModelState): Int {
    if (packs.offers.any { it !== offer && it.host.state is SpeechModelState.Ready }) return offer.ownMegabytes
    return offer.megabytes - if (speech is SpeechModelState.Ready) offer.sharedWithModelMegabytes else 0
}

@Composable
private fun VoicePackRow(offer: VoicePackOffer, packs: VoicePacks, speech: SpeechModelState) {
    val names = voiceLanguageNames(offer.languages)
    var confirm by rememberSaveable(offer.pack) { mutableStateOf(false) }
    SpeechPartRow(
        stringResource(R.string.ui_voice_row_pack, names), offer.host,
        missing = stringResource(R.string.ui_voice_row_pack_missing, packMegabytes(offer, packs, speech)),
        getLabel = fetchLabel(R.string.ui_voice_pack_download) + ", " + names,
        removeLabel = stringResource(R.string.ui_voice_pack_remove) + ", " + names,
        onRemove = { confirm = true },
        files = offer.files,
        spaceText = stringResource(R.string.ui_voice_pack_err_space, offer.megabytes),
    )
    if (confirm) {
        RemoveDialog(
            stringResource(R.string.ui_voice_pack_remove),
            stringResource(R.string.ui_voice_pack_remove_confirm, names, offer.megabytes),
            onYes = offer.host::remove, onDone = { confirm = false },
        )
    }
}

/**
 * "More accurate voice": the optional larger speech model ([BuiltInVoice.accurate]), offered only when this build pins one
 * ([VoiceModels.ACCURATE_OFFERED]) and downloadable once the base model is on the phone (it is used in its place, never alone).
 */
@Composable
internal fun AccurateVoiceRow(builtIn: BuiltInVoice) {
    if (!VoiceModels.ACCURATE_OFFERED) return
    val mb = VoiceModels.ACCURATE_MEGABYTES
    val base = builtIn.speech.state is SpeechModelState.Ready
    var confirm by rememberSaveable { mutableStateOf(false) }
    SpeechPartRow(
        stringResource(R.string.ui_voice_accurate_title), builtIn.accurate,
        missing = stringResource(if (base) R.string.ui_voice_row_accurate_missing else R.string.ui_voice_row_accurate_needs, mb),
        getLabel = stringResource(R.string.ui_voice_accurate_download),
        removeLabel = stringResource(R.string.ui_voice_accurate_remove),
        onRemove = { confirm = true },
        files = accurateFiles(),
        canGet = base,
        spaceText = stringResource(R.string.ui_voice_accurate_err_space, mb),
    )
    if (confirm) {
        RemoveDialog(
            stringResource(R.string.ui_voice_accurate_remove), stringResource(R.string.ui_voice_accurate_remove_confirm, mb),
            onYes = builtIn.accurate::remove, onDone = { confirm = false },
        )
    }
}

@Composable
private fun RemoveDialog(title: String, text: String, onYes: () -> Unit, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { KaonTextButton(stringResource(R.string.ui_voice_model_remove_yes), { onDone(); onYes() }) },
        dismissButton = { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), onDone) },
    )
}

/** Voice typing's two model files as the offline edition names them: assets of the release voice-models-1. */
internal fun speechFiles(): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    listOf(io.github.namanwtf.kaon.updater.VoiceModelSource.SPEECH, io.github.namanwtf.kaon.updater.VoiceModelSource.VAD)
        .map { io.github.namanwtf.kaon.ui.state.ReleaseFile(it, io.github.namanwtf.kaon.updater.VoiceModelSource.TAG) }

/** The more accurate model's file as the offline edition names it: the asset of the release its catalog names (voicemodels.tsv). */
internal fun accurateFiles(): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    listOf(io.github.namanwtf.kaon.ui.state.ReleaseFile(VoiceModels.ACCURATE_FILE, VoiceModels.ACCURATE_TAG))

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
