package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the privacy screen(s); the synonyms are in `res/values/strings_search_privacy.xml`. */
internal val privacySettings: List<SettingEntry> = listOf(
    setting(id = "privacy.incognito", route = Route.PRIVACY, title = R.string.ui_priv_incognito, summary = R.string.ui_priv_incognito_summary, keywords = R.string.ui_kw_incognito, key = KaonPrefs.Keys.INCOGNITO_FORCE),
    setting(id = "privacy.clipboard_suggest", route = Route.PRIVACY, title = R.string.ui_clipboard_suggest, summary = R.string.ui_clipboard_suggest_summary, keywords = R.string.ui_kw_clipboard_suggest, key = KaonPrefs.Keys.CLIPBOARD_SUGGEST),
    setting(id = "privacy.before_unlock", route = Route.PRIVACY, title = R.string.ui_before_unlock, summary = R.string.ui_before_unlock_summary, keywords = R.string.ui_kw_before_unlock, key = KaonPrefs.Keys.WORK_BEFORE_UNLOCK),
    setting(id = "privacy.spell_accept_learned", route = Route.PRIVACY, title = R.string.ui_spell_accept_learned, summary = R.string.ui_spell_accept_learned_summary, keywords = R.string.ui_kw_spell_accept_learned, key = KaonPrefs.Keys.SPELL_ACCEPT_LEARNED),
    setting(id = "privacy.clipboard_history", route = Route.PRIVACY, title = R.string.ui_clipboard_history, summary = R.string.ui_clipboard_history_summary, keywords = R.string.ui_kw_clipboard_history, key = KaonPrefs.Keys.CLIPBOARD_HISTORY),
    setting(id = "privacy.clipboard_history_keep", route = Route.PRIVACY, title = R.string.ui_clipboard_history_keep, summary = null, keywords = R.string.ui_kw_clipboard_history_keep, key = KaonPrefs.Keys.CLIPBOARD_HISTORY_KEEP, revealedBy = SettingEntry.Reveal("privacy.clipboard_history", KaonPrefs::clipboardHistory)),
    setting(id = "privacy.learn_personal", route = Route.PRIVACY, title = R.string.ui_personal_learn, summary = R.string.ui_personal_learn_summary, keywords = R.string.ui_kw_learn_personal, key = KaonPrefs.Keys.LEARN_PERSONAL),
    action(id = "privacy.personal_delete", route = Route.PRIVACY, title = R.string.ui_personal_delete, summary = R.string.ui_personal_delete_summary, keywords = R.string.ui_kw_personal_delete),
    action(id = "privacy.clear", route = Route.PRIVACY, title = R.string.ui_priv_clear, summary = R.string.ui_priv_clear_summary, keywords = R.string.ui_kw_clear),
    action(id = "privacy.export", route = Route.PRIVACY, title = R.string.ui_priv_export, summary = R.string.ui_priv_export_summary, keywords = R.string.ui_kw_export),
    action(id = "privacy.import", route = Route.PRIVACY, title = R.string.ui_priv_import, summary = R.string.ui_priv_import_summary, keywords = R.string.ui_kw_import),
)
