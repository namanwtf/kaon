# Swipe engine accuracy (synthetic benchmark)

**These numbers come from synthetic swipe traces, not from people. They overstate real-world
accuracy and must not be quoted as such.** They exist to compare engine versions and parameters.

Measured with `SwipeAccuracyBenchmarkTest` (`./gradlew :swipe:test`, report written to
`swipe/build/reports/swipe-accuracy.md`), JVM unit test on OpenJDK 21, x86-64, single thread.

## Results

3000 words, usage-weighted draw (probability proportional to 1 / frequency rank, like running text):

| engine | top-1 | top-3 | top-5 | decode median (ms) | decode p95 (ms) |
|---|---|---|---|---|---|
| neural encoder (ONNX) | 91.8% | 97.5% | 98.5% | 1.67 | 2.34 |
| geometric fallback | 64.9% | 81.2% | 85.4% | 0.79 | 0.98 |

3000 words, drawn proportionally to the raw 0..255 frequency value (dominated by the rarer half
of the list):

| engine | top-1 | top-3 | top-5 | decode median (ms) | decode p95 (ms) |
|---|---|---|---|---|---|
| neural encoder (ONNX) | 76.2% | 90.4% | 93.8% | 1.50 | 1.75 |
| geometric fallback | 62.0% | 76.1% | 79.8% | 0.76 | 1.00 |

Accuracy is deterministic (seeded); latency varies by a few tenths of a millisecond between runs.

Trie memory (primitive arrays, `SwipeLexicon.approxMemoryBytes()`):

- English test lexicon: 49,996 words, 118,405 nodes, about 2.0 MB.
- 200,000 random words (little prefix sharing, a pessimistic case): 794,269 nodes, about 13.2 MB.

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
- Decoding: `SwipeEngine.decode` with the shipped presets (neural: tunedV2, beam 100; geometric:
  sigma 0.3 key units, blank logit 3 / -3 at turns and pauses / -8 at the ends, lambda 3,
  beam 100), top-5 requested.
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
