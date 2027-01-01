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

## Short words (after 0.1.26)

"Better short words" (`swipe_short_words`, Settings, Gestures and swipe, under "Sharper swipe matching"; on by default) makes
one change: a stroke shorter than 5 key units is checked against the keys' straight path with a shape weight of 2 instead
of 3. Off, every stroke is matched exactly as in 0.1.26: `SwipeEngine.shortWords` false rescores with `neuralShape` alone, and
`SwipeShortWordsTest.offIsExactlyTheMatchingOf0126` compares the candidate lists, scores included, with an engine that has
no short-word rescoring at all (87 words, clean and sloppy strokes, two layouts, sharper and classic matching). The two
switches are independent; both off is the matching of 0.1.22 (`SwipeSharperMatchingTest.classicIsExactlyTheMatchingOf0122`).

### Measured first

With `SwipeLab` (modes `short`, `shortdiag`, `ends`, `probe`) on the FUTO validation split (16 437 swipes) and on synthetic
strokes. By length of the key path (letters, a doubled letter once), shipped 0.1.26 with the sentence context:

- **People's short words are already the most accurate.** 2 keys 97.1 / 99.0 % top-1 / top-3, 3 keys 93.9 / 98.9 %, 4 keys
  92.0 / 96.7 %, 5-6 keys 86.4 %, 7-9 keys 86.3 %, 10 or more 83.3 %; all 90.65 / 95.01 %. The weakness of short words in
  the synthetic table above (2 keys 85 %, 3 keys 73 %, 4 keys 78 %) comes from drawing each of 10 000 words once: a rare
  short word loses to a common one with almost the same stroke. Rare short words are weak on people's strokes too (3-key
  words of frequency rank 3 000 to 9 999: 40.5 %; 1 000 to 2 999: 63.8 %), but people rarely swipe them.
- **The largest single miss is "its" read as "it's"**: 69 of 71. The two have the same stroke, "it's" is a little more
  frequent (203 against 196), and the English word pairs never offer "its" as a follower (after "of" there are seven
  followers), so neither the stroke nor the sentence can decide. A dictionary and context limit, left alone here.
- Then another last key ("has" / "had", "jam" / "jan"), another first key on two-key words that the shape check, not the
  frequency, gets wrong ("is" / "us", "on" / "in", "of" / "if": the word expected is the more frequent one and was second),
  and a key more or fewer ("four" / "for", "three" / "the").
- **People overshoot the last key**: the stroke ends a median 0.18 key past it on two-key words, 0.08 to 0.15 on longer
  ones (synthetic strokes: 0), and starts and ends spread about a third of a key. On a short stroke that is a large share of
  the path, so the mean distance to the keys' path (the shape check, `SwipeShapeRescorer`) punishes the right word's sloppy
  stroke more than on a long word.
- 1.3 % of the validation rows are shorter than the decoder's minimum of 1.2 key widths: mostly "a" (163, a tap in all but
  name) and "as" (31 of 156, median 1.08 key widths). Left alone: the keyboard view starts a stroke only after about one key
  height, so a lower minimum in the decoder would not reach them.

### The change

`ShapeRescoring.withBetterShortWords()`: a stroke shorter than `SHORT_STROKE` = 5 key units (x in key widths, y in row
pitches, the units of the shape check) is rescored with `SHORT_WEIGHT` = 2.0 instead of `weight` 3.0, so on a short stroke
the encoder and the word's frequency say a little more. Most two-key words and the shorter three-key ones fall under it. The
stroke's length is the one the shape check's resampling measures anyway: no extra work per decode. Only the decoding with the
encoder's model changes; the model-free fallback is as before.

Chosen on the validation split (people's strokes) and the synthetic sets of `SwipeLab` (same strokes for every variant):

| shape weight below the limit | people: all | 2 keys | 3 keys | fixed / broken | English 10k | English, 2 keys | Hinglish 10k |
|---|---|---|---|---|---|---|---|
| 0.1.26 (3 everywhere) | 90.65 % | 97.11 % | 93.92 % | - | 89.36 % | 85.34 % | 74.34 % |
| 1.5 below 4 units | 90.69 % | 97.28 % | 93.95 % | 6 / 0 | 89.15 % | 79.06 % | 74.23 % |
| 1.5 below 5 units | 90.73 % | 97.45 % | 94.00 % | 13 / 0 | 89.07 % | 77.49 % | 74.18 % |
| **2.0 below 5 units** | **90.70 %** | **97.35 %** | **93.98 %** | **9 / 0** | **89.24 %** | **81.15 %** | **74.25 %** |
| 2.5 below 5 units | 90.67 % | 97.21 % | 93.95 % | 4 / 0 | 89.29 % | 83.25 % | 74.29 % |
| 1.5 below 6 units | 90.72 % | 97.49 % | 93.98 % | 15 / 4 | 88.97 % | 75.92 % | 74.05 % |

1.5 fixed four more of the 16 437 swipes than 2.0, within noise, but on clean strokes of the shipped dictionary it read
"us" as "is" and "st" as "at", and it cost the synthetic sets twice as much. At 2.0 each of the 400 most frequent English
words of two to four letters still comes first on a clean stroke, as with the switch off
(`SwipeShortWordsTest.commonShortWordsStayFirstOnCleanStrokes`). Longer words are not touched: a stroke of 5 key units or more
is rescored exactly as before.

**Reported on the test split** (`RealTraceBench`, 16 719 swipes, phone letter area, by word length in letters; a word typed as
a tap counts as a miss):

| set | 0.1.26 | now |
|---|---|---|
| all, no context | 88.9 / 93.8 % | 89.0 / 93.8 % |
| all, with context | 89.3 / 93.9 % | 89.4 / 93.9 % |
| 1-2 letters (3 152), no context / with context | 87.9 / 88.9 % | 88.5 / 89.3 % |
| 3 letters (3 787), with context | 94.8 / 99.0 % | 94.8 / 99.0 % |
| 4 letters (2 302), with context | 91.1 / 96.8 % | 91.1 / 96.8 % |
| 5-7 letters (4 749), with context | 85.9 / 92.3 % | 85.9 / 92.3 % |
| 8 letters or more (2 729), with context | 86.4 / 90.8 % | 86.4 / 90.8 % |
| right now and wrong in 0.1.26 / the reverse, no context | | 21 / 3 |
| decode CPU p50 / p95 | 1.57 / 2.09 ms | 1.55 / 2.08 ms |

The gain is on two-letter words; three- and four-letter words neither gain nor lose. (Before the clean-stroke check above, a
first candidate, weight 1.5 below 5 units and an ideal path extended 0.1 key past its last key, was run once on the test
split: 2 letters +0.6 point, 3 and 4 letters -0.03 and -0.04, 23 fixed / 8 broken. It was not taken for the reasons above;
the test split was not used to choose between the two.)

**Synthetic strokes lose a little** (`SwipeLab`, same strokes; Kaon Bench in docs/BENCHMARK.md): English 10 000 words,
standard noise, 89.36 to 89.24 % (2 keys 85.3 to 81.2 %, 3 keys 72.8 to 72.0 %, 4 keys unchanged), sloppy 87.48 to 87.42 %,
held-out words 93.77 to 93.73 %; Hinglish 74.34 to 74.25 %, sloppy 72.19 to 72.09 %, held-out words unchanged (91.74 %). The
words lost are rare short words drawn once each: with the shape check weighing less, a more frequent neighbour wins, and a
synthetic stroke neither overshoots nor rounds off, so it gains nothing back. People's strokes decide here.

### Tried and left out

All on the validation split and the synthetic sets above; none was better on people's short words by more than the change
shipped, and most lost on synthetic strokes:

- **Frequency weight by stroke or word length** (more frequency below 2.5 to 5 key units: +0.03 at most; more frequency for
  candidates of two or three key visits: 3- and 4-key words collapse, to 20 % and 24 % at +2.0), **less frequency** below 3.5
  to 7 units (worse), a **linear frequency term** instead of or beside the logarithm (`ln f` weight 2 plus 0.01 per frequency
  step: +0.10 overall on people's strokes and up on synthetic ones, but 2 and 4 keys down 0.1; linear alone loses up to 0.8
  on two-key words).
- **A heavier shape weight** on short strokes (4 or 5: -0.2 to -0.7 on two-key words); **the CTC score weighed more** on
  short strokes (x1.25, x1.5: worse).
- Two alternatives tie with the change on people's strokes: **a larger context cap below 5 units** (1.5 to 3: 90.70 %, 9
  fixed / 1 broken) and **the CTC score weighed 0.8 below 5 units** (90.70 %, 11 / 2). They cost the synthetic sets less
  (English 10k 89.36 and 89.30 %), but the context cap acts only where the sentence is known and the pairs know the word,
  and isolated synthetic words cannot show what it costs; the CTC weight needs a second final score in the decoder. The
  lighter shape weight broke nothing on the validation split, kept the best top-3 and is one number in the existing check.
- **The length exponent and length bonus** (`gamma` 0.7 to 1.3, `beta` 0 to 0.5, for every stroke or only short ones):
  nothing on short words. `gamma` 0.7 and 0.8 for every stroke help people's long words (+0.36 and +0.23 points overall,
  words of 10 keys or more +1.1), but Hinglish synthetic loses 0.3 to 1.0 point; out of scope here (see "Long words (after
  0.1.27)" below).
- **A penalty for a stroke much shorter or longer than the word's path** (0.5 to 2 times the log of the ratio): -0.2 to -0.6
  on two-key words. **A candidate pool of 6, 20 or 30**: no change. **More weight on the first and last points of short
  strokes**: -0.3 to -1.0 on two-key words (people end sloppily, as above).
- **An ideal path extended past its last key** (0.1 to 0.45 key, the overshoot measured above): for every stroke 0.2 gives
  +0.10 on people's strokes (3-key words +0.27, 2-key words -0.10) but -0.2 to -0.5 on synthetic sets; on short strokes only it
  adds nothing to the lighter shape weight (14 fixed / 0 broken against 13 / 0 at weight 1.5). Left out for simplicity.
- **Taps and very short strokes**, **"its" / "it's"**: see above; neither is a matching problem.

## Long words (after 0.1.27)

"Better long words" (`swipe_long_words`, Settings, Gestures and swipe, under "Better short words"; on by default) makes one
change: when the word the decoder's plain final score puts first visits 7 keys or more (a doubled letter once), the encoder's
part of every candidate's final score (`ctc / len^gamma`) counts 1.5 times as much against the length bonus and the word's
frequency (`LongWords`, the `longWords` argument of `SwipeBeamDecoder.decode`). The beam and its pruning, the shape check, the
context and every stroke whose best word is shorter are as before, and so are the model-free fallback and the matching of
0.1.22. The best word's length is found in one more pass over the final beam: no measurable time. Off, every stroke is
matched exactly as in 0.1.27: `SwipeLongWordsTest.offIsExactlyTheMatchingOf0127` compares the candidate lists, scores
included, with an engine that has no long-word weight at all (41 words of 2 to 12 letters, clean and sloppy strokes, two
layouts, sharper and classic matching, short words on and off). The three switches are independent; all off is the matching
of 0.1.22.

### Why a lower length exponent helps people and costs Hinglish

While choosing "Better short words", `gamma` 0.7 (the exponent of `len` in `ctc / len^gamma`) helped people's long words
(+0.36 point overall on the test split) and cost the synthetic Hinglish sets 0.3 to 1.0 point. Measured again with
`SwipeLab` (modes `long`, `longlangs`) on the FUTO validation split (16 437 swipes) and on synthetic strokes, by length of the
key path, with the context where the set has it:

- **A lower `gamma` does two things.** (a) Across candidates of different length, a shorter one gains on a longer one. (b) On
  a long stroke the encoder's score, which grows with the word, weighs more against the frequency, the shape check and the
  context. Taken apart (variants that keep one effect and cancel the other): **(b) carries all of people's gain** (validation
  90.70 to 91.11 %, 97 swipes fixed / 31 broken, against 91.08 % for `gamma` 0.7 itself); **(a) alone loses everywhere**
  (people 90.67 %, English 10k 89.24 to 88.94 %, Hinglish 10k 74.25 to 73.92 %). The fixes on people's strokes are mostly
  inflections the frequency got wrong: "complaint" / "complaints", "businessmen" / "businessman", "concludes" / "concluded",
  "player" / "players".
- **Hinglish still loses with (b) alone** (74.25 to 73.87 %, sloppy 72.09 to 71.63 %, held-out words 91.74 to 91.45 %; weighted
  by how often each word is used, 88.74 to 87.65 % and 85.28 to 83.66 %). What it breaks is mostly a word read as a neighbour
  with fewer key visits (of the 162 swipes `gamma` 0.7 broke, 77 went to a word one visit shorter, 32 two, 13 three or more:
  "karte" / "kare", "kahte" / "kahe", "dekhte" / "dekhe", "kripya" / "kripa", "kabhi" / "kavi") or as an English word
  ("evam" / "exam", "pratyek" / "patel", "pustak" / "postal"). Hinglish has many such pairs a key apart among its common
  words, and the frequency used to settle them.
- **It is not a Hinglish or a non-English effect.** (b) on the synthetic strokes of every letter layout of the bench (1 000
  most frequent words and held-out sentences, `longlangs`) loses 0.1 to 3.3 points on the common words of every language,
  English included (-0.7 on its 1 000 most frequent words, although +0.24 on its 10 000), and Hinglish is among the smaller
  losses (-0.8). Synthetic strokes are drawn through the key centres, so the shape check and the frequency are more reliable
  on them than on people's strokes, and anything that moves weight to the encoder costs them. A setting per language family
  would have no ground: the only evidence for the change is English people's strokes, and the synthetic evidence against it
  is the same for every language.
- **Gating by the stroke's drawn length is the wrong gate.** `gamma` 0.7 only from a stroke of 8 key units keeps the people's
  gain (91.09 %) and the Hinglish loss (73.34 %). A milder dose from 10 key units (CTC x 1.15) looked neutral on the Hinglish
  10k words counted once each (74.21 %), but weighted by use it cost 0.7 and 1.2 points (88.08 %, 84.10 %; Kaon Bench 88.00 to
  86.97 %): on QWERTY some of the most common Hinglish words are short words whose keys lie far apart, so their strokes are
  long ("gaye" read as "gate", "karte" as "kare", "apne" as "some", "hoga" as "jobs").
- **The word's key visits are the right gate.** The length that matters is the word's, as the decoder reads it: the best
  candidate's key visits. Short words never reach 7 visits however far apart their keys are, and people's gains are in the
  words of 7 keys and more.

### The change

Chosen on the validation split by one rule: the largest gain on people's strokes whose Hinglish synthetic sets (10 000
words, standard and sloppy noise, counted once each and weighted by use) lose no more than 0.1 point and whose held-out
Hinglish words do not lose. Same strokes for every variant; top-1 with the context where the set has it; "fixed / broken"
against 0.1.27 on people's strokes; "weighted" is Hinglish 10k standard / sloppy weighted by use (10^(frequency/32), as Kaon
Bench weighs them):

| variant | people: all | 5-6 keys | 7-9 keys | 10+ keys | fixed / broken | English 10k | sloppy | Hinglish 10k | sloppy | held-out | weighted |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 0.1.27 | 90.70 % | 86.44 % | 86.32 % | 83.30 % | - | 89.24 % | 87.42 % | 74.25 % | 72.09 % | 91.74 % | 88.74 / 85.28 % |
| `gamma` 0.7 | 91.08 % | 87.01 % | 87.23 % | 84.42 % | 96 / 34 | 89.03 % | 87.68 % | 73.30 % | 71.19 % | 91.00 % | - |
| (b) alone (CTC x top candidate's visits^0.2) | 91.11 % | 87.04 % | 87.33 % | 84.53 % | 97 / 31 | 89.48 % | 87.89 % | 73.87 % | 71.63 % | 91.45 % | 87.65 / 83.66 % |
| CTC x 1.15 from a stroke of 10 key units | 90.86 % | 86.71 % | 86.66 % | 83.52 % | 33 / 8 | 89.34 % | 87.60 % | 74.21 % | 72.01 % | 91.89 % | 88.08 / 84.10 % |
| CTC x 1.3, best word 6 visits or more | 90.93 % | 86.68 % | 86.98 % | 84.19 % | 41 / 4 | 89.37 % | 87.67 % | 74.14 % | 72.06 % | 91.74 % | 88.65 / 85.23 % |
| CTC x 1.25, 6 visits or more | 90.90 % | 86.59 % | 86.95 % | 84.19 % | 37 / 4 | 89.34 % | 87.67 % | 74.21 % | 72.08 % | 91.74 % | 88.72 / 85.23 % |
| CTC x 1.7, 7 visits or more | 90.97 % | 86.47 % | 87.30 % | 84.64 % | 51 / 7 | 89.38 % | 87.73 % | 74.11 % | 72.02 % | 91.74 % | 88.68 / 85.27 % |
| **CTC x 1.5, 7 visits or more** | **90.94 %** | **86.44 %** | **87.17 %** | **84.64 %** | **43 / 4** | **89.42 %** | **87.63 %** | **74.18 %** | **72.03 %** | **91.74 %** | **88.71 / 85.27 %** |
| CTC x 1.3, 7 visits or more | 90.87 % | 86.44 % | 86.89 % | 84.30 % | 27 / 0 | 89.35 % | 87.56 % | 74.20 % | 72.08 % | 91.74 % | 88.73 / 85.28 % |
| CTC x 1.7, 8 visits or more | 90.91 % | 86.47 % | 86.98 % | 84.64 % | 37 / 3 | 89.36 % | 87.67 % | 74.23 % | 72.05 % | 91.74 % | 88.73 / 85.28 % |

Words of 5 or 6 keys change only where the decoder's best word was a longer one. English held-out words: 93.73 to 93.80 %.

**Reported on the test split** (`RealTraceBench`, 16 719 swipes, phone letter area, by word length in letters):

| set | 0.1.27 | now |
|---|---|---|
| all, no context | 89.0 / 93.8 % | 89.3 / 93.9 % |
| all, with context | 89.4 / 93.9 % | 89.6 / 94.0 % |
| 1-2 letters (3 152), with context | 89.3 / 90.9 % | 89.3 / 90.9 % |
| 3 letters (3 787), with context | 94.8 / 99.0 % | 94.8 / 99.0 % |
| 4 letters (2 302), with context | 91.1 / 96.8 % | 91.1 / 96.8 % |
| 5-7 letters (4 749), with context | 85.9 / 92.3 % | 86.2 / 92.4 % |
| 8 letters or more (2 729), with context | 86.4 / 90.8 % | 87.2 / 91.1 % |
| words with a doubled letter (1 483), no context | 81.7 / 90.4 % | 82.2 / 90.5 % |
| right now and wrong in 0.1.27 / the reverse, no context | | 43 / 7 |
| decode CPU p50 / p95 | 1.62 / 1.99 ms | 1.61 / 1.98 ms |

By key path (`SwipeLab`, the same split): all 90.79 to 91.01 %, 7-9 keys 86.70 to 87.16 %, 10 keys or more 83.17 to 85.03 %,
shorter paths unchanged but for 5-6 keys 86.28 to 86.40 %; 43 fixed / 7 broken. The full (b) gave 91.15 % (92 / 33) on the
same split: the change keeps most of it, without its cost.

**Synthetic strokes** (`SwipeLab`, same strokes): above. Every layout, 1 000 most frequent words / held-out sentences standard /
sloppy (`longlangs`): Hinglish 0.0 / 0.0 / 0.0, English 0.0 / +0.1 / +0.1, the other letter layouts -0.7 to +0.1 on their common
words (Lithuanian -0.7; French, Indonesian, Polish, Romanian, Turkish -0.3; most 0.0 or -0.1) and -0.3 to +0.7 on their
sentences, mostly up. Kaon Bench (docs/BENCHMARK.md): English 10k 89.30 to 89.52 % (sloppy 87.25 to
87.48 %), held-out words 93.17 to 93.32 %; Hinglish 10k 74.50 to 74.46 % (sloppy 72.55 to 72.49 %), weighted by use 88.00 to
87.99 % (87.58 to 87.56 %), held-out words unchanged, held-out sentences up to +0.15; the other layouts' 2 000 words -0.4 to
+0.1 (Finnish -0.4, Italian and Portuguese -0.35), their sentences -0.4 to +0.5, mostly up; the 0.1.22 brackets unchanged
to the last digit.

### Tried and left out

All on the validation split and the synthetic sets above:

- **`gamma` 0.6, 0.7, 0.8 for every stroke**, or only from a stroke of 6, 8, 10 or 12 key units: people +0.2 to +0.4, Hinglish
  -0.2 to -1.7 (sloppy -0.3 to -1.5).
- **The exponent by the candidate's own key visits** (0.9 up to 4 to 7 visits, 0.7 or 0.8 beyond; Kaon already counts key
  visits, not letters, since 0.1.22): +0.13 at most on people's strokes. Weighing every candidate by the best word's length,
  as shipped, keeps the comparison between candidates fair.
- **The (b) weight by the top candidate's key visits** (^0.1, ^0.2) on the CTC score alone, on the CTC score and the frequency,
  on the CTC score and the shape check: with the shape check weighed up as well, people's strokes gain nothing (90.71 %) while
  the synthetic sets gain (English 10k 90.04 %); weighing the frequency up with it loses on people's strokes (90.80 %).
- **The CTC weight by the stroke's drawn length** (x 1.1 to 1.5 from 6 to 12 key units, (stroke / 6 or 8)^0.1 to ^0.2): see
  above; it reaches common short Hinglish words.
- **Less frequency** (`lambda` 3.0 or 3.5 instead of 4, for every stroke or from 8 units): neutral on people's strokes (52 / 54)
  but +0.7 to +1.0 on synthetic sets, whose words are drawn once each whatever their frequency: a bias of the synthetic
  sets, not taken. **The length bonus** (`beta` 0 to 0.6): nothing.
- **Stronger doses** (x 1.7 or 2.0 from 7 visits, x 1.3 from 5 or 6 visits): at most +0.04 more on people's strokes, while
  Hinglish 10k loses 0.1 to 0.3 point. They are the next step if strokes drawn by Hinglish typists ever show that the synthetic sets
  are too pessimistic.

## "its" or "it's" by the sentence (after 0.1.28)

The largest single miss on people's strokes was "its" read as "it's" (69 of 71 on the test split, "Short words" above): the
two share their keys, "it's" is a little more frequent (203 against 196), and the English word pairs, built from text split
at apostrophes, never list either after a word that could tell them apart. "Pick its or it's by the sentence"
(`its_by_sentence`, Settings, Typing, under "Also for swiped words"; on by default) puts "its" first, with "it's" next on the
bar, when the decoder's best word is "it's", "its" is among its words, and the word right before the swipe (only a space
between them; not after a comma or a full stop) takes a noun after it and never a new sentence part
(`ApostropheTwins` in the prediction module, asked from `InputLogic.onSwipeWords` through `SuggestionProvider.swipeTwins`):

- never after a conjunction or a word that starts a sentence part (and, but, so, or, because, cuz, if, when, where, how,
  what, who, whether, unless, though, while, once, until, then, that...), a pronoun, or a chat word that stands on its own
  (no, ok, yes, yeah, hey, wow, omg, lol, please, also, just, still, damn, tho, oh, well, now, actually, really...): "No
  it's not", "ok it's fine". The word pairs are not asked for these: they come from web text, which often writes "its" for
  "it's";
- never after a preposition that also ends a phrasal verb, as chat without commas has "it's" after it (on, in, at, by,
  about, over, through, inside, outside, up, down, off, out, around, along, near, behind, across, under...): "come on it's
  fine", "hold on it's", "come in it's cold", "it's over it's done". So "in its" and "on its" are left as in 0.1.28;
- a preposition from a fixed list (of, for, with, from, into, onto, upon, within, without, during, against, among, between,
  despite, toward(s), via, throughout, unlike, per, regarding, including, to), without the ones that also join a sentence
  part (like, as, after, before, since, until, than, but, so: "like it's nothing", "before it's late");
- a word whose followers in the dictionary's word pairs are determiners (the, a, an, my, your, his, her, their, our, this,
  its) for at least a fifth of what follows it, and include none of I, we, he, she, they, you, it, that, if, what, how, is,
  was, are, were, will, would, can, has, have: it takes a noun phrase, not a clause, and is not a subject itself ("changed",
  "opened", "received", "has"; not "think", "said", "know", "sure", "like", nor "fact" of "in fact it's" or "course" of "of
  course it's"). An adverb in -ly never counts ("suddenly it's"), nor the adverbs, adjectives and times the pairs show
  before a noun but that end a sentence part as often ("so far it's good", "given it's late", "overall it's fine", "on
  friday it's").

Among the 3000 most common English words the rule fires after 92, pinned in
`ApostropheTwinsTest.theWordsTheRuleFiresAfterAmongTheMostCommon` and reviewed by hand: the prepositions above and verbs that
take an object ("has", "had", "become", "include", "received", "changed", "opened", "reached", "joined"...). The review took
out the words that also end a sentence part in chat ("I quit it's too hard", "let's celebrate it's my birthday", "we lost
it's over", "after the match it's", "no pain no gain it's", "I'm eating it's good").

At the start of a sentence nothing changes ("Its name" and "It's raining" both start one, and the word that would tell is not
swiped yet); the keyboard has no safe way to change a word already put in once the next one comes, so none was added. The
user's own word pairs win where they clearly hold "it's" after the word before: at least twice the weight of "its" there and
at least 4 (twice the 2 uses after which a pair is learned at all), so the few "of it's" pairs 0.1.28 may have taught by
putting "it's" in do not switch the rule off. English layouts only (an English layout with Hinglish mixed in included);
Hinglish, other layouts and "Hindi (Latin to Devanagari)" are untouched. The typed path reads the same word before as the
swipe (none after a comma: "Come on, its"), and leaves a word typed with an apostrophe ("it'") alone. Off, the keyboard is
exactly 0.1.28: `ItsOffGoldenTest` compares the text, the bar (with the word a space puts in) and what is learned, after each
of 1791 steps of typed and swiped sentences (several languages at once and careful auto-correct included), with what the
code of tag v0.1.28 gave for the same steps. The rule costs one look-up of the word before's pairs, only for a swipe whose
best word is "it's": decode time unchanged (p95 1.89 against 1.90 ms on the test split).

Chosen on the validation split and on hand-made and chat sentences
(`prediction/src/test/resources/bench/its_context_en.txt`: 60 sentences, 24 "its" and 36 "it's", written before the rule,
and the chat phrases of the tests). Variants, as the "its" picked and the "it's" turned into "its":

| rule | validation, "its" mid-sentence (46) | hand-made "its" (24) | hand-made "it's" broken (36) | chat phrases ("come on it's", "No it's") |
|---|---|---|---|---|
| prepositions with on, in, at, by, about, over..., pairs listing "its", determiner followers (first version, not released) | 34 | 19 | 0 | broken |
| **without the particles, the closed words and chat words, determiners a fifth of the followers, reviewed by hand (shipped)** | **20** | **10** | **0** | **kept** |

Measured with `RealTraceBench` (the "now" column against 0.1.28, the bundled model, with the sentence context, phone letter
area); every swipe the rule changed is listed by the bench with its sentence:

| split | swipes | top-1 with context, 0.1.28 / now | fixed / broken | 3-letter words with context |
|---|---|---|---|---|
| validation (tuning) | 16 653 | 89.8 / 89.9 % | 20 / 0 | 94.0 to 94.5 % |
| test (reported) | 16 719 | 89.6 / 89.7 % | 18 / 0 | 94.8 to 95.3 % |

The data set takes the apostrophes out of its sentences, so its "its" are mostly the possessive (a few are "it's": "Its a
terrible idea", "but its too late"), and it has no "it's" to break. The hand-made sentences and chat phrases are where a
broken "it's" would show: none. What is left: 24 of the test split's "its" start a sentence, and others follow "in", "on" or
"near" (left alone for chat), a word without pairs ("decapitates", "outgrown") or a conjunction ("and its", "but its").

The other twins a stroke cannot tell apart ("were" / "we're", "well" / "we'll", "ill" / "I'll", "hell" / "he'll", "shell" /
"she'll", "id" / "I'd", "wed" / "we'd") were not added then: people's strokes hold one or two of each, with the apostrophes
taken out, and the repository's text a handful, so no gain could be measured there. They came after 0.1.30, measured on
hand-written sentences instead (next section); "wed" / "we'd" is still left alone.

## Pairs by the sentence (after 0.1.30)

"Fix it's/its-like pairs by the sentence" (`pairs_by_sentence`, Settings, Typing, under "Pick its or it's by the sentence"; on
by default) does for were/we're, well/we'll, ill/I'll, hell/he'll, shell/she'll, id/I'd and lose/loose (one key for the
doubled letter, so a stroke cannot tell them apart either) what the rule above does for its/it's: where the decoder's best
word is one of a pair, the other is among its words and the word right before asks for the other (`ContextPairs`, prediction
module, word lists in docs/AUTOCORRECT.md, "Pairs by the sentence"), the other goes first, with the decoder's word next on the
bar (`InputLogic.onSwipeWords` through `SuggestionProvider.swipePairs`, after the "its" rule). Never after a comma, at the start
of a sentence, after an interjection of chat ("ok", "lol", "oh", "hey") or in a language other than English. then/than and
affect/effect are for typed words only: their strokes differ.

After 0.1.33, "Also das/dass, a/à and the like" (`pairs_de_fr`, under it, on by default) does the same on German and French
layouts for das/dass, den/denn (the doubled letter) and la/là (the accent) by their own lists ("für das", "für den", "dans
la"; docs/AUTOCORRECT.md, "German and French"), never after a word joined to the one before by a hyphen ("dit-il"). The
other German and French pairs are for typed words only: wen/wenn, as chat writes "für wenn du Zeit hast" and "Frag dich
selbst wen", and quelle/qu'elle, ma/m'a and ta/t'a, whose elided word the French dictionary does not have. On synthetic
strokes of Common Voice and treebank sentences (`PairsDeFrSwipeBench`, de_qwertz and fr_azerty, bundled model, with the
context) it changes nothing on either half (none fixed, none broken): the context already puts the article first after a
preposition. The 24 tune and 6 test swipes it fixed before the review were all "für wen" and "gegen wen".

People's strokes cannot show the gain: the FUTO sentences have their apostrophes taken out and almost no "we're" or "loose"
(`RealTraceBench`, "now" against 0.1.30, phone letter area, bundled model, with the context; measured before the review below):

| split | swipes | top-1 with context, 0.1.30 / now | changed | decode p95 |
|---|---|---|---|---|
| validation (tuning) | 16 653 | 89.9 / 89.9 % | 1, wrong either way ("member I'd" to "member id", meant "of") | 2.70 / 2.70 ms |
| test (reported) | 16 719 | 89.7 / 89.7 % | 0 | 2.39 / 2.40 ms |

So the gain is measured on synthetic strokes (`PairsSwipeBench`: every pair word of the sentences swiped at two noise levels,
five draws each, after the sentence before it; the bundled model, the sentence context and the "its" rule as shipped, with the
pairs rule off and on) of the evaluation sentences written before the lists (`prediction/src/test/resources/bench/
context_pairs_en.txt`) and of the repository's English corpora:

| set | swipes of pair words | top-1, 0.1.30 / now | fixed / broken |
|---|---|---|---|
| hand-written, tune | 1 160 | 54.1 / 64.9 % | 125 / 0 |
| hand-written, test | 1 150 | 58.3 / 70.6 % | 141 / 0 |
| right sentences added after the reviews | 410 | 65.9 / 64.9 % | 16 / 20 |
| repository corpora | 2 680 | 87.5 / 87.5 % | 0 / 0 |

The fixed swipes are "I think we're", "maybe we'll", "I hope he'll", "is loose" and the like. Before the review the rule also
asked for well, ill, hell, shell and id plain ("was ill", "your id": 71.5 %, 76.5 % and 88.6 %), and so turned right
contractions into words ("tell her I'll call" to "ill"); now those five only go from the word to the contraction. The broken
swipes of the review set are "do you think hell exists" and "a lose-lose situation", where only the word after tells (the
spell checker, which sees it, leaves both alone). The FUTO change above ("member id") was such a plain word: it cannot happen
now (not re-run). A swipe put in by the rule is remembered as a fix: swapped back on the strip, the word is not learned and
the swap is remembered as an undone fix, so that word is not replaced again; with *Mix languages* the rule acts only where
English is the likeliest language of the sentence. Off, the
keyboard is exactly 0.1.30: `PairsOffGoldenTest` compares the text, the bar and what is learned after each of 2116 steps of
typed and swiped sentences (careful auto-correct, the "its" rule off, several languages at once included) with what the code
of tag v0.1.30 gave.

## Where swipe still loses (after 0.1.33)

Measured by `SwipeFailureLab` (swipe module tests, run by hand: `KAON_SWIPE_FAIL=report`), which decodes every stroke once
with the encoder and reruns the beam, the shape check, the context and the pairs on the same emissions for each variant, and
sorts every swipe into categories: word length, doubled letter, repeated key, a path over other keys, a start or end on an
edge key, apostrophe, capitalised, not in the dictionary, a sloppy start or end (more than half a key from the key), fast
strokes and a loop drawn for a doubled letter. "v0.1.33" in the lab is checked against `SwipeEngine.decode` on 300 strokes.

**A more human-like generator.** `HumanSwipes` (tests) draws strokes the way people's FUTO swipe-1 strokes look; the old
`SyntheticSwipes` is kept as it was, so earlier numbers stay comparable. Per stroke: a hand offset (0.12 key, 0.08 row lower),
a start and an end off the key (sd 0.27 / 0.28 key, an overshoot of 0.18 ± 0.12 key past the last key), corners cut through
the middle keys (sd 0.20 key) and smoothed along the path, segment times of 15 ms plus the distance at about 15 keys a second
(a quarter of the strokes 1.8 times faster) with a minimum-jerk speed profile, a dwell at the corners, 60 to 120 Hz sampling, a
quarter of doubled letters drawn as a small loop and 2 % of points dropped. Calibrated against the FUTO validation strokes
(`KAON_SWIPE_FAIL=calib`):

| strokes | start dx sd (keys) | start dy sd (rows) | end past the last key, median | end across sd | ms per key p25 / p50 / p75 | drawn / ideal length |
|---|---|---|---|---|---|---|
| `SyntheticSwipes`, standard | 0.18 | 0.12 | -0.01 | 0.14 | 240 / 298 / 375 | 0.93 |
| `SyntheticSwipes`, sloppy | 0.30 | 0.20 | -0.01 | 0.24 | 285 / 359 / 461 | 1.11 |
| `HumanSwipes` | 0.30 | 0.20 | 0.16 | 0.27 | 127 / 181 / 246 | 0.96 |
| people (FUTO validation) | 0.29 | 0.16 | 0.16 | 0.31 | 136 / 177 / 237 | 1.06 |

**Top-1 / top-3 of 0.1.33**, every set (English unless named; bundled model, sentence context where the set has sentences):

| set | swipes | all | 1-2 letters | 3 letters | doubled letter | sloppy start/end | apostrophe | capitalised | fast |
|---|---|---|---|---|---|---|---|---|---|
| synthetic, standard | 10 000 | 88.9 / 97.6 | 74.4 / 92.5 | 71.5 / 94.5 | 85.8 / 97.1 | 79.1 / 97.0 | 63.2 / 98.3 | 93.2 / 98.4 | - |
| synthetic, sloppy | 10 000 | 88.1 / 97.6 | 71.9 / 93.0 | 65.8 / 91.1 | 85.1 / 96.9 | 84.6 / 96.7 | 59.0 / 96.6 | 91.8 / 97.9 | - |
| human-like | 10 000 | 87.8 / 97.3 | 63.8 / 90.5 | 66.4 / 90.9 | 84.8 / 97.1 | 85.2 / 96.0 | 58.1 / 96.6 | 92.2 / 98.2 | 60.7 / 84.3 |
| sentences, synthetic | 5 553 | 93.6 / 97.7 | 96.5 / 97.0 | 95.7 / 99.7 | 85.6 / 96.1 | 90.4 / 95.6 | 78.0 / 94.5 | 91.1 / 94.0 | - |
| sentences, human-like | 5 553 | 91.6 / 97.3 | 92.9 / 96.4 | 93.9 / 99.0 | 84.6 / 95.9 | 89.1 / 96.5 | 70.3 / 96.7 | 87.2 / 93.7 | 69.0 / 77.9 |
| words of the pairs sentences | 2 810 | 65.8 / 96.8 | 24.3 / 86.4 | 69.8 / 100 | 69.2 / 98.0 | 57.2 / 90.7 | 50.6 / 96.2 | 64.7 / 97.5 | 52.7 / 92.3 |
| Hinglish, human-like | 2 000 | 79.6 / 94.8 | 73.5 / 89.7 | 67.9 / 92.5 | 57.2 / 93.1 | 76.8 / 93.5 | - | - | 47.6 / 76.2 |
| Hinglish-English messages | 1 376 | 86.6 / 95.6 | 83.1 / 94.7 | 87.8 / 98.1 | 81.2 / 95.6 | 81.6 / 95.0 | - | - | 75.9 / 86.2 |
| English-Spanish messages | 753 | 72.1 / 78.5 | 89.2 / 96.4 | 79.8 / 89.6 | 70.3 / 81.1 | 67.5 / 77.4 | - | - | 61.9 / 66.7 |
| people, FUTO validation | 16 653 | 89.9 / 93.8 | 90.6 / 92.2 | 94.5 / 98.9 | 82.7 / 88.9 | 88.1 / 94.1 | - | 79.5 / 84.8 | 34.3 / 34.3 |
| people, FUTO test | 16 719 | 89.7 / 94.0 | 89.3 / 90.9 | 95.3 / 99.0 | 82.2 / 90.5 | 88.0 / 94.5 | - | 79.7 / 85.0 | 69.0 / 71.4 |

("fast": under 55 ms a key; FUTO's "capitalised" includes names that are not in the dictionary.) The decode after the encoder
takes 0.54 to 0.72 ms at the median and 0.73 to 0.92 ms at p95 on the build machine's CPU, the encoder 1.0 / 1.2 ms; the
English lexicon takes 2.63 MB (60 035 words).

What the misses are, on people's strokes (FUTO validation, 10.1 % of the swipes): a word not in the dictionary 3.5 %
(names: "Brahmas", "Wallstreet"), a key more or fewer in the middle 1.9 % ("county" / "country", "Our" / "or"), a stroke too
short to decode 1.3 % (nearly all the one-letter "a", a tap in practice), another last key 0.7 %, the same keys 0.6 % (partly
the data set's apostrophes taken out: "hes" for "he's"), and the rest. The word wanted is among the 12 candidates the rules
look at for 94.6 % of the swipes, 99.4 % of those that can be decoded and are in the dictionary: what is lost is the ranking
between words of nearly the same keys, not the search. On the pairs sentences "We're" read as "were" is a fifth of the misses
(mostly at a sentence's start, where no rule speaks), then "I'd" / "if" / "is" and "well" / "el". English-Spanish loses a
fifth of its words because they are not in the English dictionary (swipe reads one language's words).

**Tried on people's strokes and left out** (FUTO validation, swipes fixed / broken against 0.1.33; all within noise): a
context prior capped at 1.5 instead of 1.0 (10 / 3), the same with a pool of 20 (11 / 119), a length weight of 3.5 instead of
4 (27 / 23; it helps the synthetic sets only, which visit each key once), a shape weight of 2.5 instead of 3 (34 / 23), and a
penalty for a stroke whose duration does not fit the word's number of keys, at three weights (5 / 6, 11 / 12, 24 / 28). The
scoring is saturated on real strokes; nothing of it changed.

### The word after a swiped pair word (after 0.1.33)

The three wrong sentences left by the pairs ("don't think ill of me", "do you think hell exists", "a lose-lose situation")
need the word after, which a swipe does not have when it goes in. *Let the next word fix a swiped pair* (`pairs_word_after`,
on) acts when it comes: a swiped word the pairs rule changed goes back to the decoder's word when the next word rules the
change out, a contraction before a word on fixed lists that never follows one (`SentenceCheck.contractionRuledOutStrictly`:
"of", "is", "exists", "and", "yeah" after "he'll", "worth" or a participle in -n after a will contraction...; never a word by
its ending, unlike the spell checker's rule, since "I'll bring", "she'll string", "we'll embed" are right) or the same word
again after a hyphen. Only the rule's own change is undone, only for the swiped word where it was put (a cursor move, a paste,
an emoji, a new line or another language in between ends it), and the first backspace after puts the contraction back (learned
again). A word the user swapped on the strip or typed is never touched, nor a word the decoder itself put first. `PairsSwipeBench`, the same strokes, with the word written after as the next word:

| set | swipes of pair words | top-1, pairs alone / with the word after | fixed / broken | human-like strokes, pairs alone / with the word after |
|---|---|---|---|---|
| hand-written, tune | 1 160 | 64.9 / 64.9 % | 0 / 0 | 60.2 / 60.2 % (580) |
| hand-written, test | 1 150 | 70.6 / 70.6 % | 0 / 0 | 63.0 / 63.0 % (575) |
| right sentences added after the reviews | 410 | 64.9 / 69.8 % | 20 / 0 | 52.7 / 57.6 % (205) |
| repository corpora | 2 680 | 87.5 / 87.5 % | 0 / 0 | 76.9 / 76.9 % (1 340) |

So the review set is now above 0.1.30 (65.9 %), and every swipe the pairs broke there is fixed, nothing else moves. "Broken"
counts only what these sentences hold, and they hold no contraction before a verb ending in -ing or -ed: a first version of
the rule, which also took any word of more than four letters ending in -ing (after a will or would contraction) or -ed (after
a will contraction) as a sign, gave the same table but put back "I think I'll bring", "I guess I'd bring", "maybe she'll bring",
"I hope we'll bring", "I think he'll string" (wrong, and nothing to undo it then). Of the 60 035 words of the English
dictionary, 8 923 end so; 1 153 of them are not a shorter word plus -ing or -ed, and among those, read by hand from the most
frequent, 13 are base verbs: bring, spring, swing, cling, fling, sling, string, sting, wring, embed, shred, outbid, bobsled.
The rule now reads the fixed lists only (none of the 13 is on them; "number", "card" and "script", nouns that are also verbs,
are left out too), the table above is the same with it, and those sentences are tests. A later review found right
contractions the lists still put back: "of", "and", "or" after we're, you're, they're ("I hope we're of help", "glad we're of
use", "we're of the same mind") and "no", "yes" after he'll ("he'll no longer", "he'll no doubt"; "hell no" says hell only with
the sentence's end after it, which comes after the word is judged). Those are left out now, the table is the same with that
too (re-run on the same strokes), and those sentences are tests as well. The rule
reads two short word lists when a word goes in, nothing when there is no swiped pair word before it: no decode time. Off,
the keyboard is exactly 0.1.33: `WordAfterOffGoldenTest` compares the text and the bar after each of 6 157 steps of 2 034
cases (a pair word swiped after twelve beginnings and followed by eighteen kinds of next word, careful auto-correct and several
languages at once included, and right contractions before a verb), and what is learned at the end of each case (its steps are
taken a second time in a new field and the field ended before the learned data is read, so that word pairs, which count once
seen twice, show: no case learns nothing), with what the code of v0.1.33 gave; on, every step that differs differs only by a
pair word put back.


## The two words before, with Better suggestions (after 0.1.36)

**Where 0.1.36 stands.** On people's strokes (FUTO validation, 16 653 swipes) top-1 / top-3 is 89.9 / 93.8 %: 1-2 letters
90.6 / 92.2, 3 letters 94.5 / 98.9, 4 letters 92.0 / 96.7, 5-7 letters 86.6 / 92.3, 8 or more 86.5 / 88.8, a doubled letter
82.7 / 88.9. The decode after the encoder takes 0.68 / 0.91 ms (p50 / p95), the encoder 1.23 / 1.40 ms. The word wanted is
among the 12 candidates for 94.6 % of the swipes, so what is left is the ranking between words of nearly the same keys,
which the shape cannot settle: "his had" / "his head", "he feel" / "he fell", "the and" / "the same". The sentence context
of 0.1.16 reads only the word before, from the built-in pairs (a short list of the likeliest followers of each word); the optional
"Better suggestions" model (docs/PREDICTION_PACKS.md) reads two words and knows far more followers.

**A trap in the measurement.** The English model was counted from Common Voice English, and 99 % of the FUTO swipe-1
sentences are Common Voice English sentences. On the whole FUTO split the model looks better than it is. `fetch_ngrams.py`
holds out two buckets of every language (SHA-256 of the loosened sentence mod 20, buckets 0 and 1, checked per sentence part
too; the lab's `heldOutOfModels` is the same rule, checked against the Python one on 1 934 and 1 958 sentences). Only those
are used here: the FUTO rows whose sentence is in them (val 2 002 rows, 1 688 decodable; test 1 780 / 1 464), and the
prediction bench's Common Voice sentences of six languages, bucket 1 (`tune_cv_<lang>.txt`) to choose and bucket 0
(`cv_<lang>.txt`) to report, swiped with `HumanSwipes` on each language's layout.

**The prior.** For each of the decoder's best 12 words w after the words before (h):

    P = 0.8 · P_model(w | h) + 0.2 · P_pairs(w | last word)       (the bar's own mix)
    bonus = clamp(0.3 · ln(P / P_model(w | an unknown word)), −0.5, +1.0)

The denominator is what the model gives w after a word it does not know, so a frequent word gains nothing for being
frequent (the decoder already counts frequency); the bonus says only how much better w fits these words than any. The cap of
+1.0 is the sentence context's (`SwipeContextPrior.SHARPER_CAP`). When the word before is one the model does not know, or the
model gives w nothing, the built-in and user pairs' bonus of 0.1.36 is used as it is (`SwipeModelPrior`).

**Chosen on the tune sets** (top-1, 0.1.36 → this):

| set | swipes | 0.1.36 | weight 0.3 (chosen) | 0.25 | 0.35 | cap 1.3 |
|---|---|---|---|---|---|---|
| English | 2 487 | 90.8 | 92.0 | 91.8 | 92.0 | 92.0 |
| German | 2 428 | 85.4 | 86.8 | 86.9 | 86.5 | 86.8 |
| French | 2 384 | 78.4 | 80.9 | 80.9 | 80.8 | 80.9 |
| Spanish | 2 970 | 88.3 | 89.7 | 89.7 | 89.7 | 89.8 |
| Italian | 2 921 | 83.4 | 86.0 | 85.9 | 85.9 | 86.1 |
| Portuguese | 2 327 | 87.9 | 89.6 | 89.6 | 89.5 | 89.8 |
| people, FUTO validation, held out | 1 688 | 90.5 | 91.5 | 91.5 | 91.6 | 91.5 |

A flat optimum: the neighbours (a mix of 0.7 or 0.9, a penalty of 0.3 or 0.8) are within 0.2 points too. The report on the
held-out sets, by language and word length, is in docs/BENCHMARK.md ("Swipe: the two words before"): English Common Voice
90.4 → 92.1 %, Italian 83.6 → 86.8 %, people's held-out FUTO test strokes 90.3 → 90.6 % (14 fixed, 9 broken: a small set of
plain read-aloud sentences, where the old pairs already did most of the work).

**Tried and left out:**

* *The old context's form with the model's probability* (min(cap, w · ln(1 + s · P)), no negative side): up to 90.7 % on the
  whole FUTO validation, but no gain on the hand-written sentences (93.6 → 93.4 %): it rewards frequent words after any word.
* *The model's probability against the word's own frequency* (P(w | h) / P(w), at offsets of 0.5 to 3): 0.2 to 0.5 points
  below the chosen form on the hand-written sentences, equal on FUTO.
* *The same prior from the built-in pairs alone*, for phones without the download: about 0 (the pairs are already read).
* *A wider or narrower beam*, on the whole FUTO validation, top-1 / decode p50: 200 wide 89.9 % / 1.18 ms, 100 (kept) 89.9 % /
  0.67 ms, 64 89.8 % / 0.40 ms, 32 89.7 % / 0.23 ms, 16 89.5 % / 0.13 ms. The beam is not where the misses are; 100 stays.
* *The user's own words and style*: simulating a person who swipes the FUTO sessions in order (293 sessions, a median of 36
  words), learning each word and pair as the keyboard does and giving each candidate the user's word boost on top:
  at a weight of 0.5 / cap 1 13 fixed / 10 broken on FUTO validation, at 1 / 1.5 24 / 23, at 2 / 3 28 / 76; on the
  hand-written sentences 12 / 31 up to 31 / 188. Learned words already reach the decoder as words of the lexicon
  (`LearnedSwipeWordSource`) and learned pairs through the context; more boost turns a person's frequent short words into
  false friends of every stroke near them. Left out.
* *Doubled letters*: of the 257 doubled-letter misses on FUTO validation, 138 are words the dictionary lacks (names), 92 are
  second or third, mostly to a word the sentence decides ("three" / "the", "off" / "of", "too" / "to"), which the model now
  helps with (84.6 → 87.2 % on the human-like hand-written sentences, 78.8 → 84.2 % on English Common Voice).

**Off is 0.1.36.** With the switch off, without the download, with the new language data off, for another language's model
or before the model is open, the prior is the `SwipeContextPrior` of 0.1.36, and the model is not asked
(`SwipeContextSourceTest`). The swipe never opens a model (`PredictionPacks.modelIfOpen`), so it costs no load and no
memory; the prior's lookups take about 0.04 ms a stroke on the decode thread.

**Limits.** Only the six languages with a model gain; Hinglish (and mixes) do not change. The Common Voice sentences are
read-aloud text, like the models' text: chat gains less (the built-in pairs keep a fifth of the weight for that). The
human-like strokes are synthetic; on people's strokes the held-out set is small (1 464 swipes) and its gain small.

## A learned word choice (after 0.1.37)

**Where 0.1.37 stands.** The word meant is among the decoder's 12 candidates for 94.6 % of people's swipes (FUTO
validation) and first for about 90 %: nearly half the misses are a ranking between words the stroke draws about equally well
("four" / "for", "county" / "country", "had" / "has"). The final score is a sum with fixed weights: the decoder's (the
encoder's reading, a length bonus, the word's frequency), the shape check's and the sentence context's. Each was tuned
alone, and none sees where the stroke starts and ends against the word's first and last keys, how long it is against the
keys' path, or how fast it was drawn.

**The re-ranker** (`SwipeReranker`, "Sharper word choice", `swipe_word_choice`). For each of the 12 candidates, after the
shape check and the prior, the score becomes `score + w · f`, with 16 numbers `f`:

* the parts of the score: the word's log frequency, the shape penalty, the prior's bonus, the decoder's score, the number of
  keys the word visits;
* where the stroke is against the word: the distance from its first point to the word's first key and from its last point to
  the last key (key widths, capped at 2), how far the drawn length is from the length of the keys' straight path (the log of
  their ratio, either way);
* the log of the time per key (times the keys, over 10); a word of two keys or fewer; the decoder's score again for a word
  of 7 keys or more;
* a doubled letter, an apostrophe, a capital (measured, weighted 0, see below);
* two list-level numbers: the shape penalty again, times how close the best-fitting word of the list comes to the stroke
  (1 right on its keys, falling evenly to 0 at a shape penalty of 0.5 and of 1.0; 0.2 is a stroke 0.05 key off the keys, 1.0
  the median of people's strokes). A stroke drawn right through a word's keys should be that word, whatever its frequency.

A word the layout cannot draw keeps its score. Two kinds of list keep the order of 0.1.37 whole (`SwipeReranker.keepsOrder`):
a short stroke (under 5 key widths, `ShapeRescoring.SHORT_STROKE`), and a list whose best word has an apostrophe (see
"Short words and apostrophes" below). The cost is one pass over the stroke and the 12 paths: 0.004 ms at the
median, 0.007 ms at p95 a stroke on the build machine's JVM, nothing allocated per point. The 16 weights are numbers in the
code, the same for every phone; nothing is learned or stored and there is no data file.

**Fitted** by a listwise softmax (the probability of the word meant among the 12, Adam, L2 0.001; `SwipeFailureLab` dumps the
features with `KAON_SWIPE_FAIL_FEAT`) on sets the report never uses: the FUTO validation strokes (people, 87 % of the
weight), the human-like strokes of every language's tuning sentences (`tune_cv_<lang>.txt`, bucket 1 of `fetch_ngrams.py`, at
most 2 000 a language; not the Indic InScript layouts, where a swipe is not yet readable) and strokes drawn right through the
keys of the 3 000 most frequent English words, as they are and moved by 0.05 to 0.1 key and row (8 %). Once with the built-in pairs as the prior and once with "Better suggestions"' model,
both lists in one fit, so the same weights work with and without the download. Reported on held-out data only: the FUTO test
strokes, those of them whose sentence the models never counted, every language's held-out Common Voice
sentences (bucket 0), Kaon's own hand-written sentences, the Hinglish sets and words drawn through their keys
(docs/BENCHMARK.md, "Swipe: a learned word choice").

**What it changes** (top-1, after every rule of the app; 0.1.37 → word choice; with "Better suggestions", the models of
`prediction-packs-2`, → with it as well):

| set | swipes | 0.1.37 | word choice | with Better suggestions, 0.1.37 | and word choice |
|---|---|---|---|---|---|
| people, FUTO test, sentences held out | 1 464 | 90.3 | 90.4 | 90.7 | 90.7 |
| people, FUTO test, all | 16 719 | 89.7 | 90.1 | 90.9 | 91.2 |
| English, Common Voice held out | 3 346 | 90.4 | 90.9 | 92.4 | 92.7 |
| German | 3 321 | 86.0 | 87.1 | 87.5 | 88.6 |
| French | 3 209 | 78.4 | 79.2 | 81.0 | 81.4 |
| Spanish | 2 979 | 87.8 | 88.6 | 89.7 | 90.0 |
| Italian | 2 834 | 83.6 | 84.9 | 86.8 | 87.4 |
| Portuguese | 2 276 | 88.2 | 89.2 | 89.9 | 90.5 |
| the 35 other languages with a readable swipe | | | +0.1 to +2.0, median +0.8 | | |
| English, the hand-written sentences | 5 553 | 91.6 | 92.3 | 93.4 | 94.2 |
| the pairs sentences' words | 2 810 | 65.8 | 67.3 | 76.0 | 76.5 |
| their words of one or two letters | 280 | 24.3 | 24.3 | 52.9 | 53.2 |
| Hinglish words | 2 000 | 79.6 | 81.1 | | |
| strokes through the keys | 445 | 90.8 | 93.3 | | |

On people's strokes it fixes twice what it breaks (FUTO test 125 / 58): mostly a word against a neighbour of nearly the same
keys ("three" for "the", "favour" for "favor", "preach" for "peach"); the breaks are words the stroke fits as well as the word
meant ("make" for "male", "gave" for "have"). On strokes drawn through the keys it fixes 11 and breaks none (90.8 → 93.3 %):
"top" (was "to"), "thus" ("this"), "hello" ("help"), "there" ("the"), "here" ("he"), which 0.1.37 put below a shorter or more
frequent neighbour.

**Short words and apostrophes.** As first fitted, the word choice also ran on short strokes and with five more numbers for
them. Without the download it then read "I'd" as "is" or "if" and "id" (after "caller") as "is" on the pairs sentences: their
280 words of one or two letters came first 16.1 % of the time against 24.3 % in 0.1.37, and their capitalised words fell
64.7 → 61.0. The English word list's fragments were read as the words they start ("ha" as "has", "th" as "the": 63.8 →
56.8 %), and the one- and two-letter words of German and English lost 0.6 to 0.7 point (about 2 with the download, German). The
FUTO strokes it learned from have no apostrophes, and on a short stroke it mostly traded a short word for a commoner one. Now a
short stroke and a list whose best word has an apostrophe keep the order of 0.1.37: those rows are 24.3 %, 65.5 and 63.8 %
again, with the download 53.2 against 52.9, and no class of 100 swipes or more is more than 2.2 points below 0.1.37 (the few
1 point or more below it are 2 to 4 swipes each). It costs a little of the gain: FUTO test +0.4 instead of +0.5, strokes
through the keys +2.5 instead of +3.8 (a short "tree" again "te"), Italian +1.3 instead of +1.8. Also tried, without the
download unless said:

| keep the order of 0.1.37 when | pairs, all | its 1-2 letters | word list, 1-2 letters | FUTO test | through the keys | Italian |
|---|---|---|---|---|---|---|
| never (the first fit) | 66.7 | 16.1 | 56.8 | 90.2 | 94.6 | 85.4 |
| the best word has an apostrophe | 67.5 | 23.9 | 56.8 | 90.2 | 94.6 | 85.4 |
| an apostrophe, or the best word visits two keys or fewer | 66.4 | 24.3 | 63.8 | 90.1 | 91.9 | 84.7 |
| an apostrophe, or a short stroke unless the new first word wins by 0.2 | 67.5 | 24.3 | 60.8 | 90.1 | 93.3 | 85.2 |
| **an apostrophe, or a short stroke** (as shipped) | 67.3 | 24.3 | 63.8 | 90.1 | 93.3 | 84.9 |

The apostrophe alone leaves "id" read as "is" and the fragments; two keys or fewer loses the three-letter words a short stroke
gains ("the" over "th"); a margin keeps half the fragments lost. The rule is the same with and without the download (with
it, a short stroke kept as it was is +1.8 on the pairs' short words and +2.2 on German's, and costs 0.3 on the pairs and 0.5 on
Portuguese).

**The new English model.** "Better suggestions" now has the models of `prediction-packs-2` (English, German, French and
Portuguese counted from Common Voice and Tatoeba; branch `next-word-2`). The word choice's numbers are shared by both priors,
so its weight on the prior's bonus was checked with them: on the training strokes with the download (FUTO validation, the
six languages' tuning sentences) the best is about −0.4 against the −0.25 fitted with `prediction-packs-1` for both priors
together; without the download any value from −0.5 to 0 reads the same within 0.1 point. It was refitted alone to −0.40, the
others kept; on held-out data that is −0.1 to +0.4 point with the download. The table above is with `prediction-packs-2` (`KAON_SWIPE_FAIL_PREDPACKS`
points the lab at a folder of another release's models); with `prediction-packs-1` the same code reads, 0.1.37 with the download → with
the word choice too: FUTO test 90.9 → 91.0 %, its held-out sentences 90.6 → 90.5, English 92.1 → 92.5, German 87.3 → 88.0,
French 80.1 → 80.9, Portuguese 89.2 → 89.7, the hand-written sentences 93.1 → 93.7, the pairs 72.4 → 73.2.

**Tried and left out:**

* *Fitted on people's and human-like strokes alone*: strokes drawn through the keys fell from 90.8 to 89.4 % ("there" read
  as "the" at a step of 0.64 key, "meet" as "met", "tree" out of the first three, `SwipeRankingRegressionTest`): the people's
  strokes taught that the shape matters little, which is not true of a careful stroke. The strokes through the keys and the
  two list-level numbers were added; the people's gain stayed.
* *The list-level numbers as steps* (the shape again only when the best fit is within 0.15, and 0.3): as good on every
  held-out set, but a cliff. A stroke right on the keys has a shape penalty of 0; one 0.05 key off has 0.2, past both steps, and
  is then judged as a sloppy one. The emulator's swipe of "there" (a polyline through the key centres the test computes,
  which are not exactly the keyboard's) was read as "the"; so was a perfect "there" moved by 0.1 key on a phone-sized
  keyboard in the lab. With the even fall, and strokes up to 0.1 key and row off the keys among the fitted ones, every such
  stroke of "there" and "hello" is read right (`SwipeWordChoiceTest.aStrokeALittleOffTheKeysIsReadAsOnThem`), and the
  strokes through the keys moved by 0.05 to 0.1 key gain 0.4 to 4.3 points, where the steps (fitted on the same strokes)
  lost 0.7 on one set of them.
* *The doubled letter's, the apostrophe's and the capital's weights*: learned from the FUTO strokes, they taught things that
  are not true of typing. The FUTO words have no apostrophes, so an apostrophe learned a penalty; their capitals are names,
  so a capital pushed back "I'd" and "I'm" (on the pairs sentences, 28 "I'd" read as "is" with it, 18 without); and on a
  stroke that draws both, "soon" against "son" is for the frequency to settle. All three are held at 0.
* *Other scales*: steps at 0.1, 0.2 and 0.4 instead of two, the same to 0.1 point on every held-out set; an even fall to 0.3
  and 1.0, 0.02 point below 0.5 and 1.0 over all the held-out sets; more of the fit's weight on the strokes through the keys
  (12 % instead of 8 %), up to 0.4 point less on the languages' strokes.
* *A small network* instead of a weighted sum: not tried. A sum of 16 numbers is easy to read, check and switch off, and it
  needs no data file.

**Off is 0.1.37** (`SwipeEngine.rerank`; `SwipeWordChoiceTest` checks every combination of the other swipe switches on the
golden strokes; the golden files themselves are unchanged and run with it off). The model-free fallback and the matching of
0.1.22 never use it.

**Limits.** A modest gain: about half a point on people's English strokes, 0.1 to 2.0 points (a median of 0.8) on the
languages' human-like strokes; the human-like strokes are synthetic. Short strokes and words with an apostrophe are left as
0.1.37 reads them, so what it gains there is the prior's and the shape check's alone. The Indic InScript layouts, where a
swipe is read 1 to 23 % of the time, do not change by more than a word or two in a hundred.

## Where your finger goes (after 0.1.37)

**The idea.** Some people swipe a little off the keys, every time: a thumb that lands low, a grip that pulls to one side.
"Learn how you type" already learns that for taps, per key. A swipe is a whole word: its offset can be measured once the
word is kept, without asking which point meant which key.

**How** (`SwipeHandOffset`, "Learn where you swipe", `swipe_learn_offset`). When a swiped word is kept (not taken back, not
replaced by a typed word; a word picked from the strip counts), the stroke and the keys' path of that word are both resampled
to 32 points by arc length, and the mean difference is the swipe's offset, in key widths and row pitches. More than a key
away teaches nothing (another word, or a slip). It is learned as one more slot, `~swipe`, of the keyboard's profile in
"Learn how you type"'s encrypted file: a running average, its weight capped at 120 swipes, the profile's 60-day half-life.
Read back, it is pulled towards none by 10 swipes of prior and capped at 0.4 of a key, and each new stroke is moved back by it
(a copy: what "Record my swipes" writes stays as drawn) before it is decoded. Asked once a stroke, on the main thread, from
memory; nothing runs between swipes. Never learned where words are not learned (password, incognito, no-learning,
no-suggestion and personal-detail fields, over the lock screen, before the first unlock); *Reset how you type* forgets it.

**Measured with a simulated offset** on the FUTO test strokes: every stroke moved by the same amount, and the offset learned
within each FUTO session (a few dozen swipes, where a phone keeps it for weeks) from the word meant, as the app does from the
word kept. The "0.1.37" column is the moved strokes with neither setting. Top-1 with the word choice on, without and with the download:

| the person's strokes | 0.1.37 | learning off | learning on | with Better suggestions, learning off | on |
|---|---|---|---|---|---|
| as drawn (FUTO's people barely have an offset) | 89.7 | 90.2 | 90.2 | 91.1 | 91.2 |
| 0.2 row low | 88.8 | 89.3 | 90.0 | 90.5 | 91.0 |
| 0.2 key left, 0.3 row high | 87.2 | 88.0 | 89.5 | 89.4 | 90.6 |
| 0.3 key right, 0.35 row low | 83.8 | 84.5 | 88.4 | 86.6 | 89.8 |

On strokes with no offset it costs nothing (it learns about none); with one it wins back most of what the offset lost. The
learned offset is two numbers a keyboard, a few bytes in the file.

**Off is 0.1.37**: nothing is learned, nothing read, every stroke decoded as drawn (`TouchKeysSwipeOffsetTest`,
`SwipeTypingControllerTest`). It is its own switch: "Learn how you type" off does not stop it, and it off does not stop
the taps; both live in one file.

**Limits.** It corrects an offset, not a shape: a stroke that rounds corners or stops short is for the word choice. It learns
from the words kept, so a word kept by mistake teaches a little of the wrong offset (one swipe of 120 at most). The FUTO people
barely have an offset, so the measurement on them is the "costs nothing" line; the gains are on simulated offsets.

## Swipe on the Indian-script layouts (after 0.1.39)

**What a swipe did up to 0.1.39.** Two kinds of layout write an Indian script, and a swipe worked differently on each.

* *InScript* (`hi_inscript` and the eight of docs/MULTILANGUAGE.md, "The other Indian languages"). The swipe keys were the keys
  whose text is a letter (`SwipeLayouts.fromGeometry`): the consonants and a few independent vowels, about 18 keys. The
  vowel signs (matras: ा ि ी ु ू े ै ो ौ), the virama ् and the anusvara ं are marks, not letters, so they were not keys; a
  word's path skipped them (किताब was the path क त ब). A letter on shift or a long press (the aspirates भ घ ध थ छ ठ ढ ख फ झ,
  the independent vowels अ आ इ ई उ ऊ ए ऐ ओ औ, ष ण ञ ङ and the nukta letters) had no key, and a word with one was left out of
  the swipe words altogether (और, आप, भी, था), so only 47.0 % of the words of Hindi's held-out
  sentences could be swiped at all (21-57 % across the nine languages). The encoder, trained on Latin
  layouts, read the stroke as drawn; a natural stroke goes over the matra keys on its way (क, then ि, then त), which the
  encoder could not place among 18 keys.
* *Latin letters, written in the script* (`hi_translit_qwerty` and the eight others). The swipe words are the Latin
  spellings of the language's table (`TranslitSwipeWordSource`), the decoder reads the stroke on QWERTY as it does English,
  and the best Latin spelling is written as its word in the script (`TransliteratingSuggestionProvider.swipeWords`, "Swipes
  write the script"). This already works as Hinglish does. Kaon Bench showed "0 words" for these rows only because it built
  their swipe words from the native-script dictionary on Latin keys; they are measured now (below).

Kaon Bench's sentence rows of the Indic languages were also too low for a reason of its own: the sentences were cut into
words at every mark (a word ended at its first matra), so only a few hundred pieces were left. Sentence words keep their
marks now (`SentenceSwipes`; no other language's text has a mark inside a word, so no other row changes).

**The change** (`SwipeKeyFolds`, "Swipe through every key (Indian scripts)", `swipe_indic_keys`, on). On a layout with an
Indic mark on a key, every key with one letter or one Indic mark is a swipe key (about twice as many as before), and each letter on
a key's shift or long press that is not a key itself folds onto that key: a word's path is the keys it is typed with (किताब
is क ि त ा ब, भारत is ब ा र त, आपका is ा प क ा, a nukta letter ज़ the key ज). Every word of the dictionary has a path
(99-100 %; `SwipeIndicKeysTest`). The decoder, the encoder and every weight are the same; the layout is only an input to
them. The Latin-letters layouts and every other script load exactly as before.

**Measured on held-out text** (Kaon Bench, "Swipe on the Indian-script layouts"; every word of each language's held-out
Common Voice sentences, `cv_<lang>.txt`, in order; standard noise; the sentence context with the pack's word pairs). Decided
on the tuning sentences (`tune_cv_<lang>.txt`, `IndicSwipeLab`, `KAON_INDIC_LAB=inscript`) before the held-out ones were run;
nothing was fitted (the decoder's numbers are those of every language). Top-1, a word that cannot be swiped counts as a miss:

| layout | a swipe: 0.1.39 / now | 0.1.39, stroke through its own keys | 0.1.39, stroke through every key | now | now, top-3 | model-free, now |
|---|---|---|---|---|---|---|
| `hi_inscript` | 47.0 % / 99.7 % | 23.9 % | 19.5 % | **83.1 %** | 90.8 % | 74.4 % |
| `bn_inscript` | 43.7 % / 98.9 % | 22.2 % | 17.0 % | **78.5 %** | 86.2 % | 63.2 % |
| `mr_inscript` | 41.4 % / 98.6 % | 19.0 % | 11.7 % | **75.0 %** | 80.2 % | 56.8 % |
| `ta_inscript` | 28.1 % / 99.8 % | 6.9 % | 3.0 % | **51.0 %** | 59.1 % | 47.8 % |
| `te_inscript` | 57.2 % / 98.0 % | 25.1 % | 10.1 % | **68.8 %** | 74.1 % | 57.6 % |
| `gu_inscript` | 40.6 % / 97.5 % | 17.4 % | 10.8 % | **73.4 %** | 80.3 % | 64.9 % |
| `kn_inscript` | 46.4 % / 98.2 % | 22.1 % | 10.8 % | **66.9 %** | 71.2 % | 55.0 % |
| `ml_inscript` | 21.3 % / 98.3 % | 8.8 % | 3.5 % | **56.6 %** | 60.0 % | 49.0 % |
| `pa_inscript` | 41.4 % / 99.8 % | 20.0 % | 18.4 % | **84.0 %** | 90.5 % | 75.9 % |

The "0.1.39, stroke through its own keys" column is the fairest picture of 0.1.39 (a finger that knew to skip the matras);
the one through every key is what a finger does. Decoding costs 1.9-2.2 / 2.2-3.0 ms a stroke against 2.0-2.2 / 2.3-3.1 ms (desktop JVM, CPU time, p50 / p95, now against 0.1.39
on the same strokes): the trie has more keys and the paths are longer, still about the cost of an English stroke. The swipe
lexicon is built once per layout, in the background as before: 43-173 ms against 24-127 ms, and it holds more words (every word of the dictionary: 1.0-4.7 MB in memory against 0.3-1.3 MB while the layout is in use).

**The Latin-letters layouts** (unchanged, measured for the first time): each Latin word of the held-out sentences people
romanised (Dakshina's test split; Hindi: Kaon's chat sentences, tools/voice/hinglish/heldout.tsv) swiped as written, right when
the word written is the word of the native-script sentence:

| layout | words | the swipe writes the word | among the first three | the same Latin word tapped and a space |
|---|---|---|---|---|
| `hi_translit_qwerty` | 272 | **88.6 %** | 92.6 % | 93.8 % |
| `bn_translit_qwerty` | 3508 | **67.5 %** | 72.4 % | 73.8 % |
| `mr_translit_qwerty` | 2666 | **68.0 %** | 72.6 % | 73.7 % |
| `ta_translit_qwerty` | 2636 | **53.3 %** | 57.2 % | 62.1 % |
| `te_translit_qwerty` | 2802 | **56.9 %** | 60.7 % | 61.7 % |
| `gu_translit_qwerty` | 4519 | **63.0 %** | 69.2 % | 74.5 % |
| `kn_translit_qwerty` | 3240 | **58.7 %** | 63.4 % | 67.3 % |
| `ml_translit_qwerty` | 2390 | **50.0 %** | 53.3 % | 50.6 % |
| `pa_translit_qwerty` | 4890 | **72.9 %** | 77.9 % | 77.9 % |

A swipe is bounded by the table, as the space is (a Latin spelling the table does not have writes what the rules make of it);
the rest are QWERTY neighbours (eti / ei, thayo / thato, mattu / may, tamma / tanna) and long vowels typed double or single
(aave / aavee).

**Tried and left out.**

* *The model-free decoder on InScript*: lower than the encoder everywhere (the last column above), so the encoder stays.
* *The native-script sentence context for the Latin-letters layouts* (each Latin candidate read as its best word, the
  language pack's pairs of those words): on Hindi's tuning sentences (dev.tsv) 86.7 → 86.7 %, no gain, so it was left out.
  The other eight languages have no tuning sentences (Dakshina's romanised text is a test split only), and the first lab run
  read their held-out files for it: −0.1 to +0.8 points (Gujarati the most, Telugu −0.1). Nothing was fitted or shipped from
  that run, and the lab now skips those languages when tuning; the numbers in the table above are the bench's, on strokes
  of their own.
* *The context on InScript* already runs (the pairs are of native words, `SwipeContextSource`): on the tuning sentences it adds
  +0.1 to +3.4 points top-1 (Bengali the most) and costs Malayalam 0.1.

**Limits.**

* Tamil and Malayalam stay lowest: their words are long (a Malayalam word often joins three), so many are not in the
  dictionary (72.6 % of Malayalam's sentence words, 74.4 % of Tamil's), and a long path through 40
  close keys is hard to draw and read. The setting's description says so: tapping such a word is quicker.
* Words that differ only by a letter that folds onto the same key have the same stroke (फ़ोन / फोन, a nukta; बारी / भारी) and
  are told apart by frequency and the sentence only.
* A two-key word whose keys are neighbours (पर, कर, तक) is shorter than the 1.2 key widths a swipe needs and is a tap, as on
  every layout; a path that runs over र on its way reads the word with it (करे / के).
* A stroke drawn the 0.1.39 way (consonants only) is read less well with the setting on: turn it off to keep that way of
  swiping, exactly as in 0.1.39.
* Strokes are synthetic (no recorded Indic swipes exist); people's strokes would be lower, as they are for every language.

## Elided words in one stroke (after 0.1.39)

**Measured first.** French swipes were read right less often than any other language with a "Better suggestions" download
(human-like strokes over held-out Common Voice sentences on AZERTY: 79.2 % top-1, English 90.9 %). `SwipeFailureLab` sorts
what 0.1.33 missed there (21.6 % of 3 209 swipes): a word that is not a swipe word 9.9 points, **7.1 of them elided words**
("l'homme", "c'est", "n'a", "qu'il", 228 swipes, every one missed); a key more or fewer in the middle of the path 5.5 (two
words on one path); the same keys spelled otherwise 1.5 (accents, "œ"); a key more or fewer at the end 1.1, mostly "qui" read
as the fragment "qu"; another first key 1.1. Hyphenated words are swiped in parts; AZERTY's geometry showed no cause of its
own. Italian elides less (42 of 2 834 swipes, 1.5 %), Catalan in between (104 of 2 832, 3.7 %).

The cause is the word list, not the decoder. The dictionaries are counted from text that splits "l'homme" into "l'" and
"homme" (wordfreq's tokens), so French, Italian and Catalan had no elided word, and kept the heads as words of their own
("qu" at frequency 216 of 255 in French, "aujourd", Italian "dell", "quest", "sull") next to chat spellings without the apostrophe
("cest", "quil", "jai"). The folded key path of "l'homme" is "lhomme": no word of the list had it.

**The change** (`SwipeElisions`, "Elided words in one swipe", `swipe_elisions`). When the swipe words of one of these
languages are read, each elision head gets the words that follow it, glued ("l'" + "homme"), at the frequency of the word
lowered by the head's offset, and the heads that are far more often heads than words are left out. The rules are counted in
Common Voice text (CC0) outside the benches' buckets, by `tools/dicts/swipe_elisions.py` (the output is committed as
`SwipeElisionData`, 47 kB of source, 14 kB compressed; the APK grows by 17.9 kB):

* the heads before a noun (French and Catalan "l", "d"; Italian "l", "dell") take any word of frequency 90 or more (of 255;
  about nine French words in ten) that starts with a vowel or an h, except frequent words (300 uses or more) found after them
  in under 0.2 % of their uses ("et", "il", "avec"; "anche", "è"). French and Catalan "l" and "d" have a list each: "l'" is also
  a pronoun before a verb ("l'a", "l'ont"). Italian's other heads before a noun ("all", "nell", "dall", "sull", "un", "quest",
  "quell", "d") come before their words too rarely for that (a median share under 1 %, 32 · log10 under −64) and take only the
  words seen after them, as the heads below;
* the other heads ("c", "j", "n", "s", "m", "t", "qu", "jusqu", "lorsqu"; Italian "c", "anch", "sant"...) take only the words
  seen after them at least 5 times and in 0.2 % of their uses or more ("c'est", "j'ai", "qu'il", "s'est");
* the offset of a head is 32 · log10 of the median share of its words' uses that come after it (French "l'" −20, "d'" −35,
  "c'" −37, "qu'" −64; Italian "l'" −20, "dell'" −36, "un'" −32 over its own words), so "l'homme" is about a fifth as common as
  "homme", "qu'elle" a hundredth of "elle";
* a glued form on the same keys as a word of the list comes one step after that word ("la" before "l'a"), unless the text holds
  the glued form more often than the word ("cest" and "c'est", "quil" and "qu'il", "lune" and "l'une": a list of 144 French,
  20 Italian and 43 Catalan words), where it comes one step before;
* heads seen alone in under a tenth of their uses as heads are no longer swipes ("qu", "jusqu", "lorsqu", "puisqu",
  "quelqu", "aujourd"; Italian "dell", "all", "nell", "quest", "quell", "anch", "tutt"...). Catalan has none.

The sentence context (`SwipeContextSource`) reads the word before without its head, as the bar does, and asks about a glued
candidate by the word after its apostrophe (`SwipeElisions.prior`): the pairs count "de homme", not "de l'homme". A word swiped
right after a typed "l'" or "qu'" (a head the keyboard knows, `Elision`) joins it with no space and without its own head.

**Chosen on the tuning sentences** (bucket 1) of French and Italian: the first version, without the per-head list of "l'" and
the order on one path, broke 18 French words against 114 fixed (top-1 83.7 %); with them 16 against 117 (83.9 %). Italian:
45 fixed, 3 broken (84.2 → 85.6 %). Then the size: with every word after every open head, the Italian word tree went from
2.4 to 11.2 MiB (every Italian head was open) and the French one from 2.4 to 4.1 MiB. Gluing only words of frequency 90 or
more (`SwipeElisions.MIN_BASE`; 100 and 110 were also tried) changed no top-1 in French or Italian tuning (83.9, 85.6 %; 110
cost 0.2 point in French) and listing the rare Italian heads (`OPEN_MIN_OFFSET`) none either (85.7 %, 45 fixed, 2 broken):
French 3.6 MiB, Italian 3.7, Catalan 2.7 (from 2.9). Nothing else was tried on these sets.

**Held out** (bucket 0, the first 1 500 sentences of each language; docs/BENCHMARK.md, "Swipe: elided words in one stroke"):
French 79.2 / 86.9 → 84.8 / 92.9 % top-1 / top-3 (with the download 81.4 → 87.4 %), 181 fixed, 4 broken; Italian 84.9 / 92.2
→ 86.1 / 93.4 % (35 / 0); Catalan 81.7 / 89.1 → 84.6 / 92.3 % (84 / 2). The elided words themselves: 0 → 75.9 % (French),
83.3 % (Italian), 79.8 % (Catalan). English, German, Spanish and Portuguese are unchanged swipe for swipe; every other language's swipe words are
untouched.

**Cost.** The decode after the encoder takes 0.03 to 0.05 ms more at p50 on these three layouts (a larger word tree: French
0.76 / 1.20 → 0.81 / 1.27 ms p50 / p95, Italian 0.62 / 0.84 → 0.65 / 0.89, Catalan 0.61 / 0.80 → 0.64 / 0.87), the encoder
nothing more. The word tree: French 59 947 → 80 859 words (2.4 → 3.6 MiB), Italian 59 914 → 80 694 (2.4 → 3.7 MiB), Catalan
40 000 → 59 003 (1.6 → 2.7 MiB), loaded only while that language is the swipe language. The glued forms are made once with the word tree, on the
swipe thread. Off, the swipe words, the context and the text are exactly those of 0.1.39.

**Limits.** The lists are what Common Voice holds: a rare word after "qu'" or "s'" is not a glued form, and open heads glue
rare words that are never elided ("d'ya"). A stroke whose path is also a glued form's can now be read as it ("quelle" as
"qu'elle", "quinze" as "qu'une"). Human-like synthetic strokes, not people's: there are no recorded French swipes to replay.
