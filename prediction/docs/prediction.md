# Prediction, auto-correct and user learning

Module `:prediction` (pure Kotlin/JVM, no Android imports). Dictionary format: [kdic-format.md](kdic-format.md);
how the dictionaries are built: `tools/dicts/README.md`.

## Using it from the keyboard

```kotlin
val en = KdicDictionary.read(context.assets.open("dicts/en.kdic"))         // ~3 ms, about 0.8 MB heap for English (the 0.57 MB file plus 4 bytes per word)
val de = KdicDictionary.read(context.assets.open("dicts/de.kdic"))
val user = UserDictionary.deserialize(file.readBytes())                     // or UserDictionary() on first run
val nb = neighbours(letters, centres)                                       // letter keys of the CURRENT layout
val engine = PredictionEngine(listOf(en, de), user, nb)                     // first = primary language

val p = engine.predict(typedWord, previousWord, max = 3, atSentenceStart = false)
p.suggestions        // strip content, best first, typed word not repeated
p.autoCorrect        // non-null: apply when the user ends the word (it is also suggestions[0])
engine.nextWords(previousWord)                                              // after a space; null = sentence start
```

* `Predictor.suggest(prefix, previousWord, max)` is the simple interface (strings only).
* The engine keeps no state between calls and is safe to share between threads; `UserDictionary` is synchronized.
* Build the `KeyNeighbours` again when the layout changes (`neighbours(letters, centres)` takes the letter keys and
  their centres in any consistent unit; `neighboursFromRows` is a shortcut for row-based layouts). Without it
  (`KeyNeighbours.NONE`) every wrong key costs the same and accuracy drops a little.
* Learning: call `user.learnTypedWord(word, knownInDictionary)` when the user finishes a word that they typed
  and kept, `user.learnPick(word, inDictionary)` when they tap a suggestion, `user.learnBigram(previous, next,
  previousKnown, nextKnown)` for each pair of consecutive words (`""` = sentence start; the flags say whether the word is
  in a main dictionary). Save with `user.serialize()` (UTF-8 text, a few hundred KB at most) and restore with
  `UserDictionary.deserialize(bytes)`; the app does the file I/O. `exportWordList()` / `importWordList()` give a plain
  word list in the user's own spelling ("Kaon", "iPhone"), `load(bytes, merge = true)` merges a backup, `clear()` /
  `forget(word)` delete. Entries decay with a 120-day half-life and are capped (5 000 words, 20 000 pairs, 1 000 pending
  words, 2 000 pending pairs).
  * A word is learned after it was typed twice, a tapped suggestion immediately. A pair is stored only when **both
    words are known** (dictionary, or already learned) and it was seen twice. **Anything below the threshold (a word
    typed once, a pair seen once) is kept in memory only and is never written to disk**, so a once-typed secret or typo
    does not reach the file. A pair can never hide a word that `learnedWords()` does not list.
  * Keys are lower-cased with the language's own rules: create the dictionary with `UserDictionary(locale =
    kdic.locale)` (or `deserialize(bytes, locale = ...)`), exactly as the engine does, otherwise Turkish "I" and the
    dotted capital would be looked up under different keys. `load()` and `importWordList()` skip lines whose key is not
    in that form and refuse inputs larger than `UserDictionary.MAX_FILE_BYTES` (4 MB; a real file is a few hundred KB).
  * **What the filter can and cannot do.** Only plain words (letters, apostrophes, hyphens; at least two letters; one
    letter only inside a known pair, e.g. "I") are ever stored: no numbers, e-mail addresses, URLs or symbols. A
    password that is made of letters only ("correcthorse") looks like a word, and a second typing would learn it. **The
    only protection against that is `user.learningEnabled = false`**, which the keyboard must set for password,
    incognito and no-personalised-learning fields: every `learn*` call then does nothing (tested), reads still work.
  * Words that end in an apostrophe, hyphen or middle dot ("teachers'") are never stored (a closing quote or a dash,
    not part of the word); `KdicSuggestionProvider` strips them before learning.
  * The caller decides what is learned. Do **not** call `learnTypedWord` for a word that was auto-corrected away or
    that the user backspaced (the user rejected it); `learnPick` the spelling the user then chose instead.
  * `load()`, `importWordList()`, `forget()` and `clear()` are explicit user actions and work while `learningEnabled`
    is false. `load()` and `importWordList()` stop adding at twice the cap while parsing (a 10 MB file cannot use
    more than a few hundred KB), ignore damaged lines, clamp dates to today and normalise text to NFC.
* Apostrophes: only en, fr and uk dictionaries contain words with them. The engine treats `'` as a letter.
* Input is normalised to NFC before every lookup (a typed "e" + combining accent finds "é"); `Prediction.typed` is the text as passed in.

## How the app uses it (`:app`, package `io.github.namanwtf.kaon.ime`)

* `KdicSuggestionProvider` implements `SuggestionProvider` with the engine. It is created by `SuggestionProviders.factory`
  (default) through `KaonPrediction`, the process-wide holder of the dictionary cache and the learned data.
* `KdicDictionaries` keeps exactly **one** dictionary in memory, the active layout's language (layout id `de_qwertz` -> `de.kdic`),
  read lazily from `assets/dicts/` on a background thread when input starts or the layout is shown (the first keystroke
  loads it itself if needed). `release()` (keyboard window hidden) frees it, saves the learned data and stops the thread.
* The keyboard view already publishes its letter keys; the service forwards them to the provider, which builds
  `neighbours(letters, centres)` from the real key rectangles. Any layout works, not only QWERTY.
* Auto-correct honours the "auto-correct" setting and the field type through `SuggestionRequest.allowAutoCorrect`;
  the strip shows the typed word, then the suggestions (the auto-correct word in bold).
* `UserDictionaryStore` keeps one `UserDictionary` per language in `files/learned/userdict_<lang>.txt` (app-private).
  A change schedules **one** save 30 s later on a background thread (temporary file, atomic rename); nothing is written per key.
  Learning is off (`learningEnabled = false`) in incognito and password fields, in fields that ask for no personalised
  learning, and with the "never learn" setting. The words typed in an ordinary field are stored as plain words and
  word pairs; they never leave the device (the keyboard has no network code; only the settings' user-tapped update check goes online, and it never sends them) and can be cleared, exported and imported.
* `LearnedDataActions` (`learnedWordCount`, `clearAll`, `exportTo`, `importFrom`) is the interface for the settings screen;
  `LearnedDataActions.NONE` does nothing, `KaonPrediction.learnedDataActions(context)` is the real implementation. The
  export is a private backup format (it carries the words, the word pairs and the undone corrections, the `R` lines, in plain text, so it must be kept private); `importFrom` also accepts a plain word list. Call them off the main thread. `learnedWords` / `forgetWord` list and remove single entries (a learned word, or an undone correction).
* The flick-up gesture's words come from `PredictionEngine.flickWords(typed, previousWord, atSentenceStart)`: one best word per
  next letter (`KdicFlickPredictor` puts each on its key). It walks the typed prefix's subtree once, adds the same bigram, user
  pick and learned-word evidence as `predict`, and with nothing typed uses a table of the best word per first letter that is
  built once per engine (3 to 8 ms on a desktop JVM, see `warmUp`; the app does it on a background thread). It keeps the three
  best words of each letter before the user's evidence is added, so a word the user picked or paired can take a letter from a
  more frequent one, and it drops words more than 3.5 score points below the best frequency-only word of the prefix or below
  an absolute floor (rare names, codes), unless the user's own data or the bigram tables vouch for them. Vowel signs of
  Indic scripts count as letters. About 0.05 ms per call on a desktop JVM.
* Swipe typing uses the same dictionary (`KdicSwipeWordSource`): every language with a dictionary and a letter layout can
  swipe. The lexicon (about 60 000 words, 2.4 MB) is built lazily on the swipe thread; on a desktop JVM that takes
  0.2 to 0.7 s the first time, so it starts when the keyboard is shown.
* French, Italian and Catalan elision ("l'h" -> "l'homme", "qu'el" -> "qu'elle"): the engine works on the part after the
  apostrophe and the head is put back in front of the suggestions; learning and next-word context use that part too.
  English keeps apostrophes inside words.
* Packaging: `*.kdic` are stored uncompressed in the APK (`noCompress`), and only the dictionaries of languages that have a
  layout are packaged (`-Pkaon.allDictionaries=true` packages all 35).

## How suggestions are ranked

`score = zipf(word) - 2.4 x editCost - 0.15 x extraLetters + userBoost + bigramBonus`

* `zipf = freq / 32` (a Zipf-like log scale: one point is 10x more frequent).
* Candidates: (a) completions of the typed text (case and accents ignored; an accent mismatch costs 0.1), found by a
  subtree walk; (b) words within a weighted edit distance of the whole typed word, found by a depth-first walk over
  the trie with one DP row per depth and pruning (`TrieSearch`). Budget by typed length: 3 letters 1.05, 4-5: 1.55,
  6+: 2.05 (cost units).
* Edit costs (`EditCosts`): transposition 0.4, adjacent-key substitution 0.5, other substitution 1.2 (x1.5 for the
  first letter), missing letter 0.85, extra letter 1.1, doubled letter 0.7, missing apostrophe 0.1, accent 0.1.
  Adjacent keys come from the layout (`neighbours`).
* `previousWord`: followers in the dictionary bigram table get up to +2.0; the user's own pairs up to +2.5. Followers
  that match the typed prefix are added even if they are not frequent enough to be found otherwise.
* Several dictionaries are searched and merged; later dictionaries lose 0.25 points each.
* Offensive-flagged words are never candidates.

## Auto-correct rule (conservative)

`Prediction.autoCorrect` is non-null only if all hold:

1. the typed word is not a number, URL, all-caps or mixed-case token, and (when capitalised) `atSentenceStart` is set
   (otherwise it may be a name);
2. it is not a valid word of any active dictionary or learned by the user, or it is a rare one (zipf < 3.4) and the
   candidate is at least 3.0 zipf points more frequent (`rareValidMargin`) and costs at most 0.75;
3. the best candidate is a real correction (same length class, not a longer completion), costs at most 0.75 / 1.25 / 1.6
   (3 letters / 4-7 / 8+), has zipf >= 3.8 and leads the runner-up by at least 1.0 score points;
4. exceptions: an apostrophe-only difference ("im" -> "I'm", "dont" -> "don't") is allowed when the typed word is
   not itself a word ("brides" is not turned into "bride's"); "cant", "wont", "whats" are valid words but are forced to
   the contractions (an English rule: applied when English is the primary dictionary, or when no other active
   dictionary has the word); a typed word whose dictionary spelling has capitals ("i", "paris", "iphone", "usa") is
   re-capitalised;
5. never applied: when the typed word ends in an apostrophe ("parents'", "players'": possessive plurals) or when the
   correction would drop a typed apostrophe ("ma'am" is not "mama"); and for German never for a pure "ss" for "ß"
   difference ("weiss" stays; "weiß" is offered as the first suggestion, because Swiss writing uses "ss").

6. (the keyboard, `InputLogic`, adds these before it asks the engine) never for a piece of a larger token (this also stops
   the engine forcing a dictionary spelling's capitals on it, which is an auto-correct; the automatic shift at a sentence
   start is separate): a word typed
   right after a digit or one of `@ # / \ _ . - : & + = ~` ("gmail" of john@gmail.com, "ms" of 5ms, "tag" of #tag, "app" of
   kaon.app) or right after letters of an existing word (the "ing" typed after "work"); a lone "i" before a period or a
   closing bracket is left alone ("i.e.", the list marker "i)"); words are corrected before a closing bracket or quote as well as before a space or punctuation.
   Known limit: the first piece of a bare host ("google" of google.com) cannot be told from a word until the period.
   An undone auto-correction is only learned when the word is then finished as typed, not at the undo itself.
   A word typed with the curly apostrophe is looked up as the straight one, and answers come back curly.
   A long press on a suggestion in the strip forgets a word the user taught the keyboard (`SuggestionProvider.forgetWord`;
   never a word of the dictionary, whose pairs and pick boost stay; on any other word the release picks it as usual).
   A word with a closing apostrophe that is not a dictionary word once the apostrophe is removed ("po'", "zorblax'") is not
   learned at all. All-capitals typing does not change a learned word's stored case.

Capitalisation is only forced for the entries of `tools/dicts/proper/en.txt`. The list leaves out every name that is also
an ordinary lower-case word (mars, mason, ken, joe, sam, leo, ben, dan, mike, harry, led, ram, un...), so a lower-case
typed word that is a common word is never rewritten; the cost is that such names are not capitalised for the user.
(Known remaining case: lower-case "china" becomes "China".)

Typed capitalisation is preserved on suggestions: "teh" -> "the", "Teh" -> "The", "TEH" -> "THE"; proper nouns, acronyms
and brands show their dictionary spelling ("Paris", "USA", "iPhone", "I'm").

## Careful auto-correct (0.1.6)

One switch, Settings > Typing > "Careful auto-correct", **off by default** (`KaonPrefs.carefulCorrection`), so everyone who
updates gets exactly the behaviour of 0.1.5. Off means: the engine with `PredictionConfig(slipGuards = false, honourReverted = false)`,
no recent-word boost, no other-language dictionary read, no code check, undone corrections not remembered (tests compare both
settings word by word). On adds the items below. They are not "only more careful": the short-word guard trades some fixes for
fewer rewrites of correct words (numbers below), and the net gain on longer words comes from the margins.

* **Slip classification** (`Slips`): the single edit between the typed word and a candidate is a swap, a neighbouring key (from the
  layout the keyboard shows; never the first letter), a doubled letter, an apostrophe or an accent (likely slips), or a missing /
  extra letter, a far-away key or more than one edit (not likely).
* **Short-word guard**: a typed word of up to 4 letters is only auto-corrected for a likely slip into a word at least Zipf 4.5.
  Longer words are as before, except that a likely slip needs a lead of 0.7 score points over the runner-up instead of 1.0 (a
  slip is the most trustworthy correction) and a correction that is not a likely slip needs 1.0 (as in 0.1.5).
  Without layout information (`KeyNeighbours.NONE`) the guards do nothing.
* **Contractions**: an apostrophe-only contraction typed without the apostrophe ("dont", "thatd", "wholl") needs a lead of only 0.3,
  but only for the closed list `PredictionEngine.CONTRACTION_FORMS` (n't forms, I'm, 're, 've, 'll, 'd, and 's after it, he, she, that,
  what, who, there, here, where, how, when, why, let). Possessives and noise forms in the dictionary ("andrea's", "havn't", "shan't") keep
  the 0.1.5 margin of 1.0 and are not produced from "andreas", "havnt", "shant". English only: the French, Italian and Catalan dictionaries
  have no elided forms.
* **Undone corrections** (`UserDictionary.rememberReverted`): when the user undoes an auto-correction and then finishes the word
  unchanged, that pair (typed to corrected, case ignored) is not made again, but stays on the strip. Stored with the learned
  words (`R` lines in `userdict_<lang>.txt`, ignored by older versions, included in the export and import), at most 300, forgotten
  after a year, never recorded while learning is off (incognito, password fields, "never learn") and not while Careful auto-correct
  is off. Cleared by "Clear learned words"; listed on Settings > Privacy > See learned words, where each can be removed (also for a
  typed word that is a dictionary word, which is not a learned word). Plain words only.
* **Names and places** ("Learn names and places", on by default; off is 0.1.8): a capital the start of a sentence gave is not a vote
  for a learned word's case, the user's names are offered after the words names mostly follow in their own typing (`N` lines in
  `userdict_<lang>.txt`, ignored by older versions), and learned words reach the swipe lexicon. See `docs/LEARNING_STYLE.md`.
* **Words the user typed twice** are never corrected (learned words, as before); capitalised, ALL-CAPS and mixed-case words
  (camelCase) are never corrected (as before; now covered by tests).
* **Code**: the word after one of the two previous whitespace-separated pieces that is snake_case, camelCase (a lower-case start with
  a capital inside: `getUser`, `obj.fooBar`; not brand names such as YouTube, WhatsApp, iPhone, macOS), a path (`/a/b`, `~/x`, `./x`,
  `a/b/c/d`, or two slashes with a dot, underscore, hyphen or digit; not "yes/no/maybe"), a file name, a call, a flag, a shell variable
  or contains an operator is not auto-corrected (`TextUtil.looksLikeCode`).
* **Other enabled languages** (same script, at most 3, only read while Careful auto-correct is on): a typed word that another
  enabled language knows is not auto-corrected unless the correction is more frequent than that word by more than 0.5 Zipf, and an
  apostrophe-only contraction is not stopped by it, see `docs/MULTILANGUAGE.md`. Suggestions and ranking are unchanged.
* **Recent words** (`SessionBoost`): a word of the dictionary that the user typed lately gets up to +0.9 score points (a
  fraction of one Zipf step), +0.45 per use, halving every 15 minutes, 200 words at most, memory only (never written, gone with
  the process, never recorded in incognito or password fields, emptied by "Clear learned words"). Words not in a dictionary are never
  offered because of it.

### Which part does what (`GuardAblationTest`, 500 fix rows = the typo table plus the fix rows of our corpus; 3000 correct short words)

| setting | short-word fixes right (of 107) | longer fixes right (of 393) | wrong changes | correct short words rewritten (of 3000) |
|---|---|---|---|---|
| 0.1.5 (no guards) | 82 | 330 | 3 | 54 |
| short-word guard only | 77 | 330 | 3 | 39 |
| margins only | 85 | 333 | 3 | 58 |
| both (Careful auto-correct on) | 79 | 333 | 3 | 43 |

Read plainly: the short-word guard alone gives up 5 short fixes (about 5 points of the short typos) to stop 15 of 3000 correct short
words (0.5 points) being rewritten; the margins give back 3 short fixes and add 3 longer ones but rewrite 4 more correct words. The
net of both: 3 fewer short fixes, 3 more longer fixes, 11 fewer rewritten correct words. That is a trade, not a free gain, which is
why the switch is off by default.

### Measured on our own corpus (`guards_en.tsv`, 291 rows we wrote for this; shipped `en.kdic`, QWERTY)

Numbers from `GuardCorpusTest` (also written to `build/reports/prediction/guard-corpus.txt`). "Right" = result as expected; "wrong"
= changed into something unexpected (re-capitalisation such as "spotify" -> "Spotify" is counted separately and not as wrong).

| category (rows) | 0.1.5 right / wrong | 0.1.6 right / wrong |
|---|---|---|
| TS: slips in short words (47) | 36 / 1 | 35 / 1 |
| TL: slips in longer words (69) | 53 / 1 | 53 / 1 |
| CO: contractions without apostrophe (28) | 27 / 0 | 27 / 0 |
| VS: correct short words, slang (67) | 62 / 4 | 63 / 3 |
| VN: names, brands, tech words (50) | 40 / 2 | 41 / 1 |
| UC: all capitals (20) | 20 / 0 | 20 / 0 |
| CV: valid words that look like contractions (10) | 10 / 0 | 10 / 0 |

Only three rows differ: "wasm" and "vlog" are no longer turned into "was" and "blog" (gained), and "yhe" is no longer turned
into "the" (lost: a first-letter slip in a short word is left to the strip).

On the older 454-row typo table the right auto-corrections are unchanged (84.4 %, wrong 0.4 %), and the replaced share of correct
dictionary words fell from 108 to 95 (0.18 % to 0.16 %; rare words 105 to 92). The honest reading: the engine was already
conservative, so the guards remove two wrong changes in the corpus and cost one short fix. The corpus is small and written by us; real
typing will differ. What stays wrong: correct words missing from the dictionary that are one likely slip from a frequent word
("oof", "nit", "yeet", "gradle").

### English fixes with another language switched on (`OtherLanguageMeasureTest`, 500 fix rows, 412 fixed by English alone)

Fixes lost when one other language is enabled next to English (Careful auto-correct on): de 0, es 0, fr 0, nl 0, ca 0, id 0, ms 0,
fil 0, pt 0, it 0, da 0, nb 0, pl 0, sv 1 ("adress", a Swedish word), tr 1 ("paralel", a Turkish word). Between 3 and 11 of the typo
rows are also words of the other language, which is what the earlier rule (any word of another language blocks every correction) would
have blocked; the reviewer's count on his own 598-row set was 5 to 14 per language. The price of the new rule: frequent words of the other
language that English would rewrite (words of zipf 4.5 or more that English does not know) are still rewritten when English offers a word
more than 0.5 Zipf more frequent: de 31 of 141, es 17 of 182, fr 25 of 190, nl 28 of 160, id 12 of 148, fil 15 of 91 (all languages:
`build/reports/prediction/other-languages.txt`). Without the other language enabled (0.1.5) all of them are rewritten.

## Measured accuracy (run by `./gradlew :prediction:test`, reports in `prediction/build/reports/prediction/`)

**English typo table** (`src/test/resources/typos_en.tsv`): 454 hand-written typos with the expected correction
(transpositions, adjacent-key slips, doubled/missed/extra letters, common misspellings, missing apostrophes, a few with
a previous word). The rows were shuffled with a fixed seed into two halves. The cost weights were tuned (coordinate
descent, then rounded by hand) on the **dev** half only; the **test** half was not looked at until the parameters were
frozen. Top-1 = expected word is first, top-3 = among the first three, auto = what space would apply.

| split | n | top-1 | top-3 | auto-correct right | auto-correct wrong | left alone |
|---|---|---|---|---|---|---|
| dev (tuned on) | 227 | 96.9 % | 99.6 % | 84.6 % | 0.4 % | 15.0 % |
| test (held out) | 227 | 96.0 % | 98.7 % | 84.1 % | 0.4 % | 15.4 % |

Honesty about the held-out half: the cost weights were frozen before it was looked at, but one parameter was changed
after the review round, `rareValidMargin` (2.0 to 3.0), and that choice was checked against the **whole** 454-row table
(dev and test together) next to the false-positive numbers below. The table did not change (identical for margins 2.0, 2.5
and 3.0), so nothing was fitted to it, but the test half is not untouched for this one parameter.

Held-out by kind: adjacent-key slips 100 / 100 % (top-1 / top-3), transpositions 96.4 / 100 %, doubled/missed/extra
letters and misspellings 92.4 / 96.7 %, missing apostrophes 100 / 100 %.

Caveats, honestly: the table was written by the author of the engine, for words that are in the dictionary, mostly
one error per word, so real-world numbers will be lower. A second, automatic check (not used for tuning) applies
one random slip (not the first letter) to 2 918 of the 3 000 most frequent 5-10 letter words: top-1 90.3 %, top-3
94.1 %, auto-correct right 88-90 % for adjacent/transposed/doubled/inserted letters (52 % for dropped letters, which are
left alone 41 % of the time), **wrong 3.3-7.3 %**, because many single slips give a different valid-looking neighbour of
a similar frequency.

**False positives: correct words that auto-correct changes** (`AccuracyTest.correctlyTypedWordsAreNotAutoCorrected`,
every non-offensive word of `en.kdic` typed exactly as spelled; the replacement is compared with the typed string, so a
capitalisation rewrite counts separately). Numbers of the shipped dictionary:

| measure | result |
|---|---|
| frequency-weighted tokens (each word counted as often as it is used) | **0.010 %** are replaced by another word |
| all 59 931 dictionary words | 108 (0.18 %) replaced; 600 more only re-capitalised ("london" -> "London", intended) |
| rare words (zipf < 3.4, 43 195 of them) | **105 (0.24 %)** replaced, e.g. "ans" -> "and", "tue" -> "the", "haas" -> "has" |
| valid words that the dictionary does not contain (99 modern words and compounds) | **11 (11 %)** replaced, e.g. backend -> backed, yeet -> yet, vlog -> blog, fanfic -> fabric |

Read this honestly. The two cheap numbers (weighted tokens, frequent words) are small because the engine never touches a
word with zipf >= 3.4. The 0.24 % of rare words are mostly dictionary-tail typos that are themselves one slip from a
frequent word. **The 11 % are the real cost**: a correct word that is not in the 60 000-word dictionary looks exactly
like a typo and is replaced when a frequent word is one cheap edit away (the user can backspace to undo, and a word typed
twice is learned). Only 3 of the 108 are by design: "cant" -> "can't", "wont" -> "won't", "whats" -> "what's".
Earlier versions replaced about 1.7-2.0 % of the rare valid words, mainly plurals with an added "'s" ("brides" ->
"bride's"); that rule now needs a non-word, and the rare-word margin was raised from 2.0 to 3.0 zipf points. For
reference the same run with the old margin gives 0.95 % of rare words and 0.030 % weighted tokens; the typo table
above is identical for margins 2.0, 2.5 and 3.0. The shipped engine does not use a stronger rule for the out-of-dictionary
words because it cannot tell them from typos.

**Every language**: for each of the 35 dictionaries, 321-373 frequent words with two swapped letters are corrected
into the top 3 100 % of the time (with no layout information); this only shows that every dictionary works with the
engine, not language-specific quality. Multilingual typing is covered by tests (a German word typed with English as
primary language is valid, never auto-corrected, and typos in either language are corrected).

**Damaged or forged dictionary files** (`KdicHostileInputTest`): header bit flips, forged word and section counts, a
forged sibling skip (including the 13-byte trie that used to make `contains` loop), forged bigram and cased counts,
100 000-deep tries, every truncation, and thousands of random mutants with a recomputed checksum. `read()` either
throws `KdicFormatException` or returns a dictionary on which every query and the engine run safely; no hang, no
out-of-memory, no other exception type.

**Speed** (desktop JVM, 60k-word English dictionary, 15 004 mixed queries: every prefix of a word, typos, next-word):
`predict()` p50 0.29 ms, p95 1.1 ms, p99 1.3 ms; long typo'd words (9+ letters, the worst case) p50 1.03 ms, p95 1.3 ms
(thread CPU time). Loading `en.kdic` (parse, CRC-32 over the whole file, structural scan) takes about 3 ms on this machine. Android's runtime is slower than a desktop JIT: expect a few ms
at worst, so run prediction off the main thread or accept one frame of latency for long words.

## Not done / limits

* Elision is handled in the app layer (`Elision`) for fr, it and ca with a fixed list of heads; other elision languages
  are not covered.
* Only one language is searched at a time (the layout's). Since 0.1.6 the other enabled languages are also asked whether a
  typed word is a word (never searched), see `docs/MULTILANGUAGE.md`. The engine itself supports searching several
  dictionaries (see `PredictionEngine`); the app does not use that yet.
* No capitalisation data except for English (see `tools/dicts/README.md`); next-word tables for every shipped language but Malay and Filipino (English from book text, the others from Common Voice and Universal Dependencies sentences: formal text, `tools/dicts/README.md` step 7b).
* Names that are also everyday words are not capitalised (see above); a typed lower-case "china" becomes "China".
* No morphological or grammatical model: "their/there/they're", "its/it's" and the like are not disambiguated beyond
  the bigram bonus, and valid words are never replaced.
* The suggestion cost model was only tuned on English with a QWERTY layout.
