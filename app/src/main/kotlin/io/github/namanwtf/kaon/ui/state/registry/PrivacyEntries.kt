package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the privacy screen(s); the synonyms are in `res/values/strings_search_privacy.xml`. */
internal val privacySettings: List<SettingEntry> = listOf(
    setting(id = "privacy.incognito", route = Route.PRIVACY, title = R.string.ui_priv_incognito, summary = R.string.ui_priv_incognito_summary, keywords = R.string.ui_kw_incognito, key = KaonPrefs.Keys.INCOGNITO_FORCE),
    setting(id = "privacy.clipboard_suggest", route = Route.PRIVACY, title = R.string.ui_clipboard_suggest, summary = R.string.ui_clipboard_suggest_summary, keywords = R.string.ui_kw_clipboard_suggest, key = KaonPrefs.Keys.CLIPBOARD_SUGGEST),
    action(id = "privacy.clear", route = Route.PRIVACY, title = R.string.ui_priv_clear, summary = R.string.ui_priv_clear_summary, keywords = R.string.ui_kw_clear),
    action(id = "privacy.export", route = Route.PRIVACY, title = R.string.ui_priv_export, summary = R.string.ui_priv_export_summary, keywords = R.string.ui_kw_export),
    action(id = "privacy.import", route = Route.PRIVACY, title = R.string.ui_priv_import, summary = R.string.ui_priv_import_summary, keywords = R.string.ui_kw_import),
)
