package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.NavRow
import io.github.namanwtf.kaon.ui.components.SearchEntry
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.VoiceAddonState

@Composable
fun HomeScreen(
    model: PrefsModel,
    status: ImeStatus,
    voice: VoiceAddonState,
    voiceInstallable: Boolean,
    versionName: String,
    updateVersion: String? = null,
    /** Voice typing built in: whether its speech model is on the phone (null: the add-on's summary, as before). */
    voiceModelReady: Boolean? = null,
    /** How many translation languages are on the phone (0: none yet, the row says how to start). */
    translationLanguages: Int = 0,
    /** Writing help is downloaded (Settings, Writing help). */
    writingHelpReady: Boolean = false,
    /** "Kaon in <the phone's language>" (docs/TRANSLATIONS.md), when there is one to offer; null: Home as before. */
    translationOffer: (@Composable () -> Unit)? = null,
    onNavigate: (Route) -> Unit,
) {
    SettingsScaffold(
        title = stringResource(R.string.app_name),
        onBack = null,
        brandTitle = true,
    ) {
        BodyNote(stringResource(R.string.ui_home_tagline))
        Spacer(Modifier.height(8.dp))
        // Search comes first once Kaon is set up; while setup is unfinished its call to action stays the first thing on the screen
        if (status.ready) {
            SearchEntry(stringResource(R.string.ui_search_entry), { onNavigate(Route.SEARCH) })
            Spacer(Modifier.height(4.dp))
        }

        if (status.ready) {
            Callout(
                text = stringResource(R.string.ui_home_status_ready),
                glyph = Glyph.CHECK,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        } else {
            Callout(
                text = stringResource(if (status.enabled) R.string.ui_home_status_switch else R.string.ui_home_status_enable),
                glyph = Glyph.KEYBOARD,
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                action = { KaonButton(stringResource(R.string.ui_home_continue_setup), { onNavigate(Route.ONBOARDING) }) },
            )
            Spacer(Modifier.height(4.dp))
            SearchEntry(stringResource(R.string.ui_search_entry), { onNavigate(Route.SEARCH) })
        }
        Spacer(Modifier.height(8.dp))
        translationOffer?.invoke()

        val enabledCount = model.read { enabledLayouts.size }
        NavRow(Glyph.KEYBOARD, stringResource(R.string.ui_nav_typing), stringResource(R.string.ui_nav_typing_summary), { onNavigate(Route.TYPING) })
        NavRow(Glyph.GESTURE, stringResource(R.string.ui_nav_gestures), stringResource(R.string.ui_nav_gestures_summary), { onNavigate(Route.GESTURES) })
        NavRow(Glyph.PALETTE, stringResource(R.string.ui_nav_appearance), stringResource(R.string.ui_nav_appearance_summary), { onNavigate(Route.APPEARANCE) })
        NavRow(Glyph.GLOBE, stringResource(R.string.ui_nav_languages), stringResource(R.string.ui_nav_languages_summary, enabledCount), { onNavigate(Route.LANGUAGES) })
        NavRow(
            Glyph.MIC,
            stringResource(R.string.ui_nav_voice),
            stringResource(voiceSummary(voiceModelReady, voice, voiceInstallable, model.read { voiceUseAddon })),
            { onNavigate(Route.VOICE) },
        )
        NavRow(
            Glyph.GLOBE,
            stringResource(R.string.ui_nav_translate),
            if (translationLanguages > 0) stringResource(R.string.ui_nav_translate_ready, translationLanguages) else stringResource(R.string.ui_nav_translate_summary),
            { onNavigate(Route.TRANSLATION) },
        )
        NavRow(
            Glyph.PEN,
            stringResource(R.string.ui_nav_writing),
            stringResource(if (writingHelpReady) R.string.ui_nav_writing_ready else R.string.ui_nav_writing_summary),
            { onNavigate(Route.WRITING_HELP) },
        )
        NavRow(Glyph.SHIELD, stringResource(R.string.ui_nav_privacy), stringResource(R.string.ui_nav_privacy_summary), { onNavigate(Route.PRIVACY) })
        NavRow(Glyph.STATS, stringResource(R.string.ui_nav_stats), stringResource(R.string.ui_nav_stats_summary), { onNavigate(Route.STATS) })
        NavRow(
            Glyph.UPDATE,
            stringResource(R.string.ui_nav_updates),
            if (updateVersion != null) stringResource(R.string.ui_nav_updates_available, updateVersion) else stringResource(R.string.ui_nav_updates_summary),
            { onNavigate(Route.UPDATES) },
        )
        NavRow(Glyph.INFO, stringResource(R.string.ui_nav_about), stringResource(R.string.ui_nav_about_summary, versionName), { onNavigate(Route.ABOUT) })
    }
}

/**
 * The home row's line about voice typing. Built in ([modelReady] not null): "Ready" only when the speech model is on the
 * phone; without it the row always points at the download, also when an installed add-on is used for now ([addonChosen] on
 * the setup screen or in Settings, Voice typing), so the add-on never hides the built-in path. Null: the add-on's own line.
 */
@StringRes
fun voiceSummary(modelReady: Boolean?, voice: VoiceAddonState, voiceInstallable: Boolean, addonChosen: Boolean): Int = when (modelReady) {
    true -> R.string.ui_nav_voice_builtin_ready
    false ->
        if (addonChosen && voice == VoiceAddonState.READY) R.string.ui_nav_voice_builtin_addon else R.string.ui_nav_voice_builtin_setup
    null -> addonSummary(voice, voiceInstallable)
}

private fun addonSummary(voice: VoiceAddonState, voiceInstallable: Boolean): Int = when (voice) {
    VoiceAddonState.NOT_INSTALLED ->
        if (voiceInstallable) R.string.ui_nav_voice_not_installed else R.string.ui_nav_voice_unavailable
    VoiceAddonState.NEEDS_SETUP -> R.string.ui_nav_voice_needs_setup
    VoiceAddonState.READY -> R.string.ui_nav_voice_ready
    VoiceAddonState.UNTRUSTED -> R.string.ui_nav_voice_untrusted
}
