package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of Settings, Stickers (docs/STICKERS.md); the synonyms are in `res/values/strings_search_stickers.xml`. */
internal val stickerSettings: List<SettingEntry> = listOf(
    page(id = "page.stickers", route = Route.STICKERS, title = R.string.ui_stickers_title, summary = R.string.ui_stickers_intro, keywords = R.string.ui_kw_page_stickers),
    setting(id = "stickers.switch", route = Route.STICKERS, title = R.string.ui_stickers_switch, summary = R.string.ui_stickers_switch_summary, keywords = R.string.ui_kw_stickers_switch, key = KaonPrefs.Keys.STICKERS),
    action(id = "stickers.download", route = Route.STICKERS, title = R.string.ui_stickers_section_pack, summary = R.string.ui_stickers_download_summary, keywords = R.string.ui_kw_stickers_download),
    action(id = "stickers.own", route = Route.STICKERS, title = R.string.ui_stickers_section_own, summary = R.string.ui_stickers_own_summary, keywords = R.string.ui_kw_stickers_own),
)
