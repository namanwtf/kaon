package io.github.namanwtf.kaon.ui.screens

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.gestures.GestureSensitivity
import io.github.namanwtf.kaon.keyboard.BigScreenWidth
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.BigScreenSketch
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.DisclosureGroup
import io.github.namanwtf.kaon.ui.components.GestureIllustration
import io.github.namanwtf.kaon.ui.components.KeyboardPreview
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.Reveal
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SliderRow
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.ThemeChoice
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.GestureKind
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.NoLanguagePacks
import io.github.namanwtf.kaon.ui.state.SettingGroups
import io.github.namanwtf.kaon.ui.state.UiThemeSpec

@Composable
fun TypingScreen(
    model: PrefsModel,
    onOpenOwnWords: () -> Unit = {},
    /** The "Better suggestions" downloads (docs/PREDICTION_PACKS.md); the app passes the real ones, previews and tests none. */
    predictions: LanguagePacksHost = NoLanguagePacks,
    /** The "Emoji in your languages" downloads (docs/EMOJI.md); the app passes the real ones, previews and tests none. */
    emojiPacks: LanguagePacksHost = NoLanguagePacks,
    /** Settings, Stickers (docs/STICKERS.md). */
    onOpenStickers: () -> Unit = {},
    onBack: () -> Unit,
) {
    SettingsScaffold(stringResource(R.string.ui_typing_title), onBack) {
        SectionTitle(stringResource(R.string.ui_typing_section_help))
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_auto_cap, KaonPrefs::autoCapitalise, summary = R.string.ui_auto_cap_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_auto_correct, KaonPrefs::autoCorrect, summary = R.string.ui_auto_correct_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_spatial_correct, KaonPrefs::spatialCorrection, summary = R.string.ui_spatial_correct_summary, enabled = model.read { autoCorrect })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_strong_correct, KaonPrefs::strongCorrection, summary = R.string.ui_strong_correct_summary, enabled = model.read { autoCorrect && spatialCorrection })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_hurried_correct, KaonPrefs::hurriedCorrection, summary = R.string.ui_hurried_correct_summary, enabled = model.read { autoCorrect && spatialCorrection })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_careful_correct, KaonPrefs::carefulCorrection, summary = R.string.ui_careful_correct_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_fix_apostrophes, KaonPrefs::fixApostrophes, summary = R.string.ui_fix_apostrophes_summary)
            RowDivider()
            // the same fix for swiped words: dimmed while the fix itself or swipe typing is off (it then does nothing)
            PrefSwitchRow(model, R.string.ui_fix_apostrophes_swipe, KaonPrefs::fixApostrophesSwipe, summary = R.string.ui_fix_apostrophes_swipe_summary, enabled = model.read { fixApostrophes && swipeTyping })
            RowDivider()
            // "its" or "it's" by the word before: for swiped and typed words alike, so it needs neither switch above
            PrefSwitchRow(model, R.string.ui_its_by_sentence, KaonPrefs::itsBySentence, summary = R.string.ui_its_by_sentence_summary)
            RowDivider()
            // the other pairs and the light grammar: typed and swiped words and the spell checker alike, so never dimmed
            PrefSwitchRow(model, R.string.ui_pairs_by_sentence, KaonPrefs::pairsBySentence, summary = R.string.ui_pairs_by_sentence_summary)
            RowDivider()
            // the same for German and French: dimmed while the pairs are off (it then does nothing)
            PrefSwitchRow(model, R.string.ui_pairs_de_fr, KaonPrefs::pairsDeFr, summary = R.string.ui_pairs_de_fr_summary, enabled = model.read { pairsBySentence })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_pairs_word_after, KaonPrefs::pairsWordAfter, summary = R.string.ui_pairs_word_after_summary, enabled = model.read { pairsBySentence && swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_light_grammar, KaonPrefs::lightGrammar, summary = R.string.ui_light_grammar_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_suggestions, KaonPrefs::suggestions, summary = R.string.ui_suggestions_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_next_word_data, KaonPrefs::nextWordLanguageData, summary = R.string.ui_next_word_data_summary, enabled = model.read { suggestions })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_next_word_pack_languages, KaonPrefs::nextWordPackLanguages, summary = R.string.ui_next_word_pack_languages_summary, enabled = model.read { suggestions })
            RowDivider()
            // the autofill chips on the bar: Android 11 and later only (the system asks the keyboard for them from then on), and
            // only in a build that declares them (R.bool.kaon_inline_autofill)
            if (io.github.namanwtf.kaon.ime.autofill.InlineAutofill.declared(androidx.compose.ui.platform.LocalContext.current)) {
                PrefSwitchRow(model, R.string.ui_inline_autofill, KaonPrefs::inlineAutofill, summary = R.string.ui_inline_autofill_summary)
                RowDivider()
            }
            PrefSwitchRow(model, R.string.ui_double_space, KaonPrefs::doubleSpacePeriod, summary = R.string.ui_double_space_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_smart_punct, KaonPrefs::smartPunctuation, summary = R.string.ui_smart_punct_summary)
        }
        BetterSuggestionsSection(model, predictions)
        SectionTitle(stringResource(R.string.ui_learning_section))
        SettingsGroup { LearningRows(model) }
        // the words and shortcuts the user adds by hand: their own screen (a list, an editor), linked from here
        SettingsGroup {
            ActionRow(title = stringResource(R.string.ui_own_title), summary = stringResource(R.string.ui_own_open_summary), onClick = onOpenOwnWords)
        }
        SectionTitle(stringResource(R.string.ui_typing_section_keys))
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_number_row, KaonPrefs::numberRow, summary = R.string.ui_number_row_summary)
            RowDivider()
            // the digits in the corners of the top row: there are none while the number row is shown, so dimmed then
            PrefSwitchRow(model, R.string.ui_top_row_numbers, KaonPrefs::topRowNumberHints, summary = R.string.ui_top_row_numbers_summary, enabled = model.read { !numberRow })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_key_preview, KaonPrefs::keyPreview, summary = R.string.ui_key_preview_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_faster_backspace, KaonPrefs::fasterBackspace, summary = R.string.ui_faster_backspace_summary)
        }
        // timings most people never touch: can be folded away (open to begin with, so nothing is hidden), remembered open or closed
        DisclosureGroup(
            id = SettingGroups.TYPING_FINE_TUNING,
            defaultOpen = true,
            title = stringResource(R.string.ui_typing_fine_tuning),
            summary = stringResource(R.string.ui_typing_fine_tuning_summary),
        ) {
            SettingsGroup {
                val delay = model.read { longPressDelayMs }
                SliderRow(
                    title = stringResource(R.string.ui_long_press),
                    summary = stringResource(R.string.ui_long_press_summary),
                    valueText = stringResource(R.string.ui_value_ms, delay),
                    value = delay,
                    range = 150..1000,
                    step = 50,
                    onValueChange = { model.prefs.longPressDelayMs = it },
                )
            }
        }
        SectionTitle(stringResource(R.string.ui_toolbar_section))
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_toolbar_button, KaonPrefs::toolbarButton, summary = R.string.ui_toolbar_button_summary)
            ToolbarChoiceRows(model)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_emoji_key, KaonPrefs::emojiKey, summary = R.string.ui_emoji_key_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_comma_settings, KaonPrefs::commaSettings, summary = R.string.ui_comma_settings_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_suggest_emoji, KaonPrefs::suggestEmoji, summary = R.string.ui_suggest_emoji_summary)
            RowDivider()
            PrefSwitchRow(model, R.string.ui_fewer_emoji, KaonPrefs::fewerEmoji, summary = R.string.ui_fewer_emoji_summary, enabled = model.read { suggestEmoji })
            RowDivider()
            EmojiComfortRows(model)
            ActionRow(
                title = stringResource(R.string.stickers),
                summary = stringResource(if (model.read { stickers }) R.string.ui_nav_stickers_summary else R.string.ui_light_off),
                onClick = onOpenStickers,
            )
            RowDivider()
            val context = LocalContext.current
            var cleared by remember { mutableStateOf(false) }
            var confirm by rememberSaveable { mutableStateOf(false) }
            ActionRow(
                title = stringResource(R.string.ui_emoji_clear),
                summary = stringResource(if (cleared) R.string.ui_emoji_cleared else R.string.ui_emoji_clear_summary),
                onClick = { confirm = true },
                destructive = true,
            )
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text(stringResource(R.string.ui_emoji_clear_confirm_title)) },
                    text = { Text(stringResource(R.string.ui_emoji_clear_confirm_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirm = false
                            EmojiStore.from(context).clear()
                            cleared = true
                        }) { Text(stringResource(R.string.ui_emoji_clear_confirm_yes)) }
                    },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.ui_cancel)) } },
                )
            }
        }
        BetterSuggestionsSection(model, emojiPacks, EMOJI_TEXTS)
    }
}

/** "Learn how you type" with its reset, "Learn names and places", "Learn from your corrections" and the chat shorthand. */
@Composable
private fun LearningRows(model: PrefsModel) {
    PrefSwitchRow(model, R.string.ui_learn_touch, KaonPrefs::learnTouch, summary = R.string.ui_learn_touch_summary)
    RowDivider()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resets by rememberSaveable { mutableStateOf(0) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    // read off the main thread (the file may not be loaded yet); read again after a reset
    val load = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current
    val summary by produceState<TouchModelStore.Summary?>(null, resets) {
        value = withContext(load) { TouchModelStore.get(context).summary() }
    }
    val learned = summary
    ActionRow(
        title = stringResource(R.string.ui_learn_touch_reset),
        summary = when {
            resets > 0 && (learned == null || learned.taps == 0L) -> stringResource(R.string.ui_learn_touch_reset_done)
            learned == null || learned.taps == 0L -> stringResource(R.string.ui_learn_touch_reset_empty)
            else -> stringResource(R.string.ui_learn_touch_reset_summary, learned.taps, learned.keyboards)
        },
        onClick = { confirm = true },
        destructive = true,
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.ui_learn_touch_reset_confirm_title)) },
            text = { Text(stringResource(R.string.ui_learn_touch_reset_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    // off the main thread: the reset may wait for a save in progress (the file is written under the same lock)
                    scope.launch {
                        withContext(Dispatchers.IO) { TouchModelStore.get(context).reset() }
                        resets++
                    }
                }) { Text(stringResource(R.string.ui_learn_touch_reset_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
    RowDivider()
    PrefSwitchRow(model, R.string.ui_learn_names, KaonPrefs::learnNames, summary = R.string.ui_learn_names_summary)
    RowDivider()
    PrefSwitchRow(model, R.string.ui_learn_corrections, KaonPrefs::learnCorrections, summary = R.string.ui_learn_corrections_summary)
    RowDivider()
    PrefSwitchRow(model, R.string.ui_chat_shorthand, KaonPrefs::chatShorthand, summary = R.string.ui_chat_shorthand_summary)
}

@Composable
fun GesturesScreen(model: PrefsModel, onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.ui_gestures_title), onBack) {
        SectionTitle(stringResource(R.string.ui_gestures_section_swipe))
        GestureCard(
            model = model,
            kind = GestureKind.SWIPE_TYPING,
            title = R.string.ui_swipe_typing,
            summary = R.string.ui_swipe_typing_summary,
            animation = R.string.ui_swipe_typing_anim,
            prop = KaonPrefs::swipeTyping,
        ) {
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_preview, KaonPrefs::swipePreview, summary = R.string.ui_swipe_preview_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_context, KaonPrefs::swipeContext, summary = R.string.ui_swipe_context_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_model_context, KaonPrefs::swipeModelContext, summary = R.string.ui_swipe_model_context_summary, enabled = model.read { swipeTyping && swipeContext })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_sharper, KaonPrefs::swipeSharper, summary = R.string.ui_swipe_sharper_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_short_words, KaonPrefs::swipeShortWords, summary = R.string.ui_swipe_short_words_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_long_words, KaonPrefs::swipeLongWords, summary = R.string.ui_swipe_long_words_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_word_choice, KaonPrefs::swipeWordChoice, summary = R.string.ui_swipe_word_choice_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_learn_offset, KaonPrefs::swipeLearnOffset, summary = R.string.ui_swipe_learn_offset_summary, enabled = model.read { swipeTyping })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_swipe_indic_keys, KaonPrefs::swipeIndicKeys, summary = R.string.ui_swipe_indic_keys_summary, enabled = model.read { swipeTyping })
            PrefSwitchRow(model, R.string.ui_swipe_elisions, KaonPrefs::swipeElisions, summary = R.string.ui_swipe_elisions_summary, enabled = model.read { swipeTyping })
            RowDivider()
            SwipeRecordSwitch(model, enabled = model.read { swipeTyping })
            SwipeRecordRows()
        }
        // Where the neural swipe model is off on this phone (see NeuralGuard) say so plainly, and without alarm.
        val appContext = LocalContext.current.applicationContext
        // the guard reads a file and /proc/cpuinfo (and may write its markers): not on the main thread
        val load = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current
        val neuralStatus by produceState(NeuralStatus.AVAILABLE, appContext) {
            value = withContext(load) { NeuralGuards.get(appContext).status() }
        }
        val simpleDecoder = neuralStatus != NeuralStatus.AVAILABLE
        if (!model.read { swipeTyping }) BodyNote(stringResource(R.string.ui_swipe_off_hint))
        else if (simpleDecoder) BodyNote(stringResource(R.string.ui_swipe_decoder_simple))
        SectionTitle(stringResource(R.string.ui_gestures_section_gestures))
        GestureCard(model, GestureKind.FLICK_UP, R.string.ui_g_flick, R.string.ui_g_flick_summary, R.string.ui_g_flick_anim, KaonPrefs::gestureFlickUp) {
            RowDivider()
            PrefSwitchRow(model, R.string.ui_g_hints, KaonPrefs::gestureFlickUpHints, summary = R.string.ui_g_hints_summary, enabled = model.read { gestureFlickUp })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_g_fill_keys, KaonPrefs::gestureFlickFillEveryKey, summary = R.string.ui_g_fill_keys_summary, enabled = model.read { gestureFlickUp })
        }
        // The gesture that can delete by surprise is off by default. It and its undo sit in a group that can be folded away; the
        // group starts open (so nothing that existed is hidden) and remembers what the user chose. The order of the cards is the
        // order they always had: flick, delete and undo, symbols, space bar.
        // undo only counts while it can act (its row is greyed out while deleting is off), so the number is what the rows below show
        val deleteAndUndoOn = model.read { (if (gestureSwipeLeftDelete) 1 else 0) + (if (gestureSwipeLeftDelete && gestureSwipeRightUndo) 1 else 0) }
        DisclosureGroup(
            id = SettingGroups.GESTURES_ADVANCED,
            defaultOpen = true,
            title = stringResource(R.string.ui_g_advanced),
            summary = stringResource(R.string.ui_g_advanced_summary, deleteAndUndoOn, 2),
        ) {
            GestureCard(model, GestureKind.SWIPE_LEFT_DELETE, R.string.ui_g_delete, R.string.ui_g_delete_summary, R.string.ui_g_delete_anim, KaonPrefs::gestureSwipeLeftDelete) {
                RowDivider()
                PrefSwitchRow(model, R.string.ui_g_undo, KaonPrefs::gestureSwipeRightUndo, summary = R.string.ui_g_undo_summary, enabled = model.read { gestureSwipeLeftDelete })
                RowDivider()
                PrefSwitchRow(model, R.string.ui_g_delete_run, KaonPrefs::gestureDeleteRun, summary = R.string.ui_g_delete_run_summary, enabled = model.read { gestureSwipeLeftDelete })
            }
        }
        GestureCard(model, GestureKind.SWIPE_DOWN_SYMBOLS, R.string.ui_g_symbols, R.string.ui_g_symbols_summary, R.string.ui_g_symbols_anim, KaonPrefs::gestureSwipeDownSymbols)
        GestureCard(model, GestureKind.TRACKPAD, R.string.ui_g_trackpad, R.string.ui_g_trackpad_summary, R.string.ui_g_trackpad_anim, KaonPrefs::gestureTrackpad) {
            RowDivider()
            PrefSwitchRow(model, R.string.ui_g_trackpad_hold, KaonPrefs::gestureTrackpadLongPress, summary = R.string.ui_g_trackpad_hold_summary, enabled = model.read { gestureTrackpad })
            RowDivider()
            PrefSwitchRow(model, R.string.ui_g_trackpad_select, KaonPrefs::gestureTrackpadSelect, summary = R.string.ui_g_trackpad_select_summary, enabled = model.read { gestureTrackpad })
        }
        // 0.1.7: a slide from the delete key; a plain switch below the cards that were there before (their order is unchanged)
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_g_backspace_slide, KaonPrefs::gestureBackspaceSlide, summary = R.string.ui_g_backspace_slide_summary)
        }
        AnchoredSection(stringResource(R.string.ui_gestures_section_sensitivity)) {
        SectionTitle(stringResource(R.string.ui_gestures_section_sensitivity))
        SettingsGroup {
            val sensitivity = model.read { GestureSensitivity.fromId(gestureSensitivity) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ui_g_sens_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.ui_g_sens_summary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SegmentedChoice(
                    options = listOf(
                        GestureSensitivity.LIGHT to stringResource(R.string.ui_sens_light),
                        GestureSensitivity.NORMAL to stringResource(R.string.ui_sens_normal),
                        GestureSensitivity.FIRM to stringResource(R.string.ui_sens_firm),
                    ),
                    selected = sensitivity,
                    onSelect = { model.prefs.gestureSensitivity = it.id },
                )
            }
        }
        }
    }
}

/** An illustration on top and the switch with its one-line explanation below. */
@Composable
private fun GestureCard(
    model: PrefsModel,
    kind: GestureKind,
    @StringRes title: Int,
    @StringRes summary: Int,
    @StringRes animation: Int,
    prop: kotlin.reflect.KMutableProperty1<KaonPrefs, Boolean>,
    extra: @Composable () -> Unit = {},
) {
    SettingsGroup {
        GestureIllustration(kind, stringResource(animation), Modifier.padding(12.dp))
        PrefSwitchRow(model, title, prop, summary = summary)
        extra()
    }
}

@Composable
fun AppearanceScreen(model: PrefsModel, onOpenThemes: () -> Unit = {}, onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.ui_appearance_title), onBack) {
        SectionTitle(stringResource(R.string.ui_ap_section_preview))
        KeyboardPreview(model)
        BodyNote(stringResource(R.string.ui_ap_preview_hint))

        AnchoredSection(stringResource(R.string.ui_ap_section_theme)) {
        SectionTitle(stringResource(R.string.ui_ap_section_theme))
        SettingsGroup {
            val mode = model.read { themeMode }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                SegmentedChoice(
                    options = listOf(
                        ThemeMode.SYSTEM to stringResource(R.string.ui_theme_system),
                        ThemeMode.LIGHT to stringResource(R.string.ui_theme_light),
                        ThemeMode.DARK to stringResource(R.string.ui_theme_dark),
                    ),
                    selected = mode,
                    onSelect = { model.prefs.themeMode = it },
                )
            }
            if (Build.VERSION.SDK_INT >= UiThemeSpec.DYNAMIC_MIN_SDK) {
                RowDivider()
                // as in 0.1.8 the switch also picks the keyboard's look, until a theme is chosen in the gallery: then it says so
                val movesKeyboard = model.read { ThemeChoice.dynamicMovesKeyboard(this) }
                SwitchRow(
                    title = stringResource(R.string.ui_ap_dynamic),
                    checked = model.read { dynamicColor },
                    onCheckedChange = { model.prefs.dynamicColor = it },
                    summary = stringResource(if (movesKeyboard) R.string.ui_ap_dynamic_summary else R.string.ui_ap_dynamic_summary_theme),
                )
            }
            RowDivider()
            PrefSwitchRow(model, R.string.ui_ap_amoled, KaonPrefs::amoledBlack, summary = R.string.ui_ap_amoled_summary)
            RowDivider()
            // with one layout the space bar shows no name unless the one-layout globe is on (Languages): the switch would do nothing
            val context = LocalContext.current
            val repo = remember { io.github.namanwtf.kaon.keyboard.custom.UserLayouts.repository(context) }
            val enabled = model.read { enabledLayouts }
            val usable = remember(enabled) { enabled.mapNotNull { repo.getOrNull(it) }.count { it.isLetterPage } }
            val nameShown = model.read { languageKeyShown(usable) }
            PrefSwitchRow(
                model, R.string.ui_ap_space_full, KaonPrefs::spaceBarFullName,
                summary = if (nameShown) R.string.ui_ap_space_full_summary else R.string.ui_ap_space_full_one_layout,
                enabled = nameShown,
            )
        }
        }

        // the theme in use and a few to try (0.1.9); every theme, the key shapes and the photo are on the Themes page
        ThemeQuickSection(model, onOpenThemes)

        SectionTitle(stringResource(R.string.ui_ap_section_size))
        SettingsGroup {
            val height = model.read { keyHeightPercent }
            SliderRow(
                title = stringResource(R.string.ui_ap_key_height),
                valueText = stringResource(R.string.ui_value_percent, height),
                value = height,
                range = KaonPrefs.MIN_KEY_HEIGHT..KaonPrefs.MAX_KEY_HEIGHT,
                step = 5,
                onValueChange = { model.prefs.keyHeightPercent = it },
            )
            RowDivider()
            LabelSizeRow(model)
            RowDivider()
            val oneHanded = model.read { oneHanded }
            // where the keyboard is split it has no effect on the letters; it still applies where the keyboard is whole (the
            // cover screen). Under Automatic it stays usable, with that said, so it can be set for the cover screen from the
            // unfolded one; under "Always on big screens" it is dimmed, with the reason
            val here = splitHere(model)
            val split = here == SplitHere.SPLIT_ALWAYS
            PrefSwitchRow(
                model, R.string.ui_ap_one_handed, KaonPrefs::oneHanded,
                summary = when (here) {
                    SplitHere.SPLIT_ALWAYS -> R.string.ui_ap_one_handed_split
                    SplitHere.SPLIT_AUTOMATIC -> R.string.ui_ap_one_handed_auto_split
                    SplitHere.WHOLE -> R.string.ui_ap_one_handed_summary
                },
                enabled = !split,
            )
            Reveal(oneHanded) {
                val right = model.read { oneHandedRight }
                val side = stringResource(R.string.ui_ap_side)
                Column(Modifier.settingAnchor(side).padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        side,
                        Modifier.padding(start = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (split) 0.5f else 1f),
                    )
                    SegmentedChoice(
                        options = listOf(false to stringResource(R.string.ui_side_left), true to stringResource(R.string.ui_side_right)),
                        selected = right,
                        onSelect = { model.prefs.oneHandedRight = it },
                        enabled = !split,
                    )
                }
            }
            RowDivider()
            // the floating keyboard (off by default): a panel over the app, moved and resized on the keyboard itself
            val floating = model.read { floatingKeyboard }
            PrefSwitchRow(model, R.string.ui_ap_floating, KaonPrefs::floatingKeyboard, summary = R.string.ui_ap_floating_summary)
            Reveal(floating) {
                RowDivider()
                val moved = model.read { floatingPlace.isNotEmpty() }
                ActionRow(
                    title = stringResource(R.string.ui_ap_floating_reset),
                    summary = stringResource(R.string.ui_ap_floating_reset_summary),
                    onClick = { model.prefs.floatingPlace = "" },
                    enabled = moved,
                )
            }
        }

        AnchoredSection(stringResource(R.string.ui_ap_big_width)) {
        SectionTitle(stringResource(R.string.ui_ap_big_width))
        SettingsGroup {
            val bigWidth = model.read { BigScreenWidth.fromId(bigScreenWidth) }
            // where the keyboard is split the halves span the screen (its number pads centred): dimmed, with the reason
            val widthSetAside = splitHere(model).splits
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(if (widthSetAside) R.string.ui_ap_big_width_split else R.string.ui_ap_big_width_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SegmentedChoice(
                    options = listOf(
                        BigScreenWidth.FULL to stringResource(R.string.ui_bs_full),
                        BigScreenWidth.COMFORTABLE to stringResource(R.string.ui_bs_comfortable),
                        BigScreenWidth.LEFT to stringResource(R.string.ui_bs_left),
                        BigScreenWidth.RIGHT to stringResource(R.string.ui_bs_right),
                    ),
                    selected = bigWidth,
                    onSelect = { model.prefs.bigScreenWidth = it.id },
                    enabled = !widthSetAside,
                )
            }
            BigScreenSketch(bigWidth)
        }
        }

        SplitKeyboardSection(model)

        SectionTitle(stringResource(R.string.ui_ap_section_feedback))
        SettingsGroup {
            val haptics = model.read { haptics }
            PrefSwitchRow(model, R.string.ui_ap_haptics, KaonPrefs::haptics)
            Reveal(haptics) {
                RowDivider()
                val strength = model.read { vibrationStrength }
                SliderRow(
                    title = stringResource(R.string.ui_ap_strength),
                    valueText = if (strength == 0) stringResource(R.string.ui_ap_strength_system) else stringResource(R.string.ui_value_percent, strength),
                    value = strength,
                    range = 0..100,
                    step = 10,
                    onValueChange = { model.prefs.vibrationStrength = it },
                )
            }
            RowDivider()
            val sound = model.read { sound }
            PrefSwitchRow(model, R.string.ui_ap_sound, KaonPrefs::sound, summary = R.string.ui_ap_sound_summary)
            Reveal(sound) {
                RowDivider()
                val volume = model.read { soundVolume }
                SliderRow(
                    title = stringResource(R.string.ui_ap_volume),
                    valueText = stringResource(R.string.ui_value_percent, volume),
                    value = volume,
                    range = 0..100,
                    step = 10,
                    onValueChange = { model.prefs.soundVolume = it },
                )
            }
            RowDivider()
            LightModeRow(model)
        }
        val touchSounds = rememberSystemTouchSounds()
        if (model.read { sound } && !touchSounds) BodyNote(stringResource(R.string.ui_ap_sound_system_off))
    }
}

/**
 * Whether Android's own "Touch sounds" switch is on. The key click is one of the system's sound effects, so with that switch
 * off (the default on some phones) Android plays nothing, whatever Kaon's setting says. Read again every time the screen
 * comes back to the front, because the switch is changed in Android's settings.
 */
@Composable
private fun rememberSystemTouchSounds(): Boolean {
    val context = LocalContext.current
    val view = LocalView.current
    var on by remember { mutableStateOf(systemTouchSounds(context)) }
    DisposableEffect(view) {
        val owner = view.findViewTreeLifecycleOwner()
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) on = systemTouchSounds(context) }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    return on
}

internal fun systemTouchSounds(context: android.content.Context): Boolean = try {
    android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
} catch (_: Exception) {
    true
}
