package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The owner's rule for 0.1.6: nothing that exists is removed, renamed away, hidden or given another default. This pins the
 * preference list of 0.1.5 (stored key and default of each) as plain text, so the tidy-up cannot change one by accident.
 * New preferences may be added (to [KaonPrefs.Keys.ALL] and here); an old one may not change.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreferenceCompatibilityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** key to the default as the preference reads it from an empty store (0.1.5). */
    private val v015: Map<String, Any> = linkedMapOf(
        "haptics_enabled" to true,
        "vibration_strength" to 0,
        "key_sound" to false,
        "sound_volume" to 50,
        "key_preview" to true,
        "number_row" to false,
        "theme_mode" to "system",
        "dynamic_color" to true,
        "amoled_black" to false,
        "key_height_percent" to 100,
        "one_handed" to false,
        "one_handed_side" to "right",
        "auto_capitalise" to true,
        "auto_correct" to true,
        "suggestions" to true,
        "double_space_period" to true,
        "smart_punctuation" to true,
        "swipe_typing" to false,
        "gesture_flick_up" to true,
        "gesture_flick_up_hints" to true,
        "gesture_swipe_left_delete" to false,
        "gesture_swipe_down_symbols" to true,
        "gesture_trackpad" to true,
        "gesture_trackpad_long_press" to false,
        "gesture_swipe_right_undo" to true,
        "incognito_force" to false,
        "voice_key" to true,
        "voice_live_text" to true,
        "voice_auto_language" to false,
        "long_press_delay_ms" to 350,
        "enabled_layouts" to "en_qwerty",
        "current_layout" to "en_qwerty",
    )

    @Test
    fun everyOldKeyIsStillThereWithTheSameDefault() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val now = KaonPrefs.Keys.ALL
        for (key in v015.keys) assertTrue(key in now, "the stored key '$key' of 0.1.5 is gone from KaonPrefs.Keys.ALL")
        val defaults: Map<String, Any> = mapOf(
            "haptics_enabled" to KaonPrefs.Defaults.HAPTICS, "vibration_strength" to KaonPrefs.Defaults.VIBRATION_STRENGTH,
            "key_sound" to KaonPrefs.Defaults.SOUND, "sound_volume" to KaonPrefs.Defaults.SOUND_VOLUME,
            "key_preview" to KaonPrefs.Defaults.KEY_PREVIEW, "number_row" to KaonPrefs.Defaults.NUMBER_ROW,
            "theme_mode" to KaonPrefs.Defaults.THEME_MODE, "dynamic_color" to KaonPrefs.Defaults.DYNAMIC_COLOR,
            "amoled_black" to KaonPrefs.Defaults.AMOLED_BLACK, "key_height_percent" to KaonPrefs.Defaults.KEY_HEIGHT_PERCENT,
            "one_handed" to KaonPrefs.Defaults.ONE_HANDED, "one_handed_side" to KaonPrefs.Defaults.ONE_HANDED_SIDE,
            "auto_capitalise" to KaonPrefs.Defaults.AUTO_CAPITALISE, "auto_correct" to KaonPrefs.Defaults.AUTO_CORRECT,
            "suggestions" to KaonPrefs.Defaults.SUGGESTIONS, "double_space_period" to KaonPrefs.Defaults.DOUBLE_SPACE_PERIOD,
            "smart_punctuation" to KaonPrefs.Defaults.SMART_PUNCTUATION,
            "gesture_flick_up" to KaonPrefs.Defaults.GESTURE_FLICK_UP, "gesture_flick_up_hints" to KaonPrefs.Defaults.GESTURE_FLICK_UP_HINTS,
            "gesture_swipe_left_delete" to KaonPrefs.Defaults.GESTURE_SWIPE_LEFT_DELETE,
            "gesture_swipe_down_symbols" to KaonPrefs.Defaults.GESTURE_SWIPE_DOWN_SYMBOLS, "gesture_trackpad" to KaonPrefs.Defaults.GESTURE_TRACKPAD,
            "gesture_trackpad_long_press" to KaonPrefs.Defaults.GESTURE_TRACKPAD_LONG_PRESS,
            "gesture_swipe_right_undo" to KaonPrefs.Defaults.GESTURE_SWIPE_RIGHT_UNDO, "incognito_force" to KaonPrefs.Defaults.INCOGNITO_FORCE,
            "voice_key" to KaonPrefs.Defaults.VOICE_KEY, "voice_live_text" to KaonPrefs.Defaults.VOICE_LIVE_TEXT,
            "voice_auto_language" to KaonPrefs.Defaults.VOICE_AUTO_LANGUAGE, "long_press_delay_ms" to KaonPrefs.Defaults.LONG_PRESS_DELAY_MS,
            "enabled_layouts" to KaonPrefs.Defaults.ENABLED_LAYOUTS, "current_layout" to KaonPrefs.Defaults.CURRENT_LAYOUT,
        )
        for ((key, expected) in v015) {
            if (key == "swipe_typing") continue // the shipped default comes from the build type (false in every shipped build)
            assertEquals<Any?>(expected, defaults[key], "the default of '$key' changed")
        }
        assertEquals(false, v015["swipe_typing"])
    }

    @Test
    fun theOldKeysAreStillTheOnesTheKeysClassConstantsSpell() {
        // the constants and the strings above are two spellings of the same list: a renamed constant value fails here
        assertEquals(v015.keys, KaonPrefs.Keys.ALL.filter { it in v015 }.toSet())
        assertEquals("kaon_prefs", KaonPrefs.FILE_NAME)
        assertEquals("kaon_ui_state", UiPrefs.FILE_NAME)
        assertEquals("onboarding_done", UiPrefs.KEY_ONBOARDING_DONE)
        assertEquals("check_updates_on_open", UiPrefs.KEY_CHECK_UPDATES_ON_OPEN)
    }

    @Test
    fun everyOldSettingIsStillReachableInTheSettingsAndInSearch() {
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in v015.keys + UiPrefs.KEY_CHECK_UPDATES_ON_OPEN) assertTrue(key in registered, "'$key' has no control in the settings any more")
    }

    @Test
    fun anEmptyStoreReadsTheOldDefaultsThroughTheRealProperties() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val p = KaonPrefs.from(context)
        assertEquals(true, p.haptics); assertEquals(0, p.vibrationStrength); assertEquals(false, p.sound); assertEquals(50, p.soundVolume)
        assertEquals(true, p.keyPreview); assertEquals(false, p.numberRow); assertEquals(100, p.keyHeightPercent)
        assertEquals(true, p.autoCapitalise); assertEquals(true, p.autoCorrect); assertEquals(true, p.suggestions)
        assertEquals(true, p.doubleSpacePeriod); assertEquals(true, p.smartPunctuation)
        assertEquals(true, p.gestureFlickUp); assertEquals(false, p.gestureSwipeLeftDelete); assertEquals(false, p.gestureTrackpadLongPress)
        assertEquals(true, p.gestureSwipeDownSymbols); assertEquals(true, p.gestureTrackpad); assertEquals(true, p.gestureSwipeRightUndo)
        assertEquals(350, p.longPressDelayMs); assertEquals(listOf("en_qwerty"), p.enabledLayouts)
    }

    /** Keys new in 0.1.7 (added, never changed later): key to the default an empty store reads. */
    private val gestures017: Map<String, Any> = linkedMapOf(
        "gesture_backspace_slide" to true,
    )

    @Test
    fun theGestureKeysOf017AreRegisteredWithTheirDefaults() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in gestures017.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015, "'$key' is not new")
        }
        assertEquals("gesture_backspace_slide", KaonPrefs.Keys.GESTURE_BACKSPACE_SLIDE)
        assertEquals(gestures017["gesture_backspace_slide"], KaonPrefs.Defaults.GESTURE_BACKSPACE_SLIDE)
        assertEquals(true, KaonPrefs.from(context).gestureBackspaceSlide)
    }

    /** Keys new after 0.1.7 (added, never changed later): key to the default an empty store reads. */
    private val emoji018: Map<String, Any> = linkedMapOf(
        "suggest_emoji" to true,
        "fewer_emoji" to false,
    )

    @Test
    fun theFewerEmojiKeyIsRegisteredWithItsDefaultAndSuggestEmojiKeepsItsOwn() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in emoji018.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
        }
        assertEquals("fewer_emoji", KaonPrefs.Keys.FEWER_EMOJI)
        assertEquals("suggest_emoji", KaonPrefs.Keys.SUGGEST_EMOJI)
        val p = KaonPrefs.from(context)
        assertEquals(emoji018["suggest_emoji"], p.suggestEmoji)
        assertEquals(emoji018["fewer_emoji"], p.fewerEmoji)
    }

    /** Keys new in 0.1.8 (added, never changed later): key to the default an empty store reads. */
    private val voice018: Map<String, Any> = linkedMapOf(
        "voice_quiet_speech" to true,
    )

    @Test
    fun theVoiceKeysOf018AreRegisteredWithTheirDefaults() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in voice018.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018, "'$key' is not new")
        }
        assertEquals("voice_quiet_speech", KaonPrefs.Keys.VOICE_QUIET_SPEECH)
        assertEquals(voice018["voice_quiet_speech"], KaonPrefs.Defaults.VOICE_QUIET_SPEECH)
        assertEquals(true, KaonPrefs.from(context).voiceQuietSpeech)
    }

    /** Keys new in 0.1.9 for the split keyboard (added, never changed later): key to the default an empty store reads. */
    private val split019: Map<String, Any> = linkedMapOf(
        "split_keyboard" to "auto",
        "split_repeat_middle" to true,
    )

    @Test
    fun theSplitKeyboardKeysAreRegisteredWithTheirDefaultsAndAnUnknownValueReadsAsAutomatic() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in split019.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in learn019 && key !in personal019, "'$key' is also a learning key")
        }
        assertEquals("split_keyboard", KaonPrefs.Keys.SPLIT_KEYBOARD)
        assertEquals("split_repeat_middle", KaonPrefs.Keys.SPLIT_REPEAT_MIDDLE)
        val p = KaonPrefs.from(context)
        assertEquals(split019["split_keyboard"], p.splitKeyboard)
        assertEquals(split019["split_repeat_middle"], p.splitRepeatMiddle)
        // the choices are stored by their ids; a value this version does not know reads as the default
        p.splitKeyboard = "off"
        assertEquals("off", KaonPrefs.from(context).splitKeyboard)
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().putString("split_keyboard", "sideways").commit()
        assertEquals("auto", KaonPrefs.from(context).splitKeyboard)
    }

    /** Keys new after 0.1.8 for learning how the user types (added, never changed later): key to the default an empty store reads. */
    private val learn019: Map<String, Any> = linkedMapOf(
        "learn_touch" to true,
        "learn_names" to true,
    )

    @Test
    fun theLearningKeysAreRegisteredWithTheirDefaults() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in learn019.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in personal019, "'$key' is also a personal details key")
        }
        assertEquals("learn_touch", KaonPrefs.Keys.LEARN_TOUCH)
        assertEquals("learn_names", KaonPrefs.Keys.LEARN_NAMES)
        val p = KaonPrefs.from(context)
        assertEquals(learn019["learn_touch"], p.learnTouch)
        assertEquals(learn019["learn_names"], p.learnNames)
        // a choice the user made is kept
        p.learnTouch = false
        p.learnNames = false
        assertEquals(false, KaonPrefs.from(context).learnTouch)
        assertEquals(false, KaonPrefs.from(context).learnNames)
    }

    /** Keys new after 0.1.8 for learned personal details (added, never changed later): key to the default an empty store reads. */
    private val personal019: Map<String, Any> = linkedMapOf(
        "learn_personal" to true,
    )

    @Test
    fun theLearnPersonalKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in personal019.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
        }
        assertEquals("learn_personal", KaonPrefs.Keys.LEARN_PERSONAL)
        assertEquals(personal019["learn_personal"], KaonPrefs.Defaults.LEARN_PERSONAL)
        assertEquals(true, KaonPrefs.from(context).learnPersonal)
        file.edit().putBoolean("learn_personal", false).commit()
        assertEquals(false, KaonPrefs.from(context).learnPersonal, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new in 0.1.9 with the theme gallery (added, never changed later): key to the default an empty store reads. */
    private val themes019: Map<String, Any> = linkedMapOf(
        "keyboard_theme" to "",
        "key_borders" to false,
        "key_corners" to "default",
        "key_gap" to "default",
        "photo_dim" to 40,
        "photo_blur" to "light",
    )

    @Test
    fun theThemeKeysOf019AreRegisteredWithTheirDefaultsAndLeaveTheOldThemeKeysAlone() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in themes019.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019, "'$key' is also a key of another 0.1.9 feature")
        }
        val p = KaonPrefs.from(context)
        assertEquals(themes019["keyboard_theme"], p.keyboardTheme)
        assertEquals(themes019["key_borders"], p.keyBorders)
        assertEquals(themes019["key_corners"], p.keyCorners)
        assertEquals(themes019["key_gap"], p.keyGap)
        assertEquals(themes019["photo_dim"], p.photoDim)
        assertEquals(themes019["photo_blur"], p.photoBlur)
        // the theme settings of 0.1.8 keep their keys and defaults: an empty gallery choice means "as they say"
        assertEquals(io.github.namanwtf.kaon.keyboard.theme.ThemeMode.SYSTEM, p.themeMode)
        assertEquals(v015["dynamic_color"], p.dynamicColor)
        assertEquals(v015["amoled_black"], p.amoledBlack)
    }

    /** Keys new after 0.1.9 for spatial auto-correct (added, never changed later): key to the default an empty store reads. */
    private val spatial: Map<String, Any> = linkedMapOf(
        "spatial_correction" to true,
    )

    @Test
    fun theSpatialCorrectionKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in spatial.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019, "'$key' is also a key of a 0.1.9 feature")
        }
        assertEquals("spatial_correction", KaonPrefs.Keys.SPATIAL_CORRECTION)
        assertEquals(spatial["spatial_correction"], KaonPrefs.from(context).spatialCorrection)
        // careful auto-correct keeps its key and default
        assertEquals(false, KaonPrefs.from(context).carefulCorrection)
        file.edit().putBoolean("spatial_correction", false).commit()
        assertEquals(false, KaonPrefs.from(context).spatialCorrection, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.10 for typing habits (added, never changed later): key to the default an empty store reads. */
    private val habits: Map<String, Any> = linkedMapOf(
        "chat_shorthand" to true,
        "learn_corrections" to true,
    )

    @Test
    fun theTypingHabitKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in habits.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial, "'$key' is also a key of an older feature")
        }
        assertEquals("chat_shorthand", KaonPrefs.Keys.CHAT_SHORTHAND)
        assertEquals("learn_corrections", KaonPrefs.Keys.LEARN_CORRECTIONS)
        val p = KaonPrefs.from(context)
        assertEquals(habits["chat_shorthand"], p.chatShorthand)
        assertEquals(habits["learn_corrections"], p.learnCorrections)
        // the learning switches next to them keep their keys and defaults
        assertEquals(learn019["learn_touch"], p.learnTouch)
        assertEquals(learn019["learn_names"], p.learnNames)
        file.edit().putBoolean("chat_shorthand", false).putBoolean("learn_corrections", false).commit()
        assertEquals(false, KaonPrefs.from(context).chatShorthand, "the user's own choice is kept")
        assertEquals(false, KaonPrefs.from(context).learnCorrections, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.12 for the split keyboard (added, never changed later): key to the default an empty store reads. */
    private val splitGap: Map<String, Any> = linkedMapOf(
        "split_gap" to "medium",
    )

    @Test
    fun theSpaceBetweenTheHalvesIsRegisteredWithItsDefaultAndAnUnknownValueReadsAsMedium() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in splitGap.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits, "'$key' is also a key of an older feature")
        }
        assertEquals("split_gap", KaonPrefs.Keys.SPLIT_GAP)
        val p = KaonPrefs.from(context)
        assertEquals(splitGap["split_gap"], p.splitGap)
        // the split keyboard's keys of 0.1.9 keep their keys and defaults
        assertEquals(split019["split_keyboard"], p.splitKeyboard)
        assertEquals(split019["split_repeat_middle"], p.splitRepeatMiddle)
        // the choices are stored by their ids; Wide (the halves of 0.1.12) is kept; a value this version does not know reads as Medium
        p.splitGap = "wide"
        assertEquals("wide", KaonPrefs.from(context).splitGap)
        assertEquals("wide", file.getString("split_gap", null))
        file.edit().putString("split_gap", "huge").commit()
        assertEquals("medium", KaonPrefs.from(context).splitGap)
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.13 for typing several languages at once (added, never changed later): key to the default an empty store reads. */
    private val mix: Map<String, Any> = linkedMapOf(
        "mix_languages" to true,
    )

    @Test
    fun theMixLanguagesKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in mix.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(
                key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap,
                "'$key' is also a key of an older feature",
            )
        }
        assertEquals("mix_languages", KaonPrefs.Keys.MIX_LANGUAGES)
        val p = KaonPrefs.from(context)
        assertEquals(mix["mix_languages"], p.mixLanguages)
        // the settings it works with keep their keys and defaults
        assertEquals(spatial["spatial_correction"], p.spatialCorrection)
        assertEquals(false, p.carefulCorrection)
        file.edit().putBoolean("mix_languages", false).commit()
        assertEquals(false, KaonPrefs.from(context).mixLanguages, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new in 0.1.17 for the editing tools (added, never changed later): key to the default an empty store reads. */
    private val editing014: Map<String, Any> = linkedMapOf(
        "toolbar_items" to "edit,undo,redo,emoji,settings",
        "toolbar_classic" to false,
        "gesture_trackpad_select" to true,
    )

    @Test
    fun theEditingToolKeysAreRegisteredWithTheirDefaultsAndTheToolbarSwitchKeepsItsOwn() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in editing014.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key !in comfort, "'$key' is also a comfort key")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
        }
        assertEquals("toolbar_items", KaonPrefs.Keys.TOOLBAR_ITEMS)
        assertEquals("toolbar_classic", KaonPrefs.Keys.TOOLBAR_CLASSIC)
        assertEquals("gesture_trackpad_select", KaonPrefs.Keys.GESTURE_TRACKPAD_SELECT)
        val p = KaonPrefs.from(context)
        assertEquals(editing014["toolbar_items"], p.toolbarItems.joinToString(","))
        assertEquals(editing014["toolbar_classic"], p.toolbarClassic)
        assertEquals(editing014["gesture_trackpad_select"], p.gestureTrackpadSelect)
        // the toolbar itself stays off by default, as since 0.1.7, and the trackpad keeps its own switch
        assertEquals(false, p.toolbarButton)
        assertEquals(v015["gesture_trackpad"], p.gestureTrackpad)
        // a user's choice is kept, in its order; an empty choice is an empty toolbar
        p.toolbarItems = listOf("settings", "paste")
        assertEquals("settings,paste", file.getString("toolbar_items", null))
        assertEquals(listOf("settings", "paste"), KaonPrefs.from(context).toolbarItems)
        p.toolbarItems = emptyList()
        assertEquals(emptyList(), KaonPrefs.from(context).toolbarItems)
        file.edit().putBoolean("gesture_trackpad_select", false).putBoolean("toolbar_classic", true).commit()
        assertEquals(false, KaonPrefs.from(context).gestureTrackpadSelect, "the user's own choice is kept")
        assertEquals(true, KaonPrefs.from(context).toolbarClassic, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.13 for the comfort settings (added, never changed later): key to the default an empty store reads. */
    private val comfort: Map<String, Any> = linkedMapOf(
        "key_label_size" to 100,
        "light_mode" to "battery_saver",
        "remember_app_language" to false,
        "emoji_local_search" to true,
        "kaomoji_tab" to true,
    )

    @Test
    fun theComfortKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in comfort.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key !in editing014, "'$key' is also an editing-tools key")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
        }
        val p = KaonPrefs.from(context)
        assertEquals(comfort["key_label_size"], p.keyLabelSize)
        assertEquals(comfort["light_mode"], p.lightMode)
        assertEquals(comfort["remember_app_language"], p.rememberAppLanguage)
        assertEquals(comfort["emoji_local_search"], p.emojiLocalSearch)
        assertEquals(comfort["kaomoji_tab"], p.kaomojiTab)
        // the old settings the lighter keyboard and the letter size act on keep their keys and defaults
        assertEquals(v015["key_sound"], p.sound)
        assertEquals(v015["haptics_enabled"], p.haptics)
        assertEquals(v015["key_preview"], p.keyPreview)
        assertEquals(v015["key_height_percent"], p.keyHeightPercent)
        // a user's choice is kept; a size out of range is clamped; a choice this version does not know reads as the default
        file.edit().putInt("key_label_size", 130).putString("light_mode", "off").putBoolean("kaomoji_tab", false).commit()
        assertEquals(130, KaonPrefs.from(context).keyLabelSize)
        assertEquals("off", KaonPrefs.from(context).lightMode)
        assertEquals(false, KaonPrefs.from(context).kaomojiTab)
        file.edit().putInt("key_label_size", 400).putString("light_mode", "turbo").commit()
        assertEquals(KaonPrefs.MAX_LABEL_SIZE, KaonPrefs.from(context).keyLabelSize)
        assertEquals("battery_saver", KaonPrefs.from(context).lightMode)
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.13 for voice typing on the Hinglish layout (added, never changed later): key to the default an empty store reads. */
    private val hinglishVoice: Map<String, Any> = linkedMapOf(
        "voice_hindi_script" to "latin",
    )

    @Test
    fun theHindiScriptOfVoiceTypingIsRegisteredWithItsDefaultAndDevanagariGivesTheOldBehaviourBack() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in hinglishVoice.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
        }
        assertEquals("voice_hindi_script", KaonPrefs.Keys.VOICE_HINDI_SCRIPT)
        assertEquals(hinglishVoice["voice_hindi_script"], KaonPrefs.Defaults.VOICE_HINDI_SCRIPT)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.voiceHindiLatin)
        // the voice switches of 0.1.13 keep their keys and defaults
        assertEquals(voice018["voice_quiet_speech"], p.voiceQuietSpeech)
        assertEquals(v015["voice_auto_language"], p.voiceAutoLanguage)
        // stored by name; Devanagari (0.1.13) is kept; a value this version does not know reads as the default
        p.voiceHindiLatin = false
        assertEquals("devanagari", file.getString("voice_hindi_script", null))
        assertEquals(false, KaonPrefs.from(context).voiceHindiLatin, "the user's own choice is kept")
        p.voiceHindiLatin = true
        assertEquals("latin", file.getString("voice_hindi_script", null))
        file.edit().putString("voice_hindi_script", "cyrillic").commit()
        assertEquals(true, KaonPrefs.from(context).voiceHindiLatin)
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.15 for the new next-word language data (added, never changed later): key to the default an empty store reads. */
    private val nextWordData: Map<String, Any> = linkedMapOf(
        "next_word_language_data" to true,
    )

    @Test
    fun theNextWordDataKeyIsRegisteredWithItsDefaultAndTheKeysNextToItKeepTheirs() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in nextWordData.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
        }
        assertEquals("next_word_language_data", KaonPrefs.Keys.NEXT_WORD_LANGUAGE_DATA)
        assertEquals(nextWordData["next_word_language_data"], KaonPrefs.Defaults.NEXT_WORD_LANGUAGE_DATA)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.nextWordLanguageData)
        // the switches next to it (suggestions, and the flick-up words it also changes) keep their keys and defaults
        assertEquals(true, p.suggestions)
        assertEquals(true, p.gestureFlickUp)
        assertEquals(true, p.gestureFlickUpHints)
        assertEquals(false, p.gestureFlickFillEveryKey)
        p.nextWordLanguageData = false
        assertEquals(false, KaonPrefs.from(context).nextWordLanguageData, "the user's own choice is kept")
        assertEquals(false, file.getBoolean("next_word_language_data", true))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.13 for swipe typing (added, never changed later): key to the default an empty store reads. */
    private val swipe0113: Map<String, Any> = linkedMapOf(
        "swipe_preview" to true,
        "swipe_context" to true,
    )

    @Test
    fun theSwipeKeysAreRegisteredWithTheirDefaultsAndSwipeTypingStaysOptIn() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in swipe0113.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_preview", KaonPrefs.Keys.SWIPE_PREVIEW)
        assertEquals("swipe_context", KaonPrefs.Keys.SWIPE_CONTEXT)
        val p = KaonPrefs.from(context)
        assertEquals(swipe0113["swipe_preview"], p.swipePreview)
        assertEquals(swipe0113["swipe_context"], p.swipeContext)
        // swipe typing itself keeps the default of the build type (off in release and debug, see SwipeDefaultTest)
        assertEquals(io.github.namanwtf.kaon.BuildConfig.SWIPE_TYPING_DEFAULT, p.swipeTyping)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        file.edit().putBoolean("swipe_preview", false).putBoolean("swipe_context", false).commit()
        assertEquals(false, KaonPrefs.from(context).swipePreview, "the user's own choice is kept")
        assertEquals(false, KaonPrefs.from(context).swipeContext, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.22 for swipe matching (added, never changed later): key to the default an empty store reads. */
    private val swipe0122: Map<String, Any> = linkedMapOf(
        "swipe_sharper" to true,
    )

    @Test
    fun theSharperSwipeMatchingKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in swipe0122.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
            assertTrue(key !in swipe0113 && key !in nextWordData && key !in shortcuts0113, "'$key' is also a key of another new feature")
        }
        assertEquals("swipe_sharper", KaonPrefs.Keys.SWIPE_SHARPER)
        assertEquals(swipe0122["swipe_sharper"], KaonPrefs.Defaults.SWIPE_SHARPER)
        val p = KaonPrefs.from(context)
        assertEquals(swipe0122["swipe_sharper"], p.swipeSharper)
        // the swipe switches next to it keep their keys and defaults
        assertEquals(swipe0113["swipe_preview"], p.swipePreview)
        assertEquals(swipe0113["swipe_context"], p.swipeContext)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        file.edit().putBoolean("swipe_sharper", false).commit()
        assertEquals(false, KaonPrefs.from(context).swipeSharper, "the user's own choice is kept")
        p.swipeSharper = true
        assertEquals(true, file.getBoolean("swipe_sharper", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.13 for text shortcuts and autofill on the bar (added, never changed later): key to the default an empty store reads. */
    private val shortcuts0113: Map<String, Any> = linkedMapOf(
        "text_shortcuts" to true,
        "shortcuts_on_space" to false,
        "inline_autofill" to true,
    )

    @Test
    fun theShortcutAndAutofillKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        for (key in shortcuts0113.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(key !in v015 && key !in gestures017 && key !in emoji018 && key !in voice018, "'$key' is not new")
            assertTrue(key !in split019 && key !in learn019 && key !in personal019 && key !in themes019 && key !in spatial && key !in habits && key !in splitGap, "'$key' is also a key of an older feature")
            assertTrue(key !in editing014 && key !in comfort && key !in hinglishVoice && key !in swipe0113, "'$key' is also a key of another new feature")
        }
        assertEquals("text_shortcuts", KaonPrefs.Keys.TEXT_SHORTCUTS)
        assertEquals("shortcuts_on_space", KaonPrefs.Keys.SHORTCUTS_ON_SPACE)
        assertEquals("inline_autofill", KaonPrefs.Keys.INLINE_AUTOFILL)
        val p = KaonPrefs.from(context)
        assertEquals(shortcuts0113["text_shortcuts"], p.textShortcuts)
        assertEquals(shortcuts0113["shortcuts_on_space"], p.shortcutsOnSpace, "nothing is replaced by itself unless asked")
        assertEquals(shortcuts0113["inline_autofill"], p.inlineAutofill)
        // the typing-habit keys next to them keep their keys and defaults
        assertEquals(habits["chat_shorthand"], p.chatShorthand)
        assertEquals(habits["learn_corrections"], p.learnCorrections)
        file.edit().putBoolean("text_shortcuts", false).putBoolean("shortcuts_on_space", true).putBoolean("inline_autofill", false).commit()
        val q = KaonPrefs.from(context)
        assertEquals(false, q.textShortcuts, "the user's own choice is kept")
        assertEquals(true, q.shortcutsOnSpace, "the user's own choice is kept")
        assertEquals(false, q.inlineAutofill, "the user's own choice is kept")
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.23 for the layout Hindi (Latin → देवनागरी) (added, never changed later): key to the default an empty store reads. */
    private val translit0123: Map<String, Any> = linkedMapOf(
        "translit_space" to true,
        "translit_swipe" to true,
    )

    @Test
    fun theHindiTransliterationKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113)
        for (key in translit0123.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("translit_space", KaonPrefs.Keys.TRANSLIT_SPACE)
        assertEquals("translit_swipe", KaonPrefs.Keys.TRANSLIT_SWIPE)
        assertEquals(translit0123["translit_space"], KaonPrefs.Defaults.TRANSLIT_SPACE)
        assertEquals(translit0123["translit_swipe"], KaonPrefs.Defaults.TRANSLIT_SWIPE)
        val p = KaonPrefs.from(context)
        assertEquals(translit0123["translit_space"], p.translitSpace)
        assertEquals(translit0123["translit_swipe"], p.translitSwipe)
        // the switches they sit next to, and the ones that act on every other layout, keep their keys and defaults
        assertEquals(mix["mix_languages"], p.mixLanguages)
        assertEquals(KaonPrefs.Defaults.AUTO_CORRECT, p.autoCorrect)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        file.edit().putBoolean("translit_space", false).putBoolean("translit_swipe", false).commit()
        val q = KaonPrefs.from(context)
        assertEquals(false, q.translitSpace, "the user's own choice is kept")
        assertEquals(false, q.translitSwipe, "the user's own choice is kept")
        p.translitSpace = true
        assertEquals(true, file.getBoolean("translit_space", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.24 for the digits in the corners of the top row (added, never changed later): key to the default an empty store reads. */
    private val topRow0124: Map<String, Any> = linkedMapOf(
        "top_row_number_hints" to false,
    )

    @Test
    fun theTopRowNumbersKeyIsRegisteredOffByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123)
        for (key in topRow0124.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("top_row_number_hints", KaonPrefs.Keys.TOP_ROW_NUMBER_HINTS)
        assertEquals(topRow0124["top_row_number_hints"], KaonPrefs.Defaults.TOP_ROW_NUMBER_HINTS)
        val p = KaonPrefs.from(context)
        assertEquals(false, p.topRowNumberHints, "the digits are not drawn unless the user asks for them")
        // the settings that act on the same digits keep their keys and defaults: the number row, the swipe down, the long press
        assertEquals(v015["number_row"], p.numberRow)
        assertEquals(v015["gesture_swipe_down_symbols"], p.gestureSwipeDownSymbols)
        assertEquals(v015["long_press_delay_ms"], p.longPressDelayMs)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("top_row_number_hints"), "nothing is written for a user who never chose")
        file.edit().putBoolean("top_row_number_hints", true).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(true, q.topRowNumberHints, "the user's own choice is kept")
        p.topRowNumberHints = false
        assertEquals(false, file.getBoolean("top_row_number_hints", true))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.24 for fixing missing apostrophes (added, never changed later): key to the default an empty store reads. */
    private val apostrophes0124: Map<String, Any> = linkedMapOf(
        "fix_apostrophes" to true,
    )

    @Test
    fun theFixApostrophesKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123)
        for (key in apostrophes0124.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("fix_apostrophes", KaonPrefs.Keys.FIX_APOSTROPHES)
        assertEquals(apostrophes0124["fix_apostrophes"], KaonPrefs.Defaults.FIX_APOSTROPHES)
        val p = KaonPrefs.from(context)
        assertEquals(apostrophes0124["fix_apostrophes"], p.fixApostrophes)
        // the correction switches next to it keep their keys and defaults
        assertEquals(KaonPrefs.Defaults.AUTO_CORRECT, p.autoCorrect)
        assertEquals(KaonPrefs.Defaults.CAREFUL_CORRECTION, p.carefulCorrection)
        assertEquals(habits["learn_corrections"], p.learnCorrections)
        file.edit().putBoolean("fix_apostrophes", false).commit()
        val q = KaonPrefs.from(context)
        assertEquals(false, q.fixApostrophes, "the user's own choice is kept")
        q.fixApostrophes = true
        assertEquals(true, file.getBoolean("fix_apostrophes", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.25 for the floating keyboard (added, never changed later): key to the default an empty store reads. */
    private val floating0125: Map<String, Any> = linkedMapOf(
        "floating_keyboard" to false,
        "floating_place" to "",
    )

    @Test
    fun theFloatingKeyboardKeysAreRegisteredOffByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124)
        for (key in floating0125.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("floating_keyboard", KaonPrefs.Keys.FLOATING_KEYBOARD)
        assertEquals("floating_place", KaonPrefs.Keys.FLOATING_PLACE)
        assertEquals(floating0125["floating_keyboard"], KaonPrefs.Defaults.FLOATING_KEYBOARD)
        assertEquals(floating0125["floating_place"], KaonPrefs.Defaults.FLOATING_PLACE)
        val p = KaonPrefs.from(context)
        assertEquals(false, p.floatingKeyboard, "the docked keyboard of 0.1.25 unless the user asks for it")
        assertEquals("", p.floatingPlace)
        assertEquals(io.github.namanwtf.kaon.keyboard.FloatPlaces(), p.floatingPlaces)
        // the settings it sets aside while floating keep their keys and defaults
        assertEquals(v015["one_handed"], p.oneHanded)
        assertEquals(v015["key_height_percent"], p.keyHeightPercent)
        assertEquals(split019["split_keyboard"], p.splitKeyboard)
        assertEquals("comfortable", p.bigScreenWidth)
        // the toolbar a user has (or the default one) gets no new button: Float is only there when added
        assertTrue(io.github.namanwtf.kaon.settings.ToolbarChoice.FLOAT !in p.toolbarItems)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("floating_keyboard") && !file.contains("floating_place"), "nothing is written for a user who never chose")
        file.edit().putBoolean("floating_keyboard", true).putString("floating_place", "portrait=0.0000,0.0000,300.0,90").commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(true, q.floatingKeyboard, "the user's own choice is kept")
        assertEquals(io.github.namanwtf.kaon.keyboard.FloatPlace(0f, 0f, 300f, 90), q.floatingPlaces.portrait, "and where they left it")
        q.floatingKeyboard = false
        assertEquals(false, file.getBoolean("floating_keyboard", true))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.25 for fixing missing apostrophes in swiped words (added, never changed later). */
    private val swipeApostrophes0125: Map<String, Any> = linkedMapOf(
        "fix_apostrophes_swipe" to true,
    )

    @Test
    fun theSwipedWordsApostropheKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125)
        for (key in swipeApostrophes0125.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("fix_apostrophes_swipe", KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE)
        assertEquals(swipeApostrophes0125["fix_apostrophes_swipe"], KaonPrefs.Defaults.FIX_APOSTROPHES_SWIPE)
        val p = KaonPrefs.from(context)
        assertEquals(swipeApostrophes0125["fix_apostrophes_swipe"], p.fixApostrophesSwipe)
        // the switches it depends on keep their keys and defaults
        assertEquals(apostrophes0124["fix_apostrophes"], p.fixApostrophes)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("fix_apostrophes_swipe"), "nothing is written for a user who never chose")
        file.edit().putBoolean("fix_apostrophes_swipe", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.fixApostrophesSwipe, "the user's own choice is kept")
        assertEquals(true, q.fixApostrophes, "and the typed words' switch is its own")
        q.fixApostrophesSwipe = true
        assertEquals(true, file.getBoolean("fix_apostrophes_swipe", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.26 for matching short swipes (added, never changed later). */
    private val swipe0126: Map<String, Any> = linkedMapOf(
        "swipe_short_words" to true,
    )

    @Test
    fun theShortWordsSwipeKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125)
        for (key in swipe0126.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_short_words", KaonPrefs.Keys.SWIPE_SHORT_WORDS)
        assertEquals(swipe0126["swipe_short_words"], KaonPrefs.Defaults.SWIPE_SHORT_WORDS)
        val p = KaonPrefs.from(context)
        assertEquals(swipe0126["swipe_short_words"], p.swipeShortWords)
        // the swipe switches next to it keep their keys and defaults
        assertEquals(swipe0122["swipe_sharper"], p.swipeSharper)
        assertEquals(swipe0113["swipe_context"], p.swipeContext)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("swipe_short_words"), "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_short_words", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeShortWords, "the user's own choice is kept")
        assertEquals(true, q.swipeSharper, "and sharper matching is its own switch")
        q.swipeShortWords = true
        assertEquals(true, file.getBoolean("swipe_short_words", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.25 for working before the first unlock after a restart (added, never changed later): key to the default an empty store reads. */
    private val beforeUnlock0125: Map<String, Any> = linkedMapOf(
        "work_before_unlock" to true,
    )

    @Test
    fun theBeforeUnlockKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126)
        for (key in beforeUnlock0125.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("work_before_unlock", KaonPrefs.Keys.WORK_BEFORE_UNLOCK)
        assertEquals(beforeUnlock0125["work_before_unlock"], KaonPrefs.Defaults.WORK_BEFORE_UNLOCK)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.workBeforeUnlock, "on unless the user switches it off")
        // the privacy switches next to it keep their keys and defaults
        assertEquals(v015["incognito_force"], p.incognitoForce)
        assertEquals(KaonPrefs.Defaults.CLIPBOARD_SUGGEST, p.clipboardSuggest)
        assertEquals(personal019["learn_personal"], p.learnPersonal)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("work_before_unlock"), "nothing is written for a user who never chose")
        file.edit().putBoolean("work_before_unlock", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.workBeforeUnlock, "the user's own choice is kept")
        q.workBeforeUnlock = true
        assertEquals(true, file.getBoolean("work_before_unlock", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.27 for matching long swipes (added, never changed later). */
    private val swipe0127: Map<String, Any> = linkedMapOf(
        "swipe_long_words" to true,
    )

    @Test
    fun theLongWordsSwipeKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125)
        for (key in swipe0127.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_long_words", KaonPrefs.Keys.SWIPE_LONG_WORDS)
        assertEquals(swipe0127["swipe_long_words"], KaonPrefs.Defaults.SWIPE_LONG_WORDS)
        val p = KaonPrefs.from(context)
        assertEquals(swipe0127["swipe_long_words"], p.swipeLongWords)
        // the swipe switches next to it keep their keys and defaults
        assertEquals(swipe0126["swipe_short_words"], p.swipeShortWords)
        assertEquals(swipe0122["swipe_sharper"], p.swipeSharper)
        assertEquals(swipe0113["swipe_context"], p.swipeContext)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("swipe_long_words"), "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_long_words", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeLongWords, "the user's own choice is kept")
        assertEquals(true, q.swipeShortWords, "and better short words is its own switch")
        q.swipeLongWords = true
        assertEquals(true, file.getBoolean("swipe_long_words", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.28 for picking "its" or "it's" by the sentence (added, never changed later). */
    private val its0128: Map<String, Any> = linkedMapOf(
        "its_by_sentence" to true,
    )

    @Test
    fun theItsBySentenceKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127)
        for (key in its0128.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("its_by_sentence", KaonPrefs.Keys.ITS_BY_SENTENCE)
        assertEquals(its0128["its_by_sentence"], KaonPrefs.Defaults.ITS_BY_SENTENCE)
        val p = KaonPrefs.from(context)
        assertEquals(its0128["its_by_sentence"], p.itsBySentence)
        // the apostrophe switches next to it keep their keys and defaults
        assertEquals(apostrophes0124["fix_apostrophes"], p.fixApostrophes)
        assertEquals(swipeApostrophes0125["fix_apostrophes_swipe"], p.fixApostrophesSwipe)
        assertEquals(swipe0113["swipe_context"], p.swipeContext)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("its_by_sentence"), "nothing is written for a user who never chose")
        file.edit().putBoolean("its_by_sentence", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.itsBySentence, "the user's own choice is kept")
        assertEquals(true, q.fixApostrophes, "and the apostrophe fix is its own switch")
        assertEquals(true, q.fixApostrophesSwipe, "as is the swiped words' one")
        q.itsBySentence = true
        assertEquals(true, file.getBoolean("its_by_sentence", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.29 for Kaon as Android's spell checker (added, never changed later). */
    private val spell0129: Map<String, Any> = linkedMapOf(
        "spell_accept_learned" to false,
    )

    @Test
    fun theSpellAcceptLearnedKeyIsRegisteredOffAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128)
        for (key in spell0129.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("spell_accept_learned", KaonPrefs.Keys.SPELL_ACCEPT_LEARNED)
        assertEquals(spell0129["spell_accept_learned"], KaonPrefs.Defaults.SPELL_ACCEPT_LEARNED)
        val p = KaonPrefs.from(context)
        assertEquals(false, p.spellAcceptLearned, "off for everyone who never chose")
        // the privacy switches next to it keep their keys and defaults
        assertEquals(beforeUnlock0125["work_before_unlock"], p.workBeforeUnlock)
        assertEquals(personal019["learn_personal"], p.learnPersonal)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("spell_accept_learned"), "nothing is written for a user who never chose")
        file.edit().putBoolean("spell_accept_learned", true).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(true, q.spellAcceptLearned, "the user's own choice is kept")
        q.spellAcceptLearned = false
        assertEquals(false, file.getBoolean("spell_accept_learned", true))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.30 for the pairs by the sentence and the light grammar fixes (added, never changed later). */
    private val context0130: Map<String, Any> = linkedMapOf(
        "pairs_by_sentence" to true,
        "light_grammar" to true,
    )

    @Test
    fun thePairsAndGrammarKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128,
            spell0129)
        for (key in context0130.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("pairs_by_sentence", KaonPrefs.Keys.PAIRS_BY_SENTENCE)
        assertEquals("light_grammar", KaonPrefs.Keys.LIGHT_GRAMMAR)
        assertEquals(context0130["pairs_by_sentence"], KaonPrefs.Defaults.PAIRS_BY_SENTENCE)
        assertEquals(context0130["light_grammar"], KaonPrefs.Defaults.LIGHT_GRAMMAR)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.pairsBySentence)
        assertEquals(true, p.lightGrammar)
        // the switches next to them keep their keys and defaults
        assertEquals(its0128["its_by_sentence"], p.itsBySentence)
        assertEquals(apostrophes0124["fix_apostrophes"], p.fixApostrophes)
        assertEquals(spell0129["spell_accept_learned"], p.spellAcceptLearned)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(!file.contains("pairs_by_sentence") && !file.contains("light_grammar"), "nothing is written for a user who never chose")
        file.edit().putBoolean("pairs_by_sentence", false).putBoolean("light_grammar", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.pairsBySentence, "the user's own choice is kept")
        assertEquals(false, q.lightGrammar, "the user's own choice is kept")
        assertEquals(true, q.itsBySentence, "and its/it's is its own switch")
        q.pairsBySentence = true
        q.lightGrammar = true
        assertEquals(true, file.getBoolean("pairs_by_sentence", false))
        assertEquals(true, file.getBoolean("light_grammar", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.30 for offline translation (added, never changed later). */
    private val translate0130: Map<String, Any> = linkedMapOf(
        "translate_button" to true,
    )

    @Test
    fun theTranslateButtonKeyIsRegisteredAndChangesNothingWithoutALanguageAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130)
        for (key in translate0130.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("translate_button", KaonPrefs.Keys.TRANSLATE_BUTTON)
        assertEquals(translate0130["translate_button"], KaonPrefs.Defaults.TRANSLATE_BUTTON)
        val p = KaonPrefs.from(context)
        // on, but it shows nothing until a language is downloaded: no model is on a phone that never tapped Download
        assertEquals(true, p.translateButton)
        assertEquals(emptyList(), io.github.namanwtf.kaon.translation.TranslationModels.installedLanguages(context))
        // the toolbar switches next to it keep their keys and defaults
        assertEquals(KaonPrefs.Defaults.TOOLBAR_BUTTON, p.toolbarButton)
        assertEquals(KaonPrefs.Defaults.TOOLBAR_CLASSIC, p.toolbarClassic)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("translate_button"), "nothing is written for a user who never chose")
        file.edit().putBoolean("translate_button", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.translateButton, "the user's own choice is kept")
        q.translateButton = true
        assertEquals(true, file.getBoolean("translate_button", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.32 for what happens while dictating (added, never changed later). */
    private val voice0132: Map<String, Any> = linkedMapOf(
        "voice_keep_screen_on" to true,
        "voice_stop_button" to true,
        "voice_keep_interrupted" to true,
    )

    @Test
    fun theWhileDictatingKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130)
        for (key in voice0132.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("voice_keep_screen_on", KaonPrefs.Keys.VOICE_KEEP_SCREEN_ON)
        assertEquals("voice_stop_button", KaonPrefs.Keys.VOICE_STOP_BUTTON)
        assertEquals("voice_keep_interrupted", KaonPrefs.Keys.VOICE_KEEP_INTERRUPTED)
        assertEquals(voice0132["voice_keep_screen_on"], KaonPrefs.Defaults.VOICE_KEEP_SCREEN_ON)
        assertEquals(voice0132["voice_stop_button"], KaonPrefs.Defaults.VOICE_STOP_BUTTON)
        assertEquals(voice0132["voice_keep_interrupted"], KaonPrefs.Defaults.VOICE_KEEP_INTERRUPTED)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.voiceKeepScreenOn)
        assertEquals(true, p.voiceStopButton)
        assertEquals(true, p.voiceKeepInterrupted)
        // the voice switches next to them keep their keys and defaults
        assertEquals(voice018["voice_quiet_speech"], p.voiceQuietSpeech)
        assertEquals(v015["voice_live_text"], p.voiceLiveText)
        assertEquals(v015["voice_key"], p.voiceKey)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(voice0132.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("voice_keep_screen_on", false).putBoolean("voice_stop_button", false).putBoolean("voice_keep_interrupted", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.voiceKeepScreenOn, "the user's own choice is kept")
        assertEquals(false, q.voiceStopButton, "the user's own choice is kept")
        assertEquals(false, q.voiceKeepInterrupted, "the user's own choice is kept")
        q.voiceKeepScreenOn = true
        q.voiceStopButton = true
        q.voiceKeepInterrupted = true
        for (key in voice0132.keys) assertEquals(true, file.getBoolean(key, false), key)
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.33 for the pairs by the sentence in German and French (added, never changed later). */
    private val pairsDeFr0133: Map<String, Any> = linkedMapOf(
        "pairs_de_fr" to true,
    )

    @Test
    fun theGermanAndFrenchPairsKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132)
        for (key in pairsDeFr0133.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("pairs_de_fr", KaonPrefs.Keys.PAIRS_DE_FR)
        assertEquals(pairsDeFr0133["pairs_de_fr"], KaonPrefs.Defaults.PAIRS_DE_FR)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.pairsDeFr)
        // the switches next to it keep their keys and defaults
        assertEquals(context0130["pairs_by_sentence"], p.pairsBySentence)
        assertEquals(context0130["light_grammar"], p.lightGrammar)
        assertEquals(its0128["its_by_sentence"], p.itsBySentence)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(!file.contains("pairs_de_fr"), "nothing is written for a user who never chose")
        // a user who turned the pairs off keeps them off, and this switch then does nothing
        file.edit().putBoolean("pairs_by_sentence", false).commit()
        val r = KaonPrefs.from(context)
        r.migrate()
        assertEquals(false, r.pairsBySentence, "the user's own choice is kept")
        assertTrue(!file.contains("pairs_de_fr"), "nothing is written for it")
        file.edit().clear().putBoolean("pairs_de_fr", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.pairsDeFr, "the user's own choice is kept")
        assertEquals(true, q.pairsBySentence, "and the English pairs are their own switch")
        q.pairsDeFr = true
        assertEquals(true, file.getBoolean("pairs_de_fr", false))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.33 for swipe typing (added, never changed later). */
    private val swipe0133: Map<String, Any> = linkedMapOf(
        "swipe_record" to false,
        "pairs_word_after" to true,
    )

    @Test
    fun theSwipeRecordingAndNextWordKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132)
        for (key in swipe0133.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_record", KaonPrefs.Keys.SWIPE_RECORD)
        assertEquals("pairs_word_after", KaonPrefs.Keys.PAIRS_WORD_AFTER)
        assertEquals(swipe0133["swipe_record"], KaonPrefs.Defaults.SWIPE_RECORD)
        assertEquals(swipe0133["pairs_word_after"], KaonPrefs.Defaults.PAIRS_WORD_AFTER)
        val p = KaonPrefs.from(context)
        assertEquals(false, p.swipeRecord, "recording is off until the user turns it on")
        assertEquals(true, p.pairsWordAfter)
        // the switches next to them keep their keys and defaults
        assertEquals(swipe0127["swipe_long_words"], p.swipeLongWords)
        assertEquals(context0130["pairs_by_sentence"], p.pairsBySentence)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(swipe0133.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_record", true).putBoolean("pairs_word_after", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(true, q.swipeRecord, "the user's own choice is kept")
        assertEquals(false, q.pairsWordAfter, "the user's own choice is kept")
        q.swipeRecord = false
        q.pairsWordAfter = true
        assertEquals(false, file.getBoolean("swipe_record", true))
        assertEquals(true, file.getBoolean("pairs_word_after", false))
        file.edit().clear().commit()
    }

    /**
     * Keys new after 0.1.33 (added, never changed later): the packs' next-word tables (on: a pack with its table suggests next
     * words; off is 0.1.33, as is a pack without its table) and Telex on the Vietnamese layout (off: 0.1.33).
     */
    private val packs0133: Map<String, Any> = linkedMapOf(
        "next_word_pack_languages" to true,
        "vietnamese_telex" to false,
    )

    @Test
    fun thePackNextWordAndTelexKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132)
        for (key in packs0133.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("next_word_pack_languages", KaonPrefs.Keys.NEXT_WORD_PACK_LANGUAGES)
        assertEquals("vietnamese_telex", KaonPrefs.Keys.VIETNAMESE_TELEX)
        assertEquals(packs0133["next_word_pack_languages"], KaonPrefs.Defaults.NEXT_WORD_PACK_LANGUAGES)
        assertEquals(packs0133["vietnamese_telex"], KaonPrefs.Defaults.VIETNAMESE_TELEX)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.nextWordPackLanguages)
        assertEquals(false, p.vietnameseTelex)
        // the next-word switch beside it keeps its key and default
        assertEquals(nextWordData["next_word_language_data"], p.nextWordLanguageData)
        p.migrate()
        assertTrue(packs0133.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("next_word_pack_languages", false).putBoolean("vietnamese_telex", true).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.nextWordPackLanguages, "the user's own choice is kept")
        assertEquals(true, q.vietnameseTelex, "the user's own choice is kept")
        q.nextWordPackLanguages = true
        q.vietnameseTelex = false
        assertEquals(true, file.getBoolean("next_word_pack_languages", false))
        assertEquals(false, file.getBoolean("vietnamese_telex", true))
        file.edit().clear().commit()
    }

    /** Keys new after 0.1.33 for the clipboard history (added, never changed later). */
    private val clipboard0133: Map<String, Any> = linkedMapOf(
        "clipboard_history" to false,
        "clipboard_history_keep" to "1h",
    )

    @Test
    fun theClipboardHistoryKeysAreRegisteredOffByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132)
        for (key in clipboard0133.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("clipboard_history", KaonPrefs.Keys.CLIPBOARD_HISTORY)
        assertEquals("clipboard_history_keep", KaonPrefs.Keys.CLIPBOARD_HISTORY_KEEP)
        assertEquals(clipboard0133["clipboard_history"], KaonPrefs.Defaults.CLIPBOARD_HISTORY)
        assertEquals(clipboard0133["clipboard_history_keep"], KaonPrefs.Defaults.CLIPBOARD_HISTORY_KEEP)
        val p = KaonPrefs.from(context)
        assertEquals(false, p.clipboardHistory, "off: nothing is kept, as in 0.1.33")
        assertEquals("1h", p.clipboardHistoryKeep)
        // the copied-text chip next to it keeps its key and default
        assertEquals(KaonPrefs.Defaults.CLIPBOARD_SUGGEST, p.clipboardSuggest)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(clipboard0133.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("clipboard_history", true).putString("clipboard_history_keep", "1d").commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(true, q.clipboardHistory, "the user's own choice is kept")
        assertEquals("1d", q.clipboardHistoryKeep, "the user's own choice is kept")
        file.edit().putString("clipboard_history_keep", "forever").commit()
        assertEquals("1h", KaonPrefs.from(context).clipboardHistoryKeep, "an unknown value reads as the default")
        q.clipboardHistory = false
        q.clipboardHistoryKeep = "15m"
        assertEquals(false, file.getBoolean("clipboard_history", true))
        assertEquals("15m", file.getString("clipboard_history_keep", null))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.33 for stronger correction of fast typing (added, never changed later). */
    private val strong0133: Map<String, Any> = linkedMapOf(
        "strong_correction" to true,
    )

    @Test
    fun theStrongCorrectionKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132)
        for (key in strong0133.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("strong_correction", KaonPrefs.Keys.STRONG_CORRECTION)
        assertEquals(strong0133["strong_correction"], KaonPrefs.Defaults.STRONG_CORRECTION)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.strongCorrection)
        // the correction switches next to it keep their keys and defaults
        assertEquals(spatial["spatial_correction"], p.spatialCorrection)
        assertEquals(v015["auto_correct"], p.autoCorrect)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(strong0133.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("strong_correction", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.strongCorrection, "the user's own choice is kept")
        q.strongCorrection = true
        assertEquals(true, file.getBoolean("strong_correction", false))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.36 for reading the words before a swipe with the "Better suggestions" download (never changed later). */
    private val swipe0136: Map<String, Any> = linkedMapOf(
        "swipe_model_context" to true,
    )

    @Test
    fun theSwipeModelContextKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133)
        for (key in swipe0136.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_model_context", KaonPrefs.Keys.SWIPE_MODEL_CONTEXT)
        assertEquals(swipe0136["swipe_model_context"], KaonPrefs.Defaults.SWIPE_MODEL_CONTEXT)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.swipeModelContext)
        // the swipe switches next to it keep their keys and defaults (swipe typing itself stays off by default)
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        assertEquals(true, p.swipeContext)
        assertEquals(true, p.swipeSharper)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(swipe0136.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_model_context", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeModelContext, "the user's own choice is kept")
        q.swipeModelContext = true
        assertEquals(true, file.getBoolean("swipe_model_context", false))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.36 for the words shown in the field while speaking (added, never changed later). */
    private val voiceLive0136: Map<String, Any> = linkedMapOf(
        "voice_live_in_text" to true,
    )

    @Test
    fun theWordsAsISpeakKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136)
        for (key in voiceLive0136.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("voice_live_in_text", KaonPrefs.Keys.VOICE_LIVE_IN_TEXT)
        assertEquals(voiceLive0136["voice_live_in_text"], KaonPrefs.Defaults.VOICE_LIVE_IN_TEXT)
        val p = KaonPrefs.from(context)
        assertEquals(voiceLive0136["voice_live_in_text"], p.voiceLiveInText)
        // "Show words while you speak", which it goes with, keeps its key and default
        assertEquals("voice_live_text", KaonPrefs.Keys.VOICE_LIVE_TEXT)
        assertEquals(true, p.voiceLiveText)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(voiceLive0136.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("voice_live_in_text", false).putBoolean("voice_live_text", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.voiceLiveInText, "the user's own choice is kept")
        assertEquals(false, q.voiceLiveText, "the user's own choice is kept")
        q.voiceLiveInText = true
        assertEquals(true, file.getBoolean("voice_live_in_text", false))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.36 for writing help (added, never changed later). */
    private val writing0136: Map<String, Any> = linkedMapOf(
        "writing_help_button" to true,
    )

    @Test
    fun theWritingHelpKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136)
        for (key in writing0136.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("writing_help_button", KaonPrefs.Keys.WRITING_HELP_BUTTON)
        assertEquals(writing0136["writing_help_button"], KaonPrefs.Defaults.WRITING_HELP_BUTTON)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.writingHelpButton)
        // the translate button beside it on the toolbar keeps its key and default
        assertEquals(translate0130["translate_button"], p.translateButton)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(writing0136.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("writing_help_button", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.writingHelpButton, "the user's own choice is kept")
        q.writingHelpButton = true
        assertEquals(true, file.getBoolean("writing_help_button", false))
        file.edit().clear().commit()
    }

    /** The keys new after 0.1.37 for Japanese and Chinese (added, never changed later). */
    private val cjk0137: Map<String, Any> = linkedMapOf(
        "cjk_learn" to true,
        "zh_shortcuts" to true,
    )

    @Test
    fun theJapaneseAndChineseKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136)
        for (key in cjk0137.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("cjk_learn", KaonPrefs.Keys.CJK_LEARN)
        assertEquals("zh_shortcuts", KaonPrefs.Keys.ZH_SHORTCUTS)
        assertEquals(cjk0137["cjk_learn"], KaonPrefs.Defaults.CJK_LEARN)
        assertEquals(cjk0137["zh_shortcuts"], KaonPrefs.Defaults.ZH_SHORTCUTS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.cjkLearn)
        assertEquals(true, p.zhShortcuts)
        // the incognito switch every learning follows keeps its key and default
        assertEquals(false, p.incognitoForce)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(cjk0137.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("cjk_learn", false).putBoolean("zh_shortcuts", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.cjkLearn, "the user's own choice is kept")
        assertEquals(false, q.zhShortcuts, "the user's own choice is kept")
        q.cjkLearn = true
        assertEquals(true, file.getBoolean("cjk_learn", false))
        file.edit().clear().commit()
    }

    /** The keys new after 0.1.37 for writing help's panel (added, never changed later). */
    private val writing0137: Map<String, Any> = linkedMapOf(
        "writing_show_changes" to true,
        "writing_try_again" to true,
        "writing_selection_first" to true,
        "writing_check_suggestions" to true,
    )

    @Test
    fun theWritingHelpPanelKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137)
        for (key in writing0137.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("writing_show_changes", KaonPrefs.Keys.WRITING_SHOW_CHANGES)
        assertEquals("writing_try_again", KaonPrefs.Keys.WRITING_TRY_AGAIN)
        assertEquals("writing_selection_first", KaonPrefs.Keys.WRITING_SELECTION_FIRST)
        assertEquals("writing_check_suggestions", KaonPrefs.Keys.WRITING_CHECK_SUGGESTIONS)
        assertEquals(writing0137["writing_show_changes"], KaonPrefs.Defaults.WRITING_SHOW_CHANGES)
        assertEquals(writing0137["writing_try_again"], KaonPrefs.Defaults.WRITING_TRY_AGAIN)
        assertEquals(writing0137["writing_selection_first"], KaonPrefs.Defaults.WRITING_SELECTION_FIRST)
        assertEquals(writing0137["writing_check_suggestions"], KaonPrefs.Defaults.WRITING_CHECK_SUGGESTIONS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.writingShowChanges)
        assertEquals(true, p.writingTryAgain)
        assertEquals(true, p.writingSelectionFirst)
        assertEquals(true, p.writingCheckSuggestions)
        // the Writing help button they go with keeps its key and default
        assertEquals(writing0136["writing_help_button"], p.writingHelpButton)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(writing0137.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("writing_show_changes", false).putBoolean("writing_try_again", false)
            .putBoolean("writing_selection_first", false).putBoolean("writing_check_suggestions", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.writingShowChanges, "the user's own choice is kept")
        assertEquals(false, q.writingTryAgain, "the user's own choice is kept")
        assertEquals(false, q.writingSelectionFirst, "the user's own choice is kept")
        assertEquals(false, q.writingCheckSuggestions, "the user's own choice is kept")
        q.writingTryAgain = true
        assertEquals(true, file.getBoolean("writing_try_again", false))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.37 for stickers (added, never changed later). */
    private val stickers0137: Map<String, Any> = linkedMapOf(
        "stickers" to true,
    )

    @Test
    fun theStickersKeyIsRegisteredWithItsDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137)
        for (key in stickers0137.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("stickers", KaonPrefs.Keys.STICKERS)
        assertEquals(stickers0137["stickers"], KaonPrefs.Defaults.STICKERS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.stickers)
        // the emoji settings beside it keep their keys and defaults
        assertEquals(emoji018["suggest_emoji"], p.suggestEmoji)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(stickers0137.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("stickers", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.stickers, "the user's own choice is kept")
        q.stickers = true
        assertEquals(true, file.getBoolean("stickers", false))
        file.edit().clear().commit()
    }

    /** The keys new after 0.1.37 for "Kaon in <language>" (docs/TRANSLATIONS.md; added, never changed later). */
    private val ui0137: Map<String, Any> = linkedMapOf(
        "ui_language" to "",
        "ui_language_offer" to true,
    )

    @Test
    fun theAppLanguageKeysAreRegisteredWithTheirDefaultsAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137)
        for (key in ui0137.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("ui_language", KaonPrefs.Keys.UI_LANGUAGE)
        assertEquals("ui_language_offer", KaonPrefs.Keys.UI_LANGUAGE_OFFER)
        assertEquals(ui0137["ui_language"], KaonPrefs.Defaults.UI_LANGUAGE)
        assertEquals(ui0137["ui_language_offer"], KaonPrefs.Defaults.UI_LANGUAGE_OFFER)
        val p = KaonPrefs.from(context)
        assertEquals("", p.uiLanguage, "the phone's language: Kaon in English, as before, until a translation is downloaded")
        assertEquals(true, p.uiLanguageOffer)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(ui0137.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putString("ui_language", "en").putBoolean("ui_language_offer", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals("en", q.uiLanguage, "the user's own choice is kept")
        assertEquals(false, q.uiLanguageOffer, "the user's own choice is kept")
        q.uiLanguageOffer = true
        assertEquals(true, file.getBoolean("ui_language_offer", false))
        file.edit().clear().commit()
    }

    /** The keys new after 0.1.37 for the swipes' word choice and where the user's swipes lie (never changed later). */
    private val swipe0137: Map<String, Any> = linkedMapOf(
        "swipe_word_choice" to true,
        "swipe_learn_offset" to true,
    )

    @Test
    fun theSwipeWordChoiceAndOffsetKeysAreRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137)
        for (key in swipe0137.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_word_choice", KaonPrefs.Keys.SWIPE_WORD_CHOICE)
        assertEquals("swipe_learn_offset", KaonPrefs.Keys.SWIPE_LEARN_OFFSET)
        assertEquals(swipe0137["swipe_word_choice"], KaonPrefs.Defaults.SWIPE_WORD_CHOICE)
        assertEquals(swipe0137["swipe_learn_offset"], KaonPrefs.Defaults.SWIPE_LEARN_OFFSET)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.swipeWordChoice)
        assertEquals(true, p.swipeLearnOffset)
        // the swipe switches next to them keep their keys and defaults (swipe typing itself stays off by default), and so does
        // "Learn how you type", whose file the swipes' offset is kept in
        assertEquals(KaonPrefs.Defaults.SWIPE_TYPING, p.swipeTyping)
        assertEquals(true, p.swipeLongWords)
        assertEquals(false, p.swipeRecord)
        assertEquals(KaonPrefs.Defaults.LEARN_TOUCH, p.learnTouch)
        // an update finds nothing to bring up to date for them
        p.migrate()
        assertTrue(swipe0137.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_word_choice", false).putBoolean("swipe_learn_offset", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeWordChoice, "the user's own choice is kept")
        assertEquals(false, q.swipeLearnOffset, "the user's own choice is kept")
        q.swipeWordChoice = true
        assertEquals(true, file.getBoolean("swipe_word_choice", false))
        q.swipeLearnOffset = true
        assertEquals(true, file.getBoolean("swipe_learn_offset", false))
        file.edit().clear().commit()
    }

    /** The key new after 0.1.38 for the Writing help button before the download (added, never changed later). */
    private val writing0138: Map<String, Any> = linkedMapOf(
        "writing_button_before_download" to true,
    )

    @Test
    fun theWritingButtonBeforeTheDownloadIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137, swipe0137)
        for (key in writing0138.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("writing_button_before_download", KaonPrefs.Keys.WRITING_BUTTON_BEFORE_DOWNLOAD)
        assertEquals(writing0138["writing_button_before_download"], KaonPrefs.Defaults.WRITING_BUTTON_BEFORE_DOWNLOAD)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.writingButtonBeforeDownload)
        // the Writing help button it goes with keeps its key and its default (on)
        assertEquals(writing0136["writing_help_button"], p.writingHelpButton)
        // an update finds nothing to bring up to date
        p.migrate()
        assertTrue(writing0138.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        // a user who turned the Writing help button off keeps it off: no button, before or after the download
        file.edit().putBoolean("writing_help_button", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.writingHelpButton, "the user's own choice is kept")
        assertEquals(true, q.writingButtonBeforeDownload, "(it only matters with the button on)")
        file.edit().clear().putBoolean("writing_button_before_download", false).commit()
        val r = KaonPrefs.from(context)
        r.migrate()
        assertEquals(false, r.writingButtonBeforeDownload, "the user's own choice is kept")
        r.writingButtonBeforeDownload = true
        assertEquals(true, file.getBoolean("writing_button_before_download", false))
        file.edit().clear().commit()
    }

    /** After 0.1.38: "Voice packs" (Settings, Voice typing), on; off, every language is dictated with Whisper as in 0.1.38. */
    private val voicePacks0138: Map<String, Any> = linkedMapOf(
        "voice_packs" to true,
    )

    @Test
    fun theVoicePacksKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137, swipe0137, writing0138)
        for (key in voicePacks0138.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("voice_packs", KaonPrefs.Keys.VOICE_PACKS)
        assertEquals(voicePacks0138["voice_packs"], KaonPrefs.Defaults.VOICE_PACKS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.voicePacks)
        // the voice switches next to it keep their keys and defaults
        assertEquals(voice018["voice_quiet_speech"], p.voiceQuietSpeech)
        assertEquals(KaonPrefs.Defaults.VOICE_LIVE_TEXT, p.voiceLiveText)
        assertEquals(voice0132["voice_keep_interrupted"], p.voiceKeepInterrupted)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(voicePacks0138.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("voice_packs", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.voicePacks, "the user's own choice is kept")
        q.voicePacks = true
        assertEquals(true, file.getBoolean("voice_packs", false))
        file.edit().clear().commit()
    }

    /** After 0.1.39: "Swipe through every key (Indian scripts)" (Settings, Gestures), on; off, the InScript swipe keys of 0.1.39. */
    private val swipeIndic0139: Map<String, Any> = linkedMapOf(
        "swipe_indic_keys" to true,
    )

    @Test
    fun theSwipeIndicKeysKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137, swipe0137, writing0138, voicePacks0138)
        for (key in swipeIndic0139.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_indic_keys", KaonPrefs.Keys.SWIPE_INDIC_KEYS)
        assertEquals(swipeIndic0139["swipe_indic_keys"], KaonPrefs.Defaults.SWIPE_INDIC_KEYS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.swipeIndicKeys)
        // the swipe switches next to it keep their keys and defaults
        assertEquals(swipe0137["swipe_word_choice"], p.swipeWordChoice)
        assertEquals(swipe0137["swipe_learn_offset"], p.swipeLearnOffset)
        assertEquals(KaonPrefs.Defaults.TRANSLIT_SWIPE, p.translitSwipe)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(swipeIndic0139.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_indic_keys", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeIndicKeys, "the user's own choice is kept")
        q.swipeIndicKeys = true
        assertEquals(true, file.getBoolean("swipe_indic_keys", false))
        file.edit().clear().commit()
    }

    /** After 0.1.39: "Elided words in one swipe" (Settings, Gestures), on; off, French, Italian and Catalan swipe as in 0.1.39. */
    private val swipe0139: Map<String, Any> = linkedMapOf(
        "swipe_elisions" to true,
    )

    @Test
    fun theElidedSwipeWordsKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137, swipe0137, writing0138, voicePacks0138,
            swipeIndic0139)
        for (key in swipe0139.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("swipe_elisions", KaonPrefs.Keys.SWIPE_ELISIONS)
        assertEquals(swipe0139["swipe_elisions"], KaonPrefs.Defaults.SWIPE_ELISIONS)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.swipeElisions)
        // the swipe switches next to it keep their keys and defaults
        assertEquals(swipe0137["swipe_word_choice"], p.swipeWordChoice)
        assertEquals(swipe0137["swipe_learn_offset"], p.swipeLearnOffset)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(swipe0139.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("swipe_elisions", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.swipeElisions, "the user's own choice is kept")
        q.swipeElisions = true
        assertEquals(true, file.getBoolean("swipe_elisions", false))
        file.edit().clear().commit()
    }

    /** After 0.1.39: "More slips caught when typing in a hurry" (Settings, Typing), on; off, auto-correct is exactly 0.1.39's. */
    private val hurried0139: Map<String, Any> = linkedMapOf(
        "hurried_correction" to true,
    )

    @Test
    fun theHurriedCorrectionKeyIsRegisteredOnByDefaultAndAUsersChoiceIsKept() {
        val file = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val registered = SettingsRegistry.entries.mapNotNull { it.prefKey }.toSet()
        val older = listOf(v015, gestures017, emoji018, voice018, split019, learn019, personal019, themes019, spatial, habits,
            splitGap, mix, editing014, comfort, hinglishVoice, nextWordData, swipe0113, swipe0122, shortcuts0113, translit0123,
            topRow0124, apostrophes0124, floating0125, swipeApostrophes0125, swipe0126, beforeUnlock0125, swipe0127, its0128, spell0129,
            context0130, translate0130, voice0132, pairsDeFr0133, swipe0133, packs0133, clipboard0133, strong0133,
            swipe0136, voiceLive0136, writing0136, cjk0137, writing0137, stickers0137, ui0137, swipe0137, writing0138, voicePacks0138,
            swipeIndic0139, swipe0139)
        for (key in hurried0139.keys) {
            assertTrue(key in KaonPrefs.Keys.ALL, "'$key' is missing from KaonPrefs.Keys.ALL")
            assertTrue(key in registered, "'$key' has no control in the settings")
            assertTrue(older.none { key in it }, "'$key' is also a key of an older feature")
        }
        assertEquals("hurried_correction", KaonPrefs.Keys.HURRIED_CORRECTION)
        assertEquals(hurried0139["hurried_correction"], KaonPrefs.Defaults.HURRIED_CORRECTION)
        val p = KaonPrefs.from(context)
        assertEquals(true, p.hurriedCorrection)
        // the correction switches next to it keep their keys and defaults
        assertEquals(strong0133["strong_correction"], p.strongCorrection)
        assertEquals(spatial["spatial_correction"], p.spatialCorrection)
        assertEquals(v015["auto_correct"], p.autoCorrect)
        // an update finds nothing to bring up to date for it
        p.migrate()
        assertTrue(hurried0139.keys.none { file.contains(it) }, "nothing is written for a user who never chose")
        file.edit().putBoolean("hurried_correction", false).commit()
        val q = KaonPrefs.from(context)
        q.migrate()
        assertEquals(false, q.hurriedCorrection, "the user's own choice is kept")
        q.hurriedCorrection = true
        assertEquals(true, file.getBoolean("hurried_correction", false))
        file.edit().clear().commit()
    }
}
