package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the toolbar and emoji settings (on the typing screen); the synonyms are in `res/values/strings_search_emoji.xml`. */
internal val emojiSettings: List<SettingEntry> = listOf(
    setting(id = "typing.toolbar_button", route = Route.TYPING, title = R.string.ui_toolbar_button, summary = R.string.ui_toolbar_button_summary, keywords = R.string.ui_kw_toolbar_button, key = KaonPrefs.Keys.TOOLBAR_BUTTON),
    setting(id = "typing.emoji_key", route = Route.TYPING, title = R.string.ui_emoji_key, summary = R.string.ui_emoji_key_summary, keywords = R.string.ui_kw_emoji_key, key = KaonPrefs.Keys.EMOJI_KEY),
    setting(id = "typing.comma_settings", route = Route.TYPING, title = R.string.ui_comma_settings, summary = R.string.ui_comma_settings_summary, keywords = R.string.ui_kw_comma_settings, key = KaonPrefs.Keys.COMMA_SETTINGS),
    setting(id = "typing.suggest_emoji", route = Route.TYPING, title = R.string.ui_suggest_emoji, summary = R.string.ui_suggest_emoji_summary, keywords = R.string.ui_kw_suggest_emoji, key = KaonPrefs.Keys.SUGGEST_EMOJI),
    setting(id = "typing.fewer_emoji", route = Route.TYPING, title = R.string.ui_fewer_emoji, summary = R.string.ui_fewer_emoji_summary, keywords = R.string.ui_kw_fewer_emoji, key = KaonPrefs.Keys.FEWER_EMOJI),
    action(id = "typing.emoji_clear", route = Route.TYPING, title = R.string.ui_emoji_clear, summary = R.string.ui_emoji_clear_summary, keywords = R.string.ui_kw_emoji_clear),
)
