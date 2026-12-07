package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups

/**
 * The theme gallery and its key and photo options (0.1.9), on their own page (Appearance links to it with its "All themes"
 * row); the synonyms are in `res/values/strings_search_themes.xml`. The ids keep the `appearance.` prefix they were born with.
 */
internal val themeSettings: List<SettingEntry> = listOf(
    page(id = "page.themes", route = Route.THEMES, title = R.string.ui_th_all, summary = R.string.ui_th_all_summary, keywords = R.string.ui_kw_page_themes),
    // the gallery is a grid of choices under a heading: the heading is what the jump scrolls to
    setting(id = "appearance.gallery", route = Route.THEMES, title = R.string.ui_th_gallery, summary = R.string.ui_th_gallery_summary, keywords = R.string.ui_kw_gallery, key = KaonPrefs.Keys.KEYBOARD_THEME),
    setting(id = "appearance.key_borders", route = Route.THEMES, title = R.string.ui_th_borders, summary = R.string.ui_th_borders_summary, keywords = R.string.ui_kw_key_borders, key = KaonPrefs.Keys.KEY_BORDERS),
    setting(id = "appearance.key_corners", route = Route.THEMES, title = R.string.ui_th_corners, summary = R.string.ui_th_search_corners, keywords = R.string.ui_kw_key_corners, key = KaonPrefs.Keys.KEY_CORNERS),
    setting(id = "appearance.key_gap", route = Route.THEMES, title = R.string.ui_th_gap, summary = R.string.ui_th_search_gap, keywords = R.string.ui_kw_key_gap, key = KaonPrefs.Keys.KEY_GAP),
    action(id = "appearance.photo_choose", route = Route.THEMES, title = R.string.ui_th_photo_choose, summary = R.string.ui_th_photo_choose_summary, keywords = R.string.ui_kw_photo_choose, group = SettingGroups.APPEARANCE_PHOTO),
    setting(id = "appearance.photo_dim", route = Route.THEMES, title = R.string.ui_th_photo_dim, summary = R.string.ui_th_search_dim, keywords = R.string.ui_kw_photo_dim, key = KaonPrefs.Keys.PHOTO_DIM, group = SettingGroups.APPEARANCE_PHOTO),
    setting(id = "appearance.photo_blur", route = Route.THEMES, title = R.string.ui_th_photo_blur, summary = R.string.ui_th_search_blur, keywords = R.string.ui_kw_photo_blur, key = KaonPrefs.Keys.PHOTO_BLUR, group = SettingGroups.APPEARANCE_PHOTO),
)
