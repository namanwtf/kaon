package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of careful auto-correct, the missing apostrophes and the learned words screen; the synonyms are in `res/values/strings_search_learned.xml`. */
internal val learnedSettings: List<SettingEntry> = listOf(
    setting(id = "typing.careful_correct", route = Route.TYPING, title = R.string.ui_careful_correct, summary = R.string.ui_careful_correct_summary, keywords = R.string.ui_kw_careful_correct, key = KaonPrefs.Keys.CAREFUL_CORRECTION),
    setting(id = "typing.fix_apostrophes", route = Route.TYPING, title = R.string.ui_fix_apostrophes, summary = R.string.ui_fix_apostrophes_summary, keywords = R.string.ui_kw_fix_apostrophes, key = KaonPrefs.Keys.FIX_APOSTROPHES),
    setting(id = "typing.fix_apostrophes_swipe", route = Route.TYPING, title = R.string.ui_fix_apostrophes_swipe, summary = R.string.ui_fix_apostrophes_swipe_summary, keywords = R.string.ui_kw_fix_apostrophes_swipe, key = KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE),
    page(id = "page.learned_words", route = Route.LEARNED_WORDS, title = R.string.ui_learned_title, summary = R.string.ui_learned_open_summary, keywords = R.string.ui_kw_page_learned),
)
