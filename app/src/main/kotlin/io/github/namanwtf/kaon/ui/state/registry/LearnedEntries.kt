package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of careful auto-correct, the missing apostrophes, "its" or "it's", the pairs, the light grammar and the learned words screen; the synonyms are in `res/values/strings_search_learned.xml`. */
internal val learnedSettings: List<SettingEntry> = listOf(
    setting(id = "typing.careful_correct", route = Route.TYPING, title = R.string.ui_careful_correct, summary = R.string.ui_careful_correct_summary, keywords = R.string.ui_kw_careful_correct, key = KaonPrefs.Keys.CAREFUL_CORRECTION),
    setting(id = "typing.fix_apostrophes", route = Route.TYPING, title = R.string.ui_fix_apostrophes, summary = R.string.ui_fix_apostrophes_summary, keywords = R.string.ui_kw_fix_apostrophes, key = KaonPrefs.Keys.FIX_APOSTROPHES),
    setting(id = "typing.fix_apostrophes_swipe", route = Route.TYPING, title = R.string.ui_fix_apostrophes_swipe, summary = R.string.ui_fix_apostrophes_swipe_summary, keywords = R.string.ui_kw_fix_apostrophes_swipe, key = KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE),
    setting(id = "typing.its_by_sentence", route = Route.TYPING, title = R.string.ui_its_by_sentence, summary = R.string.ui_its_by_sentence_summary, keywords = R.string.ui_kw_its_by_sentence, key = KaonPrefs.Keys.ITS_BY_SENTENCE),
    setting(id = "typing.pairs_by_sentence", route = Route.TYPING, title = R.string.ui_pairs_by_sentence, summary = R.string.ui_pairs_by_sentence_summary, keywords = R.string.ui_kw_pairs_by_sentence, key = KaonPrefs.Keys.PAIRS_BY_SENTENCE),
    setting(id = "typing.pairs_de_fr", route = Route.TYPING, title = R.string.ui_pairs_de_fr, summary = R.string.ui_pairs_de_fr_summary, keywords = R.string.ui_kw_pairs_de_fr, key = KaonPrefs.Keys.PAIRS_DE_FR),
    setting(id = "typing.pairs_word_after", route = Route.TYPING, title = R.string.ui_pairs_word_after, summary = R.string.ui_pairs_word_after_summary, keywords = R.string.ui_kw_pairs_word_after, key = KaonPrefs.Keys.PAIRS_WORD_AFTER),
    setting(id = "typing.light_grammar", route = Route.TYPING, title = R.string.ui_light_grammar, summary = R.string.ui_light_grammar_summary, keywords = R.string.ui_kw_light_grammar, key = KaonPrefs.Keys.LIGHT_GRAMMAR),
    page(id = "page.learned_words", route = Route.LEARNED_WORDS, title = R.string.ui_learned_title, summary = R.string.ui_learned_open_summary, keywords = R.string.ui_kw_page_learned),
)
