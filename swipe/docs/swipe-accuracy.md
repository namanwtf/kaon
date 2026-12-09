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

A stroke cannot tell "were" from "we're", "its" from "it's", "to" from "too": they share their keys, so only frequency
ordered them. The keyboard now asks, once per stroke on the main thread, what the word pairs say about the next word
(`SwipeContextSource` in the app: the dictionary's followers of the word before the cursor, or its sentence starters at the
start of a sentence, and the user's own learned pairs, the same data the bar uses between words). The word before the
cursor comes from the input logic's cache of the words before the cursor (no call to the app on the lift path) and is
normalised as the bar normalises it (NFC, curly apostrophes, lower case in the dictionary's locale). `SwipeEngine.decode`
adds the bonus to its best 12 candidates after the shape rescoring and sorts them again (`SwipeContextPrior`):

    bonus = min(cap, weight * ln(1 + scale * P(w | previous)))

`P(w | previous)` is the larger of the dictionary's follower probability and the user's share: the weight of the user's
pair over the weights of ALL the user's pairs after that word. A word not listed after the previous word gets nothing. The
bonus grows with `P(w | previous)` alone, never with how rare the word is, so of two followers of the same word the more
likely one always gets at least the bonus of the other: the context cannot turn a user's own habit around. (A first
version divided by the word's unigram probability, which favoured rare words: with "going to" written six times and
"going too" once, it put "too" first on 40 of 40 strokes.)

Parameters: weight 1.0, scale 30, cap 0.5 natural-log points (1.0 since "Sharper swipe matching", at the end of this
document, chosen on strokes drawn by people; the rest of this section is about 0.5) (the decoder weighs `4 * ln(freq)`, so the cap is worth a
0..255 frequency value about 1.13 times higher: the context decides near-ties only). They were chosen on tuning text only
(`SwipeContextTuning`: the Common Voice tuning split and the typing-habits tuning text, 2,839 words, two noise levels;
grid weight 0.25-4, scale 1-1000, cap 0.25-5). Without context: top-1 91.90 % and 90.00 %. The chosen setting: 92.04 %
(5 fixed / 1 broken) and 90.28 % (8 / 0). Neighbours: cap 0.25 fixed fewer (2 / 0, 4 / 0), cap 0.75 broke more (5 / 3,
8 / 3), cap 1.5 broke as many as it fixed (6 / 7, 9 / 6). Several weight and scale pairs on the same curve tie.

What this means in practice: the bonus reaches its cap at `P(w | previous)` = (e^0.5 - 1) / 30, about 2 %, so every word
that follows the previous word at least that often gets the same bonus, and only rare followers get less. The context
settles near-ties between a word that fits the sentence and one that does not; it does not say how much more likely one
follower is than another. "No reversal" holds as "never less": two likely followers tie, and the decoder's own order (shape
and frequency) decides between them.

Held-out sentences (the bench's text, never used for tuning), each word swiped in order, the same strokes with and without:

| | en top-1 | en top-3 | Hinglish top-1 | Hinglish top-3 |
|---|---|---|---|---|
| standard noise, no context (0.1.13) | 93.1 % | 97.6 % | 86.6 % | 96.8 % |
| standard noise, with context | 93.2 % | 97.6 % | 87.8 % | 96.9 % |
| sloppy, no context (0.1.13) | 91.2 % | 97.3 % | 82.9 % | 95.6 % |
| sloppy, with context | 91.4 % | 97.3 % | 85.3 % | 95.6 % |

Fixed / broken top-1: English 10 / 5 and 22 / 8 of 5,553 words, Hinglish 8 / 0 and 17 / 1 of 678.

The user's own pairs (`SwipeBench.userPairs`, 40 strokes of one path each, standard noise; how often the expected word comes
first without / with the context):

| case | without | with |
|---|---|---|
| "to" after "going", the user wrote "going to" 6 times and "going too" once | 40 | 40 |
| "of" after "one", "one of" 5 times and "one off" once | 40 | 40 |
| "too" after "going", "going too" 6 times and "going to" once | 0 | 0 |
| "off" after "turn", the dictionary's pairs alone | 0 | 0 |

The first two are the cases the first version got wrong (0 of 40 with it). The last two show the limit of a low cap: a
word much rarer than the word sharing its stroke is not lifted over it by the context; the bar offers it.

When the user replaces a swiped word from the bar, what learning the swiped word changed is put back exactly and the right
word is learned, so a wrong swipe does not teach the context (or the swipe lexicon) the wrong habit. Before the swiped word
is learned, `UserDictionary.receipt` records the state it may change: the word (weight, uses, case votes, whether it was
confirmed as one the user means, or that it was only pending or not learned), its last sighting, the pair with the previous
word (kept or pending) and that word's name context; `takeBack` restores it. So a pair seen once before stays pending (not
kept at weight 1), a weight at the cap loses nothing it did not gain, and a learned word the swipe confirmed is
unconfirmed again (it can still be taken back as a slip). Tapping the swiped word itself changes nothing. A fix, with or
without the setting; never in incognito or fields that ask for no learning.

The receipt is sealed right after the word is learned and is good for that dictionary only, once, and only while nothing
else changed it: a file read or merged in (a language whose file was not read yet when the swipe came), a word forgotten,
"Clear learned words", a correction learned or removed, an import, more typing. Then the take-back is refused and what is
there stays (a merged weight is never overwritten, a forgotten word never brought back). The keyboard also drops the
receipt when another word is committed, the field changes, the keyboard hides, an incognito field starts, or learned data
is forgotten or cleared, so it never keeps the swiped word and the word before it longer than the swipe's alternatives are
on the bar.

Deliberately not undone: words or pairs the size limits dropped while the swiped word was learned (the weakest go when a
limit is reached), the session's own boost of the word in careful mode (memory only, gone with the session), and the
personal-details store's note that the word was typed (it only learns email addresses, phone numbers and addresses).

Where it does not run: in incognito (the switch or the field's own flag), in fields that ask for no personalised learning,
and in fields without suggestions, the context is not read at all (`SwipeTypingController.contextAllowed`); the stroke is
decoded as in 0.1.13. This is stricter than the bar, which still reads the learned pairs in those fields without learning.
While the word of the previous stroke is still being decoded (back-to-back swipes), that word is not in the text yet, so
the word before the cursor is not the word this stroke follows: the stroke is decoded without context.

Cost: decode CPU p95 with and without context the same within noise on the same strokes (the decoder already rescored 12
candidates); building the context about 0.05 ms per stroke at p95 (desktop JVM).

Evidence against a large gain on real strokes: the project the encoder comes from replayed 3,744 strokes of the FUTO
swipe-1 test split through its own context rescoring and found 0 fixed / 6 broken, and 1 fixed / 3 broken with a static
language model, at its settings. That is why the bonus is small and capped, and why it has a switch. Real strokes are not
measured here yet (docs/BENCHMARK.md, "Swipe: strokes drawn by people").

### The word above the finger ("Show the word as you swipe", on by default)

While a swipe is drawn the controller decodes the stroke so far on the swipe thread, at most every 90 ms and never two at
once, and the view draws the best word in a pill above the last point of the trail (in the key previews' colours). Near the
top of the window the pill is pushed down to the top and stays above the finger; it goes below the finger only when even
then it would cover the fingertip (less than a quarter of a row above the touch point), and comes back above only with
clearly more room, so it does not flicker on the top row. A word that arrives after the finger lifted, or for an earlier
stroke, is dropped; the end, a cancel, a second finger or hiding the keyboard hide it. Nothing runs between swipes and
nothing is scheduled. Nothing is copied or allocated until the stroke is long enough to be a swipe: a key held down with
the preview on allocates nothing (a unit test measures 0 bytes).

At the lift: a preview that has not started yet is skipped; one being decoded cannot be stopped, so the stroke's own decode
waits for it. The bench replays each stroke in its own time with the controller's rule and measures that wait: 2.1 % of
English strokes and 3.1 % of Hinglish wait, by at most one decode (about 2 ms); p95 from lift to word 2.30 ms with the
preview against 2.26 ms without (desktop JVM, a busy machine).

### Caps lock

With caps lock on, a swiped word is now typed in capitals ("HELLO"); before, only its first letter was ("Hello"). A bug
fix, so no switch.

### Checked and left alone

- Geometry: the encoder works in the frame of the letter keys, so a stroke scaled and moved with that frame (the size
  of the one-handed keyboard, of an unfolded foldable, lower on the screen) gives the same top 3
  (`SwipeFrameInvarianceTest`; uniform scaling only, not the real key gaps and row heights of those layouts, which only
  a device would give); the split keyboard's gap is closed before the decoder sees the stroke
  (`KeyboardGeometry.toUnsplitX`). The number row is outside the letter frame.
- Apostrophes: "dont", "cant", "im" decode to "don't", "can't", "I'm" (`SwipePriorTest`).
- Words of two adjacent keys ("as", "we", "re") are shorter than the decoder's minimum path (1.2 key widths) and are typed
  as a tap; unchanged.
- Beam width, sampling and the first and last points: no change was measured to help on synthetic strokes, and without real
  strokes there is no evidence to tune them on.

## Sharper swipe matching (after 0.1.22)

"Sharper swipe matching" (`swipe_sharper`, Settings, Gestures and swipe; on by default) holds two changes. Off, strokes are
matched exactly as in 0.1.22: `SwipeEngine.classic` decodes with `tunedV3` / `geometricV3`, and the app gives the sentence
context `SwipeContextPrior.Params()` (cap 0.5); `SwipeSharperMatchingTest.classicIsExactlyTheMatchingOf0122` compares the two
candidate lists.

### Where swipe failed, measured first

`SwipeLab` (swipe module tests, run by hand with `KAON_SWIPE_LAB`; not part of the bench) decodes synthetic strokes of every
language and the FUTO swipe-1 strokes, and sorts each miss by what the winner did to the word. Shipped 0.1.22, neural:

- English, 10 000 words each once, standard noise: 88.9 % top-1. By length of the key path: 2 keys 82 %, 3 keys 70 %,
  4 keys 78 %, 5-6 86 %, 7-9 94 %, 10 or more 98 %; by frequency rank: the first 100 words 98 %, ranks 3 000 to 10 000 87 %.
  Misses: a key more or fewer in the middle 3.0 % of words ("three" / "the", "four" / "for", "part" / "pat"), another last key
  1.8 %, another key in the middle 1.8 %, another first key 1.4 %, a doubled letter 0.9 % ("son" read as "soon", "met" as
  "meet"), apostrophe twins 0.4 %. Sloppy strokes 87.1 %, strokes 0.25 row low 87.6 %, very sloppy (sd 0.40 key) 77.1 %.
- Hinglish, same set: 72.5 %. A doubled letter was the largest cause by far: 10.4 % of all words ("kuch" read as "kuchh",
  "kam" as "kaam", "sath" as "saath"); the stroke of both spellings is the same, and the spelling with more letters won.
- People's strokes (FUTO test split, English): 90.2 % top-1 of the swiped words (the bench counts taps as misses too:
  88.8 %); 3.2 % of the words are not in the dictionary; words with a doubled letter 83.1 %; "its" typed as "it's" 71 times.

The doubled-letter misses have one cause in the decoder. Since the ranking fix a doubled letter needs no frame of its own
(`doubleLetterPenalty` 0), so "son" and "soon" get the same CTC score from a stroke s-o-n; but the length terms of the
final score (`ctc / len^0.9 + 0.25 * len`) and of the beam's pruning still counted letters, so the doubled spelling got a
length bonus for a letter the finger never drew. "soon" (frequency 150) beat "son" (151) on a perfect stroke.

### The changes

1. **A doubled letter counts once in the length** (`SwipeScoringParams.doubledLetterLength = DoubledLength.KEY_VISITS`,
   presets `tunedV4` and `geometricV4`, the engine defaults now). The trie keeps one byte per node with its key visits
   (`SwipeLexicon.visits`), so the decoder does no extra work per frame; memory grows by one byte per node (English lexicon
   2.49 to 2.63 MB). Two spellings of one stroke are now ordered by frequency alone.
2. **The sentence context's cap is 1.0** (`SwipeContextPrior.Params.SHARPER`, was 0.5): a follower the word pairs give at
   least about 6 % gets the full bonus. Plainly: on the FUTO validation split cap 0.5 and cap 1.0 gave the same top-1
   (90.6 / 90.6 %; 1.5 gave 90.7 %). Only the score weighted by use (98.83 / 98.98 / 99.11 %) and, afterwards, the fixed /
   broken counts on the test split (66 / 10 against 47 / 5) favour 1.0; on the synthetic held-out sentences 1.0 was best for
   Hinglish. 1.0 was taken as the smaller step from 0.5 than 1.5.
   The synthetic tuning of 0.1.16 (`SwipeContextTuning`, above) had preferred 0.5, 0.75 breaking more words than it fixed; on
   people's strokes the larger cap fixes more and breaks a few more (66 / 10 against 47 / 5 on the test split), and on the
   bench's synthetic English sentences it fixes 16 and breaks 12 against 10 / 5, the same net gain.

Tuned on the validation split and synthetic strokes, reported on the test split (docs/BENCHMARK.md, "Swipe: strokes drawn by
people"): all words 88.8 to 88.9 % without the context, 89.1 to 89.3 % with it; top-3 93.7 to 93.9 %; words with a doubled
letter 83.1 to 81.8 %, the one group that lost (the old bonus had favoured them); the context fixed 66 words and broke 10
(47 / 5 with the old cap). Synthetic, standard noise: English 89.1 to 89.4 %, Hinglish 72.6 to 74.6 % (held-out words 86.1 to
89.8 %), the model-free fallback 74.8 to 77.3 %; every other language with a letter layout up or within 0.1 point on its
2 000 most frequent words (Finnish +4.0, Hindi in Latin letters +2.8, Arabic +2.4, Hebrew +1.7): the real gains are there.
English is about neutral: weighted by use 96.09 to 95.90 %, held-out words -0.1, six held-out-sentence cells across languages
-0.1 to -0.3. Decode time is the same within noise (2.19 / 2.79 ms p50 / p95 against 2.15 / 2.72 ms).
`SwipeAccuracyBenchmarkTest` now: neural 93.5 / 98.6 / 99.2 % (usage-weighted), 84.0 / 95.0 / 96.7 % (raw frequency);
geometric 79.7 % and 73.1 % top-1.

On the 50k test list "well" and "week" now come second on perfect strokes, behind "wl" and "wk": the encoder reads the short
w-to-e hop at the start weakly, and the length bonus of the doubled letter used to make up for it. Neither entry is in the
shipped dictionary, where both words stay first (`SwipeSharperMatchingTest.doubledLetterWordsStayFirstOnTheShippedDictionary`);
`SwipeRankingRegressionTest` names the two exceptions.

### Tried and left out

All measured with `SwipeLab` on the FUTO validation split (16 437 swipes) and on synthetic strokes of English and Hinglish:

- Weighting the first and last points more in the shape check (`ShapeRescoring.endWeight`, kept at 0): +1 to +2 points on
  synthetic strokes, but 89.8 % (weight 1) and 88.6 % (weight 2) on people's strokes against 90.2 %. People end a stroke
  sloppily (the last point spreads 0.55 key sideways, the first 0.29), and the synthetic model does not.
- The start point alone: no gain on people's strokes. Adding a dynamic time warping distance to the mean distance: -0.1 to
  -0.7. Shape weight 2.0: +0.2 on people's strokes, -0.8 on synthetic ones; 4 to 6: worse on both.
- Length bonus 0.5: better on synthetic strokes, -0.1 on people's. Beam 150 or 200, a candidate pool of 20 or 30, frequency
  weight 3 to 5: no gain.
- Half a letter for a doubled letter (0.25, 0.5), or key visits in the final score only: between 0.1.22 and the full change
  on every set; the full change is best for Hinglish and on people's strokes.
- Learning each person's offset from their own strokes (132 people, 8 000 swipes): no offset 89.3 %, the best fixed offset per
  person known in advance 89.4 %, learned online 89.1 to 89.4 %. Not worth a learned state.
