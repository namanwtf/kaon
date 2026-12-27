# Better suggestions: the optional next-word models

Kaon's built-in next-word data is small on purpose: for each word of a dictionary at most ten next words, plus 60 sentence
starters, all of it in the APK. "Better suggestions" is an optional download per language (Settings, Typing, "Better
suggestions"): a larger next-word model, a smoothed **trigram** model that knows what follows two words, not one, and many
more pairs. It is downloaded only when the user taps Download, kept in Kaon's private storage, listed in What's downloaded and
deletable there or on the Typing screen. Without it Kaon suggests exactly as 0.1.33 did.

## What it is

| language | download | on the phone | words | word pairs | two-word contexts | word triples | text counted |
|---|---|---|---|---|---|---|---|
| English | 6.0 MB | 9.1 MB | 58 903 | 1 030 001 | 259 099 | 1 025 463 | Common Voice and Tatoeba (31.1 M words) |
| German | 5.3 MB | 8.1 MB | 58 501 | 974 938 | 206 460 | 850 585 | Common Voice and Tatoeba (24.9 M) |
| French | 4.3 MB | 6.8 MB | 57 058 | 726 674 | 186 496 | 761 107 | Common Voice and Tatoeba (20.6 M) |
| Spanish | 2.6 MB | 4.2 MB | 52 047 | 467 221 | 107 967 | 379 768 | Common Voice (10.7 M) |
| Italian | 2.5 MB | 4.0 MB | 53 730 | 485 341 | 93 451 | 312 534 | Common Voice (9.0 M) |
| Portuguese | 1.2 MB | 2.2 MB | 46 925 | 194 508 | 44 312 | 146 654 | Common Voice, Tatoeba, UD treebanks (4.0 M) |
| Dutch | 0.6 MB | 1.2 MB | 28 893 | 93 276 | 21 475 | 70 484 | Common Voice and Tatoeba (1.9 M) |
| Polish | 0.4 MB | 1.0 MB | 35 852 | 58 456 | 9 510 | 27 267 | Common Voice and Tatoeba (1.0 M) |
| Russian | 2.1 MB | 3.8 MB | 54 872 | 332 876 | 79 314 | 272 207 | Common Voice, Tatoeba, UD Taiga (8.2 M) |
| Turkish | 1.9 MB | 3.1 MB | 55 256 | 370 752 | 58 329 | 192 931 | Common Voice and Tatoeba (7.2 M) |
| Ukrainian | 0.7 MB | 1.6 MB | 37 637 | 129 956 | 17 683 | 66 640 | Common Voice and Tatoeba (2.5 M) |
| Czech | 1.4 MB | 2.4 MB | 53 255 | 270 948 | 41 611 | 112 083 | Common Voice and Tatoeba (4.1 M) |
| Hungarian | 1.3 MB | 2.2 MB | 43 953 | 224 046 | 43 388 | 139 441 | Common Voice and Tatoeba (4.8 M) |
| Catalan | 2.4 MB | 3.8 MB | 37 893 | 425 313 | 102 627 | 378 640 | Common Voice (11.9 M) |
| Danish | 0.3 MB | 0.6 MB | 18 257 | 37 023 | 8 521 | 23 150 | Common Voice, Tatoeba, UD DDT (0.7 M) |
| Swedish | 0.3 MB | 0.6 MB | 24 096 | 37 027 | 6 606 | 18 516 | Common Voice, Tatoeba, UD Talbanken (0.6 M) |
| Finnish | 0.5 MB | 1.1 MB | 41 775 | 60 989 | 10 160 | 29 614 | Common Voice, Tatoeba, UD TDT and FTB (1.1 M) |
| Lithuanian | 0.6 MB | 1.2 MB | 42 779 | 91 068 | 13 425 | 38 032 | Common Voice and Tatoeba (1.5 M) |
| Hebrew | 0.5 MB | 1.2 MB | 39 374 | 68 799 | 12 748 | 34 838 | Common Voice, Tatoeba, UD IAHLTwiki (1.2 M) |
| Hinglish (Latin letters) | 0.3 MB | 0.6 MB | 10 445 | 38 457 | 17 574 | 46 475 | Hinglish-TOP (1.4 M) |

These are the models of the release `prediction-packs-2`. `prediction-packs-1` had English, German, French, Spanish, Italian
and Portuguese only, counted in Common Voice alone (Portuguese also the two treebanks): 3.9, 4.2, 3.5, 2.6, 2.5 and 0.4 MB.
Spanish and Italian are still `prediction-packs-1`'s files: rebuilt with Tatoeba they measured slightly worse on the
held-out text (Spanish next word 19.4 / 31.9 → 19.2 / 31.9, Italian 15.4 / 26.4 → 14.9 / 25.9), so they were kept.

The model (tools/dicts/build_prediction_packs.py): interpolated modified Kneser-Ney smoothing (Chen and Goodman, 1998) over
the words of the language's own dictionary, word pairs kept when seen at least twice and triples at least three times (the
share of the others goes to the shorter context, so nothing is lost but detail), written in back-off form and quantised to a
byte per probability (prediction/docs/kdlm-format.md). The text is pinned and openly licensed (tools/dicts/predpacks/README.md): Mozilla Common Voice sentences
(CC0) as for the built-in tables; since `prediction-packs-2` also Tatoeba's everyday sentences (CC BY 2.0 FR; the export of
21 December 2024, pinned by SHA-256), with the stock names its sentences repeat ("Tom", "Mary") left out as unknown words so
that no "Tom" is offered after "I told"; Universal Dependencies treebanks (CC BY-SA 4.0) for Portuguese, Russian, Danish,
Swedish, Finnish and Hebrew; Hinglish-TOP (Apache-2.0) for Hinglish. The held-out rule is the built-in tables': no sentence
of the bench's samples, and none of hash buckets 0 and 1, is counted; since `prediction-packs-2` also none of Kaon's other
held-out text (its English chat and prose, its Hinglish messages, the flick-up words', the emoji suggestions' and the
head-to-head sentences), and no line that holds such a sentence of four words or more whole or is held whole in one
(everyday text says the same short things as chat: "did you remember to lock the door" is both in Tatoeba and in Kaon's chat
sample, so that Tatoeba line is not counted).
The models are licensed under CC BY-SA 4.0 (<https://creativecommons.org/licenses/by-sa/4.0/>): their words are Kaon's
dictionaries' (CC BY-SA 4.0, adapted from wordfreq and its sources). The release carries the credit as
`NOTICE-prediction.txt`: the models' notice followed by the dictionaries' notice in full.

Tried and left out: Tatoeba for Spanish and Italian (above); Tatoeba without the near-duplicate rule (English on Kaon's
chat and prose measured the same within 0.1 point, so the rule costs nothing and keeps the measurement honest); a log-linear mix of model and built-in pairs (no better than the linear one), counting raw pairs instead
of Kneser-Ney's continuation counts (about 0.3 points worse), keeping every pair and triple (cut-offs 1/2: twice the size for
0.1 to 0.3 points), and relative-entropy pruning (it removed almost nothing at these cut-offs: the limit is how much openly
licensed text there is, not the pruning). A neural model would need a runtime the APK does not have (the swipe model's ONNX
runtime is not a general one) or a hand-written one; not done.

## How the keyboard uses it

The keyboard maps the file into memory (`PredictionPacks.model`, on its loading thread, never the main thread): the pages
it touches are loaded by the system and dropped again under memory pressure, so a model costs about 70 kB of heap whatever
its size. Opening checks the whole file once (CRC-32 and every range the lookups rely on); a damaged file is not used. The
keyboard lets go of it when Android asks for memory and maps it again when next needed.

With a model for the language typed (`PredictionEngine`, `KdlmModel`):

* **Next words** (the bar after a space): the model's likeliest words after the last two words of the sentence (the start of
  the sentence counts as a word) and the built-in pairs, each scored by P = 0.8 · P(model) + 0.2 · P(built-in pair or
  starter): the built-in data also knows chat, which the model's text lacks. The same words are left out as before (offensive
  words, words never offered unprompted).
* **Completions and corrections**: every candidate gets the bonus of that mixed probability after the words before
  (instead of the built-in pair alone), or the bonus its built-in pair gave without the model when that is larger
  (`modelKeepsPairBonus`: chat the model's text lacks keeps its rank), and the model's likeliest words that the typed letters
  start come in as candidates (accents ignored). The user's own learned pairs count as before.
* **Swiped words** (after 0.1.36, "Read the words before with Better suggestions", Gestures and swipe, `swipe_model_context`,
  on; needs swipe typing and "Pick swiped words by the sentence"): the decoder's best 12 words for a stroke get
  0.3 · ln(P / P(word after an unknown word)), between −0.5 and +1.0, where P is the same mix as the bar's after the two
  words before (`SwipeModelPrior`, `KdlmSwipeModel`). It reads a model only if the keyboard already has it open for the bar
  (`PredictionPacks.modelIfOpen`): a swipe never opens or loads one. After a word the model does not know, and without the
  download, swiped words are picked by the built-in and the user's pairs exactly as before. Measured in docs/BENCHMARK.md
  ("Swipe: the two words before") and swipe/docs/swipe-accuracy.md.
* Languages without a model, and the other languages of a mix, are as before.

## Measured (Kaon Bench, held-out text)

PredictionPackBench (`./gradlew :app:testDebugUnitTest --tests '*PredictionPackBench*' -Pkaon.benchPacks=run`), a new
install typing each held-out sentence: without a model, with `prediction-packs-1`'s, with `prediction-packs-2`'s (bold):

| text | next word top-1 | top-3 | completion after 2 letters, top-1 / top-3 | keystroke savings | auto-correct, n1 taps: WER after |
|---|---|---|---|---|---|
| English, Kaon's chat and prose | 14.3 → 15.7 → **18.3** | 27.1 → 28.0 → **32.5** | 44.1 / 55.2 → 45.3 / 56.2 → **47.0 / 57.8** | 40.2 → 40.9 → **42.8** | 0.64 → 0.69 → **0.64** |
| English, Common Voice | 10.4 → 13.7 → **14.7** | 21.0 → 24.1 → **25.6** | 36.5 / 44.7 → 37.5 / 46.4 → **38.2 / 46.8** | 34.6 → 36.2 → **36.8** | 0.83 → 0.83 → **0.83** |
| German | 6.2 → 9.8 → **10.9** | 13.6 → 17.0 → **18.9** | 34.7 / 44.6 → 36.3 / 46.3 → **36.7 / 46.8** | 32.4 → 34.0 → **34.7** | 3.19 → 3.22 → **3.19** |
| French | 7.5 → 10.7 → **11.8** | 14.7 → 19.0 → **20.8** | 30.2 / 37.2 → 31.7 / 38.5 → **32.4 / 38.8** | 29.8 → 31.6 → **32.2** | 1.37 → 1.34 → **1.34** |
| Spanish (file unchanged) | 14.2 → 19.4 | 24.8 → 31.9 | 24.1 / 29.2 → 26.6 / 31.8 | 33.2 → 36.9 | 0.93 → 0.93 |
| Italian (file unchanged) | 9.6 → 15.4 | 18.8 → 26.4 | 20.3 / 27.6 → 23.4 / 31.1 | 31.9 → 36.1 | 1.35 → 1.35 |
| Portuguese | 10.4 → 12.3 → **13.8** | 20.0 → 23.3 → **25.4** | 28.5 / 37.3 → 30.1 / 38.5 → **31.1 / 39.6** | 33.4 → 34.9 → **35.7** | 0.67 → 0.67 → **0.67** |

New in `prediction-packs-2` (without → with the model; Common Voice samples, Hinglish: the Hinglish-TOP test sample):

| text | next word top-1 | top-3 | completion after 2 letters, top-1 / top-3 | keystroke savings | WER after, n1 |
|---|---|---|---|---|---|
| Dutch | 11.1 → **14.5** | 21.8 → **26.9** | 37.8 / 48.2 → **39.8 / 49.3** | 40.6 → **42.2** | 1.16 → 1.16 |
| Polish | 6.9 → **9.8** | 12.7 → **18.1** | 22.5 / 28.2 → **23.9 / 29.7** | 27.0 → **29.2** | 0.91 → 0.87 |
| Russian | 9.7 → **14.2** | 18.1 → **21.4** | 16.7 / 22.8 → **19.6 / 26.1** | 27.4 → **30.1** | 2.40 → 2.40 |
| Turkish | 7.5 → **10.3** | 13.0 → **16.8** | 16.1 / 21.7 → **17.5 / 23.6** | 27.1 → **29.4** | 5.49 → 5.45 |
| Ukrainian | 5.8 → **8.0** | 11.6 → **14.9** | 21.1 / 30.7 → **23.8 / 31.9** | 21.7 → **23.1** | 3.40 → 3.40 |
| Czech | 8.7 → **13.2** | 14.9 → **21.7** | 12.4 / 19.6 → **15.1 / 22.2** | 26.2 → **30.3** | 1.41 → 1.37 |
| Hungarian | 13.7 → **18.2** | 21.0 → **26.9** | 13.1 / 17.9 → **15.4 / 20.8** | 25.5 → **28.9** | 3.79 → 3.83 |
| Catalan | 16.1 → **22.7** | 28.5 → **35.8** | 25.6 / 33.1 → **29.7 / 36.2** | 33.4 → **36.8** | 1.53 → 1.53 |
| Danish | 9.4 → **11.5** | 18.8 → **21.0** | 31.1 / 41.0 → **32.4 / 42.0** | 29.1 → **29.9** | 2.99 → 2.95 |
| Swedish | 9.4 → **11.3** | 18.1 → **22.0** | 36.8 / 47.2 → **38.2 / 47.6** | 31.9 → **33.1** | 2.08 → 2.08 |
| Finnish | 5.5 → **6.7** | 10.4 → **11.9** | 13.3 / 18.4 → **14.9 / 20.1** | 24.2 → **25.2** | 3.99 → 3.99 |
| Lithuanian | 7.9 → **10.7** | 12.4 → **16.6** | 14.6 / 19.2 → **16.7 / 21.6** | 27.4 → **30.1** | 1.88 → 1.88 |
| Hebrew | 3.9 → **6.4** | 8.1 → **11.1** | 15.1 / 19.6 → **16.2 / 20.8** | 20.9 → **22.7** | 2.61 → 2.61 |
| Hinglish (Hinglish-TOP test) | 12.7 → **28.5** | 23.0 → **41.9** | 28.3 / 34.5 → **34.8 / 43.2** | 32.6 → **43.5** | 2.66 → 2.66 |

False corrections are unchanged in every row (clean typing and n1) but one: Lithuanian clean typing 0.39 → 0.43 % with
the model (n1 unchanged). The mix (0.8 model, 0.2 built-in) and the bonus were
chosen on the tuning split (`-Pkaon.benchPacksSplit=tune -Pkaon.benchPacksGrid=...`): a weight of 0.6 or 0.9 and a steeper
bonus moved top-3 by under a point either way, and 0.8 keeps the built-in pairs' chat in. Keeping the built-in pair's bonus
for completions when larger was chosen the same way: on the tuning split it gains or ties in English, German and French
(completion after 2 letters +0.1 to 0.3 top-1, nothing else moves); without it English chat completions lost half a point
(44.1 / 55.2 → 43.6 / 54.8 in the first version of this mix). A lower completion weight (0.6) brought English auto-correct back
to 0.64 on Kaon's text but lost completions in German and French on both splits, so it was not taken.

Speed of `prediction-packs-2` (JVM on a busy machine, so noisier than below): the bar's median time per key with a model is
−3 to +59 µs from without (most +10 to +30), the 95th percentile within ±0.2 ms; allocations 14 to 17.5 kB per key; opening
a model, checks included, 1 to 47 ms of CPU once; heap about 100 kB per model whatever its size (0.6 to 9.1 MB mapped).
Measured for `prediction-packs-1`:

Speed (JVM, the bar's CPU time per key, after the first 500 keys): without a model 84 to 150 µs median and 0.69 to 1.0 ms
at the 95th percentile; with one 106 to 181 µs median and 0.69 to 0.99 ms at the 95th percentile (+14 to 31 µs median,
p95 within ±10 µs). Memory allocated per key: 13.3 to 14.1 kB without a model, 15.5 to 17.3 kB with one (the words are
compared in place in the mapped file, each candidate is looked up once, the sentence starters are read once per engine;
the first version allocated 41 to 53 kB per key and took 128 to 177 µs median in English, German and French). Heap: about
70 kB per model (the file is mapped, 0.9 to 6.6 MB). Opening a model, checks included: 1 to 33 ms of CPU (once, on the
loading thread, outside any lock the main thread takes).

## Downloading, deleting, publishing

* Catalog: `app/src/main/assets/predictionpacks.tsv` (written by `tools/dicts/prediction_packs.py --write`, checked in CI by
  `--check`): each model's SHA-256 and size, compressed and unpacked, and the release `prediction-packs-N` that carries them.
  It is its own catalog with its own tags: the language packs' `langpacks.tsv` is not touched.
* The download is the language packs' machinery (`LanguagePacksController.predictions`, `ModelDownloader`): HTTPS to
  github.com only, one file per language, checked against the pin before it is unpacked and kept in
  `no_backup/predictionpacks/`; a download that fails or is cancelled keeps nothing. A release that is not published yet
  says so and downloads nothing.
* A phone with a model of `prediction-packs-1` whose file changed in `prediction-packs-2` (English, German, French,
  Portuguese) keeps using it after the update, with nothing downloaded: the catalog's `older` lines name those files
  (docs/UPDATES.md, "Updating keeps what is on the phone"), and the card offers the newer model ("New for this language: ...",
  Download), which comes only on a tap and replaces the older file once verified. Spanish and Italian are the same files and
  stay as they are. While `prediction-packs-2` is not published, a phone without a model gets the older one of those four
  from `prediction-packs-1` (the other languages say "not available yet"); the offline edition imports either version.
  (`PackUpgradeTest`.)
* Publishing is the owner's: the Publish downloads workflow, kind `prediction` (`tools/dicts/publish_prediction_packs.sh`),
  as for the other downloads (docs/UPDATES.md). A changed model needs a new tag (`prediction_packs.py --write --release
  prediction-packs-3`, then `downloads.py write-manifest prediction`).

## Limits

* The text is read-aloud sentences (Wikipedia, books, parliament): formal. Chat-like text gains less; the built-in pairs
  keep a fifth of the weight for that reason.
* Several languages have little open text (Danish, Swedish 0.6 to 0.7 M words; Polish, Finnish about 1 M): their models are
  small and gain 1 to 3 points. Hinglish-TOP is requests to an assistant: on its own test split (the same kind of text) the
  model gains much (above), on everyday Hinglish chat less; Kaon's own Hinglish messages are never counted, and are not in
  PredictionPackBench (its Hinglish row is the Hinglish-TOP sample).
* Tatoeba's sentences are short and everyday (and some translated): they help chat-like text most (English on Kaon's chat
  and prose +2.6 top-1 over `prediction-packs-1`, on Common Voice +1.0).
* Only the two words before count, and only within a sentence.
* With `prediction-packs-1`'s English model auto-correct on Kaon's chat and prose (n1 taps) went from 0.64 to 0.69 % WER;
  with `prediction-packs-2`'s it is 0.64, as without a model.
* Built for the 20 languages above. Others with a dictionary and enough open text can be built the same way
  (`build_prediction_packs.py --langs ...`). Not built: Indonesian and Hindi in Devanagari (too little open text in the
  pinned sources: Common Voice 37 k and 25 k words, Tatoeba 25 k and 16 k sentences), Bengali (not tried), and Chinese,
  Japanese and Korean (the format counts words between spaces; not tried).
* The swipe measurements with the model (docs/BENCHMARK.md, "Swipe: the two words before") were made with
  `prediction-packs-1`'s English model.
