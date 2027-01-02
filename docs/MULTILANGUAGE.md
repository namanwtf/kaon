# Typing in several languages at once

Status: built. Settings > Languages and layouts > **Type in several languages at once** (`mix_languages`, on by default; off
types exactly as before). It acts only for a person with two or more languages of the same alphabet switched on; with one
language nothing changes (`OneLanguageMixExactTest`: whole sentences in English, Spanish, German, French and Hinglish typed
key by key, exact and with hurried-typing noise, give the same bar after every key and the same text with the mix on and
off). After 0.1.36 the switch is shown only while two such languages are in use (`showsMixSwitch`), where it changes
something; search finds it either way, and a choice made stays while it is hidden. This is what other keyboards call
suggesting in all your languages: there is no separate switch for suggestions and for corrections.

## The problem

Many people write in two or three languages and switch inside a sentence: "kal meeting hai at 5, don't be late yaar". Until
now Kaon suggested and corrected the words of the layout's language only. Typing "hai" on the English layout looked like a
typo of "hi"; "yaar" became "year"; the Hinglish words never reached the bar. Switching the layout on the globe key for every
other word is not how people type.

## Principles

1. Never make typing in one language worse to help another. With one language switched on, the mix does not exist (the same
   engine as before answers, `MixedLanguagesTest.aLanguageAloneGivesTheSameAnswersWithTheMixOnAndOff`); with the setting off,
   exactly as before.
2. Nothing is guessed silently: when two languages offer words that are close, both go on the bar and neither is applied.
3. Private and light: no network, no background work, no timer; no extra dictionary in memory (see "Memory and speed").

## Which languages are mixed

`KdicDictionaries.mixPartners`: the other switched-on layouts' languages, in the user's order, that are written in the same
alphabet as the layout on screen and have a dictionary, at most two (`MAX_MIX`), so three languages at most.

**German joins once the user types it** (`MixConfig.typedFirst`, `typedEvidence`). Many people switch a second layout on
and write one language. For them a mixed language must not cost the fixes of their own: on the English one-key typo sweep
("English typos that are words of the other language", below) Hinglish, Spanish, French and Italian cost 1 to 1.6 % of the
English fixes, but German 6 % (its short words are often one key from English ones: "habe" for "have", "auch" for "such",
"wird" for "word"). So a language that costs more than 2 % there, German alone today, is typed at once with another layout's
language only once the user's typing shows they write it: ten words or word pairs learned in it, which takes a few sentences
typed on its own layout. Once in, it stays while five are left (forgetting a word or two does not take it out and rebuild
the engines). This is worked out when learned data is read, learned or forgotten, never on a key; at the keyboard's start
the learned data of such a language is read before the engines are built, so they are built once, with it (in the
background: the typing thread never waits for that file; while the phone is not yet unlocked after a restart and the file
cannot be opened, nothing is tried again until it can). Until then it is kept as the previous version (0.1.17) keeps any other switched-on language (its words are not corrected,
nothing more): the bar, the corrections, what is learned and the space bar ("English", not "English · German") are those of
the setting off (with spatial and Careful auto-correct off, its dictionary is not even held).
The learned words are the user's own, kept on the phone; nothing new is stored to decide this. Measured on English typed
alone with each language also on, in "Results" below.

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
  (`calibrationOf`, computed once per dictionary content and cached, also across a release of the keyboard) is subtracted, so
  no language wins by counting more.

`context` runs the model over the sentence before the cursor (six words, `InputLogic.MIX_CONTEXT_WORDS`; two when the mix is
off, as before; a word cut off at the start of the text the field gave is not counted) and gives each language's share for the
next word. `languageOf` adds the word itself. The shares are worked out once per sentence position and reused for the bar,
the emoji question, the flick-up words and learning (`KdicSuggestionProvider.sharesOf`); a word pair is looked up in the
dictionary's binary pair table without spelling the followers out (`KdicDictionary.pairProbability`).

## Merging the suggestions

Every language's engine is asked (each its own dictionary, learned words and next-word pairs; the taps are scored once per
engine on the same keys), and `LanguageMix.merge` puts the answers on one scale: the engine's score (Zipf points, minus edits,
plus pairs) minus the calibration, plus log10 of the language's share. A word several languages offer ("time" is English and
Hinglish) adds their probabilities. The bar shows the best three; the typed word stays first as always.

**Auto-correct** (the rules in `merge`). Both sides of every comparison are on one scale: a word's frequency (Zipf) plus the
log10 of its language's share in the sentence; a correction counts less by the fixed cost of the slip that turns it into
what was typed: `slipCost` (1.5) times the engine's cost table for that kind of slip (`EditCosts`: a neighbouring key 0.5, as
the first letter 0.75, any other key 1.2, two letters swapped 0.4, a letter left out 0.85, one too many 1.1). So "jis" for
"his" costs 1.1 and "yaar" for "year" (A is nowhere near E) 1.8. Where a language has next-word pairs, a side's pair with the word
before counts too (`guardPairWeight` 0.5, as in the language judgement): "wege" after "they" is a slip of "were" ("they
were" is a common pair), not German "wegen". The engine's own score is not compared with a frequency (it
carries completion penalties, word pairs and the taps, on another scale).

1. A typed word that is a word of another language is not turned into this language's word unless the correction is more
   likely than it by more than `guardMargin` (0.5). "hai", "yaar", "mujhe", "bahut" stay on the English layout; "teh",
   "tomorow", "becuase" are still fixed, and so are English one-key slips that happen to be Hinglish or German words ("jis"
   -> "his", "beej" -> "been", "rhe" -> "the", "verh" -> "very"). A change of case only (German "hand" -> "Hand") is blocked
   when the other language spells the word as typed.
2. A correction is applied only when no word another language offers on the bar is within `leadMargin` (0.5) of it, on the
   same scale; two close corrections from two languages cancel and both are shown.
   A word another language keeps as typed (the "-" entries of its shorthand table: Hinglish "toh", "yaar", "bhai", "arre")
   is never corrected, the shorthand setting on or off: "sounds good toh" keeps "toh" (the previous version kept it too, as a word of an
   enabled language), where the sentence alone would make it "tho". Only a correction the user taught changes it, not a word
   they once picked from the bar ("tho"), which the engines also mark as theirs. An entry the layout's language has too
   ("lol", which Hinglish takes from English) is the layout's and follows the shorthand setting, as with one language.
3. A word the user taught any language of the mix (typed often enough to be learned: "nahii", "holaa") is never corrected,
   except by a correction the user taught (the user's own pair). A dictionary word the user picked or typed before, which
   the engine boosts and also marks as the user's, is not such a correction: it does not change a word they taught.
4. An accent the user typed stays when the word as typed is a word of another language of the mix (after 0.1.36,
   `LanguageMix.dropsTypedAccent`): with Spanish and French both on, "qué", "sí", "tú" are Spanish and not French "que",
   "si", "tu" (an accent takes a long press on most layouts; it is no slip). Only a correction that takes away or changes a
   typed accent, and nothing else, is held back; it stays on the bar. With two languages this changed nothing on the bench;
   with three (Spanish + English on English, French also on) it took false corrections of clean typing from 0.50 % to 0.12 %
   and n1 WER from 1.61 to 1.24 % (the three "qué" of that set).
5. English contractions typed without the apostrophe ("dont", "im", "cant") follow the English rule only on an English
   layout; on a French or German layout "dont" and "im" are that language's words and are left alone.

The user's own fixes apply as with one language. A correction they taught works after an elided article too ("l'..."), and
its use is counted in the layout's dictionary, where the pair is kept. Chat shorthand ("tc" -> "take care") is the
layout's language's, and another language's only while the sentence is in that language: a Hinglish shorthand "rhe" does
not stop "rhe" -> "the" in an English sentence, nor push the English words off the bar ("mt", "tk"). Shorthand is never
expanded by itself, in any language of the mix: another language's engine does not auto-correct a word of its own
shorthand table ("mjhe" -> "mujhe", "krna" -> "karna" at the start of a sentence or after English words), also when the
user once picked the full form from the bar: the word is left as typed. With the shorthand setting off, the languages'
engines correct as they do alone.

**Next words** follow the sentence: every language's pairs after the last word, weighed by the language shares, so after
"mujhe" the Hinglish followers lead and after "see" the English ones. A bar the pairs do not fill is topped up from the
likeliest language. Only English and Hinglish ship next-word data; for the other languages the pairs come from what the
user typed.

## The rest of the keyboard, word by word or sentence by sentence

| part | rule | why |
|---|---|---|
| space bar | the layout's language, then the others in the quieter second part: "English · Hinglish"; TalkBack reads "English, also Hinglish". It does not change from word to word. The others are the ones the bar and auto-correct use (`mixPartners`): none in a password or no-suggestion field or with both suggestions and auto-correct off (auto-correct alone still mixes, so the others are shown), none whose dictionary could not be read, German not before the user types it. The label is set when the keyboard opens and changes only when the languages used change (a dictionary read later), not on every answer from the background. | The label says what the keys type now. A label that flickers with every guess would distract and would read as a layout switch that did not happen. |
| capitals | sentence capitals as before (the same rules in every Latin-script language); a word's own capitals come from the dictionary of the language the word is in ("Hand" only when German offers it and English does not spell it "hand"); case-folding uses that dictionary's locale (Turkish dotted I stays Turkish). | Per word: the capital of a German noun is part of the word, not of the sentence. |
| French spacing (space before ! ? ; :) | follows the language of the sentence (`provider.currentLanguage()`: the likeliest language of the sentence so far), not of the layout. | Per sentence: "merci !" in a French sentence typed on QWERTY, "great!" in an English sentence typed on AZERTY. |
| emoji suggestions | while a word is typed, its language is the sentence's (a prefix such as "de" or "con" says nothing); once it is finished, the word's own (`isOtherLanguageWord(..., finished)`). A word in another language than the layout's gets no emoji from the layout's language. English's emoji lists are in the APK; 13 more languages have theirs as a download ("Emoji in your languages", docs/EMOJI.md). So on the English layout, Hinglish "hai" no longer brings up the emoji of English "hi". | Per word once finished: an emoji keyed to an English look-alike is noise. |
| flick-up words on the keys | the words of the sentence's likeliest language (`setLanguageHint`); its engine is built once in the background from the dictionary the keyboard already holds (one build per language, not one per key), and dropped when that language is switched off. Until it is there, the layout's words are shown. | Per sentence: the keys complete the word being typed, which is in the sentence's language. |
| swipe typing | decodes the layout's language only; the other languages' words are not swiped. A swiped word is learned into the language the sentence puts it in, like a typed one, and replacing it from the bar takes back what it taught that language. | The swipe decoder searches one dictionary's word shapes; searching two would double its time per gesture. |
| learned words | a new word goes to the user dictionary of the language it is judged to be in (`learningLanguage`); a word the user taught in one language is not offered in another. "Forget this word" removes it from every switched-on language of the same alphabet while the setting is on (also one not mixed at the moment: the mix changes as languages join it; for a language whose learned words were not read yet this session nothing is read on the press: its file drops the word when it is read, or at a later save, in the background once the file can be opened; the note is kept until then, also through a memory trim. The same now holds for any removal made while a language's file is held or not read yet, with the setting off too: Forget, a slip unlearned or a correction removed survives a memory trim before the file can be read, where the word used to come back) (from another language only where the user taught it the word: forgetting "the" leaves Hinglish's own corrections into "the" alone); with it off, from the layout's language only, as before (a word learned into another language while the setting was on stays there once it is off; forgetting it on that language's layout removes it). A correction the user undid is remembered for the layout's language (it is about the keys). A typo fixed by hand is taken back from the dictionary that counted it: the language it was learned into. | Per word: a Hinglish word learned on the English layout belongs to Hinglish, where it is offered on either layout. |
| fields that do not learn | unchanged: password, incognito and "do not learn" fields learn nothing, in any language. | |

## Memory and speed

The mix holds **no extra dictionary**: the other same-alphabet languages' dictionaries are already held next to the main one
while spatial auto-correct is on (the default; `KdicDictionaries.MAX_OTHERS` = 3, `heldCount()` at most 4, tested). The mix
adds one engine per partner language (its caches) and that language's learned words, built when the first field opens, freed
with the keyboard; the flick-up words add one engine per partner when first used. Each key costs one engine query per language.

Measured by `MixedBenchTest` (desktop JVM, 4 cores; a phone is slower, the ratio is what carries over):

| keyboard | heap held, mix off (as before) | heap held, mix on |
|---|---|---|
| English alone | 1.4 MB | 1.4 MB |
| English + Hinglish | 2.1 MB | 2.1 MB |
| English + Spanish + French | 4.2 MB | 4.2 MB |

The heap held is the same within the noise of the measurement: the dictionaries dominate, and they are held either way. The
engines of the partner languages add up to about 0.1 MB. (Measured again after 0.1.36: the Spanish and French dictionaries
grew since the first delivery, 2.6 MB then; the mix still adds nothing measurable.) What a second or third language costs is
its dictionary, held while spatial auto-correct is on whether the mix is on or off: about 0.7 MB for Hinglish, 2.8 MB for
Spanish and French together.

**Loading and letting go.** The other languages' dictionaries are read with the layout's own, on the keyboard's loading
thread when a field starts (`KdicSuggestionProvider.preload`), never on the typing thread, and only when something uses them
(spatial or Careful auto-correct, or the mix); the engines are built there too, and again only when the languages in use or
a setting that changes them does. They are kept while the keyboard is hidden, as the layout's own dictionary is (showing the keyboard again
would otherwise read them again), and all of them are let go together when the system asks for memory while the keyboard is
not on screen (`onTrimMemory`, `KdicDictionaries.release`); nothing is read, timed or polled in the background.

**Per key.** The cost is one engine query per language: two languages cost about twice one, three about three times. The
mix's own work (the sentence's shares, merging, the emoji question) is a few microseconds: the shares are worked out once per
key and reused, a word pair is looked up without spelling words out, the calibration is computed once per dictionary. Mean
CPU time of one key, typing "tomorrow" after six English words (`MixedBench.perKey`, the review's measure), before
(a9ad09e4, the first delivery) and after:

| keyboard | mix off, before | mix off, after | mix on, before | mix on, after | emoji question, before | after |
|---|---|---|---|---|---|---|
| English + Hinglish | 347 µs | 339 µs | 718 µs | 637 µs | 31.5 µs | 2.2 µs |
| English + Spanish + French | 337 µs | 321 µs | 1138 µs | 981 µs | 26.0 µs | 1.9 µs |

(Before and after measured one after the other on the same machine; the bench's own run is the table after the next
paragraph.) Of a mixed key's time with two languages, the English engine takes about 330 µs, the Hinglish one about 300, the
mix about 5. The whole key, as the keyboard runs
it (typing logic, the bar, the flick-up words and the emoji question; `Typist(wholeKey = true)`), p95 on the evaluation text:
about 0.5 to 0.6 ms with the mix off and 0.9 to 1.2 ms with it on (the "whole key p95" column); on the first delivery's code
the same measure was 1.1 to 1.8 ms with it on.

| keyboard | suggest, mix off (as before) | suggest, mix on | emoji question, mix on |
|---|---|---|---|
| English + Hinglish | 352 µs | 951 µs | 3.0 µs |
| English + Spanish + French | 393 µs | 1408 µs | 2.6 µs |

## Results (Kaon Bench, "Several languages at once")

`MixedBenchTest` (`./gradlew kaonBench`, or `KAON_MIXED_BENCH=1`), the evaluation sets only (written separately from the
tuning sets and never used to choose anything), the same simulated typist and touch noise as the main tables. "off" is
the previous version (0.1.17): both languages switched on, the layout's language typed, the other only keeping its words from being corrected
(spatial auto-correct's guard).

| text | words | mix | next word top 1 | next word top 3 | completion after 2 letters, top 1 | top 3 | keystrokes saved | false corrections, clean typing | WER after n1 | n1 fixed | n1 false | WER after n2 | n2 false | WER after n3 | suggest p95 | whole key p95 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Hinglish + English, on English (QWERTY) | 1429 | off (as before) | 7.1 % | 12.7 % | 21.2 % | 26.2 % | 21.5 % | 4.34 % | 5.46 % | 46.5 % | 3.97 % | 20.08 % | 3.17 % | 6.58 % | 785 µs | 634 µs |
| Hinglish + English, on English (QWERTY) | 1429 | on | 11.2 % | 19.9 % | 38.4 % | 48.3 % | 33.7 % | 0.00 % | 1.05 % | 65.1 % | 0.00 % | 11.97 % | 0.00 % | 2.31 % | 1525 µs | 1026 µs |
| Hinglish + English, on Hinglish | 1429 | off (as before) | 8.3 % | 15.5 % | 32.4 % | 45.5 % | 29.7 % | 0.00 % | 1.33 % | 56.8 % | 0.00 % | 13.79 % | 0.00 % | 3.43 % | 742 µs | 607 µs |
| Hinglish + English, on Hinglish | 1429 | on | 9.5 % | 17.3 % | 39.5 % | 49.6 % | 33.2 % | 0.00 % | 1.19 % | 61.4 % | 0.00 % | 11.97 % | 0.00 % | 3.57 % | 1416 µs | 1030 µs |
| Spanish + English, on English (QWERTY) | 805 | off (as before) | 11.4 % | 23.0 % | 31.2 % | 37.5 % | 27.7 % | 1.49 % | 2.73 % | 45.5 % | 1.28 % | 18.14 % | 1.07 % | 6.71 % | 862 µs | 613 µs |
| Spanish + English, on English (QWERTY) | 805 | on | 12.8 % | 24.5 % | 34.8 % | 42.0 % | 34.3 % | 0.00 % | 1.37 % | 50.0 % | 0.00 % | 12.92 % | 0.00 % | 4.47 % | 1765 µs | 1434 µs |
| Spanish + English, on Spanish | 805 | off (as before) | 2.0 % | 4.0 % | 18.1 % | 24.7 % | 18.6 % | 0.12 % | 1.61 % | 45.5 % | 0.13 % | 15.78 % | 0.17 % | 3.98 % | 770 µs | 847 µs |
| Spanish + English, on Spanish | 805 | on | 12.8 % | 24.6 % | 34.5 % | 43.5 % | 34.4 % | 0.00 % | 1.12 % | 59.1 % | 0.00 % | 10.06 % | 0.00 % | 3.23 % | 1585 µs | 1569 µs |
| French + English, on English (QWERTY) | 764 | off (as before) | 9.7 % | 20.5 % | 30.4 % | 37.0 % | 26.0 % | 1.70 % | 1.96 % | 52.9 % | 0.94 % | 18.32 % | 0.55 % | 5.37 % | 820 µs | 955 µs |
| French + English, on English (QWERTY) | 764 | on | 11.6 % | 24.6 % | 35.0 % | 44.2 % | 34.8 % | 0.00 % | 0.79 % | 64.7 % | 0.00 % | 13.87 % | 0.00 % | 3.40 % | 1698 µs | 1374 µs |
| French + English, on French | 764 | off (as before) | 2.5 % | 5.5 % | 22.5 % | 30.0 % | 21.1 % | 0.00 % | 1.83 % | 36.4 % | 0.00 % | 16.23 % | 0.00 % | 5.63 % | 1052 µs | 889 µs |
| French + English, on French | 764 | on | 8.9 % | 24.5 % | 34.3 % | 44.2 % | 35.0 % | 0.00 % | 1.18 % | 59.1 % | 0.00 % | 11.65 % | 0.00 % | 4.45 % | 1640 µs | 1408 µs |
| German + English, on English (QWERTY) | 780 | off (as before) | 11.5 % | 21.9 % | 33.4 % | 39.6 % | 27.3 % | 1.92 % | 3.85 % | 28.6 % | 1.98 % | 19.10 % | 1.96 % | 6.67 % | 1131 µs | 927 µs |
| German + English, on English (QWERTY) | 780 | on (not typed yet: not mixed) | 11.5 % | 21.9 % | 33.4 % | 39.6 % | 27.3 % | 1.92 % | 3.85 % | 28.6 % | 1.98 % | 19.10 % | 1.96 % | 6.67 % | 929 µs | 1116 µs |
| German + English, on English (QWERTY) | 780 | on, once typed | 12.8 % | 24.6 % | 40.1 % | 48.1 % | 36.0 % | 0.00 % | 1.79 % | 33.3 % | 0.00 % | 14.36 % | 0.00 % | 4.36 % | 2055 µs | 1761 µs |
| German + English, on German | 780 | off (as before) | 2.1 % | 4.2 % | 23.0 % | 30.5 % | 21.9 % | 0.26 % | 3.85 % | 39.1 % | 0.27 % | 24.23 % | 0.00 % | 5.90 % | 1109 µs | 729 µs |
| German + English, on German | 780 | on | 12.4 % | 24.6 % | 38.6 % | 48.1 % | 35.6 % | 0.00 % | 2.82 % | 52.2 % | 0.00 % | 18.21 % | 0.00 % | 4.49 % | 1865 µs | 1588 µs |
| Spanish + English, on English (QWERTY), French also on | 805 | off (as before) | 11.4 % | 23.0 % | 31.2 % | 37.5 % | 27.7 % | 1.49 % | 2.86 % | 39.1 % | 1.15 % | 17.64 % | 1.04 % | 4.84 % | 909 µs | 959 µs |
| Spanish + English, on English (QWERTY), French also on | 805 | on | 12.8 % | 24.5 % | 33.3 % | 40.4 % | 33.7 % | 0.12 % | 1.24 % | 60.9 % | 0.13 % | 13.66 % | 0.17 % | 2.61 % | 2993 µs | 2112 µs |
| English (Kaon text), Hinglish also on | 2333 | off (as before) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.94 % | 71.8 % | 0.00 % | 6.30 % | 0.00 % | 1.11 % | 817 µs | 730 µs |
| English (Kaon text), Hinglish also on | 2333 | on | 14.4 % | 27.3 % | 43.9 % | 54.9 % | 40.0 % | 0.00 % | 0.94 % | 71.8 % | 0.00 % | 6.34 % | 0.00 % | 1.24 % | 1422 µs | 1331 µs |
| English (Kaon text), French also on | 2333 | off (as before) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.90 % | 69.6 % | 0.00 % | 7.12 % | 0.00 % | 1.67 % | 764 µs | 588 µs |
| English (Kaon text), French also on | 2333 | on | 14.3 % | 27.1 % | 43.7 % | 54.8 % | 39.8 % | 0.00 % | 0.90 % | 69.6 % | 0.00 % | 7.59 % | 0.00 % | 1.67 % | 1631 µs | 1537 µs |
| English (Kaon text), Spanish also on | 2333 | off (as before) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.51 % | 82.6 % | 0.00 % | 7.46 % | 0.00 % | 2.10 % | 743 µs | 648 µs |
| English (Kaon text), Spanish also on | 2333 | on | 14.3 % | 27.1 % | 43.7 % | 54.6 % | 39.8 % | 0.00 % | 0.51 % | 82.6 % | 0.00 % | 7.54 % | 0.00 % | 2.19 % | 1752 µs | 1487 µs |
| English (Kaon text), German also on | 2333 | off (as before) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.77 % | 76.6 % | 0.00 % | 8.06 % | 0.00 % | 1.71 % | 790 µs | 713 µs |
| English (Kaon text), German also on | 2333 | on (not typed yet: not mixed) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.77 % | 76.6 % | 0.00 % | 8.06 % | 0.00 % | 1.71 % | 741 µs | 701 µs |
| English (Kaon text), German also on | 2333 | on, once typed | 14.3 % | 27.1 % | 43.2 % | 54.4 % | 39.9 % | 0.00 % | 0.77 % | 76.6 % | 0.00 % | 8.32 % | 0.00 % | 1.84 % | 1590 µs | 1368 µs |
| English (Kaon text), Italian also on | 2333 | off (as before) | 14.3 % | 27.1 % | 44.1 % | 55.2 % | 40.2 % | 0.00 % | 0.39 % | 87.3 % | 0.00 % | 6.82 % | 0.00 % | 1.67 % | 825 µs | 702 µs |
| English (Kaon text), Italian also on | 2333 | on | 14.3 % | 27.1 % | 43.4 % | 54.6 % | 39.7 % | 0.00 % | 0.39 % | 87.3 % | 0.00 % | 6.94 % | 0.06 % | 1.67 % | 1734 µs | 1371 µs |

Run after 0.1.36, with a German + English set (113 messages written for Kaon, CC0, the tuning set first) and a row with
three languages switched on, and the top 1 columns. Speed columns: other builds ran on the same machine, so the microseconds
are noisy; the ratio of mix on to mix off, about 2 with two languages and about 3 with three, is what carries over (a
whole key p95 of about 1.3 to 1.5 ms with two languages and 2.1 ms with three on this machine, 0.7 ms with the mix off). German is not mixed until the user types it (see "Which languages are mixed" in
MULTILANGUAGE.md): "on (not typed yet)" is what an English typist with the German layout switched on gets, "on, once typed"
what someone who also writes German gets.

* Mixed messages: keystroke savings +3.5 to +15.9 points, the committed word error rate at n1 down by 0.1 to 4.4 points,
  false corrections of clean typing from up to 4.34 % to 0 on every pair and layout, and none with noisy taps (n1, n2). The
  biggest gain is the owner's pair, Hinglish typed on the English layout (KSR 21.5 to 33.3 %, n1 WER 5.46 to 1.05 %,
  completion after two letters 26 to 48 %).
* German + English (after 0.1.36): on the German layout KSR 21.9 to 35.6 %, n1 WER 3.85 to 2.82 %, next word top 3 4.2 to
  24.6 %, false corrections 0.26 % to 0. On the English layout German is not mixed until the user types it (exactly as
  off); once typed, KSR 27.3 to 36.0 %, n1 WER 3.85 to 1.79 %, completion after two letters top 1 33.4 to 40.1 %, false
  corrections 1.92 % to 0.
* Three languages switched on, two in the message (Spanish + English on English, French also on): KSR 27.7 to 33.7 %
  (34.3 % with two), n1 WER 2.86 to 1.24 % (1.37 % with two); false corrections 1.49 % to 0.12 % (one: "hace" at the start
  of a message became "have", a common word of either language one key apart). The third language costs little accuracy
  and about one more engine query per key.
* Top 1 (after 0.1.36): next word 7.1 to 11.2 % for Hinglish on English, 2.0 to 12.8 % on the Spanish layout; completion
  after two letters top 1 21.2 to 38.4 % for Hinglish on English. English alone with a second language on: next word top 1
  unchanged (14.3 %), completion top 1 44.1 % to 43.2-43.9 %.
* On the Spanish and French layouts next-word top 3 goes from 1 to 3 % to 21 to 23 %: those languages ship no next-word
  data, and the English words of the message now get English next words.
* English alone, with a second language switched on (Hinglish, French, Spanish, Italian; German once typed): next word
  unchanged, completion 55.2 % to 54.4-54.9 %, KSR 40.2 % to 39.7-40.0 %, n1 WER unchanged, n2 WER +0.08 to +0.47 points;
  no false correction of clean typing, one with Italian at n2 (0.06 %). With German switched on but not typed yet, exactly
  as the setting off. This is the cost for a person who switched two languages on and writes one; with one language
  switched on nothing changes at all.
* The evaluation sets were enlarged with the review (Hinglish 133 to 180 messages, Spanish 79 to 114, French 79 to 115), the
  new messages written before any result on them was seen; the first delivery's numbers above it are not comparable. With
  the second review Hinglish grew to 205 messages: chat shorthand as people type it ("mjhe", "krna", "nhi", "pta") and
  "toh" after English words, also written first. The setting off changes 4.34 % of those clean words (it was 3.85 %), the mix none.

### English typos that are words of the other language

`MixedBench.typoSweep`: every English word of three letters or more in the Common Voice evaluation text (`cv_en.txt`, never
used for tuning), with one letter replaced by a neighbouring key on QWERTY, where the result is not an English word but is a
word of the other language ("the" -> "rhe", Hinglish; "were" -> "wege", German), typed after the words before it in its
sentence on the English layout with the other language on. Fixed means the keyboard's automatic correction is the meant
word. The mix should cost none of the fixes the setting off makes; `MixedBenchTest` fails if, once mixed, it loses more than one
above what it loses now, per language (5, 4, 5, 29, 5 fixes, net or not), or if German not typed yet loses any. The first
five rows are with every language mixed (as for a user who writes it); the last is German as shipped for an English typist.

| other language on | English one-key typos that are its words | fixed, mix off (as before) | fixed, mix on | lost | gained |
|---|---|---|---|---|---|
| hi_latn_qwerty | 1267 | 269 | 265 | 4 | 0 |
| es_qwerty | 1214 | 287 | 284 | 3 | 0 |
| fr_azerty | 1586 | 320 | 316 | 4 | 0 |
| de_qwertz | 1450 | 452 | 425 | 29 | 2 |
| it_qwerty | 1133 | 249 | 245 | 4 | 0 |
| de_qwertz, not typed yet (as shipped) | 1450 | 452 | 452 | 0 | 0 |

The first delivery lost 116 of 268 Hinglish fixes on this sweep (the review's count, on its own text): a Hinglish shorthand
cancelled the English correction, and rule 1 compared the engine's score with a frequency. What is lost now is a typo that is
also a common word of the other language, about as likely in the sentence as the fix ("auch" for "such", "habe" for "have",
"ise" for "use"): 1 to 1.6 % of the fixes with Hinglish, Spanish, French and Italian, 6 % with German, whose short words are
often one key from English ones. With the second review the word pairs count in rules 1 and 2 ("they were", "no such"):
the fixes lost went from 4, 3, 6, 37, 6 to 4, 3, 4, 28, 4 (Hinglish, Spanish, French, German, Italian).

### How the tuning was chosen

`MixedTuning` (`KAON_MIXED_TUNE=1`), the tuning sets only, plus the English Common Voice tuning split typed with a second
language on (to see the cost for one language). Keystroke savings and n1 WER, mix on:

| configuration | Hinglish on EN | Hinglish on Hinglish | Spanish on EN | French on EN | English alone, + Hinglish | English alone, + French |
|---|---|---|---|---|---|---|
| off (as before) | 20.0 / 4.22 | 31.9 / 1.18 | 25.2 / 4.15 | 23.8 / 3.14 | 34.7 / 0.92 | 34.7 / 0.96 |
| stay 0.8, lead prior 0.6 (first try) | 35.1 / 0.51 | 35.4 / 1.18 | 34.1 / 0.00 | 32.9 / 1.57 | 33.6 / 1.04 | 33.6 / 1.15 |
| stay 0.9 | 35.2 / 0.51 | 35.4 / 1.35 | 33.7 / 0.38 | 32.8 / 1.57 | 33.9 / 1.00 | 34.1 / 1.15 |
| stay 0.95, lead prior 0.75 | 34.9 / 0.51 | 35.0 / 1.35 | 33.3 / 0.38 | 32.4 / 1.57 | 34.5 / 0.92 | 34.4 / 1.15 |
| stay 0.8, rule 1 on the engine's score | 35.1 / 0.51 | 35.4 / 1.18 | 34.1 / 0.00 | 33.0 / 1.57 | 33.6 / 0.96 | 33.6 / 1.08 |
| **stay 0.8, layout stay 0.95, lead prior 0.75, rule 1 on the engine's score (shipped)** | 35.0 / 0.51 | 35.0 / 1.18 | 33.2 / 0.00 | 32.2 / 1.57 | 34.5 / 0.92 | 34.4 / 1.00 |

With the review, rule 1 and rule 2 were put on one scale with a slip cost (`slipCost`), chosen on the tuning sets and on
the same typo sweep run on the Common Voice tuning split (`tune_cv_en.txt`), never on the evaluation text. A fixed cost for
every slip did not work: low enough to keep the English fixes (0.5), it turned "yaar" into "year" and cost Spanish 1.5 %
false corrections; high enough for those (1.5), it lost 9 % of the German fixes and 6 % of the Hinglish ones. The cost of
the slip's kind (the engine's `EditCosts`, times `slipCost`) keeps both. Clean false corrections on the Hinglish and Spanish
tuning sets on English, and English fixes lost on the tuning sweep (Hinglish, Spanish, French, German, Italian):

| slip cost | false, Hinglish on EN | false, Spanish on EN | fixes lost |
|---|---|---|---|
| 0.5 for every slip | 0.51 % | 1.51 % | 4, 5, 2, 8, 2 |
| 1.0 for every slip | 0.34 % | 0.38 % | 6, 7, 4, 19, 4 |
| 1.5 for every slip | 0.17 % | 0.00 % | 13, 21, 25, 36, 8 |
| 1.25 x the slip's kind | 0.17 % | 0.38 % | 4, 5, 3, 15, 5 |
| **1.5 x the slip's kind (shipped)** | 0.00 % | 0.38 % | 6, 6, 4, 26, 7 |
| 1.75 x the slip's kind | 0.00 % | 0.38 % | 8, 7, 4, 30, 8 |

1.25 is not enough for "yaar" after an English word (a unit test); 1.5 is the least that keeps it. Not tuned (fixed by the
design, documented in the code): `LanguageMix.PINNED` (any value between the highest frequency score, about 8, and the
engines' rule scores, 100, gives the same answers), `LEARNED_ZIPF` (a learned word another language does not know counts as
a word of middling frequency), `KdicSuggestionProvider.MIX_EXTRA` (two more answers per language, so a word pushed down by
the other language can still be merged) and `InputLogic.MIX_CONTEXT_WORDS` (six words: the HMM forgets beyond about four).

With the second review, word pairs in rules 1 and 2 (`guardPairWeight`) and two ways to keep "toh" after English words
were tried on the same tuning sets and tuning sweep. Fixes lost on the tuning sweep (Hinglish, Spanish, French, German,
Italian). On the mixed tuning sets KSR and n1 WER did not change with any of them; with the pairs Hinglish n2 WER went from
11.99 to 11.82 %, and with the 30 % floor Spanish false corrections from 0.38 to 0 %:

| configuration | fixes lost |
|---|---|
| no pairs in rules 1 and 2 (the first review's) | 6, 6, 3, 26, 7 |
| pairs, rule 1 only | 6, 6, 3, 26, 7 |
| **pairs (0.5) in rules 1 and 2 (shipped)** | 6, 6, 3, 19, 7 |
| the typed word's language counts as at least 20 % of the sentence in rule 1 | 8, 9, 10, 43, 8 |
| ... and pairs | 8, 8, 10, 35, 8 |
| ... at least 30 %, and pairs | 18, 14, 11, 35, 8 |
| rule 1 also keeps the previous version's guard (a word of another language is not changed into one less than 0.5 more frequent) | 7, 8, 8, 41, 7 |
| ... and pairs | 7, 8, 8, 34, 7 |

So "toh" is kept by the shorthand table instead (rule 2 above): the "-" entries are the words a language keeps as typed, and
"toh" was added to Hinglish's; that costs no English fix.

A single `stay` trades mixed messages against one language typed alone. The layout's own stay (0.95) keeps nearly all of the
mixed gain while one language typed alone loses 0.2 to 0.3 points of KSR instead of 1.1; judging rule 1 on the engine's score
removed most of the remaining false corrections of English typed alone. Also tried, no better: `guardMargin` 1.0, `leadMargin` 1.0, no
word pairs in the language judgement (`pairWeight` 0).

## Known limits

* At most three languages, and one alphabet at a time.
* With "Next-word suggestions from the new language data" off, only English and Hinglish have next-word data, and the next
  words of the other languages come from the user's own typing; on (the default), every language with a table below has its
  own ("Next-word data of every language"). The results above were measured before those tables.
* A word that is spelled the same in two languages ("come", "sale", "pain") is judged by the sentence; at the start of a
  sentence the layout's language leads.
* A typo of one language that is a real word of another is left alone when it is about as likely as the correction
  (rule 1); the bar offers the correction. On the English one-key typo sweep (above) this costs 1 to 1.6 % of the English
  fixes the setting off makes with Hinglish, Spanish, French or Italian on, 6 % with German once the user types German: typos that
  are common words of the other language ("ise", "hace", "ine", "auch", "habe", "wird"). German is not mixed before.
* The other way round, a word of the other language that is one likely slip from a much more frequent word of the
  sentence's language can be corrected (none was on the evaluation sets); undoing it once keeps it, as with one language.
* Each key asks every language's engine: two languages cost about twice one, three about three times ("Memory and speed"). The merge
  itself costs a few microseconds.
* Swipe typing decodes the layout's language only.
* The first word of a sentence after a language change is judged with the previous sentence forgotten: each sentence starts
  with the layout's language leading.
* Contractions of other languages ("cest" -> "c'est") are not added; the French dictionary has no elided forms.
* Emoji suggestions in the typed-in-several-languages mix come from the layout's language only: with "Emoji in your
  languages" for it (docs/EMOJI.md) that language's, else English's on English layouts and none elsewhere.
* Turning the setting on or off takes effect from the next field the keyboard opens in.
* A word of another language typed without its accents at the end of a sentence in the layout's language ("see you
  manana") is offered on the bar with its accents ("mañana") but not applied: "manana" is also an English word, and the
  sentence is English. Inside a sentence in that language it is judged like any other word.
* The language estimate is per sentence, not per message (see above): a message of several sentences in the other
  language starts each sentence with the layout's language leading. Carrying it across sentences is not done, so that a
  person who writes one language at a time never pays for it.

## Next-word data of every language

Until 0.1.15 only English and Hinglish had a table of word pairs, so the other languages offered next words only from what the
user had typed before. Every shipped language with enough openly licensed text now has one (all but Malay and Filipino):
counted in Mozilla Common Voice sentences (CC0) and, where those are few, Universal Dependencies treebanks (CC BY-SA 4.0), with
the same rules as English (no offensive, sexual or identity word is ever offered unprompted) and more: no word of violence,
death or weapons, and no name of a person, party or ethnic group (a hand-written list for every language and, where the
text has capitals, any word it mostly capitalises, and after a first name any word it capitalises half the time), is offered
as a next word or sentence start; they still complete when typed. Words of religion, ethnic group or party get no next
words either, words of death, injury, weapons, crime, courts and the intimate body follow only one another, and a pair seen only in Wikipedia, parliament, news or scripture text is offered
only when its next word is one of the language's most frequent (`tools/dicts/curated/sensitive_langs.txt`). How they are built, their
sources and sizes: `tools/dicts/README.md` (step 7b) and `tools/dicts/ngrams/README.md`; what they do on held-out text:
docs/BENCHMARK.md ("Every language" and "Next-word data per language"). This is data only: the engine reads these tables
exactly as it reads the English one. With nothing typed, the flick-up keys of these languages show the followers of the previous word
(or the sentence starters) that make up at least 2 % of what follows it first and the language's most frequent words on the keys the table leaves empty, so they are
never empty after a word the table does not know. *Next-word suggestions from the new language data* (Settings, Typing, on
by default) off makes these languages read no pairs at all: the strip after a space, the ranking of suggestions and the flick-up
keys are exactly those of 0.1.15 (the engine is built on the dictionary without its pair section, `KdicDictionary.withoutPairs`;
`NextWordDataSettingTest`, `FlickFollowPreviousTest`). Hinglish had pairs before and the new data changed them: off, it reads
its pairs of 0.1.16 (`assets/dicts/older/hi-latn.kdp`, `KdicDictionaries.olderPairs`, less seven violent pairs). English uses its
pairs either way. With several languages typed at once, each language of the mix reads its pairs
by the same rule, on the bar and on the flick-up keys.

## Hindi in Latin letters, written in Devanagari

Status: built, opt-in. A layout of its own, **Hindi (Latin → देवनागरी)** (`hi_translit_qwerty`), added in Settings >
Languages and layouts like any other. Nothing changes for anyone who does not add it; the Hinglish layout (`hi_latn_qwerty`)
writes Hindi in Latin letters exactly as before (`HindiTransliterationTest.hinglishAndEnglishTypeAsBefore`, `everyOtherLayoutGetsExactlyWhatItGotBefore`).

### What it does

The keys are QWERTY with Latin letters, as on Hinglish. The words are Devanagari Hindi: "kya haal hai" gives क्या हाल है,
"namaste" नमस्ते, "mein" and "me" में, "nhi" नहीं. While a word is typed the bar shows the Latin word as typed first, then
the Devanagari words for it, best first. A space writes the best Devanagari word; backspace right after it brings the Latin
word back (as an undone auto-correct does), and a space then keeps the Latin word ("ok", "meeting" and names stay as typed when
the user wants them so); a tap on the Latin word on the bar keeps it the same way. A conversion is what every space does
here, so it shows no *Undo correction* chip and is not counted as a correction in the typing stats (backspace still takes it
back). A word that is not Hindi at all ("don't", digits) is left as typed, and so is a word of one letter that only the rules
could write ("k", chat for ok). Between words the bar offers the next Devanagari words of the Hindi dictionary, as on the
InScript layout. The flick-up words are empty on this layout for now. The full stop key
has the danda (।) first on long press, voice typing on this layout writes Devanagari, and emoji search uses the Hinglish
names (the search is typed on the Latin keys).

### Where the words come from

1. A table of Latin spellings to Devanagari words, `app/src/main/assets/translit/hi.tsv` (46,134 spellings, about 52,000
   pairs, 23,800 Devanagari words), built offline by `tools/dicts/build_translit.py`: the romanisations native speakers wrote
   for each word in [Dakshina](https://github.com/google-research-datasets/dakshina) (CC BY-SA 4.0), weighted by how often
   each spelling is used for the word, and by the word's frequency in the Hindi dictionary (wordfreq, CC BY-SA 4.0), so the
   common spelling wins ("hai" है before हैं, "mein" में); plus the chat spellings of the Hinglish word list
   (`tools/dicts/hinglish/chat_words.tsv`, CC0) and a short hand-written list of chat shorthand
   (`tools/dicts/hinglish/translit_extra.tsv`, CC0: "nhi", "bht", "pta", "kr", "kyu"). Up to 4 spellings per word and 4 words
   per spelling are kept. Left out, so they are never offered, completed, written by a space or swiped: offensive words (a word
   flagged in the Hindi dictionary, a word of `tools/dicts/offensive/hi.extra.txt`, the Devanagari form of a word of
   `offensive/hi.txt`, and any spelling the Hinglish dictionary flags as offensive: "chutiya", "gaand"), as on the Hinglish
   layout, where the rules still write such a word when it is typed in full; and fragments that are not words (one consonant
   with a virama, क्, व्, श्; a lone vowel with a nasal sign, एं, ओं, अं). Where chat writes a spelling for another word than
   the word list's frequencies say, a short list puts that word first ("usse" उससे, not उसे).
2. Rules (`prediction/.../translit/LatinToDevanagari.kt`) for a word the table does not have: longest match of the usual
   Latin spellings of consonants and vowels ("kh", "chh", "aa", "ee"), a virama between consonants, a final "a" as ा, a final
   "n" after a long vowel as an anusvara. "kaon" gives कओन, "naman" नमन. A rule word scores below a table word, so it leads only
   when the table has nothing. Until the table is read (a few tens of milliseconds after the layout opens) the rules offer
   words but a space writes none of them: they would write "kuch" as कुच and "nahi" as नही where the table has कुछ and नहीं.
   With no table at all (missing or damaged file) the rules' word is written.
3. Completions: a Latin prefix of two letters or more also offers the best table words of longer spellings ("namas" offers
   नमस्ते), ranked below exact matches and never written by a space.

The table is read when the layout is used, on a background thread, and kept only while it is in use: about 1.1 MB in memory,
freed when another layout is used or the keyboard is released, and read again when the layout comes back
(`TranslitTables.use`; a release never waits for a read in progress, and a late reader such as the swipe thread keeps nothing).
A lookup costs a few microseconds (`TransliterationTest.lookupsAreFast`). The APK grows by about 360 KB (the table compresses
to that; the debug APK grew by about 490 KB with the code).

### Learning

The layout learns into the Hindi (Devanagari) words, the same store as the InScript layout, and only Devanagari words: a
Latin word typed or kept is never learned as Hindi, and a pick of a Devanagari word for a Latin one is not a correction pair.
The usual rules hold: nothing is learned in password, private or incognito fields; an unknown word needs two sightings; a
word removed with a long press stays removed. A word of both scripts ("क्याh", a Latin letter typed onto a Devanagari word) is
never learned. A spelling the user picks for a Latin word ("gaye": गये rather than गए) comes first from then on; that learning
belongs to the Devanagari word, so it never lifts a word above one of the same spelling that is ten times more common (picking
डॉ for "dr" does not make "do" write डॉ in place of दो). A Devanagari word undone with backspace after a space, or passed
over by tapping the Latin word, is not written for that Latin word again (it stays on the bar), when *Careful auto-correct*
or *Learn from your corrections* is on, as for other auto-corrections; and the undone word is not counted as used either
way (a rules word such as कओन is never learned from a space the user took back).

### Swipe

Swiping works on the Latin keys: the swipe word list of this layout is the table's Latin spellings, weighted by their best
word (so no offensive word can be swiped: none is in the table). The swiped word is written in Devanagari (the Latin word and
the other choices on the bar). Measured on the held-out chat sentences (each Latin word swiped as written, synthetic strokes, Kaon Bench
"Swipe on the Indian-script layouts"): the swipe writes the right Devanagari word for 88.6 % of the words and
has it among the first three for 92.6 %; tapping the same Latin word and a space writes it for
93.8 %.

On the **InScript** layout a word is swiped through every key it is typed with, the vowel signs and the virama too, and a
letter on shift or a long press through its key ("Swipe through every key (Indian scripts)", Settings > Gestures, on after
0.1.39; off, a swipe reads the consonant keys only, as in 0.1.39); see "Swipe" under "The other Indian languages".

### Settings

Settings > Languages and layouts > *Hindi (Latin → देवनागरी)*, shown only while the layout is in use (search finds the two
switches either way):

* **Space writes the Devanagari word** (`translit_space`, on): off, a space keeps the Latin word and the Devanagari words are only
  offered on the bar, to tap.
* **Swipes write Devanagari** (`translit_swipe`, on): off, a swipe writes the Latin word, as on the Hinglish layout.

Both act only on this layout. *Auto-correct* does not change what the space does here (the space writes Devanagari even with
auto-correct off; the switch above is the one for that).

### Known limits

* The table holds the words of Dakshina's word lists and the most frequent words of the Hindi dictionary; a rarer word, an
  English loan word ("busy", "actually") or a name comes from the rules and may be spelled differently from the usual
  Devanagari spelling: tap the Latin word, or switch to InScript for it. On held-out sentences 96 % of the words are right
  first and 97 % among the first three (`TransliterationTest`); the misses were "ki", "busy", "intezaar", "darwaza",
  "janamdin", "chhata", "aayegi", "actually", "seriously".
* Words of one Devanagari letter with marks (है, में, हैं) are not learned (the store needs two letters), so a pick does not
  move them; the order of the table holds for them.
* Very short Latin words have more than one meaning ("ki" की or कि, "hai" है or हैं): the more frequent comes first, the
  other is one tap away.
* Typos in the Latin spelling are not corrected; a misspelt word goes through the rules.
* Several languages at once: this layout predicts Hindi only (the English words are kept as typed, not suggested).
* Not yet checked by native speakers.

## The other Indian languages

Status: built, opt-in, experimental (after 0.1.30). Nine more languages of India, each off until the user adds one of its
layouts in Settings, Languages; nothing changes for anyone who does not (the layouts of 0.1.30, their dictionaries and the
way they type are untouched).

| Language | Native-script layout | Latin-letters layout | Dictionary | Words | `.kdic` | Words of held-out text it has |
|---|---|---|---|---|---|---|
| Bengali | `bn_inscript` বাংলা (InScript) | `bn_translit_qwerty` Bengali (Latin → বাংলা) | wordfreq | 50 000 | 299 KB | 89.2 % |
| Marathi | `mr_inscript` मराठी (InScript) | `mr_translit_qwerty` Marathi (Latin → देवनागरी) | Wikipedia text | 50 000 | 338 KB | 86.2 % |
| Tamil | `ta_inscript` தமிழ் (InScript) | `ta_translit_qwerty` Tamil (Latin → தமிழ்) | wordfreq | 64 552 | 477 KB | 75.9 % |
| Telugu | `te_inscript` తెలుగు (InScript) | `te_translit_qwerty` Telugu (Latin → తెలుగు) | Wikipedia text | 65 000 | 458 KB | 80.3 % |
| Gujarati | `gu_inscript` ગુજરાતી (InScript) | `gu_translit_qwerty` Gujarati (Latin → ગુજરાતી) | Wikipedia text | 40 000 | 237 KB | 87.1 % |
| Kannada | `kn_inscript` ಕನ್ನಡ (InScript) | `kn_translit_qwerty` Kannada (Latin → ಕನ್ನಡ) | Wikipedia text | 65 000 | 476 KB | 79.0 % |
| Malayalam | `ml_inscript` മലയാളം (InScript) | `ml_translit_qwerty` Malayalam (Latin → മലയാളം) | Wikipedia text | 65 000 | 545 KB | 72.5 % |
| Punjabi (Gurmukhi) | `pa_inscript` ਪੰਜਾਬੀ (InScript) | `pa_translit_qwerty` Punjabi (Latin → ਪੰਜਾਬੀ) | Wikipedia text | 40 000 | 230 KB | 94.7 % |
| Urdu | `ur_standard` اردو (phonetic, right to left) | none | wordfreq | 22 188 | 111 KB | 89.4 % |

"Wikipedia text": wordfreq has no list for these languages, so the words are counted in the native-script Wikipedia text that
the Dakshina dataset ships (CC BY-SA 4.0; `tools/dicts/fetch_corpus.py`, `tools/dicts/corpus/`), and built like every other
dictionary (`tools/dicts/build_dicts.py`, `source="corpus"`). The last column is the share of the words of Dakshina's held-out
sentences (never counted) that the dictionary has; the Dravidian languages (Tamil, Telugu, Kannada, Malayalam) join many words
into one, so they get 65 000 words and still have fewer of a text's words. The nine files are 3.2 MB; they are not in the APK
but in each language's pack, downloaded when the language is added (see "Language packs" below).

**Native-script layouts.** InScript, as the Hindi one: the same key positions, each script's letters in the place of their
Devanagari counterparts (the Unicode blocks of the Indian scripts are parallel), a second form on shift (the aspirate, the
independent vowel), digits of the script on a long press of the top row (Tamil, Telugu, Kannada and Malayalam write ASCII
digits). Marathi is the Hindi InScript with Marathi's letters on its bottom row (ळ, ृ, ॅ, ॉ; ॲ of ॲप and ऍ on a long press
of ॅ). Malayalam's chillu letters are on a long press (ൻ also on shift of ന). On all eight InScript layouts (not the Hindi
one, which is as in 0.1.30) a long press of the virama gives the zero-width non-joiner and joiner (shown as ZWNJ and ZWJ),
which stay part of the word being typed: a word with one is not auto-corrected on space (the dictionaries have no joiners,
so a correction would only take it out), and a backspace into it makes all of it the word being typed again. Urdu is phonetic (each letter near the Latin key of its sound), right to left, with
no shift key and the rarer letters on a long press, as Arabic and Persian are; the harakat (zabar, zer, pesh, shadda, jazm,
do zabar, khari zabar) are on a long press of ء, drawn on a dotted circle. Every layout types at least 99.5 % of its
dictionary's words (`IndicLayoutsTest`). The layouts are marked experimental: none was reviewed by a native speaker.

**Latin letters, written in the script.** Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam and Punjabi also have a layout like
"Hindi (Latin → देवनागरी)": a QWERTY keyboard whose words are written in the language's script (`ime/Transliteration.kt`). It is
the same engine with each language's data: a table of Latin spellings (`assets/translit/<lang>.tsv`, built by
`tools/dicts/build_translit_indic.py` from the dictionary's words and the spellings native speakers wrote for them in
Dakshina) and rules for a word the table lacks (`assets/translit/<lang>.rules`, read by `IndicRules`; a few lines per
language: Bengali's typed "a" is the vowel sign া and its "o" the inherent vowel, its "y" the য-phala after a consonant ("kya" ক্যা) and য় after a vowel, Tamil's "n" is ந at the start of a word and ன
elsewhere, a Tamil word that ends in a consonant writes its pulli, Malayalam's "zh" is ഴ and a word ending in a consonant writes its virama (the chillu forms come from the table), Punjabi's "sh", "f" and "z" are ਸ਼ ਫ਼ ਜ਼ and its final "a" and "i" are ਾ and ੀ). Hindi keeps its own rules (`LatinToDevanagari`); written as a
rules file they give exactly the same words (`IndicTransliterationTest`). Everything said above for Hindi holds for these
layouts: the Latin word first on the strip, a space writes the best word ("Space writes the word in the script"), backspace
brings the Latin word back, swipes write the script ("Swipes write the script"), only words in the script are learned, with
the words of the native-script layout. Measured on 300 held-out sentences per language that native speakers romanised
(Dakshina's test split, not used for any table):

| Language | Words | A space writes the right word | Among the first three | Spelling in the table |
|---|---|---|---|---|
| Bengali | 3 508 | 73.8 % | 76.5 % | 76.9 % |
| Marathi | 2 666 | 73.7 % | 75.1 % | 75.2 % |
| Tamil | 2 636 | 62.1 % | 63.8 % | 57.5 % |
| Telugu | 2 802 | 61.7 % | 64.2 % | 62.0 % |
| Gujarati | 4 519 | 74.5 % | 80.0 % | 73.9 % |
| Kannada | 3 240 | 67.3 % | 68.3 % | 67.3 % |
| Malayalam | 2 390 | 50.6 % | 52.6 % | 51.9 % |
| Punjabi | 4 890 | 77.9 % | 82.4 % | 83.0 % |

These are Wikipedia sentences (long, formal, many names), so the numbers are lower than for chat; Hindi's held-out chat
sentences get 96 % (above), its Wikipedia ones were not measured. Malayalam is lowest: its words are long compounds, so
a whole word's Latin spelling is less often one a native speaker wrote before. A lookup takes about 10 to 20 µs; a table is 1.7 to 2.5 MB
of text (kept as 1.2 to 1.8 MB while its layout is in use, freed when another layout is used) and is read on a background
thread when a field starts on its layout. Malayalam's and Punjabi's Latin-letters layouts came later (their tables and rules
are only in the language-packs-2 packs, see "Language packs"); a Malayalam or Punjabi pack downloaded from language-packs-1
keeps its native-script layout and offers the two new files as an update.

### Swipe

Swipe typing works on both kinds of layout.

* **InScript** ("Swipe through every key (Indian scripts)", `swipe_indic_keys`, Settings > Gestures, on after 0.1.39): a word
  is drawn through every key it is typed with, the vowel signs (matras) and the virama too (किताब through क ि त ा ब), and a
  letter on shift or a long press is drawn through its key (भ through ब, आ through ा, ष through स). Up to 0.1.39 a swipe
  there read the consonant keys only and a word with a shifted letter (और, आप, भी, था) could not be swiped at all; off, it is
  exactly so again. On the held-out sentences (every word, synthetic strokes, with the sentence context of the pack; Kaon Bench,
  docs/BENCHMARK.md):

  | Language | Words | A swipe: 0.1.39 / now | Top-1: 0.1.39 (its own keys) / now | Now, top-3 |
  |---|---|---|---|---|
  | Hindi | 2067 | 47.0 % / 99.7 % | 23.9 % / **83.1 %** | 90.8 % |
  | Bengali | 2682 | 43.7 % / 98.9 % | 22.2 % / **78.5 %** | 86.2 % |
  | Marathi | 2622 | 41.4 % / 98.6 % | 19.0 % / **75.0 %** | 80.2 % |
  | Tamil | 2335 | 28.1 % / 99.8 % | 6.9 % / **51.0 %** | 59.1 % |
  | Telugu | 2502 | 57.2 % / 98.0 % | 25.1 % / **68.8 %** | 74.1 % |
  | Gujarati | 3044 | 40.6 % / 97.5 % | 17.4 % / **73.4 %** | 80.3 % |
  | Kannada | 2560 | 46.4 % / 98.2 % | 22.1 % / **66.9 %** | 71.2 % |
  | Malayalam | 2522 | 21.3 % / 98.3 % | 8.8 % / **56.6 %** | 60.0 % |
  | Punjabi | 3135 | 41.4 % / 99.8 % | 20.0 % / **84.0 %** | 90.5 % |

* **Latin letters**: the swipe words are the table's Latin spellings and the swiped one is written in the script, as for
  Hindi above (the same held-out sentences people romanised as the table above, each Latin word swiped as written):

  | Language | Words | The swipe writes the word | Among the first three | Tapped and a space |
  |---|---|---|---|---|
  | Hindi | 272 | **88.6 %** | 92.6 % | 93.8 % |
  | Bengali | 3508 | **67.5 %** | 72.4 % | 73.8 % |
  | Marathi | 2666 | **68.0 %** | 72.6 % | 73.7 % |
  | Tamil | 2636 | **53.3 %** | 57.2 % | 62.1 % |
  | Telugu | 2802 | **56.9 %** | 60.7 % | 61.7 % |
  | Gujarati | 4519 | **63.0 %** | 69.2 % | 74.5 % |
  | Kannada | 3240 | **58.7 %** | 63.4 % | 67.3 % |
  | Malayalam | 2390 | **50.0 %** | 53.3 % | 50.6 % |
  | Punjabi | 4890 | **72.9 %** | 77.9 % | 77.9 % |

Tamil and Malayalam stay lowest: their words are long and joined, so many are not in the dictionary, and a long path over
40 close keys is hard to draw and to read; tapping such a word is often quicker (the setting's description says so). Words that
differ only by a letter that shares a key (फ़ोन / फोन, a nukta; बारी / भारी) have the same stroke and are told apart by their
frequency and the sentence only. A two-key word between neighbouring keys (पर, कर) is a tap, as on every layout. The strokes
are synthetic: no recorded Indic swipes exist, and people's strokes read lower, as for every language
(swipe/docs/swipe-accuracy.md, "Swipe on the Indian-script layouts (after 0.1.39)").

### Known limits

* Next words come from a table in the language's pack (language-packs-2, see "Next-word tables of the language packs"), built
  from Common Voice sentences, the Dakshina Wikipedia text and Universal Dependencies treebanks; Tamil, Kannada and Malayalam
  gain little (their words join into long forms, so a pair repeats rarely). The scripts have no capitals to find names by:
  pairs with a name are dropped only through the hand-written sensitive and never-next lists.
* The dictionaries of Marathi, Telugu, Gujarati, Kannada, Malayalam and Punjabi come from Wikipedia: formal, with names and
  few chat words. Odia and Nepali are not added: wordfreq has no list for them, Common Voice has too little text (Odia about
  5 800 sentences, Nepali about 1 100, both CC0), Odia's only treebank (UD_Odia-ODTB) is a few hundred sentences and Nepali has
  none, Dakshina has neither, and the Wikipedia dumps (`dumps.wikimedia.org`) and the Wikipedia dataset files on the Hugging
  Face CDN (`us.aws.cdn.hf.co`) were refused by the build machine's network (checked again for language-packs-2).
* Offensive words are flagged from short hand-written lists; the open lists Kaon uses for other languages have none of
  these languages.
* Emoji names: the native-script layouts have CLDR's names in their language (`assets/emoji/names_<lang>.txt`); the
  Latin-letters layouts use the English ones (CLDR has no Latin-letter names for these languages).
* Typing in several languages at once mixes only languages of one script: Marathi with Hindi, Urdu with Arabic and Persian;
  the others have no partner.

**Nothing changes for a phone that does not use them.** A layout added after 0.1.30 (`ime/AddedLayouts.kt`) is followed
when Android switches to its subtype only if the user has switched it on in Kaon: Android can pick one of the new subtypes
for a system language that matched none in 0.1.30, and Kaon then stays on the layout it was on, as 0.1.30 did. The spell
checker treats a phone language whose layout is not switched on as 0.1.30 did (`KdicDictionaries.legacyScriptOf`): a Bengali
or Georgian phone with only English leaves its Latin words unchecked, a Marathi or Nepali one with Hindi checks Devanagari
words in Hindi (`SpellPlanCompatibilityTest` compares every answer with one recorded from 0.1.30). The automatic shift at a
sentence start is off on the eight new InScript layouts and on Georgian: a shifted key there is another letter, not a
capital (the Hindi InScript layout keeps 0.1.30's behaviour, where the shift at a sentence start types the second form of
the first key). Georgian words are not capitalised at a sentence start or as names (`CaseText.capitalizeFirst`,
`KdicDictionary.capitalise`): Mkhedruli has no capitals.

## More languages

Status: built, opt-in, experimental (after 0.1.30). Twelve more languages, each off until the user adds its layout in
Settings, Languages; nothing changes for anyone who does not.

| Language | Layout | Dictionary | Words | `.kdic` |
|---|---|---|---|---|
| Vietnamese | `vi_qwerty` Tiếng Việt (QWERTY) | wordfreq | 10 000 | 53 KB |
| Croatian | `hr_qwertz` Hrvatski (QWERTZ) | wordfreq, Serbo-Croatian (`sh`) | 50 000 | 253 KB |
| Bosnian | `bs_qwertz` Bosanski (QWERTZ) | the same `sh` | | |
| Serbian, Latin | `sr_latn_qwertz` Srpski (latinica) | the same `sh` | | |
| Serbian, Cyrillic | `sr_cyrillic` Српски (ћирилица) | `sh` in Cyrillic (`sr`) | 50 000 | 250 KB |
| Azerbaijani | `az_qwerty` Azərbaycanca (QÜERTY) | Common Voice | 23 383 | 148 KB |
| Uzbek (Latin) | `uz_qwerty` Oʻzbekcha (QWERTY, an apostrophe key) | Common Voice | 34 767 | 233 KB |
| Swahili | `sw_qwerty` Kiswahili (QWERTY) | Common Voice | 15 888 | 138 KB |
| Basque | `eu_qwerty` Euskara (QWERTY) | Common Voice | 16 977 | 113 KB |
| Galician | `gl_qwerty` Galego (QWERTY) | Common Voice | 24 513 | 170 KB |
| Welsh | `cy_qwerty` Cymraeg (QWERTY) | Common Voice | 19 177 | 143 KB |
| Georgian | `ka_qwerty` ქართული (phonetic) | Common Voice | 36 782 | 267 KB |
| Armenian | `hy_phonetic` Հայերեն (phonetic) | Common Voice | 43 916 | 310 KB |

The eleven files are 2.1 MB; they are not in the APK but in each language's pack, downloaded when the language is added (see
"Language packs" below).
"Common Voice": wordfreq has no list for these languages, so the words are counted in Mozilla Common Voice's sentence
collection (CC0; `tools/dicts/fetch_corpus.py`, `tools/dicts/corpus/`). These are a few hundred thousand to 1.6 million
words of read-aloud sentences per language, so the lists are smaller than those of wordfreq and miss many everyday words.

* **Croatian, Bosnian and Serbian** type with one dictionary: wordfreq's Serbo-Croatian list (`sh`), which holds Croatian,
  Bosnian and Serbian text in Latin letters. The three Latin layouts are the national QWERTZ with š đ č ć ž on their own
  keys, and share their learned words. Serbian in Cyrillic (`sr_cyrillic`, the national layout with љ њ џ) has its own
  dictionary, the same list written in Cyrillic letter for letter (`tools/dicts/build_dicts.py`, `SerbianCyrillic`); it is
  mixed only with the other Cyrillic languages. `KdicDictionaries.ALIASES` and `app/build.gradle.kts` map `hr`, `bs` and
  `sr-latn` to `sh`. A Serbian word in the ekavian form and its Croatian ijekavian form are both in the list. Where a prefix
  ends in n or d before j or ž the pair stays two letters (injekcija инјекција, konjunktura конјунктура, nadživeti
  надживети: a short list of word beginnings, `SPLIT`), and about 80 everyday Croatian words and forms Serbian does not use
  (tko, kruh, tjedan, glazba, the Croatian month names, ...: `CROATIAN_ONLY`) are left out of the Cyrillic list. That list is
  short: other words that are only Croatian can still be suggested in Cyrillic.
* **Vietnamese**: the tones are on a long press of the vowels (a: ă â à á ả ã ạ and the tones of ă and â; e and ê; i; o, ô and
  ơ; u and ư; y) and đ on a long press of d; with "Telex" on (after 0.1.33, below) letters typed after a word put them on it.
  wordfreq's list has 10 000 words because Vietnamese writes each syllable as a word.
* **Azerbaijani**: the national QÜERTY layout with ö ğ ı ə ç ş on their own keys; shift writes İ for i and I for ı.
* **Uzbek** (Latin): QWERTY with an apostrophe key for oʻ, gʻ and the tutuq belgisi ʼ, which the dictionary writes as `'`
  (o'zbek). Uzbek in Cyrillic is not added.
* **Georgian** has no capital letters: shift writes the seven letters of the shifted keys of the Georgian phonetic layout
  (ჭ ღ თ შ ჟ ძ ჩ), which are also on a long press; the capitals Unicode added in 2018 (Mtavruli) are not typed. **Armenian**
  (Eastern) is phonetic, with the rarer letters on a long press and its own full stop ։ on the period key.

Each layout types at least 99.5 % of its dictionary's words (`AddedLanguageLayoutsTest`, `MoreLanguagesTest`); none was
reviewed by a native speaker. Swipe typing works on the Latin and Cyrillic layouts (an accented letter folds onto its base
key, as in Polish). On the Georgian and Armenian layouts a swipe passes only the letter keys, so a word with a letter on shift
(Georgian: ჭ ღ თ შ ჟ ძ ჩ, in 37 % of the dictionary's words) or on a long press (Armenian: է և թ փ ձ ժ, 27 %) has to be
tapped. Kaon Bench (synthetic swipes of the 2 000 most frequent words that are a swipe, top 1 / top 3): Azerbaijani 96 / 99 %,
Georgian 95 / 99 %, Armenian 95 / 98 %, Basque 94 / 99 %, Galician 93 / 99 %, Uzbek 92 / 98 %, Swahili 92 / 98 %,
Croatian, Bosnian and Latin Serbian 90-91 / 97 %, Serbian Cyrillic 90 / 97 %, Welsh 89 / 98 %, Vietnamese 36 / 70 % (a swipe
cannot tell the tones apart: ma, má, mà, mả, mã and mạ are one path). The Kaon Bench numbers of every language of 0.1.30 are
unchanged.

### Vietnamese Telex

Status: built, opt-in (after 0.1.33). Settings, Languages, *Vietnamese*, "Telex" (`vietnamese_telex`, off; shown while the
Vietnamese layout is in use). Off, the layout types exactly as in 0.1.33. On, `ime/VietnameseTelex.kt` rewrites the word being
typed as each letter is tapped (`InputLogic.typeWordChar`, only on `vi_qwerty`):

| Keys | Gives | Keys | Gives |
|---|---|---|---|
| aa, ee, oo | â, ê, ô | s, f, r, x, j | sắc á, huyền à, hỏi ả, ngã ã, nặng ạ |
| aw, ow, uw | ă, ơ, ư | z | no tone |
| uow (uo + w) | ươ | w alone (tw) | ư (tư) |
| d after a first d (dd, or later: did) | đ as the first letter | the same key again | undoes it: aaa aa, ass as, ddd dd, ww w |

A tone goes on the vowel Vietnamese puts it on, the old way most text and the dictionary use: on the vowel with a mark (ơ of ươ),
the middle of three vowels, the second of two before a final consonant, else the first (hòa, thủy, toán, người); it moves as
letters follow (t o s a n: tó, tóa, toán), and typing it again after other letters takes it back (hoasns: hoans). After an undo
the rest of the word is typed as it is, so English words with doubled letters can be typed. A key changes the word only while
it can be one Vietnamese syllable (initial consonants from b, c, ch, d, đ, g, gh, gi, h, k, kh, l, m, n, ng, ngh, nh, p, ph, qu,
r, s, t, th, tr, v, x; at most three vowels; a final from c, ch, m, n, ng, nh, p, t): "string", "street", "facebook" stay as
typed (`VietnameseTelexTest`). The letters keep their case (VIEETJ: VIỆT). The word's tap positions are forgotten when a key
changes it (the corrections then use the keys' centres for that word); suggestions and corrections read the rewritten word.

Telex is off where Kaon makes no word on the strip: password, email, web address and no-suggestion fields type every letter
as itself (the field is typed letter by letter, without a word being composed, so nothing can rewrite it), with Telex on or off.

**Words of another language.** When a word Telex changed ends with a space or punctuation, it ends as typed if the keys are
a word of another language in use clearly more frequent there than Telex's word is in Vietnamese: by about 1.5 Zipf (48 on the
dictionaries' 0 to 255 scale), where a word the Vietnamese dictionary lacks counts as 0 (`SuggestionProvider.telexKeepsKeys`,
`InputLogic.finishWord`). Right after a word of that language (the word before, also across a sentence end but not a line
break, in plain ASCII letters and more frequent there than in Vietnamese) the bar drops to 1 Zipf below the Vietnamese word
(32), so a word neither dictionary knows, such as a name, stays as typed too. With English in use, "this", "is", "was",
"best", "boss", "yes" and "with" stay English (thí, í, ứa, bét, bos, ýe and ưith otherwise); "there", "these", "did" and "been"
stay English after an English word and give thể, thế, đi and bên alone; "sex", "cos" and "car" give sẽ, có and cả, and "dad"
gives đa. It happens only where a correction may be made: with auto-correct off, or on Enter, a paste or dictation, the word
shown is the word that goes in. A backspace right after brings Telex's word back, as after a correction, and a word typed
again after that is left alone. Only dictionaries already in memory count (the languages typed at once with Vietnamese, on by
default, or held for Careful or spatial auto-correct); nothing is read for it. Measured on the held-out sentences
(`cv_vi.txt`, 1,785 words; `cv_en.txt`, 3,548 words; each typed one sentence after another on the Vietnamese layout with
English in use): no Vietnamese word comes out as English, and 0.14 % of English words still change (names, sow to sơ, a lone
w to ư). A plain comparison (keys more frequent than Telex's word) loses 0.28 % of Vietnamese words (bên to been) and changes
1.55 % of English words (there to thể, these to thế, did to đi lead); counting the word before only within its sentence would
leave 0.68 % (sentences that start with There, These or As).

**Swipe** is not rewritten, by choice: a swiped word is a dictionary word and already has its marks (the decoder folds every
toned vowel onto its key, so one path stands for ma, má, mà, mả, mã, mạ and the strip offers them; above). Feeding a swipe
through Telex would read the path's letters as keys (a swipe over "viet" never contains a tone key), so Telex reads only tapped
letters and a word is either swiped or tapped; swipe typing is the same with Telex on or off. VNI (digits for the tones) is not
added.

### Not added

* Estonian, Albanian, Kazakh, Afrikaans, Irish and Maltese: wordfreq has no list for them and Common Voice has 1 500 to
  10 000 sentences each, too few for a dictionary. Kazakh and Albanian would be the next ones with a larger open source.
* Slovenian was already there (`sl_qwertz`).
* Thai: no open word list here, and Thai writes no spaces between words, so every feature that works word by word (the
  suggestions, learning, autocorrection, swipe) would need a word segmenter first.
* Korean, Japanese and Chinese: added later, with input of their own (composition, conversion), see docs/CJK.md.

### Known limits

* Their next-word tables are small where the text is (Vietnamese above all, see "Next-word tables of the language packs"), and
  Vietnamese has Telex but no VNI.
* Swipe on Georgian and Armenian misses the words with a shifted or long-press letter (above).
* The Common Voice lists are small (16 000 to 44 000 words) and come from sentences written for reading aloud.
* Offensive words are flagged from short hand-written lists (`tools/dicts/offensive/<lang>.extra.txt`).
* Emoji names and search keywords are CLDR's in each language (`assets/emoji/names_<lang>.txt`; Croatian, Bosnian, Serbian
  and Serbian in Latin letters each have their own), in the language's pack.

## Next-word tables of the language packs

Status: built (language-packs-2). The 20 dictionaries of the languages added after 0.1.30 get next-word pairs and sentence
starters like the languages of 0.1.30, built by the same tools (`tools/dicts/fetch_ngrams.py`, `tools/dicts/build_dicts.py`;
counts in `tools/dicts/ngrams/<lang>.tsv.gz`) from freely licensed text: Common Voice sentences (CC0), the native-script
Wikipedia text of Dakshina (CC BY-SA 4.0) for the Indian languages, and the Universal Dependencies treebanks of each language
(CC BY-SA or CC BY; listed in `assets/dicts/NOTICE.txt`, section 13). The pairs are filtered with the same sensitive,
never-next and never-unprompted lists, extended with hand-written entries for these languages.

The table is a file of its own, `<lang>.kdp` (header "KDPS", the CRC-32 of the dictionary it belongs to, the pairs section,
a CRC), so the dictionaries keep their language-packs-1 pins and a pack downloaded then still verifies. The keyboard reads the
file with its dictionary, on the background thread that loads it (one read of 17 to 285 KB; the pairs then live in the
dictionary's memory as for any built-in language). A table that does not match its dictionary, or is damaged, is left out and
the dictionary reads as before. The switch "Next-word suggestions in downloaded languages" (Settings › Typing, on) turns the
tables off: then the packs give exactly what 0.1.33 gave (`LanguagePackKeyboardTest.aPacksNextWordTableIsReadOnlyWhileItsSwitchIsOn`).

Measured on held-out sentences that no table counted (`tools/bench/make_heldout.py`, 300 Common Voice sentences per
language; Vietnamese 227, Serbian in Latin letters 296), without → with the table (`KaonBenchTest.languagesOnly`, the
native-script layout of each language); the results for the languages of 0.1.30 are the same in both runs:

| Language | Next word top 1 | Top 3 | Keystrokes saved | `.kdp` |
|---|---|---|---|---|
| Bengali | 0.6 → 8.3 % | 2.2 → 14.8 % | 27.4 → 30.9 % | 284 KB |
| Marathi | 1.2 → 7.7 % | 5.1 → 13.0 % | 24.8 → 27.6 % | 186 KB |
| Tamil | 0.7 → 1.8 % | 1.1 → 3.3 % | 19.9 → 20.7 % | 122 KB |
| Telugu | 1.2 → 4.0 % | 2.1 → 7.8 % | 26.7 → 28.4 % | 144 KB |
| Gujarati | 6.4 → 12.8 % | 10.4 → 19.6 % | 26.3 → 29.5 % | 164 KB |
| Kannada | 1.2 → 3.2 % | 4.0 → 6.9 % | 24.4 → 25.3 % | 144 KB |
| Malayalam | 1.3 → 3.0 % | 3.6 → 6.7 % | 22.8 → 23.7 % | 106 KB |
| Punjabi | 4.5 → 13.6 % | 9.2 → 24.9 % | 28.8 → 33.4 % | 252 KB |
| Urdu | 3.1 → 12.3 % | 10.6 → 24.7 % | 25.9 → 31.1 % | 225 KB |
| Vietnamese | 1.4 → 12.1 % | 2.9 → 20.8 % | 21.6 → 32.0 % | 17 KB |
| Croatian, Bosnian, Serbian (Latin) | 2.4 → 7.7 % | 9.2 → 15.1 % | 21.5 → 23.1 % | 38 KB |
| Serbian (Cyrillic) | 2.6 → 7.3 % | 9.9 → 15.6 % | 20.7 → 22.5 % | 38 KB |
| Azerbaijani | 2.9 → 12.1 % | 6.0 → 18.0 % | 33.1 → 37.4 % | 86 KB |
| Uzbek | 0.9 → 5.9 % | 2.3 → 9.7 % | 23.9 → 26.4 % | 118 KB |
| Swahili | 6.2 → 15.1 % | 13.9 → 25.6 % | 39.1 → 43.2 % | 107 KB |
| Basque | 2.6 → 10.0 % | 7.9 → 18.4 % | 29.5 → 32.7 % | 66 KB |
| Galician | 3.9 → 11.3 % | 10.9 → 21.6 % | 29.9 → 33.1 % | 118 KB |
| Welsh | 6.7 → 14.1 % | 10.2 → 22.5 % | 31.9 → 35.4 % | 120 KB |
| Georgian | 3.5 → 8.7 % | 4.9 → 13.7 % | 33.6 → 36.3 % | 94 KB |
| Armenian | 2.2 → 8.2 % | 6.2 → 13.7 % | 27.1 → 29.2 % | 125 KB |

Croatian, Bosnian and Serbian in Latin letters share one dictionary and one table (measured on Croatian sentences). The
tables stay under 300 KB each and 3 MB together (`NextWordDataTest.packTablesStayWithinTheirBudget`).

## Language packs

Status: built. The data of the 22 languages added after 0.1.30 (the nine Indian languages above with Urdu and Punjabi's
InScript, and the thirteen of "More languages") is not in the APK: it made the APK 8.6 MB bigger in 0.1.31 and 0.1.32 for
everyone, also for whoever never added one of them. Each language is a pack in Kaon's release `language-packs-2` (0.1.33
named `language-packs-1`, which had no next-word tables and no Malayalam or Punjabi Latin-letters files):

| What | Files |
|---|---|
| Its dictionary | `<lang>.kdic` (`sh.kdic` for Croatian, Bosnian and Serbian in Latin letters, one file for the three) |
| Its next-word table (from `language-packs-2`) | `<lang>.kdp` (`sh.kdp` for the three) |
| Its Latin-letters table and rules | `translit/<lang>.tsv` and `<lang>.rules` (the eight Indian languages with a Latin-letters layout) |
| Its emoji names | `emoji/names_<lang>.txt` |

Each file gzip compressed. The packs are 0.07 MB (Vietnamese) to 0.91 MB (Bengali) to download, 0.2 to 3.3 MB on the phone;
the 78 distinct files of the release are 8.6 MB (`language-packs-1`: 54 files, 5.8 MB).

| Pack | `language-packs-1` | `language-packs-2` | Pack | `language-packs-1` | `language-packs-2` |
|---|---|---|---|---|---|
| bn | 664 KB | 928 KB | vi | 61 KB | 76 KB |
| mr | 567 KB | 731 KB | hr, bs, sr-latn | 165-170 KB | 194-200 KB |
| ta | 701 KB | 808 KB | sr | 173 KB | 203 KB |
| te | 731 KB | 857 KB | az | 105 KB | 175 KB |
| gu | 605 KB | 745 KB | uz | 135 KB | 239 KB |
| kn | 686 KB | 809 KB | sw | 89 KB | 176 KB |
| ml | 295 KB | 787 KB (with its Latin-letters table) | eu | 77 KB | 127 KB |
| pa | 178 KB | 765 KB (with its Latin-letters table) | gl | 105 KB | 196 KB |
| ur | 110 KB | 296 KB | cy | 91 KB | 187 KB |
| ka | 153 KB | 229 KB | hy | 167 KB | 269 KB |

**A pack downloaded from `language-packs-1`** keeps working after the update: every file of that release keeps its pin
(`LanguagePackCatalogTest`), so its dictionary and emoji names still count as there, and a layout needs only those
(`LanguagePack.neededFor`: the next-word table never, a Latin-letters table only on a Latin-letters layout). Settings, Languages,
*Downloaded languages* then says "New for this language: next-word table, 0.3 MB to download" with Download, which fetches only
the missing files from the new release (`PackUpdateTest`); nothing is fetched by itself. Adding Malayalam's or Punjabi's new
Latin-letters layout over such a pack downloads their table first, as adding any language does. While `language-packs-2` is
not published, a file it adds is "not available yet": noted on the pack's row with Check again, never an error, and the pack
keeps typing; the files `language-packs-1` carries byte for byte come from there (docs/UPDATES.md, "Language packs from the
first release"), so a new language downloads and types as in 0.1.33 without its next-word table. A Latin-letters layout of
Malayalam or Punjabi added fresh then is "not available yet" and downloads nothing: its table, which only `language-packs-2`
has, is asked for first, before any file of the first release. A pack that cannot type keeps nothing of a download that ends
"not available yet" (what that download brought is deleted again). Only a failure of a file the layout needs stops a language
being added: a next-word table that does not come (not published, a server error, the network dropping) is noted on the row
with Try again or Check again, and the language is added and types without it. With "Next-word suggestions in
downloaded languages" off the table is neither downloaded nor offered. Deleting Croatian, Bosnian or Serbian in Latin letters
keeps their shared dictionary while another of them can still type with it (`LanguagePackStore.remove`).
The **layouts stay in the APK** (a few KB each), so every language is still listed in Settings, Languages.

**Korean** (and Japanese and Chinese, docs/CJK.md) came later, in `language-packs-3`: the same files as `language-packs-2`
(which was never published) plus `ko.kdic` (0.16 MB to download), `ja.kconv` (4.6 MB) and `zh.kconv` (3.0 MB). Their
packs carry only their dictionary: no emoji names (emoji search uses English there) and no next-word table yet. Until
`language-packs-3` is published they are "not available yet" and cannot be added; a layout switched on without its pack types
Hangul without suggestions, kana without kanji, and Pinyin letters as they are.
After 0.1.37 the catalog names `language-packs-4`: the files of `language-packs-3`, with `zh.kconv` rebuilt (3.3 MB, the
initials and apostrophe readings of docs/CJK.md) and a new pack, Traditional Chinese (`zh-hant`: `zh.kconv` and OpenCC's
table `zh-hant.kconv`, 0.14 MB), and the 12-key Japanese layout in the Japanese pack.

**Adding a language waits for its pack.** Tapping a new language in Settings, Languages, *More layouts* opens a confirmation
that names what will be downloaded ("Add Bengali (InScript)? Bengali: dictionary, Latin-letters table, Latin-letters rules
and emoji names, 0.7 MB to download (2.7 MB on this phone), from github.com/namanwtf/kaon (Kaon's language packs)"). Download shows the file being fetched and the megabytes
done of the total, with Cancel. The layout is switched on only once every file is on the phone and verified; a refused,
failed or cancelled download adds nothing. This was chosen over adding the layout at once and typing on it as a plain
keyboard until the pack arrives: a language half-there (no suggestions, Latin-letters layouts that cannot write the script
because their table is missing) would look broken, and the layout would have to change under the user's fingers when the
pack lands. Waiting keeps it one step: added means complete.

**Downloads per language** (Settings, Languages, after 0.1.39). Each layout in use has one line under its name for everything
its language can download, and one action: its language pack (the dictionary and typing data of the table above), its
next-word model ("Better suggestions", docs/PREDICTION_PACKS.md) and its emoji in the language (docs/EMOJI.md), each only where
it exists. Something missing: "Get everything for Hindi, 3.2 MB" (a confirmation names each part and its size, then the parts
download one after the other, each verified as before). Downloading: the file and how far, with Cancel. Stopped: why, with Try
again and Dismiss. All there: "Ready, 3.2 MB on this phone". **Choose** opens the parts, each with its size and Download,
Delete (asked first, as before) or the update a newer release added. A second layout of the same language says nothing more.
*More layouts* shows a layout whose pack is not on the phone as one quiet row ("Needs its files first: 0.7 MB", **Add**,
which asks first as below) instead of a card; *Downloaded languages* lists only the packs of languages not in use.
Nothing is downloaded before a tap, and Settings, Typing still has the "Better suggestions" and "Emoji in your languages"
sections (one row per language now, not a card each). No setting was added: it is how the screen shows the same downloads.
In Kaon Offline the same action opens the file picker once for all the parts.

**A layout without its pack** can still be met: someone who added a language in 0.1.31 or 0.1.32 (its data was in that APK)
and updates, or who deletes a pack whose layout stays on. Then the layout types as a plain keyboard: its letters, no
dictionary (no suggestions, corrections, swipe words or spell checking for it), a Latin-letters layout passes the Latin
letters through as typed, and emoji search uses English names. Settings, Languages shows such a layout with "Get everything
for Bengali" (up to 0.1.39: "Not downloaded: this layout types without suggestions" and a Download button); nothing is fetched
without that tap. A test holds
this (`LanguagePackKeyboardTest`).

**The keyboard says so too**, because the person updating may never open Settings: at the start of a field where such a
layout is in use (after the first unlock, not in a password field, letters showing, no dictation), the suggestion strip shows
one line, "Bengali needs a 0.7 MB download to write in its script" (a Latin-letters layout) or "... for its suggestions"
(the others), with *Download*. Download opens Settings, Languages at that pack's confirmation; nothing is fetched before its
own Download is tapped there. Typing, another field (also a restart of the field that turns it into a password or number field) or the microphone takes
the line away. It is kept quiet: once per layout
per version of Kaon, and again only if that layout is still used without its pack 30 days later (`ime/PackNotice`, its
times in `kaon_pack_notice`, see PRIVACY.md). While the packs' release is not published yet (a download in this version of Kaon said so,
less than a week ago), the line says "Bengali's download is not available yet: it types without it for now", with no button;
after a week, or an update of Kaon, it offers Download again. The layouts of 0.1.30 never
show it and cost one set lookup. Tests: `PackNoticeTest` (the keyboard), `PackRequestTest` (the confirmation it opens).

**Old languages are untouched.** No file of a pack is one a language of 0.1.30 reads (`LanguagePackCatalogTest`), and the
files of the old languages are byte for byte those of 0.1.32 (CI's dicts job, the Kaon Bench baselines). A user who never adds
a new language reads exactly what 0.1.32 read, from the APK; the keyboard looks for packs with one lookup of a folder that does
not exist.

**Pinned.** `app/src/main/assets/langpacks.tsv`, compiled into the app, has for every file its name in the release, the
SHA-256 and size of the compressed file, and the SHA-256 and size once unpacked. `tools/dicts/language_packs.py --write`
makes it from the files in `app/src/main/assets/` (where the dictionary tools write them and CI's dicts job checks them;
`app/build.gradle.kts` leaves every file it names out of the APK), compressing each with gzip level 9 and no time stamp, so
the same file always gives the same bytes; `--check` (CI) fails if a pin is not the file. The phone downloads only from that
release with the updater's `ModelDownloader` (HTTPS, github.com and its download hosts only), checks the SHA-256 before it
unpacks, checks the unpacked size, and keeps a pin note beside each file; a file without its note or of another size counts
as missing.

**Stored** in `no_backup/langpacks/` (private, never backed up). Settings, Languages lists the packs on the phone with their
size and Delete (a dictionary shared with another pack on the phone stays); Settings, Updates, *What's downloaded* lists them
too. Deleting a pack keeps its layouts on, typing as a plain keyboard.

**Publishing** is the owner's step: `tools/dicts/publish_language_packs.sh` stages the distinct files of the catalog (82 in `language-packs-4`) with the licence
notices of the dictionaries and the emoji names and prints the `gh release create <tag> --prerelease
--latest=false` command; `--run`, or the *Publish downloads* workflow (docs/UPDATES.md), publishes and checks every file
back against the pins. The tag is the catalog's `release` line; a pin that changes needs a new tag and its manifest (CI's
`downloads.py check`, docs/UPDATES.md). Until the release exists (and `language-packs-1` neither, for a file it carries), Download
says language downloads are not available yet and the language is not added.

## Kaon's language and Android's

Android keeps a *subtype* for the keyboard: the language its keyboard picker shows ticked, and the one it passes on when the
user picks another there (`onCurrentInputMethodSubtypeChanged`). Kaon has its own choice too (the globe key, Settings >
Languages and layouts, `currentLayout`). The two are kept in step, and Kaon's choice is the one drawn:

* **Kaon tells Android.** A language chosen with the globe key or in the settings is told to Android
  (`switchInputMethod` with that layout's subtype, `announceLanguage`); Android's answer to that is not taken as a new choice
  for 1.5 s, so a late answer cannot switch the keyboard back.
* **Android tells Kaon.** A pick in Android's own keyboard picker reaches Kaon as a
  subtype change, and Kaon takes it and stores it as its own choice. A layout added after 0.1.30 is taken only when it is
  switched on in Kaon (above, "More languages").
* **After another keyboard.** Android does not keep a keyboard's subtype while another keyboard is used: when Kaon is
  selected again, Android picks a subtype of its own (on the emulator: English (US), the phone's language) and does not say
  so. Kaon starts on its own choice all the same (`currentLayout`, also after a reboot and before the first unlock, where
  the settings copy of direct boot holds it), so up to 0.1.38 the keyboard showed, say, Japanese 12 keys while Android's
  picker had English (US) ticked; picking English there then did nothing, because to Android it was no change. Now, once the
  first field after the keyboard is shown again has settled (0.5 s), Kaon looks at Android's subtype once and, where it is
  not the language on the keyboard, tells Android. A subtype change Android passes on in that half second is taken as
  always, and then nothing is told. Telling Android a subtype of Kaon also selects Kaon, so nothing is told once another
  keyboard has been selected meanwhile (`Settings.Secure.DEFAULT_INPUT_METHOD`), nor while Kaon hands the lock screen to
  another keyboard before the first unlock ("Work before first unlock" off). After 0.1.39 the look is also due when an app's editor binds to Kaon again (`onBindInput`, `onUnbindInput`): a quick switch to another keyboard and back can reset Android's subtype without ever hiding Kaon's window. One look per showing of the keyboard or per binding, one delayed message and no timer kept; nothing is
  stored, so it is the same before the first unlock and in the offline edition. No setting: the keyboard draws the same
  language as 0.1.38 in every case, only Android's tick follows it.

* **A choice stored while the keyboard is made anew.** Android makes Kaon's keyboard anew when it is selected again (the
  emulator showed the service created twice in half a second). The keyboard reads the stored language as it is made and
  listens to the settings only once it is made, so a language stored in between was missed: up to 0.1.38 the keyboard then
  drew the language it had read (English) while Japanese 12 keys was stored, and storing Japanese again changed nothing
  (the same value is no change to the settings). Kaon now notes the stored language it last read, looks again once it
  listens, and at every field start: a stored language it did not hear of is the one drawn, and Android is told it. The
  language an app opens in ("Remember the language for each app") is never stored, so it is not undone.

Measured on the emulator (API 34, `SubtypeFollowTest`, robot report in the job log): back from another keyboard Android's
subtype was English (US) with Japanese 12 keys on the keyboard, in every case (after the globe key, after the settings,
after Android's own picker) and with the keyboard's service made anew each time; no subtype change reached Kaon then. The
keyboard kept drawing Kaon's choice in all three. Android never handed Kaon a stale subtype through
`onCurrentInputMethodSubtypeChanged` in these runs. The missed choice above was seen twice in the whole E2E suite
(`JapaneseFlickTypingTest`, on main and on this branch): "service created, language en_qwerty" twice, then "input view
started, language en_qwerty, stored ja_12key" for 30 s.

## Your own layouts

Status: built. Settings > Languages and layouts > **Your own layouts** (`ui/screens/CustomLayoutsScreen.kt`, the model in
`keyboard/custom/`). No setting: nothing changes until the user saves a layout, and the layouts that come with Kaon are never
changed. With no layout of their own a user's keyboard is exactly that of 0.1.33: the layout source is the APK's assets plus a
folder that does not exist (`UserLayoutSourceTest.withNoCustomLayoutTheLayoutsAreExactlyTheBuiltInOnes` compares every
language, field kind and number row with the assets alone), and every built-in id is its own base.

**What can be edited.** A new layout is a copy of any built-in language layout (its *base*). In the editor the user changes a
key's character, its character with shift (InScript keeps a second letter there), its long-press characters (a top-row digit
written first stays the key's corner hint), its width and its place in the row; adds and removes character keys and gaps in a
row; adds a row (above the space bar's) or removes one that has no special key; adds or removes a number row (a row of the
base's digits on top; the digits leave the long press of the keys below, as with Kaon's own Number row setting, which then
adds no second one); and renames it. The special keys (shift, delete, enter, space, globe, comma, full stop, symbols) stay:
they can be moved and resized, not removed. A live preview at the top is the real keyboard view with the user's theme and key
size; a tap on one of its keys selects that key for editing.

**What it keeps from its base.** Its id is `<base>_custom<N>` (`CustomLayoutIds`: "en_qwerty_custom1", N from 1 to 99), and
everything that reads a language from a layout id reads its first part: the dictionary, suggestions and auto-correct, the
typed-in-several-languages mix, next words, learned words (shared with the base's language), emoji names, the casing locale,
spell checking, voice typing's language and transliteration (a copy of "Hindi (Latin → देवनागरी)" still writes Devanagari).
The rules that name whole ids ask for the base (`CustomLayoutIds.baseOf`): no automatic capital on InScript and Georgian, the
joiners of the languages added after 0.1.30, the language pack a base needs, its notice and the Languages page's download
gate (`LanguagePackCatalog.packOf` reads the base), and the system's keyboard subtype
(a custom layout is announced as its base's subtype, and that subtype's answer does not switch it back to the base). The
locale, script, writing direction, digits and "ABC" label are the base's; a file cannot set them. The space bar names the
base's language always, whatever the user calls the layout; when another enabled layout is of the same language, the user's
own name is the small second part ("English · My English"), as for built-in layouts. The space bar setting that shows the
full layout name shows the user's own name.

**What follows its own keys.** Swipe typing reads the key rectangles of the layout on screen (`LetterKeyGeometry`, published by
the keyboard view), so it uses the edited geometry: a moved, added or wider letter is where the finger goes
(`CustomLayoutKeyboardTest.swipeTypingGetsTheKeysOfTheCustomLayout`). The same holds for the spatial auto-correct and the
learned touch model (`TouchKeys`, per layout id), and for the spell checker's "keys next to each other", which reads the layout
in use, and reads it again after a layout is saved or deleted (`SpellResources`, on `CustomLayoutStore.version`). A letter that is not in the base's language (a "ŋ" added to English) types, but the dictionary has no word with it:
suggestions stay those of the base language. Swipe typing needs at least 10 single-letter keys (as before).

**Rules** (`LayoutRules`, checked on every edit; Save stays off while one fails, and a stored file that fails one is not used):
a name of 1 to 40 characters; 1 to 6 rows, none empty; at most 14 keys per row and 80 in all; a row at most 16 key widths wide,
and the space bar's row at least 2; a character key 0.5 to 3 wide, a special key 0.5 to 8, a gap 0.1 to 3 (widths are plain
decimals such as `1.5`); a character key types one character with at most 4 combining marks; at most 24 long-press entries of
up to 8 characters each; at least one letter, no letter twice (compared after Unicode NFC, so an accent typed as one code point
or as letter plus mark is the same letter, and in lower case); space, delete, enter
and symbols always, shift and the globe where the base has them, no special key twice. Allowed characters: letters, marks,
digits, punctuation and symbols, and the zero-width joiner and non-joiner; never control or format characters (a direction
override), white space, private-use, unassigned or lone surrogate code points, nor characters that show nothing (the Hangul
fillers U+115F, U+1160, U+3164 and U+FFA0, the blank Braille pattern U+2800, the grapheme joiner U+034F, variation selectors
and the like). The editor writes what is typed in NFC. At most 20 layouts are kept. In split mode the space row is clamped so
no key gets a negative width (`SplitLayouts.fitted`).

**The file.** Each layout is one small UTF-8 text file (`LayoutFile`), kept in `files/layouts/<id>.layout` (credential-encrypted
storage, like everything else the user makes), and the same text is what Share sends and Save to a file writes (`.txt`):

```
# Kaon keyboard layout (format: docs/MULTILANGUAGE.md, "Your own layouts")
kaon-layout: 1
name: My English
base: en_qwerty
---
q[1] w[2] e[3éèêëē] r[4] t[5] y[6ýÿ] u[7ùúûüū] i[8ìíîïī] o[9óòôöõœø] p[0]
{gap:0.5} a[àáâäæãåā] s[ßśš] d f g h j k l[ł] {gap:0.5}
{shift}*1.5 z[žźż] x c[çćč] v b n[ñń] m {delete}*1.5
{layer:symbols} {lang} {comma} {space} {period}[,?!:;'"-…] {enter}
```

The headers are exactly `kaon-layout` (the format version, 1), `name` and `base` (a built-in language layout of this version).
The rows use the key syntax of `assets/layouts/*.layout` (see `LayoutParser`): `x` a character key, `x^X` with its shifted
character, `x[abc]` with long-press characters (`{.com}` for an entry of several characters), `*1.5` a width, `\` before
`{ } [ ] * ^ \ #` to make them keys, `{gap:0.5}` empty space, and the special keys `{shift}` `{delete}` `{enter}` `{space}`
`{lang}` `{comma}` `{period}` (`{comma:،}` for another character) and `{layer:symbols}`. Lines starting with `#` are comments.

**Import is strict** (`LayoutFile.read`): only a file the user picks with the system's file picker, read off the main thread;
at most 16 KB (the rest of a longer one is not read), valid UTF-8, no control character but tab and line ends, at most 64
lines of at most 2000 characters, only the three headers once each, a known base, at most 6 rows of at most 28 tokens, and only
the keys listed above (no `{text:...}` key, no other page, no `kind`, `locale`, `dir` or `digits` header). Anything else refuses
the whole file with one of three messages: not a Kaon layout, made by a newer Kaon (a newer format
or an unknown base), or the number of the first line that cannot be read. A file that reads opens in the editor, where the rules apply before it can be saved. Nothing
in a file is ever run: it becomes key labels and the characters keys type. Export is the user's tap only: Share hands the text
to the app the user picks from the system's share sheet, Save to a file writes where they pick; nothing is sent otherwise.

**Before the first unlock after a restart** the folder cannot be read (`AppStorage`), as with every other thing the user made:
a custom layout in use reads as its base layout under its own id (`UserLayoutSource`), so the lock screen types the base
layout in the same language, and opens nothing of the credential-encrypted storage (`CustomLayoutKeyboardTest`). Once the phone
is unlocked the keyboard is built again in full, with the custom layout. The copy of the layout settings kept for before the
unlock (`BeforeUnlock`) holds only the ids, as before; the layouts themselves are never copied there.

**Deleting** a layout puts its base where it was in the languages in use (or simply removes it when the base is in use too) and
opens the base if it was open (`CustomLayoutIds.afterDelete`). A custom id that is still named somewhere (the language
remembered for an app, a settings file from another phone) reads as its base layout; a settings file restores a custom id only
on a phone that has that layout. A deleted layout's number is not given to a new layout of the same base until all 99 are
used (an empty `<id>.deleted` marker stays in the folder), so a language remembered for an app never opens another layout.

**Changes reach the keyboard** at once: the store tells the keyboard (`CustomLayoutStore.listeners`), which reads its layouts
again (`LayoutRepository.invalidate`) and redraws; a keyboard that was not running reads them when the next field starts
(`CustomLayoutStore.version`). Files are read only when a layout is opened or listed (at most 16 KB each); nothing runs in the
background, and nothing is held in memory beyond the parsed layout the keyboard shows anyway.

Limits: a custom layout is not in the settings file (it is a file of its own: share it or save it), and the system's keyboard
picker lists the base language for it. Tests: `CustomLayoutModelTest` (ids, the key syntax on every shipped layout, edits,
number row, every rule), `LayoutFileTest` (the format and every import limit), `UserLayoutSourceTest` (off is exact, fallbacks,
store), `CustomLayoutKeyboardTest` (swipe geometry, the service, edit and delete, before the unlock), `CustomLayoutsScreenTest`
(registration, search, Languages, the editor refusing a broken layout).
