# Gestures on the keyboard

The keyboard's gestures run on the `:gestures` classifier. `KeyboardGestureInterpreter` feeds it the touches of the keyboard
view and turns its decisions into `GestureHost` calls; the input service forwards those to `InputLogic`.

## What each gesture does

| Gesture | Where | Result |
|---|---|---|
| Flick up | a letter key | inserts the word shown on that key (plus the usual trailing space handling); undo restores what was there. The word of the key the touch STARTED on is inserted, even if the thumb drifts sideways onto the next key. While the finger is still down the word rises above the key (the cue); sliding back down takes it back. Decided at the lift, so a recoil of the thumb as it leaves the glass does not cancel it |
| Long flick up (0.1.7) | a letter key | the same word, for a thumb flick toward the suggestion bar that is longer or slower than the flick above: from any row, past the top of the keyboard into the bar or beyond, up to 800 ms, with a natural thumb arc. Also with swipe typing on; a stroke that bends or turns back is still a swipe word (see "Long flick up") |
| Slide left | the delete key (0.1.7) | selects the words before the caret, the first one 0.65 of a step past the slop and one more per step to the left after that; a step is one key crossed (keys counted centre to centre), clamped to 30-64 dp and then scaled by the gesture sensitivity (see "Slide left from backspace"), so the selection shows what will go; sliding back gives words back, back at the start nothing is selected; the lift deletes the selection in one step, and the swipe right / Undo chip can bring it back (fields that learn only). A light haptic tick per word. In a password field it goes by character, one per half key. With text already selected, the delete key does what it always did (see "Slide left from backspace") |
| Swipe left | anywhere on the letter area (fast, short, straight) | deletes the previous word (`DeleteWordLogic`); the word is remembered so it can be undone. With text selected nothing happens (a gesture never deletes a selection). **Off by default**: with swipe typing off, a glide from a letter is the first thing people try and must not delete text |
| Swipe right | same | undoes that word deletion (on by default, but it only acts while swipe left is on and a deleted word is waiting; with nothing to undo the slide is an ordinary slide and the key under the finger types) |
| Swipe down | a key | inserts the key's digit or symbol (the digit hint, else the matching key of the first symbols page); on the layer key it switches layer (`ActionPolicy`). The top row types its digits whether or not they are drawn on the keys (`top_row_number_hints`, below) |
| Drag | space bar, from half a key height | trackpad: moves the caret by characters, and by lines on larger vertical moves (multi-line fields only); a haptic tick per step. In right-to-left languages the caret follows the finger on the screen |
| (trackpad details) | | the caret is read from the field before the first step (Android 12+), so a keyboard that was hidden and shown again, or a fold or rotation, never moves it from an old position; the text around the caret is read once per drag and the suggestion strip and capitalisation are refreshed when the drag ends (known limit: the text read for a drag is trusted for 1.5 s between steps, so an app that rewrites text around the caret mid-drag without moving it is not noticed until the next step reads again) |
| Drag, then a second finger (0.1.17) | space bar drag under way, a second finger down anywhere on the keys | the drag selects: from the caret where the second finger landed, the steps move one end of a selection (characters, and lines in multi-line fields, as the caret moved). The second finger types nothing and can lift again; the drag selects until its own finger lifts, and the selection stays. One light tick when selecting starts. Only a drag that is clearly one: it has lasted 250 ms or moved the caret 6 steps when the second finger lands; before that (a space press rolling into the next letter in fast two-thumb typing) the second finger types its key exactly as in 0.1.13. Not in the emoji search (no text to select: the finger types into the search). A word typed over the selection is one Undo step that puts the selected text back (a selection the app made instead can only have the new word taken away, see SETTINGS.md). Its own switch, on by default; off, the second finger types its key as in 0.1.13 |
| Shift held, then drag (0.1.17) | a finger holding shift, another dragging the space bar | the same selecting drag from its start. Shift held and a tap on the space bar still types a space; shift goes back to what it was when it is released, as for any key typed while it is held |
| Hold, then drag | a letter or symbol key without a long-press popup (not shift, enter, the layer key, delete or the globe). Since 0.1.7 the comma always has its long-press popup while the comma settings are on or the globe is hidden (the gear, or the keyboard picker), so holding the comma opens that popup and is no longer a hold-to-move key; hold a key without a popup instead (for example a letter without accented forms). With the comma settings off and the globe shown (two layouts, or the one-layout globe switch on), the comma has no popup and is a hold-to-move key again, as in 0.1.6. The setting's own text says so | the same trackpad (off by default; needs the space-bar trackpad switch too) |

If a flick has no meaning (no word on the key, no symbol, switch off) the key the finger went down on is typed, so no
keystroke is swallowed.

## Switches (KaonPrefs)

| Key | Default | Meaning |
|---|---|---|
| `swipe_typing` | **off** (0.1.2) | glide across the letters to type a word. Off by default in 0.1.2: a crash on one phone could not be reproduced and the swipe model's native code is the main suspect, so it is opt-in until confirmed on real hardware. Switch it on at the top of the Gestures and swipe screen |
| `swipe_preview` | on | "Show the word as you swipe": while a swipe is drawn, the word it would type floats above the finger (in the colours of the key previews). The stroke so far is decoded on the swipe thread at most every 90 ms and never twice at once; nothing runs between swipes. Off: no word above the finger, nothing decoded before the lift, as in 0.1.13. In the swipe typing card, dimmed while swipe typing is off |
| `swipe_context` | on | "Pick swiped words by the sentence": when a stroke fits two words about as well ("were" / "we're", "its" / "it's", "to" / "too"), the word before it decides, from the same word pairs the bar uses between words (the dictionary's and the user's own learned pairs). A small, capped bonus that grows with how often the word follows the previous one, added to the decoder's best 12 words (`SwipeContextPrior`, swipe/docs/swipe-accuracy.md), so of two words after the same word the one written more often there never ends up behind the other. Not used in incognito, in fields that ask for no personalised learning and in fields without suggestions. (Separately, with or without this setting, a swiped word replaced from the bar takes back exactly what learning it changed, its use and its word pair: a fix.) Off: the shape and how common a word is decide alone, as before |
| `swipe_model_context` | on (after 0.1.36) | "Read the words before with Better suggestions": with the optional "Better suggestions" next-word model of the language (Settings, Typing, docs/PREDICTION_PACKS.md) the sentence context reads the two words before a swipe, not only the last one: each of the decoder's best 12 words gets 0.3 · ln(P / P(word after an unknown word)), at most +1.0 and at least −0.5, where P = 0.8 · P(model) + 0.2 · P(built-in pair), the bar's own mix (`SwipeModelPrior`, `KdlmSwipeModel`). A word that fits the two words before gains and one that does not loses a little, so "his head" is no longer read as "his had", nor "he fell" as "he feel". On human-like strokes over Common Voice sentences the models never saw, English top-1 goes from 90.4 to 92.1 %, Italian from 83.6 to 86.8 %, and on people's FUTO strokes whose sentences the model never saw from 90.3 to 90.6 % (all six languages and every word length in docs/BENCHMARK.md, "Swipe: the two words before"); about 0.04 ms a stroke. The model is used only if the keyboard already has it open for the bar (`PredictionPacks.modelIfOpen`): a swipe never opens, loads or downloads one. Without the download, after a word the model does not know, in languages without a model (Hinglish and the rest) and in mixes for the other language, swiped words are picked exactly as before. Off: swiped words are picked as in 0.1.36 (`SwipeContextSourceTest.offTheModelIsNeverAskedForAndThePriorIsThatOf0136`). In the swipe typing card under "Pick swiped words by the sentence", dimmed while swipe typing or that switch is off |
| `swipe_sharper` | on (after 0.1.22) | "Sharper swipe matching": two changes to how a stroke is matched, measured on swipes drawn by people (the FUTO swipe-1 data, docs/BENCHMARK.md) and on every language's synthetic strokes. A doubled letter counts once in the length the decoder rewards, as the finger draws it, so "son" is no longer read as "soon" and Hinglish "kam" no longer as "kaam" just for being one letter longer (`SwipeScoringParams.tunedV4`, `DoubledLength.KEY_VISITS`); and the sentence context (`swipe_context`) may give a likely follower up to 1.0 point instead of 0.5 (`SwipeContextPrior.Params.SHARPER`). Off: strokes are matched exactly as in 0.1.22 (`SwipeEngine.classic`, the context's cap of 0.1.16), checked by `SwipeSharperMatchingTest`. In the swipe typing card, dimmed while swipe typing is off |
| `swipe_short_words` | on (after 0.1.26) | "Better short words": a stroke shorter than 5 key widths (two-key words and most three-key ones) weighs its shape against the keys' straight path 2 instead of 3 (`ShapeRescoring.SHORT_STROKE`, `SHORT_WEIGHT`), so the encoder and the word's frequency say more there: people's short swipes overshoot the last key and round off, and on the FUTO swipe-1 strokes two-letter words such as "is", "on" and "of" are read right more often (swipe/docs/swipe-accuracy.md, "Short words (after 0.1.26)"). Off: strokes are matched exactly as in 0.1.26 (`SwipeEngine.shortWords`), checked by `SwipeShortWordsTest.offIsExactlyTheMatchingOf0126`. Independent of `swipe_sharper`. In the swipe typing card under "Sharper swipe matching", dimmed while swipe typing is off |
| `swipe_long_words` | on (after 0.1.27) | "Better long words": when the word the decoder puts first visits 7 keys or more (a doubled letter once), the encoder's part of every candidate's final score counts 1.5 times as much against the length bonus and the word's frequency (`LongWords.LONG_VISITS`, `LONG_CTC_WEIGHT`), so on the FUTO swipe-1 strokes long words, and inflections such as "complaint" / "complaints", are read right more often; short words whose keys lie far apart ("gaye", "apne") are not touched (swipe/docs/swipe-accuracy.md, "Long words (after 0.1.27)"). Off: strokes are matched exactly as in 0.1.27 (`SwipeEngine.longWords`), checked by `SwipeLongWordsTest.offIsExactlyTheMatchingOf0127`. Independent of `swipe_sharper` and `swipe_short_words`. In the swipe typing card under "Better short words", dimmed while swipe typing is off |
| `swipe_word_choice` | on (after 0.1.37) | "Sharper word choice": the decoder's best 12 words for a stroke (after the shape check and the sentence context) are put in order once more by a weighted sum of what is known of each: the parts of its score, how far the stroke starts and ends from the word's first and last keys, how the stroke's length compares with the keys' path, the time per key, and how closely the best word of the list fits the stroke (the closer, the more the shape counts again, by degrees: a stroke drawn right through "thus" is read as "thus", not "this", and one a little off the keys is judged as one on them). 16 numbers in the code (`SwipeReranker.WEIGHTS`), the same for everyone, fitted on people's FUTO validation strokes, every language's human-like tuning strokes and perfect strokes; nothing is learned or stored. A short stroke (under 5 key widths: "is", "id", "ha") and a list whose best word has an apostrophe ("I'd", "we're") keep the order of 0.1.37 (`SwipeReranker.keepsOrder`), so "I'd" is not read as "is", and words of one or two letters are read about as often as in 0.1.37. About 0.004 ms a stroke (p95 0.007 ms, desktop JVM), against 1.2 ms for the encoder. On held-out data top-1 goes up in every language whose swipes are read (people's FUTO test strokes 89.7 → 90.1 %, 90.9 → 91.2 % with "Better suggestions", the languages' human-like strokes +0.1 to +2.0 points; the Indic InScript layouts do not change; swipe/docs/swipe-accuracy.md, "A learned word choice (after 0.1.37)"; docs/BENCHMARK.md). Off: strokes are matched exactly as in 0.1.37 (`SwipeEngine.rerank`), checked by `SwipeWordChoiceTest` and the golden files. Only the encoder's sharper matching changes: the model-free fallback and the matching of 0.1.22 never. In the swipe typing card under "Better long words", dimmed while swipe typing is off |
| `swipe_learn_offset` | on (after 0.1.37) | "Learn where you swipe": each swipe kept as its word (not taken back, not replaced by a word typed in its place; picked on the strip counts) teaches how far the stroke, as a whole, lay from that word's keys (`SwipeHandOffset.measure`: the mean difference of both paths resampled at 32 points, in key widths and row pitches; more than a key teaches nothing). One running average per keyboard (layout, key arrangement, width), kept encrypted in "Learn how you type"'s file (`TouchModel`, slot `~swipe`, weight capped at 120 swipes, older keyboards fading), read back pulled towards none (10 swipes of prior) and capped at 0.4 of a key; each new stroke is moved back by it before it is decoded (a copy: what is recorded stays as drawn). Learned only where words are learned: never in password, incognito, no-learning, no-suggestion or personal-detail fields, over the lock screen or before the first unlock; nothing runs between swipes. Forgotten with *Reset how you type* and with clearing what was learned. Off: nothing is learned or read, every stroke is decoded as drawn, as in 0.1.37 (`TouchKeysSwipeOffsetTest`, `SwipeTypingControllerTest`). In the swipe typing card under "Sharper word choice", dimmed while swipe typing is off |
| `swipe_indic_keys` | on (after 0.1.39) | "Swipe through every key (Indian scripts)": on the eight InScript layouts and the Hindi one, a word is drawn through every key it is typed with, the vowel-sign (matra) keys and the virama too (किताब through क ि त ा ब), and a letter on shift or a long press is drawn through its key (भ through ब, आ through ा, ष through स; the key whose shifted or long-press letter it is; `SwipeKeyFolds`). Up to 0.1.39 a swipe there read the consonant keys only and a word with a shifted letter (और, आप, भी, था: half the words of a sentence) could not be swiped at all; now 97-100 % of the words of a sentence can. On held-out sentences top-1 goes from 7-25 % (0.1.39, the stroke through its own keys) to 51-84 % (Hindi 24 → 83 %, Tamil 7 → 51 %, Malayalam 9 → 57 %) (swipe/docs/swipe-accuracy.md, "Swipe on the Indian-script layouts (after 0.1.39)"; docs/BENCHMARK.md). Words that differ only by a letter that shares a key (फ़ोन / फोन, a nukta; ब / भ) have the same stroke and are told apart by frequency and the sentence; a two-key word drawn between neighbouring keys (पर, कर) is a tap there as everywhere else. No other layout changes (the Latin-letters layouts and every other script load exactly as before), nothing is learned or stored, and the decoder is the same. Off: a swipe on InScript reads the consonant keys only, exactly as in 0.1.39 (`SwipeIndicKeysTest`). In the swipe typing card under "Learn where you swipe", dimmed while swipe typing is off |
| `swipe_elisions` | on (after 0.1.39) | "Elided words in one swipe": on a French, Italian or Catalan layout a word glued to the word before it by an apostrophe ("l'homme", "c'est", "qu'il", "j'ai", "dell'arte", "l'any") is swiped in one stroke through all its letters. The keyboard's dictionaries are counted from text that splits these words in two, so until 0.1.39 such a stroke could only give a wrong word (7 % of French swipes, 1.5 % of Italian). The swipe words of those languages get the glued forms, made when the words are read (`SwipeElisions.words`, `ElidedSwipeWordSource`) from lists counted in Common Voice text (`SwipeElisionData`, written by `tools/dicts/swipe_elisions.py`): a head before a noun ("l'", "d'", "dell'") with any word of frequency 90 or more that starts with a vowel or an h but the frequent words that almost never follow it, the other heads ("c'", "j'", "qu'", "s'", "un'") with the words seen after them; each glued form a little less common than its word, by how often that word is elided, and after a word on the same keys ("la" before "l'a") unless the text holds the glued form more often ("c'est" before "cest"). Heads that are hardly ever words alone ("qu", "jusqu", "aujourd", Italian "dell", "quest") are no longer swiped on their own, so "qui" is no longer read as "qu". The sentence context reads a glued word by the word after its apostrophe ("de l'homme" as "de homme", and after "l'homme" the followers of "homme"), and a word swiped right after a typed "l'" or "qu'" joins it with no space (`InputLogic.typedElisionHead`). Held-out French top-1 79.2 → 84.8 % (87.4 % with "Better suggestions"), Italian 84.9 → 86.1 %, Catalan 81.7 → 84.6 %; every other language is unchanged (docs/BENCHMARK.md, "Swipe: elided words in one stroke"; swipe/docs/swipe-accuracy.md). About 0.04 ms more a stroke on those layouts, and about 1.2 MiB more memory while one of them is the swipe language, for the larger word tree. Off: swipe words, context and text exactly as in 0.1.39 (`SwipeElisionsAppTest`, `InputLogicSwipeTest`). In the swipe typing card under "Learn where you swipe", dimmed while swipe typing is off |
| `swipe_record` | **off** (after 0.1.33) | "Record my swipes to improve swipe typing" (stays on this phone): each swipe's stroke, the letter keys it was drawn on and the word finally kept are written to the app's private storage, capped, never in a private field; Share and Delete under the switch. See [Recorded swipes](#recorded-swipes). Off: nothing is held or written (`SwipeRecordingTest`). In the swipe typing card under "Better long words", dimmed while swipe typing is off |
| `fix_apostrophes_swipe` | on (after 0.1.25) | "Also for swiped words" (Settings, Typing, under "Fix missing apostrophes", dimmed while that switch or swipe typing is off): a swiped "im", "dont", "thats" goes in as "I'm", "don't", "that's" with the word as swiped next on the strip (a tap keeps it, and that fix is not made again); a swiped "its", "were", "well" stays, with the contraction next on the strip. English, Hinglish and their mix only, by the rules of typed words (docs/AUTOCORRECT.md, "Swiped words"). Backspace right after still takes the whole word back. Off: the swipe's word goes in as in 0.1.25 |
| `its_by_sentence` | on (after 0.1.28) | "Pick its or it's by the sentence" (Settings, Typing, under "Also for swiped words"): on an English layout, a swiped "it's" goes in as "its" right after a word that takes a noun (a preposition such as "of", "for", "with", or a word the dictionary's word pairs show taking a noun and never a sentence part, such as "changed", "opened"), with "it's" next on the strip; at the start of a sentence, after a comma, after "on", "in" and the other prepositions chat uses in phrasal verbs ("come on it's"), after a conjunction or a chat word ("No it's not") and elsewhere nothing changes, nor where the user's own pairs clearly hold "it's" after that word (docs/AUTOCORRECT.md). Off: the swipe's words go in as in 0.1.28 |
| `gesture_flick_up` | on | flick up inserts the predicted word |
| `gesture_flick_up_hints` | on | draw that word as a small hint on the key |
| `gesture_flick_fill_every_key` | off | "Fill every key with a word": on puts a word on every letter key as 0.1.6 did (plain frequency where nothing else speaks); off shows a word only where the sentence so far supports it (word pairs, sentence starters, your own pairs, the typed letters), so keys without a likely word stay empty and a flick there types the letter (`PredictionEngine.flickWords`, measured by `FlickEvaluationTest`). Languages without word pairs (Malay, Filipino; with `next_word_language_data` off, every language but English and Hinglish) show their most frequent function words with nothing typed. While a word is typed only its likely completions get a key (about 2 keys; at least 4 % likely with 1 letter typed, 3 % with more), measured by typing held-out text letter by letter (`FlickReplayTest`, tables in `tools/dicts/README.md`). Sexual, identity and web-spam words are never offered with nothing typed (`tools/dicts/curated/never_unprompted.txt`) |
| `next_word_language_data` | on (after 0.1.15) | "Next-word suggestions from the new language data" (Settings, Typing; it also covers the suggestion bar, see docs/SETTINGS.md): with nothing typed, the languages that got a next-word table after 0.1.15 (all but English, Hinglish, Malay, Filipino) put the followers of the previous word, or the sentence starters, on their keys (a follower only if the table gives it at least 2 % of what follows that word, `PredictionConfig.flickMinTablePair`), and every key the table leaves empty gets the language's most frequent word of that letter as 0.1.15 did, so after a word the table does not know the keys are not empty (`PredictionEngine.flickWords` with `topUp`, `FlickFollowPreviousTest`). Off: those languages ignore the table for flick-up words and fill the keys exactly as in 0.1.15 (`dictionaryPairs = false`). English and Hinglish keep their 0.1.15 rule either way (`KdicDictionaries.PAIRS_IN_0_1_15`): their keys without a likely word stay empty, a choice measured by `FlickEvaluationTest`; off, Hinglish reads its pairs of 0.1.16 (`KdicDictionaries.olderPairs`). Off also keeps those languages' dictionary pairs out of `swipe_context` (the user's own pairs still count; `SwipeContextSource`, `SwipeContextSourceTest`) |
| `gesture_swipe_left_delete` | **off** | swipe left deletes the previous word (opt-in). Only a value the user explicitly toggled is kept across versions; a default the user never changed follows the new default (swipe left to delete off, swipe right to undo on, haptic strength = system) |
| `gesture_backspace_slide` | on (0.1.7) | slide left from the delete key to select words and delete them on the lift. New and additive: sliding from delete did nothing before, and a tap or a hold of delete is unchanged. Off: the delete key behaves exactly as in 0.1.6 |
| `gesture_swipe_down_symbols` | on | swipe down inserts symbol / switches layer |
| `top_row_number_hints` | **off** (after 0.1.24) | "Show numbers on the top row" (Settings, Typing, under Number row): draw the small digit in the corner of the keys that carry one, which is the digit a swipe down (and the end of the long-press popup) types. On every letters layout that is the top row, 1 to 0 (QWERTY, AZERTY, QWERTZ and the other Latin layouts, Hinglish, Hindi (Latin → देवनागरी), Dvorak with its `'` `,` `.` keys, Cyrillic, Greek; Hebrew puts its 0 on the second row; Arabic and InScript have no corner digits, their long press offers the script's own digits). Off: the digits are not drawn and nothing else changes: the digit stays on the key (`KeyDef.hint`), so a swipe down and a long press type it, the letters keep their places (on a key so short that the digit used to push the letter down, the letter sits where the other rows' letters sit) and the flick words keep theirs. On: drawn exactly as in 0.1.24. With the number row on there are no corner digits (`LayoutTransforms.withNumberRow` removes them), so the switch is dimmed then. The number pages, the phone pad and the number row always show their digits. `KeyboardView.digitHintsVisible`, tested by `TopRowDigitHintsTest` |
| `gesture_trackpad` | on | space bar drag moves the caret |
| `gesture_trackpad_long_press` | off | hold a key, then drag, moves the caret (can clash with long-press habits) |
| `gesture_trackpad_select` | on (0.1.17) | a second finger during a space-bar drag, or shift held as it starts, makes the drag select text. Needs `gesture_trackpad`. Off: a second finger types its key, exactly as in 0.1.13 |
| `gesture_sensitivity` | `normal` | `light` / `normal` / `firm`: how much movement gestures need before they start (x1.25 / x1 / x0.8 of the distances, the steps of the slide from backspace included; the trackpad's speed and the safety rules are not scaled). Normal keeps the earlier distances, straightness and path for flick up (and everything else as before); flick up adds only the decision at the lift, a recoil latch, a 480 ms route for long strokes and 700 ms to lift. Flick up has its own profile per choice (see "Flick up rules") |
| `gesture_delete_run` | **off** | several quick swipes left in a row delete 1, then 2 (from the 4th), then 3 words (from the 8th); a pause of 0.7 s, or a swipe that deleted nothing, starts over. Needs swipe left |
| `big_screen_width` | `comfortable` | keyboard width on big screens (Full is the old edge-to-edge keyboard), see docs/BIG_SCREENS.md |
| `split_keyboard` | `auto` | split keyboard: `auto` (the unfolded inner screen and big screens held sideways), `big_screens` (every big screen), `off` (the whole keyboard, as before), see docs/BIG_SCREENS.md |
| `split_repeat_middle` | on | the keys the middle of a row cuts in two (G and V on QWERTY) are on both halves of a split keyboard |
| `faster_backspace` | off | the held delete key starts a little sooner and eases up to speed (see "Held delete key"). Off: the timing every earlier version had |
| `space_bar_full_name` | off | the space bar shows the layout's whole name ("English (QWERTY)") as it always did, instead of the language ("English"). Sits with the other appearance switches |
| `gesture_swipe_right_undo` | on | swipe right undoes the last word deletion; only acts while `gesture_swipe_left_delete` is on, so with the default settings a slide to the right is just typing |

All of these are on the Gestures screen of the settings (the hints, swipe-right and hold-to-move switches sit inside the card
of the gesture they belong to and are dimmed while that gesture is off; hold-to-move follows the space-bar trackpad switch; the
backspace slide is a plain switch below the trackpad card). The first-run "all gestures" switch sets flick up, swipe down and the trackpad only; it never changes
swipe left (deleting words stays an explicit choice).

Haptic ticks follow the existing haptics settings (in-app switch and the system's touch feedback).

## Flick up rules

Flick up inserts text, so it is decided at the lift (the finger can still slide back) and has these rules at Normal sensitivity
(`GestureSettings`). The distance, straightness and path are the same as before, so a deliberate flick that worked before still
works. What is new: the decision is taken at the lift, a recoil latch (a flick that was clear stays a flick if the thumb eases
back as it leaves), a 480 ms route for long strokes, 700 ms to lift, and the cue.

| Rule | Normal |
|---|---|
| distance | at least 0.6 key heights and 24 dp |
| speed | that distance within 250 ms of touch-down, or, when the stroke is clearly long (1.3 key heights and 56 dp), within 480 ms |
| angle | at most about 35 degrees off the vertical (sideways travel at most 0.70 of the upward travel) |
| straightness | displacement / path length at least 0.75 |
| path | at most 2.0 key heights |
| time | at most 700 ms from touch to lift (time to rest on the cue) |
| recoil | a stroke that was clearly a flick at some point is judged on that, so a thumb that eases back a few percent as it leaves the glass (3 to 10 % of the stroke) still flicks. Only a slide back to about the start (less than 0.8 of the farthest point, or no longer above where it started) cancels it |
| at the lift | the stroke must also still be inside the limits: its farthest point at most the path limit (so a drag on to 3 key heights is not a flick) and its sideways distance at most 0.70 of its largest upward travel (so a quick up followed by a long sideways drift is not a flick) |

Light is more sensitive than Normal (0.48 key heights and 19 dp, straightness 0.70, path 2.2, distances x1.25 shorter for the
other gestures) and Firm is the careful rule set (0.85 key heights and 36 dp, straightness 0.85, path 1.7). Flick up on a key
that is not a letter (symbol, layer) is still committed as soon as it is clear, as before.

There is no separate "older, more sensitive flick up" switch any more: Normal is that behaviour.

## Swipe down: the motion

Swipe down (type the key's number or symbol) works in every setup: swipe typing on or off, flick up on or off, every
sensitivity, every row, and with the number hints on the keys hidden (it does not read the drawing; a key without a hint
takes the character at the same place of the symbols page). What makes it feel unreliable is the motion, which is a flick
and not a slide.

The distances are in key heights, and a key height here is the height of the key itself as drawn (the key's rectangle,
`KeyTouch.bounds`, without the gap between rows; `GestureClassifier`: `0.6 x key height / sensitivity`, never below 1.5 x the
tap slop of 0.3 key heights, nor below 24 dp / sensitivity). It grows with *Key height*. Measured on a phone
(`SwipeDownMotionTest`, 411 dp wide at 420 dpi, keys about 47 dp high):

| | Normal (shipped) | Light | Firm |
|---|---|---|---|
| distance down | at least 0.6 of the key height (28 dp, about 4.5 mm); two thirds of a key is sure | 0.48 of the key height by the rule; on the test phone half a key was not yet enough, 0.6 was | 0.75 of the key height (35 dp); 0.7 is a tap, a whole key is sure |
| speed | that distance within 250 ms of touching the key | same | same |
| lift | within 500 ms of touching | same | same |
| direction | straight down, at most about 33 degrees off the vertical, straightness at least 0.75 | same | same |
| end | not slid back: the lift at least 80 % of the farthest point | same | same |

So: put the finger on the key and flick it down quickly, about two thirds of a key at Normal. Half a key or less is a tap and
types the letter; a slide that takes 400 ms types the letter (or, with swipe typing on, the key it ends on). The Gestures page
says this under *Swipe down for symbols*, for all three sensitivities.

## Long flick up (0.1.7)

The owner, on a real phone with swipe typing on: a flick up toward the bar typed a swipe word or a letter instead of the word on
the key. Cause: a real thumb flick toward the bar (often from the middle or bottom row, often past the top of the keyboard,
slowing at the end, with a slight arc) is longer and slower than the rules above. `GestureClassifier` rule 3 then declared it a
swipe-typing stroke while the finger was still moving (path at least 2.7 key widths, or a slow slide off the key after 250 ms),
and at the lift the flick rules rejected it (path over 2 key heights, more than 700 ms). The view was never the problem: it
keeps getting the moves of a pointer that went down inside it, also above the window, and the lift there counts.

A second rule, next to the one above, accepts such a stroke from a letter. It must, at Normal:

| Rule | Normal | Why |
|---|---|---|
| start | the usual flick-up start: the minimum distance within 250 ms, or 1.3 key heights (56 dp) within 480 ms | a deliberate flick starts fast; a slow drag up through the keys does not |
| distance | at least 1.3 key heights (and 56 dp) up | shorter strokes are the ordinary flick |
| length | none: into the bar or beyond | the thumb does not stop at the top of the keys |
| angle | sideways at most 0.70 of the upward travel (about 35 degrees) | the same as the ordinary flick up; a 30 degree drift passes |
| straightness | distance of the highest point / path up to it at least 0.85 | jitter costs about 2 %, a thumb arc 2 to 9 % |
| bend | no point up to the highest one more than 15 % of the chord away from the straight line from the start to that point | a thumb arc bows the stroke 2 to 9 % of its length; a word that turns half a key aside after two rows bows 17 % or more |
| tail | what the finger does after its highest point is ignored by the two rules above while it is at most 20 % of the path up to there (then the whole stroke is judged as before) | a thumb hooks a few dp sideways or down as it leaves the glass; a 0.5 key height hook at the end of a 3 key height flick still flicks |
| with swipe typing on | the stroke ends at least 0.3 key heights above the top letter row, or has gone at least 2.5 key heights up | a two-letter swipe word that is a straight vertical line (no, by, mi, mo, ny) ends on a letter and is shorter than 2.5 key heights, so it stays a word; a flick toward the bar leaves the letters. The ordinary short flick is unchanged |
| no return | the finger still at least 0.8 of its farthest distance from the start, and above it | sliding back cancels, as for the ordinary flick |
| time | at most 800 ms from touch to lift | a slow thumb flick toward the bar takes 400 to 650 ms; much longer is a drag |

Light allows 900 ms, straightness 0.80 and bow 18 %; Firm 700 ms, 0.90 and 12 % (both keep the ordinary flick rules of
their level). While a stroke from a letter goes up like this, swipe typing does not claim it; as soon as it bends, comes back,
turns sideways, started too slowly or has lasted too long, rule 3 applies again with the whole stroke. Nothing is lost by
waiting: the view hands every sample to the swipe engine from touch-down and the engine decodes only at the lift, so a stroke
that bends late is decoded from all its points. While the long flick is on offer the cue above the finger shows the word and
the swipe trail is hidden (`KeyboardView.trailVisible`); at the lift the swipe stroke is dropped, never decoded. A stroke that
swipe typing would have claimed and that was held back only for a possible long flick is handed to swipe typing at the lift
when it turns out not to be one, so a swipe word is never lost to the wait.

A long flick on a key with no word that ends in the bar (clearly above the letters) types nothing with swipe typing on: it
was meant for a word, and it is never decoded as a swiped word ("kit" from k toward the bar). A long one that stays on the
letters (2.5 key heights up, from low on b to high on y) may be a straight swiped word ("by") and goes to the swipe decoder as
before; with swipe typing off a long stroke does what it did before 0.1.7 (the key under the finger, or nothing). Only the ordinary short flick types the key. A press that was held only because it might become a
long flick, and that then is none (too slow, it came back), ends as the same press did in 0.1.6: the key under the finger
types (`UpResult.FOLLOW_FINGER`).

Swipe words that start upward: of the 10000 most frequent English words, swiped three ways on four key sizes, 0.30 % (outer
screen) became a flick up before and 0.30 % after (weighted by frequency 1.47 % and 1.47 %); inner screen Comfortable 0.27 % to
0.28 % (0.68 % and 0.68 %); inner screen full width 0.17 % and 0.17 % (0.39 % to 0.40 %); the benchmark keyboard 0.35 % and
0.35 % (0.89 % and 0.89 %). No word of three letters or more is newly taken. The swipe decoder's accuracy over 3000
frequency-weighted words, after the flick takes what it takes, is 92.87 % before and after. `GestureAccuracyTest` keeps swipe
recall at 97 % or more and pins the share of swipe strokes that become a flick up at 4 of 300 (2 in 0.1.6). `SwipeWordsVsFlickUpTest` (in `:swipe`, writes `swipe/build/reports/swipe-vs-flick.md`) measures it;
`LongFlickUpTest` (in `:gestures`) has the traces (fast short flick, long flick from the bottom row into the bar, from the
middle row out of the window, slow 600 ms flick, thumb arcs, 30 degree drift, slow drags and late lifts, words that start
upward such as quiet, type, were, you, ok, hi, with swipe typing on and off, at the outer screen and the unfolded Comfortable
frame); `LongFlickUpViewTest` runs them through the view.
`FlickUpIntentTest`, `FlickUpThumbTest` (a table of synthetic thumb traces on 28 dp keys, the cover screen and the unfolded
screen in both widths: fast short flick, slow long flick, 0.6 to 0.9 key heights, recoil of 3 to 10 %, sideways drift, tap with
wobble, slow drag through the strip row, diagonal; each row shows Light, Normal and Firm next to what the previous version
accepted, and Normal accepts what that version accepted except the strokes that qualified and then went on as a long drag or a sideways drift, which are must-not-flick rows; the result is written to
`gestures/build/reports/flick-up-thumb-table.txt`) and a 16000-stroke population test check them.

What you see is what you get: a flick inserts the word the strip offers for the key the touch started on, and while the finger
is down the cue shows that same word. If a different, older word is still drawn on the key at half strength or more (the
first 45 ms or so of its 90 ms fade-out after the text changed), the flick types the key instead of a word that is not the one on
screen. A word that is not drawn yet is inserted at once, as it always was. Shift is applied the same way to what is drawn and
what is inserted (first letter capital with one-shot shift, all capitals with caps lock). A word too long for its key is shown
cut with an ellipsis; the whole word is inserted. `FlickWordAndCueTest` covers layer switch, shift, loading finishing, a letter
typed between display and flick, and hints off.

The cue follows the keyboard: when the predicted words change under the finger it shows the new word (or goes if the key has
none), it goes when the stroke has taken longer than the flick allows (700 ms; 800 ms only while the stroke can still be a long
flick up, at Normal) or when a second finger lands (the flick that was
already clear is committed first, the second finger then types its key). If the key is too short to draw the word on it, the cue
above the finger still shows it.

## The space bar

A tap types a space and a slow drag is the trackpad, exactly as in every earlier version (there is no swipe along the space bar
to change language; the globe key does that: with several enabled layouts it cycles them and a long press opens the system
keyboard picker). With one enabled layout there is no globe key and the space bar has no label, as on other keyboards; holding
the comma then offers "Choose keyboard" (the system picker; slide onto it, as letting go without moving types a comma), so
other keyboards can always be reached from the keys, whether or not the comma's settings gear is switched on. The symbols
pages lose their globe too, and their comma offers the same "Choose keyboard" (its only popup entry after the comma itself);
the number and phone pads never had a globe and are unchanged. In Appearance, "Full name on the space bar" is greyed out then
(there is no name to make longer) and says where the name can be switched on. The
setting "Globe key and language name with one layout" brings the globe back; it then passes on to the next system keyboard
(`switchToNextInputMethod`, the picker as the fallback), as in 0.1.6. With two or more layouts the bar's label is the language name ("English") centred on one line, cut with an ellipsis
when it does not fit; only when two layouts of the same language are enabled is the layout added in a calmer colour ("English
· QWERTY"). The setting "Full name on the space bar" brings back the old whole-layout-name label. TalkBack reads "Space,
English, QWERTY layout". `SpaceBarTextTest`, `SpaceBarViewTest` and `ExistingBehaviourKeptTest` cover it.

## Held delete key

The first repeat comes 400 ms after touch, then one delete every 70 ms for 12 deletes, then one every 35 ms: the timing of every
earlier version. With "Faster held backspace" on (`faster_backspace`, off by default) the first repeat comes at 350 ms, then one
every 85 ms for 6 deletes, easing linearly to 35 ms over the next 20 deletes (about 2 s after touch), never faster.
(`BackspaceRepeat`, `BackspaceRepeatTest`.)

## Backspace after a swiped pair word put back

When *Let the next word fix a swiped pair* put a swiped word back ("think I'll of" became "think ill of"), the first tap of
backspace right after puts the contraction back ("think I'll of "). If the word after was swiped too ("do you think hell
exists "), that first backspace takes that swipe back as usual and puts the contraction back with it ("do you think he'll "),
and the next backspace deletes one letter, as after any swipe taken back. The chance ends with anything else: Enter or Send
(as it ends the undo of a fix), a new word started or finished, the delete-word gesture or the backspace slide, an undone word
deletion, the cursor moving, a paste, an emoji, dictation or another language. Then backspace deletes one character
(`WordAfterOffGoldenTest`).

## Slide left from backspace

On by default (`gesture_backspace_slide`, 0.1.7). The finger goes down on delete: as always, that deletes one character at
once and starts the hold repeat timer (400 ms, or 350 ms with faster backspace). The touch-down deletes exactly as in 0.1.6
and asks the field nothing more before it (the slide only notes, from the keyboard's memory, what that delete removed). Once
the finger has moved left past the slop (0.3 key heights, at least 3 dp and the system touch slop) the pointer is claimed and
the repeat never starts. Once the hold repeat has fired, no slide starts any more: the touch stays the held delete key of
0.1.6 to the end, so nothing the repeat erased can come back. Then:

- the first word before the caret is selected 0.65 of a step past the slop (a tap that drifts a little selects nothing),
  and one more for every further step. Distances are counted in keys crossed: the distance from the centre of one letter key
  to the centre of the next (the key and the gap: 40.5 dp on a foldable's outer screen, 59.5 dp unfolded at the comfortable
  width, 83.5 dp edge to edge, 90 dp on a phone turned sideways). A step is one key crossed, never less than 30 dp, at Normal
  gesture sensitivity, and never more than 64 dp, so wide keys need no long slide; then Light divides it by 1.25 and Firm
  by 0.8, as for the other gestures (Firm reaches 80 dp on wide keys). On a symbols page (no letter keys) the letters page's distance is used. A step changes
  only once its boundary is passed by 15 % of a step, so a resting finger does not flicker. At most 64 words. Words per
  slide, by keys crossed from the middle of the delete key (`DeleteSlideStepTest`, `DeleteSlideTest`):

  | keys crossed                       | 0.5 | 1.25 | 1.5 | 2 | 2.5 | 3 | 3.5 | 4 | 5 |
  |------------------------------------|-----|------|-----|---|-----|---|-----|---|---|
  | Normal, outer and unfolded         | 0   | 1    | 1   | 1 | 2   | 2 | 3   | 3 | 4 |
  | Light, outer                       | 0   | 1    | 1   | 2 | 2   | 3 | 4   | 4 | 5 |
  | Firm, outer                        | 0   | 0    | 1   | 1 | 1   | 2 | 2   | 3 | 3 |
  | Light, unfolded                    | 0   | 1    | 1   | 2 | 2   | 3 | 4   | 4 | 6 |
  | Firm, unfolded                     | 0   | 0    | 1   | 1 | 1   | 2 | 2   | 3 | 3 |
  | edge to edge unfolded, Light       | 0   | 1    | 2   | 3 | 3   | 4 | 5   | 6 | 8 |
  | edge to edge unfolded, Normal      | 0   | 1    | 1   | 2 | 3   | 3 | 4   | 5 | 6 |
  | edge to edge unfolded, Firm        | 0   | 1    | 1   | 2 | 2   | 3 | 3   | 4 | 5 |
  | phone sideways, Light              | 0   | 2    | 2   | 3 | 4   | 5 | 6   | 6 | 8 |
  | phone sideways, Normal             | 0   | 1    | 2   | 2 | 3   | 4 | 4   | 5 | 6 |
  | phone sideways, Firm               | 0   | 1    | 1   | 2 | 2   | 3 | 3   | 4 | 5 |

  Why: in 0.1.7 a step was half a drawn key width (18 dp on the outer screen, 27 dp unfolded) and the first word came a
  whole step past the slop, so the 3 or 4 keys a thumb naturally slides selected 5 to 7 words, a whole short message
  ("hey how are you doing" was gone in a 3-key slide unfolded). Now a slide across 1.25 to 2 keys is one word, 3 keys two,
  4 keys three. Only the finger's position counts, never its speed: a fast slide whose samples jump several steps at once
  selects what the position gives, and no more.
- the word boundaries are those of delete word (`DeleteWordLogic`: trailing spaces go with the word, a punctuation run, an emoji
  or a line break is a unit of its own); in a password field one character (a whole grapheme, never half an emoji) per step,
  and the step is then half a key (at least 16 dp, capped and scaled the same way); the first character comes one whole
  step past the slop, as in 0.1.7, so a drifting tap is no more likely to select one.
- the field is read only when the first word is selected (the caret, and up to 2048 characters before it, once per slide);
  nothing read or noted is kept once the touch ends (a tap, a hold, a lift, a cancel, the field closing), in a password
  field neither.
- the delete of the touch-down is part of the slide when the keyboard knows what it removed: the last letter of the word
  being typed, a swiped word and its space, an auto-correction it reverted, a dictation. When the first word is selected
  that is put back first, as it was, and the swipe and auto-correction undo state with it; the words are then those of the
  text as it was at touch-down. If the field is no longer as that delete left it (another edit, the caret moved), the slide
  selects nothing and the tap's delete stands. A plain backspace sent to the field (the caret after text that is not being
  typed) is not read beforehand, so it stands, as a tap's: the slide works on the text as it left it (the rest of that word
  is the first unit).
- the word being typed is finished as typed (nothing corrected or learned) and is the first unit.
- sliding back right gives words back; back at the start nothing is selected. Up and down movement is ignored (no trackpad on
  delete). Only movement decides: the lift sample on its own never selects a word.
- a second finger that lands during the slide is swallowed: it types nothing and does not end the slide.
- the lift deletes the selection in one step (`commitText("")` on it), but only if the selection is still exactly the one the
  slide made and holds the same text (on Android 12 and later it is read back from the field first). Otherwise nothing is
  deleted. In fields that learn, the swipe right and the Undo chip put back exactly what the slide deleted, as for a swipe left.
- a lift with nothing selected, or a cancelled touch, puts everything back as it was at touch-down: the text, the caret, and the
  word being typed, which is composing again with its suggestions (after a plain backspace: as the tap left it).
- a dictation that finishes while the finger slides cancels the slide first (everything back as above), then the transcript is
  written at the caret: it never replaces the slide's selection, and the lift then deletes nothing.
- if the field reports a change the keyboard did not make while the slide is under way (the app edited the text or moved the
  caret), the slide is abandoned: the lift deletes nothing.
- a light haptic tick each time the selection changes, following the haptics settings.
- a field that already has a selection when the finger goes down: the delete key does what it always did.

(`DeleteSlide`, `InputLogic.armDeleteSlide` / `beginDeleteSlide` / `selectForDeleteSlide` / `endDeleteSlide`,
`TextEditor.confirmSelection`, `DeleteSlideTest`, `DeleteSlideLogicTest`, `DeleteSlideGestureTest`, `DeleteSlideStepTest`.)
Typing statistics count a swiped word or an auto-correction that the slide put back as not undone.

## Swipe-delete runs

Off by default (`gesture_delete_run`, needs swipe left). With it on, quick swipes left in a row delete 1 word, then 2 (from the
4th) and 3 (from the 8th). The run ends only when the next swipe comes more than 700 ms after the previous one, or when a swipe
deleted nothing; typing a key between two swipes inside that time does not end it. (`DeleteRun`, `DeleteRunGestureTest`.)

## Holding the press while a flick is possible

While a stroke from a key can still become a flick, the key's press is held back (not typed, no popup). For a stroke that goes
up this now lasts up to 480 ms (the flick-up long-stroke window) with the flick-up sideways tolerance of 0.70; before it was
250 ms and a sideways tolerance of 0.65; the other directions are unchanged. This applies when swipe typing is off (with it on, a letter stroke is decided
at the lift anyway). A tap or a stroke that is not going up is typed on lift as before.

## Arbitration

1. One gesture finger. A second finger going down ends the first finger's gesture only while that is still undecided
   (rolling typing stays plain typing, both keys type). A trackpad drag already under way, or a flick already decided, is
   not interrupted. The second finger is never a gesture. With `gesture_trackpad_select` on (0.1.17) a second finger that
   lands while a trackpad drag is under way types nothing and turns the drag into a selecting drag; a finger that lands on
   the space bar while the gesture finger holds shift becomes the gesture finger, and its drag (if it becomes one) selects.
   A flick, a swipe word, the backspace slide and every other gesture are untouched: only a drag already decided as the
   trackpad (or one from the space bar with shift held) can select.
2. Swipe typing beats swipe left when swipe typing is live. A stroke from a letter counts as a flick only when it is
   short (path at most two key heights), fast (distance reached within 250 ms), straight, and ends at its farthest point,
   or (flick up only, 0.1.7) when it is a long flick up (see "Long flick up"). Other longer, slower or curved strokes are
   swipe typing. For letters the decision is taken at the lift and the swipe stroke
   is cancelled when the flick wins. With swipe typing off (switch, or a field where it does not apply) a flick is
   decided as soon as its distance is reached.
3. A long press that opens a popup wins over the hold-to-trackpad. Taps are unchanged (typed on lift).
4. Once a trackpad drag or a flick claims the pointer, the view neither types the key, nor slides to a neighbour key, nor
   starts a popup or delete repeat.

## Touch handling of the view

- **A stroke the decoder does not take types.** The view starts a swipe after the finger has gone about one key height
  (at least three times the system touch slop) from where it landed. The decoder answers nothing for a path shorter than 1.2
  key widths (`SwipeEngine.isTap`), and on a wide keyboard that is further than the view's limit. The controller hands such a
  stroke back, and the view types the key under the finger (so a slide to the neighbouring key corrects the letter and a
  one-shot shift is spent on it). If the finger ends on a key with an action of its own (delete, enter, a layer key), the key
  it started on is typed instead.
- **Resting second finger.** A finger that lands while another finger's swipe is under way (it has left its first key) is
  ignored: it types nothing, and the swipe word is kept. A finger that lands before the first has left its key is rolling
  typing, as before: the swipe is dropped and both keys type on lift.
- **Lost touches.** `ACTION_DOWN` starts a new touch sequence, so any pointer still marked active from before lost its UP
  or CANCEL. Everything is reset at that point, otherwise that pointer would count as a second finger and switch swipe
  typing and the gestures off until the keyboard was hidden.
- **Back gesture.** From Android 10 the view gives the system gesture exclusion rects for a 32 dp strip at the left and right
  edges over the lowest rows (the system honours at most 200 dp of height per edge). Without them a slide that starts at
  the first or last key of a row turned into Back. Whether a given maker's system honours the rects for the keyboard window
  has not been checked on a device.
- **Swipe trail.** While a swipe is in progress a line in the accent colour follows the finger and fades out within a
  quarter of a second after the lift. It is a fixed ring of 64 points, drawn as short segments, nothing is allocated per
  point or per frame, and the animation loop stops when the tail is gone.
- **Words that arrive late.** If anything else is typed (a key, a popup choice, a flick, a delete) while a swipe word is
  still being decoded, the word is dropped: inserting it after the new text would put it in the wrong place.
- **Long press.** The timer that opens a key's popup (or the language picker) is cancelled when the finger moves away from
  where the key was pressed by more than the larger of 0.45 of the row height and twice the touch slop.
- **Small keyboards.** The flick distances never fall below 24 dp (up, down) and 36 dp (left, right), and the tap slop is
  never smaller than the system touch slop, so shrinking the keyboard to 60 % does not turn a thumb that rolls on lifting
  into a flick.
- **Haptics.** A key press plays the platform's keyboard-tap haptic by default; a vibration strength chosen in the settings
  plays Kaon's own short buzz instead. Both follow the haptics switch and the system's touch feedback setting.

## Fields and privacy

- Flick up predicts, shows and inserts nothing in password, email, URL and "no suggestions" fields, in incognito
  (the field's flag or the user's "never learn" switch) or with the suggestion strip off. Nothing from a flick is learned
  there. The check is made twice (the configuration and `InputLogic`).
- Swipe left, swipe down, the trackpad and the backspace slide work in every text field (they reveal nothing; in a password
  field the slide goes by character and nothing it deletes is kept for undo). Number and phone pads have no
  letters and no space bar, so none of them apply.
- Everything is local: no network, no storage beyond the existing learning and, only when the user turns it on, the recorded
  swipes ([Recorded swipes](#recorded-swipes)), which never include a private field.

## Recorded swipes

*Record my swipes to improve swipe typing* (`swipe_record`, **off** by default; Settings, Gestures and swipe, in the swipe
typing card) keeps people's own strokes with the word they meant, so that the decoder can be measured and tuned on real swipes
(`tools/bench/replay_swipes.py`). Nothing leaves the phone unless the user taps Share.

**What one swipe keeps.** The stroke's points (x and y in pixels from the top left of the box of the letter keys, to a tenth
of a pixel, and milliseconds from the first point), the letter keys (letters, centres in that box from 0 to 1, the box's size
and a key's width), the layout id (`en_qwerty`), the dictionary language (`en`), the first three words the decoder offered,
and the word the user kept. Never the text around the word, the app, the time of day or anything else.

**The word kept** (`SwipeRecorder`, told by `InputLogic` through `SwipeOutcomes`):

- the swiped word stays (the next word starts, Enter or Send, the field is left): that word, or the word picked on the strip in its place, or
  the word *Let the next word fix a swiped pair* put back (and the contraction again if backspace restored it). It is written
  only once the next word is finished (or Enter or Send is tapped, or the field ends), so the record has the word as it ended
  up; written before the action, so a chat app that empties its field after Send does not lose the last swiped word;
- backspace takes the swiped word back: the next word finished where the swiped word started (typed, picked or swiped), within
  30 seconds, is the word meant, recorded for that stroke and up to three strokes taken back before it at the same place (the
  misses are what is worth recording);
- anything else: nothing is recorded. The word deleted by a gesture or edited; the cursor moved (a tap into the word, or
  anywhere) or text before it deleted (a backspace into the word before) while the swipe waits; a paste, an emoji, a shortcut,
  a personal detail, dictation or a new line after a backspace; the field ends after a backspace; too late;
- only plain words: letters (with their marks), apostrophes and hyphens, at most 40 characters, and nothing that looks like a
  code or a key (`SwipeRecorder.keepable`).

**Where it is never recorded.** Password fields (any variation), incognito fields and fields that ask for no personalised
learning, "Never learn" (Kaon's own incognito), fields that ask for no suggestions, fields that declare themselves as email,
web address, phone, postal address or person-name fields (anything but plain text: `PersonalField.TEXT`; a field that does not
say what it is counts as plain text), "Hindi (Latin to Devanagari)" (its words are not the letters swiped), while the lock
screen is up (a reply typed over it: checked when the stroke comes and again when it is written), and before the first unlock
after a restart (the keyboard then builds no recorder at all, and the store opens nothing: `AppStorage`). Whether the field may
be recorded is asked again when a swipe is written, so turning on "Never learn" drops a swipe still waiting. A settings file
restored never turns the switch on (`SettingsBackup.NEVER_RESTORED_ON`), and the switch counts only where it was turned on in
this install: turning it on makes an empty mark, `no_backup/swipes/recording-allowed` (never in a backup or a transfer, kept by
Delete); a setting that is on without it (brought by a device-to-device transfer, a restore or cleared data) counts as off and
is turned off (`SwipeRecordStore.recordingOn`). While the switch is off the keyboard does nothing for
it at all (no stroke is passed on, nothing is looked up).

**Storage.** `no_backup/swipes/swipes-new.jsonl` and `swipes-old.jsonl` in the app's private, credential-encrypted storage:
never in a backup or a device transfer, gone when the app is uninstalled or its data cleared. Kept plain (not sealed by the
vault like the learned words): the file holds single swiped words without context, and it is written on a background thread
one line at a time. Capped at about the last 2000 swipes and 4 MB: when the newer file holds half of either limit, the older
file is deleted and the newer one takes its place (between half and all of the limit is kept, the newest always). The settings
show how many swipes are kept and their size; *Delete recorded swipes* removes both files (and every file made for sharing,
after taking back the access an app was granted to it), and so does *Clear learned words* (Settings, Privacy). A swipe still
held by the keyboard, or waiting for the writer, when they are deleted is not written after (`SwipeRecordStore.generation`).
Turning the switch off keeps what is stored until it is deleted. A line cut short (the phone turned off mid-write) is ended
before the next swipe is written, so the next one starts a line of its own.

**Share.** *Share recorded swipes* writes one file in `cache/swipe-export/`, under a new random name each time
(`kaon-swipes-<24 hex digits>.jsonl`, offered as `kaon-swipes.jsonl`), and offers it to the app the user picks in Android's share
sheet, with read access for that share only (`SwipeExportProvider`, a `FileProvider` that is not exported and serves nothing but
that folder). Every earlier file is deleted first; the file itself is kept for the app it went to (which may read it later, a
draft for instance) and deleted the next time the screen is opened once it is 10 minutes old, at the next share, or with the
swipes (no timer runs while the screen is open). tools/privacy_check.py holds the provider to that: its full class name, the
authority `<application id>.swipes`, no permission or process of its own, one meta-data (`FILE_PROVIDER_PATHS`) whose file
serves exactly one `<cache-path path="swipe-export/">`.

**Format** (`SwipeRecords`, version 1; one JSON object per line, UTF-8). The first line is the header
`{"format":"kaon-swipes","version":1}`; then one line per swipe, oldest first:

```
{"layout":"en_qwerty","lang":"en","word":"were","offered":["were","we're","wee"],"keys":"qwertyuiop...","cx":[0.05,...],
 "cy":[0.1666,...],"box":[1056,470],"kw":105.6,"pts":[158,80.1,0,288.3,85,16,...]}
```

| Field | Meaning |
|---|---|
| `layout` | the keyboard layout id |
| `lang` | the dictionary the swipe was decoded with |
| `word` | the word kept (as written in the text, apostrophes and capitals included) |
| `offered` | the decoder's first words, best first (at most three), before the keyboard reordered them for the strip |
| `keys` | the letter keys, in the order of `cx` and `cy` |
| `cx`, `cy` | each key's centre in the box of the letter keys, 0 to 1 across and down (`SwipeLayout`) |
| `box` | the box's width and height in pixels |
| `kw` | a letter key's width in pixels |
| `pts` | x, y, t for each point: pixels from the box's left and top, milliseconds from the first point |

A sample is `tools/bench/testdata/recorded_swipes_sample.jsonl` (written by `SwipeRecordsTest`, read by
`tools/bench/test_replay_swipes.py`, so writer and reader agree).

**Replaying a file.** `python3 tools/bench/replay_swipes.py kaon-swipes.jsonl` checks every line, prints a summary, then runs
`RecordedSwipeBench` (swipe module tests): each stroke is decoded on its own letter keys with the bundled model and the bundled
dictionary of its language, and top-1, top-3 and the phone's own first word are reported by category (length, double letter,
apostrophe, capitalised, not in the dictionary, fixed by the user, fast) with the decode time. No sentence context (the file
has none); a language without a bundled dictionary is skipped. Keep the file outside the repository.

## Predicting the words

`FlickPredictor` is the interface (`predict(request, candidates)` returns a word per letter; `prepare` and `release` let it
build and free its engine off the main thread when the keyboard is shown and hidden). The default `KdicFlickPredictor` asks
the prediction engine (`PredictionEngine.flickWords`): for each letter that can come next, the best word that continues what
is typed (ignoring case and accents: "ec" offers "école" in French), or with nothing typed the best next word after the
previous word, capitalised at the start of a sentence. It is ranked like the suggestion strip, with the user's learned words,
picks and pairs counted (they are read from memory; a word the user keeps choosing can take a key from a more frequent word
of the same letter). Rare names, abbreviations and codes far below the best word of the prefix are left out, so a key that
only has such words shows nothing. Asking writes nothing, takes well under a millisecond, and returns nothing for an
incognito request. A word that a flick inserts is learned afterwards by the typing logic as a typed word, with its word pair;
it does not count as a picked suggestion. In incognito and "no suggestions" fields nothing a gesture inserts, swiped words included, is learned. For a language without a (readable) dictionary it falls back to
`SeedFlickPredictor`: the suggestion candidates for the current prefix, then the most frequent words of the swipe word list.
That list is read from the same dictionary files, so with no dictionary there are no words either and the flick just types
the key. `FlickPredictors.factory` is the single place to swap it. What is drawn
on the key is the word the flick inserts, with these differences: shift capitalises the word on the key (with caps lock the
hint shows it capitalised while the insert is all capitals), and a word too long for the key is cut with an ellipsis on the
key while the whole word is inserted.

## Where the text of a key goes

`KeyTextPlan` places the letter, the small digit in the corner (drawn only with `top_row_number_hints` on, see above; the plan
is the same either way, so the words never move with that switch) and the flick word. A key that shows no word keeps its letter and
digit exactly where they were before flick words existed (the letter centred by the font's metrics, the digit in the corner at
half size): switching hints on moves and shrinks nothing on such a key. Only a key that shows a word changes: the word sits at
the bottom, the letter moves up just as far as needed to clear it (not at all when there is room), never over the digit, and the
change blends in with the word's fade. The ink of the real font is measured when the keyboard is laid out, with samples of the
script of the page (Latin, Cyrillic, Greek, Devanagari, Arabic, Hebrew) and of the words on the keys; if a word reaches further
than the samples, the plan is made once more for the page. If a key with a word is too short for all of it, in this order: the
word shrinks (to 8 dp), the digit shrinks (to 6.5 dp), the letter shrinks (to 85 %), then the word is not drawn on the page. The
flick still works then, and its cue above the finger still shows the word. A word is also shrunk (same minimum) and then cut with
an ellipsis to the key width less a margin of 5 % each side, and dropped on a key too narrow for one letter and the ellipsis.
`KeyTextPlanTest` checks the plan over densities 1 to 3.5, key heights 60 % to 150 % with and without the big-screen boost, and
that a plain key is where it always was; `KeyTextRenderTest` measures the real Paint ink of every letter key with a word on it
for English, Hindi (InScript), Arabic and Russian layouts in 12 sizes (cover screen 411 dp, 320 dp phone, display size large,
font scale 1.3, phone sideways 900 dp, unfolded 520, 600, 840 and 900 dp) at 60, 100 and 150 % key height, shift off, once and
locked, checks that keys without a word are unmoved, and renders a bitmap.

## Hints on the keys

Small, theme `hintText` colour at most 90 % opaque, at the bottom of the key (below the letter, see above), cut with an ellipsis to the key width at
set time. A changed word fades out (90 ms), then the new one fades in (180 ms) on the view's own animation loop; there is
the fitted strings are made when a word is set, so drawing a frame only reads them (allocations were not measured). `FlickHintFader` holds the fade and is unit tested exactly.

## Tests

- `GestureEndToEndTest` (Robolectric): every gesture from touch events on the real view to the host call, the switches,
  arbitration, second finger, re-entrancy, haptics, hints.
- `InputLogicGestureTest`, `InputConnectionEditorGestureTest`, `GesturePureTest`, `FlickHintFaderTest`.
- `SwipeDownMotionTest`: the swipe-down motion at phone density in every setup (swipe typing, flick up, sensitivity), what
  still types the letter, and the top row's digits with the hints taken off the keys.
- 0.1.7: `LongFlickUpTest`, `DeleteSlideTest` (`:gestures`), `SwipeWordsVsFlickUpTest` (`:swipe`), `LongFlickUpViewTest`,
  `DeleteSlideGestureTest`, `DeleteSlideLogicTest`.
- The device test `GestureTest` (branch `e2e`) uses the same distances and timings: flick down 1.2 key heights in 100 ms,
  swipe left 1.5 in 120 ms, space drag -3 and +1.5 in 600 ms. The preference names it uses
  (`gestureSwipeDownSymbols`, `gestureSwipeLeftDelete`, `gestureTrackpad`, `gestureFlickUp`) are the ones above, and the
  Gestures screen writes the same keys. `SeedWordsOnDeviceDataTest` checks its flick-up expectation with the real dictionary and the engine's predictor:
  in an empty field the key g has a word starting with g and the flick leaves exactly that word in the field.

### Selecting with the trackpad (0.1.17)

The selection is made with absolute positions (`setSelection`, one per step), not with shift and the arrow keys: most fields
only select with shift when shift is held in their own key state, which an input method cannot do. One end (where the
caret was when selecting started, or the start of a selection that was already there) stays; the other follows the finger,
by clusters (an emoji is one step), and in multi-line fields by the text's own lines (an input method cannot see where the
field wraps them; on wrapped text a vertical step goes to the same column of the next paragraph). The text around the
moving end is read when selecting starts and again near the edge of what was read (`TextSelection`). In right-to-left
languages the moving end follows the finger on the screen. The selection stays after the lift, for the field's own menu
or the editing keys (copy, cut). Tests: `TrackpadSelectGestureTest` (touch events on the real view), `TextSelectionTest`.

## Not covered by gestures

Every gesture has a plain equivalent. The delete key also offers an accessibility action "Delete previous word" for
TalkBack and other services. The vertical trackpad lines use up and down key presses and are ignored in single-line fields
(they would move the focus away) and at the first and last position of the text; on the first or last wrapped line of a
multi-line field the key press can still move the focus, because only the field knows where lines wrap.
