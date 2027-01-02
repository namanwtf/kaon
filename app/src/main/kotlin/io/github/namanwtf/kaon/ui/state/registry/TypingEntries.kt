package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups

/** The registry lines of the typing screen(s); the synonyms are in `res/values/strings_search_typing.xml`. */
internal val typingSettings: List<SettingEntry> = listOf(
    setting(id = "typing.auto_cap", route = Route.TYPING, title = R.string.ui_auto_cap, summary = R.string.ui_auto_cap_summary, keywords = R.string.ui_kw_auto_cap, key = KaonPrefs.Keys.AUTO_CAPITALISE),
    setting(id = "typing.auto_correct", route = Route.TYPING, title = R.string.ui_auto_correct, summary = R.string.ui_auto_correct_summary, keywords = R.string.ui_kw_auto_correct, key = KaonPrefs.Keys.AUTO_CORRECT),
    setting(id = "typing.spatial_correct", route = Route.TYPING, title = R.string.ui_spatial_correct, summary = R.string.ui_spatial_correct_summary, keywords = R.string.ui_kw_spatial_correct, key = KaonPrefs.Keys.SPATIAL_CORRECTION),
    setting(id = "typing.strong_correct", route = Route.TYPING, title = R.string.ui_strong_correct, summary = R.string.ui_strong_correct_summary, keywords = R.string.ui_kw_strong_correct, key = KaonPrefs.Keys.STRONG_CORRECTION),
    setting(id = "typing.hurried_correct", route = Route.TYPING, title = R.string.ui_hurried_correct, summary = R.string.ui_hurried_correct_summary, keywords = R.string.ui_kw_hurried_correct, key = KaonPrefs.Keys.HURRIED_CORRECTION),
    setting(id = "typing.suggestions", route = Route.TYPING, title = R.string.ui_suggestions, summary = R.string.ui_suggestions_summary, keywords = R.string.ui_kw_suggestions, key = KaonPrefs.Keys.SUGGESTIONS),
    setting(id = "typing.next_word_data", route = Route.TYPING, title = R.string.ui_next_word_data, summary = R.string.ui_next_word_data_summary, keywords = R.string.ui_kw_next_word_data, key = KaonPrefs.Keys.NEXT_WORD_LANGUAGE_DATA),
    setting(id = "typing.next_word_pack_languages", route = Route.TYPING, title = R.string.ui_next_word_pack_languages, summary = R.string.ui_next_word_pack_languages_summary, keywords = R.string.ui_kw_next_word_pack_languages, key = KaonPrefs.Keys.NEXT_WORD_PACK_LANGUAGES),
    // the optional "Better suggestions" downloads (docs/PREDICTION_PACKS.md): a section of buttons, no stored setting
    action(id = "typing.better_suggestions", route = Route.TYPING, title = R.string.ui_predict_section, summary = R.string.ui_predict_intro, keywords = R.string.ui_kw_better_suggestions),
    setting(id = "typing.double_space", route = Route.TYPING, title = R.string.ui_double_space, summary = R.string.ui_double_space_summary, keywords = R.string.ui_kw_double_space, key = KaonPrefs.Keys.DOUBLE_SPACE_PERIOD),
    setting(id = "typing.smart_punct", route = Route.TYPING, title = R.string.ui_smart_punct, summary = R.string.ui_smart_punct_summary, keywords = R.string.ui_kw_smart_punct, key = KaonPrefs.Keys.SMART_PUNCTUATION),
    setting(id = "typing.number_row", route = Route.TYPING, title = R.string.ui_number_row, summary = R.string.ui_number_row_summary, keywords = R.string.ui_kw_number_row, key = KaonPrefs.Keys.NUMBER_ROW),
    setting(id = "typing.top_row_numbers", route = Route.TYPING, title = R.string.ui_top_row_numbers, summary = R.string.ui_top_row_numbers_summary, keywords = R.string.ui_kw_top_row_numbers, key = KaonPrefs.Keys.TOP_ROW_NUMBER_HINTS),
    setting(id = "typing.key_preview", route = Route.TYPING, title = R.string.ui_key_preview, summary = R.string.ui_key_preview_summary, keywords = R.string.ui_kw_key_preview, key = KaonPrefs.Keys.KEY_PREVIEW),
    setting(id = "typing.long_press", route = Route.TYPING, title = R.string.ui_long_press, summary = R.string.ui_long_press_summary, keywords = R.string.ui_kw_long_press, key = KaonPrefs.Keys.LONG_PRESS_DELAY_MS, group = SettingGroups.TYPING_FINE_TUNING),
    setting(id = "typing.faster_backspace", route = Route.TYPING, title = R.string.ui_faster_backspace, summary = R.string.ui_faster_backspace_summary, keywords = R.string.ui_kw_faster_backspace, key = KaonPrefs.Keys.FASTER_BACKSPACE),
)
