package io.github.namanwtf.kaon.ui.state.registry

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Available
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups

/** The registry lines of the voice screen(s); the synonyms are in `res/values/strings_search_voice.xml`. */
internal val voiceSettings: List<SettingEntry> = listOf(
    setting(id = "voice.key", route = Route.VOICE, title = R.string.ui_voice_key, summary = R.string.ui_voice_key_summary, keywords = R.string.ui_kw_voice_key, key = KaonPrefs.Keys.VOICE_KEY, available = Available.VOICE_ADDON),
    setting(id = "voice.strip_mic", route = Route.VOICE, title = R.string.ui_voice_strip_mic, summary = R.string.ui_voice_strip_mic_summary, keywords = R.string.ui_kw_voice_strip_mic, key = KaonPrefs.Keys.STRIP_MIC, available = Available.VOICE_ADDON),
    setting(id = "voice.live", route = Route.VOICE, title = R.string.ui_voice_live, summary = R.string.ui_voice_live_summary, keywords = R.string.ui_kw_voice_live, key = KaonPrefs.Keys.VOICE_LIVE_TEXT, available = Available.VOICE_ADDON),
    setting(id = "voice.live_in_text", route = Route.VOICE, title = R.string.ui_voice_live_in_text, summary = R.string.ui_voice_live_in_text_summary, keywords = R.string.ui_kw_voice_live_in_text, key = KaonPrefs.Keys.VOICE_LIVE_IN_TEXT, available = Available.VOICE_ADDON),
    setting(id = "voice.quiet_speech", route = Route.VOICE, title = R.string.ui_voice_quiet_speech, summary = R.string.ui_voice_quiet_speech_summary, keywords = R.string.ui_kw_voice_quiet_speech, key = KaonPrefs.Keys.VOICE_QUIET_SPEECH, available = Available.VOICE_ADDON),
    setting(id = "voice.auto_language", route = Route.VOICE, title = R.string.ui_voice_auto_language, summary = R.string.ui_voice_auto_language_summary, keywords = R.string.ui_kw_voice_auto_language, key = KaonPrefs.Keys.VOICE_AUTO_LANGUAGE, available = Available.VOICE_ADDON),
    setting(id = "voice.stop_button", route = Route.VOICE, title = R.string.ui_voice_stop_button, summary = R.string.ui_voice_stop_button_summary, keywords = R.string.ui_kw_voice_stop_button, key = KaonPrefs.Keys.VOICE_STOP_BUTTON, available = Available.VOICE_ADDON),
    setting(id = "voice.keep_screen_on", route = Route.VOICE, title = R.string.ui_voice_keep_screen_on, summary = R.string.ui_voice_keep_screen_on_summary, keywords = R.string.ui_kw_voice_keep_screen_on, key = KaonPrefs.Keys.VOICE_KEEP_SCREEN_ON, available = Available.VOICE_ADDON),
    setting(id = "voice.keep_interrupted", route = Route.VOICE, title = R.string.ui_voice_keep_interrupted, summary = R.string.ui_voice_keep_interrupted_summary, keywords = R.string.ui_kw_voice_keep_interrupted, key = KaonPrefs.Keys.VOICE_KEEP_INTERRUPTED, available = Available.VOICE_ADDON),
    setting(id = "voice.hindi_script", route = Route.VOICE, title = R.string.ui_voice_hindi_script, summary = R.string.ui_voice_hindi_script_summary, keywords = R.string.ui_kw_voice_hindi_script, key = KaonPrefs.Keys.VOICE_HINDI_SCRIPT, available = Available.VOICE_ADDON),
    setting(id = "voice.use_addon", route = Route.VOICE, title = R.string.ui_voice_use_addon, summary = R.string.ui_voice_use_addon_summary, keywords = R.string.ui_kw_voice_use_addon, key = KaonPrefs.Keys.VOICE_USE_ADDON, available = Available.VOICE_ADDON),
    setting(id = "voice.packs", route = Route.VOICE, title = R.string.ui_voice_packs, summary = R.string.ui_voice_packs_summary_short, keywords = R.string.ui_kw_voice_packs, key = KaonPrefs.Keys.VOICE_PACKS, available = Available.VOICE_ADDON, group = SettingGroups.VOICE_MORE),
    // after 0.1.39: the one card of the user's languages, and the speech model's row under "More voice options"
    action(id = "voice.languages", route = Route.VOICE, title = R.string.ui_vsetup_packs_title, summary = R.string.ui_voice_plan_missing_any, keywords = R.string.ui_kw_voice_languages, available = Available.VOICE_ADDON),
    action(id = "voice.speech_model", route = Route.VOICE, title = R.string.ui_voice_section_model, summary = R.string.ui_voice_speech_model_summary, keywords = R.string.ui_kw_voice_speech_model, available = Available.VOICE_ADDON, group = SettingGroups.VOICE_MORE),
    action(id = "voice.accurate", route = Route.VOICE, title = R.string.ui_voice_accurate_title, summary = R.string.ui_voice_accurate_intro, keywords = R.string.ui_kw_voice_accurate, available = Available.VOICE_ADDON, group = SettingGroups.VOICE_MORE),
)
