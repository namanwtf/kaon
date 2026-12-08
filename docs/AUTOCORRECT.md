# Auto-correct: where you tap

Kaon's auto-correct first worked on letters alone: a typed letter could stand for itself or for a key next to it, all
neighbours alike. **Use where you tap to correct words** (Settings, Typing; on by default) also reads *where* each letter
was tapped. A tap on the right edge of `d` makes `f` likely; a tap in the middle of `d` makes it unlikely. That judgement is
weighed against how frequent each candidate word is, and how well it follows the previous word, as before.

Off, Kaon types exactly as 0.1.9 did (`SpatialCorrectionSettingTest`).

## How it works

**Recording (app).** `WordTaps` (`app/src/main/kotlin/io/github/namanwtf/kaon/keyboard/touch/WordTaps.kt`) keeps, for the
word being typed, each letter's tap as an offset from the centre of the key that typed it, in key widths and key heights.
It is fed by `TouchKeys.onTap`, which already sees every plain tap with the key it hit. The keys are whatever layout is drawn:
the full keyboard, the split halves (both copies of the keys in the middle), one-handed, with or without the number row, the
letter pages of every language. A key is named by its `touchKeyId` under the current `geometryVariant` (see
[BIG_SCREENS.md](BIG_SCREENS.md)), so a fold or a switch to the split keyboard mid-word keeps the taps already made. Pages
with fewer than ten letter keys (symbols, the number pad) judge nothing.

A letter is paired with a tap only if the tap typed exactly that one letter. Letters that come any other way (swiped, flicked
up, long-pressed for an accent, pasted, picked from the bar, typed by a hardware keyboard) have no tap, and are judged by
their letters alone, as before. Backspace forgets the taps of the letters it removes; a finished word, a moved cursor or a
new field forgets them all.

**Judging (prediction).** `TapPositions` (`prediction/.../TapPositions.kt`) holds the key centres and sizes (fixed arrays, no
allocation per key press) and answers, for the letter at position *i* and another letter *c*:

    penalty(i, c) = log L(tap | the key that typed it) - log L(tap | the best key of c)

with L a 2-D Gaussian around each key, in key units: spread 0.4 key widths across and 0.4 key heights down. With *Learn how
you type* on and something learned, each key's centre moves by its learned offset and its spread follows its learned spread
(`TouchKeys.refresh` passes them on; the learned spread is scaled so that an untrained key gets the default 0.4). With the
setting off or nothing learned, every key uses the plain shape. Of several keys that type `c` (a split keyboard's two `g`
keys) the one nearest the tap counts.

The search (`TrieSearch.fuzzy`) is the same edit-distance search as before: one wrong, missed or extra letter, or two
neighbouring letters swapped, at the same cost as before. Only the cost of reading a typed letter as another one changes
when its tap is known:

    cost = clamp(penalty x weight / (ln 10 x costWeight), 0.05, 1.2)

so that a tap ten times likelier on the other key counts as much as a word ten times more frequent (`weight` 1, Bayes as it
stands). For the first letter that cost is multiplied by 1.5 (letters alone use a larger factor there; a tap is evidence,
but the first letter decides which words are searched at all). A missed or extra letter and a swap keep their letter
costs: a tap position says nothing about a letter that was not typed.

**Deciding.** The decision to auto-correct is the same one as before (`PredictionEngine.decideAutoCorrect`): the best
candidate must be a correction, within the word's edit budget, frequent enough, and ahead of the next candidate by the
margin; names, words of other enabled languages, *Careful auto-correct*, learned words and undone corrections stop it as
before. One rule is added: a correction is **spatially sure** when every letter it changes has a tap and those changes
together cost at most 0.3. A sure correction may fix a two-letter word ("od" to "of", "tp" to "to"), may give a word as
rare as Zipf 2.5 (instead of 3.8), and *Careful auto-correct* counts it as a likely slip (it counts any slip to a
neighbouring key as likely except on the first letter). A word that is valid as typed is never changed by this rule.

The taps are only used if they spell the word that is being judged, one for one; if anything got out of step, the letters
alone decide.

## Privacy

The tap positions are held in memory for the word being typed and forgotten when it is finished, deleted or left. They are
never written anywhere, never learned from, and never leave the phone. *Learn how you type* stores what it always stored
(per-key offsets and counts, encrypted, [PRIVACY.md](PRIVACY.md)); this feature only reads it, and adds nothing to it in
any field, incognito or not.

## How the numbers were chosen

On a tuning split that the bench never measures: 300 other Common Voice sentences each for English, German and French
(`prediction/src/test/resources/bench/tune_cv_{en,de,fr}.txt`, `tools/bench/make_cv_sample.py --split tune`, seed 20261208,
drawn from the same pool as the held-out text but excluding every held-out sentence; one French sentence was dropped after
the draw for a word the repository does not carry, so French has 299). The search is `SpatialTuning`
(`app/src/test/kotlin/io/github/namanwtf/kaon/bench/SpatialTuning.kt`): the auto-correct part of the bench, on the tuning
split only, for each line of a grid. Hinglish was not tuned on at all.

Sum of the committed word error rate at n1, n2 and n3 over the three tuning languages (lower is better), and of the false
corrections (right words changed, %):

| setting | WER sum | false corrections sum |
|---|---|---|
| letters only (as 0.1.9) | 88.49 | 0.97 |
| spread 0.3, first letter x1.0 | 71.81 | 1.24 |
| spread 0.4, first letter x1.0 | 69.58 | 1.33 |
| spread 0.5, first letter x1.0 | 71.70 | 1.55 |
| spread 0.4, first letter x1.5 | 69.45 | 1.00 |
| ... with spread 0.35 | 69.89 | 0.95 |
| ... with weight 0.8 / 1.2 | 69.41 / 69.57 | 0.96 / 1.00 |
| ... with min cost 0.1, max cost 1.5 | 69.70, 69.38 | 1.00, 1.04 |
| ... with spread 0.35 down | 69.45 | 1.00 |
| ... with a larger margin (1.2) | 72.12 | 0.82 |
| ... and spatially sure at 0.3, Zipf 3.0 | 59.85 | 1.00 |
| ... sure at 0.2 / 0.5, Zipf 3.0 | 61.05 / 58.66 | 1.00 / 1.00 |
| **... sure at 0.3, Zipf 2.5 (chosen)** | **57.45** | **1.00** |
| ... sure at 0.3, Zipf 3.5 | 64.17 | 1.00 |
| ... sure at 0.5, Zipf 2.5 / 2.0 | 56.01 / 55.86 | 1.09 / 1.09 |
| ... sure at 0.8, Zipf 2.5 | 55.09 | 1.23 |

The chosen line is the last one whose false corrections do not rise above the letters-only line.

## Results (held-out bench text)

`./gradlew kaonBench`, before (letters only, as 0.1.9 and as the setting off) and after (the setting on). Word error rate
after auto-correct (%), mistyped words fixed (%), false corrections (right words changed, %). n1, n2, n3 and clean are the
bench's tap noise levels ([BENCHMARK.md](BENCHMARK.md)).

| corpus | level | WER before -> after | fixed before -> after | false corrections before -> after |
|---|---|---|---|---|
| en (Kaon text) | n1 | 1.03 -> 0.64 | 66.2 -> 78.9 | 0.00 -> 0.00 |
| | n2 | 12.56 -> 6.56 | 55.1 -> 76.6 | 0.00 -> 0.00 |
| | n3 | 5.23 -> 1.54 | 43.8 -> 83.4 | 0.00 -> 0.00 |
| | clean | 0.00 -> 0.00 | | 0.00 -> 0.00 |
| en (Common Voice) | n1 | 1.26 -> 0.69 | 55.8 -> 76.8 | 0.06 -> 0.06 |
| | n2 | 14.96 -> 8.52 | 50.4 -> 71.7 | 0.04 -> 0.00 |
| | n3 | 5.69 -> 2.00 | 34.1 -> 77.3 | 0.06 -> 0.06 |
| | clean | 0.06 -> 0.03 | | 0.06 -> 0.03 |
| Hinglish | n1 | 0.58 -> 0.44 | 42.9 -> 57.1 | 0.00 -> 0.00 |
| | n2 | 14.85 -> 10.04 | 45.7 -> 63.3 | 0.00 -> 0.00 |
| | n3 | 5.82 -> 3.20 | 36.5 -> 65.1 | 0.00 -> 0.00 |
| | clean | 0.00 -> 0.00 | | 0.00 -> 0.00 |
| de (Common Voice) | n1 | 4.03 -> 3.04 | 46.1 -> 59.3 | 0.13 -> 0.10 |
| | n2 | 26.30 -> 20.07 | 37.2 -> 52.2 | 0.05 -> 0.16 |
| | n3 | 9.48 -> 6.11 | 29.7 -> 54.7 | 0.10 -> 0.07 |
| | clean | 0.12 -> 0.09 | | 0.12 -> 0.09 |
| fr (Common Voice) | n1 | 2.01 -> 1.37 | 41.2 -> 61.8 | 0.19 -> 0.19 |
| | n2 | 17.13 -> 11.74 | 40.8 -> 59.5 | 0.13 -> 0.09 |
| | n3 | 6.04 -> 3.38 | 36.7 -> 65.9 | 0.17 -> 0.24 |
| | clean | 0.21 -> 0.24 | | 0.21 -> 0.24 |

Keystroke savings move by about +0.1 point in every language (en 40.1 -> 40.2 %, Common Voice English 34.5 -> 34.6 %,
Hinglish 37.3 -> 37.4 %, de 29.7 -> 29.8 %, fr 27.5 -> 27.6 %): the prediction runs now tap each letter in the middle of its
key, which makes the typed letters a little surer. The bar's question per key costs about 5 % more CPU at p50 on the
desktop JVM (same machine, same run settings: en Common Voice 79 -> 83 µs, de 105 -> 112 µs; p95 within 4 %).

## Limits

* The bench taps with a generic simulated finger (Gaussian noise, and a fixed offset at n3) and the spread was tuned on it.
  A real hand is not a Gaussian; how much of the gain holds on a phone needs real typing.
* Only a substituted letter is judged by its tap. A missed letter, an extra letter or two swapped letters keep their letter
  costs.
* When the keys change under a word (a fold, the split keyboard switched on, another letter page), each tap is put back on
  the key with the same name, or else on the first key of the same letter, keeping its place on the key. On a page with
  fewer than ten letter keys (symbols) nothing is judged by position.
* Auto-correct still never changes a word that is valid as typed unless it was already allowed to (a rare valid word and a
  much more frequent correction); a slip that spells another real word mostly stays.
* German compounds stay the hardest case (20 % of words wrong at n2 after correction).
* The learned shapes follow *Learn how you type*: with it off, every key has the same plain shape.

## What to check on a real phone

* Fast typing with one thumb and with two: words with a slip on the edge of a key are fixed, and words typed right are not
  changed (watch names, short words and words of another enabled language).
* The split keyboard on a tablet or a foldable, and folding or unfolding mid-word.
* One-handed mode and the number row on and off.
* After some days of *Learn how you type*: whether corrections follow your own offsets (for example a habit of tapping low).
* That the bar's response is as quick as before (the E2E log line "KaonBench emulator: ..." is an emulator figure).
