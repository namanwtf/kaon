package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/**
 * The registry lines of Settings, Languages, Your own layouts (docs/MULTILANGUAGE.md, "Your own layouts"): no preference of its
 * own, the layouts are files. The synonyms are in `res/values/strings_search_layout_editor.xml`.
 */
internal val layoutEditorSettings: List<SettingEntry> = listOf(
    page(id = "page.custom_layouts", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_title, summary = R.string.ui_cl_open_summary, keywords = R.string.ui_kw_page_custom_layouts),
    action(id = "layouteditor.new", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_new, summary = R.string.ui_cl_new_summary, keywords = R.string.ui_kw_cl_new),
    action(id = "layouteditor.import", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_import, summary = R.string.ui_cl_import_summary, keywords = R.string.ui_kw_cl_import),
)
