package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the typing stats screen; the synonyms are in `res/values/strings_search_stats.xml`. The counting switch is kept by the stats store (its own file), not by a preference key, so it is written as an action. */
internal val statsSettings: List<SettingEntry> = listOf(
    page(id = "page.stats", route = Route.STATS, title = R.string.ui_nav_stats, summary = R.string.ui_nav_stats_summary, keywords = R.string.ui_kw_page_stats),
    action(id = "stats.count", route = Route.STATS, title = R.string.ui_stats_switch, summary = R.string.ui_stats_switch_summary, keywords = R.string.ui_kw_stats_count),
    action(id = "stats.reset", route = Route.STATS, title = R.string.ui_stats_reset, summary = R.string.ui_stats_reset_summary, keywords = R.string.ui_kw_stats_reset),
)
