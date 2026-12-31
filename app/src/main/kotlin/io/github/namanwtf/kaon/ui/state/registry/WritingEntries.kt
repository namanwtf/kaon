package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of Settings, Writing help (docs/WRITING_HELP.md); the synonyms are in `res/values/strings_search_writing.xml`. */
internal val writingSettings: List<SettingEntry> = listOf(
    page(id = "page.writing", route = Route.WRITING_HELP, title = R.string.ui_nav_writing, summary = R.string.ui_writing_intro, keywords = R.string.ui_kw_page_writing),
    setting(id = "writing.button", route = Route.WRITING_HELP, title = R.string.ui_writing_button, summary = R.string.ui_writing_button_summary, keywords = R.string.ui_kw_writing_button, key = KaonPrefs.Keys.WRITING_HELP_BUTTON),
    setting(id = "writing.before_download", route = Route.WRITING_HELP, title = R.string.ui_writing_before_download, summary = R.string.ui_writing_before_download_summary, keywords = R.string.ui_kw_writing_before_download, key = KaonPrefs.Keys.WRITING_BUTTON_BEFORE_DOWNLOAD),
    setting(id = "writing.show_changes", route = Route.WRITING_HELP, title = R.string.ui_writing_show_changes, summary = R.string.ui_writing_show_changes_summary, keywords = R.string.ui_kw_writing_show_changes, key = KaonPrefs.Keys.WRITING_SHOW_CHANGES),
    setting(id = "writing.try_again", route = Route.WRITING_HELP, title = R.string.ui_writing_try_again, summary = R.string.ui_writing_try_again_summary, keywords = R.string.ui_kw_writing_try_again, key = KaonPrefs.Keys.WRITING_TRY_AGAIN),
    setting(id = "writing.check_suggestions", route = Route.WRITING_HELP, title = R.string.ui_writing_check_suggestions, summary = R.string.ui_writing_check_suggestions_summary, keywords = R.string.ui_kw_writing_check_suggestions, key = KaonPrefs.Keys.WRITING_CHECK_SUGGESTIONS),
    setting(id = "writing.selection_first", route = Route.WRITING_HELP, title = R.string.ui_writing_selection_first, summary = R.string.ui_writing_selection_first_summary, keywords = R.string.ui_kw_writing_selection_first, key = KaonPrefs.Keys.WRITING_SELECTION_FIRST),
    action(id = "writing.download", route = Route.WRITING_HELP, title = R.string.ui_writing_section_download, summary = R.string.ui_writing_download_summary, keywords = R.string.ui_kw_writing_download),
)
