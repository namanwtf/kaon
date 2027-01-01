package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups

/** The registry lines of the gestures screen(s); the synonyms are in `res/values/strings_search_gestures.xml`. */
internal val gesturesSettings: List<SettingEntry> = listOf(
    setting(id = "gestures.swipe_typing", route = Route.GESTURES, title = R.string.ui_swipe_typing, summary = R.string.ui_swipe_typing_summary, keywords = R.string.ui_kw_swipe_typing, key = KaonPrefs.Keys.SWIPE_TYPING),
    setting(id = "gestures.swipe_preview", route = Route.GESTURES, title = R.string.ui_swipe_preview, summary = R.string.ui_swipe_preview_summary, keywords = R.string.ui_kw_swipe_preview, key = KaonPrefs.Keys.SWIPE_PREVIEW),
    setting(id = "gestures.swipe_context", route = Route.GESTURES, title = R.string.ui_swipe_context, summary = R.string.ui_swipe_context_summary, keywords = R.string.ui_kw_swipe_context, key = KaonPrefs.Keys.SWIPE_CONTEXT),
    setting(id = "gestures.swipe_model_context", route = Route.GESTURES, title = R.string.ui_swipe_model_context, summary = R.string.ui_swipe_model_context_summary, keywords = R.string.ui_kw_swipe_model_context, key = KaonPrefs.Keys.SWIPE_MODEL_CONTEXT),
    setting(id = "gestures.swipe_sharper", route = Route.GESTURES, title = R.string.ui_swipe_sharper, summary = R.string.ui_swipe_sharper_summary, keywords = R.string.ui_kw_swipe_sharper, key = KaonPrefs.Keys.SWIPE_SHARPER),
    setting(id = "gestures.swipe_short_words", route = Route.GESTURES, title = R.string.ui_swipe_short_words, summary = R.string.ui_swipe_short_words_summary, keywords = R.string.ui_kw_swipe_short_words, key = KaonPrefs.Keys.SWIPE_SHORT_WORDS),
    setting(id = "gestures.swipe_long_words", route = Route.GESTURES, title = R.string.ui_swipe_long_words, summary = R.string.ui_swipe_long_words_summary, keywords = R.string.ui_kw_swipe_long_words, key = KaonPrefs.Keys.SWIPE_LONG_WORDS),
    setting(id = "gestures.swipe_word_choice", route = Route.GESTURES, title = R.string.ui_swipe_word_choice, summary = R.string.ui_swipe_word_choice_summary, keywords = R.string.ui_kw_swipe_word_choice, key = KaonPrefs.Keys.SWIPE_WORD_CHOICE),
    setting(id = "gestures.swipe_learn_offset", route = Route.GESTURES, title = R.string.ui_swipe_learn_offset, summary = R.string.ui_swipe_learn_offset_summary, keywords = R.string.ui_kw_swipe_learn_offset, key = KaonPrefs.Keys.SWIPE_LEARN_OFFSET),
    setting(id = "gestures.swipe_indic_keys", route = Route.GESTURES, title = R.string.ui_swipe_indic_keys, summary = R.string.ui_swipe_indic_keys_summary, keywords = R.string.ui_kw_swipe_indic_keys, key = KaonPrefs.Keys.SWIPE_INDIC_KEYS),
    setting(id = "gestures.swipe_elisions", route = Route.GESTURES, title = R.string.ui_swipe_elisions, summary = R.string.ui_swipe_elisions_summary, keywords = R.string.ui_kw_swipe_elisions, key = KaonPrefs.Keys.SWIPE_ELISIONS),
    setting(id = "gestures.swipe_record", route = Route.GESTURES, title = R.string.ui_swipe_record, summary = R.string.ui_swipe_record_summary, keywords = R.string.ui_kw_swipe_record, key = KaonPrefs.Keys.SWIPE_RECORD),
    setting(id = "gestures.flick", route = Route.GESTURES, title = R.string.ui_g_flick, summary = R.string.ui_g_flick_summary, keywords = R.string.ui_kw_flick, key = KaonPrefs.Keys.GESTURE_FLICK_UP),
    setting(id = "gestures.flick_hints", route = Route.GESTURES, title = R.string.ui_g_hints, summary = R.string.ui_g_hints_summary, keywords = R.string.ui_kw_flick_hints, key = KaonPrefs.Keys.GESTURE_FLICK_UP_HINTS),
    setting(id = "gestures.flick_fill", route = Route.GESTURES, title = R.string.ui_g_fill_keys, summary = R.string.ui_g_fill_keys_summary, keywords = R.string.ui_kw_flick_fill, key = KaonPrefs.Keys.GESTURE_FLICK_FILL_EVERY_KEY),
    setting(id = "gestures.symbols", route = Route.GESTURES, title = R.string.ui_g_symbols, summary = R.string.ui_g_symbols_summary, keywords = R.string.ui_kw_symbols, key = KaonPrefs.Keys.GESTURE_SWIPE_DOWN_SYMBOLS),
    setting(id = "gestures.trackpad", route = Route.GESTURES, title = R.string.ui_g_trackpad, summary = R.string.ui_g_trackpad_summary, keywords = R.string.ui_kw_trackpad, key = KaonPrefs.Keys.GESTURE_TRACKPAD),
    setting(id = "gestures.delete", route = Route.GESTURES, title = R.string.ui_g_delete, summary = R.string.ui_g_delete_summary, keywords = R.string.ui_kw_delete, key = KaonPrefs.Keys.GESTURE_SWIPE_LEFT_DELETE, group = SettingGroups.GESTURES_ADVANCED),
    setting(id = "gestures.undo", route = Route.GESTURES, title = R.string.ui_g_undo, summary = R.string.ui_g_undo_summary, keywords = R.string.ui_kw_undo, key = KaonPrefs.Keys.GESTURE_SWIPE_RIGHT_UNDO, group = SettingGroups.GESTURES_ADVANCED),
    setting(id = "gestures.backspace_slide", route = Route.GESTURES, title = R.string.ui_g_backspace_slide, summary = R.string.ui_g_backspace_slide_summary, keywords = R.string.ui_kw_backspace_slide, key = KaonPrefs.Keys.GESTURE_BACKSPACE_SLIDE),
    setting(id = "gestures.trackpad_hold", route = Route.GESTURES, title = R.string.ui_g_trackpad_hold, summary = R.string.ui_g_trackpad_hold_summary, keywords = R.string.ui_kw_trackpad_hold, key = KaonPrefs.Keys.GESTURE_TRACKPAD_LONG_PRESS),
    setting(id = "gestures.trackpad_select", route = Route.GESTURES, title = R.string.ui_g_trackpad_select, summary = R.string.ui_g_trackpad_select_summary, keywords = R.string.ui_kw_trackpad_select, key = KaonPrefs.Keys.GESTURE_TRACKPAD_SELECT),
    setting(id = "gestures.sensitivity", route = Route.GESTURES, title = R.string.ui_g_sens_title, summary = R.string.ui_g_sens_summary, keywords = R.string.ui_kw_sensitivity, key = KaonPrefs.Keys.GESTURE_SENSITIVITY, anchor = R.string.ui_gestures_section_sensitivity),
    setting(id = "gestures.delete_run", route = Route.GESTURES, title = R.string.ui_g_delete_run, summary = R.string.ui_g_delete_run_summary, keywords = R.string.ui_kw_delete_run, key = KaonPrefs.Keys.GESTURE_DELETE_RUN, group = SettingGroups.GESTURES_ADVANCED),
)
