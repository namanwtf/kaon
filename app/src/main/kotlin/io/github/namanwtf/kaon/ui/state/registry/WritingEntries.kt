package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of Settings, Writing help (docs/WRITING_HELP.md); the synonyms are in `res/values/strings_search_writing.xml`. */
internal val writingSettings: List<SettingEntry> = listOf(
    page(id = "page.writing", route = Route.WRITING_HELP, title = R.string.ui_nav_writing, summary = R.string.ui_writing_intro, keywords = R.string.ui_kw_page_writing),
    setting(id = "writing.button", route = Route.WRITING_HELP, title = R.string.ui_writing_button, summary = R.string.ui_writing_button_summary, keywords = R.string.ui_kw_writing_button, key = KaonPrefs.Keys.WRITING_HELP_BUTTON),
    action(id = "writing.download", route = Route.WRITING_HELP, title = R.string.ui_writing_section_download, summary = R.string.ui_writing_download_summary, keywords = R.string.ui_kw_writing_download),
)
