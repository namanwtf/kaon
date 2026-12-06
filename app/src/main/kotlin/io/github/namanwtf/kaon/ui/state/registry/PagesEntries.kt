package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.Available
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the pages screen(s); the synonyms are in `res/values/strings_search_pages.xml`. */
internal val pageEntries: List<SettingEntry> = listOf(
    page(id = "page.typing", route = Route.TYPING, title = R.string.ui_nav_typing, summary = R.string.ui_nav_typing_summary, keywords = R.string.ui_kw_page_typing),
    page(id = "page.gestures", route = Route.GESTURES, title = R.string.ui_nav_gestures, summary = R.string.ui_nav_gestures_summary, keywords = R.string.ui_kw_page_gestures),
    page(id = "page.appearance", route = Route.APPEARANCE, title = R.string.ui_nav_appearance, summary = R.string.ui_nav_appearance_summary, keywords = R.string.ui_kw_page_appearance),
    page(id = "page.languages", route = Route.LANGUAGES, title = R.string.ui_nav_languages, summary = R.string.ui_lang_intro, keywords = R.string.ui_kw_page_languages),
    page(id = "page.voice", route = Route.VOICE, title = R.string.ui_nav_voice, summary = R.string.ui_voice_intro, keywords = R.string.ui_kw_page_voice, available = Available.VOICE_ADDON),
    page(id = "page.privacy", route = Route.PRIVACY, title = R.string.ui_nav_privacy, summary = R.string.ui_nav_privacy_summary, keywords = R.string.ui_kw_page_privacy),
    page(id = "page.background", route = Route.BACKGROUND, title = R.string.ui_bg_title, summary = R.string.ui_bg_intro_short, keywords = R.string.ui_kw_page_background),
    page(id = "page.updates", route = Route.UPDATES, title = R.string.ui_nav_updates, summary = R.string.ui_upd_intro, keywords = R.string.ui_kw_page_updates),
    page(id = "page.about", route = Route.ABOUT, title = R.string.ui_nav_about, summary = R.string.ui_about_licence, keywords = R.string.ui_kw_page_about),
    page(id = "page.licences", route = Route.LICENCES, title = R.string.ui_licences_title, summary = R.string.ui_licences_intro, keywords = R.string.ui_kw_page_licences),
)
