# Typing in several languages at once

Status: built. Settings > Languages and layouts > **Type in several languages at once** (`mix_languages`, on by default; off
types exactly as 0.1.13). It acts only for a person with two or more languages of the same alphabet switched on; with one
language nothing changes.

## The problem

Many people write in two or three languages and switch inside a sentence: "kal meeting hai at 5, don't be late yaar". Up to
0.1.13 Kaon suggested and corrected the words of the layout's language only. Typing "hai" on the English layout looked like a
typo of "hi"; "yaar" became "year"; the Hinglish words never reached the bar. Switching the layout on the globe key for every
other word is not how people type.

## Principles

1. Never make typing in one language worse to help another. With one language switched on, the mix does not exist (the same
   engine as before answers, `MixedLanguagesTest.aLanguageAloneGivesTheSameAnswersWithTheMixOnAndOff`); with the setting off,
   0.1.13 exactly.
2. Nothing is guessed silently: when two languages offer words that are close, both go on the bar and neither is applied.
3. Private and light: no network, no background work, no timer; no extra dictionary in memory (see "Memory and speed").

## Which languages are mixed

`KdicDictionaries.mixPartners`: the other switched-on layouts' languages, in the user's order, that are written in the same
alphabet as the layout on screen and have a dictionary, at most two (`MAX_MIX`), so three languages at most.

**Different layout families (QWERTZ, AZERTY, Dvorak).** The family does not matter, the alphabet does. With English QWERTY and
German QWERTZ switched on, German words are offered and corrected while typing on QWERTY, and English words while on QWERTZ;
the keys on screen are the ones whose taps are scored (the touch model and the neighbour table are the current layout's). The
reason: a German word is spelled with the same letters wherever Y and Z sit, so the person who types on QWERTY wants its
German words as much as one on QWERTZ; and judging taps by keys that are not on screen would be wrong. Letters a layout cannot
type (ß, é on plain QWERTY) come from the dictionary's spelling, as a correction or a completion, the same way the layout's own
accented words already do. Different alphabets (Russian with English) are never mixed: a Cyrillic word cannot be typed on
Latin keys, and Kaon cannot switch layouts inside a word.

## How a word's language is judged

`prediction/.../LanguageMix.kt`. A small hidden Markov model over the languages:

* **Transition**: a word keeps the language of the word before it with probability `stay` (0.8), or `leadStay` (0.95) after
  a word of the layout's own language; the rest is shared by the other languages. At the start of a sentence the layout's
  language has `leadPrior` (0.75). The layout's language is stickier because the person chose that layout for what they are
  writing now; it is what keeps one language typed alone almost exactly as before (see the tuning below).
* **Emission**: each language gives a word the probability its dictionary gives it (`10^(zipf - 9)`), mixed half and half with
  the probability of the pair with the previous word where the language has next-word data (English and Hinglish do), and a
  floor of Zipf 1.5 for a word it does not know (a name, a typo). An elided article counts by the word after it ("l'homme").
* **Calibration**: dictionaries are built from different corpora, and their frequencies do not sum to the same total (the
  Hinglish one includes 30 000 English words and sums to 10^0.148; English to 10^-0.027). Each dictionary's log10 total
  (`calibrationOf`, computed once from its words and cached) is subtracted, so no language wins by counting more.

`context` runs the model over the sentence before the cursor (six words, `InputLogic.MIX_CONTEXT_WORDS`; two when the mix is
off, as before) and gives each language's share for the next word. `languageOf` adds the word itself.

## Merging the suggestions

Every language's engine is asked (each its own dictionary, learned words and next-word pairs; the taps are scored once per
engine on the same keys), and `LanguageMix.merge` puts the answers on one scale: the engine's score (Zipf points, minus edits,
plus pairs) minus the calibration, plus log10 of the language's share. A word several languages offer ("time" is English and
Hinglish) adds their probabilities. The bar shows the best three; the typed word stays first as always.

**Auto-correct** (both rules in `merge`):

1. A typed word that is a word of another language is not turned into this language's word unless the correction is more
   likely than it by more than `guardMargin` (0.5 log10), both judged with the sentence's language so far; the correction
   counts as the engine scored it (its edits and the taps), at most as its own frequency. "hai", "yaar",
   "mujhe", "bahut" stay on the English layout; "teh", "tomorow", "becuase" are still fixed. A change of case only (German
   "hand" -> "Hand") is blocked when the other language spells the word as typed. English contractions typed without the
   apostrophe ("dont", "im", "cant") are English rules and are not stopped by another language's word.
2. A correction is applied only when nothing else on the merged bar is as likely and no other language's word is within
   `leadMargin` (0.5); two corrections from two languages that are close cancel and both are shown.

The user's own fixes (a correction they taught, a shorthand word) apply as with one language; shorthand counts in every
language of the mix ("tc" -> "take care" stays as typed in either).

**Next words** follow the sentence: every language's pairs after the last word, weighed by the language shares, so after
"mujhe" the Hinglish followers lead and after "see" the English ones. A bar the pairs do not fill is topped up from the
likeliest language. Only English and Hinglish ship next-word data; for the other languages the pairs come from what the
user typed.

## The rest of the keyboard, word by word or sentence by sentence

| part | rule | why |
|---|---|---|
| space bar | the layout's language, then the others in the quieter second part: "English · Hinglish"; TalkBack reads "English, also Hinglish". It does not change from word to word. | The label says what the keys type now. A label that flickers with every guess would distract and would read as a layout switch that did not happen. |
| capitals | sentence capitals as before (the same rules in every Latin-script language); a word's own capitals come from the dictionary of the language the word is in ("Hand" only when German offers it and English does not spell it "hand"); case-folding uses that dictionary's locale (Turkish dotted I stays Turkish). | Per word: the capital of a German noun is part of the word, not of the sentence. |
| French spacing (space before ! ? ; :) | follows the language of the sentence (`provider.currentLanguage()`, the language of the last word judged), not of the layout. | Per sentence: "merci !" in a French sentence typed on QWERTY, "great!" in an English sentence typed on AZERTY. |
| emoji suggestions | a word judged to be in another language than the layout's gets no emoji from the layout's language (`isOtherLanguageWord`). Only English has emoji keywords; so on the English layout, Hinglish "hai" no longer brings up the emoji of English "hi". | Per word: an emoji keyed to an English look-alike is noise. |
| flick-up words on the keys | the words of the sentence's likeliest language (`setLanguageHint`); its engine is built in the background from the dictionary the keyboard already holds. Until it is there, the layout's words are shown. | Per sentence: the keys complete the word being typed, which is in the sentence's language. |
| learned words | a new word goes to the user dictionary of the language it is judged to be in (`learningLanguage`); a word the user taught in one language is not offered in another. "Forget this word" removes it from every language of the mix. A correction the user undid, and a typo they fixed by hand, are remembered for the layout's language (these are about the keys, not the language). | Per word: a Hinglish word learned on the English layout belongs to Hinglish, where it is offered on either layout. |
| fields that do not learn | unchanged: password, incognito and "do not learn" fields learn nothing, in any language. | |

## Memory and speed

The mix holds **no extra dictionary**: the other same-alphabet languages' dictionaries are already held next to the main one
while spatial auto-correct is on (the default; `KdicDictionaries.MAX_OTHERS` = 3, `heldCount()` at most 4, tested). The mix
adds one engine per partner language (its caches) and that language's learned words, built when the first field opens, freed
with the keyboard; the flick-up words add one engine per partner when first used. Each key costs one engine query per language.

Measured by `MixedBenchTest` (desktop JVM, 4 cores; a phone is slower, the ratio is what carries over):

| keyboard | heap held, mix off (0.1.13) | heap held, mix on |
|---|---|---|
| English alone | 1.4 MB | 1.4 MB |
| English + Hinglish | 2.1 MB | 2.1 MB |
| English + Spanish + French | 2.6 MB | 2.7 MB |

The heap held is the same within the noise of the measurement: the dictionaries dominate, and they are held either way. The
engines of the partner languages add up to about 0.1 MB. **Per-key p95 doubles** (0.7 to 0.9 ms becomes 1.4 to 2.1 ms on
the desktop JVM, the "per-key p95" column below), because each key asks two or three engines instead of one; with one
language switched on it does not change (no partner, no second engine).

## Results (Kaon Bench, "Several languages at once")

`MixedBenchTest` (`./gradlew kaonBench`, or `KAON_MIXED_BENCH=1`), the evaluation sets only (written separately from the
tuning sets and never used to choose anything), the same simulated typist and touch noise as the main tables. "off" is
0.1.13: both languages switched on, the layout's language typed, the other only keeping its words from being corrected
(spatial auto-correct's guard).

| text | words | mix | next word top 3 | completion after 2 letters, top 3 | keystrokes saved | false corrections, clean typing | WER after n1 | n1 fixed | n1 false | WER after n2 | n2 false | WER after n3 | per-key p95 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Hinglish + English, on English (QWERTY) | 874 | off (0.1.13) | 12.5 % | 24.4 % | 20.7 % | 3.66 % | 4.92 % | 45.8 % | 3.53 % | 19.91 % | 3.08 % | 6.64 % | 699 µs |
| Hinglish + English, on English (QWERTY) | 874 | on | 20.3 % | 48.6 % | 34.3 % | 0.00 % | 1.03 % | 62.5 % | 0.00 % | 11.21 % | 0.00 % | 2.29 % | 1524 µs |
| Hinglish + English, on Hinglish | 874 | off (0.1.13) | 16.1 % | 46.1 % | 30.5 % | 0.00 % | 1.49 % | 55.2 % | 0.00 % | 13.62 % | 0.00 % | 3.66 % | 860 µs |
| Hinglish + English, on Hinglish | 874 | on | 17.4 % | 50.3 % | 34.0 % | 0.00 % | 1.37 % | 58.6 % | 0.00 % | 11.44 % | 0.00 % | 3.66 % | 1485 µs |
| Spanish + English, on English (QWERTY) | 533 | off (0.1.13) | 23.5 % | 39.5 % | 28.0 % | 1.31 % | 2.81 % | 44.4 % | 0.97 % | 18.39 % | 1.07 % | 6.19 % | 788 µs |
| Spanish + English, on English (QWERTY) | 533 | on | 23.5 % | 43.4 % | 33.5 % | 0.00 % | 1.69 % | 50.0 % | 0.00 % | 12.38 % | 0.00 % | 3.38 % | 2053 µs |
| Spanish + English, on Spanish | 533 | off (0.1.13) | 0.9 % | 24.2 % | 17.4 % | 0.19 % | 1.50 % | 56.3 % | 0.19 % | 15.20 % | 0.25 % | 4.32 % | 753 µs |
| Spanish + English, on Spanish | 533 | on | 23.5 % | 43.9 % | 33.5 % | 0.00 % | 0.75 % | 75.0 % | 0.00 % | 8.82 % | 0.00 % | 3.38 % | 1560 µs |
| French + English, on English (QWERTY) | 482 | off (0.1.13) | 21.0 % | 39.9 % | 26.0 % | 1.45 % | 1.66 % | 60.0 % | 0.85 % | 19.09 % | 0.29 % | 5.19 % | 733 µs |
| French + English, on English (QWERTY) | 482 | on | 21.6 % | 45.7 % | 33.8 % | 0.00 % | 0.62 % | 70.0 % | 0.00 % | 15.15 % | 0.00 % | 2.70 % | 1673 µs |
| French + English, on French | 482 | off (0.1.13) | 1.9 % | 30.3 % | 19.6 % | 0.00 % | 2.28 % | 31.3 % | 0.00 % | 17.01 % | 0.00 % | 3.94 % | 946 µs |
| French + English, on French | 482 | on | 21.6 % | 44.8 % | 33.8 % | 0.00 % | 1.45 % | 56.3 % | 0.00 % | 12.66 % | 0.28 % | 3.11 % | 1670 µs |
| English (Kaon text), Hinglish also on | 2333 | off (0.1.13) | 27.1 % | 55.2 % | 40.2 % | 0.00 % | 0.94 % | 71.8 % | 0.00 % | 6.34 % | 0.00 % | 1.11 % | 706 µs |
| English (Kaon text), Hinglish also on | 2333 | on | 27.1 % | 54.9 % | 40.0 % | 0.00 % | 0.94 % | 71.8 % | 0.00 % | 6.43 % | 0.00 % | 1.07 % | 1444 µs |
| English (Kaon text), French also on | 2333 | off (0.1.13) | 27.1 % | 55.2 % | 40.2 % | 0.00 % | 0.90 % | 69.6 % | 0.00 % | 7.20 % | 0.00 % | 1.67 % | 714 µs |
| English (Kaon text), French also on | 2333 | on | 27.1 % | 54.8 % | 39.8 % | 0.00 % | 0.90 % | 69.6 % | 0.00 % | 7.33 % | 0.00 % | 1.67 % | 1530 µs |

* Mixed messages: keystroke savings +3.5 to +16 points, the committed word error rate at n1 down by 0.1 to 3.9 points, false
  corrections of clean typing from up to 3.7 % to 0 on every pair and layout (with noisy taps, at most 0.28 %). The biggest gain is the owner's pair, Hinglish
  typed on the English layout (KSR 20.7 to 34.3 %, n1 WER 4.92 to 1.03 %, completion after two letters 24 to 49 %).
* On the Spanish and French layouts next-word top 3 goes from 1 to 2 % to 22 to 24 %: those languages ship no next-word
  data, and the English words of the message now get English next words.
* English alone, with a second language switched on: next word unchanged, completion 55.2 to 54.9 and 54.8 %, KSR 40.2 to 40.0 % (Hinglish) and 39.8 % (French),
  n1 WER unchanged, n2 WER +0.09 and +0.13 points; no new false correction. This is the cost for a person who switched two
  languages on and writes one; with one language switched on nothing changes at all.

### How the tuning was chosen

`MixedTuning` (`KAON_MIXED_TUNE=1`), the tuning sets only, plus the English Common Voice tuning split typed with a second
language on (to see the cost for one language). Keystroke savings and n1 WER, mix on:

| configuration | Hinglish on EN | Hinglish on Hinglish | Spanish on EN | French on EN | English alone, + Hinglish | English alone, + French |
|---|---|---|---|---|---|---|
| off (0.1.13) | 20.0 / 4.22 | 31.9 / 1.18 | 25.2 / 4.15 | 23.8 / 3.14 | 34.7 / 0.92 | 34.7 / 0.96 |
| stay 0.8, lead prior 0.6 (first try) | 35.1 / 0.51 | 35.4 / 1.18 | 34.1 / 0.00 | 32.9 / 1.57 | 33.6 / 1.04 | 33.6 / 1.15 |
| stay 0.9 | 35.2 / 0.51 | 35.4 / 1.35 | 33.7 / 0.38 | 32.8 / 1.57 | 33.9 / 1.00 | 34.1 / 1.15 |
| stay 0.95, lead prior 0.75 | 34.9 / 0.51 | 35.0 / 1.35 | 33.3 / 0.38 | 32.4 / 1.57 | 34.5 / 0.92 | 34.4 / 1.15 |
| stay 0.8, rule 1 on the engine's score | 35.1 / 0.51 | 35.4 / 1.18 | 34.1 / 0.00 | 33.0 / 1.57 | 33.6 / 0.96 | 33.6 / 1.08 |
| **stay 0.8, layout stay 0.95, lead prior 0.75, rule 1 on the engine's score (shipped)** | 35.0 / 0.51 | 35.0 / 1.18 | 33.2 / 0.00 | 32.2 / 1.57 | 34.5 / 0.92 | 34.4 / 1.00 |

A single `stay` trades mixed messages against one language typed alone. The layout's own stay (0.95) keeps nearly all of the
mixed gain while one language typed alone loses 0.2 to 0.3 points of KSR instead of 1.1; judging rule 1 on the engine's score
removed most of the remaining false corrections of English typed alone. Also tried, no better: `guardMargin` 1.0, `leadMargin` 1.0, no
word pairs in the language judgement (`pairWeight` 0).

## Known limits

* At most three languages, and one alphabet at a time.
* Only English and Hinglish have next-word data; Spanish, French and German next words come from the user's own typing.
* A word that is spelled the same in two languages ("come", "sale", "pain") is judged by the sentence; at the start of a
  sentence the layout's language leads.
* A typo of one language that is a real word of another is left alone when it is about as likely as the correction
  (rule 1); the bar offers the correction.
* The first word of a sentence after a language change is judged with the previous sentence forgotten: each sentence starts
  with the layout's language leading.
* Contractions of other languages ("cest" -> "c'est") are not added; the French dictionary has no elided forms.
* Emoji keywords exist only for English.
* Turning the setting on or off takes effect from the next field the keyboard opens in.
