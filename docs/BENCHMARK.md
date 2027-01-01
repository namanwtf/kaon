# Kaon Bench

A reproducible measurement of what Kaon's typing does for the person typing: next-word and completion suggestions, keystroke
savings, auto-correct under simulated sloppy taps, swipe, the flick-up words, emoji suggestions and what it all costs. It
runs on the JVM against the real code (the same `InputLogic`, `KdicSuggestionProvider`, dictionaries, layouts, hit test and
swipe decoder that ship), with default settings, on held-out text that was never used to tune Kaon. Measurement only: nothing
here changes how the keyboard behaves.

    ./gradlew kaonBench                              # about 22 minutes on 4 cores (every language)
    ./gradlew kaonBench -Pkaon.benchLanguages=only   # the app part measures only the languages, into build/kaon-bench/languages.tsv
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
| typing habits (a simulated person with their own shorthand and typos) | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/HabitsBench.kt`, `HabitsBenchTest.kt` |
| several languages at once (mixed-language messages) | `app/src/test/kotlin/io/github/namanwtf/kaon/bench/MixedBench.kt`, `MixedBenchTest.kt`, `MixedTuning.kt` |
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
  sentences; plus the 6 recorded strokes in the repository (2 real traces, 4 golden decoder cases). Every stroke is decoded
  twice, with the matching now and with that of 0.1.22 ("Sharper swipe matching", "Better short words" and "Better long words" off). Every other language with a letter
  layout gets the same on its own layout's key geometry (read from its `.layout` file): its 2 000 most frequent words and up
  to 1 500 words of its held-out sentences (`SwipeBench.languages`).
* **Flick-up words** and **emoji**: the existing measurements (`FlickEvaluation`, `FlickReplay`, `EmojiReplayTest`) run on
  their held-out text, reported as they define them (hit = the next word is on its key; keys = how many keys show a word;
  wrong = shown words that were not the next one; emoji hit rate = messages that call for an emoji where one that fits was
  offered; false offers = offers where no emoji fits).
* **Cost** (JVM proxies; a phone is slower and ART lays out memory differently): CPU time of the question the bar asks on
  every key (`SuggestionProvider.suggest`), p50 and p95 after the first 500 calls; time to parse a dictionary and to have its
  engine ready (median of 5); heap growth of one language's engine after full collections; swipe decode CPU time per word.
  The E2E run logs the same per-key CPU p50 / p95 and the English dictionary's load time measured on the emulator
  (`BenchTimingTest`, a log line "KaonBench emulator: ..." in the E2E step's output, and a second one for the same questions
  with each letter's tap).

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
random seed is fixed, so every run types the same taps. Every tap goes through the keyboard with its position, as a finger's
would (spatial auto-correct uses it, [AUTOCORRECT.md](AUTOCORRECT.md)); a letter typed without noise (clean, and the
prediction and KSR runs) is tapped in the middle of its key.

### The text and its licences

All of it is held out: none was used to tune Kaon's rules or data, and none comes from the sources the dictionaries were
built from.

| corpus | what | source and licence |
|---|---|---|
| en (Kaon text) | 273 sentences of chat, prose and lower-case chat (`prediction/src/test/resources/replay_{chat,prose,lower}_en.txt`) | written for Kaon, CC0; written by the authors of the curated word tables, so not independent of them |
| en, de, fr (Common Voice) | 400 sentences per language drawn with a fixed seed (`prediction/src/test/resources/bench/cv_*.txt`, `tools/bench/make_cv_sample.py`) | Mozilla Common Voice sentence collector, `server/data/<lang>/sentence-collector.txt` at commit `607e80594d06b65968af503d15fe60f81b7da2d2` of github.com/common-voice/common-voice; CC0 1.0 per that repository's README |
| Hinglish | 151 messages, romanised Hindi mixed with English (`prediction/src/test/resources/hinglish_corpus.txt`, the part before its typo pairs) | written for Kaon, CC0 |
| Hinglish (Hinglish-TOP) | 300 code-switched requests to an assistant drawn from the test split of Hinglish-TOP (`bench/htop_hi-latn.txt`, `tools/bench/make_heldout.py`); the next-word table never counted that split | github.com/google-research-datasets/Hinglish-TOP-Dataset at commit `fdd3998a`, Apache-2.0 |
| 27 other languages (es it pt nl sv da nb fi pl cs ru uk el tr he ar hi ca bg hu ro id sk sl lt lv is) | up to 300 sentences per language (`bench/cv_<lang>.txt`, `tools/bench/make_heldout.py`; Greek 101, Hebrew 86, Hindi 252), from the 5 % of the text that the next-word tables of `tools/dicts/fetch_ngrams.py` never count | Common Voice as above (CC0); where Common Voice has too few sentences, Universal Dependencies treebanks fill up (nb fi el he id sk sl lv is; CC BY-SA 4.0, UD_Finnish-FTB CC BY 4.0; credit in `tools/dicts/ngrams/README.md`) |
| flick-up words | Oscar Wilde, "The Importance of Being Earnest" (1895), test part; Kaon's two held-out chat sets | public domain; written for Kaon, CC0 |
| emoji | 184 held-out chat messages with the emoji that would fit (`app/src/test/resources/emoji/chat_heldout_en.txt`) | written for Kaon, CC0 |
| typing habits | chat messages as one person means them, a tuning set of 61 (`prediction/src/test/resources/bench/habits_tune_en.txt`) and a separate evaluation set of 79 (`habits_eval_en.txt`) | written for Kaon, CC0; the tuning set was used to set the rules, the evaluation set never was |
| several languages at once | messages that mix English with Hinglish, Spanish or French; per pair a tuning set (`prediction/src/test/resources/bench/mixed_{hinglish,es,fr}_tune.txt`: 79, 40, 40 messages) and a separate evaluation set (`mixed_{hinglish,es,fr}_eval.txt`: 205, 114, 115; the second part of each added with the review of the mix, and a third Hinglish part of chat shorthand and "toh" after English words with the second review, each written before any result on it was seen) | written for Kaon, CC0; the tuning sets were used to choose `MixConfig`, the evaluation sets never were; English cost tuned on the Common Voice tuning split (`tune_cv_en.txt`), not on the held-out English text |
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
_Generated by `./gradlew kaonBench` on 2027-01-01 at commit `34ed97d56577` (OpenJDK 64-Bit Server VM 21.0.13.1, Linux amd64, 4 CPUs). Do not edit between the markers; the JSON is [docs/benchmark/kaon-bench.json](benchmark/kaon-bench.json)._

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
| next word top-1 (every word) | 14.3 % | 10.4 % | 12.1 % | 6.2 % | 7.5 % |
| next word top-3 (every word) | 27.1 % | 21.0 % | 23.3 % | 13.6 % | 14.7 % |
| next word top-1 (after a word) | 14.4 % | 10.8 % | 14.7 % | 6.3 % | 7.3 % |
| next word top-3 (after a word) | 27.5 % | 20.7 % | 26.9 % | 13.4 % | 14.9 % |
| completion top-3 after 1 letter | 40.2 % | 35.5 % | 30.9 % | 28.5 % | 35.3 % |
| completion top-3 after 2 letters | 55.2 % | 44.7 % | 56.6 % | 44.6 % | 37.2 % |
| completion top-3 after 3 letters | 72.3 % | 54.6 % | 72.6 % | 50.3 % | 47.0 % |
| completion top-1 after 1 letter | 29.4 % | 25.3 % | 21.4 % | 19.5 % | 24.6 % |
| completion top-1 after 2 letters | 44.1 % | 36.5 % | 42.7 % | 34.7 % | 30.2 % |
| completion top-1 after 3 letters | 57.5 % | 43.2 % | 58.1 % | 36.3 % | 37.2 % |
| **keystroke savings (KSR)** | **40.2 %** | **34.6 %** | **38.3 %** | **32.4 %** | **29.8 %** |
| sentences whose text came out different (KSR replay) | 0 of 273 | 1 of 400 | 0 of 151 | 3 of 400 | 6 of 400 |

### Every language (held-out samples, 3 slots, n1 taps)

The languages without a column above, each on its own held-out sample (tools/bench/make_heldout.py), with German and French repeated from the tables above. Next-word top-3 counts every word, sentence starts included.

| language | sentences / words | next word top-1 | next word top-3 | top-3 after a word | completion top-3, 2 letters | KSR | n1 WER before / after | n1 false corrections |
|---|---|---|---|---|---|---|---|---|
| de | 400 / 3323 | 6.2 % | 13.6 % | 13.4 % | 44.6 % | 32.4 % | 7.3 % / 3.2 % | 0.1 % |
| fr | 400 / 3280 | 7.5 % | 14.7 % | 14.9 % | 37.2 % | 29.8 % | 3.1 % / 1.4 % | 0.2 % |
| hi-latn (Hinglish-TOP) | 300 / 2289 | 12.7 % | 23.0 % | 23.3 % | 34.5 % | 32.6 % | 3.5 % / 2.7 % | 1.1 % |
| es | 300 / 3125 | 14.2 % | 24.8 % | 24.9 % | 29.2 % | 33.2 % | 3.0 % / 0.9 % | 0.2 % |
| it | 300 / 3039 | 9.6 % | 18.8 % | 18.3 % | 27.6 % | 31.9 % | 3.5 % / 1.3 % | 0.1 % |
| pt | 300 / 2530 | 10.4 % | 20.0 % | 20.0 % | 37.3 % | 33.4 % | 2.6 % / 0.7 % | 0.0 % |
| nl | 300 / 2850 | 11.1 % | 21.8 % | 21.5 % | 48.2 % | 40.6 % | 4.3 % / 1.2 % | 0.0 % |
| sv | 300 / 2454 | 9.4 % | 18.1 % | 16.8 % | 47.2 % | 31.9 % | 5.7 % / 2.1 % | 0.0 % |
| da | 300 / 2711 | 9.4 % | 18.8 % | 18.7 % | 41.0 % | 29.1 % | 6.0 % / 3.0 % | 0.7 % |
| nb | 300 / 2891 | 10.4 % | 17.9 % | 17.9 % | 40.7 % | 31.6 % | 6.4 % / 2.1 % | 0.1 % |
| fi | 300 / 2130 | 5.5 % | 10.4 % | 10.5 % | 18.4 % | 24.2 % | 8.1 % / 4.0 % | 0.9 % |
| pl | 300 / 2406 | 6.9 % | 12.7 % | 13.9 % | 28.2 % | 27.0 % | 3.6 % / 0.9 % | 0.1 % |
| cs | 300 / 2403 | 8.7 % | 14.9 % | 15.5 % | 19.6 % | 26.2 % | 3.2 % / 1.4 % | 0.1 % |
| ru | 300 / 2708 | 9.7 % | 18.1 % | 18.9 % | 22.8 % | 27.4 % | 8.0 % / 2.4 % | 0.3 % |
| uk | 300 / 2149 | 5.8 % | 11.6 % | 11.4 % | 30.7 % | 21.7 % | 9.2 % / 3.4 % | 0.4 % |
| el | 101 / 854 | 10.1 % | 17.0 % | 17.0 % | 45.8 % | 27.5 % | 1.8 % / 0.9 % | 0.1 % |
| tr | 300 / 2514 | 7.5 % | 13.0 % | 13.8 % | 21.7 % | 27.1 % | 12.9 % / 5.5 % | 0.5 % |
| he | 86 / 844 | 3.9 % | 8.1 % | 8.7 % | 19.6 % | 20.9 % | 3.3 % / 2.6 % | 0.9 % |
| ar | 300 / 1665 | 8.9 % | 15.4 % | 16.0 % | 31.3 % | 24.7 % | 5.2 % / 2.6 % | 0.8 % |
| hi | 252 / 2067 | 11.3 % | 22.4 % | 22.9 % | 48.6 % | 30.8 % | 2.6 % / 1.7 % | 0.6 % |
| ca | 300 / 3069 | 16.1 % | 28.5 % | 29.3 % | 33.1 % | 33.4 % | 3.6 % / 1.5 % | 0.1 % |
| bg | 300 / 2824 | 8.8 % | 17.3 % | 17.9 % | 25.3 % | 22.5 % | 5.1 % / 4.5 % | 1.9 % |
| hu | 300 / 2428 | 13.7 % | 21.0 % | 17.1 % | 17.9 % | 25.5 % | 7.9 % / 3.8 % | 0.3 % |
| ro | 300 / 2191 | 16.2 % | 25.7 % | 28.1 % | 38.6 % | 35.7 % | 3.4 % / 1.0 % | 0.1 % |
| id | 300 / 2037 | 11.5 % | 20.0 % | 19.9 % | 42.7 % | 41.4 % | 3.9 % / 0.6 % | 0.1 % |
| sk | 300 / 2478 | 6.7 % | 12.1 % | 12.3 % | 18.8 % | 20.0 % | 3.4 % / 1.9 % | 0.7 % |
| sl | 300 / 2462 | 6.7 % | 13.3 % | 14.3 % | 20.0 % | 21.4 % | 3.1 % / 1.5 % | 0.5 % |
| lt | 300 / 2071 | 7.9 % | 12.4 % | 13.6 % | 19.2 % | 27.4 % | 4.3 % / 1.9 % | 0.3 % |
| lv | 300 / 1948 | 7.8 % | 14.1 % | 14.4 % | 31.9 % | 22.8 % | 3.4 % / 2.0 % | 0.7 % |
| is | 300 / 2881 | 9.2 % | 16.9 % | 17.7 % | 32.0 % | 26.5 % | 5.9 % / 3.2 % | 0.5 % |

### Auto-correct under simulated taps

Touch model: n1 = dual Gaussian, generic finger (sd 0.19 key widths across, 0.15 row heights down); n2 = 1.5x the spread (hurried typing) (sd 0.28 key widths across, 0.22 row heights down); n3 = dual Gaussian + thumb offset 1.86 mm down (sd 0.19 key widths across, 0.15 row heights down). Clean = every letter typed exactly.

| metric | en (Kaon text) | en (Common Voice) | Hinglish | de (Common Voice) | fr (Common Voice) |
|---|---|---|---|---|---|
| clean: correct words changed (false corrections) | 0.0 % | 0.0 % | 0.0 % | 0.1 % | 0.2 % |
| n1: word error rate before correction | 3.0 % | 2.7 % | 1.0 % | 7.3 % | 3.1 % |
| **n1: word error rate after auto-correct** | **0.6 %** | **0.8 %** | **0.4 %** | **3.2 %** | **1.4 %** |
| n1: mistyped words fixed | 78.9 % | 71.6 % | 57.1 % | 57.3 % | 61.8 % |
| n1: false-correction rate (right words changed) | 0.0 % | 0.1 % | 0.0 % | 0.1 % | 0.2 % |
| n1: typed valid words kept as typed | 100.0 % | 99.9 % | 100.0 % | 99.5 % | 99.9 % |
| n1: real-word errors (slip gave another valid word), of all words | 0.3 % | 0.3 % | 0.1 % | 1.0 % | 0.7 % |
| n2: word error rate before correction | 28.0 % | 30.1 % | 27.4 % | 41.8 % | 28.8 % |
| **n2: word error rate after auto-correct** | **6.9 %** | **9.4 %** | **10.5 %** | **20.3 %** | **11.9 %** |
| n2: mistyped words fixed | 75.3 % | 68.9 % | 61.7 % | 51.8 % | 58.8 % |
| n2: false-correction rate (right words changed) | 0.0 % | 0.0 % | 0.0 % | 0.2 % | 0.1 % |
| n2: typed valid words kept as typed | 98.8 % | 98.8 % | 99.6 % | 96.8 % | 98.2 % |
| n2: real-word errors (slip gave another valid word), of all words | 3.8 % | 3.8 % | 4.5 % | 6.3 % | 5.5 % |
| n3: word error rate before correction | 9.3 % | 8.6 % | 9.2 % | 13.4 % | 9.3 % |
| **n3: word error rate after auto-correct** | **1.7 %** | **2.2 %** | **3.3 %** | **6.3 %** | **3.2 %** |
| n3: mistyped words fixed | 82.0 % | 74.9 % | 63.5 % | 53.6 % | 67.5 % |
| n3: false-correction rate (right words changed) | 0.0 % | 0.1 % | 0.0 % | 0.1 % | 0.2 % |
| n3: typed valid words kept as typed | 99.8 % | 99.9 % | 99.8 % | 99.3 % | 99.4 % |
| n3: real-word errors (slip gave another valid word), of all words | 0.9 % | 0.8 % | 1.7 % | 1.9 % | 1.5 % |

### Swipe (synthetic strokes, neural decoder as shipped; QWERTY 1080 x 480 px)

Each cell: now ("Sharper swipe matching", "Better short words" and "Better long words" on, the defaults), and in brackets the same strokes matched as in Kaon 0.1.22 (all three off).

| set | en top-1 | en top-3 | Hinglish top-1 | Hinglish top-3 |
|---|---|---|---|---|
| 10k most frequent words, each once, standard noise (sd 0.18 key) | 90.6 % (89.1 %) | 98.3 % (97.5 %) | 76.4 % (72.6 %) | 94.3 % (92.0 %) |
| same, weighted by word frequency, standard noise (sd 0.18 key) | 96.4 % (96.1 %) | 99.5 % (99.3 %) | 90.7 % (86.5 %) | 98.5 % (96.9 %) |
| words of the held-out sentences, standard noise (sd 0.18 key) | 93.9 % (93.3 %) | 97.7 % (97.4 %) | 91.9 % (86.1 %) | 98.5 % (97.6 %) |
| held-out sentences in order, no sentence context (0.1.13), standard noise (sd 0.18 key) | 93.8 % (93.1 %) | 97.8 % (97.6 %) | 90.7 % (86.6 %) | 97.6 % (96.8 %) |
| same strokes, with sentence context (default), standard noise (sd 0.18 key) | 93.8 % (93.2 %) | 97.8 % (97.6 %) | 91.7 % (87.9 %) | 97.6 % (96.9 %) |
| 10k most frequent words, each once, sloppy (sd 0.30 key, overshoot) | 88.6 % (87.0 %) | 97.7 % (97.1 %) | 74.0 % (70.2 %) | 93.1 % (90.7 %) |
| same, weighted by word frequency, sloppy (sd 0.30 key, overshoot) | 95.2 % (94.6 %) | 99.2 % (99.2 %) | 88.3 % (85.9 %) | 97.7 % (95.9 %) |
| words of the held-out sentences, sloppy (sd 0.30 key, overshoot) | 92.3 % (91.7 %) | 97.8 % (97.5 %) | 86.9 % (83.3 %) | 96.5 % (94.7 %) |
| held-out sentences in order, no sentence context (0.1.13), sloppy (sd 0.30 key, overshoot) | 91.6 % (91.2 %) | 97.4 % (97.3 %) | 87.0 % (82.9 %) | 97.2 % (95.6 %) |
| same strokes, with sentence context (default), sloppy (sd 0.30 key, overshoot) | 92.0 % (91.4 %) | 97.5 % (97.3 %) | 88.8 % (85.4 %) | 97.2 % (95.6 %) |
| model-free fallback, 10k words, standard noise | 77.3 % (74.8 %) | 83.8 % (82.1 %) | - | - |
| recorded strokes in the repository (count right of 6) | 6 | 6 | - | - |

Held-out swipe words: en 5553 (0.7 % not in the dictionary), Hinglish 678.

Sentence context, words it put first that were wrong without it / words it took from first place (standard, sloppy), now and as in 0.1.22: en 18 / 19 (10 / 5), 35 / 16 (22 / 8); hi-latn 9 / 2 (9 / 0), 14 / 2 (18 / 1) (of 5553 en and 678 Hinglish swiped words).

### Swipe in every language with a letter layout (synthetic strokes, neural decoder)

The layout's own key geometry; the 2 000 most frequent words of the language's dictionary that are a swipe, each once, standard noise; and up to 1 500 words of its held-out sentences in order, with the sentence context. Now (in brackets: as in 0.1.22). The InScript layouts (`*_inscript`) with "Swipe through every key" (the default after 0.1.39): every word is a swipe there, drawn through the keys it is typed with. The Latin-letters layouts (`*_translit_qwerty`): the 2 000 most frequent Latin spellings of the language's table, right when the word written is the spelling's word, and the held-out sentences people wrote in Latin letters (without a sentence context: the pairs are of native-script words).

| layout | 2 000 words top-1 | 2 000 words top-3 | sentences, standard: top-1 | sentences, sloppy: top-1 | sentence words |
|---|---|---|---|---|---|
| `ar_standard` | 70.8 % (66.7 %) | 80.1 % (76.9 %) | 66.2 % (63.4 %) | 64.8 % (62.1 %) | 1490 |
| `az_qwerty` | 97.2 % (95.7 %) | 99.5 % (99.3 %) | 92.2 % (91.2 %) | 92.6 % (91.8 %) | 1494 |
| `bg_bds` | 88.5 % (86.3 %) | 94.0 % (93.6 %) | 69.7 % (68.0 %) | 70.1 % (68.9 %) | 1368 |
| `bn_inscript` | 85.2 % (83.0 %) | 93.7 % (92.7 %) | 76.9 % (74.9 %) | 74.4 % (73.5 %) | 1483 |
| `bn_translit_qwerty` | 90.6 % (88.8 %) | 96.4 % (94.7 %) | 68.9 % (66.8 %) | 67.3 % (64.8 %) | 1500 |
| `bs_qwertz` | 92.2 % (90.5 %) | 97.9 % (97.4 %) | 84.5 % (82.7 %) | 83.4 % (81.6 %) | 1413 |
| `ca_qwerty` | 94.0 % (93.1 %) | 99.0 % (98.8 %) | 85.7 % (83.9 %) | 83.4 % (81.6 %) | 1366 |
| `cs_qwertz` | 90.2 % (88.5 %) | 97.7 % (97.5 %) | 84.8 % (84.0 %) | 82.4 % (81.1 %) | 1384 |
| `cy_qwerty` | 89.7 % (87.6 %) | 97.9 % (97.6 %) | 82.7 % (80.8 %) | 82.7 % (80.6 %) | 1367 |
| `da_qwerty` | 91.3 % (88.9 %) | 98.0 % (96.8 %) | 84.0 % (82.5 %) | 79.6 % (77.6 %) | 1463 |
| `de_qwertz` | 92.7 % (90.1 %) | 98.2 % (97.6 %) | 86.0 % (84.0 %) | 85.6 % (83.0 %) | 1498 |
| `el_greek` | 88.8 % (87.3 %) | 96.7 % (96.0 %) | 80.3 % (78.4 %) | 81.4 % (79.5 %) | 829 |
| `en_qwerty` | 95.1 % (94.4 %) | 99.5 % (99.0 %) | 92.1 % (91.5 %) | 91.3 % (89.9 %) | 1406 |
| `es_qwerty` | 91.9 % (91.1 %) | 98.5 % (98.0 %) | 89.6 % (88.2 %) | 87.4 % (85.6 %) | 1437 |
| `eu_qwerty` | 94.4 % (93.6 %) | 98.9 % (98.8 %) | 83.9 % (83.1 %) | 84.9 % (84.5 %) | 1500 |
| `fi_qwerty` | 87.0 % (82.1 %) | 96.7 % (94.2 %) | 71.5 % (68.1 %) | 72.4 % (69.0 %) | 1500 |
| `fil_qwerty` | 90.5 % (88.4 %) | 97.8 % (96.8 %) | - (-) | - (-) | - |
| `fr_azerty` | 88.6 % (86.3 %) | 96.3 % (95.0 %) | 80.7 % (79.5 %) | 79.5 % (77.3 %) | 1470 |
| `gl_qwerty` | 94.5 % (93.4 %) | 99.2 % (98.6 %) | 85.5 % (83.8 %) | 85.3 % (84.4 %) | 1314 |
| `gu_inscript` | 87.1 % (84.7 %) | 94.8 % (93.4 %) | 76.4 % (74.5 %) | 73.1 % (71.3 %) | 1445 |
| `gu_translit_qwerty` | 87.6 % (85.2 %) | 94.7 % (92.4 %) | 63.0 % (60.4 %) | 61.0 % (57.0 %) | 1500 |
| `he_standard` | 84.7 % (81.4 %) | 95.6 % (93.4 %) | 73.0 % (72.2 %) | 71.7 % (68.7 %) | 844 |
| `hi_inscript` | 85.5 % (84.0 %) | 95.5 % (94.8 %) | 82.4 % (80.1 %) | 80.0 % (78.8 %) | 1496 |
| `hi_latn_qwerty` | 82.6 % (78.6 %) | 96.0 % (93.6 %) | 93.8 % (89.7 %) | 87.3 % (85.1 %) | 678 |
| `hi_translit_qwerty` | 89.6 % (86.8 %) | 96.1 % (94.0 %) | 90.0 % (87.0 %) | 83.6 % (81.0 %) | 269 |
| `hr_qwertz` | 92.3 % (90.6 %) | 97.9 % (97.1 %) | 84.7 % (83.0 %) | 82.7 % (81.6 %) | 1413 |
| `hu_qwertz` | 94.0 % (92.0 %) | 99.0 % (98.4 %) | 78.3 % (77.2 %) | 77.6 % (76.5 %) | 1283 |
| `hy_phonetic` | 96.0 % (95.1 %) | 98.2 % (98.0 %) | 86.4 % (84.9 %) | 87.3 % (86.1 %) | 1090 |
| `id_qwerty` | 92.7 % (91.2 %) | 97.7 % (96.9 %) | 93.8 % (91.3 %) | 93.9 % (92.4 %) | 1500 |
| `is_qwerty` | 91.2 % (88.4 %) | 98.5 % (97.3 %) | 75.1 % (73.1 %) | 73.8 % (72.7 %) | 1414 |
| `it_qwerty` | 91.6 % (90.2 %) | 97.9 % (97.0 %) | 88.5 % (87.1 %) | 85.8 % (83.9 %) | 1405 |
| `ka_qwerty` | 95.7 % (95.2 %) | 99.1 % (98.8 %) | 82.8 % (81.5 %) | 81.8 % (81.6 %) | 1006 |
| `kn_inscript` | 89.4 % (87.5 %) | 94.0 % (93.1 %) | 67.3 % (65.5 %) | 67.0 % (66.1 %) | 1465 |
| `kn_translit_qwerty` | 91.8 % (89.3 %) | 95.9 % (94.8 %) | 58.3 % (58.0 %) | 58.7 % (58.3 %) | 1500 |
| `ko_dubeolsik` | 76.8 % (74.1 %) | 86.5 % (83.6 %) | - (-) | - (-) | - |
| `lt_qwerty` | 89.9 % (88.5 %) | 97.7 % (97.0 %) | 81.1 % (79.5 %) | 79.9 % (79.0 %) | 1485 |
| `lv_qwerty` | 86.9 % (85.2 %) | 97.6 % (96.8 %) | 80.3 % (78.7 %) | 78.3 % (77.2 %) | 1500 |
| `ml_inscript` | 84.8 % (83.9 %) | 88.0 % (87.4 %) | 59.3 % (57.3 %) | 60.1 % (57.9 %) | 1467 |
| `ml_translit_qwerty` | 94.1 % (91.9 %) | 96.9 % (94.9 %) | 50.9 % (50.1 %) | 50.9 % (48.9 %) | 1500 |
| `mr_inscript` | 88.6 % (86.7 %) | 93.9 % (93.2 %) | 74.9 % (72.8 %) | 70.4 % (68.1 %) | 1484 |
| `mr_translit_qwerty` | 93.1 % (90.2 %) | 96.7 % (94.1 %) | 67.7 % (64.9 %) | 68.7 % (67.2 %) | 1500 |
| `ms_qwerty` | 92.4 % (90.8 %) | 98.2 % (97.4 %) | - (-) | - (-) | - |
| `nb_qwerty` | 88.8 % (85.9 %) | 96.5 % (94.9 %) | 84.3 % (82.7 %) | 84.4 % (82.2 %) | 1425 |
| `nl_qwerty` | 91.5 % (88.8 %) | 97.2 % (95.9 %) | 90.8 % (89.0 %) | 88.4 % (86.7 %) | 1495 |
| `pa_inscript` | 87.1 % (85.4 %) | 95.3 % (94.4 %) | 85.8 % (84.3 %) | 82.8 % (82.0 %) | 1498 |
| `pa_translit_qwerty` | 90.7 % (88.0 %) | 96.2 % (93.6 %) | 73.5 % (71.2 %) | 70.9 % (68.8 %) | 1500 |
| `pl_qwerty` | 91.8 % (90.8 %) | 97.7 % (97.1 %) | 86.9 % (86.7 %) | 86.9 % (86.4 %) | 1408 |
| `pt_qwerty` | 92.3 % (91.2 %) | 98.3 % (97.3 %) | 90.3 % (88.6 %) | 90.9 % (88.8 %) | 1348 |
| `ro_qwerty` | 87.9 % (86.9 %) | 97.9 % (97.3 %) | 89.4 % (87.5 %) | 87.8 % (86.3 %) | 1440 |
| `ru_jcuken` | 89.4 % (88.4 %) | 93.5 % (93.2 %) | 80.5 % (78.4 %) | 82.3 % (80.3 %) | 1351 |
| `sk_qwertz` | 91.8 % (90.6 %) | 98.1 % (97.8 %) | 76.1 % (74.7 %) | 73.7 % (72.4 %) | 1385 |
| `sl_qwertz` | 92.6 % (91.2 %) | 98.3 % (97.7 %) | 83.0 % (81.8 %) | 80.2 % (78.4 %) | 1442 |
| `sr_cyrillic` | 92.8 % (91.2 %) | 97.9 % (97.3 %) | 83.3 % (80.8 %) | 80.0 % (78.6 %) | 1396 |
| `sr_latn_qwertz` | 92.3 % (90.1 %) | 98.2 % (97.3 %) | 84.9 % (83.2 %) | 83.2 % (82.9 %) | 1413 |
| `sv_qwerty` | 92.1 % (89.5 %) | 97.5 % (96.6 %) | 88.0 % (85.5 %) | 86.2 % (84.2 %) | 1459 |
| `sw_qwerty` | 92.5 % (91.5 %) | 98.5 % (97.7 %) | 91.1 % (90.3 %) | 88.1 % (86.7 %) | 1500 |
| `ta_inscript` | 79.8 % (76.4 %) | 85.8 % (84.3 %) | 52.4 % (50.5 %) | 51.5 % (50.2 %) | 1498 |
| `ta_translit_qwerty` | 91.7 % (88.0 %) | 96.5 % (93.8 %) | 53.9 % (50.5 %) | 54.5 % (52.0 %) | 1500 |
| `te_inscript` | 87.4 % (85.8 %) | 92.2 % (91.2 %) | 70.2 % (68.6 %) | 69.6 % (68.4 %) | 1461 |
| `te_translit_qwerty` | 89.8 % (86.7 %) | 95.4 % (93.3 %) | 59.5 % (56.2 %) | 57.6 % (55.7 %) | 1500 |
| `tr_q` | 92.6 % (91.1 %) | 98.5 % (97.5 %) | 80.3 % (77.9 %) | 80.9 % (79.9 %) | 1500 |
| `uk_jcuken` | 87.3 % (85.3 %) | 90.8 % (90.2 %) | 75.3 % (73.6 %) | 76.6 % (75.5 %) | 1339 |
| `ur_standard` | 90.3 % (87.3 %) | 97.8 % (97.1 %) | 90.3 % (87.8 %) | 85.5 % (84.6 %) | 1368 |
| `uz_qwerty` | 92.4 % (92.0 %) | 98.6 % (98.2 %) | 79.3 % (78.0 %) | 79.1 % (78.2 %) | 1498 |
| `vi_qwerty` | 38.0 % (36.2 %) | 71.6 % (70.2 %) | 57.6 % (57.4 %) | 52.4 % (52.0 %) | 1491 |

Sentence context with the user's own word pairs, English, 40 strokes of one path each (standard noise), times the expected word came first without / with the context: "to" after "going" (user wrote "going to" 6 times, "going too" once) 40 / 40; "of" after "one" ("one of" 5, "one off" 1) 40 / 40; "too" after "going" ("going too" 6, "going to" 1) 0 / 0; "off" after "turn" (no user pairs, the dictionary's alone) 0 / 40.

### Swipe on the Indian-script layouts (held-out sentences, every word)

Every word of each language's held-out sentences in order, standard noise, with the sentence context (the language pack's word pairs, as on a phone with the pack); a word that cannot be swiped is a miss. InScript: the stroke a finger draws through every key the word is typed with (किताब through क ि त ा ब, भारत through ब ा र त), read with "Swipe through every key" (now) and with the keys of 0.1.39 (the consonant keys only); and the stroke through 0.1.39's keys alone (क त ब; a word with a letter on shift or a long press has none), read as 0.1.39 reads it. The model-free decoder on the now strokes.

| layout | words | in the dictionary | a swipe: 0.1.39 / now | top-1 now | top-3 now | 0.1.39, stroke through every key | 0.1.39, stroke through its keys | model-free now | decode CPU p50 / p95 (ms), now (0.1.39) | lexicon words, MB: now (0.1.39) |
|---|---|---|---|---|---|---|---|---|---|---|
| `bn_inscript` | 2682 | 93.0 % | 43.7 % / 98.9 % | **78.5 %** | 86.2 % | 17.0 % | 22.2 % | 63.2 % | 2.02 / 2.58 (2.04 / 2.60) | 49986, 2.3 (21482, 0.6) |
| `gu_inscript` | 3044 | 87.2 % | 40.6 % / 97.5 % | **73.4 %** | 80.3 % | 10.8 % | 17.4 % | 64.9 % | 2.03 / 2.71 (2.02 / 2.70) | 40000, 1.8 (18062, 0.5) |
| `hi_inscript` | 2067 | 95.5 % | 47.0 % / 99.7 % | **83.1 %** | 90.8 % | 19.5 % | 23.9 % | 74.4 % | 2.07 / 2.39 (2.06 / 2.31) | 23760, 1.0 (12934, 0.3) |
| `kn_inscript` | 2560 | 78.5 % | 46.4 % / 98.2 % | **66.9 %** | 71.2 % | 10.8 % | 22.1 % | 55.0 % | 1.94 / 2.19 (2.04 / 2.35) | 64999, 3.8 (31386, 1.2) |
| `ml_inscript` | 2522 | 72.6 % | 21.3 % / 98.3 % | **56.6 %** | 60.0 % | 3.5 % | 8.8 % | 49.0 % | 1.95 / 2.28 (2.00 / 2.36) | 65000, 4.7 (14562, 0.6) |
| `mr_inscript` | 2622 | 86.3 % | 41.4 % / 98.6 % | **75.0 %** | 80.2 % | 11.7 % | 19.0 % | 56.8 % | 2.01 / 2.94 (2.03 / 3.03) | 50000, 2.7 (22372, 0.7) |
| `pa_inscript` | 3135 | 94.8 % | 41.4 % / 99.8 % | **84.0 %** | 90.5 % | 18.4 % | 20.0 % | 75.9 % | 2.16 / 2.95 (2.11 / 2.90) | 39998, 1.8 (19309, 0.5) |
| `ta_inscript` | 2335 | 74.4 % | 28.1 % / 99.8 % | **51.0 %** | 59.1 % | 3.0 % | 6.9 % | 47.8 % | 1.97 / 2.82 (2.06 / 2.95) | 64542, 4.0 (20972, 0.7) |
| `te_inscript` | 2502 | 83.4 % | 57.2 % / 98.0 % | **68.8 %** | 74.1 % | 10.1 % | 25.1 % | 57.6 % | 2.05 / 2.88 (2.18 / 3.06) | 64999, 3.5 (39292, 1.3) |

The Latin-letters layouts, on the held-out sentences people wrote in Latin letters (Dakshina's romanised test split; Hindi: Kaon's chat sentences, tools/voice/hinglish/heldout.tsv), each Latin word swiped as written, right when the word written is the word of the native-script sentence. Unchanged since 0.1.39 (measured for the first time); "tapped" is the same Latin word typed and a space.

| layout | words | a swipe | the swipe writes the word | among the first three | tapped and a space | Latin spelling read back | decode CPU p50 / p95 (ms) | lexicon spellings, MB |
|---|---|---|---|---|---|---|---|---|
| `bn_translit_qwerty` | 3508 | 98.4 % | **67.5 %** | 72.4 % | 73.8 % | 66.1 % | 2.04 / 2.90 | 61931, 2.8 |
| `gu_translit_qwerty` | 4519 | 98.3 % | **63.0 %** | 69.2 % | 74.5 % | 54.8 % | 2.06 / 3.02 | 66479, 2.6 |
| `hi_translit_qwerty` | 272 | 98.9 % | **88.6 %** | 92.6 % | 93.8 % | 86.8 % | 2.15 / 2.98 | 46134, 2.0 |
| `kn_translit_qwerty` | 3240 | 98.7 % | **58.7 %** | 63.4 % | 67.3 % | 54.2 % | 1.94 / 2.33 | 52320, 3.0 |
| `ml_translit_qwerty` | 2390 | 97.5 % | **50.0 %** | 53.3 % | 50.6 % | 41.6 % | 1.95 / 2.67 | 50497, 2.9 |
| `mr_translit_qwerty` | 2666 | 99.6 % | **68.0 %** | 72.6 % | 73.7 % | 65.8 % | 1.99 / 2.32 | 46118, 2.2 |
| `pa_translit_qwerty` | 4890 | 99.6 % | **72.9 %** | 77.9 % | 77.9 % | 68.3 % | 2.17 / 2.85 | 53714, 2.2 |
| `ta_translit_qwerty` | 2636 | 99.4 % | **53.3 %** | 57.2 % | 62.1 % | 47.6 % | 1.94 / 2.79 | 57918, 3.2 |
| `te_translit_qwerty` | 2802 | 98.0 % | **56.9 %** | 60.7 % | 61.7 % | 49.6 % | 1.93 / 2.20 | 60071, 3.3 |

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
| en | 93 / 806 µs | 2.5 / 2.6 | 609 | 1.4 | 1.93 / 2.47 (0.1.22: 1.89 / 2.40) | 530 / 2.6 |
| hi-latn | 99 / 895 µs | 1.9 / 1.9 | 393 | 0.7 | 2.12 / 3.05 (0.1.22: 2.06 / 2.97) | 123 / 2.4 |
| de | 134 / 1082 µs | 2.8 / 2.9 | 706 | 1.4 | - | - |
| fr | 112 / 1021 µs | 2.4 / 2.5 | 653 | 1.4 | - | - |

Swipe decode CPU p50 / p95 on the sloppy strokes, now / as in 0.1.22: en 1.94 / 2.48 ms, 1.88 / 2.42 ms; hi-latn 2.10 / 2.95 ms, 2.04 / 2.88 ms.

Swipe decode CPU p50 / p95 on the strokes of the held-out sentences (another set of strokes than the table's) without / with the sentence context: en 2.09 / 2.92 ms, 2.05 / 2.90 ms, building the context once per stroke 0.031 / 0.056 ms; hi-latn 3.07 / 4.21 ms, 3.01 / 4.17 ms, building the context once per stroke 0.022 / 0.034 ms.

Showing the word above the finger, time from the lift to the swiped word (the stroke's own decode, plus the wait for a preview still being decoded), p50 / p95 with the preview off and on: en 2.03 / 3.30 ms off, 2.04 / 3.48 ms on (2.3 % of strokes wait, at most 3.13 ms); hi-latn 2.44 / 3.20 ms off, 2.50 / 3.39 ms on (3.5 % of strokes wait, at most 3.15 ms).

All 56 shipped dictionaries: parse median 1.5 ms (max 2.9), ready (parse, engine, table of best words per letter) median 2.1 ms (max 6.4).
<!-- kaon-bench:generated:end -->

### What the numbers show

* **English is strongest on the basics; every other language now has a next-word table, built from formal text.**
  Next-word top-3 is 27 % on Kaon's chat and prose text and 21 % on formal Common Voice English, Hinglish 23 % (23 % on
  Hinglish-TOP). German and French went from 5 % and 7 % to 13 % and 15 %, the 27 other languages from 4 to 14 % to 8 to
  29 % (table in "Next-word data per language" below). Up to 0.1.16 only English and Hinglish shipped a bigram table
  (wordfreq, the source of the other languages, has no word pairs); *Next-word suggestions from the new language data*
  off goes back to that.
* **Auto-correct fixes most slips and stays careful.** With *Use where you tap to correct words* (on by default since it was
  added, [AUTOCORRECT.md](AUTOCORRECT.md)) it fixes 56 to 79 % of the mistyped words at n1 and 50 to 74 % at n2; false
  corrections stay at or below 0.25 % at every level and valid words are kept as typed 97.5 to 100 % of the time. German
  suffers most (7.3 % of words mistyped at n1, 3.3 % after): its long compounds offer more letters to slip on. Before the
  setting (letters only, as 0.1.9 and as the setting off) it fixed 41 to 66 % at n1 and 37 to 55 % at n2; the table in
  AUTOCORRECT.md has both.
* **A thumb offset is largely undone by where the taps land.** n3 (n1 plus 0.21 rows down) leaves 1.7 to 6.5 % of words wrong
  after correction (5 to 10 % with letters only): a tap on the lower edge of a key is judged by how far it is from the keys
  around it, not just by which key it hit.
* **Swipe is good on English, weaker on Hinglish's long tail**: 89 % top-1 on 10 000 words each once (96 % weighted by use),
  75 % on Hinglish. The model-free fallback reaches 77 %. On swipes drawn by people (FUTO swipe-1 test split, "Swipe: strokes
  drawn by people" below) English is 89.4 % top-1 with the sentence context.
* **"Sharper swipe matching" (on by default after 0.1.22): the real gains are Hinglish, Finnish, Arabic and Hebrew; English
  is about neutral.** Two changes, each cell above shows now and (in brackets) the same strokes matched as in 0.1.22: a
  doubled letter counts once in the length the decoder rewards (it used to give "soon" a bonus over "son", "kaam" over
  "kam", for a letter the finger never draws), and the sentence context's cap is 1.0 instead of 0.5. Gains, synthetic,
  standard noise: Hinglish 10k words 72.6 to 74.6 % (held-out words 86.1 to 89.8 %, sentences with context 87.9 to 90.4 %);
  on the 2 000 most frequent words Finnish 82.1 to 86.1 %, Arabic 66.7 to 69.1 %, Hindi in Latin letters 78.6 to 81.4 %,
  Hebrew 81.4 to 83.1 %; the model-free fallback 74.8 to 77.3 %. Most other letter layouts move up by 0.1 to 1.3 points on
  their 2 000 words (Greek 87.3 to 87.2 %). English: 10k words 89.1 to 89.4 %, but weighted by use 96.09 to 95.90 % (94.6 to
  94.4 % sloppy), held-out words 93.3 to 93.2 %, and six held-out-sentence cells are 0.1 to 0.3 lower (standard noise: Hebrew
  and Hungarian 0.3, Lithuanian 0.2, English, Spanish and Italian 0.1). On people's strokes (English) words with a doubled
  letter drop from 83.1 to 81.8 % (1 483 words) while the rest gain slightly: 88.8 to 88.9 % overall without the context,
  89.1 to 89.3 % with it. Decode time is the same within noise (2.19 / 2.79 ms against 2.15 / 2.72 ms p50 / p95), memory one
  byte more per trie node (lexicon 2.5 to 2.6 MB for English, 2.2 to 2.4 MB for Hinglish, as the bench rounds it). Off gives
  back 0.1.22's matching exactly (`SwipeSharperMatchingTest`).
* **"Better short words" (on by default after 0.1.26): a gain on people's two-letter words, a small cost on synthetic
  strokes.** A stroke shorter than 5 key units weighs its shape 2 instead of 3 against the keys' path, as people's short
  swipes overshoot the last key and round off. On the FUTO test split ("Swipe: strokes drawn by people" below) 1-2-letter
  words go from 87.9 to 88.5 % top-1 without the context (88.9 to 89.3 % with it), the other lengths are unchanged, and 21
  swipes are right that 0.1.26 missed against 3 the reverse. The synthetic strokes neither overshoot nor round off, and each
  of 10 000 words is drawn once, so a rare short word now loses a little more often to a common neighbour: English 10k words
  89.40 to 89.30 %, held-out words 93.23 to 93.17 %, Hinglish 74.58 to 74.50 %, held-out words 89.82 to 89.68 %; the other
  letter layouts' 2 000 words 0.05 to 0.25 point lower (Hebrew 0.4, Hindi InScript 0.8), their held-out sentences up to 0.6
  lower (Norwegian), some cells up. Only English has strokes drawn by people to check against, and they decide. The table's
  brackets (0.1.22) are unchanged to the last digit; decode time is the same. Off gives back 0.1.26's matching exactly
  (`SwipeShortWordsTest`); swipe/docs/swipe-accuracy.md, "Short words (after 0.1.26)".
* **"Better long words" (on by default after 0.1.27): a gain on people's long words, Hinglish unchanged.** When the word the
  decoder puts first visits 7 keys or more, the encoder's score counts 1.5 times as much against the word's frequency. On the
  FUTO test split ("Swipe: strokes drawn by people" below) words of 8 letters or more go from 86.4 to 87.2 % top-1 with the
  context, 5-7 letters 85.9 to 86.2 %, all words 89.4 to 89.6 %, and 43 swipes are right that 0.1.27 missed against 7 the
  reverse. Synthetic strokes: English 10k words 89.30 to 89.52 % (sloppy 87.25 to 87.48 %), held-out words 93.17 to 93.32 %,
  sentences up 0.1; Hinglish 10k words 74.50 to 74.46 % (sloppy 72.55 to 72.49 %), weighted by use 88.00 to 87.99 % (87.58 to
  87.56 %), held-out words unchanged, sentences 84.66 to 84.81 % (with the context 87.02 to 87.17 %) sloppy. The other letter
  layouts' 2 000 words move -0.4 to +0.1 point (Finnish -0.4, Italian and Portuguese -0.35), their held-out sentences -0.4 to
  +0.5, mostly up. A first version gated by the stroke's drawn length (10 key widths) cost Hinglish 1.0 point weighted by use,
  as common short words such as "gaye" and "apne" draw long strokes on QWERTY; gating by the word's key visits does not touch
  them. The table's brackets (0.1.22) are unchanged to the last digit; decode time is the same. Off gives back 0.1.27's
  matching exactly (`SwipeLongWordsTest`); swipe/docs/swipe-accuracy.md, "Long words (after 0.1.27)".
* **"Pick its or it's by the sentence" (on by default after 0.1.28): "its" where the word before takes a noun.** A swiped
  "it's" goes in as "its" after a preposition ("of", "for", "with") or a word the dictionary's word pairs show taking a noun and
  never a sentence part ("changed", "opened"); never after a preposition chat uses in a phrasal verb ("come on it's"), a
  conjunction or a chat word ("No it's not"). On the FUTO test split 18 swipes fixed, none broken (validation: 20 / 0), all
  words with the context 89.6 to 89.7 %, 3-letter words 94.8 to 95.3 %; in the hand-made sentences no "it's" turned into "its"
  (0 of 36). Typing: every number of `ApostropheBenchTest` is the same off and on. Decode time the same. Off gives back 0.1.28
  exactly (`ItsOffGoldenTest`, against outputs recorded from tag v0.1.28); swipe/docs/swipe-accuracy.md, "its or it's by the
  sentence (after 0.1.28)".
* **"Fix it's/its-like pairs by the sentence" and "Light grammar fixes" (on by default after 0.1.30).** The word right before
  picks a word of were/we're, well/we'll, ill/I'll, hell/he'll, shell/she'll, id/I'd, lose/loose, then/than, affect/effect. On
  evaluation sentences written before tuning, the rule never asks for the wrong word (0 of 91 tune, 0 of 90 test, 0 of 149 in
  the corpora); synthetic swipes of the pair words: tune 54.1 to 64.9 % top-1 (125 fixed, 0 broken), test 58.3 to 70.6 % (141
  / 0), corpora 87.5 % either way (before the review, which made well/ill/hell/shell/id go only from the word to the
  contraction: 71.5, 76.5 and 88.6 %); people's strokes (FUTO) unchanged (test 0 swipes changed). Typed words are never
  replaced: the word meant is in the middle slot for 48 of 54 test mistakes against 34 in 0.1.30. Light grammar: "alot"
  becomes "a lot", "have" is offered for "should of" (4 of 4 test), and the spell checker marks a/an, doubled small words,
  should of, a small i and alot (23 of 24 test mistakes, none of the 3479 corpus sentences marked). Every number of
  `ApostropheBenchTest` is the same with both off (0.1.30) and on, and of the whole Kaon Bench only English (Common Voice)
  completion top-1 after 2 letters moved (36.4 to 36.5 %); the cost numbers of that run were all about a quarter higher,
  dictionary loading and the untouched geometric decoder alike, as other jobs shared the machine. Off gives back 0.1.30 exactly (`PairsOffGoldenTest`,
  `SpellSentencesOffGoldenTest`, against outputs recorded from tag v0.1.30); docs/AUTOCORRECT.md, "Pairs by the sentence"
  and "Light grammar".
* **The sentence context helps swipe a little in English and more in Hinglish** (*Pick swiped words by the sentence*, on by
  default): on the held-out sentences swiped word by word, top-1 goes from 93.2 to 93.3 % (standard noise) and 91.3 to
  91.5 % (sloppy) in English, 89.4 to 90.4 % and 84.7 to 87.2 % in Hinglish, top-3 unchanged or up. It put first 16 and 26
  English words that were wrong without it and took first place from 12 and 13 (with the cap of 0.1.22: 10 / 5 and 22 / 8);
  Hinglish 8 / 1 and 18 / 1. On people's strokes it fixed 66 words and broke 10 (47 / 5 with the old cap), +0.4 points of
  top-1. The cap of 1.0 is a judgement call: on the validation split 0.5 and 1.0 gave the same top-1 (90.6 / 90.6 %); only the
  score weighted by use (98.83 against 98.98 %) and the fixed / broken counts on the test split favour 1.0. The bonus grows only with how often a word follows the previous one (never with how rare the word is), so it cannot
  turn a user's own habit around: with "going to" written six times and "going too" once, "to" stays first on all 40
  strokes; "one of" / "one off" the same. It is capped (every follower seen after the word at least about 6 % of the time
  gets the same bonus), so it decides close calls only: "too" after six "going too" and one "going to" is not lifted over the
  far more frequent "to" (0 of 40); "off" after "turn", from the dictionary's pairs, now is (40 of 40; 0 with the old cap). The
  bar offers the other word, and replacing a swiped word from the bar takes back what the swipe taught. Decode time with and
  without context is the same within noise and building the context costs about 0.07 ms per stroke at p95.
* **The word above the finger costs almost nothing at the lift**: a preview still being decoded when the finger lifts
  delays the swiped word on 2 to 3 % of strokes, by at most one decode (2.7 to 4 ms); p95 from lift to word 3.56 against
  3.32 ms in English. A preview that has not started when the finger lifts is skipped.
* **Timings on this page** come from one run on a 4-CPU machine that other builds shared at times, so they move between
  runs: compare the numbers within a line (now and 0.1.22, decode with and without context, preview off and on), not across
  runs. The lines under the cost table use other sets of strokes than the table.
* The held-out swipe rows moved up 0.2 points in English (93.0 to 93.3 %, 91.5 to 91.7 %) with no change to the keyboard:
  the bench used to count "don’t" in the text as different from the dictionary's "don't"; it now compares apostrophes as
  the same character.
* Two things the replay found (they are behaviours, not bench errors, and the bench does not change them): in French, a word
  tapped in the bar before "!" or "?" loses the space French puts before them (smart punctuation pulls the mark to the word);
  and a word tapped before a hyphen gets a space before the hyphen. Both are fixed since: in French the space before ! ? ; :
  stays, as when the space is typed, and a hyphen right after a tapped word joins it ("well-"); a typed space stays.

## Next-word data per language

Up to 0.1.16 only English and Hinglish shipped a table of word pairs; every other language offered next words only from what
its user had typed. Now every shipped language but Malay and Filipino (too little text) has one, counted by
`tools/dicts/fetch_ngrams.py` in openly licensed text: Mozilla Common Voice sentences (CC0) and, where those are few,
Universal Dependencies treebanks (CC BY-SA 4.0 / CC BY 4.0); Hinglish adds Hinglish-TOP (Apache-2.0), Hindi the Dakshina
pairs it already had for Hinglish. Counts and sources: `tools/dicts/ngrams/` and its README; the build rules (how many
first words and followers, the filter that keeps slurs, sexual and identity words out of the next-word slots):
`tools/dicts/README.md` step 7b. English is unchanged (its table and every English number above).

Each language is measured on its own held-out sample (`tools/bench/make_heldout.py`): sentences of the 5 % of the text that
the tables never count (a hash of the sentence picks the bucket; another 5 % is the tuning sample the parameters were
chosen on). Hinglish-TOP: its test split, which the table does not count. Default settings, 3 slots, n1 taps as above.
Each cell is before / after: before = the dictionaries of 0.1.15 and 0.1.16 (the same files, and what the setting *Next-word
suggestions from the new language data* off gives, `NextWordDataSettingTest`), after = with the tables (the default). The table size is the bigram
section of the language's dictionary.

| language | sentences | next word top-3 % | top-3 after a word % | next word top-1 % | KSR % | n1 WER after auto-correct % | n1 false corrections % | next-word table, kB |
|---|---|---|---|---|---|---|---|---|
| hi-latn (Hinglish-TOP) | 300 | 16.8 / 23.0 | 16.1 / 23.3 | 9.2 / 12.7 | 29.2 / 32.6 | 2.7 / 2.7 | 1.1 / 1.1 | 51 / 52 |
| de | 400 | 4.7 / 13.6 | 4.5 / 13.4 | 2.8 / 6.2 | 29.8 / 32.4 | 3.3 / 3.3 | 0.1 / 0.1 | 0 / 289 |
| fr | 400 | 7.0 / 14.7 | 7.5 / 14.9 | 3.6 / 7.5 | 27.6 / 29.8 | 1.5 / 1.5 | 0.2 / 0.2 | 0 / 313 |
| es | 300 | 12.9 / 24.8 | 13.5 / 24.9 | 6.3 / 14.2 | 30.1 / 33.2 | 1.0 / 1.0 | 0.2 / 0.2 | 0 / 260 |
| it | 300 | 6.5 / 18.8 | 6.9 / 18.3 | 1.7 / 9.6 | 28.1 / 31.9 | 1.4 / 1.4 | 0.1 / 0.1 | 0 / 262 |
| pt | 300 | 10.2 / 20.0 | 9.6 / 20.0 | 3.7 / 10.4 | 30.1 / 33.4 | 0.7 / 0.7 | 0.0 / 0.0 | 0 / 87 |
| nl | 300 | 7.8 / 21.8 | 7.1 / 21.5 | 5.4 / 11.1 | 36.1 / 40.6 | 1.3 / 1.3 | 0.0 / 0.0 | 0 / 58 |
| sv | 300 | 7.6 / 18.1 | 6.5 / 16.8 | 2.0 / 9.4 | 28.9 / 31.9 | 2.2 / 2.2 | 0.0 / 0.0 | 0 / 36 |
| da | 300 | 8.0 / 18.8 | 8.3 / 18.7 | 2.4 / 9.4 | 26.2 / 29.1 | 3.1 / 3.1 | 0.7 / 0.7 | 0 / 29 |
| nb | 300 | 7.0 / 17.9 | 7.2 / 17.9 | 3.0 / 10.4 | 28.9 / 31.6 | 2.2 / 2.2 | 0.1 / 0.1 | 0 / 39 |
| fi | 300 | 5.3 / 10.4 | 5.3 / 10.5 | 2.6 / 5.5 | 22.5 / 24.2 | 4.1 / 4.1 | 0.9 / 0.9 | 0 / 28 |
| pl | 300 | 5.0 / 12.7 | 5.1 / 13.9 | 2.2 / 6.9 | 24.5 / 27.0 | 0.9 / 0.9 | 0.1 / 0.1 | 0 / 27 |
| cs | 300 | 7.1 / 14.9 | 7.3 / 15.5 | 2.4 / 8.7 | 23.3 / 26.2 | 1.5 / 1.5 | 0.1 / 0.1 | 0 / 162 |
| ru | 300 | 7.0 / 18.1 | 6.8 / 18.9 | 2.5 / 9.7 | 22.9 / 27.4 | 2.5 / 2.4 | 0.3 / 0.3 | 0 / 115 |
| uk | 300 | 3.8 / 11.6 | 3.5 / 11.4 | 0.6 / 5.8 | 19.6 / 21.7 | 3.4 / 3.4 | 0.4 / 0.4 | 0 / 83 |
| el | 101 | 6.9 / 17.0 | 7.4 / 17.0 | 3.3 / 10.1 | 24.7 / 27.5 | 0.9 / 0.9 | 0.1 / 0.1 | 0 / 10 |
| tr | 300 | 5.7 / 13.0 | 6.4 / 13.8 | 2.6 / 7.5 | 24.8 / 27.1 | 5.6 / 5.6 | 0.5 / 0.5 | 0 / 143 |
| he | 86 | 5.1 / 8.1 | 5.5 / 8.7 | 2.3 / 3.9 | 19.6 / 20.9 | 2.7 / 2.7 | 0.9 / 0.9 | 0 / 9 |
| ar | 300 | 6.7 / 15.4 | 7.3 / 16.0 | 2.8 / 8.9 | 21.4 / 24.7 | 2.6 / 2.6 | 0.8 / 0.8 | 0 / 21 |
| hi | 252 | 8.4 / 22.4 | 9.6 / 22.9 | 1.9 / 11.3 | 26.7 / 30.8 | 1.8 / 1.8 | 0.6 / 0.6 | 0 / 35 |
| ca | 300 | 11.5 / 28.5 | 11.6 / 29.3 | 4.4 / 16.1 | 27.3 / 33.4 | 1.6 / 1.5 | 0.1 / 0.1 | 0 / 305 |
| bg | 300 | 8.8 / 17.3 | 8.9 / 17.9 | 2.9 / 8.8 | 20.1 / 22.5 | 4.6 / 4.6 | 1.9 / 1.9 | 0 / 34 |
| hu | 300 | 14.2 / 21.0 | 10.7 / 17.1 | 11.4 / 13.7 | 23.2 / 25.5 | 3.8 / 3.8 | 0.3 / 0.3 | 0 / 102 |
| ro | 300 | 7.0 / 25.7 | 7.4 / 28.1 | 3.9 / 16.2 | 28.9 / 35.7 | 1.2 / 1.0 | 0.1 / 0.1 | 0 / 37 |
| id | 300 | 6.9 / 20.0 | 6.9 / 19.9 | 3.3 / 11.5 | 36.9 / 41.4 | 0.6 / 0.6 | 0.1 / 0.1 | 0 / 24 |
| sk | 300 | 8.3 / 12.1 | 8.2 / 12.3 | 3.2 / 6.7 | 18.7 / 20.0 | 1.9 / 1.9 | 0.7 / 0.7 | 0 / 12 |
| sl | 300 | 8.9 / 13.3 | 9.3 / 14.3 | 2.1 / 6.7 | 20.2 / 21.4 | 1.5 / 1.5 | 0.5 / 0.5 | 0 / 36 |
| lt | 300 | 4.6 / 12.4 | 5.3 / 13.6 | 3.2 / 7.9 | 24.4 / 27.4 | 1.9 / 1.9 | 0.3 / 0.3 | 0 / 62 |
| lv | 300 | 5.2 / 14.1 | 5.7 / 14.4 | 1.4 / 7.8 | 19.9 / 22.8 | 2.2 / 2.1 | 0.7 / 0.7 | 0 / 32 |
| is | 300 | 8.7 / 16.9 | 9.2 / 17.7 | 3.5 / 9.2 | 24.4 / 26.5 | 3.3 / 3.2 | 0.5 / 0.5 | 0 / 30 |

* Every language gains: next-word top-3 by 3.0 (Hebrew) to 18.7 points (Romanian), KSR by 1.2 to 6.8 points. The largest
  gains are in languages with much text and short function words (Romanian, Catalan, Dutch, Hindi); Slovak, Hebrew,
  Slovenian and Finnish gain least, as rich inflection spreads the followers of a word over many forms (and Hebrew has the
  least text).
* Auto-correct is unchanged within noise (the table only adds a small nudge for a likely next word): n1 WER after correction
  moves by at most 0.2 points (Romanian, down).
* **Same text, same kind of text.** The held-out sentences come from the same sources as the counted ones (read-aloud
  sentences, Wikipedia, news, books, parliament), so these gains are measured on the formal kind of text the tables were
  made from. Pairs of chat ("how are you", "see you") are rarer there than in what people type; on chat the gains will be
  smaller, and these numbers do not say how a chat feels. Parliament text is cut to a quarter of each language's lines and
  Hindi news headlines are not counted (`tools/dicts/ngrams/README.md`), which costs a little on these samples (Dutch and
  Spanish top-3 are 2 to 3 points below the first version of the tables) and makes parliament words rarer in the slots,
  though not gone: German still offers "Kollege" and "Präsident" after "Herr", Romanian "ministru" after "domnule"
  (forms of address, voting and EU terms such as "commissaris", "fractie", "Vorredner", "hlasoval" are kept out).
* Names, violence and sexual words are never offered as a next word or starter (`tools/dicts/README.md` step 7b). The scan
  for this version listed every pair a user can see in all 31 tables: the 3 strip slots after every word with followers
  and of the sentence starters, plus the first follower of each letter (what flick up puts on a key), and went through
  those after the 3000 most frequent words by category (death and violence, weapons, body, sex, drugs, religion against religion, politics, names): it found hidden
  inflected forms (Turkish "ölmüştür", Russian "оружием", Spanish "matarla", Catalan "víctimes mortals", Czech "umírat"),
  breasts in German, Portuguese, Ukrainian and Norwegian, Hindi and Hinglish surnames and film and party names, Hebrew
  names and conflict words, and Hindi news headline openers; all are blocked now and kept by `NextWordDataTest`. Left on
  purpose: neutral words for government, parliament, church, God and the army ("the government", "the church", "God
  bless"), and "post mortem".
* A second, independent review of the same pairs still found news in the visible slots: a terror group after "al" (Hindi,
  Hinglish, Portuguese, Hungarian), "genocide" after "Armenian", "dispute" after "Ayodhya", "league" after "muslim", deaths
  and shootings after "people", "thousands" and "began", names after first names, scripture in Arabic. Single blocks would
  not end that, so three rules now hold for every table (`tools/dicts/README.md` step 7b): (1) a pair seen only in formal
  text (Wikipedia, parliament, news, verse) is offered only when its next word is among the language's 1 500 most frequent;
  (2) on the flick-up keys a pair needs 2 % of what follows its word, else the key shows the letter's word of 0.1.16;
  (3) words of death, injury, weapons, crime, courts and the intimate body follow only one another, and words of religion,
  ethnic group and party are neither next words nor get any (`curated/sensitive_langs.txt`). Every pair of that review is
  gone and kept out by `NextWordDataTest`, which also checks rule 3 on every table. What they cost, mean of the 29
  languages on these samples: rule 1 top-3 17.26 to 17.06 %, KSR 28.84 to 28.58 % (Lithuanian, Turkish and Hungarian lose
  1 to 2 points: most of their text is Wikipedia); rule 3 top-3 17.23 %, KSR 28.82 %; both 17.03 % and 28.57 %. Rule 2 does
  not touch the strip; on the keys after a word it hits the next word 24.5 % of the time instead of 26.0 % (5 %: 22.4 %).
  Hinglish gains a little (top-3 22.7 to 23.0 %); its passive "jati" ("ki jati hai"), blocked before as a caste word, is
  offered again.
* A third review found borderline pairs (Turkish "hava savunma", "ağır ceza", "be sersem", "senden nefret"; Arabic "خلف
  القضبان"; Ukrainian "твою маму"; Russian "без голосования"; a surname after a first name in German, "Hans Eichel") and
  everyday words the lists had caught: the words for God ("Gott sei Dank"), Hindi सीख "lesson" taken for सिख "Sikh" and सजा
  "decorated" for सज़ा "sentence" (the sensitive lists now tell a nukta and a long vowel apart), Hinglish "party", Turkish
  "parti", Spanish "juicio", Portuguese "preso", Indonesian "mati", Hebrew "ערבית", and stems that also start everyday words
  (Czech "židle", Spanish "robot", Turkish "nazik", Italian "attaccare", Polish "granatowy"; every stem was checked against
  its language's 10 000 most frequent words). The pairs are blocked, a word the text mostly capitalises is no longer offered
  after a name, and the everyday words are offered again (`NextWordDataTest`). Mean of the 29 languages: top-3 17.03 to
  17.01 %, KSR 28.57 to 28.56 %; Hinglish unchanged (top-3 23.0 %, KSR 32.6 %); the tables 0.6 KB larger.
* The German name test took common nouns that rarely follow an article for names ("Monate", "Wochen", "Minuten",
  "Erachtens", "Vorsitzender", "Lebensjahr", "Gold", "Stahl"), so they were never offered. It now also counts a number, a
  numeral and an ordinal before the word ("drei Wochen", "im sechsten Lebensjahr", "meines Erachtens"), and a word that is
  a name only in other languages' text must be written small under 2 % of the time in German ("Gold-", "stahl-"). 12 of
  the 14 nouns found are no longer names ("Verhältnissen" and "Dozent" still are: they follow adjectives and "als", which
  come before names too); 45 pairs become visible ("sechs Monate", "kommenden Wochen", "meines Erachtens", "Zweiten
  Weltkrieg"), none on the sensitive or keyword scans. German top-3 13.6 % and KSR 32.4 % unchanged (top-1 6.2 %); the
  German table 146 bytes larger.
* A fourth review found English titles and names quoted in the texts on the keys: "the" after "Zeitung", "Magazin" and
  "intitolato", "of" after "Museum" and "Bank", "you" after "who". In every table but English's, an English article,
  pronoun, preposition, conjunction or auxiliary is now offered only where it is a word of the language too (wordfreq
  counts it there at most 1.5 zipf below English: Dutch "of", Italian "a", French "or" and "as", German "was"; and a few
  rarer ones by name: Catalan "or", Turkish "his", Swedish "is"). Visible pairs gone: 273 in German, 211 in Italian, 132 in
  Spanish, 87 in Catalan, 55 in Czech, fewer in 12 more languages; English words with a meaning of their own stay ("Social
  Media", "Open Source"). After a name the German surname test again uses articles only, so a surname no longer follows a
  first name that now and then follows a number ("Jochen Vogel", "Dan Grad"); nouns of measure lose a few pairs with it
  ("Metern Höhe", as before the third review). The sensitive and keyword scans are unchanged. Mean of the 29 languages:
  top-3 17.01 % and KSR 28.56 % (Italian 18.9 to 18.8 %, KSR 32.0 to 31.9 %; Spanish top-3 after a word 25.0 to 24.9 %);
  the tables 3.5 KB smaller.
* Size: 2.68 MB more in the APK (dictionaries 10.7 MB to 13.4 MB, stored uncompressed; 3.07 MB before the three rules); the
  counts the build reads are 7.0 MB
  in the repository (`tools/dicts/ngrams/*.tsv.gz`). The numbers before: `./gradlew kaonBench -Pkaon.benchLanguages=only`
  with the dictionaries of 0.1.15 and the same samples (drawn again for this version: one sentence per near-duplicate, and
  none that a counted line contains).

## Better suggestions (optional download)

The optional next-word models ([PREDICTION_PACKS.md](PREDICTION_PACKS.md): a trigram model per language, 0.3 to 6.0 MB to
download, never in the APK; release `prediction-packs-2`, 20 languages) measured on the same held-out samples by
`PredictionPackBench` (`./gradlew :app:testDebugUnitTest --tests '*PredictionPackBench*' -Pkaon.benchPacks=run`), without
→ with the model (for the six of `prediction-packs-1`: without → its model → `prediction-packs-2`'s):

| text | next top-1 | next top-3 | KSR |
|---|---|---|---|
| English, Kaon's chat and prose | 14.3 → 15.7 → 18.3 | 27.1 → 28.0 → 32.5 | 40.2 → 40.9 → 42.8 |
| English, Common Voice | 10.4 → 13.7 → 14.7 | 21.0 → 24.1 → 25.6 | 34.6 → 36.2 → 36.8 |
| German | 6.2 → 9.8 → 10.9 | 13.6 → 17.0 → 18.9 | 32.4 → 34.0 → 34.7 |
| French | 7.5 → 10.7 → 11.8 | 14.7 → 19.0 → 20.8 | 29.8 → 31.6 → 32.2 |
| Spanish (unchanged) | 14.2 → 19.4 | 24.8 → 31.9 | 33.2 → 36.9 |
| Italian (unchanged) | 9.6 → 15.4 | 18.8 → 26.4 | 31.9 → 36.1 |
| Portuguese | 10.4 → 12.3 → 13.8 | 20.0 → 23.3 → 25.4 | 33.4 → 34.9 → 35.7 |
| Dutch | 11.1 → 14.5 | 21.8 → 26.9 | 40.6 → 42.2 |
| Polish | 6.9 → 9.8 | 12.7 → 18.1 | 27.0 → 29.2 |
| Russian | 9.7 → 14.2 | 18.1 → 21.4 | 27.4 → 30.1 |
| Turkish | 7.5 → 10.3 | 13.0 → 16.8 | 27.1 → 29.4 |
| Ukrainian | 5.8 → 8.0 | 11.6 → 14.9 | 21.7 → 23.1 |
| Czech | 8.7 → 13.2 | 14.9 → 21.7 | 26.2 → 30.3 |
| Hungarian | 13.7 → 18.2 | 21.0 → 26.9 | 25.5 → 28.9 |
| Catalan | 16.1 → 22.7 | 28.5 → 35.8 | 33.4 → 36.8 |
| Danish | 9.4 → 11.5 | 18.8 → 21.0 | 29.1 → 29.9 |
| Swedish | 9.4 → 11.3 | 18.1 → 22.0 | 31.9 → 33.1 |
| Finnish | 5.5 → 6.7 | 10.4 → 11.9 | 24.2 → 25.2 |
| Lithuanian | 7.9 → 10.7 | 12.4 → 16.6 | 27.4 → 30.1 |
| Hebrew | 3.9 → 6.4 | 8.1 → 11.1 | 20.9 → 22.7 |
| Hinglish, Hinglish-TOP test | 12.7 → 28.5 | 23.0 → 41.9 | 32.6 → 43.5 |

The rest of this page is measured without a model (a new install), as before. With `prediction-packs-1` the bar's time per
key grew by 14 to 31 µs at the median (JVM) and its allocations by 2 to 3.4 kB per key; `prediction-packs-2` is measured in
PREDICTION_PACKS.md (most languages +10 to +30 µs at the median). Completions after 2 letters gain 0.4 to 6.5 points top-1;
auto-correct is within 0.05 points of WER either way, false corrections unchanged but Lithuanian clean typing (0.39 → 0.43 %).

"Next words: what you typed before" (`NextWordBench`, `-Pkaon.benchNext=run`): the same samples typed sentence after sentence
by one keyboard, so what was typed before is learned (pairs after two uses), next to the new install above, no model. Top-1
/ top-3, new → learning: English Kaon 14.3 / 27.1 → 14.7 / 27.1, English Common Voice 10.4 / 21.0 → 10.6 / 20.9, German 6.2 /
13.6 → 6.1 / 12.9, French 7.5 / 14.7 → 7.3 / 14.6, Spanish 14.2 / 24.8 → 13.9 / 24.5, Hinglish-TOP 12.7 / 23.0 → 16.0 / 28.0
(keystroke savings 32.6 → 38.7). Learning pays where the text repeats itself (requests to an assistant, a person's own
habits) and costs up to 0.7 point of top-3 on samples of unrelated sentences, where a pair typed twice outranks the
dictionary's pairs; left as is (a person's text repeats itself more than these samples).

## Swipe: strokes drawn by people

The swipe rows above come from synthetic strokes. To measure strokes drawn by people, the repository has a bench that replays
them on Kaon's keyboard geometry (`RealTraceBench` in the swipe module's tests) and a script that downloads them
(`tools/bench/fetch_real_swipes.py`):

    python3 tools/bench/fetch_real_swipes.py            # writes ~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz
    KAON_SWIPE_REAL=~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz ./gradlew :swipe:test --tests '*RealTraceBench*' -i

* **Data**: the FUTO swipe-1 data set (`futo-org/swipe.futo.org` on Hugging Face, MIT licence): English words swiped by
  volunteers in sentences, each with its sentence and position, points in 0..1 over the letter area at about 60 Hz. Its
  **test split** is the held-out set: the bundled encoder was not trained on it (its validation split may have picked the
  encoder's checkpoint; Kaon chose its own parameters on that split, never on the test split). How We Swipe (Leiva et al. 2021, MIT licence, OSF `sj67f`) is not used for accuracy: the
  encoder was trained on it, so it would measure memory, not accuracy.
* **Where it lives**: in a cache folder outside the repository, on the developer's machine. The traces are never committed,
  never in an APK and never read by the keyboard; the bench skips itself when `KAON_SWIPE_REAL` is not set, so CI never needs
  them. Only the script and the bench are in the repository.
* **What it reports**: top-1 and top-3 with and without the sentence context (the row's previous word), by word length, for
  words with a doubled letter or an apostrophe, the share of words the dictionary lacks, and the decode time, on three letter
  areas (a phone 1080 x 480 px, an unfolded foldable 1800 x 560 px, the one-handed keyboard 864 x 384 px).
* **Results** (run 2026-12-10 on the whole test split, 16 719 usable rows, phone letter area; the other two areas give the
  same words, as the encoder works in the frame of the letter keys). Top-1 / top-3; a word typed as a tap, which the swipe
  decoder never sees, counts as a miss:

| set | Kaon 0.1.22 (all three settings off) | Kaon 0.1.26 ("Better short words" off) | Kaon 0.1.27 ("Better long words" off) | Kaon 0.1.28 ("Pick its or it's by the sentence" off) | now (all on, the defaults) |
|---|---|---|---|---|---|
| all words, no sentence context | 88.8 / 93.7 % | 88.9 / 93.8 % | 89.0 / 93.8 % | 89.3 / 93.9 % | 89.3 / 93.9 % |
| all words, with sentence context | 89.1 / 93.7 % | 89.3 / 93.9 % | 89.4 / 93.9 % | 89.6 / 94.0 % | **89.7 / 94.0 %** |
| words the dictionary has (96.8 %), no context | 91.8 / 96.8 % | 91.9 / 96.9 % | 92.0 / 96.9 % | 92.2 / 97.0 % | 92.2 / 97.0 % |
| 1-2 letters, no context (3 152) | 87.9 / 90.2 % | 87.9 / 90.3 % | 88.5 / 90.5 % | 88.5 / 90.5 % | 88.5 / 90.5 % |
| 1-2 letters, with context | 88.5 / 90.5 % | 88.9 / 90.7 % | 89.3 / 90.9 % | 89.3 / 90.9 % | 89.3 / 90.9 % |
| 3 letters, with context (3 787) | 94.7 / 98.9 % | 94.8 / 99.0 % | 94.8 / 99.0 % | 94.8 / 99.0 % | 95.3 / 99.0 % |
| 4 letters, with context (2 302) | 90.9 / 96.6 % | 91.1 / 96.8 % | 91.1 / 96.8 % | 91.1 / 96.8 % | 91.1 / 96.8 % |
| 5-7 letters, with context (4 749) | 85.7 / 92.1 % | 85.9 / 92.3 % | 85.9 / 92.3 % | 86.2 / 92.4 % | 86.2 / 92.4 % |
| 8 letters or more, with context (2 729) | 86.3 / 90.7 % | 86.4 / 90.8 % | 86.4 / 90.8 % | 87.2 / 91.1 % | 87.2 / 91.1 % |
| words with a doubled letter, no context (1 483) | 83.1 / 90.6 % | 81.8 / 90.4 % | 81.7 / 90.4 % | 82.2 / 90.5 % | 82.2 / 90.5 % |
| context: words fixed / broken | 47 / 5 | 66 / 10 | 63 / 11 | 62 / 10 | 80 / 10 |
| no context: right where the column before was wrong / the reverse | - | 43 / 22 | 21 / 3 | 43 / 7 | 0 / 0 |
| context: right where the column before was wrong / the reverse | - | 62 / 27 | 18 / 4 | 43 / 7 | 18 / 0 |
| decode CPU p50 / p95 | 1.62 / 1.99 ms | 1.64 / 2.01 ms | 1.62 / 1.99 ms | 1.61 / 1.98 ms | 1.58 / 1.89 ms (0.1.28 in the same run: 1.58 / 1.90) |

  "Fix it's/its-like pairs by the sentence" (after 0.1.30) changes none of these swipes (test split: 0; validation: 1, wrong
  either way): the strokes' sentences have no apostrophes and almost no "we're", "I'll" or "loose", so its gain is measured on
  synthetic strokes of hand-written sentences (swipe/docs/swipe-accuracy.md, "Pairs by the sentence").
* **Where swipe fails on people's strokes**: 3.2 % of the words are not in the dictionary (names mostly: "Wallstreet",
  "Hordaland"), which no swipe can type: without them top-1 is 91.9 %. The misses that are left are mostly a
  different last key (1.6 % of words: "has" / "had", "studied" / "studies", "glass" / "glad"; people's strokes end sloppily: the
  last point spreads 0.55 key sideways (sd) against 0.29 at the start) and a different first key (1.1 %: "is" / "us",
  "of" / "if"), then a key more or fewer in the middle (0.9 %: "county" / "country", "four" / "for"). "its" typed as "it's"
  was 71 words (0.4 %), which only the sentence can decide: "Pick its or it's by the sentence" now puts in "its" after a word
  that takes a noun (18 of them fixed, none broken; the 24 at the start of a sentence stay "it's", and so do those after "in",
  "on" or "near", which chat uses in "come on it's"; swipe/docs/swipe-accuracy.md). Short words (1-2 letters) and long ones (5 letters or more) are
  the weakest lengths (about 86 to 89 %).
* **Tried on these strokes and rejected** (all measured on the validation split, then left out because they did not carry
  over from synthetic strokes): weighting the first and last points more in the shape check (+1 to +2 points on synthetic
  sets, but 89.8 % and 88.6 % on people's strokes against 90.2 %), adding a dynamic time warping distance to the mean distance
  (-0.1 to -0.7), a lighter or heavier shape weight for every stroke (a lighter one for short strokes only is "Better short words"), more length bonus (a lower length exponent: its useful half is "Better long words"), a wider beam (200: no change), a larger candidate pool,
  another frequency weight, and learning each person's offset from their strokes (even the best fixed offset per person, known
  in advance, gives +0.1). Swipe-accuracy notes: swipe/docs/swipe-accuracy.md.
* **For context**: the project the encoder comes from reports, on the same test split, that context rescoring and a static
  language model changed top-1 by less than a quarter of a point and broke more words than they fixed at its settings (its
  `docs/eval/` notes of 2026-08-22 and 2026-09-26). Kaon's capped context bonus fixes 6.6 words for each one it breaks here.

## Swipe: the two words before (after 0.1.36)

"Read the words before with Better suggestions" (`swipe_model_context`, docs/GESTURES.md) lets the optional next-word model
of the language read the two words before a swipe. Measured by `SwipeFailureLab` (swipe module tests, by hand:
`KAON_SWIPE_FAIL=report`; swipe/docs/swipe-accuracy.md, "The two words before"), with the model of each language
(`tools/dicts/predpacks/<lang>.kdlm.gz`) on sentences it **never counted**: the Common Voice sentences of the prediction
bench (`prediction/src/test/resources/bench/cv_<lang>.txt`, the held-out bucket 0 of `fetch_ngrams.py`), the first 1500
sentences of each language swiped with human-like strokes (`HumanSwipes`) on the language's layout (German QWERTZ, French
AZERTY), and the FUTO swipe-1 test rows whose sentence falls in the held-out buckets (99 % of FUTO's sentences come from
Common Voice English, which the English model counted: the whole split is shown too, but it flatters the model). The
parameters were chosen on other sentences (bucket 1, `tune_cv_<lang>.txt`, and the FUTO validation rows of the held-out
buckets). Top-1 / top-3, 0.1.36 → with the model, every other setting at its default:

| set | swipes | all | 1-2 letters | 3 | 4 | 5-7 | 8+ | doubled letter | fixed / broken |
|---|---|---|---|---|---|---|---|---|---|
| English, Common Voice | 3 346 | 90.4 / 96.7 → **92.1 / 97.0** | 95.9 → 96.1 | 92.8 → 94.1 | 89.4 → 92.1 | 85.7 → 88.5 | 88.5 → 89.1 | 78.8 → 84.2 | 70 / 14 |
| German, Common Voice | 3 321 | 86.0 / 92.8 → **87.3 / 92.9** | 87.0 → 87.8 | 94.4 → 95.3 | 88.1 → 90.7 | 88.1 → 89.7 | 68.8 → 69.2 | 76.2 → 78.8 | 73 / 31 |
| French, Common Voice | 3 209 | 78.4 / 86.3 → **80.1 / 86.8** | 92.8 → 92.7 | 82.4 → 82.6 | 74.8 → 78.1 | 70.8 → 74.2 | 66.5 → 67.5 | 62.5 → 65.2 | 100 / 46 |
| Spanish, Common Voice | 2 979 | 87.8 / 93.8 → **89.7 / 94.4** | 95.8 → 95.8 | 91.1 → 93.2 | 78.4 → 83.6 | 84.4 → 87.0 | 84.7 → 86.5 | 74.4 → 79.3 | 72 / 16 |
| Italian, Common Voice | 2 834 | 83.6 / 91.5 → **86.8 / 92.5** | 94.4 → 94.9 | 86.1 → 89.3 | 83.8 → 87.3 | 80.2 → 85.6 | 79.4 → 81.2 | 75.0 → 80.6 | 106 / 17 |
| Portuguese, Common Voice | 2 276 | 88.2 / 95.5 → **89.2 / 95.3** | 91.7 → 91.3 | 90.0 → 90.6 | 86.1 → 88.9 | 86.7 → 88.1 | 87.6 → 88.2 | 75.5 → 77.6 | 37 / 14 |
| English, the hand-written sentences, human-like | 5 553 | 91.6 / 97.3 → **93.1 / 97.6** | 92.9 → 94.5 | 93.9 → 95.1 | 91.3 → 92.7 | 89.3 → 91.4 | 90.3 → 90.6 | 84.6 → 87.2 | 98 / 13 |
| the same, synthetic strokes | 5 553 | 93.6 / 97.7 → **94.7 / 97.8** | 96.5 → 96.9 | 95.7 → 96.8 | 93.7 → 95.1 | 90.6 → 92.1 | 90.8 → 91.6 | 85.6 → 88.2 | 86 / 23 |
| people, FUTO test, sentences held out | 1 464 | 90.3 / 93.9 → **90.6 / 93.7** | 89.7 → 89.0 | 94.0 → 95.1 | 94.6 → 96.1 | 87.3 → 87.3 | 86.9 → 86.9 | 85.6 → 84.9 | 14 / 9 |
| people, FUTO test, all (the model saw 99 %) | 16 719 | 89.7 / 94.0 → 90.9 / 94.1 | 89.3 → 89.6 | 95.3 → 96.5 | 91.1 → 92.9 | 86.2 → 87.7 | 87.2 → 88.2 | 82.2 → 83.9 | 254 / 57 |
| Hinglish-English messages (no model) | 1 376 | 86.6 / 95.6 → 86.6 / 95.6 | | | | | | | 0 / 0 |

(Word lengths: top-1. The sentences of the hand-written set, `sent-*` in the lab, are Kaon's own and not in any model's text.)
On the words of the pairs sentences ("were" / "we're", "its" / "it's"...), top-1 goes from 65.8 to 72.4 %; English-Spanish
messages from 72.1 to 72.6 %.

* **Time**: making the prior and asking it for the 12 candidates takes 0.03 to 0.04 ms at the median and 0.04 to 0.06 ms at
  p95 a stroke (JVM, the build machine; the slowest single stroke 2.5 ms), against 1.2 ms for the encoder and
  0.55 to 0.8 ms for the rest of the decode, which do not change (the beam stays 100 wide).
* **Memory and battery**: nothing new is loaded. The swipe uses the model only if the bar already has it open
  (`PredictionPacks.modelIfOpen`; a memory-mapped file, about 70 kB of heap, docs/PREDICTION_PACKS.md); two small lookup
  contexts are made per stroke on the decode thread and dropped with it. Nothing runs between swipes.
* **Size**: code only; no data in the APK.
* **Without the download** (a new install, and Hinglish, Malay and the languages without a model) every swipe is picked as in
  0.1.36: the model is the only new input.

## Swipe: a learned word choice and where you swipe (after 0.1.37)

"Sharper word choice" (`swipe_word_choice`) puts the decoder's best 12 words in order once more by 16 fixed numbers
(`SwipeReranker`), except on a short stroke and where the best word has an apostrophe, which keep the order of 0.1.37;
"Learn where you swipe" (`swipe_learn_offset`) learns how far a person's swipes lie from the keys and moves
each stroke back (docs/GESTURES.md; how they were made and what was tried: swipe/docs/swipe-accuracy.md, "A learned word
choice" and "Where your finger goes"). Measured by `SwipeFailureLab` (`KAON_SWIPE_FAIL=report`, `KAON_SWIPE_FAIL_RR=shipped:`,
`KAON_SWIPE_FAIL_ALLLANGS=1`) on data the weights were never fitted on: the FUTO swipe-1 test strokes (people; the fit used
the validation split), those of them whose sentence is in the held-out buckets of `fetch_ngrams.py`, every language's held-out
Common Voice sentences (bucket 0, `cv_<lang>.txt`; the fit used bucket 1) swiped with human-like strokes on the language's
layout, Kaon's own hand-written sentences, the Hinglish sets, and strokes drawn right through the keys of words the fit did not
draw (the fit drew the 3 000 most frequent English words; the 10 000-word human-like set shares those words, not their
strokes). Top-1 / top-3, every rule of the app applied after (apostrophes, the pairs), every other setting at its default.

**Without the download**, 0.1.37 → "Sharper word choice" (word lengths: top-1; fixed / broken against 0.1.37):

| set | swipes | all | 1-2 letters | 3 | 4 | 5-7 | 8+ | doubled letter | fixed / broken |
|---|---|---|---|---|---|---|---|---|---|
| people, FUTO test, sentences held out | 1 464 | 90.3 / 93.9 → **90.4 / 94.0** | 89.7 → 89.7 | 94.0 → 94.0 | 94.6 → 95.1 | 87.3 → 87.6 | 86.9 → 86.9 | 85.6 → 83.5 | 7/5 |
| people, FUTO test, all | 16 719 | 89.7 / 94.0 → **90.1 / 94.1** | 89.3 → 89.3 | 95.3 → 95.4 | 91.1 → 91.2 | 86.2 → 87.2 | 87.2 → 87.7 | 82.2 → 83.0 | 125/58 |
| English | 3 346 | 90.4 / 96.7 → **90.9 / 96.8** | 95.9 → 96.1 | 92.8 → 92.9 | 89.4 → 91.4 | 85.7 → 86.1 | 88.5 → 88.3 | 78.8 → 79.9 | 34/17 |
| German | 3 321 | 86.0 / 92.8 → **87.1 / 92.9** | 87.0 → 87.4 | 94.4 → 94.6 | 88.1 → 89.0 | 88.1 → 89.5 | 68.8 → 70.8 | 76.2 → 77.5 | 43/9 |
| French | 3 209 | 78.4 / 86.3 → **79.2 / 86.9** | 92.8 → 93.3 | 82.4 → 84.0 | 74.8 → 74.8 | 70.8 → 72.1 | 66.5 → 67.5 | 62.5 → 62.1 | 56/28 |
| Spanish | 2 979 | 87.8 / 93.8 → **88.6 / 94.3** | 95.8 → 95.8 | 91.1 → 93.7 | 78.4 → 79.3 | 84.4 → 85.0 | 84.7 → 85.6 | 74.4 → 76.9 | 39/15 |
| Italian | 2 834 | 83.6 / 91.5 → **84.9 / 92.2** | 94.4 → 94.2 | 86.1 → 88.3 | 83.8 → 85.3 | 80.2 → 82.2 | 79.4 → 80.1 | 75.0 → 77.7 | 52/17 |
| Portuguese | 2 276 | 88.2 / 95.5 → **89.2 / 95.9** | 91.7 → 91.5 | 90.0 → 91.8 | 86.1 → 87.5 | 86.7 → 87.7 | 87.6 → 89.0 | 75.5 → 79.6 | 34/11 |
| English, the hand-written sentences, human-like | 5 553 | 91.6 / 97.3 → **92.3 / 97.4** | 92.9 → 93.3 | 93.9 → 94.2 | 91.3 → 91.6 | 89.3 → 90.8 | 90.3 → 91.2 | 84.6 → 85.4 | 50/9 |
| English words, human-like (10 000 most frequent) | 10 000 | 87.8 / 97.3 → **88.7 / 97.8** | 63.8 → 63.8 | 66.4 → 68.6 | 77.0 → 78.2 | 87.6 → 88.5 | 96.1 → 96.7 | 84.8 → 85.6 | 153/66 |
| the pairs sentences' words (were / we're...) | 2 810 | 65.8 / 96.8 → **67.3 / 97.3** | 24.3 → 24.3 | 69.8 → 71.0 | 68.4 → 70.5 | 77.7 → 78.1 |  | 69.2 → 70.4 | 44/3 |
| Hinglish words, human-like | 2 000 | 79.6 / 94.8 → **81.1 / 95.5** | 73.5 → 76.5 | 67.9 → 71.7 | 78.8 → 80.7 | 81.6 → 82.3 | 87.9 → 88.6 | 57.2 → 59.3 | 45/16 |
| Hinglish-English messages | 1 376 | 86.6 / 95.6 → **87.3 / 95.8** | 83.1 → 83.6 | 87.8 → 87.8 | 85.5 → 86.0 | 87.4 → 88.9 | 100.0 → 100.0 | 81.2 → 81.2 | 16/7 |
| English-Spanish messages | 753 | 72.1 / 78.5 → **72.6 / 78.6** | 89.2 → 89.8 | 79.8 → 79.8 | 73.6 → 75.2 | 59.3 → 59.7 | 45.3 → 45.3 | 70.3 → 71.6 | 6/2 |
| strokes through the keys, the ranking test's words | 445 | 90.8 / 99.1 → **93.3 / 100.0** | 100.0 → 100.0 | 69.2 → 76.9 | 93.8 → 95.6 | 95.0 → 96.4 | 100.0 → 100.0 | 90.5 → 90.9 | 11/0 |
| strokes through the keys, words 3 001 to 6 000 | 3 000 | 94.7 / 99.0 → **95.9 / 99.2** | 79.6 → 81.6 | 79.7 → 82.7 | 85.2 → 88.7 | 94.8 → 96.3 | 99.2 → 99.5 | 91.7 → 93.6 | 41/3 |

**Every other swipe language**, Common Voice held out, human-like strokes, the same columns:

| set | swipes | all | 1-2 letters | 3 | 4 | 5-7 | 8+ | doubled letter | fixed / broken |
|---|---|---|---|---|---|---|---|---|---|
| Arabic | 1 652 | 60.8 / 73.2 → **62.4 / 74.4** | 79.0 → 79.3 | 75.5 → 76.3 | 62.9 → 64.4 | 42.5 → 45.3 | 27.3 → 30.3 | 20.0 → 22.0 | 36/9 |
| Azerbaijani | 2 266 | 91.4 / 94.9 → **92.2 / 95.0** | 98.3 → 98.3 | 94.4 → 92.2 | 94.0 → 94.0 | 91.2 → 92.1 | 88.6 → 90.3 | 91.7 → 92.5 | 25/8 |
| Bulgarian | 2 583 | 71.4 / 78.6 → **72.1 / 78.9** | 90.2 → 90.5 | 83.2 → 85.0 | 83.9 → 84.5 | 67.4 → 68.1 | 44.6 → 45.2 | 18.2 → 18.2 | 35/17 |
| Bengali | 975 | 8.7 / 21.7 → **8.7 / 21.9** | 9.6 → 9.6 | 4.2 → 4.2 | 0.0 → 0.0 |  |  | 0.0 → 0.0 | 0/0 |
| Serbo-Croatian (Latin) | 2 311 | 80.6 / 88.4 → **82.6 / 88.9** | 92.8 → 93.2 | 87.3 → 93.1 | 87.5 → 87.9 | 78.8 → 81.2 | 67.0 → 69.4 | 0.0 → 25.0 | 60/13 |
| Catalan | 2 832 | 81.1 / 88.7 → **81.7 / 89.1** | 91.4 → 91.1 | 85.9 → 87.2 | 75.9 → 76.8 | 76.8 → 77.4 | 73.4 → 74.3 | 67.3 → 67.8 | 34/17 |
| Czech | 2 200 | 83.3 / 91.1 → **84.5 / 91.2** | 90.2 → 90.2 | 89.6 → 91.0 | 81.9 → 83.3 | 85.2 → 86.8 | 76.4 → 77.3 | 77.4 → 77.4 | 37/11 |
| Welsh | 2 767 | 79.2 / 87.3 → **80.0 / 87.5** | 80.2 → 80.4 | 81.8 → 82.9 | 73.1 → 74.8 | 82.3 → 83.3 | 76.9 → 77.1 | 76.9 → 77.3 | 36/14 |
| Danish | 2 644 | 80.8 / 87.7 → **81.7 / 87.9** | 85.7 → 85.7 | 91.6 → 92.2 | 87.1 → 86.7 | 79.7 → 81.9 | 54.5 → 56.1 | 72.2 → 74.4 | 38/13 |
| Greek | 829 | 78.0 / 86.1 → **79.1 / 86.2** | 95.7 → 95.7 | 91.6 → 92.1 | 80.5 → 84.7 | 71.4 → 72.4 | 48.2 → 48.9 | 70.0 → 75.0 | 16/7 |
| Basque | 2 253 | 82.6 / 88.9 → **82.8 / 89.0** | 98.2 → 98.2 | 83.4 → 83.4 | 93.2 → 93.2 | 83.4 → 83.9 | 74.6 → 74.7 | 73.2 → 75.1 | 20/15 |
| Finnish | 2 129 | 71.0 / 79.4 → **71.3 / 79.9** | 98.2 → 97.6 | 90.5 → 90.5 | 83.8 → 84.8 | 74.9 → 75.6 | 55.8 → 55.8 | 60.6 → 61.1 | 19/13 |
| Galician | 2 480 | 84.2 / 90.7 → **84.8 / 90.8** | 91.0 → 91.5 | 89.1 → 88.8 | 82.4 → 85.0 | 85.8 → 86.2 | 76.2 → 76.8 | 68.5 → 69.7 | 33/17 |
| Gujarati | 1 143 | 7.4 / 15.6 → **7.4 / 15.5** | 7.5 → 7.5 | 6.3 → 6.3 | 18.8 → 18.8 | 0.0 → 0.0 |  | 7.1 → 7.1 | 0/0 |
| Hebrew | 844 | 65.3 / 79.5 → **66.5 / 80.0** | 90.8 → 91.7 | 74.2 → 79.0 | 74.1 → 73.5 | 55.0 → 56.3 | 34.2 → 31.6 | 37.3 → 35.8 | 24/14 |
| Hindi (InScript) | 594 | 22.6 / 30.3 → **22.4 / 30.3** | 25.4 → 25.4 | 11.0 → 10.2 | 33.3 → 33.3 |  |  | 0.0 → 0.0 | 0/1 |
| Hungarian | 2 142 | 77.2 / 82.4 → **77.9 / 82.4** | 95.8 → 96.2 | 92.5 → 92.5 | 84.9 → 85.5 | 83.1 → 83.7 | 63.9 → 64.9 | 74.2 → 75.5 | 26/10 |
| Armenian | 1 756 | 85.6 / 88.9 → **85.9 / 88.8** | 97.6 → 98.2 | 89.9 → 90.6 | 93.1 → 95.2 | 87.8 → 87.6 | 78.4 → 78.7 | 55.6 → 57.4 | 12/6 |
| Indonesian | 2 037 | 91.1 / 95.8 → **91.8 / 96.1** | 90.8 → 90.8 | 93.2 → 93.2 | 91.2 → 91.0 | 91.7 → 92.8 | 87.6 → 88.9 | 84.6 → 84.6 | 22/8 |
| Icelandic | 2 716 | 77.4 / 83.3 → **77.5 / 83.4** | 83.8 → 83.8 | 90.8 → 91.0 | 83.7 → 84.0 | 81.9 → 82.1 | 54.0 → 54.1 | 69.5 → 69.3 | 21/16 |
| Georgian | 1 584 | 81.1 / 85.6 → **81.4 / 85.9** | 96.2 → 96.2 | 93.7 → 93.7 | 90.4 → 88.9 | 79.2 → 79.4 | 75.9 → 76.9 | 61.5 → 65.4 | 13/8 |
| Kannada | 1 524 | 3.2 / 8.3 → **3.2 / 8.3** | 3.7 → 3.7 | 0.4 → 0.4 | 3.3 → 3.3 | 7.7 → 7.7 |  | 0.0 → 0.0 | 1/1 |
| Lithuanian | 2 049 | 77.8 / 87.1 → **78.5 / 87.5** | 93.2 → 93.2 | 88.4 → 89.1 | 78.4 → 78.4 | 77.9 → 78.0 | 72.8 → 74.3 | 50.0 → 50.0 | 30/16 |
| Latvian | 1 946 | 77.2 / 89.0 → **78.5 / 89.6** | 85.3 → 85.3 | 91.8 → 94.4 | 76.4 → 78.0 | 73.5 → 75.1 | 56.4 → 56.7 | 66.7 → 66.7 | 30/5 |
| Malayalam | 1 215 | 2.6 / 6.4 → **2.6 / 6.4** | 3.2 → 3.2 | 0.0 → 0.0 | 0.0 → 0.0 | 0.0 → 0.0 |  | 0.0 → 0.0 | 0/0 |
| Marathi | 908 | 12.0 / 19.8 → **12.1 / 19.8** | 13.2 → 13.4 | 5.8 → 5.0 | 5.9 → 5.9 | 0.0 → 0.0 |  | 0.0 → 0.0 | 2/1 |
| Norwegian | 2 760 | 83.1 / 90.6 → **84.1 / 91.1** | 87.1 → 86.9 | 92.5 → 92.7 | 83.3 → 83.9 | 82.0 → 84.2 | 68.9 → 70.4 | 74.7 → 75.3 | 44/17 |
| Dutch | 2 837 | 88.4 / 94.3 → **89.1 / 94.5** | 88.7 → 88.7 | 94.1 → 94.2 | 84.1 → 84.9 | 88.1 → 89.8 | 85.6 → 86.5 | 85.3 → 86.3 | 31/10 |
| Punjabi | 835 | 11.6 / 18.0 → **11.6 / 17.8** | 13.5 → 13.5 | 3.9 → 3.9 | 11.1 → 11.1 | 0.0 → 0.0 |  | 0.0 → 0.0 | 0/0 |
| Polish | 2 256 | 84.5 / 90.3 → **85.1 / 90.5** | 87.0 → 87.4 | 94.9 → 95.2 | 91.1 → 91.1 | 85.2 → 86.0 | 74.8 → 75.5 | 77.8 → 77.8 | 22/9 |
| Romanian | 2 105 | 86.7 / 94.7 → **87.6 / 95.0** | 89.9 → 90.1 | 79.3 → 82.9 | 90.7 → 91.3 | 87.7 → 88.8 | 80.5 → 81.5 | 54.2 → 54.2 | 30/9 |
| Russian | 2 416 | 75.5 / 80.6 → **76.4 / 81.0** | 90.0 → 89.6 | 83.7 → 85.2 | 79.0 → 80.0 | 77.2 → 78.3 | 66.7 → 67.8 | 71.6 → 74.1 | 34/11 |
| Slovak | 2 274 | 72.1 / 80.8 → **72.9 / 80.9** | 82.1 → 82.4 | 83.3 → 83.3 | 73.3 → 75.1 | 73.6 → 74.4 | 59.5 → 60.5 | 41.2 → 41.2 | 35/17 |
| Slovenian | 2 362 | 79.8 / 87.8 → **80.4 / 88.1** | 91.5 → 92.2 | 88.8 → 89.7 | 78.8 → 78.8 | 76.6 → 77.3 | 67.7 → 68.5 | 50.0 → 50.0 | 33/17 |
| Serbian (Cyrillic) | 2 498 | 78.5 / 86.2 → **80.2 / 86.3** | 91.7 → 92.5 | 81.4 → 85.6 | 85.4 → 86.9 | 78.5 → 79.9 | 61.1 → 63.0 | 0.0 → 0.0 | 57/16 |
| Swedish | 2 397 | 86.5 / 92.5 → **87.3 / 92.7** | 89.7 → 89.7 | 94.3 → 94.5 | 87.5 → 88.2 | 82.5 → 84.1 | 74.6 → 75.8 | 79.1 → 80.5 | 26/7 |
| Swahili | 2 434 | 89.4 / 94.8 → **90.1 / 94.9** | 97.9 → 97.9 | 85.2 → 86.4 | 88.9 → 89.2 | 88.8 → 89.9 | 83.4 → 84.1 | 76.5 → 76.5 | 27/11 |
| Tamil | 877 | 1.0 / 8.0 → **1.0 / 8.0** | 1.2 → 1.2 | 0.0 → 0.0 | 0.0 → 0.0 | 0.0 → 0.0 |  | 0.0 → 0.0 | 0/0 |
| Telugu | 1 127 | 3.5 / 6.5 → **3.5 / 6.5** | 4.0 → 4.0 | 0.7 → 0.7 | 0.0 → 0.0 | 0.0 → 0.0 |  | 0.0 → 0.0 | 0/0 |
| Turkish | 2 514 | 79.6 / 85.2 → **80.2 / 85.4** | 92.2 → 92.2 | 90.5 → 89.5 | 86.3 → 88.1 | 85.4 → 85.4 | 65.8 → 67.2 | 67.1 → 68.3 | 32/17 |
| Ukrainian | 1 926 | 74.6 / 80.3 → **75.8 / 80.5** | 86.5 → 86.5 | 78.8 → 80.9 | 87.1 → 88.0 | 72.8 → 74.5 | 45.9 → 47.0 | 85.2 → 85.2 | 27/4 |
| Urdu | 2 434 | 83.3 / 92.6 → **84.3 / 93.1** | 86.2 → 86.3 | 83.6 → 85.6 | 82.5 → 83.5 | 80.0 → 81.0 | 62.5 → 62.5 | 69.6 → 69.6 | 35/12 |
| Uzbek | 2 080 | 79.2 / 84.8 → **79.8 / 84.9** | 95.1 → 95.1 | 94.5 → 94.5 | 88.9 → 88.9 | 84.9 → 85.3 | 59.7 → 60.8 | 68.8 → 68.8 | 18/7 |
| Vietnamese | 1 773 | 49.0 / 73.5 → **50.4 / 75.0** | 58.9 → 58.9 | 45.6 → 46.8 | 45.0 → 47.5 | 50.0 → 52.9 | 0.0 → 0.0 |  | 34/9 |

(The Indic InScript layouts, Bengali to Telugu, read a swipe 1 to 23 % of the time before and after: they are left out of the
fit, and nothing there changes by more than a word or two in a hundred.)

**With "Better suggestions"** (the next-word model of the language open), 0.1.37 with the download → with the word choice
too. Measured with the models of the release `prediction-packs-2`, as `tools/downloads/manifests/prediction-packs-2.tsv` pins
them (English `en.kdlm.gz`, SHA-256 `de061508da9a641ddc3743f4c7d09940a2c5910424edc0b615b1eaa73851bbb1`; German, French and
Portuguese new too; Spanish and Italian the same files as in `prediction-packs-1`):

| set | swipes | all | 1-2 letters | 3 | 4 | 5-7 | 8+ | doubled letter |
|---|---|---|---|---|---|---|---|---|
| English | 3 346 | 92.4 / 97.0 → **92.7 / 97.1** | 95.9 → 96.1 | 94.5 → 94.9 | 93.0 → 93.9 | 89.0 → 89.0 | 88.8 → 89.3 | 84.8 → 84.8 |
| German | 3 321 | 87.5 / 93.0 → **88.6 / 93.0** | 88.2 → 88.5 | 95.6 → 96.0 | 90.9 → 92.4 | 89.9 → 91.1 | 69.3 → 70.8 | 79.1 → 79.6 |
| French | 3 209 | 81.0 / 86.9 → **81.4 / 87.3** | 93.5 → 93.5 | 83.2 → 84.4 | 79.0 → 79.2 | 75.5 → 76.1 | 68.0 → 68.5 | 66.0 → 65.6 |
| Spanish | 2 979 | 89.7 / 94.4 → **90.0 / 94.5** | 95.8 → 95.6 | 93.2 → 95.0 | 83.6 → 83.6 | 87.0 → 87.3 | 86.5 → 86.7 | 79.3 → 81.0 |
| Italian | 2 834 | 86.8 / 92.5 → **87.4 / 92.8** | 94.9 → 95.1 | 89.3 → 90.9 | 87.3 → 86.9 | 85.6 → 86.3 | 81.2 → 81.9 | 80.6 → 81.6 |
| Portuguese | 2 276 | 89.9 / 95.6 → **90.5 / 95.9** | 91.3 → 91.3 | 91.8 → 93.0 | 90.0 → 89.7 | 88.7 → 89.8 | 88.8 → 89.3 | 79.6 → 83.7 |
| English, the hand-written sentences, human-like | 5 553 | 93.4 / 97.7 → **94.2 / 97.7** | 94.4 → 94.7 | 95.1 → 95.8 | 94.1 → 95.0 | 91.9 → 92.9 | 90.1 → 91.4 | 87.9 → 90.0 |
| the pairs sentences' words (were / we're...) | 2 810 | 76.0 / 98.3 → **76.5 / 98.5** | 52.9 → 53.2 | 85.8 → 86.3 | 75.6 → 76.3 | 81.1 → 81.1 |  | 76.8 → 77.7 |
| people, FUTO test, sentences held out | 1 464 | 90.7 / 93.8 → **90.7 / 93.9** | 89.7 → 89.3 | 95.1 → 95.4 | 95.1 → 95.6 | 87.8 → 87.6 | 86.5 → 86.5 | 84.2 → 82.7 |
| people, FUTO test, all (the model saw 99 %) | 16 719 | 90.9 / 94.1 → **91.2 / 94.2** | 89.8 → 89.8 | 96.6 → 96.8 | 92.7 → 93.0 | 87.9 → 88.3 | 88.1 → 88.3 | 84.1 → 84.9 |

**Where you swipe.** A person who swipes off the keys, simulated by moving every FUTO test stroke by the same amount, the
offset learned within each FUTO session (a median of 36 swipes) from the word meant as the app does from the word kept (10
swipes of prior, capped at 0.4 key). Top-1, all 16 719 strokes, the word choice on:

| the strokes | 0.1.37 | learning off | learning on | with Better suggestions, learning off | on |
|---|---|---|---|---|---|
| as drawn (FUTO's people barely have an offset) | 89.7 | 90.1 | 90.1 | 91.2 | 91.2 |
| 0.2 row low | 88.8 | 89.2 | 89.9 | 90.6 | 91.0 |
| 0.2 key left, 0.3 row high | 87.2 | 87.7 | 89.4 | 89.3 | 90.6 |
| 0.3 key right, 0.35 row low | 83.8 | 84.2 | 88.3 | 86.3 | 89.6 |

* **Time**, per stroke, desktop JVM on the build machine: the word choice alone 0.004 ms at the median, 0.007 ms at p95
  (12 candidates, one pass over the stroke; on a short stroke only its length). The whole decode after the encoder, as the lab
  times it (each variant in turn on the same strokes), 0.1.37 → with the word choice: FUTO test 0.69 / 0.96 → 0.61 / 0.86 ms
  p50 / p95, the hand-written sentences 0.80 / 1.25 → 0.70 / 1.15 ms, Hinglish 0.89 / 1.27 → 0.79 / 1.18 ms; the later variant
  runs warmer, so read these as "no slower", the work added being the 0.004 ms. The encoder's 1.3 / 1.7 ms does not change. The
  learned offset is two numbers read from memory once a stroke and one copy of the stroke's points when it is not zero.
* **Memory and battery**: no data file, nothing loaded; two numbers more per keyboard in "Learn how you type"'s file. Nothing
  runs between swipes: the offset is learned when the word is kept, on the swipe's own path, and saved with the taps.
* **Size**: code only: the arm64 APK 41 524 102 → 41 527 386 bytes unsigned (+3 284; `check_apk_size.py`, 45 818 bytes of
  room left).
* **Fixed / broken**, people, FUTO test: 125 / 58 without the download, and with it 327 / 80 against 0.1.37 without it.
  The breaks are mostly words the stroke fits as well as the word meant: "male" / "make", "have" / "gave".
* **Short words and apostrophes.** Without the download the first fit read "I'd" as "is" or "if" and "id" as "is" on the
  pairs sentences (one- and two-letter words there 24.3 → 16.1 %) and the English word list's fragments as the words they start
  ("ha" as "has", "th" as "the"; 63.8 → 56.8 %). A short stroke (under 5 key widths) and a list whose best word has an
  apostrophe now keep the order of 0.1.37: those rows are 24.3 → 24.3 and 63.8 → 63.8, and with the download 52.9 → 53.2 on
  the pairs. The price is a little of the gain elsewhere (FUTO test +0.4 instead of +0.5, strokes through the keys +2.5 instead
  of +3.8, Italian +1.3 instead of +1.8). Against 0.1.37 no class of 100 swipes or more loses more than 2.2 points, and the
  few that lose 1 point or more are 2 to 4 swipes each (FUTO held-out doubled letters, Azerbaijani and Turkish 3-letter words,
  Georgian 4-letter words, Basque "another word along the path").
* **The new English model.** With `prediction-packs-2` the prior's weight that fits the training strokes best (the FUTO
  validation strokes and the six languages' tuning sentences, with the download) is about −0.4, against the −0.25 fitted with
  `prediction-packs-1` for both priors together; without the download any value from −0.5 to 0 reads the same within 0.1
  point. That one weight was refitted, to −0.40, the others kept. With `prediction-packs-1` the same code reads, 0.1.37
  with the download → with the word choice too: FUTO test 90.9 → 91.0 %, its held-out sentences 90.6 → 90.5, English 92.1 →
  92.5, German 87.3 → 88.0, French 80.1 → 80.9, Portuguese 89.2 → 89.7, the hand-written sentences 93.1 → 93.7, the pairs
  72.4 → 73.2.
* **Swipe typing on by default?** Not on these numbers alone. The gains are real and in every swipe language, but modest
  for people's English strokes (about half a point top-1, to 90.1 %, 91.2 % with the download); swipe typing was made
  opt-in for a crash that could not be reproduced on one phone (docs/GESTURES.md), and nothing here tells on that. Proposing it
  on by default needs a run on real phones, which this does not replace.

## Swipe on the Indian-script layouts (after 0.1.39)

"Swipe through every key (Indian scripts)" (`swipe_indic_keys`, on) makes the InScript layouts' vowel signs, virama and
anusvara swipe keys and folds each letter on a key's shift or long press onto that key, so a word is swiped through the keys
it is typed with (docs/GESTURES.md; how, and what was tried: swipe/docs/swipe-accuracy.md, "Swipe on the Indian-script
layouts"). Measured by Kaon Bench ("Swipe on the Indian-script layouts" above) on every word of the held-out Common Voice
sentences (`cv_<lang>.txt`; the decision was made on `tune_cv_<lang>.txt` with `IndicSwipeLab`, nothing was fitted), in order,
synthetic strokes, standard noise, with the sentence context of the language pack; a word that cannot be swiped is a miss.
"0.1.39" is the stroke through 0.1.39's own keys read as 0.1.39 reads it. The Latin-letters layouts did not change and are
measured for the first time, on the held-out sentences people romanised (Dakshina's test split; Hindi: Kaon's chat sentences):

| Language | a swipe: 0.1.39 / now | top-1: 0.1.39 / now | now, top-3 | Latin letters: the swipe writes the word / tapped and a space |
|---|---|---|---|---|
| Hindi | 47.0 / 99.7 % | 23.9 / **83.1 %** | 90.8 % | 88.6 / 93.8 % |
| Bengali | 43.7 / 98.9 % | 22.2 / **78.5 %** | 86.2 % | 67.5 / 73.8 % |
| Marathi | 41.4 / 98.6 % | 19.0 / **75.0 %** | 80.2 % | 68.0 / 73.7 % |
| Tamil | 28.1 / 99.8 % | 6.9 / **51.0 %** | 59.1 % | 53.3 / 62.1 % |
| Telugu | 57.2 / 98.0 % | 25.1 / **68.8 %** | 74.1 % | 56.9 / 61.7 % |
| Gujarati | 40.6 / 97.5 % | 17.4 / **73.4 %** | 80.3 % | 63.0 / 74.5 % |
| Kannada | 46.4 / 98.2 % | 22.1 / **66.9 %** | 71.2 % | 58.7 / 67.3 % |
| Malayalam | 21.3 / 98.3 % | 8.8 / **56.6 %** | 60.0 % | 50.0 / 50.6 % |
| Punjabi | 41.4 / 99.8 % | 20.0 / **84.0 %** | 90.5 % | 72.9 / 77.9 % |

* **Every InScript word can be swiped now** (97.5 to 99.8 % of the sentence words, against 21 to 57 %), and top-1 goes from
  7 to 25 % to 51 to 84 %. Drawn through every key, as a finger does, 0.1.39 read 3 to 19 %. No other layout's number
  changed: every swipe, typing and correction number of every other layout and language is the same as in the run before,
  on the same strokes (only the times differ, the machine being shared).
* **Cost.** Decoding an InScript stroke takes as long as before (p50 1.9 to 2.2 ms, 0.1.39 2.0 to 2.2 ms, same strokes, same
  run). The swipe lexicon holds every word of the dictionary now, so it is built in 43 to 173 ms (24 to 127 ms) once per
  layout in the background and takes 1.0 to 4.7 MB of memory while the layout is in use (0.3 to 1.3 MB). Nothing new is
  shipped or downloaded; the APK grows by code only.
* **Still low: Tamil (51 %) and Malayalam (57 %).** Their words are long and joined: a quarter of their sentence words are not
  in the dictionary, and a long path over 40 close keys is hard to draw and to read. The setting's description says so calmly.
  The Latin-letters layouts write the right word for 50 to 89 % of the words, a few points under tapping the same Latin word
  and a space (the table is the bound; the rest are QWERTY neighbours such as eti / ei). Strokes are synthetic: no recorded
  Indic swipes exist, and people's strokes read lower, as for English (93.9 % synthetic, 89.7 % people).

## Swipe: elided words in one stroke (after 0.1.39)

French had the lowest swipe top-1 of the six languages with a "Better suggestions" download (79.2 % on its held-out Common
Voice sentences, English 90.9 %). `SwipeFailureLab` (`KAON_SWIPE_FAIL=report,misses`) sorts the misses of 0.1.33 there
(21.6 % of the swipes) by cause: a word not in the swipe words 9.9 points, of which **7.1 points are elided words** ("l'homme",
"c'est", "qu'il", "n'a": 228 of the 3 209 swipes, all missed, 0.0 %) and the rest names and rare words; a key more or fewer in
the middle of the path 5.5 (two words on one path, "bout" / "not"); the same keys, another spelling 1.5 (accents, "œil" /
"oeil", "changé" / "change"); a key more or fewer at the end 1.1 (mostly "qui" read as the dictionary's fragment "qu");
another first key 1.1; the rest under 1 point each. Hyphenated words are swiped in parts and the layout's key geometry
(AZERTY) showed no cause of its own. The dictionaries are counted from text that splits "l'homme" into "l'" and "homme", so the
French, Italian and Catalan swipe words had no elided word at all, and kept heads as words ("qu", "jusqu", "aujourd", Italian
"dell", "quest") and chat spellings without the apostrophe ("cest", "quil", "jai"). A swipe through "l'homme" could only ever
give "lhomme", "l'homme" or "homme" wrong.

"Elided words in one swipe" (`swipe_elisions`, on; docs/GESTURES.md) adds the glued forms to the swipe words of those three
languages, from lists counted in Common Voice text (CC0) that the benches never measure on (`tools/dicts/swipe_elisions.py`,
its output `SwipeElisionData.kt` is in the swipe module): the heads before a noun (French and Catalan "l'", "d'", Italian
"l'", "dell'") take any word of frequency 90 or more with a vowel or an h first but those that almost never follow them ("et",
"il"; "l'" and "d'" have a list of their own, "l'" being also a pronoun before a verb), the other heads take the words seen
after them ("c'est", "j'ai", "qu'il", "s'est", "un'altra", "nell'anno"), each a little less common than its word by how often the word is elided in the text; a glued form on the same keys as
a word comes after it ("la" before "l'a") unless the text holds the glued form more often ("c'est" before "cest"); and heads
that are hardly ever words alone are no longer swipes of their own ("qu", "jusqu", "dell"). The sentence context reads a glued
word by the word after its apostrophe, as the pairs count it, and a word swiped right after a typed "l'" joins it with no space.
Measured by `SwipeFailureLab` (`KAON_SWIPE_FAIL_ELISION=1`, `KAON_SWIPE_FAIL_BASE=rr-shipped`) on the same strokes as
above: each language's held-out Common Voice sentences (bucket 0, `cv_<lang>.txt`, the first 1500 lines) swiped with
human-like strokes on its layout (French AZERTY, Italian and Catalan QWERTY). The rules and their numbers were chosen on the
tuning sentences (bucket 1, `tune_cv_<lang>.txt`) and on the French and Italian ones only; Catalan's tuning sentences were
only measured. Top-1 / top-3, 0.1.39 → on (word lengths and doubled letters: top-1; apostrophe: the elided words), every other
setting at its default:

| set | swipes | all | 1-2 letters | 3 | 4 | 5-7 | 8+ | doubled letter | elided words | fixed / broken |
|---|---|---|---|---|---|---|---|---|---|---|
| French, Common Voice | 3 209 | 79.2 / 86.9 → **84.8 / 92.9** | 93.3 → 94.1 | 84.0 → 90.9 | 74.8 → 84.4 | 72.1 → 77.5 | 67.5 → 75.6 | 62.1 → 70.4 | 0.0 → 75.9 | 181 / 4 |
| the same, with Better suggestions | 3 209 | 81.4 / 87.3 → **87.4 / 93.5** | 93.5 → 94.4 | 84.4 → 91.9 | 79.2 → 89.1 | 76.1 → 82.5 | 68.5 → 76.8 | 65.6 → 74.7 | 0.0 → 78.9 | |
| Italian, Common Voice | 2 834 | 84.9 / 92.2 → **86.1 / 93.4** | 94.2 → 94.2 | 88.3 → 88.7 | 85.3 → 86.1 | 82.2 → 83.5 | 80.1 → 82.7 | 77.7 → 81.6 | 0.0 → 83.3 | 35 / 0 |
| the same, with Better suggestions | 2 834 | 87.4 / 92.8 → **88.5 / 94.0** | 95.1 → 95.1 | 90.9 → 91.3 | 86.9 → 87.6 | 86.3 → 87.3 | 81.9 → 84.5 | 81.6 → 85.0 | 0.0 → 81.0 | |
| Catalan, Common Voice | 2 832 | 81.7 / 89.1 → **84.6 / 92.3** | 91.1 → 91.3 | 87.2 → 89.4 | 76.8 → 79.6 | 77.4 → 80.7 | 74.3 → 81.1 | 67.8 → 69.3 | 0.0 → 79.8 | 84 / 2 |
| the same, with a Catalan next-word model (the lab's) | 2 832 | 84.7 / 89.5 → 87.7 / 92.7 | | | | | | | 0.0 → 84.6 | |
| French, tuning sentences | 2 384 | 79.7 / 87.5 → 83.9 / 92.7 | 91.0 → 91.3 | 84.3 → 91.0 | 80.0 → 86.1 | 71.8 → 76.0 | 71.8 → 78.0 | 65.6 → 71.0 | 3.9 → 75.5 | 117 / 16 |
| Italian, tuning sentences | 2 921 | 84.2 / 91.7 → 85.7 / 93.4 | 94.0 → 94.2 | 90.8 → 90.8 | 87.4 → 87.9 | 79.9 → 81.3 | 80.1 → 83.4 | 77.8 → 80.7 | 0.0 → 76.3 | 45 / 2 |
| Catalan, tuning sentences (measured only) | 2 860 | 81.5 / 88.1 → 85.1 / 92.1 | 90.0 → 90.5 | 86.5 → 89.3 | 83.6 → 87.4 | 77.8 → 81.9 | 71.1 → 78.6 | 67.4 → 69.1 | 0.0 → 79.8 | 106 / 2 |
| English, German, Spanish, Portuguese, Common Voice | 11 922 | unchanged, swipe for swipe (90.9, 87.1, 88.6, 89.2 top-1) | | | | | | | | 0 / 0 |

(Fixed / broken: top-1 against 0.1.39 on the same strokes. "Catalan with a next-word model": the lab's model of the
Catalan text; Catalan has no "Better suggestions" download.) Every other language's swipe words and context are the same as
in 0.1.39 by construction (`SwipeElisionsAppTest`), and the Kaon Bench rows of every layout below show it.

* **What is left in French** (15.2 % of the swipes missed, from 20.8): the elided words still missed are 1.7 points (55 of
  228: rare words after a head, and two forms on one path, "qu'elle" / "quelle"); the other causes above are untouched
  (names and rare words not in the dictionary 2.8, two words on one path 5.5, accents and "œ" 1.5, as measured before). The
  breaks (4 held out, 16 in tuning) are words whose path is a glued form's: "quelle" read as "qu'elle" (twice), "quinze" as
  "qu'une", "léger" as "l'effet"; in tuning also "la" as "l'a" after "Elle" (which the context prefers, and may be right). In
  Catalan "passat" became "part" and "lectual" "l'actual"; Italian broke none held out. No category of any set lost more than
  0.4 point top-1 but the few doubled-letter Catalan swipes (49: 67.3 → 65.3, one swipe).
* **Italian** gains less because it elides less (1.5 % of its swipes, against 7.1 % in French); its misses are mostly two
  words on one path (6.0 points) and words not in the dictionary (5.2, of which 1.5 elided).
* **Kaon Bench's synthetic swipe rows** (`:swipe:kaonBench`, every letter layout, the same strokes before and after; the
  rows `before_elisions` hold 0.1.39's numbers): the held-out sentences with their context, top-1 standard / sloppy, French
  AZERTY 80.7 / 79.5 → **86.4 / 85.0**, Italian 88.5 / 85.8 → **89.2 / 86.5**, Catalan 85.7 / 83.4 → **88.4 / 86.3** (top-3
  87.5 → 93.9, 93.3 → 94.1, 90.5 → 93.6 standard). The 2 000 most frequent words swiped alone, with no sentence: French 88.55
  → 87.85 top-1 (14 of 2 000 fewer; one is "qu", no longer a swipe of its own, the others are words a glued form now
  outranks with no context to tell them apart) and 96.3 → 96.2 top-3, Italian 91.55 → 91.40 (3 fewer; "all" and "dell" are two
  of them) and 97.9 → 97.75, Catalan 93.95 unchanged. Every row of every other layout is the same number as in 0.1.39.
* **Time**: the decode after the encoder, as the lab times it on the held-out strokes, 0.1.39 → on: French 0.76 / 1.20 →
  0.81 / 1.27 ms p50 / p95, Italian 0.62 / 0.84 → 0.65 / 0.89, Catalan 0.61 / 0.80 → 0.64 / 0.87 (a larger word tree); the
  other languages do not change (0.60 to 0.71 ms p50, the same words). The encoder's 1.3–1.4 ms p50 does not change. The glued forms are made once when the swipe words of
  the language are read (on the swipe thread, with the word tree), never per stroke.
* **Memory**: the word tree of the swipe language grows, French 59 947 → 80 859 words (2.4 → 3.6 MiB), Italian 59 914 →
  80 694 (2.4 → 3.7 MiB), Catalan 40 000 → 59 003 (1.6 → 2.7 MiB). Two rules keep it there, chosen on the tuning sentences:
  only words of frequency 90 or more of 255 take a head (every rarer word together gained no swipe in tuning and would add a
  fifth to the French tree), and an Italian head before a noun that its words follow less than about one use in a hundred
  ("un'", "all'", "nell'", "sull'", "quest'"...) takes only the words seen after it (with every word it took the Italian tree to
  11.2 MiB, for 0.1 point). Nothing is loaded for any other language, nothing runs between swipes.
* **Size**: the lists are code in the swipe module (47 kB of Kotlin source, 14 kB compressed): the release APK grows by
  17 872 bytes (arm64 27 141 979 → 27 159 851, each split the same, CI "APK sizes").
* **Off** (`swipe_elisions` false) the swipe words, the context and the text are exactly those of 0.1.39
  (`SwipeElisionsAppTest`, `InputLogicSwipeTest`).

## Typing habits

What *Leave chat shorthand as you type it* and *Learn from your corrections* (both on by default,
[LEARNING_STYLE.md](LEARNING_STYLE.md#chat-shorthand-and-your-own-corrections-chat_shorthand-learn_corrections)) do for one
simulated person. `HabitsBench` types chat messages into the real `InputLogic` and `KdicSuggestionProvider` in one keyboard,
so what is learned carries from message to message, with the n1 touch noise above and a fixed seed. The person:

* writes chat shorthand ("gng", "rn", "idk", "ngl") and means it as typed; when Kaon changes it, they undo it at once;
* leaves out apostrophes 85 % of the time ("dont", "its", "im");
* has typos of their own (becuase, teh, adn, recieve, definately, thnaks, seperate, probly), and fixes the word by hand
  (backspace into it, or delete it and type it again) the first two times it comes out wrong, then leaves it.

Every word is judged when it is committed, before any fix by hand. "0.1.10" is both settings off, which types exactly as
0.1.10 did (`HabitsSettingTest` checks this keystroke by keystroke). Written separately: a tuning text, used while the rules
were set, and an evaluation text, never used for that; the evaluation text is the result.

| text | Kaon | committed WER | shorthand changed | personal typo right after two fixes | personal typo right, all | apostrophe left out, right | false corrections |
|---|---|---|---|---|---|---|---|
| **evaluation** | 0.1.10 (both settings off) | 7.4 % | 12.1 % (4 of 33) | 0.0 % (0 of 6) | 75.6 % (31 of 41) | 53.3 % (16 of 30) | 1.92 % (7 of 365) |
| **evaluation** | **now (defaults: both on)** | **5.2 %** | **0.0 % (0 of 33)** | **100.0 % (6 of 6)** | **90.2 % (37 of 41)** | 53.3 % (16 of 30) | **0.82 % (3 of 365)** |
| tuning | 0.1.10 (both settings off) | 5.2 % | 3.2 % (1 of 31) | 0.0 % (0 of 1) | 82.1 % (23 of 28) | 71.0 % (22 of 31) | 1.33 % (4 of 300) |
| tuning | now (defaults: both on) | 4.6 % | 0.0 % (0 of 31) | 100.0 % (1 of 1) | 85.7 % (24 of 28) | 71.0 % (22 of 31) | 1.00 % (3 of 300) |

`./gradlew kaonBench` writes this table to `build/kaon-bench/habits.md`; `HabitsBenchTest` fails if the evaluation WER or
false corrections get worse with the defaults than with both settings off.

* **Shorthand stays as typed**: 0.1.10 changed 4 of 33 into other words (as it turns "nite" into "note" and "bday" into
  "day"); now none, and the full form ("night", "birthday") is offered on the bar instead.
* **A typo fixed twice is fixed from then on**: the 6 typos that plain auto-correct left in place (it cannot tell which word
  "probly" was meant to be) are all fixed after the person fixed them twice; the rest were already fixed by plain
  auto-correct.
* **Fewer false corrections**: the 4 fewer (7 to 3) are exactly the shorthand no longer changed; the other 3 are the same
  in both.
* **Missing apostrophes are the same either way** (53 %): the unambiguous ones ("dont", "im", "didnt") were already right in
  0.1.10 and still are; "its", "were", "well", "id", "ill" and "hell" are words too, so they are only offered on the bar, never
  replaced (the one change is a bug fix with no setting: "wont" after "the" or a possessive, "my wont", stays a word).

**What moved in the main tables**, which run with the defaults (both on): completion, next word, KSR, swipe, flick-up words
and emoji are unchanged to the last digit. English auto-correct at n2 and n3 lost a little: Kaon text n2 WER 7.29 to 7.33 %
(fixed 74.0 to 73.8 %), Common Voice n2 9.64 to 9.70 % (68.0 to 67.8 %), n3 2.26 to 2.29 % (74.2 to 73.9 %); n1 and the other
languages did not move. They are slips that happen to spell shorthand exactly ("it" tapped as "ur", "no" as "np"): the bench
person meant the dictionary word, but Kaon now leaves shorthand as typed, as a person who writes "ur" wants it. That is the
trade the setting makes; with it off, the numbers are 0.1.10's. None of them is a headline number of the regression check
(n1 WER is, and it did not move). The cost lines move from run to run by machine noise only.

## Several languages at once

What *Type in several languages at once* (on by default, [MULTILANGUAGE.md](MULTILANGUAGE.md)) does for messages that mix
two languages, typed with both switched on, off (as before) and on. Same `Typist`, touch noise and seeds as the main tables;
`MixedBench` types each evaluation set on the English layout and on the other language's layout. The tuning sets were used to
choose `MixConfig`; the evaluation sets below never were. English alone (the held-out Kaon text) is typed with a second
language switched on, to show what the mix costs a person who writes one language.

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

Run after 0.1.36 (a German + English set and a row with three languages switched on were added, and the next-word and
completion top 1 columns). Speed columns: other builds ran on the same machine, so the microseconds are noisy; the ratio of
mix on to mix off, about 2 with two languages and about 3 with three, is what carries over. German is not mixed until the user types it (see "Which languages are mixed" in
MULTILANGUAGE.md): "on (not typed yet)" is what an English typist with the German layout switched on gets, "on, once typed"
what someone who also writes German gets.

English one-key typos that are words of the other language (every English word of the Common Voice evaluation text with one
letter replaced by a neighbouring QWERTY key, where that makes a word of the other language and no English word), typed on
the English layout with the other language on: how many the keyboard fixes with the mix off (as before) and on, every language
mixed; the last row is German as shipped, not mixed before the user types it.

| other language on | English one-key typos that are its words | fixed, mix off (as before) | fixed, mix on | lost | gained |
|---|---|---|---|---|---|
| hi_latn_qwerty | 1267 | 269 | 265 | 4 | 0 |
| es_qwerty | 1214 | 287 | 284 | 3 | 0 |
| fr_azerty | 1586 | 320 | 316 | 4 | 0 |
| de_qwertz | 1450 | 452 | 425 | 29 | 2 |
| it_qwerty | 1133 | 249 | 245 | 4 | 0 |
| de_qwertz, not typed yet (as shipped) | 1450 | 452 | 452 | 0 | 0 |

`./gradlew kaonBench` writes these tables, the heap held and the per-key cost to `build/kaon-bench/mixed.md`;
`MixedBenchTest` fails if, on any mixed evaluation text, keystroke savings or false corrections get worse with the mix on, or
n1 WER by more than 0.05 point; if English alone loses more than 1.5 points of KSR or 0.3 of n1 WER; or if the mix loses
more of the English one-key fixes of the sweep than a limit per language, one above what it loses today (5, 4, 5, 29, 5), or any while German is not typed yet (German joins the mix only once the user types it). The main tables above type one language at
a time, so the mix does not act there and they are unchanged. "suggest p95" is the bar alone, "whole key p95" a whole key
as the keyboard runs it (typing logic, bar, flick-up words, emoji question); both about twice as high with the mix on (one
engine per language per key); the heap held does not change measurably (the other dictionaries are held anyway). Details,
the tuning grid and what each part of the keyboard does per word:
[MULTILANGUAGE.md](MULTILANGUAGE.md#results-kaon-bench-several-languages-at-once).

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
| CleverKeys (open source; Kaon's swipe encoder comes from it) | swipe top-1 on 2 400 held-out English swipes | 89.3 % | CleverKeys README, [github.com/tribixbite/CleverKeys](https://github.com/tribixbite/CleverKeys) (read 2026-12-07) | real swipes, another test set; Kaon gives 89.3 % on synthetic strokes (10k words each once) and 89.4 % on the FUTO swipe-1 test split (16 719 swipes, with the sentence context) |
| FUTO Keyboard | any | not published | | |
| HeliBoard, AOSP LatinIME, FlorisBoard, AnySoftKeyboard | any | not published | | measured side by side in "Head-to-head (emulator)" below |

## Where Kaon stands

* **English next word**: on its own chat and prose text Kaon's top-3 (27.1 %) matches what Gboard's neural model reached on
  its logs in 2018 (27.0 %), and its top-1 (14.3 %) sits between Gboard's n-gram baseline (13.0 %) and the neural model
  (16.4 %). On formal Common Voice English it is lower (10.4 / 21.0 %). Different text, so this places Kaon in the range of
  a good n-gram keyboard, not ahead of a neural one.
* **Other languages**: next-word top-3 of 9 to 29 % on formal held-out text with a bigram table per language (German 13.6 %,
  French 14.7 %, Spanish 24.8 %), up from 4 to 14 % with completions alone; still behind a language model that sees more
  than one word back.
* **Auto-correct**: almost never changes a right word. With letters only it left about half of the slips in place; since it
  also judges where each letter was tapped (*Use where you tap to correct words*, [AUTOCORRECT.md](AUTOCORRECT.md)) it
  fixes 68 to 82 % of them in English (n1 to n3), as Fowler et al.'s simulation, which decodes from touch coordinates,
  suggests a spatial model should.
* **Swipe**: on par with the CleverKeys figure it comes from, on synthetic strokes and on 16 719 swipes drawn by people (FUTO
  swipe-1 test split, 89.4 % top-1; "Swipe: strokes drawn by people").
* **Against other keyboards on an emulator** ("Head-to-head" below): ahead on small slips and on the strip. Re-run with
  0.1.33 (where you tap now judged), Kaon is ahead of AOSP and behind HeliBoard under heavier noise (n2 committed WER
  12.1 % against AOSP 14.3 % and HeliBoard 5.8 %; n3 4.9 % against 3.4 / 2.1 %); 0.1.8 had 16.0 % and 8.9 %. *Catch
  slips when typing quickly* (after 0.1.33, [AUTOCORRECT.md](AUTOCORRECT.md)) takes n2 to 11.6 % with no more false
  corrections; n3 stays at 4.9 % there.
* **Cost**: well under a millisecond of desktop CPU per key at p50, a few ms to load a language; a phone needs its own numbers
  (E2E log line, and a real phone).

## What would help most

1. **Next-word data for every language** (a small, licensed bigram table per language, or a compact on-device model shared
   across languages). Success: German and French next-word top-3 from 5 to 7 % to at least 15 %, and their KSR up by 5
   points or more, with English unchanged. Built as bigram tables ("Next-word data per language"): German 13.6 %, French
   14.7 %, KSR up 2.6 and 2.2 points, English unchanged; the target is not reached for these two. More text of the kind
   people type (and pairs of three words) is what is left.
2. **Auto-correct that knows where the finger landed** (a spatial model: the touch point's distance to each key, not only the
   letter, with an offset learned on the phone over time). Success: committed WER at n2 and n3 down by a third (en 12.6 % to
   about 8 %, n3 5.2 % to about 3.5 %), fixed share at n1 above 75 %, false corrections still at or below 0.2 %. Built
   ([AUTOCORRECT.md](AUTOCORRECT.md)): en n2 7.3 %, n3 1.7 %, fixed at n1 79 % (Common Voice English 71 %); false
   corrections at or below 0.2 % except French clean (0.24 %, 0.21 % before).
3. **Better English completion from the first letters** (rank completions with the previous word, as the next-word table
   already does between words). Success: completion top-3 after 1 letter from 40 / 36 % to 50 %, KSR on Common Voice English
   from 34.5 % to 38 %, next-word top-1 nearer Gboard's 16 %.

## Head-to-head (emulator)

Kaon next to other open-source keyboards, each typed on the same way by the same harness on an Android emulator. Unlike
everything above, these numbers come from the keyboards as their users get them (release APKs, default settings), driven
from outside through the screen; they are not comparable with the JVM numbers above (different noise scaling, different
sentences, a real device's keyboard window).

    Actions, Bench keyboards, Run workflow (branch: the one to measure)

The workflow (`.github/workflows/bench-keyboards.yml`) is run by hand only. It builds Kaon from the chosen branch, runs one
emulator per keyboard, and its last job, the only one that may write, commits the results to the branch `bench-out` (never
`main`): `runs/<date>-<run id>/h2h.json` (every metric, versions and checksums) and `h2h.md`, plus `latest.json` and
`latest.md`. `tools/bench/h2h_collect.py` builds them; `tools/bench/h2h_run.sh` runs one keyboard.

How it works (`HeadToHeadBench` in `app/src/androidTest`):

* Each keyboard is installed on a fresh Android 14 (API 34) x86_64 emulator (Pixel 6 profile, 1080 x 2400, 3-button
  navigation) from its project's own release APK, pinned by URL and SHA-256 in the workflow and checked before install; the
  AOSP keyboard is the one in the system image; Kaon is built from the branch (debug build). It is enabled and selected
  with `ime enable` / `ime set`, and nothing else is changed: every keyboard runs with its default settings, as a new user
  would have it. No APK, code or data of the other keyboards is copied or committed.
* The field is a plain multi-line text field with sentence capitals and auto-correct allowed (a chat app's message field).
* Calibration: the letter keys are found from the accessibility tree when the keyboard names them there (each one checked
  by tapping it), otherwise by tapping: up from the bottom of the keyboard (above the navigation bar) to the third letter
  row, then along each row from its middle outwards, reading which letter each tap typed. The key pitch and row pitch come
  from the key centres found.
* The text: 240 English sentences (`app/src/androidTest/assets/bench/h2h_sentences_en.txt`, lower case, letters and spaces;
  120 from Kaon's held-out replay text and 120 from the Common Voice sample, mixed with a fixed seed). Every part below types
  its own sentences, so a keyboard that learns while it is used has not seen a part's text before.
* The strip, first: for 20 sentences typed without noise, the words the keyboard shows above its letter keys, read from the
  accessibility tree (visible nodes only; a label like "Suggestion: word" counts as the word): next word before each word,
  completion after 1, 2 and 3 letters (any word shown counts, whatever the number shown), and, on 20 more sentences, the
  keystroke savings of an ideal user who taps the word as soon as it is shown. "Not measurable" where the strip exposes no
  words to accessibility.
* Typing: 50 sentences with taps at the key centres (clean), then 50 new sentences per noise level with the same seeded
  Gaussian noise as the JVM bench, scaled to each keyboard's own key pitch and row pitch (n1: sd 0.19 key widths across
  and 0.15 row heights down; n2: 1.5 times that; n3: n1 plus 0.21 row heights down). A tap that would land off the letter
  keys is drawn again. A space ends every word, so each keyboard's auto-correct runs on every word. The letter a keyboard
  typed is the one the field gained after the tap ("words mistyped" counts those); what the field holds at the end is
  compared word by word with the sentence: committed WER, and false corrections (words typed right that the keyboard
  changed, as a share of words typed right).
* Latency: from the finger going down (a 30 ms tap) to the field changing, per letter of the clean pass.
* Swipe: only Kaon, whose swipe typing is a switch in its settings (off by default; the harness turns it on for this one
  job), with strokes through the calibrated key centres. The other keyboards were not swiped: HeliBoard's release APK has
  no gesture library until the user adds one, and where another keyboard has gesture typing it is a switch in its own
  settings screens, which the harness does not drive. The swipe line is Kaon's alone, not a comparison.

Results, 2026-12-07. Each cell is run [47918250722](https://github.com/namanwtf/kaon/actions/runs/47918250722) (Kaon at
`7fdfb5b`) / run [47921522967](https://github.com/namanwtf/kaon/actions/runs/47921522967) / run
[47927785499](https://github.com/namanwtf/kaon/actions/runs/47927785499) (both Kaon at `0ef6f0d`; the only change between
`7fdfb5b` and `0ef6f0d` is how the harness finds keys by tapping, which only HeliBoard needs). "-" means the part did not
run or stopped. The raw results are on the branch `bench-out` (`runs/2026-12-07-<run id>/h2h.json`).

| metric | Kaon 0.1.8-debug | AOSP LatinIME 14 | HeliBoard 4.2 | FlorisBoard 0.5.2 | AnySoftKeyboard 1.13.1059 |
|---|---|---|---|---|---|
| n1: words mistyped (before correction) | 3.1 / 3.1 / 3.1 % | 6.5 / 6.7 / 7.3 % | - / 5.9 / 7.3 % | 3.1 / 3.1 / 3.1 % | - / - / - |
| **n1: committed WER** | 0.8 / 0.8 / 0.8 % | 2.8 / 2.8 / 2.8 % | - / 3.1 / 3.1 % | 3.1 / 3.1 / 3.1 % | - / - / - |
| n1: mistyped words fixed | 81.8 / 81.8 / 81.8 % | 60.9 / 62.5 / 65.4 % | - / 57.1 / 65.4 % | 0.0 / 0.0 / 0.0 % | - / - / - |
| n1: false corrections (right words changed) | 0.3 / 0.3 / 0.3 % | 0.3 / 0.3 / 0.3 % | - / 0.6 / 0.6 % | 0.0 / 0.0 / 0.0 % | - / - / - |
| n2: words mistyped | 29.5 / 29.5 / 29.5 % | 34.4 / - / - % | - / 31.1 / 32.0 % | 30.0 / 30.0 / 30.0 % | - / - / - |
| **n2: committed WER** | 16.0 / 16.0 / 16.0 % | 11.8 / - / - % | - / 5.8 / 5.8 % | 31.4 / 31.4 / 31.4 % | - / - / - |
| n2: mistyped words fixed | 47.7 / 47.7 / 47.7 % | 66.4 / - / - % | - / 81.4 / 81.9 % | 0.0 / 0.0 / 0.0 % | - / - / - |
| n2: false corrections | 0.8 / 0.8 / 0.8 % | 0.4 / - / - % | - / 0.0 / 0.0 % | 2.0 / 2.0 / 2.0 % | - / - / - |
| n3: words mistyped | 14.1 / 14.1 / 14.1 % | 13.2 / 13.2 / 11.7 % | - / 14.1 / 14.4 % | 17.2 / 17.2 / 17.5 % | - / - / - |
| **n3: committed WER** | 8.9 / 8.9 / 8.9 % | 3.4 / 3.4 / 3.4 % | - / 2.1 / 2.1 % | 17.8 / 17.8 / 17.8 % | - / - / - |
| n3: mistyped words fixed | 37.0 / 37.0 / 37.0 % | 74.4 / 74.4 / 71.0 % | - / 84.8 / 85.1 % | 0.0 / 0.0 / 0.0 % | - / - / - |
| n3: false corrections | 0.0 / 0.0 / 0.0 % | 0.0 / 0.0 / 0.0 % | - / 0.0 / 0.0 % | 0.7 / 0.7 / 0.4 % | - / - / - |
| clean: false corrections | 0.0 / 0.0 / 0.0 % | 0.0 / 0.0 / 0.0 % | - / 0.0 / 0.0 % | 0.0 / 0.0 / 0.0 % | - / - / - |
| next word shown before the word | 21.3 / 21.3 / 21.3 % | 0.7 / 0.7 / 0.7 % | - / 13.2 / 13.2 % | not measurable | - / - / - |
| completion shown after 1 letter | 42.9 / 42.9 / 42.9 % | 29.4 / 29.4 / 29.4 % | - / 28.6 / 28.6 % | not measurable | - / - / - |
| completion shown after 2 letters | 53.0 / 53.0 / 53.0 % | 49.0 / 49.0 / 49.0 % | - / 45.0 / 45.0 % | not measurable | - / - / - |
| completion shown after 3 letters | 59.4 / 59.4 / 59.4 % | 53.6 / 53.6 / 53.6 % | - / 52.2 / 52.2 % | not measurable | - / - / - |
| labelled items above the letter keys (average; not all are words) | 5.03 / 5.03 / 5.03 | 1.46 / 1.46 / 1.46 | - / 35.01 / 35.01 | not measurable | - / - / - |
| **keystroke savings (ideal user)** | 41.4 / 41.4 / 41.4 % | 19.5 / 19.5 / 19.5 % | - / 21.1 / 21.1 % | not measurable | - / - / - |
| tap to text, p50 (not comparable, see below) | 108 / 108 / 121 ms | 163 / 163 / 159 ms | - / 189 / 189 ms | 176 / 158 / 157 ms | - / - / - |
| how the keys were found | tree / tree / tree | tree / tree / tree | - / scan / scan | tree / tree / tree | - / - / - |
| status (per run) | complete / complete / complete | complete / partial: n2 stopped with an error / partial: n2 stopped with an error | partial: the harness could not find the letter keys / complete / complete | complete / complete / complete | partial: the harness could not find the letter keys / partial: the harness could not find the letter keys / partial: the harness could not find the letter keys |

Swipe, Kaon alone (not a comparison): 93.3 % top-1 on 60 words in the first and the third run; in the second the swipe part
stopped when the emulator refused an injected touch.

Versions, all with default settings:

| keyboard | version | package | how installed |
|---|---|---|---|
| Kaon | 0.1.8-debug (code 108) | `io.github.namanwtf.kaon.debug` | built from the branch |
| AOSP LatinIME | 14 (code 30) | `com.android.inputmethod.latin` | in the emulator's system image |
| HeliBoard | 4.2 (code 4201) | `helium314.keyboard` | release APK, sha256 `69b2b2fb349934371b1ed2d3569541cc0bda987f8aaf5eb5f5b157961f76de86` |
| FlorisBoard | 0.5.2 (code 117) | `dev.patrickgold.florisboard` | release APK, sha256 `139624e579018e7fb28fc946cd7740096d964d4b97d88f65ffd37e1b23d20de0` |
| AnySoftKeyboard | 1.13.1059 (1.13-r2, code 9771) | `com.menny.android.anysoftkeyboard` | release APK, sha256 `760a8e92c4ca0d8be82cd45c8c17870ce9ca47cd6fc288a6fb60fec18722e446` |

Not run: FUTO Keyboard (no official release APK with a published checksum that CI can pin and verify; its licence was not
what stopped it), Unexpected Keyboard and Thumb-Key (no word suggestions or auto-correct to measure).

**Stability.** The committed WER repeats to the digit in every run that finished a part: Kaon, AOSP and FlorisBoard in
all three, HeliBoard in its two. Kaon's other numbers repeat too, apart from latency (108 / 108 / 121 ms). What moved is
the share mistyped before correction, and with it the share fixed, for AOSP (n1 6.5 / 6.7 / 7.3 %), HeliBoard and, at
n3, FlorisBoard: letters the harness could not read, not changes in the keyboards. What did not repeat came from failures,
not from noise: the emulator refused an injected touch in AOSP's n2 part in the second and the third run, and in Kaon's
swipe part in the second, so those parts are partial there. HeliBoard has two complete runs (the first could not find its
keys before the fix in `0ef6f0d`). AnySoftKeyboard is partial in all three: it answers the first two or three taps, then
no more, so the harness never found its letter keys; it is listed for completeness, with no numbers.

**Where Kaon loses, plainly.** On committed WER under heavier noise Kaon is behind both keyboards with a spatial decoder:
at n2 16.0 % against HeliBoard's 5.8 % and AOSP's 11.8 %, and at n3 (the thumb offset) 8.9 % against 2.1 % and 3.4 %. They
fix 66 to 85 % of the mistyped words there, Kaon 37 to 48 %. Kaon is ahead at n1 (0.8 % against 2.8 to 3.1 %) and on the
strip (next word 21 %, keystroke savings 41 % against 20 to 21 %), but see the caveats on the strip.

Caveats:

* **Latency is not comparable.** Kaon's keyboard runs in the same process as the test's text field (the harness lives in
  Kaon's test APK), so its tap-to-text skips a step every other keyboard pays. The row is there to show the order of
  magnitude on an emulator, not to rank anyone.
* **Half the sentences are Kaon's own held-out text** (120 of 240, from its replay set). They were never used for tuning,
  but they were written by the same people as Kaon's curated tables, which may favour Kaon's prediction numbers (next word,
  completion, keystroke savings). Auto-correct is less exposed: the slips come from the touch noise.
* The strip counts a word as shown when any labelled item above the letter keys reads exactly that word. Kaon exposes about
  5 such items per position, AOSP about 1.5, HeliBoard about 35 (its toolbar and more of its strip are in the tree); more
  items can only help a keyboard here, so HeliBoard's strip figures are an upper bound.
* Where a keyboard changed the field in some other way than adding the tapped letter (AOSP and HeliBoard, up to 54 and 72
  letters per pass at n2), the harness took the nearest key as the typed letter, so their "mistyped" and "fixed" shares are
  less exact than their committed WER, which is read from the field.
* FlorisBoard 0.5.2 changed no mistyped word with its default settings and exposes no strip words; its small "false
  corrections" coincide with letters the harness could not read and are probably not changes it made.
* An emulator, not a phone: injected taps, no real finger, one screen size (Pixel 6 profile). Keyboards that learn may
  learn during a run (every part has its own sentences, so no part's text has been typed before).

**Re-run with 0.1.33 (2026-12-19).** Run [50523143556](https://github.com/namanwtf/kaon/actions/runs/50523143556), Kaon at
`53c13f20` (0.1.33, which judges where each letter was tapped), the other keyboards as above; raw results on `bench-out`
(`runs/2026-12-19-50523143556/`). Kaon's committed WER at n2 is now 12.1 % (16.0 % with 0.1.8), ahead of AOSP (14.3 %), still
behind HeliBoard (5.8 %); at n3 4.9 % (8.9 %) against AOSP 3.4 % and HeliBoard 2.1 %; at n1 0.6 % against 2.8 and 3.1 %.
False corrections: n1 0.6 %, n2 0.8 %, n3 0.0 % (AOSP 0.3 / 0.4 / 0.0 %, HeliBoard 0.6 / 0.0 / 0.0 %); clean typing changed
no right word in any keyboard. The strip and the keystroke savings repeat 0.1.8's (next word 21.3 %, savings 41.6 %). Tap to
text p50 134 ms (AOSP 145, HeliBoard 178, not comparable, see below). AnySoftKeyboard is again partial (keys not found).

| metric | Kaon 0.1.33 | AOSP LatinIME 14 | HeliBoard 4.2 | FlorisBoard 0.5.2 |
|---|---|---|---|---|
| n1: words mistyped / committed WER / false corrections | 2.5 / 0.6 / 0.6 % | 7.0 / 2.8 / 0.3 % | 7.3 / 3.1 / 0.6 % | 3.1 / 3.1 / 0.0 % |
| n2: words mistyped / committed WER / false corrections | 31.1 / **12.1** / 0.8 % | 36.6 / 14.3 / 0.4 % | 33.3 / **5.8** / 0.0 % | 30.0 / 31.4 / 2.0 % |
| n3: words mistyped / committed WER / false corrections | 8.9 / **4.9** / 0.0 % | 12.3 / 3.4 / 0.0 % | 14.4 / **2.1** / 0.0 % | 17.2 / 17.8 / 0.7 % |

**With *Catch slips when typing quickly* (branch `autocorrect-noise`, 2026-12-20).** Run
[50573820961](https://github.com/namanwtf/kaon/actions/runs/50573820961), Kaon at `0965dc39`, the same sentences and taps
(Kaon's typing job; the other keyboards are not changed by it). n2 committed WER 12.1 -> 11.6 % (mistyped words fixed 63 ->
64 %), n1 0.6 -> 0.6 %, n3 4.9 -> 4.9 %; false corrections the same as 0.1.33's at every level (clean 0.0, n1 0.6, n2 0.8,
n3 0.0 %); the strip unchanged and keystroke savings 41.6 %. The version first proposed (run
[50538427593](https://github.com/namanwtf/kaon/actions/runs/50538427593), `1465fac6`) reached 9.6 % at n2, but a review
found right words it changed that this bench does not type (names, one-letter words, Hinglish and German words split in
two, rare words next to a frequent one); the setting now corrects only into a word that goes with the word before it, which
keeps about a third of that gain ([AUTOCORRECT.md](AUTOCORRECT.md)). With about 330 words per level a word is 0.3 point.
A second review then removed two-letter slips (Hinglish "ke" became "me" with only English enabled) and asked the missed
space for taps; this run is of the version before that and was not repeated (on the JVM bench the held-out WER sum moved
from 262.59 to 263.46 of 0.1.33's 273.13, [AUTOCORRECT.md](AUTOCORRECT.md)).
In this run the swipe part of Kaon's other job stopped at its first stroke (the emulator refused the injected touch event);
swiping is not touched by the setting, and the run before measured it at 93.3 % (60 words).

What Kaon can learn (ideas only, nothing here is copied from the other keyboards):

* Decode from where the finger landed (since built, [AUTOCORRECT.md](AUTOCORRECT.md); the numbers here were measured
  before it and are not re-run yet). AOSP and HeliBoard fix 66 to 85 % of the slips at n2 and n3, Kaon 37 to 48 %, and
  HeliBoard's committed WER at n3 (the thumb offset) is 2.1 % against Kaon's 8.9 %: a systematic offset a touch model can
  absorb. This is recommendation 2 above, with a target: n3 committed WER from 8.9 % to under 4 %, n2 under 12 %, false
  corrections still at or below AOSP's.
* Keep what already works: Kaon's correction is the best at small slips (n1), with false corrections there as low as
  AOSP's, and its strip offers the word more often; a spatial model should widen the search for larger slips without
  loosening that.
* Kaon names its keys and suggestions in the accessibility tree, which is what made it measurable here (and helps screen
  reader users); HeliBoard and AnySoftKeyboard name none of their keys.

## Limits

* Simulated users: the ideal KSR user never misses a suggestion, and the touch model is generic, not anyone's hand.
* The text is small (a few thousand words per language) and the Kaon-written parts share authors with the curated tables.
* The swipe tables are synthetic; the real-stroke bench ("Swipe: strokes drawn by people") is English only, run by hand
  (its traces are never in the repository, so CI does not run it), on one data set of volunteers swiping sentences shown to
  them. Other languages have synthetic strokes only.
* The cost numbers are desktop JVM numbers. CPU time on a phone, ART's memory layout, battery and real latency need a phone.
* Learning is off by design (a fresh provider per sentence): what Kaon learns from its user is not measured.
* The head-to-head runs on an emulator, not a phone: the touches are synthetic (injected by the harness, no real finger),
  it is English only, and half its sentences are Kaon's own held-out text. Kaon's tap-to-text latency is measured in the
  same process as the field, so it is not comparable with the others'. AnySoftKeyboard could not be driven.
