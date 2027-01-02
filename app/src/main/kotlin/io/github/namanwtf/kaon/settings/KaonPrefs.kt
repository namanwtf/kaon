package io.github.namanwtf.kaon.settings

import android.content.Context
import android.content.SharedPreferences
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode

/**
 * Thin typed wrapper over [SharedPreferences] holding every Kaon setting, in the app's credential-encrypted storage
 * ([from], through [io.github.namanwtf.kaon.directboot.AppStorage]). The settings screen and the keyboard both use this class;
 * the keyboard listens with [addListener] so changes made in settings apply immediately. Before the first unlock after a
 * restart the keyboard reads a wrapper over its settings in memory instead, made from the copy of the look and layout
 * settings that [io.github.namanwtf.kaon.directboot.BeforeUnlock] keeps in device-protected storage.
 *
 * Every key is a constant in [Keys] with its default in [Defaults]; each property below documents what it does.
 */
class KaonPrefs(private val prefs: SharedPreferences) {

    object Keys {
        /** Boolean. Vibrate on key press. */
        const val HAPTICS = "haptics_enabled"

        /** Int 0..100. How strong the vibration is; 0 = the system's own keyboard-tap feedback. */
        const val VIBRATION_STRENGTH = "vibration_strength"

        /** Boolean. Play a click sound on key press. Off by default. */
        const val SOUND = "key_sound"

        /** Int 0..100. Click volume. */
        const val SOUND_VOLUME = "sound_volume"

        /** Boolean. Show the magnified key bubble above a pressed key. */
        const val KEY_PREVIEW = "key_preview"

        /** Boolean. Show a row of digits above the letters. */
        const val NUMBER_ROW = "number_row"

        /**
         * Boolean (after 0.1.24). "Show numbers on the top row": draw the small digit in the corner of the letter keys that
         * carry one (q to p on QWERTY, the digit a swipe down or a long press on that key types). Off by default: the digits
         * are not drawn, but a swipe down and the long-press popup still type them. On: drawn exactly as in 0.1.24. With
         * [NUMBER_ROW] on there are no corner digits to draw (the row above has them), so it changes nothing then.
         */
        const val TOP_ROW_NUMBER_HINTS = "top_row_number_hints"

        /** String: "system", "light" or "dark". */
        const val THEME_MODE = "theme_mode"

        /** Boolean. Use Material You colours (Android 12+); otherwise the Kaon palette. */
        const val DYNAMIC_COLOR = "dynamic_color"

        /** Boolean. Pure black background in dark mode. */
        const val AMOLED_BLACK = "amoled_black"

        /** Int 60..150. Key height in percent of the default. */
        const val KEY_HEIGHT_PERCENT = "key_height_percent"

        /** Boolean. Squeeze the keys to one side of the screen. */
        const val ONE_HANDED = "one_handed"

        /** String: "left" or "right". Which side one-handed mode hugs. */
        const val ONE_HANDED_SIDE = "one_handed_side"

        /** String: "full", "comfortable", "left" or "right". How wide the keyboard is on a big screen (an unfolded foldable, a tablet). */
        const val BIG_SCREEN_WIDTH = "big_screen_width"

        /**
         * String: "auto", "big_screens" or "off" ([io.github.namanwtf.kaon.keyboard.SplitMode]). Split the letters into two
         * halves at the edges of a big screen: automatically on the unfolded inner screen and on a big screen held sideways
         * (the default), on every big screen, or never (off: exactly 0.1.8). Phones and cover screens are never split.
         */
        const val SPLIT_KEYBOARD = "split_keyboard"

        /**
         * Boolean (after 0.1.25). The floating keyboard: the keys leave the bottom edge and float over the app in a smaller
         * panel that can be moved and resized; the app behind uses the whole screen and a tap beside the panel reaches it.
         * One-handed mode, the split keyboard and the width on big screens are set aside while it floats and come back docked.
         * Off by default: the docked keyboard of 0.1.25 exactly. See docs/BIG_SCREENS.md, "Floating keyboard".
         */
        const val FLOATING_KEYBOARD = "floating_keyboard"

        /**
         * String (after 0.1.25). Where the floating keyboard is and how big, for each orientation ([io.github.namanwtf.kaon.keyboard.FloatPlaces]):
         * `portrait=x,y,width,height;landscape=...`, an orientation left out where it was never moved or resized. Empty (the
         * default): the default place. Written by the keyboard when a drag or resize ends; "Reset position and size" empties
         * it. Not saved in a settings file ([SettingsBackup.NOT_SAVED]): it belongs to this phone's screen.
         */
        const val FLOATING_PLACE = "floating_place"

        /** Boolean. On a split keyboard, a key the middle cuts in two (G and V on QWERTY) is on both halves. On by default. */
        const val SPLIT_REPEAT_MIDDLE = "split_repeat_middle"
        /** "Space between the halves" of the split keyboard: narrow, medium (default) or wide (the halves of 0.1.11 and 0.1.12). */
        const val SPLIT_GAP = "split_gap"

        /** Boolean. Capitalise the first letter of sentences automatically. */
        const val AUTO_CAPITALISE = "auto_capitalise"

        /** Boolean. Replace misspelt words when space or punctuation is typed. */
        const val AUTO_CORRECT = "auto_correct"

        /**
         * Boolean. Careful auto-correct (0.1.6), off by default: fix a short word only for a clear slip, leave code, words of the
         * user's other languages and corrections the user undid alone, and offer recently typed words first. Off gives exactly the
         * behaviour of 0.1.5, and nothing of the above is even read.
         */
        const val CAREFUL_CORRECTION = "careful_correction"

        /**
         * Boolean. "Use where you tap to correct words" (spatial auto-correct): judge each tapped letter of a word by where the
         * finger landed on the keys, with what "Learn how you type" learned when it is on. Where a tap fell is used in memory for
         * the word being typed only, never stored. On by default; off corrects exactly as 0.1.9, by the letters alone.
         */
        const val SPATIAL_CORRECTION = "spatial_correction"

        /**
         * Boolean (after 0.1.33). "Catch slips when typing quickly": a word with several slipped letters is corrected when
         * where each letter was tapped shows the slips and the correction is a known pair after the word before it, and in
         * English, French, Spanish, Italian and Portuguese a missed space between two words ("ofthe", "ofvthe") is put back
         * (docs/AUTOCORRECT.md, "Catch slips when typing quickly"). It acts only while [SPATIAL_CORRECTION] is on. On by
         * default; off corrects exactly as 0.1.33.
         */
        const val STRONG_CORRECTION = "strong_correction"

        /**
         * Boolean (after 0.1.39). "More slips caught when typing in a hurry": a word that is no word is corrected when where each
         * letter was tapped makes the correction likely, also into a rarer word than before and, in German, a capitalised noun
         * (docs/AUTOCORRECT.md, "Hurried typing"). It acts only while [SPATIAL_CORRECTION] is on. On by default; off corrects
         * exactly as 0.1.39.
         */
        const val HURRIED_CORRECTION = "hurried_correction"

        /**
         * Boolean (after 0.1.24). "Fix missing apostrophes (dont → don't)", on an English or Hinglish layout: "dont", "cant", "im",
         * "thats" and the other forms that always mean a contraction become it on space (with auto-correct on), also on the
         * Hinglish layout, whose dictionary has them as words; "lets" becomes "let's" at the start of a sentence or after "ok",
         * "so", "chalo"; "its", "were", "well", "ill", "id", "hell", "shell", "wed" stay as typed with the contraction first on the
         * bar ([io.github.namanwtf.kaon.prediction.MissingApostrophes]). On by default; off corrects exactly as 0.1.24.
         */
        const val FIX_APOSTROPHES = "fix_apostrophes"

        /**
         * Boolean (after 0.1.25). "Also for swiped words", under [FIX_APOSTROPHES] and read only while it is on: a swiped "im",
         * "dont", "thats" is put in as "I'm", "don't", "that's" (the word as swiped second on the bar, a tap keeps it), and a swiped
         * "its", "were", "well" stays with the contraction second on the bar, by the same rules, languages and mix as a typed word.
         * On by default; off, a swipe puts in its word exactly as 0.1.25 did.
         */
        const val FIX_APOSTROPHES_SWIPE = "fix_apostrophes_swipe"

        /**
         * Boolean (after 0.1.28). "Pick its or it's by the sentence", on an English layout: a swiped "it's" goes in as "its" where
         * the word before takes a noun after it ("of its", "for its", "changed its"; prepositions, and words the dictionary's word
         * pairs show taking a noun and never a sentence part), with "it's" next on the bar; for a typed "its" there "it's" leaves
         * the bar's middle slot, and a slip corrected into "it's" there becomes "its" ([io.github.namanwtf.kaon.prediction.ApostropheTwins]).
         * On by default; off, swiped and typed words are exactly as in 0.1.28.
         */
        const val ITS_BY_SENTENCE = "its_by_sentence"

        /**
         * Boolean (after 0.1.30). "Fix it's/its-like pairs by the sentence", on an English layout: where the word right before
         * says which word of a pair is meant ("I think we're", "you were", "I hope I'll", "to lose", "is loose", "rather
         * than", "the effect"), a swiped word goes in as that one with the other next on the bar, and for a typed one the bar
         * offers it first or keeps the other out of the middle slot; the spell checker underlines the other one in a sentence
         * ([io.github.namanwtf.kaon.prediction.ContextPairs]). On by default; off, swiped and typed words and the spell checker
         * are exactly as in 0.1.30.
         */
        const val PAIRS_BY_SENTENCE = "pairs_by_sentence"

        /**
         * Boolean (after 0.1.33). "Also das/dass, a/à and the like" under "Fix it's/its-like pairs by the sentence": the pairs by the sentence
         * on German and French layouts and in the spell checker for German and French text, by their own lists (a/à, son/sont,
         * on/ont, et/est, ce/se, la/là, quelle/qu'elle, peu/peut, ma/m'a, ta/t'a; das/dass, den/denn, wen/wenn, seid/seit,
         * wieder/wider), read only with [PAIRS_BY_SENTENCE] on. On by default; off, those layouts and that text are exactly as
         * in 0.1.33. English never reads it.
         */
        const val PAIRS_DE_FR = "pairs_de_fr"

        /**
         * Boolean (after 0.1.30). "Light grammar fixes", on an English layout: "alot" becomes "a lot" on space and "have" is
         * offered for an "of" typed after "should", "could", "would"; the spell checker underlines "a" / "an" before the wrong
         * sound, a small word typed twice, "should of", a small "i" and "alot" as grammar
         * ([io.github.namanwtf.kaon.prediction.LightGrammar]). On by default; off, exactly as in 0.1.30.
         */
        const val LIGHT_GRAMMAR = "light_grammar"

        /** Boolean. Show the suggestion strip. */
        const val SUGGESTIONS = "suggestions"

        /** Boolean. Two spaces type ". ". */
        const val DOUBLE_SPACE_PERIOD = "double_space_period"

        /** Boolean. Tidy the spaces around punctuation after a suggestion was picked. */
        const val SMART_PUNCTUATION = "smart_punctuation"

        /** Boolean. Glide over the letters to type a word. */
        const val SWIPE_TYPING = "swipe_typing"

        /** Boolean. While a swipe is under way, the word it would type floats above the finger. On by default; off is 0.1.13. */
        const val SWIPE_PREVIEW = "swipe_preview"

        /**
         * Boolean. A swiped word that the stroke leaves open ("were" or "we're", "of" or "off") is chosen by the word before it, with
         * the same word pairs the bar's next words use (the dictionary's and the user's own). On by default; off is 0.1.13.
         */
        const val SWIPE_CONTEXT = "swipe_context"

        /**
         * Boolean (after 0.1.36). "Read the words before with Better suggestions", with [SWIPE_CONTEXT]: where the language's
         * "Better suggestions" download is on the phone (and the keyboard has it open for the bar), a swiped word is also picked
         * by the two words before it, from that model ("his head", not "his had"; a word that does not fit them loses a
         * little). Without the download nothing changes. On by default; off is the swipe matching of 0.1.36.
         */
        const val SWIPE_MODEL_CONTEXT = "swipe_model_context"

        /**
         * Boolean (after 0.1.22). "Sharper swipe matching": a doubled letter counts once in a swiped word's length, as the finger
         * draws it ("son" is no longer beaten by "soon", "kam" by "kaam"), and the sentence may settle a close call more often
         * (with [SWIPE_CONTEXT] on). On by default; off is the swipe matching of 0.1.22.
         */
        const val SWIPE_SHARPER = "swipe_sharper"

        /**
         * Boolean (after 0.1.26). "Better short words": on a short stroke (under 5 key widths, words of two to four letters) the
         * stroke's shape counts two thirds as much against the keys' straight path, as people's short swipes overshoot and round off
         * ("is", "on", "of" are read right more often). On by default; off is the swipe matching of 0.1.26.
         */
        const val SWIPE_SHORT_WORDS = "swipe_short_words"

        /**
         * Boolean (after 0.1.27). "Better long words": when the best word for a swipe visits seven keys or more, the swipe model's
         * reading of the stroke counts more against how common a word is, as people's long swipes are read right more often that
         * way ("complaints" no longer read as "complaint"). On by default; off is the swipe matching of 0.1.27.
         */
        const val SWIPE_LONG_WORDS = "swipe_long_words"

        /**
         * Boolean (after 0.1.37). "Sharper word choice": the 12 best words for a swipe are put in order once more by a weighted sum
         * of what is known of each (how well it fits the stroke, how far the stroke starts and ends from its first and last keys,
         * how the stroke's length compares with its keys' path, how common it is; swipe/docs/swipe-accuracy.md), the same few
         * numbers for everyone, in the code. On by default; off is the swipe matching of 0.1.37.
         */
        const val SWIPE_WORD_CHOICE = "swipe_word_choice"

        /**
         * Boolean (after 0.1.37). "Learn where you swipe": how far this user's swipes lie, as a whole, from the keys of the words they
         * keep is learned (one average per keyboard, kept encrypted with "Learn how you type"'s taps, at most 0.4 key, older swipes
         * counting less) and each new stroke is moved back by it before it is read. Never learned in password, incognito or
         * no-learning fields, nor before the first unlock. On by default; off is the swipe matching of 0.1.37 (and nothing
         * learned).
         */
        const val SWIPE_LEARN_OFFSET = "swipe_learn_offset"

        /**
         * Boolean (after 0.1.39). "Swipe through every key (Indian scripts)": on the InScript layouts (Hindi, Bengali, Marathi,
         * Tamil, Telugu, Gujarati, Kannada, Malayalam, Punjabi) a swipe passes every key a word is typed with, the vowel signs,
         * the virama and the anusvara too, and a letter on a key's shift or long press is drawn through that key (भ through ब,
         * आ through ा), so every word of the dictionary can be swiped. Every other layout is the same either way. On by
         * default; off is the swipe of 0.1.39 (the consonant keys only, words with a shifted letter not swiped).
         */
        const val SWIPE_INDIC_KEYS = "swipe_indic_keys"

        /**
         * Boolean (after 0.1.39). "Elided words in one swipe": on a French, Italian or Catalan layout, a word glued to the word
         * before it by an apostrophe ("l'homme", "c'est", "qu'il", "dell'arte") can be swiped in one stroke through all its
         * letters (the glued forms are added to the swipe words, from lists counted in Common Voice text; heads such as "qu" that
         * are hardly ever words alone are no longer swipes of their own), the sentence context reads such a word by the word after
         * its apostrophe, and a word swiped right after a typed "l'" or "qu'" joins it with no space. On by default; off is the
         * swiping of 0.1.39.
         */
        const val SWIPE_ELISIONS = "swipe_elisions"

        /**
         * Boolean (after 0.1.33). "Record my swipes to improve swipe typing (stays on this phone)": each swipe's stroke, the letter
         * keys and the word finally kept are written to the app's private no-backup storage, capped at about the last 2000
         * swipes, never in password, incognito, no-learning or personal-detail fields and never before the first unlock
         * (docs/GESTURES.md, "Recorded swipes"). Shared only when the user taps Share. Off by default; off records nothing.
         */
        const val SWIPE_RECORD = "swipe_record"

        /**
         * Boolean (after 0.1.33). "Let the next word fix a swiped pair", with [PAIRS_BY_SENTENCE]: a swiped word that rule
         * changed goes back to the word as swiped when the word right after rules the change out ("think I'll of me" becomes
         * "think ill of me", "do you think he'll exists" becomes "hell exists", "a loose-lose" becomes "a lose-lose";
         * [io.github.namanwtf.kaon.prediction.ContextPairs.plainMeantBefore]). On by default; off, swiped words are exactly as in
         * 0.1.33.
         */
        const val PAIRS_WORD_AFTER = "pairs_word_after"

        /**
         * Boolean. Gesture: flick up on a letter key inserts the word shown on it. Off in password, incognito and
         * no-suggestion fields and whenever the suggestion strip is switched off, whatever this says.
         */
        const val GESTURE_FLICK_UP = "gesture_flick_up"

        /** Boolean. Draw the predicted word as a small hint on each key it belongs to (only matters with [GESTURE_FLICK_UP]). */
        const val GESTURE_FLICK_UP_HINTS = "gesture_flick_up_hints"

        /**
         * Boolean (0.1.7). The words of the flick-up gesture: true puts a word on every letter key it can, from plain frequency
         * where nothing else speaks for one (the rule of 0.1.6); false (the default) shows a word only where the sentence so far
         * gives evidence for it, so some keys stay empty.
         */
        const val GESTURE_FLICK_FILL_EVERY_KEY = "gesture_flick_fill_every_key"
        /**
         * Boolean (after 0.1.15), on by default. "Next-word suggestions from the new language data": the word pairs and
         * sentence starters the dictionaries of most languages got after 0.1.15 choose the words on the strip after a space,
         * help rank the suggestions while a word is typed, and choose the flick-up words. Off: those languages read no pairs,
         * exactly as in 0.1.15 (strip, ranking and flick keys). English and Hinglish, which had pairs in 0.1.15, use theirs
         * either way.
         */
        const val NEXT_WORD_LANGUAGE_DATA = "next_word_language_data"

        /** Boolean. Gesture: a quick swipe left on the letter keys deletes the previous word. Off by default. */
        const val GESTURE_SWIPE_LEFT_DELETE = "gesture_swipe_left_delete"

        /**
         * Boolean. Gesture (0.1.7): slide left from the delete key to select the words before the caret, one more per key
         * crossed (see DeleteSlide); the lift deletes them. On by default (sliding from delete did nothing before).
         */
        const val GESTURE_BACKSPACE_SLIDE = "gesture_backspace_slide"

        /** Boolean. Gesture: swipe down on a letter types its number or symbol; on the ?123 key it opens that page. */
        const val GESTURE_SWIPE_DOWN_SYMBOLS = "gesture_swipe_down_symbols"

        /** Boolean. Gesture: slide on the space bar to move the cursor. */
        const val GESTURE_TRACKPAD = "gesture_trackpad"

        /** Boolean. Gesture: hold a key without a popup (still), then drag to move the cursor. Off by default. */
        const val GESTURE_TRACKPAD_LONG_PRESS = "gesture_trackpad_long_press"

        /** Boolean. Gesture: a quick swipe right on the letter keys puts back the word the last swipe left deleted. On by default, effective only with swipe left. */
        const val GESTURE_SWIPE_RIGHT_UNDO = "gesture_swipe_right_undo"

        /** Boolean. A held backspace starts a little sooner and speeds up over about two seconds. */
        const val FASTER_BACKSPACE = "faster_backspace"

        /** Boolean. Show the layout's whole name ("English (QWERTY)") on the space bar instead of the language's own name. */
        const val SPACE_BAR_FULL_NAME = "space_bar_full_name"

        /** String: "light", "normal" or "firm". How much movement the gestures need before they start. */
        const val GESTURE_SENSITIVITY = "gesture_sensitivity"

        /** Boolean. Several quick swipes left in a row delete more than one word each (up to three). Only with swipe left. */
        const val GESTURE_DELETE_RUN = "gesture_delete_run"

        /** Boolean. Never learn from what is typed, in any field. */
        const val INCOGNITO_FORCE = "incognito_force"

        /** Boolean. Show the microphone key on the bottom row (its first tap sets voice typing up). */
        const val VOICE_KEY = "voice_key"

        /**
         * Boolean. Dictate with the separate Kaon Voice add-on while the built-in speech model is not downloaded (chosen on the
         * setup screen or in Settings, Voice typing; ignored once the model is there). Off: a tap leads to Kaon's own setup.
         */
        const val VOICE_USE_ADDON = "voice_use_addon"

        /** Boolean. Show the running transcript on the strip while speaking (asks the add-on for partial results). */
        const val VOICE_LIVE_TEXT = "voice_live_text"

        /** Boolean. Let the add-on detect the spoken language instead of using the active layout's language. */
        const val VOICE_AUTO_LANGUAGE = "voice_auto_language"

        /**
         * Boolean (new in 0.1.8). "Hear quieter speech": lift quiet speech (the phone not close to the mouth) before it is detected
         * and recognised. Off: the microphone's samples reach the detector and the model unchanged, as in 0.1.7.
         */
        const val VOICE_QUIET_SPEECH = "voice_quiet_speech"

        /**
         * String (new after 0.1.13): "latin" or "devanagari". What voice typing writes on the Hinglish layout: Hindi in Latin
         * letters, as the layout types it ("kal milte hain"), or in Devanagari ("कल मिलते हैं"), exactly as 0.1.13 did.
         */
        const val VOICE_HINDI_SCRIPT = "voice_hindi_script"

        /** Int ms. How long a key must be held to open its popup. */
        const val LONG_PRESS_DELAY_MS = "long_press_delay_ms"

        /** String, comma separated layout ids (see assets/layouts). The globe key cycles through these. */
        const val ENABLED_LAYOUTS = "enabled_layouts"

        /** String, a layout id. The language the keyboard was last using. */
        const val CURRENT_LAYOUT = "current_layout"

        /**
         * Boolean. Show the toolbar on the suggestion strip (emoji, settings; more later). On in 0.1.6; off from 0.1.7, where the
         * strip is for words, the emoji key sits on the bottom row and the settings are on the comma key's long press.
         */
        const val TOOLBAR_BUTTON = "toolbar_button"

        /**
         * String. The toolbar's buttons, in order, by id (see [ToolbarChoice]): the user picks and orders them. Read only while
         * [TOOLBAR_CLASSIC] is off.
         */
        const val TOOLBAR_ITEMS = "toolbar_items"

        /** Boolean. The toolbar of 0.1.13 exactly: Emoji and Settings, nothing else. Off by default. */
        const val TOOLBAR_CLASSIC = "toolbar_classic"

        /**
         * Boolean. Select text with the trackpad: a second finger put down during a space-bar drag (or shift held as it starts)
         * selects instead of moving the caret. On by default; off, a second finger types its key, as in 0.1.13.
         */
        const val GESTURE_TRACKPAD_SELECT = "gesture_trackpad_select"

        /** Boolean. Suggest an emoji for a word that names one ("love", "pizza") as a small chip in the suggestion strip. On by default. */
        const val SUGGEST_EMOJI = "suggest_emoji"

        /**
         * Boolean. Keep emoji suggestions as rare as in 0.1.6: single words only, never two words in a row, every ignored one
         * pushing the next further away. Off by default, where phrases ("happy birthday") and the topic of the sentence count too.
         */
        const val FEWER_EMOJI = "fewer_emoji"

        /**
         * Boolean. Where the microphone goes when voice typing is offered: at the right end of the suggestion strip (on, the
         * default), or as a key on the bottom row as in 0.1.6 (off).
         */
        const val STRIP_MIC = "strip_mic"

        /**
         * Boolean. An emoji key on the bottom row of plain text fields (next to the comma, where the microphone key was). On by
         * default. The exact 0.1.6 bottom row and comma take four switches: this off, [STRIP_MIC] off, [ONE_LANGUAGE_GLOBE] on
         * (with one layout in use) and [COMMA_SETTINGS] off.
         */
        const val EMOJI_KEY = "emoji_key"

        /**
         * Boolean. Show the globe key and the language's name on the space bar even with only one layout in use (as in 0.1.6).
         * Off by default: with one layout there is nothing to switch, so the globe is left out and the space bar is plain (the
         * comma's long press then offers the system's keyboard picker).
         */
        const val ONE_LANGUAGE_GLOBE = "one_language_globe"

        /**
         * Boolean. When the keyboard opens in an ordinary text field shortly after something was copied, offer that text as a
         * chip on the strip (read once at that moment, never kept). On by default.
         */
        const val CLIPBOARD_SUGGEST = "clipboard_suggest"

        /** Boolean. A long press on the comma key offers Kaon's settings (and the emoji panel or other keyboards when they have no key). On by default. */
        const val COMMA_SETTINGS = "comma_settings"

        /**
         * Boolean. "Learn how you type": learn, on the phone only, where this user's taps land on each letter key (per layout
         * and keyboard width), and move the boundaries between letter keys a little towards them. On by default; off is the
         * key detection of 0.1.8 and stops the learning. Never in password, incognito or no-learning fields.
         */
        const val LEARN_TOUCH = "learn_touch"

        /**
         * Boolean. "Leave chat shorthand as you type it": chat shorthand ("gng", "rn", "idk", and "kr", "nhi" in Hinglish) is
         * never auto-corrected into another word, and its full form is offered on the bar ("going", "right now"); French and
         * Italian words typed without their apostrophe ("cest", "jai") are offered with it. The list is
         * `assets/shorthand/shorthand.txt`. On by default; off is the behaviour of 0.1.10.
         */
        const val CHAT_SHORTHAND = "chat_shorthand"

        /**
         * Boolean. "Learn from your corrections": a word the user fixes by hand twice the same way (backspacing into it, deleting
         * it and typing another, or picking another word on the bar) is corrected that way from then on, and an auto-correction
         * they undid is not made again. Never names, personal details or secrets; never in password, incognito, email, phone,
         * web address, postal address or name fields. On by default; off is the behaviour of 0.1.10 and learns nothing new.
         */
        const val LEARN_CORRECTIONS = "learn_corrections"

        /**
         * Boolean. "Type in several languages at once": with two or more languages of one alphabet switched on, the words of up
         * to three of them are suggested, corrected and predicted together, the language chosen per word from the sentence
         * (docs/MULTILANGUAGE.md). Off is exactly as before: only the layout's language is typed, the others only keep their words
         * from being corrected. Changes nothing with one language.
         */
        const val MIX_LANGUAGES = "mix_languages"

        /**
         * Boolean (after 0.1.23). On "Hindi (Latin to Devanagari)" (the layout `hi_translit_qwerty`, which only a user who adds it
         * ever sees): a space writes the Devanagari word of the Latin word typed ("hai" + space gives है). It takes the place of
         * [AUTO_CORRECT] on that layout only. On by default; off, the Latin word stays as typed and the Devanagari words are on
         * the strip to tap. No other layout reads it.
         */
        const val TRANSLIT_SPACE = "translit_space"

        /**
         * Boolean (after 0.1.23). On "Hindi (Latin to Devanagari)": a swipe writes the Devanagari word of the Latin word swiped.
         * On by default; off, the swiped word stays in Latin letters, as on the other Latin layouts. No other layout reads it.
         */
        const val TRANSLIT_SWIPE = "translit_swipe"

        /**
         * Boolean. "Learn names and places": a capital that only the start of a sentence gave does not make a learned word a
         * name, the user's names are offered after the words names follow in their own typing ("hi", "with"...), and learned
         * words can be swiped. On by default; off is the learned-word behaviour of 0.1.8.
         */
        const val LEARN_NAMES = "learn_names"

        /**
         * Boolean. Learn the email addresses, phone numbers and postal addresses typed into fields made for them (after two uses,
         * kept encrypted) and offer them in matching fields. Off: nothing learned or offered (0.1.8); what was learned stays until
         * deleted. On by default.
         */
        const val LEARN_PERSONAL = "learn_personal"

        /**
         * Boolean (new after 0.1.13). "Text shortcuts": typing one of the user's own shortcuts ("omw") offers its expansion ("On my
         * way!") on the bar (Settings, "Your words and shortcuts"). On by default (nothing changes until the user adds one); off
         * offers and expands nothing, as before shortcuts existed. The shortcuts themselves stay until deleted.
         */
        const val TEXT_SHORTCUTS = "text_shortcuts"

        /** Boolean (new after 0.1.13). "Expand on space": a space puts a shortcut's expansion in by itself. Off by default (the bar only). */
        const val SHORTCUTS_ON_SPACE = "shortcuts_on_space"

        /**
         * Boolean (new after 0.1.13). "Autofill on the bar": on Android 11 and later, the passwords, addresses, cards and codes the
         * user's autofill service offers for a field are shown as chips on the bar (drawn by that service; Kaon cannot read them).
         * On by default; off is 0.1.13, where the autofill service shows its own drop-down list under the field instead.
         */
        const val INLINE_AUTOFILL = "inline_autofill"

        /**
         * String (0.1.9): the gallery theme the user picked (an id of ThemeGallery). Empty, the default, is the look of 0.1.8:
         * Kaon or Material You as [DYNAMIC_COLOR] says, with [AMOLED_BLACK] in dark mode.
         */
        const val KEYBOARD_THEME = "keyboard_theme"

        /** Boolean (0.1.9). Outline every key. Off by default (no outline, as in 0.1.8); high contrast themes always outline. */
        const val KEY_BORDERS = "key_borders"

        /** String (0.1.9): "square", "small", "default" or "round". How round the keys are; "default" is each theme's own. */
        const val KEY_CORNERS = "key_corners"

        /** String (0.1.9): "tight", "default" or "wide". The space between keys; "default" is 5 dp as in 0.1.8. */
        const val KEY_GAP = "key_gap"

        /** Int 20..80 (0.1.9). How much the user's photo is darkened behind the keys, in percent. */
        const val PHOTO_DIM = "photo_dim"

        /** String (0.1.9): "light", "medium" or "strong". How much the user's photo is softened behind the keys. */
        const val PHOTO_BLUR = "photo_blur"

        // ---- comfort (after 0.1.13): label size, emoji search languages, kaomoji, per-app language, Battery Saver ----

        /** Int 80..140 (after 0.1.13). Size of the key labels in percent; hints, popups and the emoji panel follow. 100 is exactly 0.1.13. */
        const val KEY_LABEL_SIZE = "key_label_size"

        /**
         * String (after 0.1.13): "off", "battery_saver" (the default) or "always" ([io.github.namanwtf.kaon.keyboard.LightMode]). A
         * lighter keyboard (no key sound, no vibration, no key previews, no animations) while Android's Battery Saver is on, always,
         * or never (off: exactly 0.1.13).
         */
        const val LIGHT_MODE = "light_mode"

        /**
         * Boolean (after 0.1.13). Remember the language last used in each app and switch to it when that app's field opens. Only
         * app package names and layout ids are kept, in the app's own storage; never in incognito fields. Off by default.
         */
        const val REMEMBER_APP_LANGUAGE = "remember_app_language"

        /** Boolean (after 0.1.13). Emoji names and search in the keyboard's language (English words still find them). Off: English only, as 0.1.13. */
        const val EMOJI_LOCAL_SEARCH = "emoji_local_search"

        /** Boolean (after 0.1.13). A kaomoji tab at the end of the emoji panel. Off: the panel of 0.1.13. */
        const val KAOMOJI_TAB = "kaomoji_tab"

        /**
         * Boolean (after 0.1.25). "Work before first unlock after a restart" (Settings, Privacy): the keyboard works on the lock
         * screen and in apps that run before the phone's first unlock after a restart. Its look and layout settings (and only
         * those, [io.github.namanwtf.kaon.directboot.BeforeUnlock.COPIED]) are copied to device-protected storage for it; what
         * is typed then is never learned, and nothing learned or personal is read or offered. On by default. Off: no copy is
         * kept (only this switch, off), and before the first unlock the keyboard hands the field to another enabled keyboard
         * that works then, as Android did for 0.1.25; see docs/PRIVACY.md, "Before the first unlock".
         */
        const val WORK_BEFORE_UNLOCK = "work_before_unlock"

        /**
         * Boolean (after 0.1.29). "Spell checker: accept my learned words" (Settings, Privacy): when Kaon is Android's spell
         * checker, the words the keyboard learned and the user's own words are not underlined. Off by default: any app may ask
         * a spell checker about a word, so with it on an app could tell whether a word is one the user taught Kaon. Learned
         * words are never offered as spell checker suggestions, on or off (docs/SPELLCHECK.md).
         */
        const val SPELL_ACCEPT_LEARNED = "spell_accept_learned"

        /**
         * Boolean (after 0.1.30). "Translate button" (Settings, Translation): the toolbar shows Translate, which opens the offline
         * translation bar (docs/TRANSLATE.md). On by default, but it changes nothing until a language is downloaded in Settings,
         * Translation (no model is on the phone before a tap there): without one, or with this off, the toolbar is that of 0.1.30.
         * Never offered in password, incognito or no-suggestions fields, nor before the first unlock.
         */
        const val TRANSLATE_BUTTON = "translate_button"

        /**
         * Boolean (after 0.1.32). "Keep the screen on while dictating" (Settings, Voice typing): from the tap until the text is
         * written (starting, recording, turning the speech into text), the keyboard's window asks Android to keep the screen on
         * (`FLAG_KEEP_SCREEN_ON`, never a wake lock), for 3 minutes at most. Off: the screen turns off when the phone's timeout
         * says, as in 0.1.32.
         */
        const val VOICE_KEEP_SCREEN_ON = "voice_keep_screen_on"

        /**
         * Boolean (after 0.1.32). "Show a stop button while dictating": while the microphone starts and records, the strip's mic
         * and the mic key show a stop square (the strip's with a ring that follows the voice), and a turning ring while the
         * speech becomes text. Off: the strip's mic is only drawn filled and the key shows the microphone, as in 0.1.32.
         */
        const val VOICE_STOP_BUTTON = "voice_stop_button"

        /**
         * Boolean (after 0.1.32). "Keep what I said if dictation is interrupted": when the screen goes off, the keyboard is
         * hidden or the field is left while the microphone records, it stops and what was heard is still turned into text and
         * written into the field the dictation started in, then or when that field comes back (within 5 minutes; kept in memory
         * only). Off: everything heard is thrown away, as in 0.1.32.
         */
        const val VOICE_KEEP_INTERRUPTED = "voice_keep_interrupted"

        /**
         * Boolean (new after 0.1.38). "Voice packs" (Settings, Voice typing; docs/VOICE.md): a language with a downloaded voice
         * pack is dictated with it (TinyASR), every other language with Whisper. Off: no pack is offered, looked at or loaded,
         * and every language is dictated with Whisper exactly as in 0.1.38; downloaded packs stay on the phone until removed.
         */
        const val VOICE_PACKS = "voice_packs"

        /**
         * Boolean (after 0.1.33), on by default. "Next-word suggestions in the languages of the packs": a language added after
         * 0.1.30 whose pack holds its word pairs (`<language>.kdp`, language-packs-2) uses them for the strip after a space,
         * the ranking while a word is typed, the flick-up words and the swipe's context. Off: those languages read no pairs,
         * exactly as in 0.1.33. "Next-word suggestions from the new language data" off turns them off as well.
         */
        const val NEXT_WORD_PACK_LANGUAGES = "next_word_pack_languages"

        /**
         * Boolean (after 0.1.33), off by default. "Telex typing" on the Vietnamese layout (`vi_qwerty`): letters typed after a
         * word's vowels write its marks (aa â, aw ă, dd đ, s f r x j the tones, z takes the tone off), as Telex keyboards do.
         * Off: every key types its letter, exactly as in 0.1.33. No other layout is touched.
         */
        const val VIETNAMESE_TELEX = "vietnamese_telex"

        /**
         * Boolean (after 0.1.33). "Keep a clipboard history" (Settings, Privacy): text the keyboard sees on the clipboard when it
         * opens in a field or when its Clipboard panel opens is kept, sealed in `no_backup/clipboard/` (see
         * [io.github.namanwtf.kaon.ime.ClipboardHistoryStore]), and the toolbar gets a Clipboard button. Off by default: nothing
         * is kept and the toolbar is that of 0.1.33. Switching it off deletes the history.
         */
        const val CLIPBOARD_HISTORY = "clipboard_history"

        /** String (after 0.1.33): how long an unpinned clip is kept, one of [io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_CHOICES]. */
        const val CLIPBOARD_HISTORY_KEEP = "clipboard_history_keep"

        /**
         * Boolean (after 0.1.36). "Show words as I speak" (Settings, Voice typing; with "Show words while you speak" on): the words
         * heard so far are written into the field as underlined composing text where the final text goes, and the tidied final
         * text takes their place; the engine built into the keyboard makes them from new speech only (about every second of it,
         * never during silence, at background priority, hearing only the current stretch). In a private field (incognito, no
         * suggestions) they stay on the strip. Off: they are shown on the strip and made as in 0.1.36.
         */
        const val VOICE_LIVE_IN_TEXT = "voice_live_in_text"

        /**
         * Boolean (after 0.1.36). "Writing help button" (Settings, Writing help): the toolbar shows Writing help, which opens the
         * offline writing panel (docs/WRITING_HELP.md). On by default, but it changes nothing until writing help is downloaded in
         * Settings, Writing help (nothing of it is on the phone before a tap there): without it, or with this off, the toolbar
         * is that of 0.1.36. Never offered in password, incognito or no-suggestions fields, nor before the first unlock.
         */
        const val WRITING_HELP_BUTTON = "writing_help_button"

        /**
         * Boolean (after 0.1.37). "Learn the words you convert" (Settings, Languages, shown while a Japanese or Chinese layout is
         * in use): the word the user picks on the strip for what they typed comes first for it the next time, kept with the
         * learned words (encrypted, Settings, Learned words; never in incognito or no-learning fields). On by default. Off: nothing
         * is learned from a conversion and the strip's order is the dictionary's, exactly as in 0.1.37.
         */
        const val CJK_LEARN = "cjk_learn"

        /**
         * Boolean (after 0.1.37). "Initials and apostrophe" on the Chinese layouts: a reading of consonants only is read as the
         * initials of words (zg 中国), and an apostrophe after a letter splits two syllables (xi'an 西安). On by default. Off: the
         * consonants are only letters and an apostrophe ends the reading and is typed, exactly as in 0.1.37.
         */
        const val ZH_SHORTCUTS = "zh_shortcuts"

        /**
         * Boolean (after 0.1.37). "Show what changed" (Settings, Writing help): the panel's suggestion marks the words it changed
         * with a light wash of the accent, and a line under it names a number, link, address, emoji or name of the text that
         * the suggestion lost. Off: the suggestion is shown as plain text, as in 0.1.37.
         */
        const val WRITING_SHOW_CHANGES = "writing_show_changes"

        /**
         * Boolean (after 0.1.37). "Try again button" (Settings, Writing help): ↻ beside Replace asks for another version of the
         * suggestion. Off: Replace alone, as in 0.1.37.
         */
        const val WRITING_TRY_AGAIN = "writing_try_again"

        /**
         * Boolean (after 0.1.37). "Check suggestions" (Settings, Writing help): the prompt that asks to keep the language and
         * emoji, and the checks that keep a translation, a lost detail of Shorter, the model's own talk and the like from being
         * shown. Off: the prompt and the cleaning of 0.1.37, every suggestion shown.
         */
        const val WRITING_CHECK_SUGGESTIONS = "writing_check_suggestions"

        /**
         * Boolean (after 0.1.38). "Show it before the download" (Settings, Writing help): with the *Writing help button* on, the
         * button is on the toolbar before writing help is on the phone too, and a tap offers the download with its size.
         * Off: the button comes with the download, as in 0.1.38.
         */
        const val WRITING_BUTTON_BEFORE_DOWNLOAD = "writing_button_before_download"

        /**
         * Boolean (after 0.1.37). "First when text is selected" (Settings, Writing help): while text is selected, the Writing
         * help button moves to the front of the toolbar. Off: it stays at the toolbar's end, as in 0.1.37.
         */
        const val WRITING_SELECTION_FIRST = "writing_selection_first"

        /**
         * Boolean (after 0.1.37). "Stickers" (Settings, Typing, emoji): a Stickers tab at the end of the emoji panel, sending
         * stickers into apps that take pictures (docs/STICKERS.md). On by default, but it changes nothing until there are
         * stickers on the phone (the optional pack, or the user's own pictures): without any, or with this off, the panel is that
         * of 0.1.37. Never shown in password or incognito fields, nor before the first unlock.
         */
        const val STICKERS = "stickers"

        /**
         * String (after 0.1.37). "App language" (Settings, Languages, "Kaon's language"; docs/TRANSLATIONS.md): the language of
         * Kaon's own screens and keyboard texts. "" (the default) follows the phone, "en" is always English, anything else is the
         * id of a translation ("es", "zh"). A translation is a download of its own; until it is on the phone, Kaon is in English
         * as in 0.1.37. On Android 13 and later the choice is also Android's own per-app language (Settings, Apps, Kaon,
         * Language), which wins when the two differ.
         */
        const val UI_LANGUAGE = "ui_language"

        /**
         * Boolean (after 0.1.37). "Suggest Kaon in the phone's language" (Settings, Languages): when the phone is set to a
         * language Kaon has a translation for that is not on the phone, Home offers it (one tap downloads it, nothing happens by
         * itself). Off: Home is that of 0.1.37.
         */
        const val UI_LANGUAGE_OFFER = "ui_language_offer"

        val ALL = listOf(
            HAPTICS, VIBRATION_STRENGTH, SOUND, SOUND_VOLUME, KEY_PREVIEW, NUMBER_ROW, THEME_MODE, DYNAMIC_COLOR,
            AMOLED_BLACK, KEY_HEIGHT_PERCENT, ONE_HANDED, ONE_HANDED_SIDE, BIG_SCREEN_WIDTH, AUTO_CAPITALISE, AUTO_CORRECT, CAREFUL_CORRECTION, SUGGESTIONS,
            DOUBLE_SPACE_PERIOD, SMART_PUNCTUATION, SWIPE_TYPING, GESTURE_FLICK_UP, GESTURE_FLICK_UP_HINTS, GESTURE_FLICK_FILL_EVERY_KEY, NEXT_WORD_LANGUAGE_DATA,
            GESTURE_SWIPE_LEFT_DELETE, GESTURE_SWIPE_DOWN_SYMBOLS, GESTURE_TRACKPAD, GESTURE_TRACKPAD_LONG_PRESS,
            GESTURE_SWIPE_RIGHT_UNDO, GESTURE_SENSITIVITY, GESTURE_DELETE_RUN, FASTER_BACKSPACE, SPACE_BAR_FULL_NAME, INCOGNITO_FORCE, VOICE_KEY, VOICE_LIVE_TEXT, VOICE_AUTO_LANGUAGE, VOICE_USE_ADDON, LONG_PRESS_DELAY_MS,
            ENABLED_LAYOUTS, CURRENT_LAYOUT, TOOLBAR_BUTTON, SUGGEST_EMOJI,
            GESTURE_BACKSPACE_SLIDE,
            STRIP_MIC, ONE_LANGUAGE_GLOBE, CLIPBOARD_SUGGEST, COMMA_SETTINGS, EMOJI_KEY, FEWER_EMOJI,
            VOICE_QUIET_SPEECH, VOICE_HINDI_SCRIPT,
            SPLIT_KEYBOARD, SPLIT_REPEAT_MIDDLE,
            SPLIT_GAP,
            LEARN_TOUCH, LEARN_NAMES,
            LEARN_PERSONAL,
            CHAT_SHORTHAND, LEARN_CORRECTIONS,
            TEXT_SHORTCUTS, SHORTCUTS_ON_SPACE, INLINE_AUTOFILL,
            SPATIAL_CORRECTION, STRONG_CORRECTION, HURRIED_CORRECTION,
            MIX_LANGUAGES,
            FIX_APOSTROPHES,
            FIX_APOSTROPHES_SWIPE,
            ITS_BY_SENTENCE,
            PAIRS_BY_SENTENCE, LIGHT_GRAMMAR, PAIRS_DE_FR,
            KEYBOARD_THEME, KEY_BORDERS, KEY_CORNERS, KEY_GAP, PHOTO_DIM, PHOTO_BLUR,
            TOOLBAR_ITEMS, TOOLBAR_CLASSIC, GESTURE_TRACKPAD_SELECT,
            KEY_LABEL_SIZE, LIGHT_MODE, REMEMBER_APP_LANGUAGE, EMOJI_LOCAL_SEARCH, KAOMOJI_TAB,
            SWIPE_PREVIEW, SWIPE_CONTEXT,
            SWIPE_SHARPER,
            SWIPE_SHORT_WORDS,
            SWIPE_LONG_WORDS,
            SWIPE_RECORD, PAIRS_WORD_AFTER,
            TRANSLIT_SPACE, TRANSLIT_SWIPE,
            TOP_ROW_NUMBER_HINTS,
            FLOATING_KEYBOARD, FLOATING_PLACE,
            WORK_BEFORE_UNLOCK,
            SPELL_ACCEPT_LEARNED,
            TRANSLATE_BUTTON,
            VOICE_KEEP_SCREEN_ON, VOICE_STOP_BUTTON, VOICE_KEEP_INTERRUPTED,
            NEXT_WORD_PACK_LANGUAGES, VIETNAMESE_TELEX,
            CLIPBOARD_HISTORY, CLIPBOARD_HISTORY_KEEP,
            SWIPE_MODEL_CONTEXT,
            VOICE_LIVE_IN_TEXT,
            WRITING_HELP_BUTTON,
            CJK_LEARN, ZH_SHORTCUTS,
            WRITING_SHOW_CHANGES, WRITING_TRY_AGAIN, WRITING_SELECTION_FIRST, WRITING_CHECK_SUGGESTIONS,
            WRITING_BUTTON_BEFORE_DOWNLOAD,
            STICKERS,
            UI_LANGUAGE, UI_LANGUAGE_OFFER,
            SWIPE_WORD_CHOICE, SWIPE_LEARN_OFFSET,
            VOICE_PACKS,
            SWIPE_INDIC_KEYS,
            SWIPE_ELISIONS,
        )
    }

    object Defaults {
        const val HAPTICS = true
        /** 0: the system's own keyboard-tap haptic, which the phone's maker tuned for its motor; a custom buzz is opt-in. */
        const val VIBRATION_STRENGTH = 0
        const val SOUND = false
        const val SOUND_VOLUME = 50
        const val KEY_PREVIEW = true
        const val NUMBER_ROW = false
        const val TOP_ROW_NUMBER_HINTS = false
        const val THEME_MODE = "system"
        const val DYNAMIC_COLOR = true
        const val AMOLED_BLACK = false
        const val KEY_HEIGHT_PERCENT = 100
        const val ONE_HANDED = false
        const val ONE_HANDED_SIDE = "right"

        /** Comfortable: on a big screen the keyboard is at most 600 dp wide and centred; phones are never affected. */
        const val BIG_SCREEN_WIDTH = "comfortable"

        /** Automatic: split on the unfolded inner screen and on a big screen held sideways; Off restores 0.1.8. */
        const val SPLIT_KEYBOARD = "auto"
        const val SPLIT_REPEAT_MIDDLE = true

        /** Off: the docked keyboard of 0.1.25; floating is the user's choice. */
        const val FLOATING_KEYBOARD = false

        /** Empty: never moved or resized, the default place in each orientation. */
        const val FLOATING_PLACE = ""
        const val SPLIT_GAP = "medium"
        const val AUTO_CAPITALISE = true
        const val AUTO_CORRECT = true
        const val CAREFUL_CORRECTION = false
        /** On: the missing-apostrophe forms are fixed on English and Hinglish layouts (off is 0.1.24). */
        const val FIX_APOSTROPHES = true
        /** On: swiped words get the same apostrophe fix as typed ones (off is 0.1.25). */
        const val FIX_APOSTROPHES_SWIPE = true
        /** On: "its" or "it's" follows the word before it (off is 0.1.28). */
        const val ITS_BY_SENTENCE = true
        /** On: the other pairs follow the word before them as well (off is 0.1.30). */
        const val PAIRS_BY_SENTENCE = true
        /** On: the German and French pairs follow the word before them too (off is 0.1.33). */
        const val PAIRS_DE_FR = true
        /** On: "alot", "should of", "a" / "an" and the like are fixed or underlined (off is 0.1.30). */
        const val LIGHT_GRAMMAR = true

        /**
         * On: on the bench's tuning split and held-out text it fixes far more slips; false corrections, summed over every
         * language and noise level, stay level (held-out 1.32 -> 1.28 %), a few rise by up to 0.11 point (docs/AUTOCORRECT.md).
         */
        const val SPATIAL_CORRECTION = true
        /**
         * On: fixes more of the slips of fast typing (held-out bench, WER sum 273.1 -> 263.5) and, on the bench texts and noise
         * levels measured in docs/AUTOCORRECT.md, changes no more right words than 0.1.33 (off is 0.1.33).
         */
        const val STRONG_CORRECTION = true
        /** On: fixes more of the slips of hurried typing (docs/AUTOCORRECT.md, "Hurried typing"; off is 0.1.39). */
        const val HURRIED_CORRECTION = true
        const val SUGGESTIONS = true
        const val DOUBLE_SPACE_PERIOD = true
        const val SMART_PUNCTUATION = true
        /**
         * Off in every shipped build (see `SWIPE_TYPING_DEFAULT` in app/build.gradle.kts): swipe typing is opt-in in 0.1.2, so that no
         * native code runs when the keyboard opens. Only the `qa` build type (CI) turns it on.
         */
        val SWIPE_TYPING: Boolean = io.github.namanwtf.kaon.BuildConfig.SWIPE_TYPING_DEFAULT
        const val SWIPE_PREVIEW = true
        const val SWIPE_CONTEXT = true
        /** On: with a "Better suggestions" download, the two words before a swipe are read by it (off is 0.1.36). */
        const val SWIPE_MODEL_CONTEXT = true
        const val SWIPE_SHARPER = true
        /** On: a short stroke's shape weighs two thirds as much (off is the swipe matching of 0.1.26). */
        const val SWIPE_SHORT_WORDS = true
        /** On: the swipe model counts more for a long word (off is the swipe matching of 0.1.27). */
        const val SWIPE_LONG_WORDS = true
        /** On: the best words are put in order once more by the learned weights (off is the swipe matching of 0.1.37). */
        const val SWIPE_WORD_CHOICE = true
        /** On: where the user's swipes lie is learned and taken off new strokes (off is 0.1.37, nothing learned). */
        const val SWIPE_LEARN_OFFSET = true
        /** On: a swipe on an InScript layout passes every key, vowel signs too (off is the swipe of 0.1.39). */
        const val SWIPE_INDIC_KEYS = true
        /** On: French, Italian and Catalan elided words ("l'homme", "c'est") are swiped in one stroke (off is 0.1.39). */
        const val SWIPE_ELISIONS = true
        /** Off: no swipe is recorded (on keeps the user's own swipes on the phone, to share by hand). */
        const val SWIPE_RECORD = false
        /** On: the word after a swiped pair word can put the word as swiped back (off is 0.1.33). */
        const val PAIRS_WORD_AFTER = true
        const val GESTURE_FLICK_UP = true
        const val GESTURE_FLICK_UP_HINTS = true

        /** Off: the flick-up words follow the sentence (0.1.7); on is the 0.1.6 rule, a word on every key. */
        const val GESTURE_FLICK_FILL_EVERY_KEY = false
        const val NEXT_WORD_LANGUAGE_DATA = true

        /**
         * Off: a glide from a letter is what people try first on a touch keyboard, and with swipe typing off a quick
         * leftward glide would delete a whole word. Opt-in; users who switched it on keep their saved value.
         */
        const val GESTURE_SWIPE_LEFT_DELETE = false
        /** On: new in 0.1.7 and additive, a slide from the delete key did nothing before; a tap and a hold are unchanged. */
        const val GESTURE_BACKSPACE_SLIDE = true
        const val GESTURE_SWIPE_DOWN_SYMBOLS = true
        const val GESTURE_TRACKPAD = true

        /** Off: holding a key and dragging can collide with a swipe that starts hesitantly. */
        const val GESTURE_TRACKPAD_LONG_PRESS = false

        /** On, but only acts while swipe left is on: it puts back the word that gesture deleted (see [GestureConfig.from]). */
        const val GESTURE_SWIPE_RIGHT_UNDO = true

        const val GESTURE_SENSITIVITY = "normal"
        const val SPACE_BAR_FULL_NAME = false
        const val FASTER_BACKSPACE = false

        /** Off: every swipe left deletes exactly one word. */
        const val GESTURE_DELETE_RUN = false
        const val INCOGNITO_FORCE = false
        const val VOICE_KEY = true
        const val VOICE_LIVE_TEXT = true

        /** Off: a fixed language (the layout's) is faster and more reliable for short phrases. */
        const val VOICE_AUTO_LANGUAGE = false

        /** Off: without the speech model a tap opens Kaon's own setup; the add-on is used only when the user chose it. */
        const val VOICE_USE_ADDON = false

        /** On: a voice at arm's length reaches a voice-recognition microphone at RMS 0.002-0.005, too quiet to be heard reliably. */
        const val VOICE_QUIET_SPEECH = true

        /** The two values of [Keys.VOICE_HINDI_SCRIPT]. */
        const val VOICE_SCRIPT_LATIN = "latin"
        const val VOICE_SCRIPT_DEVANAGARI = "devanagari"

        /**
         * Latin letters: the Hinglish layout types Hindi in Latin letters, and its dictionary, suggestions and corrections are in
         * them; asked for Hindi, the base speech model writes Hindi speech in Urdu letters more often than in Devanagari
         * (docs/VOICE.md, "Hinglish in Latin letters").
         */
        const val VOICE_HINDI_SCRIPT = VOICE_SCRIPT_LATIN
        const val LONG_PRESS_DELAY_MS = 350
        const val ENABLED_LAYOUTS = "en_qwerty"
        const val CURRENT_LAYOUT = "en_qwerty"
        /** Off from 0.1.7 (on in 0.1.6): the strip shows words, with the microphone at its end; a user who switched it on keeps it. */
        const val TOOLBAR_BUTTON = false
        val TOOLBAR_ITEMS: String = ToolbarChoice.DEFAULT.joinToString(",")
        const val TOOLBAR_CLASSIC = false
        const val GESTURE_TRACKPAD_SELECT = true
        const val SUGGEST_EMOJI = true
        const val FEWER_EMOJI = false
        const val STRIP_MIC = true
        const val ONE_LANGUAGE_GLOBE = false
        const val CLIPBOARD_SUGGEST = true
        const val COMMA_SETTINGS = true
        const val EMOJI_KEY = true
        const val LEARN_TOUCH = true
        const val LEARN_NAMES = true
        const val LEARN_PERSONAL = true
        const val CHAT_SHORTHAND = true
        const val LEARN_CORRECTIONS = true
        const val MIX_LANGUAGES = true
        const val TRANSLIT_SPACE = true
        const val TRANSLIT_SWIPE = true

        /** On: nothing changes until the user adds a shortcut, and then it is only offered on the bar. */
        const val TEXT_SHORTCUTS = true

        /** Off: an expansion is only offered (a tap puts it in); a space never changes what was typed by itself. */
        const val SHORTCUTS_ON_SPACE = false

        /**
         * On: the chips are drawn by the user's autofill service and only appear where it offers something; Kaon never sees their
         * contents. Off sends the service back to its drop-down list.
         */
        const val INLINE_AUTOFILL = true

        /** Empty: no gallery choice, the look of 0.1.8 (see [Keys.KEYBOARD_THEME]). */
        const val KEYBOARD_THEME = ""
        const val KEY_BORDERS = false
        const val KEY_CORNERS = "default"
        const val KEY_GAP = "default"
        const val PHOTO_DIM = 40
        const val PHOTO_BLUR = "light"

        /** 100 %: the labels of 0.1.13. */
        const val KEY_LABEL_SIZE = io.github.namanwtf.kaon.keyboard.LabelSize.DEFAULT

        /**
         * Only while Battery Saver is on: the user (or the phone, at low battery) asked to save power, and the key sound, the
         * vibration motor and the frames of previews and animations are what a keyboard spends; it ends with Battery Saver.
         */
        const val LIGHT_MODE = "battery_saver"

        /** Off: which apps the user types in is kept nowhere unless they ask for it. */
        const val REMEMBER_APP_LANGUAGE = false
        const val EMOJI_LOCAL_SEARCH = true
        const val KAOMOJI_TAB = true

        const val WORK_BEFORE_UNLOCK = true

        /** Off: apps using the spell checker cannot tell which words the user taught Kaon. */
        const val SPELL_ACCEPT_LEARNED = false
        const val TRANSLATE_BUTTON = true

        const val VOICE_KEEP_SCREEN_ON = true
        const val VOICE_STOP_BUTTON = true
        const val VOICE_KEEP_INTERRUPTED = true

        /** On: a voice pack makes fewer mistakes than Whisper and uses a small part of its battery (docs/VOICE.md, "Voice packs"). */
        const val VOICE_PACKS = true

        /** On: the pairs come only with a pack the user downloaded (language-packs-2); off reads none, as 0.1.33 did. */
        const val NEXT_WORD_PACK_LANGUAGES = true

        /** Off: the Vietnamese layout types each key's letter (0.1.33); Telex is opt-in. */
        const val VIETNAMESE_TELEX = false

        /** Off: no clip is ever kept, as in 0.1.33. */
        const val CLIPBOARD_HISTORY = false
        const val CLIPBOARD_HISTORY_KEEP = io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_1H

        /** On: the words go into the field as they are heard (docs/VOICE.md, "Words as you speak", for what it costs); off is 0.1.36. */
        const val VOICE_LIVE_IN_TEXT = true

        /** On, but nothing shows until writing help is downloaded: without it the toolbar is that of 0.1.36. */
        const val WRITING_HELP_BUTTON = true

        /** On: a conversion picked comes first next time; off learns nothing from conversions (0.1.37). */
        const val CJK_LEARN = true

        /** On: Chinese initials (zg) and the apostrophe (xi'an); off types them as 0.1.37 did. */
        const val ZH_SHORTCUTS = true

        /** On: the suggestion shows what it changed (off: plain text, as before). */
        const val WRITING_SHOW_CHANGES = true

        /** On: ↻ beside Replace (off: Replace alone, as before). */
        const val WRITING_TRY_AGAIN = true

        /** On: suggestions are checked before they are shown (off: the prompt and cleaning as before, every one shown). */
        const val WRITING_CHECK_SUGGESTIONS = true

        /** On: the Writing help button shows before the download and offers it (off: it comes with the download, as before). */
        const val WRITING_BUTTON_BEFORE_DOWNLOAD = true

        /** On: the Writing help button comes first while text is selected (off: at the end, as before). */
        const val WRITING_SELECTION_FIRST = true

        /** On: the Stickers tab once there are stickers on the phone (off: the emoji panel as before). */
        const val STICKERS = true

        /** The phone's language: with no translation downloaded that is English, as in 0.1.37. */
        const val UI_LANGUAGE = ""

        /** On, but it shows only on a phone in a language Kaon has a translation for, and downloads nothing by itself. */
        const val UI_LANGUAGE_OFFER = true
    }

    /** Called with the key that changed (or null when everything was cleared). */
    fun interface Listener {
        fun onPrefChanged(key: String?)
    }

    private val listeners = LinkedHashSet<Listener>()

    // SharedPreferences only keeps a weak reference to its listeners, so this one is a field.
    private val platformListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        for (l in listeners.toList()) l.onPrefChanged(key)
    }
    private var registered = false

    fun addListener(listener: Listener) {
        listeners += listener
        if (!registered) {
            prefs.registerOnSharedPreferenceChangeListener(platformListener)
            registered = true
        }
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
        if (listeners.isEmpty() && registered) {
            prefs.unregisterOnSharedPreferenceChangeListener(platformListener)
            registered = false
        }
    }

    var haptics: Boolean
        get() = prefs.getBoolean(Keys.HAPTICS, Defaults.HAPTICS)
        set(v) = put(Keys.HAPTICS, v)
    var vibrationStrength: Int
        get() = prefs.getInt(Keys.VIBRATION_STRENGTH, Defaults.VIBRATION_STRENGTH).coerceIn(0, 100)
        set(v) = put(Keys.VIBRATION_STRENGTH, v.coerceIn(0, 100))
    var sound: Boolean
        get() = prefs.getBoolean(Keys.SOUND, Defaults.SOUND)
        set(v) = put(Keys.SOUND, v)
    var soundVolume: Int
        get() = prefs.getInt(Keys.SOUND_VOLUME, Defaults.SOUND_VOLUME).coerceIn(0, 100)
        set(v) = put(Keys.SOUND_VOLUME, v.coerceIn(0, 100))
    var keyPreview: Boolean
        get() = prefs.getBoolean(Keys.KEY_PREVIEW, Defaults.KEY_PREVIEW)
        set(v) = put(Keys.KEY_PREVIEW, v)
    var numberRow: Boolean
        get() = prefs.getBoolean(Keys.NUMBER_ROW, Defaults.NUMBER_ROW)
        set(v) = put(Keys.NUMBER_ROW, v)
    var topRowNumberHints: Boolean
        get() = prefs.getBoolean(Keys.TOP_ROW_NUMBER_HINTS, Defaults.TOP_ROW_NUMBER_HINTS)
        set(v) = put(Keys.TOP_ROW_NUMBER_HINTS, v)
    var themeMode: ThemeMode
        get() = ThemeMode.fromId(prefs.getString(Keys.THEME_MODE, Defaults.THEME_MODE))
        set(v) = put(Keys.THEME_MODE, v.id)
    var dynamicColor: Boolean
        get() = prefs.getBoolean(Keys.DYNAMIC_COLOR, Defaults.DYNAMIC_COLOR)
        set(v) = put(Keys.DYNAMIC_COLOR, v)
    var amoledBlack: Boolean
        get() = prefs.getBoolean(Keys.AMOLED_BLACK, Defaults.AMOLED_BLACK)
        set(v) = put(Keys.AMOLED_BLACK, v)
    var keyHeightPercent: Int
        get() = prefs.getInt(Keys.KEY_HEIGHT_PERCENT, Defaults.KEY_HEIGHT_PERCENT).coerceIn(MIN_KEY_HEIGHT, MAX_KEY_HEIGHT)
        set(v) = put(Keys.KEY_HEIGHT_PERCENT, v.coerceIn(MIN_KEY_HEIGHT, MAX_KEY_HEIGHT))
    var oneHanded: Boolean
        get() = prefs.getBoolean(Keys.ONE_HANDED, Defaults.ONE_HANDED)
        set(v) = put(Keys.ONE_HANDED, v)

    /** True when one-handed mode hugs the right edge. */
    var oneHandedRight: Boolean
        get() = prefs.getString(Keys.ONE_HANDED_SIDE, Defaults.ONE_HANDED_SIDE) != "left"
        set(v) = put(Keys.ONE_HANDED_SIDE, if (v) "right" else "left")
    /** One of the four ids of [io.github.namanwtf.kaon.keyboard.BigScreenWidth]. */
    var bigScreenWidth: String
        get() = io.github.namanwtf.kaon.keyboard.BigScreenWidth.fromId(prefs.getString(Keys.BIG_SCREEN_WIDTH, Defaults.BIG_SCREEN_WIDTH)).id
        set(v) = put(Keys.BIG_SCREEN_WIDTH, io.github.namanwtf.kaon.keyboard.BigScreenWidth.fromId(v).id)
    /** One of the three ids of [io.github.namanwtf.kaon.keyboard.SplitMode]. */
    var splitKeyboard: String
        get() = io.github.namanwtf.kaon.keyboard.SplitMode.fromId(prefs.getString(Keys.SPLIT_KEYBOARD, Defaults.SPLIT_KEYBOARD)).id
        set(v) = put(Keys.SPLIT_KEYBOARD, io.github.namanwtf.kaon.keyboard.SplitMode.fromId(v).id)
    var floatingKeyboard: Boolean
        get() = prefs.getBoolean(Keys.FLOATING_KEYBOARD, Defaults.FLOATING_KEYBOARD)
        set(v) = put(Keys.FLOATING_KEYBOARD, v)

    /** The stored text of the floating keyboard's places (see [Keys.FLOATING_PLACE]); [floatingPlaces] reads it. */
    var floatingPlace: String
        get() = prefs.getString(Keys.FLOATING_PLACE, Defaults.FLOATING_PLACE) ?: Defaults.FLOATING_PLACE
        // the default is not stored: "Reset position and size" leaves nothing behind
        set(v) = if (v.isEmpty()) prefs.edit().remove(Keys.FLOATING_PLACE).apply() else put(Keys.FLOATING_PLACE, v)

    /** The floating keyboard's place in each orientation; an orientation never moved or resized is null (its default place). */
    var floatingPlaces: io.github.namanwtf.kaon.keyboard.FloatPlaces
        get() = io.github.namanwtf.kaon.keyboard.FloatPlaces.parse(floatingPlace)
        set(v) { floatingPlace = v.format() }

    var splitRepeatMiddle: Boolean
        get() = prefs.getBoolean(Keys.SPLIT_REPEAT_MIDDLE, Defaults.SPLIT_REPEAT_MIDDLE)
        set(v) = put(Keys.SPLIT_REPEAT_MIDDLE, v)
    /** The id of a [io.github.namanwtf.kaon.keyboard.SplitGap]; a value this version does not know reads as the default. */
    var splitGap: String
        get() = io.github.namanwtf.kaon.keyboard.SplitGap.fromId(prefs.getString(Keys.SPLIT_GAP, Defaults.SPLIT_GAP)).id
        set(v) = put(Keys.SPLIT_GAP, io.github.namanwtf.kaon.keyboard.SplitGap.fromId(v).id)
    var autoCapitalise: Boolean
        get() = prefs.getBoolean(Keys.AUTO_CAPITALISE, Defaults.AUTO_CAPITALISE)
        set(v) = put(Keys.AUTO_CAPITALISE, v)
    var autoCorrect: Boolean
        get() = prefs.getBoolean(Keys.AUTO_CORRECT, Defaults.AUTO_CORRECT)
        set(v) = put(Keys.AUTO_CORRECT, v)

    var carefulCorrection: Boolean
        get() = prefs.getBoolean(Keys.CAREFUL_CORRECTION, Defaults.CAREFUL_CORRECTION)
        set(v) = put(Keys.CAREFUL_CORRECTION, v)

    /** "Fix missing apostrophes (dont → don't)" ([Keys.FIX_APOSTROPHES]). */
    var fixApostrophes: Boolean
        get() = prefs.getBoolean(Keys.FIX_APOSTROPHES, Defaults.FIX_APOSTROPHES)
        set(v) = put(Keys.FIX_APOSTROPHES, v)

    /** "Also for swiped words" under "Fix missing apostrophes" ([Keys.FIX_APOSTROPHES_SWIPE]). */
    var fixApostrophesSwipe: Boolean
        get() = prefs.getBoolean(Keys.FIX_APOSTROPHES_SWIPE, Defaults.FIX_APOSTROPHES_SWIPE)
        set(v) = put(Keys.FIX_APOSTROPHES_SWIPE, v)

    /** "Pick its or it's by the sentence" under "Also for swiped words" ([Keys.ITS_BY_SENTENCE]). */
    var itsBySentence: Boolean
        get() = prefs.getBoolean(Keys.ITS_BY_SENTENCE, Defaults.ITS_BY_SENTENCE)
        set(v) = put(Keys.ITS_BY_SENTENCE, v)

    /** "Fix it's/its-like pairs by the sentence" under "Pick its or it's by the sentence" ([Keys.PAIRS_BY_SENTENCE]). */
    var pairsBySentence: Boolean
        get() = prefs.getBoolean(Keys.PAIRS_BY_SENTENCE, Defaults.PAIRS_BY_SENTENCE)
        set(v) = put(Keys.PAIRS_BY_SENTENCE, v)

    /** "Also das/dass, a/à and the like" under "Fix it's/its-like pairs by the sentence" ([Keys.PAIRS_DE_FR]). */
    var pairsDeFr: Boolean
        get() = prefs.getBoolean(Keys.PAIRS_DE_FR, Defaults.PAIRS_DE_FR)
        set(v) = put(Keys.PAIRS_DE_FR, v)

    /** "Light grammar fixes" under "Fix it's/its-like pairs by the sentence" ([Keys.LIGHT_GRAMMAR]). */
    var lightGrammar: Boolean
        get() = prefs.getBoolean(Keys.LIGHT_GRAMMAR, Defaults.LIGHT_GRAMMAR)
        set(v) = put(Keys.LIGHT_GRAMMAR, v)
    var suggestions: Boolean
        get() = prefs.getBoolean(Keys.SUGGESTIONS, Defaults.SUGGESTIONS)
        set(v) = put(Keys.SUGGESTIONS, v)
    var doubleSpacePeriod: Boolean
        get() = prefs.getBoolean(Keys.DOUBLE_SPACE_PERIOD, Defaults.DOUBLE_SPACE_PERIOD)
        set(v) = put(Keys.DOUBLE_SPACE_PERIOD, v)
    var smartPunctuation: Boolean
        get() = prefs.getBoolean(Keys.SMART_PUNCTUATION, Defaults.SMART_PUNCTUATION)
        set(v) = put(Keys.SMART_PUNCTUATION, v)
    var swipeTyping: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_TYPING, Defaults.SWIPE_TYPING)
        set(v) = put(Keys.SWIPE_TYPING, v)
    var swipePreview: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_PREVIEW, Defaults.SWIPE_PREVIEW)
        set(v) = put(Keys.SWIPE_PREVIEW, v)
    var swipeContext: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_CONTEXT, Defaults.SWIPE_CONTEXT)
        set(v) = put(Keys.SWIPE_CONTEXT, v)

    /** "Read the words before with Better suggestions" under "Pick swiped words by the sentence" ([Keys.SWIPE_MODEL_CONTEXT]). */
    var swipeModelContext: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_MODEL_CONTEXT, Defaults.SWIPE_MODEL_CONTEXT)
        set(v) = put(Keys.SWIPE_MODEL_CONTEXT, v)
    var swipeSharper: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_SHARPER, Defaults.SWIPE_SHARPER)
        set(v) = put(Keys.SWIPE_SHARPER, v)

    /** "Better short words" under "Sharper swipe matching" ([Keys.SWIPE_SHORT_WORDS]). */
    var swipeShortWords: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_SHORT_WORDS, Defaults.SWIPE_SHORT_WORDS)
        set(v) = put(Keys.SWIPE_SHORT_WORDS, v)

    /** "Better long words" under "Better short words" ([Keys.SWIPE_LONG_WORDS]). */
    var swipeLongWords: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_LONG_WORDS, Defaults.SWIPE_LONG_WORDS)
        set(v) = put(Keys.SWIPE_LONG_WORDS, v)

    /** "Sharper word choice" under "Better long words" ([Keys.SWIPE_WORD_CHOICE]). */
    var swipeWordChoice: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_WORD_CHOICE, Defaults.SWIPE_WORD_CHOICE)
        set(v) = put(Keys.SWIPE_WORD_CHOICE, v)

    /** "Learn where you swipe" under "Sharper word choice" ([Keys.SWIPE_LEARN_OFFSET]). */
    var swipeLearnOffset: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_LEARN_OFFSET, Defaults.SWIPE_LEARN_OFFSET)
        set(v) = put(Keys.SWIPE_LEARN_OFFSET, v)

    /** "Swipe through every key (Indian scripts)" under "Learn where you swipe" ([Keys.SWIPE_INDIC_KEYS]). */
    var swipeIndicKeys: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_INDIC_KEYS, Defaults.SWIPE_INDIC_KEYS)
        set(v) = put(Keys.SWIPE_INDIC_KEYS, v)
    /** "Elided words in one swipe" under "Learn where you swipe" ([Keys.SWIPE_ELISIONS]). */
    var swipeElisions: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_ELISIONS, Defaults.SWIPE_ELISIONS)
        set(v) = put(Keys.SWIPE_ELISIONS, v)

    /** "Record my swipes to improve swipe typing" under "Better long words" ([Keys.SWIPE_RECORD]). */
    var swipeRecord: Boolean
        get() = prefs.getBoolean(Keys.SWIPE_RECORD, Defaults.SWIPE_RECORD)
        set(v) = put(Keys.SWIPE_RECORD, v)

    /** "Let the next word fix a swiped pair" under "Fix it's/its-like pairs by the sentence" ([Keys.PAIRS_WORD_AFTER]). */
    var pairsWordAfter: Boolean
        get() = prefs.getBoolean(Keys.PAIRS_WORD_AFTER, Defaults.PAIRS_WORD_AFTER)
        set(v) = put(Keys.PAIRS_WORD_AFTER, v)
    var gestureFlickUp: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_FLICK_UP, Defaults.GESTURE_FLICK_UP)
        set(v) = put(Keys.GESTURE_FLICK_UP, v)
    var gestureFlickUpHints: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_FLICK_UP_HINTS, Defaults.GESTURE_FLICK_UP_HINTS)
        set(v) = put(Keys.GESTURE_FLICK_UP_HINTS, v)
    var gestureFlickFillEveryKey: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_FLICK_FILL_EVERY_KEY, Defaults.GESTURE_FLICK_FILL_EVERY_KEY)
        set(v) = put(Keys.GESTURE_FLICK_FILL_EVERY_KEY, v)
    var nextWordLanguageData: Boolean
        get() = prefs.getBoolean(Keys.NEXT_WORD_LANGUAGE_DATA, Defaults.NEXT_WORD_LANGUAGE_DATA)
        set(v) = put(Keys.NEXT_WORD_LANGUAGE_DATA, v)
    var gestureSwipeLeftDelete: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_SWIPE_LEFT_DELETE, Defaults.GESTURE_SWIPE_LEFT_DELETE)
        set(v) = put(Keys.GESTURE_SWIPE_LEFT_DELETE, v)
    var gestureBackspaceSlide: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_BACKSPACE_SLIDE, Defaults.GESTURE_BACKSPACE_SLIDE)
        set(v) = put(Keys.GESTURE_BACKSPACE_SLIDE, v)
    var gestureSwipeDownSymbols: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_SWIPE_DOWN_SYMBOLS, Defaults.GESTURE_SWIPE_DOWN_SYMBOLS)
        set(v) = put(Keys.GESTURE_SWIPE_DOWN_SYMBOLS, v)
    var gestureTrackpad: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_TRACKPAD, Defaults.GESTURE_TRACKPAD)
        set(v) = put(Keys.GESTURE_TRACKPAD, v)
    var gestureTrackpadLongPress: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_TRACKPAD_LONG_PRESS, Defaults.GESTURE_TRACKPAD_LONG_PRESS)
        set(v) = put(Keys.GESTURE_TRACKPAD_LONG_PRESS, v)
    var gestureSwipeRightUndo: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_SWIPE_RIGHT_UNDO, Defaults.GESTURE_SWIPE_RIGHT_UNDO)
        set(v) = put(Keys.GESTURE_SWIPE_RIGHT_UNDO, v)

    /** One of the ids of [io.github.namanwtf.kaon.gestures.GestureSensitivity]. */
    var gestureSensitivity: String
        get() = io.github.namanwtf.kaon.gestures.GestureSensitivity.fromId(prefs.getString(Keys.GESTURE_SENSITIVITY, Defaults.GESTURE_SENSITIVITY)).id
        set(v) = put(Keys.GESTURE_SENSITIVITY, io.github.namanwtf.kaon.gestures.GestureSensitivity.fromId(v).id)
    var fasterBackspace: Boolean
        get() = prefs.getBoolean(Keys.FASTER_BACKSPACE, Defaults.FASTER_BACKSPACE)
        set(v) = put(Keys.FASTER_BACKSPACE, v)
    var spaceBarFullName: Boolean
        get() = prefs.getBoolean(Keys.SPACE_BAR_FULL_NAME, Defaults.SPACE_BAR_FULL_NAME)
        set(v) = put(Keys.SPACE_BAR_FULL_NAME, v)
    var gestureDeleteRun: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_DELETE_RUN, Defaults.GESTURE_DELETE_RUN)
        set(v) = put(Keys.GESTURE_DELETE_RUN, v)
    var incognitoForce: Boolean
        get() = prefs.getBoolean(Keys.INCOGNITO_FORCE, Defaults.INCOGNITO_FORCE)
        set(v) = put(Keys.INCOGNITO_FORCE, v)
    var voiceKey: Boolean
        get() = prefs.getBoolean(Keys.VOICE_KEY, Defaults.VOICE_KEY)
        set(v) = put(Keys.VOICE_KEY, v)
    var voiceLiveText: Boolean
        get() = prefs.getBoolean(Keys.VOICE_LIVE_TEXT, Defaults.VOICE_LIVE_TEXT)
        set(v) = put(Keys.VOICE_LIVE_TEXT, v)
    var voiceUseAddon: Boolean
        get() = prefs.getBoolean(Keys.VOICE_USE_ADDON, Defaults.VOICE_USE_ADDON)
        set(v) = put(Keys.VOICE_USE_ADDON, v)
    var voiceAutoLanguage: Boolean
        get() = prefs.getBoolean(Keys.VOICE_AUTO_LANGUAGE, Defaults.VOICE_AUTO_LANGUAGE)
        set(v) = put(Keys.VOICE_AUTO_LANGUAGE, v)
    var voiceQuietSpeech: Boolean
        get() = prefs.getBoolean(Keys.VOICE_QUIET_SPEECH, Defaults.VOICE_QUIET_SPEECH)
        set(v) = put(Keys.VOICE_QUIET_SPEECH, v)

    /** True: voice typing on the Hinglish layout writes Hindi in Latin letters; false: in Devanagari, as in 0.1.13. */
    var voiceHindiLatin: Boolean
        get() = prefs.getString(Keys.VOICE_HINDI_SCRIPT, Defaults.VOICE_HINDI_SCRIPT) != Defaults.VOICE_SCRIPT_DEVANAGARI
        set(v) = put(Keys.VOICE_HINDI_SCRIPT, if (v) Defaults.VOICE_SCRIPT_LATIN else Defaults.VOICE_SCRIPT_DEVANAGARI)
    var longPressDelayMs: Int
        get() = prefs.getInt(Keys.LONG_PRESS_DELAY_MS, Defaults.LONG_PRESS_DELAY_MS).coerceIn(150, 1000)
        set(v) = put(Keys.LONG_PRESS_DELAY_MS, v.coerceIn(150, 1000))

    /** Layout ids the globe key cycles through, never empty. */
    var enabledLayouts: List<String>
        get() = (prefs.getString(Keys.ENABLED_LAYOUTS, Defaults.ENABLED_LAYOUTS) ?: Defaults.ENABLED_LAYOUTS)
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf(Defaults.ENABLED_LAYOUTS) }
        set(v) = put(Keys.ENABLED_LAYOUTS, v.joinToString(","))
    var currentLayout: String
        get() = prefs.getString(Keys.CURRENT_LAYOUT, Defaults.CURRENT_LAYOUT) ?: Defaults.CURRENT_LAYOUT
        set(v) = put(Keys.CURRENT_LAYOUT, v)

    var toolbarButton: Boolean
        get() = prefs.getBoolean(Keys.TOOLBAR_BUTTON, Defaults.TOOLBAR_BUTTON)
        set(v) = put(Keys.TOOLBAR_BUTTON, v)

    /** The toolbar's buttons in their order (known ids only, each once); see [ToolbarChoice]. */
    var toolbarItems: List<String>
        get() {
            val raw = prefs.getString(Keys.TOOLBAR_ITEMS, null)
            // asked after every key: parsed again only when the stored value changed (the same list is returned until then)
            if (!toolbarItemsParsed || raw != toolbarItemsRaw) {
                toolbarItemsRaw = raw
                toolbarItemsCache = ToolbarChoice.parse(raw)
                toolbarItemsParsed = true
            }
            return toolbarItemsCache
        }
        set(v) = put(Keys.TOOLBAR_ITEMS, ToolbarChoice.format(v))
    private var toolbarItemsRaw: String? = null
    private var toolbarItemsCache: List<String> = ToolbarChoice.DEFAULT
    private var toolbarItemsParsed = false

    var toolbarClassic: Boolean
        get() = prefs.getBoolean(Keys.TOOLBAR_CLASSIC, Defaults.TOOLBAR_CLASSIC)
        set(v) = put(Keys.TOOLBAR_CLASSIC, v)

    var gestureTrackpadSelect: Boolean
        get() = prefs.getBoolean(Keys.GESTURE_TRACKPAD_SELECT, Defaults.GESTURE_TRACKPAD_SELECT)
        set(v) = put(Keys.GESTURE_TRACKPAD_SELECT, v)

    var suggestEmoji: Boolean
        get() = prefs.getBoolean(Keys.SUGGEST_EMOJI, Defaults.SUGGEST_EMOJI)
        set(v) = put(Keys.SUGGEST_EMOJI, v)

    var fewerEmoji: Boolean
        get() = prefs.getBoolean(Keys.FEWER_EMOJI, Defaults.FEWER_EMOJI)
        set(v) = put(Keys.FEWER_EMOJI, v)

    var stripMic: Boolean
        get() = prefs.getBoolean(Keys.STRIP_MIC, Defaults.STRIP_MIC)
        set(v) = put(Keys.STRIP_MIC, v)

    var emojiKey: Boolean
        get() = prefs.getBoolean(Keys.EMOJI_KEY, Defaults.EMOJI_KEY)
        set(v) = put(Keys.EMOJI_KEY, v)

    var oneLanguageGlobe: Boolean
        get() = prefs.getBoolean(Keys.ONE_LANGUAGE_GLOBE, Defaults.ONE_LANGUAGE_GLOBE)
        set(v) = put(Keys.ONE_LANGUAGE_GLOBE, v)

    /**
     * Whether the globe key and the language's name on the space bar are shown with [usableLayouts] letter layouts in use: with
     * two or more, or with one when [oneLanguageGlobe] is on. The keyboard, its preview and the settings all ask this.
     */
    fun languageKeyShown(usableLayouts: Int): Boolean = oneLanguageGlobe || usableLayouts >= 2

    var clipboardSuggest: Boolean
        get() = prefs.getBoolean(Keys.CLIPBOARD_SUGGEST, Defaults.CLIPBOARD_SUGGEST)
        set(v) = put(Keys.CLIPBOARD_SUGGEST, v)

    var commaSettings: Boolean
        get() = prefs.getBoolean(Keys.COMMA_SETTINGS, Defaults.COMMA_SETTINGS)
        set(v) = put(Keys.COMMA_SETTINGS, v)

    var spatialCorrection: Boolean
        get() = prefs.getBoolean(Keys.SPATIAL_CORRECTION, Defaults.SPATIAL_CORRECTION)
        set(v) = put(Keys.SPATIAL_CORRECTION, v)

    /** "Catch slips when typing quickly" ([Keys.STRONG_CORRECTION]). */
    var strongCorrection: Boolean
        get() = prefs.getBoolean(Keys.STRONG_CORRECTION, Defaults.STRONG_CORRECTION)
        set(v) = put(Keys.STRONG_CORRECTION, v)

    /** "More slips caught when typing in a hurry" ([Keys.HURRIED_CORRECTION]). */
    var hurriedCorrection: Boolean
        get() = prefs.getBoolean(Keys.HURRIED_CORRECTION, Defaults.HURRIED_CORRECTION)
        set(v) = put(Keys.HURRIED_CORRECTION, v)

    var learnTouch: Boolean
        get() = prefs.getBoolean(Keys.LEARN_TOUCH, Defaults.LEARN_TOUCH)
        set(v) = put(Keys.LEARN_TOUCH, v)

    var learnNames: Boolean
        get() = prefs.getBoolean(Keys.LEARN_NAMES, Defaults.LEARN_NAMES)
        set(v) = put(Keys.LEARN_NAMES, v)

    var learnPersonal: Boolean
        get() = prefs.getBoolean(Keys.LEARN_PERSONAL, Defaults.LEARN_PERSONAL)
        set(v) = put(Keys.LEARN_PERSONAL, v)

    var chatShorthand: Boolean
        get() = prefs.getBoolean(Keys.CHAT_SHORTHAND, Defaults.CHAT_SHORTHAND)
        set(v) = put(Keys.CHAT_SHORTHAND, v)

    var learnCorrections: Boolean
        get() = prefs.getBoolean(Keys.LEARN_CORRECTIONS, Defaults.LEARN_CORRECTIONS)
        set(v) = put(Keys.LEARN_CORRECTIONS, v)

    var textShortcuts: Boolean
        get() = prefs.getBoolean(Keys.TEXT_SHORTCUTS, Defaults.TEXT_SHORTCUTS)
        set(v) = put(Keys.TEXT_SHORTCUTS, v)

    var shortcutsOnSpace: Boolean
        get() = prefs.getBoolean(Keys.SHORTCUTS_ON_SPACE, Defaults.SHORTCUTS_ON_SPACE)
        set(v) = put(Keys.SHORTCUTS_ON_SPACE, v)

    var inlineAutofill: Boolean
        get() = prefs.getBoolean(Keys.INLINE_AUTOFILL, Defaults.INLINE_AUTOFILL)
        set(v) = put(Keys.INLINE_AUTOFILL, v)

    var mixLanguages: Boolean
        get() = prefs.getBoolean(Keys.MIX_LANGUAGES, Defaults.MIX_LANGUAGES)
        set(v) = put(Keys.MIX_LANGUAGES, v)

    /** "Hindi (Latin to Devanagari)": a space writes the Devanagari word ([Keys.TRANSLIT_SPACE]). */
    var translitSpace: Boolean
        get() = prefs.getBoolean(Keys.TRANSLIT_SPACE, Defaults.TRANSLIT_SPACE)
        set(v) = put(Keys.TRANSLIT_SPACE, v)

    /** "Hindi (Latin to Devanagari)": a swipe writes the Devanagari word ([Keys.TRANSLIT_SWIPE]). */
    var translitSwipe: Boolean
        get() = prefs.getBoolean(Keys.TRANSLIT_SWIPE, Defaults.TRANSLIT_SWIPE)
        set(v) = put(Keys.TRANSLIT_SWIPE, v)

    // ---- the theme gallery (0.1.9); the ids are checked where they are used (ThemeGallery, KeyCorners, KeyGap, PhotoBlur) ----
    var keyboardTheme: String
        get() = prefs.getString(Keys.KEYBOARD_THEME, Defaults.KEYBOARD_THEME) ?: Defaults.KEYBOARD_THEME
        set(v) = put(Keys.KEYBOARD_THEME, v)
    var keyBorders: Boolean
        get() = prefs.getBoolean(Keys.KEY_BORDERS, Defaults.KEY_BORDERS)
        set(v) = put(Keys.KEY_BORDERS, v)
    var keyCorners: String
        get() = prefs.getString(Keys.KEY_CORNERS, Defaults.KEY_CORNERS) ?: Defaults.KEY_CORNERS
        set(v) = put(Keys.KEY_CORNERS, v)
    var keyGap: String
        get() = prefs.getString(Keys.KEY_GAP, Defaults.KEY_GAP) ?: Defaults.KEY_GAP
        set(v) = put(Keys.KEY_GAP, v)
    var photoDim: Int
        get() = prefs.getInt(Keys.PHOTO_DIM, Defaults.PHOTO_DIM).coerceIn(MIN_PHOTO_DIM, MAX_PHOTO_DIM)
        set(v) = put(Keys.PHOTO_DIM, v.coerceIn(MIN_PHOTO_DIM, MAX_PHOTO_DIM))
    var photoBlur: String
        get() = prefs.getString(Keys.PHOTO_BLUR, Defaults.PHOTO_BLUR) ?: Defaults.PHOTO_BLUR
        set(v) = put(Keys.PHOTO_BLUR, v)

    // ---- comfort (after 0.1.13) ----
    var keyLabelSize: Int
        get() = prefs.getInt(Keys.KEY_LABEL_SIZE, Defaults.KEY_LABEL_SIZE).coerceIn(MIN_LABEL_SIZE, MAX_LABEL_SIZE)
        set(v) = put(Keys.KEY_LABEL_SIZE, v.coerceIn(MIN_LABEL_SIZE, MAX_LABEL_SIZE))
    /** One of the ids of [io.github.namanwtf.kaon.keyboard.LightMode]; a value this version does not know reads as the default. */
    var lightMode: String
        get() = io.github.namanwtf.kaon.keyboard.LightMode.fromId(prefs.getString(Keys.LIGHT_MODE, Defaults.LIGHT_MODE)).id
        set(v) = put(Keys.LIGHT_MODE, io.github.namanwtf.kaon.keyboard.LightMode.fromId(v).id)
    var rememberAppLanguage: Boolean
        get() = prefs.getBoolean(Keys.REMEMBER_APP_LANGUAGE, Defaults.REMEMBER_APP_LANGUAGE)
        set(v) = put(Keys.REMEMBER_APP_LANGUAGE, v)
    var emojiLocalSearch: Boolean
        get() = prefs.getBoolean(Keys.EMOJI_LOCAL_SEARCH, Defaults.EMOJI_LOCAL_SEARCH)
        set(v) = put(Keys.EMOJI_LOCAL_SEARCH, v)
    var kaomojiTab: Boolean
        get() = prefs.getBoolean(Keys.KAOMOJI_TAB, Defaults.KAOMOJI_TAB)
        set(v) = put(Keys.KAOMOJI_TAB, v)

    /** See [Keys.WORK_BEFORE_UNLOCK]. */
    var workBeforeUnlock: Boolean
        get() = prefs.getBoolean(Keys.WORK_BEFORE_UNLOCK, Defaults.WORK_BEFORE_UNLOCK)
        set(v) = put(Keys.WORK_BEFORE_UNLOCK, v)

    /** "Spell checker: accept my learned words" ([Keys.SPELL_ACCEPT_LEARNED]). */
    var spellAcceptLearned: Boolean
        get() = prefs.getBoolean(Keys.SPELL_ACCEPT_LEARNED, Defaults.SPELL_ACCEPT_LEARNED)
        set(v) = put(Keys.SPELL_ACCEPT_LEARNED, v)

    /** "Translate button" ([Keys.TRANSLATE_BUTTON]); it shows only once a language is on the phone. */
    var translateButton: Boolean
        get() = prefs.getBoolean(Keys.TRANSLATE_BUTTON, Defaults.TRANSLATE_BUTTON)
        set(v) = put(Keys.TRANSLATE_BUTTON, v)

    /** "Keep the screen on while dictating" ([Keys.VOICE_KEEP_SCREEN_ON]). */
    var voiceKeepScreenOn: Boolean
        get() = prefs.getBoolean(Keys.VOICE_KEEP_SCREEN_ON, Defaults.VOICE_KEEP_SCREEN_ON)
        set(v) = put(Keys.VOICE_KEEP_SCREEN_ON, v)

    /** "Show a stop button while dictating" ([Keys.VOICE_STOP_BUTTON]). */
    var voiceStopButton: Boolean
        get() = prefs.getBoolean(Keys.VOICE_STOP_BUTTON, Defaults.VOICE_STOP_BUTTON)
        set(v) = put(Keys.VOICE_STOP_BUTTON, v)

    /** "Show words as I speak" ([Keys.VOICE_LIVE_IN_TEXT]). */
    var voiceLiveInText: Boolean
        get() = prefs.getBoolean(Keys.VOICE_LIVE_IN_TEXT, Defaults.VOICE_LIVE_IN_TEXT)
        set(v) = put(Keys.VOICE_LIVE_IN_TEXT, v)

    /** "Voice packs" ([Keys.VOICE_PACKS]): off, every language is dictated with Whisper as in 0.1.38. */
    var voicePacks: Boolean
        get() = prefs.getBoolean(Keys.VOICE_PACKS, Defaults.VOICE_PACKS)
        set(v) = put(Keys.VOICE_PACKS, v)

    /** "Keep what I said if dictation is interrupted" ([Keys.VOICE_KEEP_INTERRUPTED]). */
    var voiceKeepInterrupted: Boolean
        get() = prefs.getBoolean(Keys.VOICE_KEEP_INTERRUPTED, Defaults.VOICE_KEEP_INTERRUPTED)
        set(v) = put(Keys.VOICE_KEEP_INTERRUPTED, v)

    /** "Next-word suggestions in the languages of the packs" ([Keys.NEXT_WORD_PACK_LANGUAGES]). */
    var nextWordPackLanguages: Boolean
        get() = prefs.getBoolean(Keys.NEXT_WORD_PACK_LANGUAGES, Defaults.NEXT_WORD_PACK_LANGUAGES)
        set(v) = put(Keys.NEXT_WORD_PACK_LANGUAGES, v)

    /** "Telex typing" on the Vietnamese layout ([Keys.VIETNAMESE_TELEX]). */
    var vietnameseTelex: Boolean
        get() = prefs.getBoolean(Keys.VIETNAMESE_TELEX, Defaults.VIETNAMESE_TELEX)
        set(v) = put(Keys.VIETNAMESE_TELEX, v)

    /** "Keep a clipboard history" ([Keys.CLIPBOARD_HISTORY]). */
    var clipboardHistory: Boolean
        get() = prefs.getBoolean(Keys.CLIPBOARD_HISTORY, Defaults.CLIPBOARD_HISTORY)
        set(v) = put(Keys.CLIPBOARD_HISTORY, v)

    /** "Forget unpinned clips after" ([Keys.CLIPBOARD_HISTORY_KEEP]); an unknown value is the default. */
    var clipboardHistoryKeep: String
        get() = prefs.getString(Keys.CLIPBOARD_HISTORY_KEEP, null)?.takeIf { it in io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_CHOICES }
            ?: Defaults.CLIPBOARD_HISTORY_KEEP
        set(v) = put(Keys.CLIPBOARD_HISTORY_KEEP, v)

    /** "Stickers" ([Keys.STICKERS]); the tab shows only once there are stickers on the phone. */
    var stickers: Boolean
        get() = prefs.getBoolean(Keys.STICKERS, Defaults.STICKERS)
        set(v) = put(Keys.STICKERS, v)

    /** "Writing help button" ([Keys.WRITING_HELP_BUTTON]); it shows only once writing help is downloaded. */
    var writingHelpButton: Boolean
        get() = prefs.getBoolean(Keys.WRITING_HELP_BUTTON, Defaults.WRITING_HELP_BUTTON)
        set(v) = put(Keys.WRITING_HELP_BUTTON, v)

    /** "Learn the words you convert" on the Japanese and Chinese layouts ([Keys.CJK_LEARN]). */
    var cjkLearn: Boolean
        get() = prefs.getBoolean(Keys.CJK_LEARN, Defaults.CJK_LEARN)
        set(v) = put(Keys.CJK_LEARN, v)

    /** "Initials and apostrophe" on the Chinese layouts ([Keys.ZH_SHORTCUTS]). */
    var zhShortcuts: Boolean
        get() = prefs.getBoolean(Keys.ZH_SHORTCUTS, Defaults.ZH_SHORTCUTS)
        set(v) = put(Keys.ZH_SHORTCUTS, v)

    /** "Show what changed" ([Keys.WRITING_SHOW_CHANGES]). */
    var writingShowChanges: Boolean
        get() = prefs.getBoolean(Keys.WRITING_SHOW_CHANGES, Defaults.WRITING_SHOW_CHANGES)
        set(v) = put(Keys.WRITING_SHOW_CHANGES, v)

    /** "Try again button" ([Keys.WRITING_TRY_AGAIN]). */
    var writingTryAgain: Boolean
        get() = prefs.getBoolean(Keys.WRITING_TRY_AGAIN, Defaults.WRITING_TRY_AGAIN)
        set(v) = put(Keys.WRITING_TRY_AGAIN, v)

    /** "Show it before the download" ([Keys.WRITING_BUTTON_BEFORE_DOWNLOAD]). */
    var writingButtonBeforeDownload: Boolean
        get() = prefs.getBoolean(Keys.WRITING_BUTTON_BEFORE_DOWNLOAD, Defaults.WRITING_BUTTON_BEFORE_DOWNLOAD)
        set(v) = put(Keys.WRITING_BUTTON_BEFORE_DOWNLOAD, v)

    /** "Check suggestions" ([Keys.WRITING_CHECK_SUGGESTIONS]). */
    var writingCheckSuggestions: Boolean
        get() = prefs.getBoolean(Keys.WRITING_CHECK_SUGGESTIONS, Defaults.WRITING_CHECK_SUGGESTIONS)
        set(v) = put(Keys.WRITING_CHECK_SUGGESTIONS, v)

    /** "First when text is selected" ([Keys.WRITING_SELECTION_FIRST]). */
    var writingSelectionFirst: Boolean
        get() = prefs.getBoolean(Keys.WRITING_SELECTION_FIRST, Defaults.WRITING_SELECTION_FIRST)
        set(v) = put(Keys.WRITING_SELECTION_FIRST, v)
    /** "App language" ([Keys.UI_LANGUAGE]): "", "en" or a translation's id; set it with `UiPacks.choose`, which also tells Android. */
    var uiLanguage: String
        get() = prefs.getString(Keys.UI_LANGUAGE, Defaults.UI_LANGUAGE) ?: Defaults.UI_LANGUAGE
        set(v) = put(Keys.UI_LANGUAGE, v)

    /** "Suggest Kaon in the phone's language" ([Keys.UI_LANGUAGE_OFFER]). */
    var uiLanguageOffer: Boolean
        get() = prefs.getBoolean(Keys.UI_LANGUAGE_OFFER, Defaults.UI_LANGUAGE_OFFER)
        set(v) = put(Keys.UI_LANGUAGE_OFFER, v)

    /**
     * Brings what an older version stored up to date, once (the keyboard and the settings call it when they start; the
     * version done is kept under [PREFS_VERSION], which is not a setting).
     *
     * Version 1: the toolbar got more buttons. A user who ever set the toolbar switch (on, or on and then off again) keeps
     * exactly the two buttons it had (Emoji, then Settings), now or whenever the toolbar is switched back on; a new user
     * gets the new default ones.
     */
    fun migrate() {
        val done = prefs.getInt(PREFS_VERSION, 0)
        if (done >= CURRENT_PREFS_VERSION) return
        val editor = prefs.edit()
        if (done < 1 && prefs.contains(Keys.TOOLBAR_BUTTON) && !prefs.contains(Keys.TOOLBAR_ITEMS)) {
            editor.putString(Keys.TOOLBAR_ITEMS, ToolbarChoice.format(ToolbarChoice.CLASSIC))
        }
        editor.putInt(PREFS_VERSION, CURRENT_PREFS_VERSION)
        editor.apply()
    }

    /**
     * Restores every setting to its default. Every stored key is removed one by one instead of calling
     * [SharedPreferences.Editor.clear]: `clear()` only notifies change listeners from Android 11, while removed keys are
     * reported to the listeners of every [KaonPrefs] instance (the keyboard service and the settings each have their own)
     * on every Android version.
     *
     * [PREFS_VERSION] is kept: the settings left are this version's defaults, so nothing is left to bring up to date (a
     * toolbar switched on after a reset gets the new default buttons, also after the keyboard restarts).
     */
    fun resetAll() {
        val editor = prefs.edit()
        for (key in prefs.all.keys.toList()) if (key != PREFS_VERSION) editor.remove(key)
        editor.putInt(PREFS_VERSION, CURRENT_PREFS_VERSION)
        editor.apply()
    }

    private fun put(key: String, v: Boolean) = prefs.edit().putBoolean(key, v).apply()
    private fun put(key: String, v: Int) = prefs.edit().putInt(key, v).apply()
    private fun put(key: String, v: String) = prefs.edit().putString(key, v).apply()

    companion object {
        const val FILE_NAME = "kaon_prefs"

        /** Int. The last [migrate] step done on these settings (not a setting: not in [Keys.ALL], never shown or exported). */
        const val PREFS_VERSION = "prefs_version"
        const val CURRENT_PREFS_VERSION = 1
        const val MIN_KEY_HEIGHT = 60
        const val MAX_KEY_HEIGHT = 150
        const val MIN_PHOTO_DIM = 20
        const val MAX_PHOTO_DIM = 80
        const val MIN_LABEL_SIZE = io.github.namanwtf.kaon.keyboard.LabelSize.MIN
        const val MAX_LABEL_SIZE = io.github.namanwtf.kaon.keyboard.LabelSize.MAX

        /**
         * The settings of the app (credential-encrypted storage: only after the first unlock, see
         * [io.github.namanwtf.kaon.directboot.AppStorage]). The copy kept for before the unlock follows them from now on.
         */
        fun from(context: Context): KaonPrefs {
            val file = io.github.namanwtf.kaon.directboot.AppStorage.prefs(context, FILE_NAME)
            io.github.namanwtf.kaon.directboot.BeforeUnlock.follow(context, file)
            return KaonPrefs(file)
        }
    }
}
