package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The comfort rows (ui/screens/ComfortRows.kt) on four screens; synonyms in `strings_search_comfort.xml`. */
internal val comfortSettings: List<SettingEntry> = listOf(
    setting(id = "appearance.label_size", route = Route.APPEARANCE, title = R.string.ui_ap_label_size, summary = R.string.ui_ap_label_size_summary, keywords = R.string.ui_kw_label_size, key = KaonPrefs.Keys.KEY_LABEL_SIZE),
    setting(id = "appearance.light_mode", route = Route.APPEARANCE, title = R.string.ui_ap_light, summary = R.string.ui_ap_light_summary, keywords = R.string.ui_kw_light_mode, key = KaonPrefs.Keys.LIGHT_MODE),
    setting(id = "typing.emoji_local_search", route = Route.TYPING, title = R.string.ui_emoji_local_search, summary = R.string.ui_emoji_local_search_summary, keywords = R.string.ui_kw_emoji_local_search, key = KaonPrefs.Keys.EMOJI_LOCAL_SEARCH),
    setting(id = "typing.kaomoji_tab", route = Route.TYPING, title = R.string.ui_kaomoji_tab, summary = R.string.ui_kaomoji_tab_summary, keywords = R.string.ui_kw_kaomoji, key = KaonPrefs.Keys.KAOMOJI_TAB),
    setting(id = "languages.remember_app_language", route = Route.LANGUAGES, title = R.string.ui_lang_per_app, summary = R.string.ui_lang_per_app_summary, keywords = R.string.ui_kw_app_language, key = KaonPrefs.Keys.REMEMBER_APP_LANGUAGE),
    action(id = "languages.forget_app_languages", route = Route.LANGUAGES, title = R.string.ui_lang_per_app_forget, summary = null, keywords = R.string.ui_kw_app_language_forget),
    action(id = "privacy.settings_save", route = Route.PRIVACY, title = R.string.ui_backup_save, summary = R.string.ui_backup_save_summary, keywords = R.string.ui_kw_backup_save),
    action(id = "privacy.settings_restore", route = Route.PRIVACY, title = R.string.ui_backup_restore, summary = R.string.ui_backup_restore_summary, keywords = R.string.ui_kw_backup_restore),
)
