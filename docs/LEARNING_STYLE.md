# Learning how one person types: key edges, names and places

Two settings on Settings, Typing, Learning. Both are on by default, both learn on the phone only, and both switched off give
the keyboard of 0.1.8 exactly.

## Learn how you type (`learn_touch`)

**What it does.** Kaon learns where this user's taps land on each letter key and moves the edge between two neighbouring
letters towards where the two keys' taps meet. A thumb that lands low and to the right on the outer screen then still presses
the key it meant.

**Where.** `keyboard/touch/`:

* `TouchModel`: per profile, per key (by its label), an exponentially weighted mean and spread of where taps land, in units
  of the key's own width and height (so it does not depend on where the key is on the screen). Each key is pulled towards the
  profile's average until it has its own taps (12 taps of prior), and the profile's average towards the key centre (25 taps).
  Offsets are capped at 0.4 of a key, spreads kept between 0.1 and 0.45. A weight stops growing at 120 taps, so the model
  follows a change of grip within a few hundred taps. A profile not used for 60 days counts half as much. At most 8 profiles
  of 64 keys.
* `TouchKeys`: what the keyboard view asks instead of `KeyboardGeometry.keyAt`. A boundary between two letter keys of one
  row moves to where their learned distributions meet, by at most a quarter of the smaller key; the central half of every
  key is always that key, so no key can be lost. Rows, non-letter keys (space, shift, delete), other pages (symbols, emoji)
  and the gap of a split keyboard are never changed. Nothing learned, setting off, or a page with fewer than 10 letters: the
  answer is `geometry.keyAt` itself. No allocation per touch (fixed arrays; checked by `TouchKeysTest`).
* `TouchModelStore`: the file `files/learned/touch_model.txt` (app-private, next to the learned words, never in a backup:
  `allowBackup` is false). Written through the same debounced path as the learned words (one save 30 s after a change, a
  temporary file and an atomic rename, and when the keyboard is hidden). The file holds numbers per key label and nothing
  typed. The read and write go through two injectable functions (`readBytes`, `writeBytes`), so the file can be encrypted
  by wrapping them.

**What is learned from.** Only taps of words the user clearly meant: the taps of a word are kept until the word ends, and
learned when the next word starts (or the field closes) only if the word went in as typed (no auto-correction, no
suggestion picked instead), was not backspaced, and its taps spell it (a letter from a long-press popup or a slide does
not). A delete, the delete-word gesture, a delete slide or the trackpad drops the word. Nothing is recorded in password
fields, incognito fields (`IME_FLAG_NO_PERSONALIZED_LEARNING`, the keyboard's own incognito switch), fields that want no
suggestions, or anywhere words are not learned today, and nothing before the file was read.

**Screen sizes and variants.** A profile is named `layout|wNNN` by the layout and the keyboard's width in 16 dp classes
(`en_qwerty|w416` on the outer screen of a foldable, `en_qwerty|w608` for the inner screen's comfortable width, a separate one
for one-handed mode). A different key geometry gets its own profile by passing a variant to `TouchKeys.bind(layout,
geometry, widthDp, variant)`: `en_qwerty|split|w608` for a split keyboard. Offsets are relative to each key, so a key that
moved (split halves, a big-screen width) needs no conversion; a boundary moves only between keys less than half a key
apart, so a split gap stays as it is.

**Reset.** Settings, Typing, "Reset how you type" (asks first) forgets every profile; "Clear learned words" on the privacy
screen forgets it too.

**Measured** (`TouchReplayTest`; held-out text of 2009 words, the real English layout at 411 dp, taps at the key centre plus
the typist's bias plus Gaussian noise of 0.2 key; trained on 9000 other words; "fix" is after the existing auto-correction):

| typist | keys wrong 0.1.8 | keys wrong learned | words right 0.1.8 | learned | after fix 0.1.8 | learned |
|---|---|---|---|---|---|---|
| thumb +15 % right, +20 % low | 5.31 % | 1.62 % | 80.6 % | 93.6 % | 89.8 % | 95.4 % |
| thumb +20 % right, +25 % low | 9.39 % | 2.55 % | 69.1 % | 90.3 % | 81.5 % | 92.1 % |
| thumb +25 % right, +15 % low | 7.28 % | 1.66 % | 74.5 % | 93.3 % | 88.5 % | 95.7 % |
| no bias, noise 0.2 | 0.87 % | 0.72 % | 96.6 % | 97.1 % | 98.5 % | 98.8 % |
| no bias, noise 0.3 | 10.71 % | 10.28 % | 65.7 % | 66.8 % | 81.2 % | 82.1 % |
| no bias, noise 0.12 | 0 % | 0 % | 100 % | 100 % | 100 % | 100 % |

Most of the gain comes in the first 50 to 150 words (6.6 % of keys wrong, then 2.1 % after 50 words, 1.7 % after 400). The
inner screen keeps its own model: what the outer screen's thumb taught changes nothing there.

**Limits.** The auto-correction has no per-tap spatial model (its key neighbours are yes or no), so the touch model improves
which key is pressed, not the correction itself. A wrong letter that spells another real word and is not noticed is learned
from; the caps on offsets and the per-key prior keep that small (the replay includes it).

## Learn names and places (`learn_names`)

Measured gaps (`LearnedNamesReplayTest`: 120 lines of chat with names, places and chat words; the first 60 % learned, the
rest asked; off is 0.1.8):

| | off (0.1.8) | on |
|---|---|---|
| the name after "hi", "with", "to"... among the three words | 3 of 34 | 10 of 34 |
| the next word after those words | 3 of 37 | 10 of 37 |
| the next word anywhere | 52 of 193 | 59 of 193 |
| chat words that often start a sentence ("arre", "yaar") offered in lower case mid-sentence | 9 of 12 | 12 of 12 |
| learned names swiped through their keys (`LearnedSwipeWordSourceTest`) | 0 of 11 | 11 of 11 |
| a name with one neighbouring key wrong becomes the name | 50 of 51 | 50 of 51 |
| a learned name auto-corrected into another word | 0 of 51 | 0 of 51 |
| the third word of a phrase seen twice | 8 of 8 | 8 of 8 |
| a name offered with its capital from two letters | 27 of 51 | 27 of 51 |

What changed, only for what the numbers showed:

* **A capital that only the start of a sentence gave is not a vote for the word's case** (`UserDictionary.learnTypedWord(...,
  atSentenceStart)`), in fields that capitalise sentences. A word seen only there is kept in lower case until it is seen in
  the middle of a sentence; a name soon is. Capitals typed on purpose (NASA, iPhone) count as before.
* **Names after the words names follow.** When a learned name (a learned word written with a capital) follows a word in the
  same sentence, that word is counted (`UserDictionary.learnNameAfter`; an `N` line in `userdict_<lang>.txt`, ignored by
  older versions; at most 200 words, decaying like the rest). After a word counted twice, the user's strongest names are
  offered between words, scored as if the pair had been typed as often as their share of the names predicts, taking at most
  two of the three places (`PredictionEngine.nextWords(..., names = true)`). The flick-up words follow, as they take the
  strip's top word. Learned from the user's own typing, so it works in any language; forgetting the word ("hi") or the name
  removes it, and "Clear learned words" clears it.
* **Learned words can be swiped** (`LearnedSwipeWordSource`): the swipe lexicon is the dictionary plus the learned words, at
  the frequency their learned weight gives them in the suggestions. Read when the lexicon is built (again after the keyboard
  was hidden for 45 s), so a word learned now can be swiped from the next time the keyboard opens.

Not changed, because the numbers were already right or the cost was not worth it: learned names already beat a dictionary
word one slip away and are never auto-corrected; phrases of three words already come from the word pairs. A name after "@"
is not offered: the text before the cursor does not treat "@" as a word.
