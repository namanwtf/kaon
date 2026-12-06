package io.github.namanwtf.kaon.ui

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route

/**
 * Every [KaonPrefs.Keys] entry and the settings control that edits it: the screen it is on and a text that control
 * shows. [setUp] puts the prefs in the state in which the control is visible (some are revealed by another switch).
 * Adding a preference key without adding a row here fails [PrefControlCoverageTest]; adding it here without a control
 * fails the Robolectric check in [PrefControlsRenderTest].
 */
class PrefControl(
    val key: String,
    val route: Route,
    @StringRes val label: Int,
    val setUp: KaonPrefs.() -> Unit = {},
)

val PREF_CONTROLS: List<PrefControl> = listOf(
    PrefControl(KaonPrefs.Keys.HAPTICS, Route.APPEARANCE, R.string.ui_ap_haptics),
    PrefControl(KaonPrefs.Keys.VIBRATION_STRENGTH, Route.APPEARANCE, R.string.ui_ap_strength, { haptics = true }),
    PrefControl(KaonPrefs.Keys.SOUND, Route.APPEARANCE, R.string.ui_ap_sound),
    PrefControl(KaonPrefs.Keys.SOUND_VOLUME, Route.APPEARANCE, R.string.ui_ap_volume, { sound = true }),
    PrefControl(KaonPrefs.Keys.KEY_PREVIEW, Route.TYPING, R.string.ui_key_preview),
    PrefControl(KaonPrefs.Keys.NUMBER_ROW, Route.TYPING, R.string.ui_number_row),
    PrefControl(KaonPrefs.Keys.THEME_MODE, Route.APPEARANCE, R.string.ui_theme_dark),
    PrefControl(KaonPrefs.Keys.DYNAMIC_COLOR, Route.APPEARANCE, R.string.ui_ap_dynamic),
    PrefControl(KaonPrefs.Keys.AMOLED_BLACK, Route.APPEARANCE, R.string.ui_ap_amoled),
    PrefControl(KaonPrefs.Keys.KEY_HEIGHT_PERCENT, Route.APPEARANCE, R.string.ui_ap_key_height),
    PrefControl(KaonPrefs.Keys.ONE_HANDED, Route.APPEARANCE, R.string.ui_ap_one_handed),
    PrefControl(KaonPrefs.Keys.ONE_HANDED_SIDE, Route.APPEARANCE, R.string.ui_side_right, { oneHanded = true }),
    PrefControl(KaonPrefs.Keys.BIG_SCREEN_WIDTH, Route.APPEARANCE, R.string.ui_bs_comfortable),
    PrefControl(KaonPrefs.Keys.SPACE_BAR_FULL_NAME, Route.APPEARANCE, R.string.ui_ap_space_full),
    PrefControl(KaonPrefs.Keys.GESTURE_SPACE_SWIPE_LANGUAGE, Route.GESTURES, R.string.ui_g_space_swipe),
    PrefControl(KaonPrefs.Keys.GESTURE_SENSITIVITY, Route.GESTURES, R.string.ui_g_sens_title),
    PrefControl(KaonPrefs.Keys.GESTURE_DELETE_RUN, Route.GESTURES, R.string.ui_g_delete_run),
    PrefControl(KaonPrefs.Keys.GESTURE_FLICK_UP_CLASSIC, Route.GESTURES, R.string.ui_g_flick_classic),
    PrefControl(KaonPrefs.Keys.AUTO_CAPITALISE, Route.TYPING, R.string.ui_auto_cap),
    PrefControl(KaonPrefs.Keys.AUTO_CORRECT, Route.TYPING, R.string.ui_auto_correct),
    PrefControl(KaonPrefs.Keys.SUGGESTIONS, Route.TYPING, R.string.ui_suggestions),
    PrefControl(KaonPrefs.Keys.DOUBLE_SPACE_PERIOD, Route.TYPING, R.string.ui_double_space),
    PrefControl(KaonPrefs.Keys.SMART_PUNCTUATION, Route.TYPING, R.string.ui_smart_punct),
    PrefControl(KaonPrefs.Keys.SWIPE_TYPING, Route.GESTURES, R.string.ui_swipe_typing),
    PrefControl(KaonPrefs.Keys.GESTURE_FLICK_UP, Route.GESTURES, R.string.ui_g_flick),
    PrefControl(KaonPrefs.Keys.GESTURE_FLICK_UP_HINTS, Route.GESTURES, R.string.ui_g_hints),
    PrefControl(KaonPrefs.Keys.GESTURE_SWIPE_RIGHT_UNDO, Route.GESTURES, R.string.ui_g_undo),
    PrefControl(KaonPrefs.Keys.GESTURE_TRACKPAD_LONG_PRESS, Route.GESTURES, R.string.ui_g_trackpad_hold),
    PrefControl(KaonPrefs.Keys.GESTURE_SWIPE_LEFT_DELETE, Route.GESTURES, R.string.ui_g_delete),
    PrefControl(KaonPrefs.Keys.GESTURE_SWIPE_DOWN_SYMBOLS, Route.GESTURES, R.string.ui_g_symbols),
    PrefControl(KaonPrefs.Keys.GESTURE_TRACKPAD, Route.GESTURES, R.string.ui_g_trackpad),
    PrefControl(KaonPrefs.Keys.INCOGNITO_FORCE, Route.PRIVACY, R.string.ui_priv_incognito),
    PrefControl(KaonPrefs.Keys.VOICE_KEY, Route.VOICE, R.string.ui_voice_key),
    PrefControl(KaonPrefs.Keys.VOICE_LIVE_TEXT, Route.VOICE, R.string.ui_voice_live),
    PrefControl(KaonPrefs.Keys.VOICE_AUTO_LANGUAGE, Route.VOICE, R.string.ui_voice_auto_language),
    PrefControl(KaonPrefs.Keys.LONG_PRESS_DELAY_MS, Route.TYPING, R.string.ui_long_press),
    PrefControl(KaonPrefs.Keys.ENABLED_LAYOUTS, Route.LANGUAGES, R.string.ui_lang_in_use),
    // the language the keyboard last used is shown on the layouts screen as "Last used"
    PrefControl(KaonPrefs.Keys.CURRENT_LAYOUT, Route.LANGUAGES, R.string.ui_lang_last_used),
)
