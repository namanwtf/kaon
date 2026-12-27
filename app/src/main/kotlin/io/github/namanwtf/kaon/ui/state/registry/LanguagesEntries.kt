package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the languages screen(s); the synonyms are in `res/values/strings_search_languages.xml`. */
internal val languagesSettings: List<SettingEntry> = listOf(
    // the list of layouts in use sits under the heading "In use"; every layout by name is added to the index when search opens
    setting(id = "languages.in_use", route = Route.LANGUAGES, title = R.string.ui_search_languages_in_use, summary = R.string.ui_lang_intro, keywords = R.string.ui_kw_languages, key = KaonPrefs.Keys.ENABLED_LAYOUTS, anchor = R.string.ui_lang_in_use),
    setting(id = "languages.mix_languages", route = Route.LANGUAGES, title = R.string.ui_lang_mix, summary = R.string.ui_lang_mix_summary, keywords = R.string.ui_kw_mix_languages, key = KaonPrefs.Keys.MIX_LANGUAGES),
    // "Hindi (Latin → देवनागरी)": the two switches of that layout, under its own heading
    setting(id = "languages.translit_space", route = Route.LANGUAGES, title = R.string.ui_translit_space, summary = R.string.ui_translit_space_summary, keywords = R.string.ui_kw_translit_space, key = KaonPrefs.Keys.TRANSLIT_SPACE),
    setting(id = "languages.translit_swipe", route = Route.LANGUAGES, title = R.string.ui_translit_swipe, summary = R.string.ui_translit_swipe_summary, keywords = R.string.ui_kw_translit_swipe, key = KaonPrefs.Keys.TRANSLIT_SWIPE),
    // the Vietnamese layout's switch, under its own heading while that layout is in use
    setting(id = "languages.vietnamese_telex", route = Route.LANGUAGES, title = R.string.ui_vietnamese_telex, summary = R.string.ui_vietnamese_telex_summary, keywords = R.string.ui_kw_vietnamese_telex, key = KaonPrefs.Keys.VIETNAMESE_TELEX),
    // the Japanese and Chinese layouts' switches, under their own heading while one of those layouts is in use
    setting(id = "languages.cjk_learn", route = Route.LANGUAGES, title = R.string.ui_cjk_learn, summary = R.string.ui_cjk_learn_summary, keywords = R.string.ui_kw_cjk_learn, key = KaonPrefs.Keys.CJK_LEARN),
    setting(id = "languages.zh_shortcuts", route = Route.LANGUAGES, title = R.string.ui_zh_shortcuts, summary = R.string.ui_zh_shortcuts_summary, keywords = R.string.ui_kw_zh_shortcuts, key = KaonPrefs.Keys.ZH_SHORTCUTS),
    setting(id = "languages.one_language_globe", route = Route.LANGUAGES, title = R.string.ui_lang_one_globe, summary = R.string.ui_lang_one_globe_summary, keywords = R.string.ui_kw_one_language_globe, key = KaonPrefs.Keys.ONE_LANGUAGE_GLOBE),
    // "Kaon's language" (docs/TRANSLATIONS.md): the language of Kaon's own texts, and the offer of a translation on Home
    setting(id = "languages.app_language", route = Route.LANGUAGES, title = R.string.ui_applang_title, summary = R.string.ui_applang_summary, keywords = R.string.ui_kw_kaon_language, key = KaonPrefs.Keys.UI_LANGUAGE),
    setting(id = "languages.app_language_suggest", route = Route.LANGUAGES, title = R.string.ui_applang_suggest, summary = R.string.ui_applang_suggest_summary, keywords = R.string.ui_kw_kaon_language_suggest, key = KaonPrefs.Keys.UI_LANGUAGE_OFFER),
    setting(id = "languages.last_used", route = Route.LANGUAGES, title = R.string.ui_lang_last_used, summary = null, keywords = null, key = KaonPrefs.Keys.CURRENT_LAYOUT, searchable = false),
)
