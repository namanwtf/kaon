package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The split keyboard rows of the appearance screen (see SplitKeyboardSection); synonyms in `strings_search_split.xml`. */
internal val splitSettings: List<SettingEntry> = listOf(
    // three choices under a heading: the heading is what the jump scrolls to
    setting(id = "appearance.split", route = Route.APPEARANCE, title = R.string.ui_ap_split, summary = R.string.ui_ap_split_summary, keywords = R.string.ui_kw_split, key = KaonPrefs.Keys.SPLIT_KEYBOARD),
    setting(id = "appearance.split_gap", route = Route.APPEARANCE, title = R.string.ui_ap_split_gap, summary = R.string.ui_ap_split_gap_summary, keywords = R.string.ui_kw_split_gap, key = KaonPrefs.Keys.SPLIT_GAP),
    setting(id = "appearance.split_repeat", route = Route.APPEARANCE, title = R.string.ui_ap_split_repeat, summary = R.string.ui_ap_split_repeat_summary, keywords = R.string.ui_kw_split_repeat, key = KaonPrefs.Keys.SPLIT_REPEAT_MIDDLE),
)
