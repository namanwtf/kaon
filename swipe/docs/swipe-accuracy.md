# Swipe engine accuracy (synthetic benchmark)

**These numbers come from synthetic swipe traces, not from people. They overstate real-world
accuracy and must not be quoted as such.** They exist to compare engine versions and parameters.

Measured with `SwipeAccuracyBenchmarkTest` (`./gradlew :swipe:test`, report written to
`swipe/build/reports/swipe-accuracy.md`), JVM unit test on OpenJDK 21, x86-64, single thread.

## Results

"Before" is the decoder as it shipped until the ranking fix (`SwipeScoringParams.tunedV2`, doubled
letters need their own frame, no shape rescoring); "after" is the engine default (see
"Ranking fix" below). Same words, same traces, same run.

3000 words, usage-weighted draw (probability proportional to 1 / frequency rank, like running text):

| engine | top-1 | top-3 | top-5 | decode median (ms) | decode p95 (ms) |
|---|---|---|---|---|---|
| neural encoder (ONNX), after | 93.2% | 98.4% | 99.0% | 1.60 | 2.26 |
| neural encoder (ONNX), before | 91.8% | 97.5% | 98.5% | 1.51 | 1.69 |
| geometric fallback, after | 71.3% | 84.8% | 86.4% | 0.85 | 1.01 |
| geometric fallback, before | 64.9% | 81.2% | 85.4% | 0.79 | 1.17 |

3000 words, drawn proportionally to the raw 0..255 frequency value (dominated by the rarer half
of the list):

| engine | top-1 | top-3 | top-5 | decode median (ms) | decode p95 (ms) |
|---|---|---|---|---|---|
| neural encoder (ONNX), after | 83.9% | 94.8% | 96.2% | 1.65 | 2.17 |
| neural encoder (ONNX), before | 76.2% | 90.4% | 93.8% | 1.57 | 2.13 |
| geometric fallback, after | 70.7% | 80.1% | 81.4% | 0.80 | 0.93 |
| geometric fallback, before | 62.0% | 76.1% | 79.8% | 0.71 | 0.82 |

Accuracy is deterministic (seeded); latency varies by a few tenths of a millisecond between runs
(the "before" rows here are the numbers this document carried before the fix, reproduced exactly).
`SwipeAccuracyBenchmarkTest` fails if "after" is more than 0.5 points below "before" in top-1, top-3
or top-5 in either table.

Latency budget: the shape rescoring adds about 0.1 ms or less per swipe (resampling the stroke once
and 12 candidates to 32 points each). Measured on the JVM, median decode 1.60 ms after vs 1.51 ms
before, p95 2.26 ms vs 1.69 ms in the table above, and 1.59 ms vs 1.60 ms (p95 2.14 vs 2.17) on
the ranking regression strokes (`SwipeRankingRegressionTest.perSwipeLatencyStaysInBudget`, which
asserts a median below 10 ms). These are desktop JVM numbers; a phone is slower and was not
measured here.

Trie memory (primitive arrays, `SwipeLexicon.approxMemoryBytes()`):

- English test lexicon: 49,996 words, 118,405 nodes, about 2.0 MB.
- 200,000 random words (little prefix sharing, a pessimistic case): 794,269 nodes, about 13.3 MB
  (the ranking fix added one bit per node, marking nodes that have a doubled-letter child).

For context only, CleverKeys' own claim for the same encoder, not measured by Kaon: 89.3% top-1
on a 2,400-swipe held-out English benchmark (CleverKeys README); its
`docs/specs/ctc-swipe-engine.md` lists 89.31 / 93.79 / 94.50 % top-1/3/5 for that benchmark with
its own lexicon. The tables above are synthetic and not comparable to it.

## Method

- Lexicon: the wordfreq-derived English test list
  (`src/test/resources/swipe/en_wordfreq_50k.tsv`, frequencies on a 0..255 scale), folded to the
  a..z layout alphabet: 49,996 words. Lowercase words only, no apostrophes.
- Test words: 3000 per table, seeded, key paths of at least 3 letters (2-letter swipes are rare).
- Layout: QWERTY with the key centres of the golden fixture (`ctc_golden.json`), letter area
  1080 x 480 px (keys 108 x 160 px).
- Trace generator (`SyntheticSwipes`): Catmull-Rom spline through the centres of the word's keys
  (repeated letters collapse to one key), Gaussian landing noise with sd 0.18 key width per key,
  corner cutting up to 25% towards the neighbours' midpoint, per-swipe speed of 6-14 key
  widths/s, a per-swipe blend of constant and minimum-jerk velocity between keys, 0-60 ms dwell
  at both ends, 60-120 Hz sampling with ±15% interval jitter, 1 px tremor.
- Decoding: `SwipeEngine.decode` with the shipped presets (neural: tunedV3 = tunedV2 with free
  doubled letters, beam 100; geometric: sigma 0.3 key units, blank logit 3 / -3 at turns and
  pauses / -8 at the ends, lambda 3, free doubled letters, beam 100), followed by shape rescoring
  of the best 12 candidates (weight 3.0), top-5 requested.
- Correct: the exact surface form is among the top-k candidates.
- Latency: wall time of one `decode` call (featurize, emissions, beam search) after a warm-up
  of 30 decodes. Phone latency will be higher.

## Limits

- The motion model is simple: real swipes have hesitation, overshoot, inconsistent speed,
  sloppy starts and ends, and personal habits. The neural encoder was trained on real swipes,
  the geometric fallback was tuned on this generator (so its numbers are optimistic in
  particular).
- The generator slows down near keys; real users do so less consistently, which matters most
  for the geometric fallback's turn/pause detection.
- One layout geometry, one language, no capitalisation or apostrophe variants in the lexicon.
- No out-of-vocabulary words, no language model context.

## Ranking fix: "hello" typed "help", "there" typed "the"

The first emulator run swiped perfect key-centre paths (the e2e test's polylines) and the neural
path returned `[help, hello, hell]` for "hello" and `[the, there, three]` for "there"; the
geometric fallback got both right. Reproduced on the JVM with the 50k list and with the app's
2000-word seed list (same ranking), on a 1080 x 480 px and a 360 px grid layout, at 0.04 to 0.64 key
widths per 8 ms.

Root causes (found by reading the encoder's greedy output and decomposing the final scores,
numbers from the perfect "hello" and "there" strokes):

1. Doubled letters cost a frame the encoder never produces. The encoder emits each visited key
   once ("hello" is read as `h e l o`, the same as in the CleverKeys golden fixture), but the
   lexicon trie stores the full spelling `h-e-l-l-o`, so "hello" needs two letter frames for "l".
   The second one is paid for at whatever probability the encoder leaves for "l" on the
   neighbouring frames: about 2.7 raw CTC nats worse than "help" (-5.4 against -2.7, back-computed
   from the final scores), plus "o" and "p" are neighbours and the l-to-o move passes between them.
   The frequency prior is not the cause: `lambda * ln(freq)` on the 0..255 scale separates "help"
   (218) from "hello" (198) by only 0.4, the same size as for the there/the pair below.
2. The length normalisation hides letters the encoder missed. For "there" the encoder reads
   `t h e` and loses the e-r-e hook at the end (one key out and back is about two of its 32
   frames): raw CTC of "the" is about -0.3 and of "there" about -8.6. The decoder divides by
   `len^0.9` (2.7 for "the", 4.3 for "there") and adds `0.25 * len`, so an 8.3 nat deficit becomes
   a 1.9 point one, less than the prior and the length bonus give back. The same happens for any
   word that extends a more frequent one.

Both are properties of how the CTC score is read, not of the frequency scaling, so the fix has two
parts instead of a retuned prior:

- Free doubled letters (`SwipeScoringParams.doubleLetterPenalty`, default 0.0 in `tunedV3` and
  `geometricV3`): entering a letter node also offers the node of a doubled letter, at no frame and
  no cost. The lexicon is unchanged ("hello" and "helo" stay different words), only the decoder
  stops charging a frame that does not exist.
- Shape rescoring (`ShapeRescoring`, `SwipeShapeRescorer`): the decoder's best 12 candidates are
  compared with the stroke by resampling both to 32 points at uniform arc length in key units and
  taking the mean point distance (capped at 3 keys); the score becomes `score - 3.0 * distance`.
  This sees the whole stroke, so the missing e-r-e hook of "the" and an end one key off cost what
  they should. It adds no timing information (that stays with the encoder).

Neither part alone is enough (tuning seeds, different from the report seeds; neural; benchmark
1200 words per draw, regression strokes on the 1080 x 480 layout, ideal = 3 speeds x 89 words,
noisy = 10 per word):

| variant | usage-weighted top-1 / top-3 | raw-frequency top-1 / top-3 | regression ideal top-1 / top-3 | regression noisy top-1 / top-3 |
|---|---|---|---|---|
| before | 91.9 / 98.3 | 75.6 / 90.8 | 74.1 / 91.9 | 79.4 / 94.2 |
| free doubled letters only | 91.4 / 97.6 | 75.7 / 91.3 | 87.0 / 96.3 | 86.9 / 97.4 |
| shape rescoring only | 93.8 / 98.8 | 83.7 / 95.4 | 78.5 / 98.9 | 82.4 / 96.6 |
| both (shipped) | 93.5 / 98.7 | 83.9 / 94.8 | 92.2 / 98.9 | 89.6 / 98.3 |

The weight, candidate pool (6 to 20), distance cap (1.5 to 5 keys) and sample count (16 to 48) are
all on a plateau (changes under 0.5 points). The geometric fallback gets the same two parts
(a larger gain on the benchmark, +6.4 top-1).

### Regression set

`SwipeRankingRegressionTest` (`RankingEval`): 89 common words, 52 with repeated letters (hello,
little, coffee, balloon, tomorrow, off, all, see, too, good, need, book, pool, ...) and 37 prefix
or one-key neighbours (the/there/then/these/they/them/three, he/her/here/hear, car/care/card/cart,
to/top/tool, hell/help/held/hero, ...). All in the 50k list. Strokes are synthetic:

- ideal: the polyline through the key centres, as the emulator test injects it, at 0.08, 0.16 and
  0.32 key widths per 8 ms (3 strokes per word);
- noisy: 10 seeded strokes per word from `SyntheticSwipes` (landing noise sd 0.18 key, half with
  corner cutting up to 25%, half with overshoot up to 35% of the corner offset, speed 6 to 14 key
  widths/s, dwell, 60 to 120 Hz jitter, 1 px tremor); different seeds from the benchmark.

Top-1 / top-3, neural engine, layout 1080 x 480 (the 360 px grid is within 1.1 points everywhere;
see `build/reports/swipe-ranking.md` after a test run):

| strokes / words | before | after |
|---|---|---|
| ideal, all words (n=267) | 74.9% / 92.9% | 93.3% / 100.0% |
| ideal, repeated letters (n=156) | 66.7% / 88.5% | 94.2% / 100.0% |
| ideal, prefix / neighbours (n=111) | 86.5% / 99.1% | 91.9% / 100.0% |
| noisy, all words (n=890) | 79.7% / 95.3% | 89.1% / 98.9% |
| noisy, repeated letters (n=520) | 76.3% / 92.9% | 90.4% / 99.6% |
| noisy, prefix / neighbours (n=370) | 84.3% / 98.6% | 87.3% / 97.8% |
| geometric fallback, ideal (n=267) | 85.4% / 100.0% | 94.4% / 100.0% |
| geometric fallback, noisy (n=890) | 74.4% / 88.9% | 80.7% / 92.5% |

Not everything is first: "too" and "off" have the same stroke as the more frequent "to" and "of"
(only the frequency can order them, so they come second), and "tree", "top", "three" and "cart"
run along a straight line over a neighbouring key or differ from a more frequent word by one key
visit; they stay in the top 3 on perfect strokes. Top-3 on noisy prefix/neighbour words is 0.8
points lower than before on this layout (97.8% against 98.6%), the only cell that went down.

## Limits of the ranking evidence

- Everything above is synthetic. No emulator or device run was possible in this environment, so the
  e2e tests for "hello" and "there" were not run against the fix; the JVM reproduction uses the
  same polylines, the real encoder and the app's word list.
- The e2e geometry (key size, row pitch) is approximated by two layouts; the engine is evaluated on
  both.
- The shape weight was tuned on synthetic strokes. Real swipes cut and overshoot differently, and
  a weight that is too high would punish sloppy but intended words; the plateau around 3.0 and the
  noisy results are the only evidence against that.

## Sentence context, the word above the finger, caps lock

### Sentence context ("Pick swiped words by the sentence", on by default)

A stroke cannot tell "were" from "we're", "its" from "it's", "of" from "off": they share their keys, so only frequency
ordered them. The keyboard now asks, once per stroke on the main thread, what the word pairs say about the next word
(`SwipeContextSource` in the app: the dictionary's followers of the word before the cursor, or its sentence starters at the
start of a sentence, plus the user's own learned pairs, the same data the bar uses between words; nothing is learned or
stored by it, and with the dictionary not yet in memory there is no context). `SwipeEngine.decode` adds the bonus to its
best 12 candidates after the shape rescoring and sorts them again (`SwipeContextPrior`):

    bonus = min(cap, weight * ln(1 + alpha / (1 - alpha) * P(w | previous) / P(w)))

the log ratio of an interpolated bigram model to the unigram the decoder already has (`P(w)` = 10^(freq/32 - 9), the
dictionary's Zipf scale). A word the tables do not list after the previous word gets nothing. Parameters: weight 1.0,
alpha 0.01, cap 1.5 natural-log points (the decoder weighs `4 * ln(freq)`, so the cap is worth a 0..255 frequency value about
1.45 times higher). They were chosen on tuning text only (`SwipeContextTuning`: the Common Voice tuning split and the typing-habits
tuning text, two noise levels, a grid over weight 0.5-4, alpha 0.01-0.5, cap 1.5-8); larger weights and caps fixed a few
more words and broke many more (weight 1, alpha 0.5, cap 8: 12 fixed, 49 broken of 2,839 words).

Held-out sentences (the bench's text, never used for tuning), each word swiped in order, the same strokes with and without:

| | en top-1 | en top-3 | Hinglish top-1 | Hinglish top-3 |
|---|---|---|---|---|
| standard noise, no context (0.1.13) | 93.1 % | 97.6 % | 86.6 % | 96.8 % |
| standard noise, with context | 93.3 % | 97.6 % | 87.9 % | 96.9 % |
| sloppy, no context (0.1.13) | 91.2 % | 97.3 % | 82.9 % | 95.6 % |
| sloppy, with context | 91.6 % | 97.3 % | 85.3 % | 95.6 % |

Fixed / broken top-1: English 15 / 3 and 25 / 2 of 5,553 words, Hinglish 9 / 0 and 17 / 1 of 678. Cost: decode CPU p95
2.08 ms with against 2.09 ms without on the same strokes (the decoder already rescored 12 candidates); building the context
0.05 ms per stroke at p95 (desktop JVM).

Evidence against a large gain on real strokes: the project the encoder comes from replayed 3,744 strokes of the FUTO
swipe-1 test split through its own context rescoring and found 0 fixed / 6 broken, and 1 fixed / 3 broken with a static
language model, at its settings. That is why the bonus is small and capped, and why it has a switch. Real strokes are not
measured here yet (docs/BENCHMARK.md, "Swipe: strokes drawn by people").

### The word above the finger ("Show the word as you swipe", on by default)

While a swipe is drawn the controller decodes the stroke so far on the swipe thread, at most every 90 ms and never two at
once, and the view draws the best word in a pill above the last point of the trail (in the key previews' colours; below the
finger when there is no room above). A word that arrives after the finger lifted, or for an earlier stroke, is dropped; the
end, a cancel, a second finger or hiding the keyboard hide it. Nothing runs between swipes and nothing is scheduled. The
finished stroke's own decode waits at most for one preview decode in flight (about 2 ms on the desktop JVM).

### Caps lock

With caps lock on, a swiped word is now typed in capitals ("HELLO"); before, only its first letter was ("Hello"). A bug
fix, so no switch.

### Checked and left alone

- Geometry: the encoder works in the frame of the letter keys, so a phone, an unfolded foldable (wider, taller), the
  one-handed keyboard (smaller, moved) and a keyboard lower on the screen give the same top 3
  (`SwipeGeometryInvarianceTest`); the split keyboard's gap is closed before the decoder sees the stroke
  (`KeyboardGeometry.toUnsplitX`). The number row is outside the letter frame.
- Apostrophes: "dont", "cant", "im" decode to "don't", "can't", "I'm" (`SwipePriorTest`).
- Words of two adjacent keys ("as", "we", "re") are shorter than the decoder's minimum path (1.2 key widths) and are typed
  as a tap; unchanged.
- Beam width, sampling and the first and last points: no change was measured to help on synthetic strokes, and without real
  strokes there is no evidence to tune them on.
