# Kaon Bench

A reproducible measurement of what Kaon's typing does for the person typing: next-word and completion suggestions, keystroke
savings, auto-correct under simulated sloppy taps, swipe, the flick-up words, emoji suggestions and what it all costs. It
runs on the JVM against the real code (the same `InputLogic`, `KdicSuggestionProvider`, dictionaries, layouts, hit test and
swipe decoder that ship), with default settings, on held-out text that was never used to tune Kaon. Measurement only: nothing
here changes how the keyboard behaves.

    ./gradlew kaonBench                              # about 8 minutes on 4 cores
    ./gradlew kaonBench -Pkaon.benchBaseline=update  # also make the new numbers the baseline

It writes the tables below (between the markers), [benchmark/kaon-bench.json](benchmark/kaon-bench.json) (every number, with
the git sha, date and JVM) and the raw parts in `build/kaon-bench/`. `./gradlew test` does not run the bench (the bench tests
are skipped unless the `kaonBench` task asks for them); it only runs `BenchBaselineTest`, which checks the committed numbers
against [benchmark/baseline.json](benchmark/baseline.json) and is deterministic.

Where the code is:

| part | file |
|---|---|
| typing into the real `InputLogic` and reading the bar | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/Typist.kt` |
| simulated taps (touch model) | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/TouchModel.kt` |
| the text | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/BenchText.kt` |
| the run, emoji, cost, report | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/KaonBenchTest.kt`, `BenchReport.kt` |
| regression check against the baseline | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/BenchBaselineTest.kt` |
| flick-up words | `prediction/src/test/kotlin/io/github/namanwtf/kaon/prediction/bench/FlickBench.kt` |
| swipe | `swipe/src/test/kotlin/io/github/namanwtf/kaon/swipe/bench/SwipeBench.kt` |
| cost on the emulator (E2E log line) | `app/src/androidTest/kotlin/io/github/namanwtf/kaon/e2e/BenchTimingTest.kt` |
| head-to-head against other keyboards | `app/src/androidTest/kotlin/io/github/namanwtf/kaon/e2e/HeadToHeadBench.kt`, `.github/workflows/bench-keyboards.yml` |

## What is measured, exactly

Every sentence is typed into a fresh text field (plain text, sentence capitals, as a chat app's field) with a fresh
suggestion provider that has learned nothing, so the numbers are those of a new install and do not depend on the order of the
sentences. The bar has 3 slots: between words all 3 are next-word suggestions; once letters are typed the first slot repeats
what is typed (the "typed" slot) and the other two are suggestions. Words are compared without case.

* **Next word top-1 / top-3**: at the start of every word of the text (before its first letter), whether the bar's first slot
  (top-1) or any of its 3 slots (top-3) is that word. "Every word" includes the first word of each sentence; "after a word"
  leaves them out.
* **Completion top-1 / top-3 after k letters** (k = 1, 2, 3): after the first k letters of a word longer than k letters,
  whether the first slot that is not the typed slot (top-1) or any slot but the typed one (top-3) is the word.
* **Keystroke savings (KSR)**: an ideal user types the text character by character and taps a suggestion the moment the bar
  shows the word they are typing (1 keystroke for the tap). The tapped word comes with a space, so the text's own space after
  it is not typed. The user taps only where the text goes on with a space, sentence punctuation or its end (not before a
  hyphen or an apostrophe). KSR = (characters of the text - keystrokes used) / characters of the text. The replayed text is
  compared with the original (without case and spaces before punctuation); the table says how many sentences came out
  different, which is a check on the replay, not a quality figure.
* **Auto-correct**: every letter of the text is tapped with simulated noise (below) on the shipped layout, and the keyboard's
  own hit test decides which key the tap lands on; spaces and punctuation are typed exactly. Then, word by word:
  * *word error rate before correction*: words whose typed letters differ from the intended word, of all words;
  * *word error rate after auto-correct*: words the field holds that differ from the intended word, of all words (the
    committed WER);
  * *mistyped words fixed*: of the words typed wrong, the share the field holds right;
  * *false-correction rate*: of the words typed right, the share the keyboard changed to something else;
  * *typed valid words kept as typed* (the "never correct a valid word" rate): of the typed words that are in the
    dictionary, whether intended or not, the share left as typed;
  * *real-word errors*: slips that made another valid word (auto-correct cannot know), of all words.
  * *clean*: the same with every letter typed exactly, which shows false corrections alone.
* **Swipe**: synthetic strokes through the key centres of the word with Gaussian noise per point (standard: sd 0.18 key;
  sloppy: sd 0.30 key and overshoot at corners) on a QWERTY layout of 1080 x 480 px, decoded by the shipped neural decoder
  (and the model-free fallback), top-1 and top-3 of its candidates. Sets: the 10 000 most frequent words of the dictionary
  with at least two different letters (each once, and weighted by how often the word is used), and the words of the held-out
  sentences; plus the 6 recorded strokes in the repository (2 real traces, 4 golden decoder cases).
* **Flick-up words** and **emoji**: the existing measurements (`FlickEvaluation`, `FlickReplay`, `EmojiReplayTest`) run on
  their held-out text, reported as they define them (hit = the next word is on its key; keys = how many keys show a word;
  wrong = shown words that were not the next one; emoji hit rate = messages that call for an emoji where one that fits was
  offered; false offers = offers where no emoji fits).
* **Cost** (JVM proxies; a phone is slower and ART lays out memory differently): CPU time of the question the bar asks on
  every key (`SuggestionProvider.suggest`), p50 and p95 after the first 500 calls; time to parse a dictionary and to have its
  engine ready (median of 5); heap growth of one language's engine after full collections; swipe decode CPU time per word.
  The E2E run logs the same per-key CPU p50 / p95 and the English dictionary's load time measured on the emulator
  (`BenchTimingTest`, a log line "KaonBench emulator: ..." in the E2E step's output).

### Simulated taps

The touch model is the dual Gaussian distribution model of finger touch: in each direction the touch spread is
sigma^2 = alpha W^2 + sigma_a^2, W the key's size in mm (Bi and Zhai, "Predicting Finger-Touch Accuracy Based on the Dual
Gaussian Distribution Model", UIST 2016, [doi:10.1145/2984511.2984546](https://doi.org/10.1145/2984511.2984546); the model of
Bi, Li and Zhai, "FFitts law", CHI 2013). Parameters: the paper's generic finger values as we read them, alpha_x = 0.0075,
sigma_a,x^2 = 1.296 mm^2, alpha_y = 0.0108, sigma_a,y^2 = 1.153 mm^2, read as variances. The full text could not be opened
while this was written, so the reading (variances, not standard deviations) is not re-checked; read as standard deviations
the spread would be larger. That is why there are two levels of spread. The layout is 1080 px wide and taken as 68 mm (a
6.5 inch phone), so a QWERTY letter key is about 6.2 x 8.8 mm.

* **n1**: the model as is (sd about 0.19 key widths across and 0.15 row heights down);
* **n2**: 1.5 times that spread (hurried typing);
* **n3**: n1 plus a systematic offset of 1.86 mm down (about 0.21 rows), standing for one-thumb typing. The figure is
  attributed to Lehmann and Kipp, "How to Hold Your Phone When Tapping: A Comparative Study of Performance, Precision, and
  Errors" (MobileHCI 2018); it and its direction could not be checked against the paper, so n3 is a modelling choice of a
  plausible size, not a measured constant.

A tap that lands off the letter keys (shift, delete, the space bar) is drawn again: the bench measures letter slips. The
random seed is fixed, so every run types the same taps.

### The text and its licences

All of it is held out: none was used to tune Kaon's rules or data, and none comes from the sources the dictionaries were
built from.

| corpus | what | source and licence |
|---|---|---|
| en (Kaon text) | 273 sentences of chat, prose and lower-case chat (`prediction/src/test/resources/replay_{chat,prose,lower}_en.txt`) | written for Kaon, CC0; written by the authors of the curated word tables, so not independent of them |
| en, de, fr (Common Voice) | 400 sentences per language drawn with a fixed seed (`prediction/src/test/resources/bench/cv_*.txt`, `tools/bench/make_cv_sample.py`) | Mozilla Common Voice sentence collector, `server/data/<lang>/sentence-collector.txt` at commit `607e80594d06b65968af503d15fe60f81b7da2d2` of github.com/common-voice/common-voice; CC0 1.0 per that repository's README |
| Hinglish | 151 messages, romanised Hindi mixed with English (`prediction/src/test/resources/hinglish_corpus.txt`, the part before its typo pairs) | written for Kaon, CC0 |
| flick-up words | Oscar Wilde, "The Importance of Being Earnest" (1895), test part; Kaon's two held-out chat sets | public domain; written for Kaon, CC0 |
| emoji | 184 held-out chat messages with the emoji that would fit (`app/src/test/resources/emoji/chat_heldout_en.txt`) | written for Kaon, CC0 |
| head-to-head | 60 lower-case sentences, letters and spaces only, 30 from Kaon's replay text and 30 from the Common Voice sample (`app/src/androidTest/assets/bench/h2h_sentences_en.txt`, `tools/bench/make_h2h_sentences.py`) | as above, CC0 |

Common Voice sentences are sentences contributed for people to read aloud: mostly formal written language, not chat, which
is why every English number is given for both corpora.

### The baseline and the regression check

`kaonBench` fails when a headline number is worse than [benchmark/baseline.json](benchmark/baseline.json) by more than its
margin (`BenchReport.HEADLINE`: 1 point for prediction, completion, KSR, swipe and the flick-up words; 0.5 point for the
committed WER at n1; 0.3 point for false corrections; 2 points for the emoji hit rate and 0.5 per 100 words for false emoji
offers). The bench is deterministic (fixed seeds, fixed text), so
the margins only absorb deliberate small trade-offs; cost numbers are never checked, they depend on the machine. The always-on
`BenchBaselineTest` (part of `./gradlew test`) only compares the committed JSON with the committed baseline and checks that
this page was generated from that JSON, so it cannot be flaky.

## Results

<!-- kaon-bench:generated:begin -->
_Generated by `./gradlew kaonBench` on 2026-12-07 at commit `a6e3e9196f4b+local-changes` (OpenJDK 64-Bit Server VM 21.0.13.1, Linux amd64, 4 CPUs). Do not edit between the markers; the JSON is [docs/benchmark/kaon-bench.json](benchmark/kaon-bench.json)._

### Text

| corpus | layout | sentences | words |
|---|---|---|---|
| en (Kaon text) | `en_qwerty` | 273 | 2333 |
| en (Common Voice) | `en_qwerty` | 400 | 3496 |
| Hinglish | `hi_latn_qwerty` | 151 | 687 |
| de (Common Voice) | `de_qwertz` | 400 | 3323 |
| fr (Common Voice) | `fr_azerty` | 400 | 3280 |

### Prediction and completion (suggestion bar, 3 slots)

| metric | en (Kaon text) | en (Common Voice) | Hinglish | de (Common Voice) | fr (Common Voice) |
|---|---|---|---|---|---|
| next word top-1 (every word) | 14.3 % | 10.4 % | 10.5 % | 2.8 % | 3.6 % |
| next word top-3 (every word) | 27.1 % | 21.0 % | 21.1 % | 4.7 % | 7.0 % |
| next word top-1 (after a word) | 14.4 % | 10.8 % | 12.7 % | 2.5 % | 4.0 % |
| next word top-3 (after a word) | 27.5 % | 20.7 % | 24.1 % | 4.5 % | 7.5 % |
| completion top-3 after 1 letter | 40.2 % | 35.5 % | 31.0 % | 23.8 % | 33.3 % |
| completion top-3 after 2 letters | 54.7 % | 44.3 % | 56.0 % | 43.1 % | 36.0 % |
| completion top-3 after 3 letters | 72.5 % | 54.8 % | 72.0 % | 49.5 % | 45.9 % |
| completion top-1 after 1 letter | 29.4 % | 25.3 % | 20.2 % | 14.4 % | 22.2 % |
| completion top-1 after 2 letters | 43.4 % | 36.0 % | 40.9 % | 31.5 % | 27.9 % |
| completion top-1 after 3 letters | 57.0 % | 42.8 % | 56.5 % | 35.3 % | 35.5 % |
| **keystroke savings (KSR)** | **40.1 %** | **34.5 %** | **37.3 %** | **29.7 %** | **27.5 %** |
| sentences whose text came out different (KSR replay) | 0 of 273 | 2 of 400 | 0 of 151 | 4 of 400 | 5 of 400 |

### Auto-correct under simulated taps

Touch model: n1 = dual Gaussian, generic finger (sd 0.19 key widths across, 0.15 row heights down); n2 = 1.5x the spread (hurried typing) (sd 0.28 key widths across, 0.22 row heights down); n3 = dual Gaussian + thumb offset 1.86 mm down (sd 0.19 key widths across, 0.15 row heights down). Clean = every letter typed exactly.

| metric | en (Kaon text) | en (Common Voice) | Hinglish | de (Common Voice) | fr (Common Voice) |
|---|---|---|---|---|---|
| clean: correct words changed (false corrections) | 0.0 % | 0.1 % | 0.0 % | 0.1 % | 0.2 % |
| n1: word error rate before correction | 3.0 % | 2.7 % | 1.0 % | 7.3 % | 3.1 % |
| **n1: word error rate after auto-correct** | **1.0 %** | **1.3 %** | **0.6 %** | **4.0 %** | **2.0 %** |
| n1: mistyped words fixed | 66.2 % | 55.8 % | 42.9 % | 46.1 % | 41.2 % |
| n1: false-correction rate (right words changed) | 0.0 % | 0.1 % | 0.0 % | 0.1 % | 0.2 % |
| n1: typed valid words kept as typed | 100.0 % | 99.9 % | 100.0 % | 99.8 % | 100.0 % |
| n1: real-word errors (slip gave another valid word), of all words | 0.3 % | 0.3 % | 0.1 % | 1.0 % | 0.7 % |
| n2: word error rate before correction | 28.0 % | 30.1 % | 27.4 % | 41.8 % | 28.8 % |
| **n2: word error rate after auto-correct** | **12.6 %** | **15.0 %** | **14.8 %** | **26.3 %** | **17.1 %** |
| n2: mistyped words fixed | 55.1 % | 50.4 % | 45.7 % | 37.2 % | 40.8 % |
| n2: false-correction rate (right words changed) | 0.0 % | 0.0 % | 0.0 % | 0.1 % | 0.1 % |
| n2: typed valid words kept as typed | 99.6 % | 99.3 % | 99.8 % | 98.7 % | 99.5 % |
| n2: real-word errors (slip gave another valid word), of all words | 3.8 % | 3.8 % | 4.5 % | 6.3 % | 5.5 % |
| n3: word error rate before correction | 9.3 % | 8.6 % | 9.2 % | 13.4 % | 9.3 % |
| **n3: word error rate after auto-correct** | **5.2 %** | **5.7 %** | **5.8 %** | **9.5 %** | **6.0 %** |
| n3: mistyped words fixed | 43.8 % | 34.1 % | 36.5 % | 29.7 % | 36.7 % |
| n3: false-correction rate (right words changed) | 0.0 % | 0.1 % | 0.0 % | 0.1 % | 0.2 % |
| n3: typed valid words kept as typed | 100.0 % | 100.0 % | 100.0 % | 99.8 % | 100.0 % |
| n3: real-word errors (slip gave another valid word), of all words | 0.9 % | 0.8 % | 1.7 % | 1.9 % | 1.5 % |

### Swipe (synthetic strokes, neural decoder as shipped; QWERTY 1080 x 480 px)

| set | en top-1 | en top-3 | Hinglish top-1 | Hinglish top-3 |
|---|---|---|---|---|
| 10k most frequent words, each once, standard noise (sd 0.18 key) | 89.1 % | 97.5 % | 72.6 % | 92.0 % |
| same, weighted by word frequency, standard noise (sd 0.18 key) | 96.1 % | 99.3 % | 86.5 % | 96.9 % |
| words of the held-out sentences, standard noise (sd 0.18 key) | 93.0 % | 97.2 % | 86.1 % | 97.6 % |
| 10k most frequent words, each once, sloppy (sd 0.30 key, overshoot) | 87.0 % | 97.1 % | 70.2 % | 90.7 % |
| same, weighted by word frequency, sloppy (sd 0.30 key, overshoot) | 94.6 % | 99.2 % | 85.9 % | 95.9 % |
| words of the held-out sentences, sloppy (sd 0.30 key, overshoot) | 91.5 % | 97.2 % | 83.3 % | 94.7 % |
| model-free fallback, 10k words, standard noise | 74.8 % | 82.1 % | - | - |
| recorded strokes in the repository (count right of 6) | 6 | 6 | - | - |

Held-out swipe words: en 5553 (0.7 % not in the dictionary), Hinglish 678.

### Flick-up words on the keys (English, contextual rule as shipped)

| held-out text | start of sentence: hit / keys / wrong | after a word | 1 letter typed | 2 letters typed |
|---|---|---|---|---|
| play (1895), test part | 37.4 % / 16.0 / 57.2 % | 28.5 % / 8.1 / 35.5 % | 40.5 % / 2.0 / 25.2 % | 53.0 % / 2.5 / 23.8 % |
| chat messages | 63.9 % / 16.0 / 33.6 % | 48.4 % / 9.3 / 34.6 % | 58.2 % / 1.9 / 17.9 % | 70.5 % / 2.2 / 15.5 % |
| chat messages, second set | 50.3 % / 16.0 / 48.3 % | 47.5 % / 9.3 / 33.2 % | 59.3 % / 1.9 / 20.7 % | 69.9 % / 2.1 / 15.4 % |
| keystrokes a flick saves (FlickReplay): chat / prose / lower-case chat | 47.8 % | 46.1 % | 49.2 % |  |

### Emoji suggestions (English held-out chat, 184 messages)

| hit rate | offers that fit | false offers per 100 words | offers per 100 words | offers per 100 words in messages that call for none |
|---|---|---|---|---|
| 77.5 % | 79.0 % | 4.6 | 21.7 | 4.6 |

### Cost (desktop JVM: a proxy, a phone is slower)

| language | bar question per key, CPU p50 / p95 | load: parse / ready (ms) | file (KB) | engine heap (MB) | swipe decode CPU p50 / p95 (ms) | swipe lexicon build (ms) / size (MB) |
|---|---|---|---|---|---|---|
| en | 98 / 751 µs | 2.7 / 2.8 | 609 | 1.4 | 1.77 / 2.91 | 2314 / 2.5 |
| hi-latn | 86 / 827 µs | 1.8 / 1.8 | 392 | 0.7 | 1.72 / 2.65 | 306 / 2.2 |
| de | 130 / 1081 µs | 2.0 / 4.4 | 424 | 0.7 | - | - |
| fr | 97 / 902 µs | 1.7 / 3.8 | 347 | 0.6 | - | - |

All 35 shipped dictionaries: parse median 1.3 ms (max 2.7), ready (parse, engine, table of best words per letter) median 3.1 ms (max 4.5).
<!-- kaon-bench:generated:end -->

### What the numbers show

* **English is strong on the basics, the other languages lack a next-word table.** Next-word top-3 is 27 % on Kaon's chat
  and prose text and 21 % on formal Common Voice English, Hinglish 21 %; German and French are at 5 % and 7 %, because only
  English and Hinglish ship a bigram table (`tools/dicts/README.md`: wordfreq, the source of the other languages, has no
  word pairs). Their KSR (30 % and 28 %) comes from completions alone.
* **Auto-correct is conservative.** False corrections stay at or below 0.2 % at every level and valid words are kept as
  typed 98.7 to 100 % of the time, but it fixes only 41 to 66 % of the mistyped words at n1 and 37 to 55 % at n2. German
  suffers most (7.3 % of words mistyped at n1, 4.0 % after): its long compounds offer more letters to slip on.
* **The thumb offset hurts more than its size suggests.** n3 (n1 plus 0.21 rows down) leaves 5 to 10 % of words wrong after
  correction against 1 to 4 % at n1: a systematic offset is something a decoder with a touch model could learn, and Kaon's
  correction works on letters, not on where the finger landed.
* **Swipe is good on English, weaker on Hinglish's long tail**: 89 % top-1 on 10 000 words each once (96 % weighted by use),
  73 % on Hinglish. The model-free fallback reaches 75 %.
* Two things the replay found (they are behaviours, not bench errors, and the bench does not change them): in French, a word
  tapped in the bar before "!" or "?" loses the space French puts before them (smart punctuation pulls the mark to the word);
  and a word tapped before a hyphen gets a space before the hyphen.

## Published reference numbers

None of these were measured by Kaon, and none is directly comparable: different text, different users, different
definitions, often live traffic. They are here to give a sense of scale. "Not published" means no number was found in a
primary source by the vendor or the project.

| keyboard or system | metric as published | number | source | comparability with Kaon Bench |
|---|---|---|---|---|
| Gboard, federated CIFG LSTM (2018) | next-word recall, top-1 / top-3, server-hosted logs | 16.4 % / 27.0 % | Hard et al., "Federated Learning for Mobile Keyboard Prediction", 2018, [arXiv:1811.03604](https://arxiv.org/abs/1811.03604), Table 3 | closest to "next word top-1 / top-3, every word"; real English (US) typing logs, a neural model, no letters typed |
| Gboard, server-trained CIFG (2018) | same | 16.5 % / 27.1 % | same paper | same |
| Gboard's n-gram FST baseline (2018) | same | 13.0 % / 22.1 % | same paper | same; an n-gram model like Kaon's |
| Gboard, federated CIFG, client caches | next-word recall, top-1 | 15.8 % (n-gram 12.5 %) | same paper, Table 4 | top-1 only |
| Gboard decoder, simulated noisy typing on Enron e-mail | word error rate: no language model / with LM / personalised LM | 38.4 % / 5.7 % / 4.6 % | Fowler et al., "Effects of Language Modeling and its Personalization on Touchscreen Typing Performance", CHI 2015, [doi:10.1145/2702123.2702503](https://doi.org/10.1145/2702123.2702503) | the closest to "WER after auto-correct", but their noise is much stronger (38.4 % of words wrong before decoding against Kaon's 28 to 42 % at n2) and their decoder uses touch coordinates |
| Gboard, spatial model personalisation | typing speed and decoder accuracy, live | small, significant relative gains (exact figures not checked) | Sivek and Riley, "Spatial model personalization in Gboard", 2022, [arXiv:2209.11311](https://arxiv.org/abs/2209.11311) | live A/B, no absolute rate comparable with the bench |
| Gboard, emoji prediction | emoji prediction recall | reported, not quoted here (the table could not be read reliably) | Ramaswamy et al., "Federated Learning for Emoji Prediction in a Mobile Keyboard", 2019, [arXiv:1906.04329](https://arxiv.org/abs/1906.04329) | different definition (emoji as next token) |
| SwiftKey | words predicted without typing a letter | "around a third of words, in English" (interview claim) | Ben Medlock, co-founder, NPR All Tech Considered, 2017-12-25, [npr.org](https://www.npr.org/2017/12/25/573415866/a-look-at-how-word-prediction-software-works) | roughly "next word top-3", unmeasured claim |
| SwiftKey (Microsoft, 2025) | differentially private transformer LM | relative gains only | [arXiv:2505.05648](https://arxiv.org/abs/2505.05648) | no absolute number |
| Research: language-model personalisation | keystroke savings, WER, simulated noisy typing of 44 users, 3 suggestions | +9.9 % relative KS, -36 % relative WER against a static LM | Adhikary and Vertanen, "Language Model Personalization for Improved Touchscreen Typing", Interspeech 2023, [doi:10.21437/Interspeech.2023-276](https://doi.org/10.21437/Interspeech.2023-276) | relative only; the absolute KS was not checked |
| Research: 37 370 volunteers typing on their phones | entry rate, uncorrected errors | 36.2 WPM, 2.3 % | Palin et al., "How do People Type on Mobile Devices? Observations from a Study with 37,000 Volunteers", MobileHCI 2019, [doi:10.1145/3338286.3340120](https://doi.org/10.1145/3338286.3340120) | real users and their own keyboards; auto-correct users were faster |
| CleverKeys (open source; Kaon's swipe encoder comes from it) | swipe top-1 on 2 400 held-out English swipes | 89.3 % | CleverKeys README, [github.com/tribixbite/CleverKeys](https://github.com/tribixbite/CleverKeys) (read 2026-12-07) | real swipes; Kaon's synthetic strokes give 89.1 % on 10k words each once |
| FUTO Keyboard | any | not published | | |
| HeliBoard, AOSP LatinIME, FlorisBoard, AnySoftKeyboard | any | not published | | measured side by side in "Head-to-head (emulator)" below |

## Where Kaon stands

* **English next word**: on its own chat and prose text Kaon's top-3 (27.1 %) matches what Gboard's neural model reached on
  its logs in 2018 (27.0 %), and its top-1 (14.3 %) sits between Gboard's n-gram baseline (13.0 %) and the neural model
  (16.4 %). On formal Common Voice English it is lower (10.4 / 21.0 %). Different text, so this places Kaon in the range of
  a good n-gram keyboard, not ahead of a neural one.
* **Other languages**: well behind anything with a language model for the next word (German 4.7 %, French 7.0 % top-3).
* **Auto-correct**: almost never changes a right word, but leaves about half of the slips in place. Against Fowler et al.'s
  simulation the gap is the spatial model: they decode from touch coordinates; Kaon sees only the letters.
* **Swipe**: on par with the CleverKeys figure it comes from, on synthetic strokes; real traces are few (6).
* **Cost**: well under a millisecond of desktop CPU per key at p50, a few ms to load a language; a phone needs its own numbers
  (E2E log line, and a real phone).

## What would help most

1. **Next-word data for every language** (a small, licensed bigram table per language, or a compact on-device model shared
   across languages). Success: German and French next-word top-3 from 5 to 7 % to at least 15 %, and their KSR up by 5
   points or more, with English unchanged.
2. **Auto-correct that knows where the finger landed** (a spatial model: the touch point's distance to each key, not only the
   letter, with an offset learned on the phone over time). Success: committed WER at n2 and n3 down by a third (en 12.6 % to
   about 8 %, n3 5.2 % to about 3.5 %), fixed share at n1 above 75 %, false corrections still at or below 0.2 %.
3. **Better English completion from the first letters** (rank completions with the previous word, as the next-word table
   already does between words). Success: completion top-3 after 1 letter from 40 / 36 % to 50 %, KSR on Common Voice English
   from 34.5 % to 38 %, next-word top-1 nearer Gboard's 16 %.

## Head-to-head (emulator)

HEAD_TO_HEAD_PLACEHOLDER

## Limits

* Simulated users: the ideal KSR user never misses a suggestion, and the touch model is generic, not anyone's hand.
* The text is small (a few thousand words per language) and the Kaon-written parts share authors with the curated tables.
* Swipe strokes are synthetic; the decoder was trained on real swipes, so real traces may score differently.
* The cost numbers are desktop JVM numbers. CPU time on a phone, ART's memory layout, battery and real latency need a phone.
* Learning is off by design (a fresh provider per sentence): what Kaon learns from its user is not measured.
