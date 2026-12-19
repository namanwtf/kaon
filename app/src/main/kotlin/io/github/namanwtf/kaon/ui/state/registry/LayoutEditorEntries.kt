package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/**
 * The registry lines of Settings, Languages, Your own layouts (docs/MULTILANGUAGE.md, "Your own layouts"): no preference of its
 * own, the layouts are files. The synonyms, the page's only, are in `res/values/strings_search_layout_editor.xml`.
 */
internal val layoutEditorSettings: List<SettingEntry> = listOf(
    page(id = "page.custom_layouts", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_title, summary = null, keywords = R.string.ui_kw_page_custom_layouts),
    action(id = "layouteditor.new", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_new, summary = null, keywords = null),
    action(id = "layouteditor.import", route = Route.CUSTOM_LAYOUTS, title = R.string.ui_cl_import, summary = null, keywords = null),
)
