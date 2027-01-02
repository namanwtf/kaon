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
[BIG_SCREENS.md](BIG_SCREENS.md)), so a relayout of the view that keeps the word (the shift page, a new measure) keeps the
taps already made. A fold, a rotation or switching the split keyboard on or off restarts the input, which ends the word and
its taps. Pages with fewer than ten letter keys (symbols, the number pad) judge nothing.

A letter is paired with a tap only if the tap typed exactly that one letter. Letters that come any other way (swiped, flicked
up, long-pressed for an accent, pasted, typed by a hardware keyboard) have no tap, and are judged by their letters alone, as
before. Backspace forgets the taps of the letters it removes. Every other change of the word goes through one place in the
typing logic (`InputLogic.replaceComposing`), which forgets all of its taps and starts a new word generation: a finished
word, a word picked from the bar or from a personal entry, a word deleted by a swipe or the delete slide, a moved cursor, an
undone correction, a new field. A word put back for editing (backspace into it) has no taps, and `WordTaps` drops taps of an
older generation rather than matching letters.

**Judging (prediction).** `TapPositions` (`prediction/.../TapPositions.kt`) holds the key centres and sizes (fixed arrays, no
allocation per key press) and answers, for the letter at position *i* and another letter *c*:

    penalty(i, c) = log L(tap | the key that typed it) - log L(tap | the best key of c)

with L a 2-D Gaussian around each key, in key units: spread 0.4 key widths across and 0.4 key heights down. With *Learn how
you type* on and something learned, each key's centre moves by its learned offset and its spread follows its learned spread
(`TouchKeys.refresh` passes them on at the next touch-down, when the keys' edges read the model as they always did; a layout
pass never looks the model up. The learned spread is scaled so that an untrained key gets the default 0.4). With *Learn how
you type* off or nothing learned, every key uses the plain shape. Of several keys that type `c` (a split keyboard's two `g`
keys) the one nearest the tap counts.

The search (`TrieSearch.fuzzy`) is the same edit-distance search as before: one wrong, missed or extra letter, or two
neighbouring letters swapped, at the same cost as before. Only the cost of reading a typed letter as another one changes
when its tap is known:

    cost = clamp(penalty x weight / (ln 10 x costWeight), 0.05, 1.2)

so that a tap ten times likelier on the other key counts as much as a word ten times more frequent (`weight` 1, Bayes as it
stands). For the first letter that cost is multiplied by 1.5, the same factor letters alone use there (people rarely get the
first letter wrong; with 1.0 the tuning split had a third more false corrections). A missed or extra letter and a swap keep
their letter costs: a tap position says nothing about a letter that was not typed. The user's learned words are judged by
the same taps as the dictionary's words (`UserDictionary.nearWords`), so a learned word is not outranked because only the
dictionary's words had them.

**Deciding.** The decision to auto-correct is the same one as before (`PredictionEngine.decideAutoCorrect`): the best
candidate must be a correction, within the word's edit budget, frequent enough, and ahead of the next candidate by the
margin; capitalised words mid-sentence, learned words and the other guards stop it as before, and with *Careful
auto-correct* on so do words of the other enabled languages and undone corrections. One rule is added: a correction is
**spatially sure** when every letter it changes has a tap and those changes together cost at most 0.1, which with the
default spread is a tap within about a tenth of a key of the edge it shares with the other key (0.41 of the way from the
centre of its key towards the other key's centre, for a key beside it). A sure correction may fix a two-letter word ("od"
to "of", "tp" to "to"), may give a word as rare as Zipf 2.5 (instead of 3.8), and *Careful auto-correct* counts it as a
likely slip (it counts a slip to a neighbouring key as likely except on the first letter). Never sure: a word that is valid
as typed, in the main language, as a learned word, or in **any other enabled language**. For that last check the keyboard
holds the other enabled languages' dictionaries (same script, as *Careful auto-correct* does) while this setting is on,
even with *Careful auto-correct* off; there they are read for this check only and change nothing else.

The taps are only used if they spell the word that is being judged, one for one; if anything got out of step, the letters
alone decide.

## When a word is several things at once

A word you type can be one of your text shortcuts, one of your learned corrections, a chat shorthand word and a misspelling,
all at once. The bar's middle slot (and, with auto-correct, what space puts in) goes to the first of these:

1. **Your own shortcut** (Settings, Typing, *Your words and shortcuts*), for the keyboard's language or for all languages, the
   one for the language first. It is what you asked for. It is offered on the bar; with *Expand shortcuts with space* on,
   space puts it in, and backspace straight after (or the Undo chip) brings the shortcut back.
2. **Your learned corrections** (*Learn from your corrections*).
3. **The chat shorthand list** (*Leave chat shorthand as you type it*): "u", "lol" and the like are left alone.
4. **The dictionary's auto-correction**, with the taps as above.

A shortcut is never auto-corrected into another word. Words you added yourself are never corrected away, in their language
or in all of them, as a learned word is not. Shortcuts are only offered where the keyboard composes words: never in password,
email, web address, number or no-suggestion fields, never in a word glued to a token ("#omw"), at the end of a longer word or
in code (also with suggestions and auto-correct both off), and never while the phone is locked. Only a space expands one: not
punctuation, and not the space put in when dictation starts.

## Missing apostrophes (dont → don't)

Settings, Typing, *Fix missing apostrophes (dont → don't)* (`fix_apostrophes`, on by default; off is exactly 0.1.24). It acts
only when the layout's language is English or Hinglish (`MissingApostrophes`, applied by
`PredictionEngine.withMissingApostrophes` on the merged bar, before your own corrections and the undo memory).

**Why "cant" stayed "cant".** On the English layout 0.1.24 already made these words contractions (except "lets"). On the
Hinglish layout it did not: the Hinglish dictionary is built from chat text, which holds "dont", "im", "cant", "didnt",
"youre", "thats" and the like as words of their own. A word of the layout's dictionary is valid, so it was never corrected,
and in the mix the English contraction was skipped on purpose because another language of the mix had the typed word (the
rule that keeps French "dont" and German "im"). This was so with *Careful auto-correct* on or off and with the mix on or off.

What the setting does:

* **Always fixed on space**: dont, cant, wont, didnt, doesnt, isnt, arent, wasnt, werent, havent, hasnt, hadnt, couldnt,
  wouldnt, shouldnt, im, ive, youre, youve, youll, theyre, theyve, thats, whats, wouldve, shouldve, couldve ("i" is "I" as
  before). "wont" after "his", "her", "the" and the like is the noun and stays.
* **"lets"** becomes "let's" only at the start of a sentence, after "hey", "guys", "chalo", "acha", "haan" and the like
  anywhere, or after "ok", "so", "yeah", "please", "come on" and the like when they start the sentence ("ok so lets go").
  "he lets him", "Turning it on lets you choose", "Doing so lets you skip the queue" stay, with "let's" first on the bar. A
  new line counts as the start of a sentence, a line of a list too ("lets" there becomes "let's"): the keyboard cannot
  tell them apart, and accepts that.
* **Words that are words**: its, were, well, ill, id, hell, shell, wed are never replaced; the contraction is the first
  suggestion on the bar (the middle slot), one tap away. "id" is left alone where Hinglish is the layout or one of the mix
  ("email id", "fb id"). The dictionaries' word pairs hold no contractions (they are built
  from text split at apostrophes), so they cannot tell "were here" from "we're here", and the word that would tell is not
  typed yet when space decides.
* Hinglish words (kya, hai, nahi), chat shorthand (u, ur, pls) and the other corrections (teh, recieve, adn on English) are
  unchanged. French, Italian and Dutch apostrophes and German "im" are unchanged: the rule follows the layout's language.
* **Several languages at once**: the rule acts only while the sentence is most likely English or Hinglish, and not when
  another language of the mix (German, French, ...) has the typed word and is likely: at the start of a sentence, or with
  at least half the share of the likeliest language. There the keyboard does exactly what 0.1.24 did: "ich bin im", "Im
  Sommer" and "la femme dont" with English mixed in. So with a third language that has the word ("dont" with French on), a
  sentence that starts with "dont" is left as 0.1.24 left it. A word you added yourself to any language of the mix is only
  offered its contraction, never changed.
* **Swiped words** get the same rule with *Also for swiped words* (`fix_apostrophes_swipe`, on by default, right under the
  switch above and dimmed while it or swipe typing is off; off is exactly 0.1.25, where a swipe put in its word as the
  decoder made it). See "Swiped words" below.
* **Undo and learning**: backspace straight after the fix puts the word back, and with *Learn from your corrections* (or
  *Careful auto-correct*) it is not fixed again, as for every correction. A word you added yourself is never fixed. In
  password fields nothing is corrected; in incognito fields the fix happens but nothing is learned or remembered.

### Swiped words

A swipe puts in a whole word, so there is no space to decide on: the rule is asked when the swipe's word goes in
(`InputLogic.onSwipeWords`, through `SuggestionProvider.swipeApostrophes`, which `KdicSuggestionProvider` answers with the same
`PredictionEngine.withMissingApostrophes`, the same mix checks, the same habits and the same undo memory as a typed word). The decoder and its
lexicon are not changed. A swipe lexicon is the layout's dictionary: the Hinglish one comes from chat text, which writes "im",
"dont", "thats" without the apostrophe (and has no "I'm" at all), while the English one already holds "I'm" and "don't" under
the key paths "im" and "dont", so on the English layout a swipe already gave the contraction and nothing changes there. The
rule needs the sentence before the word ("lets", "wont") and the language mix, which the decoder does not see, so it acts on
the decoder's choice as it goes in.

* A swiped form that always means the contraction (the list above, "lets" by the same context, "wont" not after "the") goes in
  as the contraction: "Im here" (swiped with the shift at the start) is "I'm here", "dont" after "i" is "don't". The word as
  swiped is next on the strip; a tap on it puts it back and is remembered as an undone fix (with *Learn from your corrections*
  or *Careful auto-correct*): neither a swipe nor a typed word gets that fix again.
* A swiped word that is a word ("its", "were", "well", "ill", "hell", "shell", "wed"; "id" except with Hinglish; "lets"
  outside its context) goes in as swiped, with the contraction next on the strip, one tap away.
* Capitals as for a typed word: a swipe with the shift on gives "Don't", "im" is always "I'm"; a swipe in caps lock is left
  alone. With auto-correct off nothing is put in by itself: the contraction is only offered on the strip. Nor where a typed
  word would not be corrected: glued to the text before it ("x/im", "a-dont"), after text that looks like code (with
  *Careful auto-correct*); after an opening bracket it is fixed, as a typed word is ("(don't").
* Your typing habits count as on space, but only for a word the rule acts on: a correction you taught ("dont" into another
  word) is offered instead and the word stays as swiped, as when you type it; a word of your chat shorthand is left as
  swiped. Every other swiped word goes in exactly as before.
* The languages and the mix as for a typed word: English, Hinglish and their mix only, and in a mix only while the sentence is
  English or Hinglish and no likely other language has the word ("ich bin im", "la femme dont" with German or French mixed in
  stay as 0.1.25 swiped them). "Hindi (Latin → देवनागरी)" and the other layouts are not touched.
* Backspace right after the swipe still takes the whole word back, and the strip still swaps the swipe's alternatives. The
  word as swiped picked on the strip counts as an undone fix once the swipe is over with that word still there (the next
  word, a new swipe, a tap elsewhere): swapped back to the contraction, or taken back by backspace, nothing is remembered. In
  password fields nothing is swiped; in incognito fields the fix happens but nothing is learned or remembered.
* The first swipe after the keyboard opens on a layout whose dictionary is still loading in the background goes in as the
  decoder made it (nothing is waited for on a swipe); the fix applies as soon as the dictionary is ready.
* The word shown above the finger while swiping is the decoder's ("im"); the fix is made when the word goes in.
* Only the swipe's best word is looked at: when the decoder reads a stroke as another word ("is" for "its"), that word goes in
  as before and its alternatives are shown as before.

`SwipeApostrophesTest` swipes through the key centres on the real layouts and dictionaries (the decoder without its neural
model, as in every JVM test) and checks each of these, and that either switch off gives exactly the swipe's own words.

Kaon Bench (`ApostropheBenchTest`, build/kaon-bench/apostrophes.md), off (0.1.24) and on; `./gradlew kaonBench` measures the
person below, and the corpora sweep runs with `KAON_APOSTROPHE_BENCH=1`:

The person of the typing-habits bench who leaves out 85 % of apostrophes (habits_eval_en.txt, n1 touch noise):

| keyboard | setting | committed WER | apostrophe left out, put back | false corrections |
|---|---|---|---|---|
| English | off (0.1.24) | 5.16 % | 53.3 % (16 of 30) | 0.82 % (3 of 365) |
| English | on | 5.16 % | 53.3 % (16 of 30) | 0.82 % (3 of 365) |
| Hinglish + English | off (0.1.24) | 7.17 % | 16.7 % (5 of 30) | 0.00 % (0 of 365) |
| Hinglish + English | on | 5.16 % | 53.3 % (16 of 30) | 0.82 % (3 of 365) |

The three "false corrections" are the same on both keyboards: that person writes "im" three times and means it as typed; it
becomes "I'm", as English always did and as asked. The apostrophes still not put back are mostly words that are words ("its",
"well", "were"), offered first instead, and words the touch noise also put a wrong letter in. On the auto-correct corpora (false corrections and committed WER, clean and at n1, n2,
n3, for en.kaon, en.cv, hi-latn, de.cv and fr.cv) every number is identical off and on, to the hundredth: those texts have
their apostrophes, the Hinglish one has none of these forms, and German and French are not touched.

### "its" or "it's" by the sentence

Settings, Typing, *Pick its or it's by the sentence* (`its_by_sentence`, on by default, under *Also for swiped words*; off is
exactly 0.1.28), English layouts only (`ApostropheTwins`, prediction module). A swipe cannot tell "its" from "it's", and the
decoder used to put "it's" in almost always ("the dog changed it's"). Now, after a word that takes a noun and never a new
sentence part, "its" goes in and "it's" is next on the bar: a preposition (of, for, with, from, into, within, during, to...;
not like, as, after, before, since, until, than, but or so), or a word whose followers in the dictionary's word pairs are
the, a, my, their... for at least a fifth and never I, we, he, she, they, that, if, what, how, is, was, are, will...
("changed", "opened", "has"; not "think", "said", "know", nor the "fact" of "in fact"). Never after a preposition that
also ends a phrasal verb in chat without commas (on, in, at, by, about, over, up, down, out...: "come on it's fine", "come
in it's cold"), a conjunction or wh-word (and, because, cuz, when, where, how, that...), or a chat word that stands on its
own (no, ok, yeah, omg, lol, well, now, just...: "No it's not"). Among the 3000 most common words it fires after 92, pinned
in a test and reviewed by hand. At the start of a sentence, after a comma or any other mark, and after any other word,
nothing changes; nor where your own word pairs clearly hold "it's" after that word (at least twice "its" and at least 4, so
a few pairs 0.1.28 taught by putting "it's" in do not count). People's swipes (FUTO test split,
swipe/docs/swipe-accuracy.md): 18 swipes fixed, none broken (validation 20 / 0); the hand-made sentences: no "it's" turned
into "its" (0 of 36).

For a typed word the rule changes only the bar: a typed "its" is never replaced (as before), and after such a word "it's"
moves from the middle slot to the next one, so a tap there does not put in the wrong word; a slip the bar would correct into
"it's" there is corrected into "its" (slips of "its" are rarely corrected at all, as "its" and "it's" score alike). It reads
the same word before as a swipe (none after a comma: "Come on, its" is as before), and a word typed with an apostrophe
("it'") is left as it is.
`ApostropheBenchTest` gives the same numbers, to the hundredth, with it off (0.1.28) and on: on every corpus clean and at
n1, n2, n3, and for the person who leaves out apostrophes (English and Hinglish + English). Only "its" / "it's": the other
words in the list above stay as they were, as nothing could measure a gain for them then; after 0.1.30 most of them have a
rule of their own, measured on hand-written sentences (next section).

### Pairs by the sentence (after 0.1.30)

Settings, Typing, *Fix it's/its-like pairs by the sentence* (`pairs_by_sentence`, on by default, under *Pick its or it's by
the sentence*; off is exactly 0.1.30), English layouts only (`ContextPairs`, prediction module). The same idea as "its" /
"it's", for more pairs: the word right before (spaces only between; nothing after a comma, a full stop or at the start of a
sentence) says which word of a pair is meant, from fixed lists written down for each word:

| pair | the first is asked for after | the second is asked for after |
|---|---|---|
| were / we're | I, you, he, she, it, we, they, there, these, those | think, hope, guess, bet, maybe, hopefully, if, because, cuz, unless, until, once, promise, glad, since (not mean: "I mean were you even there?") |
| well / we'll | (never: "well" is a word wherever it stands) | think, hope, guess, bet, maybe, hopefully, unless, promise, then, tomorrow, tonight, later, soon, otherwise (not because, if, when, once, until, sure, probably, definitely, now: "because well idk", "definitely well worth it", "now well known", "if well maintained") |
| ill / I'll | (never) | think, hope, guess, bet, sure, maybe, hopefully, because, cuz, unless, until, once, promise, then, now |
| hell / he'll | (never) | think, hope, guess, sure, maybe, because..., now, know (not if, when, until, unless, once, so, then, probably, definitely: "when hell freezes over", "so hell yeah", "it was probably hell") |
| shell / she'll | (never) | think, hope, guess, bet, sure, maybe, hopefully, probably, definitely, surely, because..., when, whenever, unless, until, once, promise, so, then, now (not if, know: "if shell fails", "I know shell scripting") |
| id / I'd | (never) | think, guess, knew, thought, hope, so, said (not if, when: "if id is null") |
| lose / loose | to, will, would, could, can, don't, never, might, may, must, should, gonna, wanna, I, you, he, she, we, they (not always: "my laces are always loose") | the forms of "to be", the, a, my..., too, so, very, came, come, broke, cut, let, hang, set, turned, got, get, fairly, quite, bit, pretty, of |
| then / than | and, since, until, till, by, back, just, but, from, even, only | rather, other, more, less, fewer, better, worse, bigger, smaller, older, faster, higher, cheaper, easier, harder, longer, sooner... |
| affect(s) / effect(s) | will, would, could, can, don't, never, might, may, must, should..., negatively, directly, adversely | the, a, my..., no, side, positive, negative, big, huge, any, greenhouse, domino, butterfly, placebo, ripple, adverse, lasting, overall, same, in, into, take, took... |

Five words of the apostrophe twins (well, ill, hell, shell, id) are only ever asked for as the contraction: a word before
can say "I'll" is meant ("I hope ill"), but none says the plain word is meant without also fitting a correct contraction
("tell her I'll call", "the email I'd sent", "I feel I'll regret it", "once it's done we'll go"), so a contraction is never
turned into its plain word. "her" is not a determiner for lose/loose ("made her lose weight"). These were found in review
after 0.1.30 and are kept, with the other right sentences of the review, as a part of their own of the evaluation sentences
(`[review]`), which must not change.
The lists were cut where a sentence could go either way: never after an interjection or particle of chat (ok, lol, yeah,
oh, hey, well, fine, damn: people leave out the comma after them, "ok we'll see", "oh we'll", "hey were you there"),
never "when were you born", "they sure were", "they probably were", "he is probably ill", "if ill, stay home", "they mean
well", "as we'll see", "I feel so ill", "let it loose", "not loose", "people I know were there", "the man who we're
meeting", "when hell freezes over" (all pinned in `ContextFixesTest`). to/too was left out (the word before cannot tell
"I want to" from "me too"), and your/you're and their/there/they're need the word after, so only the spell checker has them
(below); cant/can't and wont/won't were already fixed by *Fix missing apostrophes*.

What it does:

- **A swipe** of a pair whose two words a stroke cannot tell apart (the apostrophe twins and lose/loose, whose doubled letter is
  one key) goes in as the word asked for, with the other next on the bar, where the decoder found both
  (`ContextPairs.reorder`, from `InputLogic.onSwipeWords` through `SuggestionProvider.swipePairs`, after the "its" rule).
  It is remembered as a fix of the decoder's word: swapped back on the strip, the replaced word is not learned, the swap is
  remembered as an undone fix (where fixes are learned, or with careful correction), and that word is not replaced by that
  other word again. One swap back turns that pair off everywhere, after any word before and in any sentence, not only where
  it was undone; the undone fix is listed with the learned words, where removing it turns the pair back on. With
  *Mix languages* on, it only acts where English is the likeliest language of the sentence, as for typed words.
- **A typed word** is never replaced by its other word. Typed as the other word ("better then", "I would rather loose",
  "it will effect"), the word asked for is offered first, in the middle slot; typed as the word asked for ("you were"), the
  other word leaves the middle slot (0.1.30 offered "we're" first after any word); a slip the bar corrects into a word of a
  pair is corrected into the one asked for where the bar has both.

Measured on evaluation sentences written before any tuning (`prediction/src/test/resources/bench/context_pairs_en.txt`: chat
and prose using both words of every pair, a tune and a test half) and on every English sentence of the repository's corpora
(3479), the rule never asks for the wrong word: tune 0 of 91 pair words after a word, test 0 of 90, corpora 0 of 149
(`ContextFixesBench`; it asks for the right one for 38, 40 and 78 of them and says nothing for the rest; before the
review, when the five words above could also be asked for plain, 62, 63 and 98). On the right sentences of the review
(`[review]`, both reviews, 40 pair words after a word) it asks for the wrong word 3 times, all where only the word after tells: "don't
think ill of me", "do you think hell exists", "a lose-lose situation" (the spell checker, which sees the word after, leaves
all three alone). Synthetic swipes of the same sentences (bundled model, sentence context, `PairsSwipeBench`): tune top-1 of
the pair words 54.1 to 64.9 % (125 swipes fixed, none broken), test 58.3 to 70.6 % (141 / 0), corpora 87.5 % either way;
review 65.9 to 64.9 % (16 fixed, 20 broken: "think hell exists" and "a lose-lose", 10 draws each). After 0.1.33 *Let the next word fix a swiped pair* (`pairs_word_after`, on; off is 0.1.33) puts the decoder's word back
when the word after rules the rule's change out, by fixed word lists only ("think I'll of me" to "ill", "he'll exists" to
"hell", "a loose-lose" to "lose-lose"): review 64.9 to 69.8 % (20 fixed, none broken among the bench's sentences), the other
sets unchanged (swipe/docs/swipe-accuracy.md). The bench's sentences hold no contraction before a verb ending in -ing or -ed,
so they could not show that a first version, which also took any longer word ending so as a sign, turned right contractions
into words ("I'll bring", "I'd bring", "she'll bring", "we'll bring", "he'll string"); it now reads the lists only, those
sentences are tests (`WordAfterOffGoldenTest`), and the numbers above are the same with it. Nor do "of", "and", "or" rule
out we're, you're, they're ("glad we're of use"), nor "no", "yes" he'll ("he'll no longer", "he'll no doubt"): tests too, and
the bench's numbers are the same with that. Before the review the
numbers were 71.5 % (201 / 0), 76.5 % (209 / 0) and 88.6 % (29 / 0): the difference is the plain words ("was ill", "your
id"), given up so that a right contraction is never turned into a word. People's strokes (FUTO, Wikipedia-like sentences
with the apostrophes taken out, so almost no contractions): before the review no swipe changed on the test split (top-1 with
context 89.7 % either way) and one on the validation split, wrong either way ("member I'd" for "member of" became "member
id"); that change was a plain word, which the rule no longer asks for, and the review only took words out of the lists, so
no swipe of either split can change now (not re-run); decode time the same (p95 2.40 against 2.39 ms). Typed with exact taps
(`ContextTypingBench`, every pair word of the sentences typed after the sentence before it, once as written and once as its
other word or without its apostrophe): what a space puts in is the same as 0.1.30 for every word, and the word meant is in
the middle slot for 53 of 58 such mistakes against 37 in 0.1.30 (tune), 48 of 54 against 34 (test) and 50 of 64 against 17 (corpora): the gain is then/than, lose/loose and affect/effect, as 0.1.30 already offered the apostrophe twins first.

### German and French (after 0.1.33)

Settings, Typing, *Also das/dass, a/à and the like* (`pairs_de_fr`, on by default, right under *Fix it's/its-like pairs by the
sentence* and dimmed while that is off; off is exactly 0.1.33 on German and French layouts and for German and French text in
the spell checker). The same rule as above, on German and French layouts, with lists of their own (`ContextPairs.PAIRS_DE`,
`PAIRS_FR`); English layouts never read the switch and are unchanged (`PairsOffGoldenTest`, `SpellSentencesOffGoldenTest`).

| pair | the first is asked for after | the second is asked for after |
|---|---|---|
| das / dass | für, in, gegen, zwischen, hinter, neben | (never) |
| den / denn | für, in, gegen, zwischen, hinter, neben, von, bei, seit, ohne | (never) |
| wen / wenn | gegen | außer, insbesondere |
| seid / seit | (never) | ist, sind, bin, war, wird, wurde, existiert, lebt, gehört |
| wieder / wider | schon, immer, mal, nie, endlich, gleich, bald, sofort | (never) |
| a / à | il, on, y, n'y, qu'il, qu'on, qu'elle | quant, situé(e)(s) |
| son / sont | de, dans, à, sur, pour, avec, par, sous, pendant, chez, sans, entre, malgré, selon, depuis, durant, parmi | ils, elles, qu'ils, qu'elles, ne, se, y |
| on / ont | si | ils, elles, qu'ils, qu'elles, y, en, les |
| et / est | (never) | il, on, qu'il, qu'on, y, en, quel, quelle |
| ce / se | dans, sur, avec, pendant, voilà | il, on, ils, qu'il, qu'on, qu'ils, ne |
| la / là | à, dans, sur, pour, avec, sous, contre, chez, sans, entre, malgré, selon, parmi, durant | (never) |
| quelle / qu'elle | de, dans, à, sur, avec, par, n'importe | parce, ce |
| peu / peut | un, très, trop, si, quelque, à, qu'un | il, on, qu'il, qu'on, ne, se |
| ma / m'a, ta / t'a | the prepositions of son | il, on, qu'il, qu'on, ne |

How they were chosen: on Mozilla Common Voice sentences (CC0) and Universal Dependencies treebanks (German GSD, PUD; French
GSD, ParisStories, Rhapsodie, PUD, Sequoia; CC BY-SA 4.0), all written as they should be, split once into a tune half (read
while choosing; 33405 German, 64869 French sentences) and a test half (only reported; 22631 and 54712), each also read with
its commas taken out, as chat is written (`tools/bench/make_pairs_sample.py`). A word stays on a list only if, on the tune
half, it never asks for the wrong word with or without commas, and if no right sentence comes to mind where it fits both
words: "à un moment ou à un autre" (so no ou/où at all), "telle quelle", "il m'a dit quelle heure", "avant quelle date",
"ce son", "à qui son père", "en son temps", "le pour et le contre sont", "ces vers sont beaux", "quand ont eu lieu",
"ils sont arrivés puis ont mangé", "elle et moi", "ça et là", "où et quand", "pour elle ce cadeau", "tout ça ce matin",
"le petit peut venir", "ce peu de temps", "qui peu à peu", "sa grâce a", "tout être né a droit", "ce qui commence a une fin";
"Ach so das", "ich glaube das nicht", "geht damit um dass", "sieht gut aus denn", "Was den Preis angeht", "aber wen
interessiert das", "als wen?", "ohne Wenn und Aber", "der ihr seit 1991 angehört", "das seid ihr"
(pinned in `ContextPairsDeFrTest`). Review found more, now pinned too (`ContextPairsDeFrTest`, `ContextFixesDeFrTypingTest`,
`SpellSentencesDeFrOffGoldenTest`): after schon, bereits, erst and nur the verb comes second ("Nur seid vorsichtig.",
"Schon seid ihr wieder da.", "Erst seid ihr dran."), chat writes "für wenn du Zeit hast", "selbst" ends a phrase ("Frag
dich selbst wen du fragst"), and "La face a changé."; so none of schon, bereits, erst, nur, für (for wen), selbst or face
is on a list. Also dropped: Sie / sie (the word before cannot tell the polite form from "she" or
"they"), ob (no word it is mixed up with that the word before can tell), war / wahr ("dass er es nicht war"), ces / ses
and sa / ça (both follow the same words), and end- / ent- ("endgültig", "Entscheidung"): one spelling is no word, so the
dictionary already corrects it. Never after a word joined to the one before by a hyphen ("dit-il à", "va-t-on à": the
subject after its verb), and never for a word in capitals after a word ("On Et tous").

Results (`ContextPairsDeFrBench`, full halves, after the review's cuts; fixes / wrong / missed for every pair word right after a word, both words of a
pair together; a fix is the word the rule asks for being the one written, so the other word typed or swiped there is put
right):

| pair | tune | test | test, no commas |
|---|---|---|---|
| das / dass | 180 / 0 / 2707 | 69 / 0 / 1766 | 69 / 0 / 2601 |
| den / denn | 1202 / 0 / 2551 | 419 / 0 / 1403 | 419 / 0 / 1498 |
| wen / wenn | 3 / 0 / 77 | 1 / 0 / 85 | 1 / 0 / 330 |
| seid / seit | 52 / 0 / 182 | 11 / 0 / 87 | 12 / 0 / 89 |
| wieder / wider | 198 / 0 / 386 | 194 / 1* / 282 | 194 / 1* / 284 |
| a / à | 1680 / 1* / 10715 | 1146 / 0 / 6304 | 1146 / 0 / 6763 |
| son / sont | 1555 / 1* / 2593 | 933 / 0 / 1576 | 934 / 0 / 1659 |
| on / ont | 201 / 0 / 1286 | 166 / 0 / 863 | 166 / 0 / 1473 |
| et / est | 1204 / 0 / 13903 | 789 / 0 / 7493 | 789 / 0 / 8906 |
| ce / se | 1099 / 0 / 4911 | 882 / 0 / 3846 | 883 / 0 / 4285 |
| la / là | 3981 / 1* / 11339 | 2143 / 2* / 7192 | 2144 / 2* / 7903 |
| quelle / qu'elle | 88 / 0 / 326 | 72 / 0 / 235 | 72 / 0 / 270 |
| peu / peut | 814 / 0 / 496 | 673 / 0 / 328 | 673 / 0 / 346 |
| ma / m'a | 291 / 0 / 365 | 300 / 0 / 400 | 300 / 0 / 505 |
| ta / t'a | 91 / 0 / 121 | 110 / 0 / 130 | 110 / 0 / 136 |

\* Each of these is a mistake in the source text that the rule puts right: "ich wundere mich immer wider", "il n'y à",
"encastré dans sont emplacement", "pareil à là mer", "soufflant sur là mer", "Sous là tragique horreur". The only other
change on any half is one spoken disfluency in the tune half without commas ("qu'on et puis", Rhapsodie). The repository
carries 800 Common Voice sentences of each half (`bench/pairs_de.txt`, `bench/pairs_fr.txt`); their test parts must stay at
0 wrong (`ContextPairsDeFrBench.sampleHasNoWrongChange`).

What it does is what the English rule does: a swipe of a pair whose words a stroke cannot tell apart (das/dass, den/denn
by the doubled letter, la/là by the accent) goes in as the word asked for, with the other next on the strip
(remembered as a fix, so a swap back is not done again); a typed word is never replaced, the word asked for is offered first
in the middle slot ("il ma" offers "m'a", "parce quelle" offers "qu'elle"; with the curly apostrophe where the word before
has it: "qu’il ma" offers "m’a"), and a slip the bar would correct into one word
of a pair is corrected into the one asked for. The spell checker marks the other word in German and French text as a
grammar mistake (Android 12 and later), by the word right before only, with the curly apostrophe in text written with
it. wen/wenn (by the doubled letter) and quelle/qu'elle, ma/m'a, ta/t'a (by the apostrophe) are for typed words only:
"für wenn du Zeit hast" and "Frag dich selbst wen" showed the swipe too sure, and the French dictionary has no elided form
for a stroke to find. Synthetic swipes (`PairsDeFrSwipeBench`, bundled
model, de_qwertz and fr_azerty, the sentence context of 0.1.33, six strokes per word), on the full halves, every swipe of
das/dass, den/denn and la/là right after a word of the lists: nothing changes (German 98.6 and 98.8 % top-1, French 99.6
and 99.6 %, none fixed, none broken), as the sentence context already puts the article first after a preposition. Before
the review cut wen/wenn from swipes, all of the swipe gain was "für wen" and "gegen wen" (24 swipes on the German tune
half, 6 on the test half). So the swipe part is a guard that has nothing to do on these sentences; the gain is for typing
(the middle slot) and in the spell checker (the marks).

### Light grammar (after 0.1.30)

Settings, Typing, *Light grammar fixes* (`light_grammar`, on by default; off is exactly 0.1.30), English layouts only
(`LightGrammar`, prediction module). The keyboard has no safe way to change a word already put in, so while typing it does
only what the word being typed allows:

- "alot" becomes "a lot" on space (a backspace right after takes it back, as for any correction; "a" and "lot" are learned,
  never "alot"); where you taught "alot" as a word of your own, or took this back before, it is only offered.
- an "of" typed after should, could, would, must or might ("should of") has "have" offered first in the middle slot, never
  put in by itself ("I could of course").

The rest is for the spell checker (below), which marks a whole sentence: "a" or "an" before the wrong sound ("a apple", "an
great day"; "an hour", "an honest", "a university", "a one-time", "a euro"; never before a word in capitals, a letter, a
number, a word in "h" or "x" other than hour/honest/honour/heir, a word the dictionary lacks, nor after plan, vitamin, type,
grade, part...: "Plan A", "vitamin a"; nor before a word said letter by letter in small letters, "a url", "a uk number"), a
small word typed twice ("the the", "to to"; not "that that", "had had", "on on", "in in", nor "in in-house"), "should of", a small "i" before a word ("i think"; not "for i in", "int i", "part i"), and "alot".
On the grammar evaluation sentences (`bench/grammar_en.txt`, written before tuning): tune 22 of 22 mistakes found, test 23 of
24 (24 before the review: "put it on on the table" is no longer marked, as "on on" and "in in" are often right), none of
the 54 right sentences of the reviews marked, and no change to any of the right sentences next to them (0 of 42, 0 of 44) nor to any sentence of the corpora (0 of
2876 written with their capitals, 0 of 603 written in small letters on purpose, there without the small-i rule). Typed with
exact taps (`ContextTypingBench`): "have" is in the middle slot for every "should of" (3 of 3 tune, 4 of 4 test; 0.1.30
none), "alot" becomes "a lot", and no right sentence is typed differently from 0.1.30.

## Catch slips when typing quickly (after 0.1.33)

**Catch slips when typing quickly** (Settings, Typing, under *Use where you tap to correct words*; on by default,
dimmed while *Auto-correct* or *Use where you tap* is off) adds corrections only where the rules above make none, so it never
takes one away and never changes a word those rules would have changed differently. It works from where each letter was
tapped, so it does nothing while *Use where you tap* is off (the switch keeps its own value), nor for a word typed on a
hardware keyboard or reopened after a cursor move, which have no taps; this holds for the missed space too. Off, every word is corrected
exactly as in 0.1.33: `StrongCorrectionOffGoldenTest` types 374 lines (30 sentences of each of six languages at n2 and at
level x below, and 14 hand-written sentences with exact taps) and compares them with what 0.1.33 typed
(`app/src/test/resources/strong/strong_off_0133.txt`, recorded at tag v0.1.33).

The priority is that a word typed right is never changed. Every correction it adds needs the dictionary's word pairs to know
the correction after the word before it, and a slip needs the taps to show it.

**What it adds** (`PredictionEngine.decideStrong`; every number is in `StrongCorrection`). Never for a word of another
enabled language, a learned word, a word in capitals or mixed case, a word that ends in an apostrophe, a capitalised word
(a name, mostly; also at the start of a sentence) or a one-letter word.

* **A slip the taps show.** The best candidate changes letters only where the taps support it: every changed letter was
  tapped near the key it becomes (spatial cost at most 0.3 each), and no letter only gains or loses an accent. Then the
  candidate needs a lead of 0.5 over the next one (instead of 1.0), may be as rare as Zipf 3.4 (instead of 3.8) and may cost
  1.6 times the edit budget, and it must be a known pair after the word before it ("I think og the": "think of"). Never at
  the start of a text, where there is no word before. Never a two-letter word: one that is no word is often a word of
  another language (Hinglish "alert ke kiye" typed with only English enabled is no "alert me kiye"), and it is left to the
  rules above as in 0.1.33.
* **A rare real word for a very frequent one** the taps support (as above): a typed word of Zipf 4.0 or less, a correction
  at least 3 Zipf more frequent (and at least 4.5) that is a known pair after the word before it, and never when the pairs
  know the typed word after that word. "Friend or foe" stays: there is no "or for".
* **A missed space**, only in English, French, Spanish, Italian and Portuguese, and only when no other enabled language is
  outside that list (Hindi in Latin letters writes "hogaya" for "ho gaya" as one word; German writes participles such as
  "nachkommendes" that are no "nachkommen des"; Slovenian "zatone" is no "zato ne"). A word that is no word but two frequent
  words run together ("I think ofthe" to "of the"), each of Zipf 4 or more, one of them Zipf 6 or more, that the
  dictionary's word pairs know as a pair, whose first word is a known pair after the word before it (so never at the start
  of a text, and Spanish "disfrutaron muchas" typed with only English enabled is no "much as"), and that beats the best
  single word by 1 (log10, with the missing space costed as a missed letter).
  A letter of the bottom row tapped at least 0.35 of a key below where this user taps that key ("Learn how you type"'s
  centre, or the key's centre before anything is learned) may be the space itself ("germanbunity" to "german unity"); a
  habit of tapping low is no space. An unknown compound of ordinary words ("dataset") stays as typed. The two words are
  learned one by one, never as one word with a space, and backspace right after brings the typed letters back as for any
  correction.

It stores nothing new: what is learned is what typing those words always taught, and the taps are the ones *Use where you
tap* already holds for the word being typed.

**The review of the first version.** The version first proposed (branch `autocorrect-noise` at `a82121f1`) also corrected
capitalised words inside a sentence and one-letter words, put back missed spaces in every language, and corrected without
the word pairs. A review found right words it changed: Hinglish "hogaya" to "ho gaya" (also on the English layout with
Hinglish enabled), German participles ("nachkommendes" to "nachkommen des"), Slovenian "zatone" to "zato ne", "O negative"
to "I negative", "the letter s" to "a", "J. S. Bach" to "A.", "press q" to "a", names ("Gita" to "Vita", "Dara" to "Data",
"Uma" to "Una"), "friend or foe" to "for", "tor browser" to "for", "use npm" to "bpm", "the dojo" to "soho", Spanish "de von"
to "de con". Those rules were removed or narrowed as above, and every one of those sentences is a test
(`StrongCorrectionReviewTest`: typed on the key centres and again with each letter tapped 0.4 of a key towards the wrong
word's letter, on must end as off; `StrongCorrectionTest` for the engine).

**The second review.** An independent review of the version at `aaf9e164` found Hinglish two-letter words changed with
only English enabled: at n3 (the thumb lands low) "alert ke kiye" became "alert me kiye" and "hafte ke liye" "hafte me liye"
(5 more of 18 482 right words in its run). A two-letter word that is no word is now left to the rules of 0.1.33, and the
missed space now needs the word's taps like the rest of the setting. `StrongCorrectionReviewTest` types eleven Hinglish
sentences with only English enabled ("ke", "ki", "ko", "se", "ho", "na", "ye", "wo", "hi"), with each letter pushed 0.4 of
a key towards the English word and 0.21 of a key lower; on must end as off. The cross-language check below now covers every
level and Hinglish text.

**How the numbers were chosen.** On the tuning split only (300 Common Voice sentences per language,
`prediction/src/test/resources/bench/tune_cv_<lang>.txt`, never the held-out text), with `NoiseBench`
(`app/src/test/kotlin/io/github/namanwtf/kaon/bench/NoiseBench.kt`, `KAON_NOISE_SET=tune`, a grid file per run). Sum of the
committed word error rate (%) over clean, n1, n2, n3 and x, over English, German and French, then Spanish, Italian and
Portuguese, and where right words were changed more often than off (corpus, level and how many more):

| setting | WER sum en+de+fr | WER sum es+it+pt | more right words changed than off |
|---|---|---|---|
| off (0.1.33) | 136.08 | 113.11 | (it changes 60 of 64 963 right words) |
| no names, no one-letter words, spaces only in the five languages | 108.45 | 85.09 | de n3 +2, fr n1 +2, es x +1, pt n1 +1 |
| ... rarest correction Zipf 3.0 / 3.3 / 3.4 / 3.8 | 111.49 / 113.80 / 114.95 / 119.12 | 87.53 / 90.24 / 91.33 / 98.14 | z 3.4: de n3 +2, fr n1 +1, pt n1 +1 |
| ... (Zipf 3.4) a real word only from 3 letters / no real words | 121.15 / 123.76 | 99.93 / 100.91 | the same |
| ... no capitalised word at the start of a sentence | 115.94 | 92.17 | de n3 +1, fr n1 +1, pt n1 +1 |
| ... and taps within 0.35 / 0.3 / 0.25 | 116.79 / 117.43 / 118.41 | 93.70 / 94.28 / 95.37 | pt n1 +1 / none / none |
| ... (0.3) a real word of 3 letters or more only into a known pair | 118.97 | 94.62 | none |
| ... every correction only into a known pair | 130.09 | 106.87 | none |
| ... and taps within 0.5, or 0.4 with a lead of 0.3 | 129.90 / 130.02 | 106.75 / 106.73 | none |
| ... (0.3) and a missed space only after a word its first word goes with | 131.10 | 107.48 | none (en x -1) |
| **... and no two-letter slips, a missed space only from taps (chosen, second review)** | **131.78** | **107.64** | **none (en x -1)** |

The rows with taps within 0.3 change no more right words than off in these six languages, but the cross-language check
below (words of a language that is not enabled, and languages the bench does not tune on) found more: without the word
pairs, 1 to 6 more at n1 in 10 of the 30 sets (bg, is, lv, nb, sl +1; English typed with Spanish or Italian +1; French typed
with English +3, German typed with English +6), all from a slip correction or a two-letter real word ("Je" to "He" in French
typed on English, "ni" to "no" in Latvian, "duftet" to "dufter", "jadri" to "jadro", "sie" to "sir"). Asking every
correction for a known pair removed all of them and kept about a third of the gain. Then the bench was found to skip a
sentence whose word count the correction changed, so a right word split in two was never counted; counted now (the longest
common run of words, typed and put in), it showed Spanish typed with English "muchas" becoming "much as" (+4), which the
missed space's own word pair does not stop: the first word must also go with the word before it, so never at the start of a
text. The rows above that line were counted before the fix; it changes no WER and, on the chosen setting, no count but en x.
The bottom-row space: 0.2 and 0.35 of a key give the same numbers here (never trusting a low tap costs 0.6 and 0.4); 0.35
was chosen to stay clear of the n3 thumb offset (0.21 of a key down).

**Results (held-out bench text).** `NoiseBench` with `KAON_NOISE_SET=heldout`: the bench's held-out text (Kaon's English
replay set and the Common Voice samples of `kaonBench`), each sentence typed once per level with the same seed for off and
on. Levels: clean (every letter in the middle of its key), n1, n2, n3 ([BENCHMARK.md](BENCHMARK.md)) and x: n2 plus the slips a
tap model does not make (per letter: 1 % left out, 1 % swapped with the next, 1 % an extra tap, 0.5 % a bottom-row letter
typed as a space; per space: 1.5 % not registered, 1.5 % tapped high onto the letter above the space bar). Word error rate
after auto-correct, off -> on (%); false corrections, right words changed, off -> on (count):

| corpus | clean | n1 | n2 | n3 | x | false corrections (clean, n1, n2, n3, x) |
|---|---|---|---|---|---|---|
| en (Kaon text) | 0.00 -> 0.00 | 0.30 -> 0.26 | 6.69 -> 6.47 | 1.67 -> 1.63 | 14.92 -> 14.49 | 0 0 0 0 0 -> the same |
| en (Common Voice) | 0.03 -> 0.03 | 0.83 -> 0.83 | 9.07 -> 8.81 | 2.26 -> 2.20 | 18.62 -> 18.25 | 1 1 0 1 0 -> the same |
| de | 0.09 -> 0.09 | 2.74 -> 2.68 | 21.13 -> 20.76 | 5.81 -> 5.81 | 30.60 -> 30.03 | 3 3 0 1 3 -> the same |
| fr | 0.24 -> 0.24 | 1.68 -> 1.59 | 13.29 -> 12.20 | 3.35 -> 3.17 | 22.13 -> 21.13 | 8 5 2 7 4 -> the same |
| es | 0.16 -> 0.16 | 1.44 -> 1.22 | 14.94 -> 13.89 | 3.58 -> 3.20 | 24.22 -> 23.30 | 5 4 2 5 3 -> the same |
| it | 0.07 -> 0.07 | 1.38 -> 1.35 | 13.49 -> 13.06 | 3.06 -> 2.99 | 23.92 -> 23.59 | 2 2 2 3 1 -> the same |
| pt | 0.08 -> 0.08 | 0.79 -> 0.75 | 9.68 -> 9.21 | 2.96 -> 2.49 | 17.91 -> 17.43 | 2 2 0 2 1 -> the same |

Over all 35 lines the WER sum falls from 273.13 to 263.46 (en+de+fr 155.45 -> 150.67, es+it+pt 117.68 -> 112.79); the
mistyped words fixed at n2 rise from 55 to 58 % (French) and 59 % (Spanish) and from 69 to 70 % (Common Voice English). In
these seven texts at these five levels (about 66 000 right words typed under noise, words split in two counted) it changes
no more right words than 0.1.33, nor in the cross-language sets below; text the bench does not type can still meet a
correction 0.1.33 would not make. The version first proposed fell to 186 with 10 more right words changed (counted before
the split fix); the version of the first review (two-letter slips, a missed space without taps) to 262.59. On the emulator
head-to-head ([BENCHMARK.md](BENCHMARK.md), run 50573820961, at that version) Kaon's committed WER at n2 goes from 12.1 to
11.6 % (n1 0.6 and n3 4.9 % unchanged) with the same false corrections as 0.1.33 at every level.

**Cross-language check** (`KAON_NOISE_SET=cross`, all five levels): the held-out text of 24 languages the bench does not
tune on, each on its first layout; text of one language typed with another's layout and dictionary ("en<es": Spanish
sentences on English, whose words are all right and none English); and Hinglish typed with only English enabled
("en<hinglish": `bench/mixed_hinglish_eval.txt`, chat; "en<htop": `bench/htop_hi-latn.txt`, requests to an assistant) and
with Hinglish enabled too ("en+hi-latn<hinglish"). Right words changed, off -> on, and the WER summed over the five levels:

| text | right words at n1 | clean | n1 | n2 | n3 | x | WER sum (%) |
|---|---|---|---|---|---|---|---|
| ar | 1579 | 10 -> 10 | 9 -> 9 | 3 -> 3 | 11 -> 11 | 5 -> 5 | 49.25 -> 48.65 |
| bg | 2676 | 45 -> 45 | 45 -> 45 | 17 -> 17 | 35 -> 35 | 20 -> 20 | 69.05 -> 68.41 |
| ca | 2988 | 3 -> 3 | 4 -> 4 | 3 -> 3 | 2 -> 2 | 2 -> 2 | 39.88 -> 38.55 |
| cs | 2326 | 4 -> 4 | 3 -> 3 | 1 -> 1 | 3 -> 3 | 1 -> 1 | 40.50 -> 39.83 |
| da | 2545 | 16 -> 16 | 17 -> 17 | 7 -> 7 | 10 -> 10 | 4 -> 4 | 52.13 -> 50.91 |
| el | 840 | 1 -> 1 | 1 -> 1 | 2 -> 2 | 1 -> 1 | 1 -> 1 | 30.68 -> 30.10 |
| fi | 1968 | 21 -> 21 | 22 -> 22 | 9 -> 9 | 17 -> 17 | 7 -> 7 | 65.45 -> 65.21 |
| he | 823 | 5 -> 5 | 8 -> 8 | 2 -> 2 | 5 -> 5 | 5 -> 5 | 50.23 -> 50.11 |
| hi | 1999 | 14 -> 14 | 12 -> 12 | 7 -> 7 | 14 -> 14 | 10 -> 10 | 29.86 -> 29.37 |
| hu | 2257 | 9 -> 9 | 6 -> 6 | 6 -> 6 | 9 -> 9 | 0 -> 0 | 65.49 -> 64.99 |
| id | 1973 | 1 -> 1 | 1 -> 1 | 1 -> 1 | 3 -> 3 | 1 -> 1 | 28.82 -> 28.38 |
| is | 2703 | 9 -> 9 | 10 -> 10 | 4 -> 4 | 9 -> 9 | 4 -> 4 | 57.05 -> 56.30 |
| lt | 1983 | 8 -> 8 | 6 -> 6 | 3 -> 3 | 9 -> 9 | 6 -> 6 | 52.05 -> 51.91 |
| lv | 1889 | 11 -> 11 | 13 -> 13 | 5 -> 5 | 11 -> 11 | 5 -> 5 | 43.27 -> 41.79 |
| nb | 2716 | 4 -> 4 | 3 -> 3 | 1 -> 1 | 0 -> 0 | 6 -> 6 | 51.36 -> 49.48 |
| nl | 2748 | 1 -> 1 | 0 -> 0 | 0 -> 0 | 1 -> 1 | 0 -> 0 | 34.42 -> 32.01 |
| pl | 2327 | 1 -> 1 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 1 -> 1 | 37.53 -> 37.04 |
| ro | 2131 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 1 -> 1 | 33.82 -> 32.86 |
| ru | 2525 | 8 -> 8 | 6 -> 6 | 4 -> 4 | 9 -> 9 | 3 -> 3 | 55.69 -> 55.02 |
| sk | 2389 | 16 -> 16 | 15 -> 15 | 9 -> 9 | 18 -> 18 | 6 -> 6 | 49.11 -> 48.67 |
| sl | 2394 | 12 -> 12 | 14 -> 14 | 5 -> 5 | 13 -> 13 | 7 -> 7 | 43.41 -> 42.33 |
| sv | 2291 | 1 -> 1 | 2 -> 2 | 0 -> 0 | 1 -> 1 | 0 -> 0 | 47.47 -> 46.46 |
| tr | 2200 | 11 -> 11 | 11 -> 11 | 5 -> 5 | 12 -> 12 | 3 -> 3 | 72.60 -> 72.24 |
| uk | 1951 | 7 -> 7 | 7 -> 7 | 2 -> 2 | 7 -> 7 | 4 -> 4 | 55.28 -> 54.31 |
| en<es | 3023 | 132 -> 132 | 131 -> 131 | 72 -> 72 | 123 -> 123 | 70 -> 70 | 99.80 -> 99.80 |
| en<fr | 3192 | 135 -> 135 | 135 -> 135 | 75 -> 75 | 139 -> 139 | 66 -> 66 | 90.90 -> 90.90 |
| en<de | 3196 | 344 -> 344 | 304 -> 304 | 209 -> 209 | 280 -> 280 | 172 -> 172 | 133.95 -> 133.95 |
| de<en | 3301 | 27 -> 27 | 22 -> 22 | 10 -> 10 | 22 -> 22 | 13 -> 13 | 79.83 -> 79.80 |
| es<en | 3367 | 32 -> 32 | 27 -> 27 | 19 -> 19 | 26 -> 26 | 13 -> 13 | 68.75 -> 68.72 |
| it<en | 3383 | 34 -> 34 | 27 -> 27 | 18 -> 18 | 24 -> 24 | 10 -> 10 | 67.27 -> 67.21 |
| en<hinglish | 1386 | 62 -> 62 | 53 -> 53 | 47 -> 47 | 48 -> 48 | 36 -> 36 | 67.46 -> 67.18 |
| en<htop | 2228 | 123 -> 123 | 96 -> 96 | 69 -> 69 | 91 -> 91 | 66 -> 66 | 80.87 -> 80.87 |
| en+hi-latn<hinglish | 1388 | 0 -> 0 | 2 -> 2 | 0 -> 0 | 0 -> 0 | 0 -> 0 | 37.23 -> 36.81 |

In none of the 33 sets at any of the five levels does it change more right words than off (WER sum over all 1880.46 ->
1860.17). It falls a little in the 24 languages and with Hinglish enabled, and barely moves where the text is out of the
dictionary, where every correction would change a right word. These are the sets and levels measured; a language or a
kind of text not here can still meet a correction 0.1.33 would not make.

**Cost.** The bar's question per key on the desktop JVM, same machine and run, off -> on (p50 / p95, µs, at n2): en Kaon text
79 / 735 -> 80 / 751, en Common Voice 85 / 864 -> 85 / 868, de 111 / 991 -> 111 / 998, fr 96 / 921 -> 99 / 951, es 146 /
983 -> 145 / 985, it 141 / 903 -> 143 / 907, pt 113 / 1035 -> 114 / 1046. The
extra work runs only for a word that 0.1.33 would not correct, and is a few dictionary lookups (the missed space: two per
split point; the word pairs: one or two); no table, model or download is added and nothing new is held in memory.

**Limits.** Simulated taps again: the gain is measured with a generic finger, and level x's rates are a guess, not
measured from people. The gain is small: the known-pair rule leaves a slip after a word whose pairs the dictionary does not
hold, at the start of a text and in a capitalised word. Turning the setting off brings back 0.1.33's rules exactly. A real
phone needs checking: fast two-thumb typing, names, and words of a second language that is not enabled.

## Hurried typing (after 0.1.39)

**More slips caught when typing in a hurry** (Settings, Typing, under *Catch slips when typing quickly*; on by default, dimmed
while *Auto-correct* or *Use where you tap* is off) adds corrections only where every rule above makes none, so it never
takes one away and never changes a word those rules would have changed differently. Like *Catch slips* it works from where
each letter was tapped, so it does nothing while *Use where you tap* is off (the switch keeps its own value), nor for a word
typed on a hardware keyboard or reopened after a cursor move. It does not depend on *Catch slips*. Off, every word is
corrected exactly as in 0.1.39: `HurriedCorrectionOffGoldenTest` types 550 lines (30 other sentences of each of six
languages at n2, n3 and level x, and 10 hand-written sentences) and compares them with what 0.1.39 typed
(`app/src/test/resources/hurried/hurried_off_0139.txt`, recorded on the code of v0.1.39).

**Why the slips were left.** `MissBreakdown` (`app/src/test/kotlin/io/github/namanwtf/kaon/bench/MissBreakdown.kt`,
`KAON_MISS_BENCH`, a diagnostic that asks the engine the same question as the keyboard and sorts every word left wrong by
why) on the tuning split at n2, with 0.1.39's rules:

| why the word was left wrong (n2, tuning split) | en | de | fr |
|---|---|---|---|
| words left wrong, of all words | 226 of 2602 | 520 of 2428 | 297 of 2430 |
| the best candidate was the right word, but rarer than Zipf 3.8 | 59 | 39 | 73 |
| ... but less than 1.0 ahead of the next | 21 | 39 | 25 |
| ... but capitalised inside a sentence (a German noun, or a name) | 28 | 204 | 19 |
| the slip spelled another real word (the typed word stayed) | 65 | 111 | 111 |
| the right word is not in the dictionary (German compounds, names) | 7 | 102 | 30 |
| one- or two-letter words | 22 | 2 | 8 |
| the right word was found but ranked below a more frequent one | 18 | 16 | 23 |
| other (edit budget, miscorrected, not found) | 6 | 7 | 8 |

The search nearly always found the intended word; it was the decision that left it: the frequency floor and the lead that
0.1.9 chose for letters alone, and, in German, the capital of every noun (the German dictionary holds its nouns in lower
case, so the capital cannot tell a noun from a name, and 0.1.39 never corrects a capitalised word inside a sentence). With
the taps known, the candidate's score (its frequency and its fit after the word before, less 2.4 per unit of the cost of
each changed letter as tapped) already says how likely the slip is; the setting trusts that score.

**What it adds** (`PredictionEngine.decideHurried`; every number is in `HurriedCorrection`). Only for a word of four
letters or more that is no word of any enabled language, not learned, not in capitals or mixed case, not ending in an
apostrophe; never a correction with a space, a dropped apostrophe or a completion. A word of four or five letters may have
only one letter changed: short words of a language that is not enabled are a key or two from a word as often as a slip is
("ein" is no "win", "vous" no "boys").

* **A slip the taps show.** Every letter the best candidate changes was tapped at a spatial cost of at most 0.3 towards
  the key it becomes (with the default spread, nearly a quarter of the way from the middle of its key towards that key; a
  tap in the middle of the key next door costs 0.57), no letter only gains or loses an accent, and the candidate scores at
  least 2.2 with a lead of 0.3 over the next (0.1.39: Zipf 3.8 and a lead of 1.0). It may be as rare as Zipf 3.4, the floor of
  *Catch slips*: rarer corrections fixed more on the bench, but the review sentences of *Catch slips* showed what they cost
  ("please use npm" became "bpm", Zipf 2.9; "the dojo" became "soho", 3.0).
* **A capitalised word inside a sentence only where nouns take a capital** (German and Luxembourgish as the first enabled
  language): each changed letter tapped at least a fifth of the way towards the other key (cost 0.35, chosen before the
  stricter 0.3 of the row above), a score of 2.6, and
  below a score of 3.2 only a word the dictionary's word pairs know after the word before it. A name typed with care, in
  the middle of its keys ("Birte", one key from "Bitte"), stays. In every other language a capital inside a sentence is a
  name, mostly, and stays as in 0.1.39; at the start of a sentence a capitalised word stays in every language ("Kaja" at the
  start of a sentence is no "Naja").
* **A slip that spelled a rarer real word**, of three letters or more, lower case (or capitalised at the start of a
  sentence), every changed letter tapped at a cost of at most 0.3, into a word of Zipf 4.5 or more that scores 2.0 more than
  the typed word, that the word pairs know after the word before it, and never when they know the typed word there.

It stores nothing new and asks nothing new of the phone: the taps are the ones *Use where you tap* already holds for the
word being typed, and the candidates are the ones the bar already ranked for that key; the rule is a few comparisons on
them (and for the pairs, one or two dictionary lookups), only for a word the rules above leave.

**How the numbers were chosen.** On the tuning split only (`NoiseBench`, `KAON_NOISE_SET=tune`, a grid file per run,
`KAON_NOISE_FEATURE=hurried`, the default: off is 0.1.39 with every other setting at its default, on adds this setting).
Sum of the committed WER (%) over n1, n2, n3 and x for English, German, French, Spanish, Italian and Portuguese, and where
right words were changed more often than off (language, level, how many more; off changes 61 of 66 700 right words
typed):

| setting | WER sum | more right words changed than off |
|---|---|---|
| off (0.1.39) | 238.86 | |
| score 2.6, lead 0.5, taps 0.6, capitals inside a German sentence and at the start | 199.44 | de n1 +1, n2 +1, n3 +3, pt n1 +1 |
| ... score 2.2, lead 0.3 | 190.10 | de n1 +1, n2 +1, n3 +3, fr n1 +1, es x +1, pt n1 +1, n3 +1 |
| ... and a slip that spelled a rarer real word, into a known pair | 188.55 | the same |
| ... a German capital below a score of 3.2 only into a known pair | 191.19 | de n3 +2, fr n1 +1, es x +1, pt n1 +1, n3 +1 |
| ... no capitalised word at the start of a sentence | 194.29 | de n3 +1, fr n1 +1, es x +1, pt n1 +1, n3 +1 |
| ... a German capital only with taps within 0.35 | 194.99 | the same |
| ... every slip with taps within 0.45 | 196.25 | de n3 +1, es x +1, pt n1 +1 |
| ... the rarest correction Zipf 3.0 | 199.49 | the same |
| ... the rarest correction Zipf 3.4 | 205.87 | de n3 +1, pt n1 +1 |
| ... every slip with taps within 0.3 | 208.74 | the same |
| ... a word of fewer than six letters with one letter changed only | 209.97 | the same |
| **... and of four letters or more (chosen)** | **211.36** | **none** |

The last three rows answer the cross-language check below, not the tuning split, which has no words of other languages:
on 11 of its sets (Arabic, Bulgarian, Finnish, Hindi, Icelandic and Hebrew text on their own layouts; Spanish, French and
German typed with English alone, English typed with Spanish alone, Hinglish-TOP typed with English alone) the row with
Zipf 3.4 changed 194 more right words than 0.1.39 over the five levels, most of them short words of the other language
("ein" to "win", "das" to "dad", "vous" to "boys", "nuit" to "unit"); taps within 0.3 took that to 87, one changed letter
under six letters to 75, four letters to 44. The tuning split pays 5.5 of the 33 points the setting gains there.

The real-word rule without the pairs (a gap of 2.0 or 1.5) fixed 40 to 70 more words on `MissBreakdown`'s count but changed
more valid typed words at clean and n1 (29 to 33 against 23), so it asks for a known pair. Every right word the tuning
found changed was removed by the rows after the first three: names ("Kaja" to "Naja" at the start of a sentence, German
"Heides" to "Beides" and "Humpe" to "Humor" inside one) and words the dictionary does not have, typed with a tap near the
edge towards a frequent word ("wehten" to "wehren", Portuguese "atribuo" to "atribui").
The first version also failed `StrongCorrectionReviewTest` (on must end as 0.1.33 for every sentence a review of *Catch
slips* found): "use npm" and "the dojo", with a letter pushed 0.4 of a key towards "bpm" and "soho", were changed with a
floor of 2.5; with 3.4 every review sentence ends as in 0.1.33.

**Results (held-out bench text).** `NoiseBench` with `KAON_NOISE_SET=heldout`: the bench's held-out text (Kaon's English
replay set and the Common Voice samples of `kaonBench`), each sentence typed once per level with the same seed for off and
on, at the levels of "Catch slips when typing quickly" above. Word error rate after auto-correct, off -> on (%); false
corrections, right words changed, off -> on (count):

| corpus | clean | n1 | n2 | n3 | x | false corrections (clean, n1, n2, n3, x) |
|---|---|---|---|---|---|---|
| en (Kaon text) | 0.00 -> 0.00 | 0.26 -> 0.26 | 6.47 -> 5.57 | 1.63 -> 1.41 | 14.49 -> 13.76 | 0 0 0 0 0 -> the same |
| en (Common Voice) | 0.03 -> 0.03 | 0.83 -> 0.74 | 8.81 -> 7.64 | 2.20 -> 1.86 | 18.25 -> 17.56 | 1 1 0 1 0 -> the same |
| de | 0.09 -> 0.09 | 2.68 -> 1.87 | 20.76 -> 14.99 | 5.81 -> 3.37 | 30.03 -> 25.79 | 3 3 0 1 3 -> the same |
| fr | 0.24 -> 0.24 | 1.59 -> 1.49 | 12.20 -> 10.85 | 3.17 -> 2.84 | 21.13 -> 20.03 | 8 5 2 7 4 -> 8 5 3 7 4 |
| es | 0.16 -> 0.16 | 1.22 -> 1.12 | 13.89 -> 12.22 | 3.20 -> 2.75 | 23.30 -> 22.11 | 5 4 2 5 3 -> the same |
| it | 0.07 -> 0.07 | 1.35 -> 1.18 | 13.06 -> 11.52 | 2.99 -> 2.47 | 23.59 -> 22.51 | 2 2 2 3 1 -> the same |
| pt | 0.08 -> 0.08 | 0.75 -> 0.71 | 9.21 -> 8.10 | 2.49 -> 2.17 | 17.43 -> 16.72 | 2 2 0 2 1 -> the same |

Over all 35 lines the WER sum falls from 262.78 to 233.62 (off here is 0.1.39, with *Catch slips* on; the table of *Catch
slips* above starts from 0.1.33). The mistyped words fixed at n2 rise from 76 to 80 % (English, Kaon text), 70 to 74 %
(English, Common Voice), 52 to 65 % (German), 58 to 63 % (French), 59 to 64 % (Spanish), 61 to 65 % (Italian) and 69 to 73 %
(Portuguese). Clean typing is unchanged everywhere. Of 86 860 right words typed (all levels) it changes 1 more than 0.1.39:
French "toutes mes dispositions" became "les" (n2: the real-word rule, its m tapped towards the l, with "toutes les" a
known pair and "toutes mes" not). The first tuning (taps within 0.45, three letters) gained more here (226.93) but also
changed Spanish "la nutación" into "mutación", and many words of other languages in the check below.

**Cross-language check.** (`KAON_NOISE_SET=cross`, all five levels, the sets of the check of *Catch slips* above plus
Hinglish-TOP typed with Hinglish alone, "hi-latn<htop"; off is 0.1.39.) Right words changed, off -> on, and the WER summed
over the five levels:

| text | right words at n1 | clean | n1 | n2 | n3 | x | WER sum (%) |
|---|---|---|---|---|---|---|---|
| ar | 1579 | 10 -> 10 | 9 -> 10 | 3 -> 3 | 11 -> 13 | 5 -> 5 | 48.65 -> 43.06 |
| bg | 2676 | 45 -> 45 | 45 -> 46 | 17 -> 17 | 35 -> 36 | 20 -> 21 | 68.41 -> 64.38 |
| ca | 2988 | 3 -> 3 | 4 -> 4 | 3 -> 3 | 2 -> 2 | 2 -> 2 | 38.55 -> 36.49 |
| cs | 2326 | 4 -> 4 | 3 -> 3 | 1 -> 1 | 3 -> 3 | 1 -> 1 | 39.83 -> 34.42 |
| da | 2545 | 16 -> 16 | 17 -> 17 | 7 -> 7 | 10 -> 10 | 4 -> 4 | 50.90 -> 47.88 |
| el | 840 | 1 -> 1 | 1 -> 1 | 2 -> 2 | 1 -> 1 | 1 -> 1 | 30.09 -> 28.69 |
| fi | 1968 | 21 -> 21 | 22 -> 22 | 9 -> 9 | 17 -> 17 | 7 -> 10 | 65.21 -> 60.89 |
| he | 823 | 5 -> 5 | 8 -> 8 | 2 -> 2 | 5 -> 5 | 5 -> 5 | 50.12 -> 43.72 |
| hi | 1999 | 14 -> 14 | 12 -> 12 | 7 -> 8 | 14 -> 14 | 10 -> 11 | 29.37 -> 28.25 |
| hu | 2257 | 9 -> 9 | 6 -> 6 | 6 -> 6 | 9 -> 9 | 0 -> 0 | 64.99 -> 60.01 |
| id | 1973 | 1 -> 1 | 1 -> 1 | 1 -> 1 | 3 -> 3 | 1 -> 1 | 28.38 -> 26.17 |
| is | 2703 | 9 -> 9 | 10 -> 11 | 4 -> 4 | 9 -> 9 | 4 -> 5 | 56.30 -> 53.31 |
| lt | 1983 | 8 -> 8 | 6 -> 6 | 3 -> 3 | 9 -> 9 | 6 -> 6 | 51.91 -> 44.13 |
| lv | 1889 | 11 -> 11 | 13 -> 13 | 5 -> 5 | 11 -> 11 | 5 -> 5 | 41.79 -> 38.14 |
| nb | 2716 | 4 -> 4 | 3 -> 4 | 1 -> 2 | 0 -> 0 | 6 -> 6 | 49.46 -> 46.25 |
| nl | 2748 | 1 -> 1 | 0 -> 0 | 0 -> 0 | 1 -> 1 | 0 -> 0 | 32.00 -> 28.74 |
| pl | 2327 | 1 -> 1 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 1 -> 1 | 37.03 -> 33.54 |
| ro | 2131 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 2 -> 2 | 1 -> 1 | 32.86 -> 28.16 |
| ru | 2525 | 8 -> 8 | 6 -> 6 | 4 -> 4 | 9 -> 9 | 3 -> 3 | 55.02 -> 48.93 |
| sk | 2389 | 16 -> 16 | 15 -> 15 | 9 -> 9 | 18 -> 18 | 6 -> 8 | 48.67 -> 44.71 |
| sl | 2394 | 12 -> 12 | 14 -> 15 | 5 -> 5 | 13 -> 13 | 7 -> 7 | 42.32 -> 39.36 |
| sv | 2291 | 1 -> 1 | 2 -> 2 | 0 -> 0 | 1 -> 1 | 0 -> 0 | 46.45 -> 42.42 |
| tr | 2200 | 11 -> 11 | 11 -> 11 | 5 -> 5 | 12 -> 12 | 3 -> 3 | 72.24 -> 65.63 |
| uk | 1951 | 7 -> 7 | 7 -> 7 | 2 -> 2 | 7 -> 7 | 4 -> 4 | 54.30 -> 50.40 |
| en<es | 3023 | 132 -> 132 | 131 -> 131 | 72 -> 72 | 123 -> 125 | 70 -> 71 | 99.81 -> 99.52 |
| en<fr | 3192 | 135 -> 135 | 135 -> 136 | 75 -> 76 | 139 -> 143 | 66 -> 70 | 90.88 -> 90.40 |
| en<de | 3196 | 344 -> 344 | 304 -> 305 | 209 -> 211 | 280 -> 283 | 172 -> 176 | 133.95 -> 134.10 |
| de<en | 3301 | 27 -> 27 | 22 -> 22 | 10 -> 10 | 22 -> 22 | 13 -> 13 | 79.81 -> 74.69 |
| es<en | 3367 | 32 -> 32 | 27 -> 27 | 19 -> 21 | 26 -> 27 | 13 -> 13 | 68.71 -> 66.50 |
| it<en | 3383 | 34 -> 34 | 27 -> 27 | 18 -> 18 | 24 -> 24 | 10 -> 10 | 67.22 -> 63.93 |
| en<hinglish | 1386 | 62 -> 62 | 53 -> 54 | 47 -> 49 | 48 -> 49 | 36 -> 38 | 67.18 -> 66.20 |
| en<htop | 2228 | 123 -> 123 | 96 -> 99 | 69 -> 70 | 91 -> 92 | 66 -> 66 | 80.87 -> 79.69 |
| en+hi-latn<hinglish | 1388 | 0 -> 0 | 2 -> 2 | 0 -> 0 | 0 -> 0 | 0 -> 0 | 36.81 -> 35.55 |
| hi-latn<htop | 2228 | 25 -> 25 | 26 -> 26 | 18 -> 18 | 20 -> 20 | 19 -> 19 | 49.63 -> 45.09 |

Clean typing changes nothing more anywhere. Under noise it changes 55 more right words than 0.1.39 of about 335 000 typed
(all sets and levels together; 0.02 %), 33 of them in the sets where one language is typed with another's dictionary, and
the WER sum falls from 1909.71 to 1793.33, in every set but "en<de" (133.95 -> 134.10). The words it changes are words the
dictionary does not have, one letter tapped well towards a key that makes a word: Hinglish "hain" typed with English alone
became "gain" and "pata" "para", French "dans" on English "fans", Arabic, Bulgarian, Finnish, Icelandic, Norwegian, Slovak
and Slovenian words of their own held-out text that the shipped dictionaries lack. The first tuning (taps within 0.45, words
of three letters) changed 229 more. Someone who types a language they have not enabled, or writes many words the
dictionary lacks, can turn the setting off, or enable that language.

**Cost.** The bar's question per key on the desktop JVM, off -> on in the same run (p50 / p95, µs, at n2), in the run of the
table above: en Kaon text 97 / 896 -> 117 / 1069, en Common Voice 103 / 1034 -> 117 / 1156, de 137 / 1192 -> 148 / 1316,
fr 141 / 1380 -> 117 / 1114, es 184 / 1270 -> 175 / 1157, it 238 / 1520 -> 170 / 1055, pt 141 / 1286 -> 134 / 1217. Per word
(every question asked while a word is typed and put in, its letters and its space), p50 / p95, µs: en Kaon text 532 / 3328
-> 591 / 3884, en Common Voice 579 / 4753 -> 612 / 5222, de 927 / 7537 -> 960 / 8235, fr 661 / 6091 -> 561 / 4962, es 1016 /
7139 -> 973 / 6657, it 1366 / 8755 -> 991 / 6170, pt 801 / 5631 -> 781 / 5421. The machine was shared and the differences
go both ways (English and German slower, Italian and French faster); in an earlier run on a quieter machine, with the first
tuning, they were within 4 % both ways (en Kaon text 100 / 923 -> 96 / 892 per key, 549 / 3415 -> 531 / 3288 per word). The
rule reads the candidates the bar has already ranked for that key and runs only for a word the rules above leave: a few
comparisons, and for the pairs one or two dictionary lookups. No table, model or download is added, nothing new is held in
memory and nothing runs in the background.

**On the emulator** (the head-to-head of [BENCHMARK.md](BENCHMARK.md), the same sentences and taps as for 0.1.39): n2
committed WER 11.57 -> 10.74 %, n1 0.56 and n3 4.91 % unchanged, false corrections the same at every level (clean 0.00, n1
0.58, n2 0.80, n3 0.00 %). HeliBoard has 5.79 and 2.15 %. Of Kaon's 16 wrong words at n3, 14 are in two sentences in which
a tap on the lower edge of n or b typed a space, which no correction undoes; at n2 two-letter words are the next largest
share (14 of 39).

**Limits.** Simulated taps again: the gain is measured with a generic finger. A word that is missing from the dictionary and
typed well towards the next key, one key from a frequent word, can still be changed (backspace right after brings it back,
as for any correction): 55 more right words changed in about 335 000 of the cross-language check, most where a language
is typed without its dictionary; and a right word after a word it rarely follows can become a word the pairs know there
(French "toutes mes" to "toutes les", the one more right word changed of 86 860 in the held-out text). German names inside
a sentence are safe only when typed in the middle of their keys; a German name with a letter near the edge of a key,
next to a frequent noun, can become that noun. German compounds that the dictionary does not hold (20 % of the German words
left wrong at n2) and slips that spell another real word that the pairs cannot tell apart stay. Turning the setting off
brings back 0.1.39's rules exactly.

## Outside the keyboard: Android's spell checker

The same engine, without the taps and without anything learned, can serve other apps as Android's spell checker (the red
underlines and their suggestions): the ranking is the suggestion bar's over the shipped dictionaries only (corrections, never
completions, and never a learned word, own word or taught correction), the recommended suggestion is what auto-correct would
type, and nothing is learned from the text. See [SPELLCHECK.md](SPELLCHECK.md).

## Privacy

The tap positions are held in memory for the word being typed and forgotten when the word is finished, deleted, replaced or
left (backspace forgets the removed letters' taps; a word put back for editing has none). They are never written anywhere, never learned from, and never leave the phone. *Learn how you type* stores what it always stored
(per-key offsets and counts, encrypted, [PRIVACY.md](PRIVACY.md)); this feature only reads it, and adds nothing to it in
any field, incognito or not.

## How the numbers were chosen

On a tuning split that the bench never measures: 300 other Common Voice sentences each for English, German and French
(`prediction/src/test/resources/bench/tune_cv_{en,de,fr}.txt`, `tools/bench/make_cv_sample.py --split tune`, seed 20261208,
drawn from the same pool as the held-out text but excluding every held-out sentence; one French sentence was dropped after
the draw for a word the repository does not carry, so French has 299). The search is `SpatialTuning`
(`app/src/test/kotlin/io/github/namanwtf/kaon/bench/SpatialTuning.kt`): the auto-correct part of the bench, on the tuning
split only, for each line of a grid. Hinglish was not tuned on at all. The held-out text was never used to choose anything.

Sum of the committed word error rate at n1, n2 and n3 over the three tuning languages (lower is better), and of the false
corrections at clean, n1, n2 and n3 (right words changed, %).

First, the shape and the costs, without the spatially sure rule (run while French still had 300 sentences):

| setting | WER sum | false corrections sum |
|---|---|---|
| letters only (as 0.1.9) | 88.49 | 0.97 |
| spread 0.3, first letter x1.0 | 71.81 | 1.24 |
| spread 0.4, first letter x1.0 | 69.58 | 1.33 |
| spread 0.5, first letter x1.0 | 71.70 | 1.55 |
| **spread 0.4, first letter x1.5 (chosen)** | **69.45** | **1.00** |
| ... with spread 0.35 | 69.89 | 0.95 |
| ... with weight 0.8 / 1.2 | 69.41 / 69.57 | 0.96 / 1.00 |
| ... with min cost 0.1, max cost 1.5 | 69.70, 69.38 | 1.00, 1.04 |
| ... with spread 0.35 down | 69.45 | 1.00 |
| ... with a larger margin (1.2) | 72.12 | 0.82 |

Then the spatially sure rule, as shipped (never for a word of another enabled language; French with 299 sentences, so the
letters-only line reads a little differently):

| setting | WER sum | false corrections sum |
|---|---|---|
| letters only (as 0.1.9) | 88.77 | 0.91 |
| spread 0.4, first letter x1.5, no sure rule | 70.04 | 0.90 |
| ... sure at 0.06, Zipf 2.5 | 65.55 | 0.90 |
| **... sure at 0.1, Zipf 2.5 (chosen)** | **63.36** | **0.90** |
| ... sure at 0.15, Zipf 2.5 | 61.36 | 0.90 |
| ... sure at 0.2, Zipf 2.5 | 60.48 | 0.90 |
| ... sure at 0.3, Zipf 2.5 | 58.79 | 0.90 |
| ... sure at 0.1 / 0.15, Zipf 3.0 | 64.68 / 63.16 | 0.90 / 0.90 |

On the tuning split the false corrections are the same at every threshold from 0.06 to 0.3, and a larger threshold fixes
more. 0.1 was chosen anyway, for what "sure" should mean: at 0.3 a tap a quarter of a key from the centre counted as sure,
and short words of another language one key from an English word were corrected that way ("ik" to "ok" with Dutch on). A
simulated finger does not show that kind of harm, so the threshold is the stricter one, at a cost of about 4.6 points of the
WER sum against 0.3.

## Results (held-out bench text)

`./gradlew kaonBench`, before (letters only, as 0.1.9 and as the setting off) and after (the setting on). Word error rate
after auto-correct (%), mistyped words fixed (%), false corrections (right words changed, %). n1, n2, n3 and clean are the
bench's tap noise levels ([BENCHMARK.md](BENCHMARK.md)).

| corpus | level | WER before -> after | fixed before -> after | false corrections before -> after |
|---|---|---|---|---|
| en (Kaon text) | n1 | 1.03 -> 0.64 | 66.2 -> 78.9 | 0.00 -> 0.00 |
| | n2 | 12.56 -> 7.29 | 55.1 -> 74.0 | 0.00 -> 0.00 |
| | n3 | 5.23 -> 1.71 | 43.8 -> 81.6 | 0.00 -> 0.00 |
| | clean | 0.00 -> 0.00 | | 0.00 -> 0.00 |
| en (Common Voice) | n1 | 1.26 -> 0.86 | 55.8 -> 70.5 | 0.06 -> 0.06 |
| | n2 | 14.96 -> 9.64 | 50.4 -> 68.0 | 0.04 -> 0.00 |
| | n3 | 5.69 -> 2.26 | 34.1 -> 74.2 | 0.06 -> 0.06 |
| | clean | 0.06 -> 0.03 | | 0.06 -> 0.03 |
| Hinglish | n1 | 0.58 -> 0.44 | 42.9 -> 57.1 | 0.00 -> 0.00 |
| | n2 | 14.85 -> 10.33 | 45.7 -> 62.2 | 0.00 -> 0.00 |
| | n3 | 5.82 -> 3.35 | 36.5 -> 63.5 | 0.00 -> 0.00 |
| | clean | 0.00 -> 0.00 | | 0.00 -> 0.00 |
| de (Common Voice) | n1 | 4.03 -> 3.25 | 46.1 -> 56.4 | 0.13 -> 0.10 |
| | n2 | 26.30 -> 20.88 | 37.2 -> 50.3 | 0.05 -> 0.16 |
| | n3 | 9.48 -> 6.47 | 29.7 -> 52.0 | 0.10 -> 0.07 |
| | clean | 0.12 -> 0.09 | | 0.12 -> 0.09 |
| fr (Common Voice) | n1 | 2.01 -> 1.46 | 41.2 -> 58.8 | 0.19 -> 0.19 |
| | n2 | 17.13 -> 12.80 | 40.8 -> 55.8 | 0.13 -> 0.09 |
| | n3 | 6.04 -> 3.60 | 36.7 -> 63.3 | 0.17 -> 0.20 |
| | clean | 0.21 -> 0.24 | | 0.21 -> 0.24 |

False corrections summed over all 20 lines: 1.32 before, 1.28 after. Three lines rise: German n2 (+0.11 point), French clean (+0.03)
and French n3 (+0.03); six fall, eleven stay. Typed valid words kept as typed fall a little
where the taps make a real-word slip worth correcting (German n2 98.7 -> 97.5 %, the others by 0.4 point or less).

Keystroke savings move by about +0.1 point in every language (en 40.1 -> 40.2 %, Common Voice English 34.5 -> 34.6 %,
Hinglish 37.3 -> 37.4 %, de 29.7 -> 29.8 %, fr 27.5 -> 27.6 %): the prediction runs now tap each letter in the middle of its
key, which makes the typed letters a little surer. The bar's question per key costs more CPU on the desktop JVM (same
machine, same run settings): en Common Voice p50 79 -> 81 µs and p95 779 -> 793 µs, en Kaon text 81 -> 88 / 690 -> 713 µs,
de 105 -> 118 / 883 -> 989 µs, fr 91 -> 94 / 842 -> 902 µs, Hinglish 78 -> 86 / 776 -> 821 µs. On the emulator
(`BenchTimingTest`, E2E log) the same questions with taps cost more at p95 than without (see the E2E log line "with taps").
With the setting on and another language enabled, that language's dictionary is held too (about 0.6 to 1.4 MB of memory each, at most
three).

## Limits

* The bench taps with a generic simulated finger (Gaussian noise, and a fixed offset at n3) and the spread was tuned on it.
  A real hand is not a Gaussian; how much of the gain holds on a phone needs real typing.
* Only a substituted letter is judged by its tap. A missed letter, an extra letter or two swapped letters keep their letter
  costs.
* When the view lays the keys out again under a word without ending it, each tap is put back on the key with the same
  name, or else on the first key of the same letter, keeping its place on the key. A fold, a rotation or switching the split
  keyboard ends the word first. On a page with fewer than ten letter keys (symbols) nothing is judged by position.
* The rule for a word that is valid as typed is unchanged (only a rare valid word with a much more frequent correction, and
  never by the sure rule), but the taps make such a correction win more often; a slip that spells another real word mostly
  stays.
* With *Careful auto-correct* off, the other enabled languages only block the sure rule. As in 0.1.9 they do not stop an
  ordinary correction, so a longer word of such a language one key from a frequent word of the main one can still be
  corrected.
* German compounds stay the hardest case (21 % of words wrong at n2 after correction with 0.1.39's rules, 15 % with *More
  slips caught when typing in a hurry*; a compound the dictionary does not hold is never corrected).
* The learned shapes follow *Learn how you type*: with it off, every key has the same plain shape.
* The pairs and the light grammar look only at the word right before (and, in the spell checker, the word after): a
  sentence start, a comma or a word that is in no list leaves the pair as typed. The keyboard never changes a word already
  put in, so "a apple" and "the the" are only marked by the spell checker, and only on Android 12 and later. People's strokes
  (FUTO) hold almost no contractions, so the swipe gain is measured on synthetic strokes of hand-written and repository
  sentences; to/too, your/you're and their/there are not judged while typing.
* The German and French pairs speak only after the words of their lists, so they leave most pair words alone (the "missed"
  column of "German and French"): das/dass and den/denn are only ever put back to the article, and "dass" after a verb
  ("ich glaube das") is never judged, as "das" fits there too. Their lists were chosen on written text (Common Voice,
  treebanks); chat was only imitated by taking the commas out. The French dictionary has no elided forms (m'a, t'a,
  qu'elle), so those pairs are for typed words only; so is wen/wenn, which chat uses loosely ("für wenn du Zeit hast").

## What to check on a real phone

* Fast typing with one thumb and with two: words with a slip on the edge of a key are fixed, and words typed right are not
  changed (watch names, short words and words of another enabled language).
* The split keyboard on a tablet or a foldable, and folding or unfolding mid-word.
* One-handed mode and the number row on and off.
* After some days of *Learn how you type*: whether corrections follow your own offsets (for example a habit of tapping low).
* That the bar's response is as quick as before (the E2E log line "KaonBench emulator: ..." is an emulator figure).
