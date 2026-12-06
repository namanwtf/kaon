# Gestures on the keyboard

The BB10-style gestures run on the `:gestures` classifier. `KeyboardGestureInterpreter` feeds it the touches of the keyboard
view and turns its decisions into `GestureHost` calls; the input service forwards those to `InputLogic`.

## What each gesture does

| Gesture | Where | Result |
|---|---|---|
| Flick up | a letter key | inserts the word shown on that key (plus the usual trailing space handling); undo restores what was there |
| Swipe left | anywhere on the letter area (fast, short, straight) | deletes the previous word (`DeleteWordLogic`); the word is remembered so it can be undone. With text selected nothing happens (a gesture never deletes a selection). **Off by default**: with swipe typing off, a glide from a letter is the first thing people try and must not delete text |
| Swipe right | same | undoes that word deletion (on by default, but it only acts while swipe left is on and a deleted word is waiting; with nothing to undo the slide is an ordinary slide and the key under the finger types) |
| Swipe down | a key | inserts the key's digit or symbol (the digit hint, else the matching key of the first symbols page); on the layer key it switches layer (`ActionPolicy`) |
| Drag | space bar, from half a key height | trackpad: moves the caret by characters, and by lines on larger vertical moves (multi-line fields only); a haptic tick per step. In right-to-left languages the caret follows the finger on the screen |
| (trackpad details) | | the caret is read from the field before the first step (Android 12+), so a keyboard that was hidden and shown again, or a fold or rotation, never moves it from an old position; the text around the caret is read once per drag and the suggestion strip and capitalisation are refreshed when the drag ends (known limit: the text read for a drag is trusted for 1.5 s between steps, so an app that rewrites text around the caret mid-drag without moving it is not noticed until the next step reads again) |
| Hold, then drag | a letter or symbol key without a popup (not shift, enter, the layer key, delete or the globe) | the same trackpad (off by default; needs the space-bar trackpad switch too) |

If a flick has no meaning (no word on the key, no symbol, switch off) the key the finger went down on is typed, so no
keystroke is swallowed.

## Switches (KaonPrefs)

| Key | Default | Meaning |
|---|---|---|
| `swipe_typing` | **off** (0.1.2) | glide across the letters to type a word. Off by default in 0.1.2: a crash on one phone could not be reproduced and the swipe model's native code is the main suspect, so it is opt-in until confirmed on real hardware. Switch it on at the top of the Gestures and swipe screen |
| `gesture_flick_up` | on | flick up inserts the predicted word |
| `gesture_flick_up_hints` | on | draw that word as a small hint on the key |
| `gesture_swipe_left_delete` | **off** | swipe left deletes the previous word (opt-in). Only a value the user explicitly toggled is kept across versions; a default the user never changed follows the new default (swipe left to delete off, swipe right to undo on, haptic strength = system) |
| `gesture_swipe_down_symbols` | on | swipe down inserts symbol / switches layer |
| `gesture_trackpad` | on | space bar drag moves the caret |
| `gesture_trackpad_long_press` | off | hold a key, then drag, moves the caret (can clash with long-press habits) |
| `gesture_swipe_right_undo` | on | swipe right undoes the last word deletion; only acts while `gesture_swipe_left_delete` is on, so with the default settings a slide to the right is just typing |

All of these are on the Gestures screen of the settings (the hints, swipe-right and hold-to-move switches sit inside the card
of the gesture they belong to and are dimmed while that gesture is off; hold-to-move follows the space-bar trackpad switch). The first-run "all gestures" switch sets flick up, swipe down and the trackpad only; it never changes
swipe left (deleting words stays an explicit choice).

Haptic ticks follow the existing haptics settings (in-app switch and the system's touch feedback).

## Arbitration

1. One gesture finger. A second finger going down ends the first finger's gesture only while that is still undecided
   (rolling typing stays plain typing, both keys type). A trackpad drag already under way, or a flick already decided, is
   not interrupted. The second finger is never a gesture.
2. Swipe typing beats swipe left when swipe typing is live. A stroke from a letter counts as a flick only when it is
   short (path at most two key heights), fast (distance reached within 250 ms), straight, and ends at its farthest point.
   Longer, slower or curved strokes are swipe typing. For letters the decision is taken at the lift and the swipe stroke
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
- Swipe left, swipe down and the trackpad work in every text field (they reveal nothing). Number and phone pads have no
  letters and no space bar, so none of them apply.
- Everything is local: no network, no storage beyond the existing learning.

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

## Hints on the keys

Small, theme `hintText` colour at most 90 % opaque, at the bottom of the key, cut with an ellipsis to the key width at
set time. A changed word fades out (90 ms), then the new one fades in (180 ms) on the view's own animation loop; there is
the fitted strings are made when a word is set, so drawing a frame only reads them (allocations were not measured). `FlickHintFader` holds the fade and is unit tested exactly.

## Tests

- `GestureEndToEndTest` (Robolectric): every gesture from touch events on the real view to the host call, the switches,
  arbitration, second finger, re-entrancy, haptics, hints.
- `InputLogicGestureTest`, `InputConnectionEditorGestureTest`, `GesturePureTest`, `FlickHintFaderTest`.
- The device test `GestureTest` (branch `e2e`) uses the same distances and timings: flick down 1.2 key heights in 100 ms,
  swipe left 1.5 in 120 ms, space drag -3 and +1.5 in 600 ms. The preference names it uses
  (`gestureSwipeDownSymbols`, `gestureSwipeLeftDelete`, `gestureTrackpad`, `gestureFlickUp`) are the ones above, and the
  Gestures screen writes the same keys. `SeedWordsOnDeviceDataTest` checks its flick-up expectation with the real dictionary and the engine's predictor:
  in an empty field the key g has a word starting with g and the flick leaves exactly that word in the field.

## Not covered by gestures

Every gesture has a plain equivalent. The delete key also offers an accessibility action "Delete previous word" for
TalkBack and other services. The vertical trackpad lines use up and down key presses and are ignored in single-line fields
(they would move the focus away) and at the first and last position of the text; on the first or last wrapped line of a
multi-line field the key press can still move the focus, because only the field knows where lines wrap.
