package io.github.namanwtf.kaon.ui

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingsRegistry

/**
 * Every stored preference and the settings control that edits it: the screen it is on and the text that control (or its
 * heading) shows. It is derived from [SettingsRegistry], the one list of settings, so there is nothing to keep in step by
 * hand: [setUp] puts the prefs in the state in which the control is visible (some rows are revealed by another switch).
 * A preference key without a registry entry fails [PrefControlCoverageTest]; an entry whose control is not on its screen
 * fails the Robolectric check in [PrefControlsRenderTest].
 */
class PrefControl(
    val key: String,
    val route: Route,
    @StringRes val label: Int,
    val setUp: KaonPrefs.() -> Unit = {},
)

val PREF_CONTROLS: List<PrefControl> = SettingsRegistry.entries.mapNotNull { e ->
    val key = e.prefKey ?: return@mapNotNull null
    val reveal = e.revealedBy
    PrefControl(key, e.route, e.anchorRes ?: e.title, if (reveal == null) ({}) else ({ reveal.prop.set(this, true) }))
}
