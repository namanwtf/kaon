package io.github.namanwtf.kaon.ui.state.registry

import android.os.Build
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/**
 * The registry lines of "Your words and shortcuts" and of the autofill chips on the bar; the synonyms are in
 * `res/values/strings_search_shortcuts.xml`.
 */
internal val shortcutsSettings: List<SettingEntry> = listOf(
    page(id = "page.own_words", route = Route.OWN_WORDS, title = R.string.ui_own_title, summary = R.string.ui_own_open_summary, keywords = R.string.ui_kw_page_own),
    setting(id = "own.text_shortcuts", route = Route.OWN_WORDS, title = R.string.ui_text_shortcuts, summary = R.string.ui_text_shortcuts_summary, keywords = R.string.ui_kw_text_shortcuts, key = KaonPrefs.Keys.TEXT_SHORTCUTS),
    setting(id = "own.shortcuts_on_space", route = Route.OWN_WORDS, title = R.string.ui_shortcuts_on_space, summary = R.string.ui_shortcuts_on_space_summary, keywords = R.string.ui_kw_shortcuts_on_space, key = KaonPrefs.Keys.SHORTCUTS_ON_SPACE, revealedBy = SettingEntry.Reveal("own.text_shortcuts", KaonPrefs::textShortcuts)),
    action(id = "own.delete_all", route = Route.OWN_WORDS, title = R.string.ui_own_delete_all, summary = R.string.ui_own_delete_all_summary, keywords = R.string.ui_kw_own_delete_all),
    // shown where Android asks for chips (11+) and this build declares them (R.bool.kaon_inline_autofill; without a context,
    // as in tests that build the index without Android, the value the build ships with, true)
    setting(id = "typing.inline_autofill", route = Route.TYPING, title = R.string.ui_inline_autofill, summary = R.string.ui_inline_autofill_summary, keywords = R.string.ui_kw_inline_autofill, key = KaonPrefs.Keys.INLINE_AUTOFILL, available = { it.sdk >= Build.VERSION_CODES.R && it.context?.resources?.getBoolean(R.bool.kaon_inline_autofill) != false }),
)
