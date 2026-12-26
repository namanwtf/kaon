package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.BackgroundFacts

/**
 * "What Kaon does in the background": a plain list of what runs and what can reach where. Everything in the lists comes from
 * [BackgroundFacts], which tests hold against the manifest and the sources.
 */
@Composable
fun BackgroundScreen(onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.ui_bg_title), onBack) {
        Callout(
            text = stringResource(R.string.ui_bg_headline),
            glyph = Glyph.SHIELD,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        SectionTitle(stringResource(R.string.ui_bg_section_permissions))
        BodyNote(stringResource(R.string.ui_bg_permissions_intro, BackgroundFacts.permissions.size))
        SettingsGroup {
            BackgroundFacts.permissions.forEachIndexed { i, p ->
                if (i > 0) RowDivider()
                FactRow(stringResource(p.title), stringResource(p.what), code = p.name)
            }
        }

        SectionTitle(stringResource(R.string.ui_bg_section_network))
        SettingsGroup {
            if (Edition.OFFLINE) {
                // the offline edition: no internet permission at all, so nothing can go online
                Point(OfflineWords.backgroundNetwork)
            } else {
                Point(R.string.ui_bg_net_update)
                RowDivider()
                Point(R.string.ui_bg_net_hosts, BackgroundFacts.updateHosts.joinToString(", "))
                RowDivider()
                Point(R.string.ui_bg_net_option)
                RowDivider()
                Point(R.string.ui_bg_net_never_sent)
            }
            RowDivider()
            Point(R.string.ui_bg_net_keyboard)
        }

        SectionTitle(stringResource(R.string.ui_bg_section_runs))
        BodyNote(stringResource(R.string.ui_bg_runs_intro))
        SettingsGroup {
            BackgroundFacts.components.forEachIndexed { i, c ->
                if (i > 0) RowDivider()
                FactRow(stringResource(c.title), stringResource(c.what))
            }
            RowDivider()
            FactRow(stringResource(R.string.ui_bg_install_title), stringResource(R.string.ui_bg_install_what))
        }

        SectionTitle(stringResource(R.string.ui_bg_section_never))
        SettingsGroup {
            BackgroundFacts.never.forEachIndexed { i, n ->
                if (i > 0) RowDivider()
                Point(n.text)
            }
        }

        SectionTitle(stringResource(R.string.ui_bg_section_voice))
        SettingsGroup {
            Point(R.string.ui_bg_voice_separate)
            RowDivider()
            Point(R.string.ui_bg_voice_connect)
        }

        SectionTitle(stringResource(R.string.ui_bg_section_data))
        SettingsGroup {
            Point(R.string.ui_bg_data_learned, BackgroundFacts.LEARNED_FOLDER)
            RowDivider()
            Point(R.string.ui_bg_data_when)
            RowDivider()
            Point(R.string.ui_bg_data_backup)
            RowDivider()
            Point(R.string.ui_bg_data_clear)
            RowDivider()
            Point(R.string.ui_bg_data_sees)
        }

        SectionTitle(stringResource(R.string.ui_bg_section_check))
        SettingsGroup {
            Point(R.string.ui_bg_check_android)
            RowDivider()
            Point(R.string.ui_bg_check_build)
        }
    }
}

/** A title, a sentence under it and, when there is one, the technical name in small type. */
@Composable
private fun FactRow(title: String, what: String, code: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(what, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (code != null) Text(code, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One plain sentence with a tick. */
@Composable
private fun Point(@StringRes text: Int, vararg args: Any) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        GlyphIcon(Glyph.CHECK, MaterialTheme.colorScheme.tertiary)
        Text(stringResource(text, *args), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
