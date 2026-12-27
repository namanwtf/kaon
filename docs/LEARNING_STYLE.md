# Learning how one person types: key edges, names and places

Two settings on Settings, Typing, Learning. Both are on by default, both learn on the phone only, and both switched off give
the keyboard of 0.1.8 exactly. The last section covers the two switches added after 0.1.10 (chat shorthand and your own
corrections): off, they give 0.1.10 exactly.

## Learn how you type (`learn_touch`)

**What it does.** Kaon learns where this user's taps land on each letter key and moves the edge between two neighbouring
letters towards where the two keys' taps meet. A thumb that lands low and to the right on the outer screen then still presses
the key it meant.

**Where.** `keyboard/touch/`:

* `TouchModel`: per profile, per key (by its label; the right-hand copy of a key on both halves of a split keyboard as
  `label#id`, see below), an exponentially weighted mean and spread of where taps land, in units
  of the key's own width and height (so it does not depend on where the key is on the screen). Each key is pulled towards the
  profile's average until it has its own taps (12 taps of prior), and the profile's average towards the key centre (25 taps).
  Offsets are capped at 0.4 of a key, spreads kept between 0.1 and 0.45. A weight stops growing at 120 taps, so the model
  follows a change of grip within a few hundred taps; the number of taps learned is counted apart from it, so Settings shows
  the real count. A profile not used for 60 days counts half as much. At most 24 profiles of 64 keys: a foldable alone can
  use eight (two screens, upright and sideways, two languages), one-handed and split widths add to it, and so do the key
  arrangements of a profile's variant (whole or split, the number row, an email or web address field's keys). When a 25th
  is needed, the profile used least recently goes (access order, so the keyboard used every day is never the one dropped).
* *Learn where you swipe* (`swipe_learn_offset`, docs/GESTURES.md) keeps one more slot per profile, `~swipe` (a label no
  key has, so the taps never read it): the running average of how far a swipe, as a whole, lay from the keys of the word kept
  for it, in key widths and row pitches, with the same weight cap, decay and file. It is read back pulled towards none
  (10 swipes of prior) and capped at 0.4 of a key; the taps' averages and count do not change, and *Reset how you type*
  forgets it too.
* `TouchKeys`: what the keyboard view asks instead of `KeyboardGeometry.keyAt`. A boundary between two letter keys (next to
  each other in a row, or one above the other in two rows) moves to where their learned distributions meet, by at most a
  quarter of the smaller key's width or height; the central half of every key is always that key, so no key can be lost.
  The edges of non-letter keys (space, shift, delete), other pages (symbols, emoji) and the gap of a split keyboard are
  never changed. Nothing learned, setting off, or a page with fewer than 10 letters: the
  answer is `geometry.keyAt` itself. The view asks it both where a press starts and where a moving finger is
  (`KeyboardView.keyUnder`), and the slop a moving finger has before the press moves to the next key is measured from the
  learned edges (`TouchKeys.isNear`), so a finger that trembles across a moved edge stays on its key. No allocation per
  touch, also while learning (fixed arrays; checked by `TouchKeysTest`).
* `TouchModelStore`: the file `files/learned/touch_model.txt` (app-private, next to the learned words, **encrypted** like
  them, never in a backup or a device-to-device transfer: `allowBackup` is false and the data extraction rules leave out
  `files/learned/`; see [PRIVACY.md](PRIVACY.md)). Written through the same debounced path as the learned words (one save 30 s after a change, a
  temporary file and an atomic rename, and when the keyboard is hidden); only the copy of the numbers is made under the
  locks a tap takes (the model's and the store's), and the formatting and the writing happen outside them, so a tap never
  waits for a save. The file holds numbers per key label, in the order of the labels, and nothing typed: not even which
  letters were used first. The read and write go through two injectable functions (`readBytes`, `writeBytes`); the keyboard
  passes a `SealedFile`'s (label `touch`), so the file is sealed with the learned-data key, and tests that build the store
  directly keep it plain. A plain file of the first test builds is read once and written back sealed, only if it starts
  with `KAON-TOUCH 1`; a file that cannot be opened now (the Keystore failed) is held: the keys learn in memory and the file
  is never written over in that run. A file of the first test builds without the tap count counts the taps its keys hold.

**What is learned from.** Only taps of words the user clearly meant: the taps of a word are kept until the word ends, and
learned when the next word starts (or the field closes) only if the word went in as typed (no auto-correction, no
suggestion picked instead), is a real word (`SuggestionProvider.knowsWord`, below), was not backspaced, its taps spell it
(a letter from a long-press popup or a slide does not), and all its taps were on the same keyboard (a fold or a switch to
one-handed mode in the middle of a word drops it). A delete (also the emoji panel's), the delete-word gesture, a delete
slide, the trackpad, an undo that took something back, a word replaced by a suggestion, the cursor moved by the user or
the app, or "Reset how you type" and "Clear learned words" drop the word. Enter or the field's action (Send) learns the
last word at once, before a chat app empties the field, so the last word of a message counts too.

A real word is a word of the dictionary (in any case, with either apostrophe, after an elided article: "l'homme"), or a
learned word the user clearly means: picked from the strip, swiped, or typed at least 8 times
(`UserDictionary.isConfirmedWord`). A swipe marks a learned word as meant only while *Learn how you type* or *Learn names and
places* is on (`SuggestionProvider.onLearnTouch`, `onLearnNames`): only those two use the mark, so with both off a swipe
changes and saves nothing, as in 0.1.8. A learned word one neighbouring key or one swap of two letters away from a dictionary
word ("thw", "teh") never is, however often it is left in the text: with auto-correction off, a slip left in the text
twice is learned as a word (as in 0.1.8), but it does not teach the keyboard to make it again. Nothing is recorded in password
fields, incognito fields (`IME_FLAG_NO_PERSONALIZED_LEARNING`, the keyboard's own incognito switch), fields that want no
suggestions, or anywhere words are not learned today, and nothing before the file was read.

**Screen sizes and variants.** A profile is named `layout|variant|wNNN`: the layout's id, the keys' arrangement
(`KeyboardView.geometryVariant`, see [BIG_SCREENS.md](BIG_SCREENS.md): `full.<hash>` for the whole keyboard,
`split.<hash>` or `split-repeat.<hash>` for a split one, the hash of the keys as drawn) and the keyboard's width in 16 dp
classes (`en_qwerty|full.1a2b3c4d|w416` on the outer screen of a foldable, `en_qwerty|split-repeat.5e6f7a8b|w848` for the
inner screen split, a separate one for one-handed mode). The view binds `TouchKeys` again after every layout pass, so a new
variant (the number row switched, a fold or unfold that splits or joins the keyboard, a field with other keys) takes its
own profile at once, and a word whose taps began on another one is not learned. Folding and unfolding goes back to each
profile as it was. Settings counts one keyboard per layout and width, whatever its variants.

On a split keyboard each key on screen learns for its own thumb: the view passes `KeyboardView.touchKeyId`, and a key whose
label another key on screen also has (the second G and V of "Repeat the middle keys") learns as `g#<id>`, the left copy as
`g`. The space pieces are not letters and learn nothing. Offsets are relative to each key, so a key that moved (split
halves, a big-screen width) needs no conversion. A boundary moves only between two letter keys on the same half, next to
each other in a row or one above the other, so no learned edge moves a key across the gap or into it: the empty middle
answers no key, and a key beside it reaches as far into it as `KeyboardGeometry.keyAt` lets it, never further. Swipe
typing is not changed by what was learned (the stroke goes to the decoder as it was drawn, mapped onto the whole keyboard).
Profiles named before this (`layout|wNNN`, never released) are no longer read; they fade and are dropped like any unused
profile.

**Reset.** Settings, Typing, "Reset how you type" (asks first) forgets every profile; "Clear learned words" on the privacy
screen forgets it too.

**Measured** (`TouchReplayTest`; held-out text of 2009 words, the real English layout at 411 dp, taps at the key centre plus
the typist's bias plus Gaussian noise of 0.2 key; trained on 9000 other words; "fix" is after the existing auto-correction;
only words that are real words teach, as on the phone):

| typist | keys wrong 0.1.8 | keys wrong learned | words right 0.1.8 | learned | after fix 0.1.8 | learned |
|---|---|---|---|---|---|---|
| thumb +15 % right, +20 % low | 5.31 % | 1.77 % | 80.6 % | 93.0 % | 89.8 % | 94.8 % |
| thumb +20 % right, +25 % low | 9.39 % | 2.46 % | 69.1 % | 90.5 % | 81.5 % | 92.4 % |
| thumb +25 % right, +15 % low | 7.28 % | 1.66 % | 74.5 % | 93.3 % | 88.5 % | 95.7 % |
| no bias, noise 0.2 | 0.87 % | 0.72 % | 96.6 % | 97.1 % | 98.5 % | 98.8 % |
| no bias, noise 0.3 | 10.71 % | 9.98 % | 65.7 % | 67.5 % | 81.2 % | 84.1 % |
| no bias, noise 0.12 | 0 % | 0 % | 100 % | 100 % | 100 % | 100 % |

Most of the gain comes in the first 50 to 150 words (6.6 % of keys wrong, then 2.1 % after 50 words, 1.7 % after 150). The
inner screen keeps its own model: what the outer screen's thumb taught changes nothing there (1.02 % of keys wrong either
way for an unbiased typist; a thumb 15 % low on the inner screen goes from 2.89 % to 1.50 %).

With auto-correction off, a slip stays in the text (in the replay, 70 % of the words with a wrong key), and every word that
went into the text is shown to the learned words, as on the phone. Learning from every word as typed, the first version
learned the slips as meant and got worse for an accurate typist. Learning from dictionary and learned words (918da1a) still
learned a slip once it had been left in the text twice. Learning from dictionary words and confirmed learned words fixes
it:

| typist, auto-correction off | keys wrong 0.1.8 | any word | dictionary or learned | dictionary or confirmed | slips taught: any word / learned / confirmed |
|---|---|---|---|---|---|
| no bias, noise 0.2 | 0.87 % | 1.88 % | 0.83 % | 0.88 % | 326 / 2 / 0 |
| no bias, noise 0.3 | 10.71 % | 17.11 % | 11.05 % | 9.93 % | 2412 / 132 / 0 |
| thumb +20 % right, +25 % low | 9.39 % | 3.75 % | 2.58 % | 2.53 % | 254 / 0 / 0 |

"Slips taught" counts the occurrences of a word typed with a wrong key and left in the text whose taps were learned, over
the 9000 training words. With the confirmed words, the learned words still hold the slips (114 for the typist with noise
0.3, as 0.1.8 would learn them), but none teaches the keyboard.

**Limits.** With *Use where you tap to correct words* off, the auto-correction has no per-tap spatial model (its key
neighbours are yes or no), so the touch model improves which key is pressed, not the correction itself. With it on (the
default), auto-correct also reads each tap against the learned offset and spread of the keys
([AUTOCORRECT.md](AUTOCORRECT.md)). A wrong letter that spells another real word and is not noticed is learned from; the caps
on offsets and the per-key prior keep that small (the replay includes it).

## Learn names and places (`learn_names`)

Measured gaps (`LearnedNamesReplayTest`: 120 lines of chat with names, places and chat words; the first 60 % learned, the
rest asked; off is 0.1.8):

| | off (0.1.8) | on |
|---|---|---|
| the name after "hi", "with", "to"... among the three words | 3 of 34 | 4 of 34 |
| the next word after those words | 3 of 37 | 4 of 37 |
| the next word anywhere | 52 of 193 | 53 of 193 |
| chat words that often start a sentence ("arre", "yaar") offered in lower case mid-sentence | 9 of 12 | 12 of 12 |
| learned names swiped through their keys (`LearnedSwipeWordSourceTest`) | 0 of 11 | 11 of 11 |
| a name with one neighbouring key wrong becomes the name | 50 of 51 | 50 of 51 |
| a learned name auto-corrected into another word | 0 of 51 | 0 of 51 |
| the third word of a phrase seen twice | 8 of 8 | 8 of 8 |
| a name offered with its capital from two letters | 27 of 51 | 27 of 51 |

The names after a word are deliberately cautious: a first version that offered names after any word names had followed
twice got 10 of 34, but it put two names ahead of "be" and "the" after "to" once three names had followed "to", and German
nouns ahead of everything after "der". Scored by how often a name really comes next, they are offered after the words that
are mostly followed by a name (as "hi" is in a chat) and not after common words where a name is one follower among many.

What changed, only for what the numbers showed:

* **A capital that only the start of a sentence gave is not a vote for the word's case** (`UserDictionary.learnTypedWord(...,
  atSentenceStart)`), in fields that capitalise sentences. A word seen only there is kept in lower case until it is seen in
  the middle of a sentence; a name soon is. Capitals typed on purpose (NASA, iPhone) count as before.
* **Names after the words names follow.** When a learned name (a learned word written with a capital) follows a word in the
  same sentence, that word is counted (`UserDictionary.learnNameAfter`; an `N` line in `userdict_<lang>.txt`, ignored by
  older versions; at most 200 words, decaying like the rest). Once a name has followed a word, every word after it is counted
  too, so the line holds how often a name came next out of how often the word was typed. After a word that names followed
  at least twice and at least a fifth of the time (`share = names / (all + 4)`, `UserDictionary.MIN_NAME_SHARE`), the
  user's strongest names are offered between words, each with the probability `share × its weight / the names' weight`,
  scored like a dictionary pair of that probability (`2.2 + 0.3 × log2 p`), taking at most two of the three places
  (`PredictionEngine.nextWords(..., names = true)`). So "hi" followed by a name most of the time offers the name first, while
  three names after "to" among the many other words after it do not push "be" or "the" off the strip, and German nouns
  learned after "der" are not taken for names after it (`LearnedNamesTest`). The flick-up words follow, as they take the
  strip's top word. A name picked from the strip counts once, as a typed one does (picking an offered name does not feed
  itself). A line of the first test builds, without the count of all words, is read as one name in five words. Learned from
  the user's own typing, so it works in any language; forgetting the word ("hi") or the name removes it, and "Clear learned
  words" clears it.
* **Learned words can be swiped** (`LearnedSwipeWordSource`): the swipe lexicon is the dictionary plus the learned words, at
  the frequency their learned weight gives them in the suggestions. The word list has a version (`SwipeWordSource.version`:
  the dictionary's own, with the learned words' `UserDictionary.wordsVersion` while the setting is on) that changes when a
  word is learned, forgotten (in the settings or by a long press on the strip) or cleared, or the setting is switched;
  the next swipe then has the lexicon built again, in the background: it is decoded at once with the lexicon it has, and
  the new one (130 to 350 ms for the 60 000 English words on a desktop JVM) is built on a one-off thread of the lowest
  priority and swapped in on the swipe thread when it is ready. A removal takes effect at once: a learned word the user
  removed, or every learned word once the setting is off, is filtered out of the swipe's results (`SwipeWordSource.offers`)
  before the new lexicon is ready. Words learned in a row, or while a lexicon is built, cause one build; hiding the keyboard
  drops a build in progress (its thread ends), and the next swipe starts it again. So a name learned now can be swiped from
  the swipe after next (the next one starts the build), and a word the user removed is never offered, nor learned again by
  swiping it. Using a word changes nothing, and
  "Clear learned words" tells the lexicon only once the words are gone. Measured (`LearnedSwipeWordSourceTest`, JVM): a swipe
  right after a word is learned took 166 ms with the build before it (1 ms otherwise); now 2 ms. Nothing was added to the
  touch path: the stroke's points are taken as before, without allocation or a lock.

Not changed, because the numbers were already right or the cost was not worth it: learned names already beat a dictionary
word one slip away and are never auto-corrected; phrases of three words already come from the word pairs. A name after "@"
is not offered: the text before the cursor does not treat "@" as a word.

## Chat shorthand and your own corrections (`chat_shorthand`, `learn_corrections`)

Two switches in Settings, Typing, next to the learning switches above, both on by default. Off, each is exactly Kaon 0.1.10:
`HabitsSettingTest` types a fixed script of shorthand, missing apostrophes, recurring typos and fixes by hand
(`app/src/test/resources/habits/settings_corpus_en.txt`) keystroke by keystroke with seeded noisy taps, and with both off every
text and every bar is the one 0.1.10 itself gave (`settings_golden_0110.txt`, written by the same replay on 68291c2).

**One deliberate exception**, on whatever the two switches say: a likely typo of a learned email address, phone number or
postal address (one or two character edits from it) is kept only after three sightings, where 0.1.10 kept it after two, and
is never offered above a near value used more ([PRIVACY.md](PRIVACY.md), "Email addresses, phone numbers and addresses").
The owner asked for this protection; `HabitsSettingTest.personalDetailsAreTheOneDeliberateExceptionToOff` shows it with both
switches off.

### Leave chat shorthand as you type it

* The list is a small data file written by hand for Kaon (CC0), `app/src/main/assets/shorthand/shorthand.txt`: shorthand and
  its full forms per dictionary language. English (`gng` = going, `rn` = right now, `idk` = I don't know, `ur` = your or
  you're, `u`, `r`, `tmrw`, `bc`, `cuz`, `abt`, `w`, `lmk`, `ty`, `thx`, `np`, `nvm`, `omw`, `brb` and about a hundred more),
  Hinglish (`[hi-latn < en]`: the English ones and `h` = hai, `nhi` = nahi, `kr` = kar, `thk` = theek or thik, `acha` = accha,
  `bht` = bahut...), and French and Italian words typed without their apostrophe (`cest` = c'est, `jai` = j'ai, `dhabitude` =
  d'habitude, `lanno` = l'anno). A key with `-` (`lol`, `omg`, `bhai`, `yaar`) is kept as typed and nothing is offered.
  `ChatShorthandTest` checks that every full form is made of words of its dictionary (for an elided form, the word after the
  apostrophe; Hinglish may also use English words).
* A typed word that is a key of the current language is **never auto-corrected** into another word
  (`PredictionEngine.withHabits`): Kaon 0.1.10 turned `ofc` into "off", `nite` into "note", `bday` into "day", `thx` (with a
  slip) into "tux", and French `dhabitude` into "habitude".
* Its full forms are **offered on the bar**, cased like what was typed, never applied by themselves. Usually they take the
  first suggestion slot, in place of a correction the bar would have shown, never of a completion it showed (`wat`: "what"
  comes before "way", "water" stays). When the word is one letter (`u`, `r`, `h`) or the bar's first suggestion completes it
  (`ur`, `tho`, the start of longer words), a full form only takes the last slot, and only if that slot is free or held no
  completion, so the completions keep their place. A full form the bar already showed stays where it was. A tap writes the
  full form.
* The user's own correction of a shorthand word ("Learn from your corrections") wins over the list: a person who fixes `gng`
  into "going" (or `abt` into "about") by hand twice gets it corrected, as the typings they fixed are no use of the word; a
  person who also types `gng` on purpose (twice or more without fixing it, so it is their word) never gets that pair learned.
  `LearnFromCorrectionsTest.aShortFormFixedByHandTwiceIsLearned` and `aShorthandWordTheUserKeepsTypingStaysTheirs`.
* By design, with the switch on, Hinglish words that are in the list as shorthand are no longer auto-expanded: 0.1.10 turned
  `krna` into "karna", `mjhe` into "mujhe" and `nhin` into "nahin"; now they stay as typed and the full form is offered first
  on the bar. Someone who wants them expanded fixes them by hand twice ("Learn from your corrections"), or turns the switch
  off.

### Missing apostrophes (what 0.1.10 already did, and the one change)

Checked with auto-correct on and off, careful or not (`MissingApostropheTest`):

* `dont`, `cant`, `im`, `ive`, `youre`, `thats`, `didnt`, `isnt`, `doesnt`, `wouldnt`, `theyre`: auto-corrected to the
  contraction with auto-correct on; with it off, the contraction is the bar's first suggestion. Already right in 0.1.10; not
  changed.
* `its`, `were`, `well`, `lets`, `ill`, `hell`, `shell`, `id`: never replaced, the contraction is offered on the bar. Already
  right in 0.1.10; not changed.
* `wont`: 0.1.10 always replaced it by "won't" (a forced contraction). It is now left alone after a possessive or "the"
  ("his wont", "the wont") and still corrected elsewhere ("I wont go"), where the words before make "won't" clear. A bug fix
  without a setting: a forced replacement of a real word was never meant to apply to the noun.
* French, Italian and Catalan: the dictionaries hold many elided forms written without the apostrophe as words of their own
  (`cest`, `jai`, `quil` are in the French one), so a general rule would turn `les` into `l'es`; the curated entries above
  offer the elided form instead, under the shorthand switch.

### Learn from your corrections

* **What counts as a fix by hand** (`HandFixes`, told by `InputLogic`): right after a word is finished, the user backspaces
  into it and changes it; or undoes its auto-correction and types another word; or deletes it with the delete-word gesture
  and types another word in its place; or taps another word of the bar instead of the typed one. A completion picked from the
  bar ("separ" into "separate") is not a fix. The cursor moving, the field changing or a new word starting forgets it.
* **Which fixes are learned** (`CorrectionRules`): both words letters and apostrophes only; neither a name (a proper noun of
  the dictionary other than "I" and "I'm", a learned name, or a word with a capital in the middle of a sentence); the typed
  word not a common word of the dictionary (Zipf 3.0 or more: `its`, `were` and `well` are never learned into something
  else) nor a word the user keeps typing on purpose; the meant word a word of the dictionary, or of another enabled language
  of the same alphabet that Kaon holds next to it (with *Careful auto-correct* or *Use where you tap* on, as for its other
  checks): English with Spanish learns "graicas" into "gracias"; never a word Kaon only learned, in any language: it may be a
  name typed in lower case, "zarina"; at most two letters changed (one for words of four letters or less) or the
  typed letters in order starting the meant word ("abt" into "about"). Letters include their combining marks, so Hindi in
  Devanagari ("कितब" into "किताब") is learned like any script. Never a value `PersonalValues.looksSecret` refuses. Never in password, incognito or no-learning fields, while
  **Never learn** is on, or in email, phone, web address, postal address or person-name fields (`PersonalField` must be plain
  text), and never for a word glued to an address or number (`naman@gmial.com`).
* **Kept after two fixes of the same pair**, then shown first on the bar, cased like what was typed ("Teh" gives "The", at
  the start of a sentence or in its middle), except for a word typed in all capitals or mixed case (left as typed) and a
  learned name. It is the auto-correction, before any other, only when the typed word is no word of this language's
  dictionary: a real word the user once fixed into another (Spanish "abrigado" into "abrigada", a gender ending) is only
  offered. Pairs are kept per language, so a word of another enabled language is corrected as taught: an English pair "rato
  into rate" is made with Spanish on too. Not in personal-detail fields. A pair seen once is held in memory only, never
  written. A pair and its reverse never both stand: once "pedal into peddle" is kept (fixed twice), "peddle into pedal" goes;
  a single fix back changes nothing. A file or a backup that brings both keeps the stronger (no loop).
* **In use, renewed**: each time Kaon makes the user's correction and the user keeps it (the word is committed), the pair
  counts one use, as a word typed again does, so a pair doing its job every day does not decay away a year after the last fix
  by hand.
* **Undo**: one undo of a pair's correction keeps it; the second (with no fix of the pair in between) forgets it, and the
  correction is remembered as undone, so no other rule makes it again either. With the switch on, an undone correction is
  remembered as with *Careful auto-correct*, also when that is off. Fixing it twice again by hand brings it back.
* **A typing that was fixed is no use of the word**: a word committed and then fixed by hand (backspaced into or deleted)
  does not count as typed, so a slip or a name typo the user always fixes ("Priay" into "Priya") is never learned; a word
  learned by that very typing goes back to seen once. Exactly what that typing added is taken back: its use if it counted
  one (a capital the start of a sentence gave counts none, so "Accha" or "Bhai", typed only first in a sentence, keep every
  use) and its vote for a capital. A learned name is never forgotten this way, nor a word typed on purpose:
  "Naman" typed five times stays when once replaced by "Aman", and switching between similar names (Arun and Arjun, Aman and
  Naman, Rahil and Rahul) forgets neither (`CorrectionPrivacyTest`).
* **A slip fixed again is unlearned**: when the same slip has been fixed twice and the typed word is one key away from a
  word of the dictionary (one letter replaced by a neighbouring key's, or two neighbouring letters swapped), a word learned
  only from typing it that way (not in a dictionary, never picked, swiped or kept by an undo, typed fewer than eight times) is
  forgotten, with its word pairs. Never a name. A file not read yet is merged in by the same rule, checked against what the
  file holds, so the slip does not come back from it and a name the file holds stays. A slip noted while nothing may be
  learned (a password field, incognito, *Never learn*) is dropped, not applied when the file is read later.
* **Russian**: every word of the Russian dictionary is at Zipf 3.0 or more (the list is its 60 000 most common forms), so a
  Russian dictionary word is never learned as the typed side; a misspelling that is no word is learned as in any language.
  Left as it is, by design: lowering the line for one language would let real words be learned into others.
* **At most 300 pairs**, ranked by use and recency: each use adds one, the weight halves after 120 days without use like
  the learned words, and the weakest and oldest go first.
* Stored in the encrypted file of the learned words as `C` lines (`C`, typed, meant, weight, last day, undo count). Kaon 0.1.10
  reads that file line by line and acts only on the line types it knows (`W`, `B`, `R`, `N`), so it skips them; a file it
  writes back has none.
* Settings, Privacy, **See what Kaon has learned** lists them as **Your corrections** ("teh → the"), each with Remove, all of
  them always (their own cap, as many as Kaon keeps, so a long list of learned words never hides one), and **Remove all
  corrections** (after a question, and not shown while a search shows only some of them) removes only them, and the fixes
  seen once so far; **Clear learned words** clears them with everything else. Holding the
  corrected word on the bar forgets every pair into it.
* **Export and import**: an export holds the pairs in plain text, as it holds the learned words (the Export summary says so).
  A backup being imported is checked pair by pair with the same rules (a common typed word, a name, a meant word of no
  dictionary are dropped), with the dictionaries of the language and of the other enabled languages of its alphabet read for
  the check only: the ones the keyboard holds stay as they are.

Measured: the "Typing habits" part of [BENCHMARK.md](BENCHMARK.md).
