package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the about screen(s); the synonyms are in `res/values/strings_search_about.xml`. */
internal val aboutSettings: List<SettingEntry> = listOf(
    action(id = "about.source", route = Route.ABOUT, title = R.string.ui_about_source, summary = R.string.ui_about_source_summary, keywords = R.string.ui_kw_source),
    action(id = "about.licence", route = Route.ABOUT, title = R.string.ui_about_licence_text, summary = null, keywords = R.string.ui_kw_licence),
    action(id = "about.reset", route = Route.ABOUT, title = R.string.ui_about_reset, summary = R.string.ui_about_reset_summary, keywords = R.string.ui_kw_reset),
)
