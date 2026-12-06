package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.UiPrefs

/** The registry lines of the updates screen(s); the synonyms are in `res/values/strings_search_updates.xml`. */
internal val updatesSettings: List<SettingEntry> = listOf(
    setting(id = "updates.auto", route = Route.UPDATES, title = R.string.ui_upd_auto, summary = R.string.ui_upd_auto_summary, keywords = R.string.ui_kw_updates_auto, key = UiPrefs.KEY_CHECK_UPDATES_ON_OPEN),
)
