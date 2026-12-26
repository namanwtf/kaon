# Better suggestions: the optional next-word models

Kaon's built-in next-word data is small on purpose: for each word of a dictionary at most ten next words, plus 60 sentence
starters, all of it in the APK. "Better suggestions" is an optional download per language (Settings, Typing, "Better
suggestions"): a larger next-word model, a smoothed **trigram** model that knows what follows two words, not one, and many
more pairs. It is downloaded only when the user taps Download, kept in Kaon's private storage, listed in What's downloaded and
deletable there or on the Typing screen. Without it Kaon suggests exactly as 0.1.33 did.

## What it is

| language | download | on the phone | words | word pairs | two-word contexts | word triples | source |
|---|---|---|---|---|---|---|---|
| English | 3.9 MB | 6.0 MB | 57 545 | 766 511 | 156 839 | 527 145 | Common Voice (16.1 M words of text) |
| German | 4.2 MB | 6.6 MB | 57 653 | 816 324 | 159 342 | 634 424 | Common Voice (19.4 M) |
| French | 3.5 MB | 5.6 MB | 56 137 | 622 111 | 144 999 | 572 430 | Common Voice (15.8 M) |
| Spanish | 2.6 MB | 4.2 MB | 52 047 | 467 221 | 107 967 | 379 768 | Common Voice (10.7 M) |
| Italian | 2.5 MB | 4.0 MB | 53 730 | 485 341 | 93 451 | 312 534 | Common Voice (9.0 M) |
| Portuguese | 0.4 MB | 0.9 MB | 35 275 | 54 771 | 6 368 | 16 215 | Common Voice and UD treebanks (0.7 M) |

The model (tools/dicts/build_prediction_packs.py): interpolated modified Kneser-Ney smoothing (Chen and Goodman, 1998) over
the words of the language's own dictionary, word pairs kept when seen at least twice and triples at least three times (the
share of the others goes to the shorter context, so nothing is lost but detail), written in back-off form and quantised to a
byte per probability (prediction/docs/kdlm-format.md). The text is the same pinned, openly licensed text as the built-in
tables (tools/dicts/predpacks/README.md: Mozilla Common Voice, CC0; for Portuguese also two Universal Dependencies treebanks,
CC BY-SA 4.0), with the same held-out rule: no sentence of the bench's samples, and none of hash buckets 0 and 1, is counted.
The models are licensed under CC BY-SA 4.0 (<https://creativecommons.org/licenses/by-sa/4.0/>): their words are Kaon's
dictionaries' (CC BY-SA 4.0, adapted from wordfreq and its sources). The release carries the credit as
`NOTICE-prediction.txt`: the models' notice followed by the dictionaries' notice in full.

Tried and left out: a log-linear mix of model and built-in pairs (no better than the linear one), counting raw pairs instead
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
install typing each held-out sentence, with and without the model:

| text | next word top-1 | top-3 | completion after 2 letters, top-1 / top-3 | keystroke savings | auto-correct, n1 taps: WER after |
|---|---|---|---|---|---|
| English, Kaon's chat and prose | 14.3 → **15.7** | 27.1 → **28.0** | 44.1 / 55.2 → **45.3 / 56.2** | 40.2 → **40.9** | 0.64 → 0.69 |
| English, Common Voice | 10.4 → **13.7** | 21.0 → **24.1** | 36.5 / 44.7 → **37.5 / 46.4** | 34.6 → **36.2** | 0.86 → 0.86 |
| German | 6.2 → **9.8** | 13.6 → **17.0** | 34.7 / 44.6 → **36.3 / 46.3** | 32.4 → **34.0** | 3.25 → 3.28 |
| French | 7.5 → **10.7** | 14.7 → **19.0** | 30.2 / 37.2 → **31.7 / 38.5** | 29.8 → **31.6** | 1.46 → 1.43 |
| Spanish | 14.2 → **19.4** | 24.8 → **31.9** | 24.1 / 29.2 → **26.6 / 31.8** | 33.2 → **36.9** | 1.02 → 1.02 |
| Italian | 9.6 → **15.4** | 18.8 → **26.4** | 20.3 / 27.6 → **23.4 / 31.1** | 31.9 → **36.1** | 1.38 → 1.38 |
| Portuguese | 10.4 → **12.3** | 20.0 → **23.3** | 28.5 / 37.3 → **30.1 / 38.5** | 33.4 → **34.9** | 0.71 → 0.71 |

False corrections are unchanged in every row (clean typing and n1). The mix (0.8 model, 0.2 built-in) and the bonus were
chosen on the tuning split (`-Pkaon.benchPacksSplit=tune -Pkaon.benchPacksGrid=...`): a weight of 0.6 or 0.9 and a steeper
bonus moved top-3 by under a point either way, and 0.8 keeps the built-in pairs' chat in. Keeping the built-in pair's bonus
for completions when larger was chosen the same way: on the tuning split it gains or ties in English, German and French
(completion after 2 letters +0.1 to 0.3 top-1, nothing else moves); without it English chat completions lost half a point
(44.1 / 55.2 → 43.6 / 54.8 in the first version of this mix). A lower completion weight (0.6) brought English auto-correct back
to 0.64 on Kaon's text but lost completions in German and French on both splits, so it was not taken.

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
* Publishing is the owner's: the Publish downloads workflow, kind `prediction` (`tools/dicts/publish_prediction_packs.sh`),
  as for the other downloads (docs/UPDATES.md). A changed model needs a new tag (`prediction_packs.py --write --release
  prediction-packs-2`, then `downloads.py write-manifest prediction`).

## Limits

* The text is read-aloud sentences (Wikipedia, books, parliament): formal. Chat-like text gains less; the built-in pairs
  keep a fifth of the weight for that reason.
* Portuguese has little open text (0.7 M words); its model is small and gains little.
* Only the two words before count, and only within a sentence.
* English auto-correct on Kaon's chat and prose (n1 taps) goes from 0.64 to 0.69 % WER with the model: about one word of
  2333, with no new false correction; a cheap fix (a lower completion weight) cost completions elsewhere, so it stays.
* Built for English, German, French, Spanish, Italian and Portuguese only. The method is the same for any language with
  enough open text (`build_prediction_packs.py --langs nl,pl,...`); the others were not built or measured here.
