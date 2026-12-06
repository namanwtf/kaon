package io.github.namanwtf.kaon.ui.state

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.reflect.KMutableProperty1

/**
 * THE list of everything the settings can do, in one place. Settings search is built from it, the "jump to the setting" feature
 * uses it, and tests check it against [KaonPrefs.Keys.ALL], against [UiPrefs] and against what the screens really show, so
 * that a setting can neither be missing from search nor be listed twice.
 *
 * ## Adding a setting (the whole recipe)
 * 1. Build the row on its screen as usual (`PrefSwitchRow`, `SliderRow`, `SwitchRow`, `ActionRow`).
 * 2. Add ONE line to the list of that screen below, in the block named after your feature:
 *    `setting("area.name", Route.APPEARANCE, R.string.ui_title, R.string.ui_summary, R.string.ui_kw_name, KaonPrefs.Keys.NAME)`
 * 3. Add its synonyms to `res/values/strings_search.xml` (`ui_kw_name`, comma separated, lower case) inside your block there.
 *
 * `title` must be the text the row itself shows: the jump to the setting finds the row by that text. A setting whose control is
 * only visible while another switch is on says so with `revealedBy`; one inside a collapsible group says so with `group`.
 * Only the lines of your own block change, so branches that add settings merge without conflicts.
 */
class SettingEntry(
    /** Stable name, `screen.thing`. Never shown. */
    val id: String,
    val route: Route,
    /** What the row says (and what a search result says). */
    @StringRes val title: Int,
    /** The one-line explanation under the row, searched too. */
    @StringRes val summary: Int? = null,
    /** A string resource with synonyms, comma separated (`vibrate, buzz, haptic`). */
    @StringRes val keywords: Int? = null,
    /** The stored preference this row edits (a [KaonPrefs.Keys] or [UiPrefs] key), or null for pages and buttons. */
    val prefKey: String? = null,
    val kind: Kind = Kind.SETTING,
    /** Text of the row to scroll to when it is not [title] (a section heading, for a control without a title of its own). */
    @StringRes val anchor: Int? = null,
    /** Id of the collapsible group the row sits in, so that a search result can open it. */
    val group: String? = null,
    /** Set when the row only exists while another switch is on. */
    val revealedBy: Reveal? = null,
    val requires: Requirement = Requirement.NONE,
    /** False for a preference that has no control of its own worth finding (it is still covered by the tests). */
    val searchable: Boolean = true,
) {
    enum class Kind {
        /** A control that edits a stored preference. */
        SETTING,

        /** A screen (a row on Home, or a link inside a screen). */
        PAGE,

        /** A button that does something (clear, reset, export). */
        ACTION,
    }

    /** The row [parentId] has to be switched on (its [prop] true) before this one is shown. */
    class Reveal(val parentId: String, val prop: KMutableProperty1<KaonPrefs, Boolean>)

    /** When a row is not on every phone or build, it is left out of search where it is not shown. */
    enum class Requirement { NONE, DYNAMIC_COLOUR, VOICE_ADDON }

    /** The text to scroll to: none for a page. */
    @get:StringRes
    val anchorRes: Int? get() = if (kind == Kind.PAGE) null else anchor ?: title
}

/**
 * Ids of the collapsible groups (see `DisclosureGroup`). The id is also what is remembered, so it never changes. A group that
 * holds a setting which existed before groups did must start open (`defaultOpen = true`): nothing is hidden by default.
 */
object SettingGroups {
    const val TYPING_FINE_TUNING = "typing_fine_tuning"
    const val GESTURES_ADVANCED = "gestures_advanced"
}

object SettingsRegistry {

    /** Every entry, in the order of the screens. Built when search is first opened, never at start-up. */
    val entries: List<SettingEntry> by lazy { pages + typing + gestures + appearance + languages + voice + privacy + updates + about }

    // The blocks below hold one line per setting. Keep your lines inside the block of your screen, and put them at the END of
    // the block only if there is no better place, so that two branches rarely touch the same lines.

    private val pages = listOf(
        page("page.typing", Route.TYPING, R.string.ui_nav_typing, R.string.ui_nav_typing_summary, R.string.ui_kw_page_typing),
        page("page.gestures", Route.GESTURES, R.string.ui_nav_gestures, R.string.ui_nav_gestures_summary, R.string.ui_kw_page_gestures),
        page("page.appearance", Route.APPEARANCE, R.string.ui_nav_appearance, R.string.ui_nav_appearance_summary, R.string.ui_kw_page_appearance),
        page("page.languages", Route.LANGUAGES, R.string.ui_nav_languages, R.string.ui_lang_intro, R.string.ui_kw_page_languages),
        page("page.voice", Route.VOICE, R.string.ui_nav_voice, R.string.ui_voice_intro, R.string.ui_kw_page_voice, requires = SettingEntry.Requirement.VOICE_ADDON),
        page("page.privacy", Route.PRIVACY, R.string.ui_nav_privacy, R.string.ui_nav_privacy_summary, R.string.ui_kw_page_privacy),
        page("page.background", Route.BACKGROUND, R.string.ui_bg_title, R.string.ui_bg_intro_short, R.string.ui_kw_page_background),
        page("page.updates", Route.UPDATES, R.string.ui_nav_updates, R.string.ui_upd_intro, R.string.ui_kw_page_updates),
        page("page.about", Route.ABOUT, R.string.ui_nav_about, R.string.ui_about_licence, R.string.ui_kw_page_about),
        page("page.licences", Route.LICENCES, R.string.ui_licences_title, R.string.ui_licences_intro, R.string.ui_kw_page_licences),
    )

    private val typing = listOf(
        setting("typing.auto_cap", Route.TYPING, R.string.ui_auto_cap, R.string.ui_auto_cap_summary, R.string.ui_kw_auto_cap, KaonPrefs.Keys.AUTO_CAPITALISE),
        setting("typing.auto_correct", Route.TYPING, R.string.ui_auto_correct, R.string.ui_auto_correct_summary, R.string.ui_kw_auto_correct, KaonPrefs.Keys.AUTO_CORRECT),
        setting("typing.suggestions", Route.TYPING, R.string.ui_suggestions, R.string.ui_suggestions_summary, R.string.ui_kw_suggestions, KaonPrefs.Keys.SUGGESTIONS),
        setting("typing.double_space", Route.TYPING, R.string.ui_double_space, R.string.ui_double_space_summary, R.string.ui_kw_double_space, KaonPrefs.Keys.DOUBLE_SPACE_PERIOD),
        setting("typing.smart_punct", Route.TYPING, R.string.ui_smart_punct, R.string.ui_smart_punct_summary, R.string.ui_kw_smart_punct, KaonPrefs.Keys.SMART_PUNCTUATION),
        setting("typing.number_row", Route.TYPING, R.string.ui_number_row, R.string.ui_number_row_summary, R.string.ui_kw_number_row, KaonPrefs.Keys.NUMBER_ROW),
        setting("typing.key_preview", Route.TYPING, R.string.ui_key_preview, R.string.ui_key_preview_summary, R.string.ui_kw_key_preview, KaonPrefs.Keys.KEY_PREVIEW),
        setting("typing.long_press", Route.TYPING, R.string.ui_long_press, R.string.ui_long_press_summary, R.string.ui_kw_long_press, KaonPrefs.Keys.LONG_PRESS_DELAY_MS, group = SettingGroups.TYPING_FINE_TUNING),
    )

    private val gestures = listOf(
        setting("gestures.swipe_typing", Route.GESTURES, R.string.ui_swipe_typing, R.string.ui_swipe_typing_summary, R.string.ui_kw_swipe_typing, KaonPrefs.Keys.SWIPE_TYPING),
        setting("gestures.flick", Route.GESTURES, R.string.ui_g_flick, R.string.ui_g_flick_summary, R.string.ui_kw_flick, KaonPrefs.Keys.GESTURE_FLICK_UP),
        setting("gestures.flick_hints", Route.GESTURES, R.string.ui_g_hints, R.string.ui_g_hints_summary, R.string.ui_kw_flick_hints, KaonPrefs.Keys.GESTURE_FLICK_UP_HINTS),
        setting("gestures.symbols", Route.GESTURES, R.string.ui_g_symbols, R.string.ui_g_symbols_summary, R.string.ui_kw_symbols, KaonPrefs.Keys.GESTURE_SWIPE_DOWN_SYMBOLS),
        setting("gestures.trackpad", Route.GESTURES, R.string.ui_g_trackpad, R.string.ui_g_trackpad_summary, R.string.ui_kw_trackpad, KaonPrefs.Keys.GESTURE_TRACKPAD),
        setting("gestures.delete", Route.GESTURES, R.string.ui_g_delete, R.string.ui_g_delete_summary, R.string.ui_kw_delete, KaonPrefs.Keys.GESTURE_SWIPE_LEFT_DELETE, group = SettingGroups.GESTURES_ADVANCED),
        setting("gestures.undo", Route.GESTURES, R.string.ui_g_undo, R.string.ui_g_undo_summary, R.string.ui_kw_undo, KaonPrefs.Keys.GESTURE_SWIPE_RIGHT_UNDO, group = SettingGroups.GESTURES_ADVANCED),
        setting("gestures.trackpad_hold", Route.GESTURES, R.string.ui_g_trackpad_hold, R.string.ui_g_trackpad_hold_summary, R.string.ui_kw_trackpad_hold, KaonPrefs.Keys.GESTURE_TRACKPAD_LONG_PRESS, group = SettingGroups.GESTURES_ADVANCED),
    )

    private val appearance = listOf(
        // the theme is three choices under a heading: the heading is what the jump scrolls to
        setting("appearance.theme", Route.APPEARANCE, R.string.ui_ap_section_theme, R.string.ui_search_theme_summary, R.string.ui_kw_theme, KaonPrefs.Keys.THEME_MODE),
        setting("appearance.dynamic", Route.APPEARANCE, R.string.ui_ap_dynamic, R.string.ui_ap_dynamic_summary, R.string.ui_kw_dynamic, KaonPrefs.Keys.DYNAMIC_COLOR, requires = SettingEntry.Requirement.DYNAMIC_COLOUR),
        setting("appearance.amoled", Route.APPEARANCE, R.string.ui_ap_amoled, R.string.ui_ap_amoled_summary, R.string.ui_kw_amoled, KaonPrefs.Keys.AMOLED_BLACK),
        setting("appearance.key_height", Route.APPEARANCE, R.string.ui_ap_key_height, null, R.string.ui_kw_key_height, KaonPrefs.Keys.KEY_HEIGHT_PERCENT),
        setting("appearance.one_handed", Route.APPEARANCE, R.string.ui_ap_one_handed, R.string.ui_ap_one_handed_summary, R.string.ui_kw_one_handed, KaonPrefs.Keys.ONE_HANDED),
        setting("appearance.side", Route.APPEARANCE, R.string.ui_ap_side, null, R.string.ui_kw_side, KaonPrefs.Keys.ONE_HANDED_SIDE, revealedBy = SettingEntry.Reveal("appearance.one_handed", KaonPrefs::oneHanded)),
        setting("appearance.haptics", Route.APPEARANCE, R.string.ui_ap_haptics, null, R.string.ui_kw_haptics, KaonPrefs.Keys.HAPTICS),
        setting("appearance.strength", Route.APPEARANCE, R.string.ui_ap_strength, null, R.string.ui_kw_strength, KaonPrefs.Keys.VIBRATION_STRENGTH, revealedBy = SettingEntry.Reveal("appearance.haptics", KaonPrefs::haptics)),
        setting("appearance.sound", Route.APPEARANCE, R.string.ui_ap_sound, R.string.ui_ap_sound_summary, R.string.ui_kw_sound, KaonPrefs.Keys.SOUND),
        setting("appearance.volume", Route.APPEARANCE, R.string.ui_ap_volume, null, R.string.ui_kw_volume, KaonPrefs.Keys.SOUND_VOLUME, revealedBy = SettingEntry.Reveal("appearance.sound", KaonPrefs::sound)),
    )

    private val languages = listOf(
        // the list of layouts in use sits under the heading "In use"; every layout by name is added to the index when search opens
        setting("languages.in_use", Route.LANGUAGES, R.string.ui_search_languages_in_use, R.string.ui_lang_intro, R.string.ui_kw_languages, KaonPrefs.Keys.ENABLED_LAYOUTS, anchor = R.string.ui_lang_in_use),
        setting("languages.last_used", Route.LANGUAGES, R.string.ui_lang_last_used, null, null, KaonPrefs.Keys.CURRENT_LAYOUT, searchable = false),
    )

    private val voice = listOf(
        setting("voice.key", Route.VOICE, R.string.ui_voice_key, R.string.ui_voice_key_summary, R.string.ui_kw_voice_key, KaonPrefs.Keys.VOICE_KEY, requires = SettingEntry.Requirement.VOICE_ADDON),
        setting("voice.live", Route.VOICE, R.string.ui_voice_live, R.string.ui_voice_live_summary, R.string.ui_kw_voice_live, KaonPrefs.Keys.VOICE_LIVE_TEXT, requires = SettingEntry.Requirement.VOICE_ADDON),
        setting("voice.auto_language", Route.VOICE, R.string.ui_voice_auto_language, R.string.ui_voice_auto_language_summary, R.string.ui_kw_voice_auto_language, KaonPrefs.Keys.VOICE_AUTO_LANGUAGE, requires = SettingEntry.Requirement.VOICE_ADDON),
    )

    private val privacy = listOf(
        setting("privacy.incognito", Route.PRIVACY, R.string.ui_priv_incognito, R.string.ui_priv_incognito_summary, R.string.ui_kw_incognito, KaonPrefs.Keys.INCOGNITO_FORCE),
        action("privacy.clear", Route.PRIVACY, R.string.ui_priv_clear, R.string.ui_priv_clear_summary, R.string.ui_kw_clear),
        action("privacy.export", Route.PRIVACY, R.string.ui_priv_export, R.string.ui_priv_export_summary, R.string.ui_kw_export),
        action("privacy.import", Route.PRIVACY, R.string.ui_priv_import, R.string.ui_priv_import_summary, R.string.ui_kw_import),
    )

    private val updates = listOf(
        setting("updates.auto", Route.UPDATES, R.string.ui_upd_auto, R.string.ui_upd_auto_summary, R.string.ui_kw_updates_auto, UiPrefs.KEY_CHECK_UPDATES_ON_OPEN),
    )

    private val about = listOf(
        action("about.source", Route.ABOUT, R.string.ui_about_source, R.string.ui_about_source_summary, R.string.ui_kw_source),
        action("about.licence", Route.ABOUT, R.string.ui_about_licence_text, null, R.string.ui_kw_licence),
        action("about.reset", Route.ABOUT, R.string.ui_about_reset, R.string.ui_about_reset_summary, R.string.ui_kw_reset),
    )

    /** Preference keys that are state of the app, not settings: they have no row and are not searchable. */
    val notSettings: Set<String> = setOf(UiPrefs.KEY_ONBOARDING_DONE)

    fun byId(id: String): SettingEntry? = entries.firstOrNull { it.id == id }

    private fun page(
        id: String, route: Route, @StringRes title: Int, @StringRes summary: Int?, @StringRes keywords: Int?,
        requires: SettingEntry.Requirement = SettingEntry.Requirement.NONE,
    ) = SettingEntry(id, route, title, summary, keywords, kind = SettingEntry.Kind.PAGE, requires = requires)

    private fun action(id: String, route: Route, @StringRes title: Int, @StringRes summary: Int?, @StringRes keywords: Int?) =
        SettingEntry(id, route, title, summary, keywords, kind = SettingEntry.Kind.ACTION)

    private fun setting(
        id: String, route: Route, @StringRes title: Int, @StringRes summary: Int?, @StringRes keywords: Int?, prefKey: String,
        anchor: Int? = null, group: String? = null, revealedBy: SettingEntry.Reveal? = null,
        requires: SettingEntry.Requirement = SettingEntry.Requirement.NONE, searchable: Boolean = true,
    ) = SettingEntry(id, route, title, summary, keywords, prefKey, SettingEntry.Kind.SETTING, anchor, group, revealedBy, requires, searchable)
}
