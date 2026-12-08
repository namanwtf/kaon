package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the learning section of the typing screen; the synonyms are in `res/values/strings_search_style.xml`. */
internal val styleSettings: List<SettingEntry> = listOf(
    setting(id = "typing.learn_touch", route = Route.TYPING, title = R.string.ui_learn_touch, summary = R.string.ui_learn_touch_summary, keywords = R.string.ui_kw_learn_touch, key = KaonPrefs.Keys.LEARN_TOUCH),
    action(id = "typing.learn_touch_reset", route = Route.TYPING, title = R.string.ui_learn_touch_reset, summary = R.string.ui_learn_touch_reset_hint, keywords = R.string.ui_kw_learn_touch_reset),
    setting(id = "typing.learn_names", route = Route.TYPING, title = R.string.ui_learn_names, summary = R.string.ui_learn_names_summary, keywords = R.string.ui_kw_learn_names, key = KaonPrefs.Keys.LEARN_NAMES),
    setting(id = "typing.learn_corrections", route = Route.TYPING, title = R.string.ui_learn_corrections, summary = R.string.ui_learn_corrections_summary, keywords = R.string.ui_kw_learn_corrections, key = KaonPrefs.Keys.LEARN_CORRECTIONS),
    setting(id = "typing.chat_shorthand", route = Route.TYPING, title = R.string.ui_chat_shorthand, summary = R.string.ui_chat_shorthand_summary, keywords = R.string.ui_kw_chat_shorthand, key = KaonPrefs.Keys.CHAT_SHORTHAND),
)
