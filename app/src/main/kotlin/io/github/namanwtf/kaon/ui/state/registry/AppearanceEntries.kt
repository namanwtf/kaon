package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Available
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry

/** The registry lines of the appearance screen(s); the synonyms are in `res/values/strings_search_appearance.xml`. */
internal val appearanceSettings: List<SettingEntry> = listOf(
    // the theme is three choices under a heading: the heading is what the jump scrolls to
    setting(id = "appearance.theme", route = Route.APPEARANCE, title = R.string.ui_ap_section_theme, summary = R.string.ui_search_theme_summary, keywords = R.string.ui_kw_theme, key = KaonPrefs.Keys.THEME_MODE),
    setting(id = "appearance.dynamic", route = Route.APPEARANCE, title = R.string.ui_ap_dynamic, summary = R.string.ui_ap_dynamic_summary, keywords = R.string.ui_kw_dynamic, key = KaonPrefs.Keys.DYNAMIC_COLOR, available = Available.DYNAMIC_COLOUR),
    setting(id = "appearance.amoled", route = Route.APPEARANCE, title = R.string.ui_ap_amoled, summary = R.string.ui_ap_amoled_summary, keywords = R.string.ui_kw_amoled, key = KaonPrefs.Keys.AMOLED_BLACK),
    setting(id = "appearance.key_height", route = Route.APPEARANCE, title = R.string.ui_ap_key_height, summary = null, keywords = R.string.ui_kw_key_height, key = KaonPrefs.Keys.KEY_HEIGHT_PERCENT),
    setting(id = "appearance.one_handed", route = Route.APPEARANCE, title = R.string.ui_ap_one_handed, summary = R.string.ui_ap_one_handed_summary, keywords = R.string.ui_kw_one_handed, key = KaonPrefs.Keys.ONE_HANDED),
    setting(id = "appearance.side", route = Route.APPEARANCE, title = R.string.ui_ap_side, summary = null, keywords = R.string.ui_kw_side, key = KaonPrefs.Keys.ONE_HANDED_SIDE, revealedBy = SettingEntry.Reveal("appearance.one_handed", KaonPrefs::oneHanded)),
    setting(id = "appearance.floating", route = Route.APPEARANCE, title = R.string.ui_ap_floating, summary = R.string.ui_ap_floating_summary, keywords = R.string.ui_kw_floating, key = KaonPrefs.Keys.FLOATING_KEYBOARD),
    // the floating keyboard's place and size: the stored value has no control of its own but this button, which empties it
    setting(id = "appearance.floating_place", route = Route.APPEARANCE, title = R.string.ui_ap_floating_reset, summary = R.string.ui_ap_floating_reset_summary, keywords = R.string.ui_kw_floating_reset, key = KaonPrefs.Keys.FLOATING_PLACE, revealedBy = SettingEntry.Reveal("appearance.floating", KaonPrefs::floatingKeyboard)),
    setting(id = "appearance.haptics", route = Route.APPEARANCE, title = R.string.ui_ap_haptics, summary = null, keywords = R.string.ui_kw_haptics, key = KaonPrefs.Keys.HAPTICS),
    setting(id = "appearance.strength", route = Route.APPEARANCE, title = R.string.ui_ap_strength, summary = null, keywords = R.string.ui_kw_strength, key = KaonPrefs.Keys.VIBRATION_STRENGTH, revealedBy = SettingEntry.Reveal("appearance.haptics", KaonPrefs::haptics)),
    setting(id = "appearance.sound", route = Route.APPEARANCE, title = R.string.ui_ap_sound, summary = R.string.ui_ap_sound_summary, keywords = R.string.ui_kw_sound, key = KaonPrefs.Keys.SOUND),
    setting(id = "appearance.volume", route = Route.APPEARANCE, title = R.string.ui_ap_volume, summary = null, keywords = R.string.ui_kw_volume, key = KaonPrefs.Keys.SOUND_VOLUME, revealedBy = SettingEntry.Reveal("appearance.sound", KaonPrefs::sound)),
    // the width of the keyboard on big screens is four choices under a heading: the heading is what the jump scrolls to
    setting(id = "appearance.big_width", route = Route.APPEARANCE, title = R.string.ui_ap_big_width, summary = R.string.ui_ap_big_width_summary, keywords = R.string.ui_kw_big_width, key = KaonPrefs.Keys.BIG_SCREEN_WIDTH),
    setting(id = "appearance.space_full", route = Route.APPEARANCE, title = R.string.ui_ap_space_full, summary = R.string.ui_ap_space_full_summary, keywords = R.string.ui_kw_space_full, key = KaonPrefs.Keys.SPACE_BAR_FULL_NAME),
)
