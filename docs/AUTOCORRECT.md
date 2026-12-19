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
review 65.9 to 64.9 % (16 fixed, 20 broken: "think hell exists" and "a lose-lose", 10 draws each). Before the review the
numbers were 71.5 % (201 / 0), 76.5 % (209 / 0) and 88.6 % (29 / 0): the difference is the plain words ("was ill", "your
id"), given up so that a right contraction is never turned into a word. People's strokes (FUTO, Wikipedia-like sentences
with the apostrophes taken out, so almost no contractions): before the review no swipe changed on the test split (top-1 with
context 89.7 % either way) and one on the validation split, wrong either way ("member I'd" for "member of" became "member
id"); that change was a plain word, which the rule no longer asks for, and the review only took words out of the lists, so
no swipe of either split can change now (not re-run); decode time the same (p95 2.40 against 2.39 ms). Typed with exact taps
(`ContextTypingBench`, every pair word of the sentences typed after the sentence before it, once as written and once as its
other word or without its apostrophe): what a space puts in is the same as 0.1.30 for every word, and the word meant is in
the middle slot for 53 of 58 such mistakes against 37 in 0.1.30 (tune), 48 of 54 against 34 (test) and 50 of 64 against 17 (corpora): the gain is then/than, lose/loose and affect/effect, as 0.1.30 already offered the apostrophe twins first.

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

## Stronger correction for fast typing (after 0.1.33)

**Stronger correction for fast typing** (Settings, Typing, under *Use where you tap to correct words*; on by default,
dimmed while *Auto-correct* is off) adds corrections only where the rules above make none, so it never takes one away and
never changes a word those rules would have changed differently. Off, every word is corrected exactly as in 0.1.33:
`StrongCorrectionOffGoldenTest` types 374 lines (30 sentences of each of six languages at n2 and at level x below, and 14
hand-written sentences with exact taps) and compares them with what 0.1.33 typed (`app/src/test/resources/strong/strong_off_0133.txt`,
recorded at tag v0.1.33).

**What it adds** (`PredictionEngine.decideStrong`; every number is in `StrongCorrection`). Never for a word of another
enabled language, a learned word, a word in capitals or mixed case, or a word that ends in an apostrophe.

* **A slip the taps show.** The best candidate changes letters only where the taps support it: every changed letter was
  tapped near the key it becomes (spatial cost at most 0.5 each, about a third of a key from the shared edge), and no
  letter only gains or loses an accent. Then the candidate needs a lead of 0.5 over the next one (instead of 1.0), may be
  as rare as Zipf 2.5 (instead of 3.8) and may cost 1.6 times the edit budget. This is what fixes words with two or three
  slipped letters, and rarer words ("malugnant" to "malignant").
* **Two-letter words** ("js" to "is"): when the changed letters together cost at most 0.25 and the word is at least Zipf 4.5.
* **Capitalised words.** 0.1.33 never corrects a capitalised word inside a sentence (a name, mostly; in German every noun).
  Here it may, when exactly one letter changes, tapped within 0.35 of its key, into a word of Zipf 3.0 or more ("Gwrman"
  to "German"). A name typed in the middle of its keys is left alone.
* **One-letter words** ("O" or "U" for "I", "s" for "a"): a one-letter word of the language at least Zipf 6, tapped within
  0.25 of its key, for a letter that is no word (or one at least 3 Zipf rarer). A capital inside a sentence is taken for an
  initial ("Jesse L. Lasky") and only becomes a word that is itself written with a capital ("I"); chat shorthand such as "u"
  stays while *Leave chat shorthand as you type it* is on (the default).
* **A rare real word for a very frequent one** the taps support (both letters' costs as above): a typed word of Zipf 4.0 or
  less, a correction at least 3 Zipf more frequent (so Zipf 7 for a word of 4) and at least 4.5.
* **A missed space.** A word that is no word but two frequent words run together ("ofthe" to "of the"), each of Zipf 4 or
  more, one of them Zipf 6 or more, that the dictionary's word pairs know as a pair, and that beats the best single word by
  1 (log10, with the missing space costed as a missed letter). A letter of the bottom row tapped low, towards the space bar,
  may be the space itself ("germanbunity" to "german unity"). An unknown compound of ordinary words ("dataset") and German
  compounds (no known pair) stay as typed. The two words are learned one by one, never as one word with a space, and
  backspace right after brings the typed letters back as for any correction.

It stores nothing new: what is learned is what typing those words always taught, and the taps are the ones *Use where you
tap* already holds for the word being typed.

**How the numbers were chosen.** On the tuning split only (300 Common Voice sentences per language,
`prediction/src/test/resources/bench/tune_cv_<lang>.txt`, never the held-out text), with `NoiseBench`
(`app/src/test/kotlin/io/github/namanwtf/kaon/bench/NoiseBench.kt`, `KAON_NOISE_SET=tune`, a grid file per run). Sum of the
committed word error rate (%) over clean, n1, n2, n3 and x, and of the false corrections (right words changed, %), over
English, German and French, then Spanish, Italian and Portuguese (the last three only from the fourth line on):

| setting | WER sum en+de+fr | false corrections | WER sum es+it+pt | false corrections |
|---|---|---|---|---|
| off (0.1.33) | 135.81 | 1.68 | 112.84 | 1.22 |
| first try: lead 0.7, Zipf 3.0, taps' support optional | 105.14 | 2.32 | | |
| ... lead 0.5 / 0.9 | 101.78 / 108.54 | 2.55 / 1.94 | | |
| only with the taps' support | 106.03 | 1.75 | | |
| ... and one-letter words | 105.49 | 1.75 | 83.57 | 1.36 |
| ... lead 0.5, Zipf 2.5 | 98.40 | 1.89 | | |
| ... taps within 0.5 (names too) | 95.01 | 2.20 | 75.58 | 1.54 |
| ... names within 0.35 and Zipf 3.0 | 98.58 | 1.93 | 77.78 | 1.43 |
| ... and a real word up to Zipf 3.5 | 95.61 | 1.93 | 73.64 | 1.43 |
| ... names with one letter changed | 99.35 | 1.86 | 75.90 | 1.34 |
| **... and a real word up to Zipf 4.0 (chosen)** | **95.10** | **1.86** | **73.20** | **1.34** |
| ... a real word up to 4.5 / 5.0 | 94.90 / 94.86 | 1.86 / 1.86 | 72.69 / 72.43 | 1.34 / 1.34 |
| ... names with two letters changed | 91.94 | 1.93 | 71.21 | 1.34 |
| ... words the taps do not support with 1.3 times the budget | 97.65 | 1.93 | 77.23 | 2.04 |

Names were held to one changed letter at a cost of 3 to 4 points of the WER sum: the false corrections the looser rule
adds are names typed right ("Humpe" to "Humor", "Defoe" to "Error"), the complaint people make most about auto-correct.
After the table, one bug was fixed: an accent put in or taken out counted as a change the taps supported ("dallé" to
"dalle" in clean typing); it no longer does.

**Results (held-out bench text).** `NoiseBench` with `KAON_NOISE_SET=heldout`: the bench's held-out text (Kaon's English
replay set and the Common Voice samples of `kaonBench`), each sentence typed once per level with the same seed for off and
on. Levels: clean (every letter in the middle of its key), n1, n2, n3 ([BENCHMARK.md](BENCHMARK.md)) and x: n2 plus the slips a
tap model does not make (per letter: 1 % left out, 1 % swapped with the next, 1 % an extra tap, 0.5 % a bottom-row letter
typed as a space; per space: 1.5 % not registered, 1.5 % tapped high onto the letter above the space bar). Word error rate
after auto-correct, off -> on (%); false corrections, right words changed, off -> on (count of right words in brackets):

| corpus | clean | n1 | n2 | n3 | x | false corrections (clean, n1, n2, n3, x) |
|---|---|---|---|---|---|---|
| en (Kaon text) | 0.00 -> 0.00 | 0.30 -> 0.26 | 6.69 -> 4.33 | 1.67 -> 1.03 | 14.92 -> 12.94 | 0 0 0 0 0 -> the same |
| en (Common Voice) | 0.03 -> 0.03 | 0.83 -> 0.51 | 9.07 -> 5.26 | 2.26 -> 1.57 | 18.62 -> 15.39 | 1 1 0 1 0 -> the same |
| de | 0.09 -> 0.09 | 2.74 -> 1.66 | 21.13 -> 12.85 | 5.81 -> 2.71 | 30.60 -> 23.14 | 3 3 0 1 2 -> 3 3 1 2 2 |
| fr | 0.24 -> 0.24 | 1.68 -> 1.10 | 13.29 -> 8.45 | 3.35 -> 2.23 | 22.13 -> 17.10 | 8 5 2 7 3 -> the same |
| es | 0.16 -> 0.16 | 1.44 -> 0.70 | 14.94 -> 6.88 | 3.58 -> 1.60 | 24.22 -> 17.82 | 5 4 2 5 1 -> 5 5 2 7 1 |
| it | 0.07 -> 0.07 | 1.38 -> 0.69 | 13.49 -> 7.50 | 3.06 -> 1.58 | 23.92 -> 19.05 | 2 2 2 3 0 -> 2 2 4 4 2 |
| pt | 0.08 -> 0.08 | 0.79 -> 0.43 | 9.68 -> 4.90 | 2.96 -> 1.26 | 17.91 -> 13.20 | 2 2 0 2 0 -> the same |

Over all 35 lines the WER sum falls from 272.48 to 186.17 (en+de+fr 155.09 -> 110.53, es+it+pt 117.39 -> 75.64); the
mistyped words fixed at n2 rise from 51 to 70 % (German) and from 69 to 82 % (Common Voice English). Clean typing is
unchanged in every language. 10 more right words are changed, all in German, Spanish and Italian under noise, out of about
63 000 right words typed under noise: words the dictionaries do not have, typed with a slip-like tap, that become the
frequent word one key away ("notorische" to "motorische", "von" to "con" in a Spanish sentence, "argentati" to "argentato",
"Puja" to "Puma"). English, French and Portuguese change no more right words than 0.1.33.

What is left: real-word errors (a slip that spells another real word, 2.3 to 3.8 % of the words at n2: "sound" for
"round") stay unless the typed word is rare; at level x, words split by a stray space ("o n") and two words joined by a
tap that missed the space bar into a letter not on the bottom row stay as typed.

**Cost.** The bar's question per key on the desktop JVM, same machine and run, off -> on (p50 / p95, µs, at n2): en Kaon text
82 / 759 -> 80 / 748, en Common Voice 84 / 854 -> 85 / 854, de 111 / 989 -> 115 / 1000, fr 97 / 931 -> 98 / 936, es 150 /
995 -> 154 / 997, it 145 / 899 -> 149 / 912, pt 114 / 1034 -> 119 / 1062. The extra work runs only for a word that 0.1.33
would not correct, and is a few dictionary lookups (the missed space: two per split point); no table, model or download is
added and nothing new is held in memory.

**Limits.** Simulated taps again: the gain is measured with a generic finger, and level x's rates are a guess, not
measured from people. A capitalised word with two slips stays as typed. A word missing from the dictionaries and typed with
a tap near another key can now become the frequent word one key away a little more often (the 10 words above); turning
the setting off brings back 0.1.33's rules exactly. A real phone needs checking: fast two-thumb typing, names, and words of a
second language that is not enabled.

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
* German compounds stay the hardest case (21 % of words wrong at n2 after correction).
* The learned shapes follow *Learn how you type*: with it off, every key has the same plain shape.
* The pairs and the light grammar look only at the word right before (and, in the spell checker, the word after): a
  sentence start, a comma or a word that is in no list leaves the pair as typed. The keyboard never changes a word already
  put in, so "a apple" and "the the" are only marked by the spell checker, and only on Android 12 and later. People's strokes
  (FUTO) hold almost no contractions, so the swipe gain is measured on synthetic strokes of hand-written and repository
  sentences; to/too, your/you're and their/there are not judged while typing.

## What to check on a real phone

* Fast typing with one thumb and with two: words with a slip on the edge of a key are fixed, and words typed right are not
  changed (watch names, short words and words of another enabled language).
* The split keyboard on a tablet or a foldable, and folding or unfolding mid-word.
* One-handed mode and the number row on and off.
* After some days of *Learn how you type*: whether corrections follow your own offsets (for example a habit of tapping low).
* That the bar's response is as quick as before (the E2E log line "KaonBench emulator: ..." is an emulator figure).
