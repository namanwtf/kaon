package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of Settings, Translation (docs/TRANSLATE.md); the synonyms are in `res/values/strings_search_translate.xml`. */
internal val translationSettings: List<SettingEntry> = listOf(
    page(id = "page.translation", route = Route.TRANSLATION, title = R.string.ui_nav_translate, summary = R.string.ui_translate_intro, keywords = R.string.ui_kw_page_translate),
    setting(id = "translation.button", route = Route.TRANSLATION, title = R.string.ui_translate_button, summary = R.string.ui_translate_button_summary, keywords = R.string.ui_kw_translate_button, key = KaonPrefs.Keys.TRANSLATE_BUTTON),
    action(id = "translation.languages", route = Route.TRANSLATION, title = R.string.ui_translate_section_languages, summary = R.string.ui_translate_intro, keywords = R.string.ui_kw_translate_languages),
)
