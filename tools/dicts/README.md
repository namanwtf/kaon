# Dictionary build

Builds Kaon's `.kdic` dictionaries (format: `prediction/docs/kdic-format.md`) into `app/src/main/assets/dicts/`.
The files are committed, so nobody needs Python to build the app; run this only to regenerate them.

```
python -m venv venv
venv/bin/pip install -r requirements.txt        # wordfreq 3.1.1, regex, symspellpy 6.10.2, pyspellchecker
venv/bin/python build_dicts.py                  # all languages, ~40 s
venv/bin/python build_dicts.py --langs en,de    # a subset
```

Outputs: `<lang>.kdic` for 35 languages (the 20 required ones: en de fr es it pt nl sv da nb fi pl cs ru uk el tr he ar hi;
plus ca bg hu ro id sk sl lt lv is mk fa ms fil; and `hi-latn`, Hinglish, which `build_hinglish.py` builds, called last by
`build_dicts.py`; see the last section), `manifest.tsv` (words, bytes, sha-256) and the hand-written
`NOTICE.txt` next to them. Total about 10.5 MB; `en.kdic` is 609 KB (60 035 words; 566 KB in 0.1.6, before the per-letter
followers and the chat pairs of 0.1.7).

`build_dicts.py --check --langs en,hi-latn` rebuilds the given languages into a temporary folder and compares them with
`manifest.tsv` (exit 1 on a difference); CI runs it for English and Hinglish, the two built from hand-written lists, so a list
changed without its dictionary (or the other way round) fails the build. Every other language also rebuilds to the same bytes
(checked for 0.1.7).

## Pipeline

1. **Words and frequency**: `wordfreq.top_n_list(lang, N, wordlist="best")` and `zipf_frequency`. wordfreq lower-cases
   everything; `freq = round(32 * zipf)` clamped to 1..255. N is 60 000 where wordfreq has that many usable words
   and fewer for small languages (da 29 000, hi 23 800, ...).
2. **Junk filter**: only letters of the language's script (plus an interior apostrophe in en, fr, uk), at most 25
   characters, no run of three identical letters, no digits/URLs/emoji/symbols, and one-letter words only from a short
   per-language list (en: a, i; es: a e o y u; ...). Rare letters from other languages are dropped through an alphabet
   whitelist (`extra` in `LANGS`, plus any letter carrying at least 0.003 % of the letters in the list). Words that
   start with a term of `EXCLUDED_PREFIXES` (excluded by project policy; the terms are assembled from fragments in
   the source) are dropped in every language, also from the hand-written proper-noun list. `banned` letters in `LANGS` put
   a word out (uk: the Russian-only ы э ъ ё, 187 words; ca: Spanish ñ); `middot` keeps Catalan `l·l` words (col·legi,
   il·lusió: 305 words) with the dot as a word character.
3. **Repairs of wordfreq's normalisation**: German "ss" is turned back into "ß" where the standard spelling uses it
   (`restore_eszett`, spelling counts from pyspellchecker's German list; "Masse"/"Maße" both survive with the frequency
   split); the Greek final sigma ("τουσ") is restored to "ς".
4. **English clean-up**: typo-like entries of the web corpora are dropped (a word is kept if it is in the SCOWL-checked
   real-word list shipped with symspellpy or has zipf >= 3.6, which keeps chat words like "lol"), and apostrophe-less
   spellings of contractions ("dont", "im") are removed when the contraction exists: the engine matches them to the
   contraction at a tiny cost instead. Stubs such as "i's", "i'l", "i'v" are dropped (only i'm, i'd, i'll, i've stay).
5. **Offensive flag** (bit 1): words from the LDNOOBW lists in `offensive/` (CC BY 4.0, refreshed with
   `fetch_offensive.py`) minus a list of everyday words (`UNFLAG`), plus inflections and compounds of a handful of
   strongly offensive stems ("fucked", "motherfucker"). `offensive/<lang>.extra.txt` holds project-written additions:
   the upstream Hindi list is romanised ("balatkar") and could not match the Devanagari dictionary (0 of 78 entries),
   so `hi.extra.txt` has the Devanagari spellings (19 words of `hi.kdic` are flagged). Entries are NFC-normalised before
   matching. Russian: only 53 of the 108 upstream entries are Cyrillic; the rest cannot match. Nothing is removed: flagged words stay valid when typed, they are
   just never suggested (switchable in `PredictionConfig.suppressOffensive`).
   The rule for every language: a strongly abusive word is flagged in all its spelling variants; an ordinary word that is only
   sometimes used as an insult (dog, pig, brother-in-law) is flagged in none. For Hinglish see the last section.
6. **Proper nouns, acronyms, brands** (`proper/en.txt`, hand-written, about 600 entries): `Paris`, `USA`, `iPhone`...
   give the capitalisation flag or an exact-case form. Words missing from wordfreq's list are added with zipf 2.5.
   `i` and every `i'...` get the capitalisation flag, so "im" becomes "I'm". **Names that are also ordinary lower-case
   words stay out of the list** (mars, mason, ken, joe, sam, leo, ben, dan, mike, harry, tom, tony, led, ram, un, hr...):
   a listed entry is capitalised whenever it is typed in lower case, and `CorrectnessRegressionTest` checks the words.
7. **English next-word table**: from the 243 342 bigrams in symspellpy's data file (said to come from Google Books, but
   it is full of web spam: "free porn", "hot teens", "cheap viagra", "my products"): both words must be in our dictionary
   and not offensive; the 15 000 most frequent first words keep their 6 most frequent followers (probability = count /
   total of all followers of the word in that file), plus, since 0.1.7, the most frequent follower of each further first
   letter if it has at least 1 % of the followers (`EXTRA_MIN_SHARE`): the flick-up keys show the best next word per
   letter, so the table must know more than the six best overall.
   * **Never unprompted** (`curated/never_unprompted.txt`, CC0, about 200 words): sexual words, identity words (gay,
     lesbian, black, asian, muslim, ...), drug, gambling and loan spam, and web-page words (products, download, site,
     eligibility, customers...)
     are never the next word of a pair or a sentence start: those pairs are dropped (the next follower moves up). They
     stay ordinary words (typing their letters completes them) and the user's own pairs can still bring them back; the
     keyboard holds the same list (`UnpromptedWords.kt`, kept equal by `UnpromptedWordsTest`) so older dictionaries are
     covered too.
   * **Spam magnets**: a word with 2 or more never-list words among its 30 most frequent followers in the source (311
     words: "hot", "free", "cute", "dog", "movie", "wife", "home", ...) keeps only followers among the 1 000 most frequent
     words that are not spam magnets themselves, and no per-letter extras: what else follows it in the source is the same
     pages' vocabulary ("hot girls", "nice site"). A list and this rule rather than a statistical spam score: ranking
     followers by how many contexts they follow for their frequency flags "information", "services", "schools" as
     readily as "porn" (checked on this file).
   * Then merged with `curated/en_bigrams.txt` (about 100 lines of conversational pairs and sentence starters written for
     Kaon, CC0; merged into the six best). The sentence starters (its `^` line, 64 words ordered by how commonly they start
     a message, a judgement, not a count) get weights that fall smoothly along the list (0.5 x 0.9^rank, at least 0.01,
     reached from the 39th word on), so the order counts all the way down. These weights also order the strip's words at
     the start of a sentence (`PredictionEngine.nextWords` with nothing typed: I, The, It) and the starters' bonus of the
     0.1.6 flick rule; they did not change `predict()` with letters typed, which does not read the starters.
   * And `curated/en_chat_pairs.txt` (CC0, written for Kaon in 0.1.7): for 146 of the words messages use most, the words
     that commonly come next in a chat ("my: way phone mom friend", "be: there back late fine home"), every follower kept
     with probability `max(0.03, 0.10 x 0.85^rank)` (`chat_p`): below the best book-text followers, so the strip's first
     words hardly change, above the long tail, so the flick-up key of its letter gets it. It adds 892 bytes (most of its pairs
     are in the book text already and only move up).

   `en.kdic`'s bigram section is 233 011 bytes (189 257 in 0.1.6; the file 623 586 bytes, 579 832 in 0.1.6). **This is book and web text, not chat**: "i am", "thank you" and
   "of the" are right, but it has no apostrophes ("i'm") and the curated tables only patch the most important gaps. Other
   languages have no bigram table (wordfreq has no bigram data); next-word prediction there comes from the user's own
   history only, and the flick-up keys with nothing typed show the language's most frequent words (Zipf 6.2 and up).
   There are no word triples: none of the licensed sources has them (the bigram file is bigrams only).
8. **Write and verify**: `kdic.write_kdic` writes the file, then the independent reader `kdic.KdicFile` decodes it and
   the build asserts that every word, frequency, flag, bigram and cased form round-trips and the list is sorted.
   The module tests (`./gradlew :prediction:test`) additionally load every shipped file with the Kotlin reader, check
   common words of each language (including Greek, Hebrew, Arabic and Hindi), the manifest, and the size budget.

## Known gaps (also listed in the report)

* **Capitalisation is only known for English** (the hand-written list). German nouns, French and Spanish place names,
  and every other proper noun come out lower-case, because wordfreq has no case information. A typed capital letter is
  always kept (typed "Hau" completes to "Haus"), but typed lower-case "haus" is not capitalised.
* German: Swiss users write "ss" for "ß"; there is no `de-CH` variant yet.
* The corpora contain common misspellings, names and foreign words; the long tail of each list is noisy.
  The offensive list is a general-purpose list and will miss words and contain a few debatable ones.
* No Chinese, Japanese, Korean or Vietnamese (they need segmentation or a different input method).
* Apostrophes: only en, fr and uk dictionaries contain words with apostrophes. For French/Italian elision
  ("l'homme") the app should treat the apostrophe as a word break unless the word before it is in the dictionary.

## Hinglish (`hi-latn.kdic`)

Hinglish is Hindi written in Latin letters, mixed with English words, typed on a QWERTY keyboard. It has no standard
spelling ("nahi", "nahin", "nhi"; "accha", "achha", "acha"), so the dictionary is an honest approximation: the usual spellings
of the Hindi words that people write in messages, plus the most frequent English words, ranked together in one list (so the
app needs no two-language machinery for it). `build_hinglish.py` builds it, deterministically (two runs give the same bytes);
`python build_dicts.py --langs hi-latn` runs it and keeps `manifest.tsv` in step. It reads the committed `en.kdic`, so build
English first (the default run does).

**Data and licences**

| Input | What for | Licence |
|---|---|---|
| wordfreq 3.1.1, Hindi list (the one `hi.kdic` is built from) | which Hindi words exist and how frequent they are | CC BY-SA 4.0 (see `NOTICE.txt`) |
| Dakshina dataset, Hindi part (Roark et al., LREC 2020; `hinglish/dakshina_hi_pairs.tsv.gz`, `hinglish/dakshina_hi_bigrams.tsv.gz`) | how native speakers wrote the words in Latin letters (25 000 lexicon words with attested spellings, 10 000 hand-romanised sentences) and which words follow which (Wikipedia text) | CC BY-SA 4.0, credit and share-alike in `NOTICE.txt`; the tables are derived by `fetch_dakshina.py` from pinned input files |
| `hinglish_rules.py` | rule-based romanisation: schwa deletion, double long vowels inside a word, nasal endings, glides (liye, gaye), several spellings per word with a prior | written for Kaon, CC0 |
| `hinglish/chat_words.tsv` | the chat spelling of about 230 very frequent words (mein/me, yeh, wo, hume, theek, accha...) and 25 chat words with no Devanagari form (nhi, bht, plz, tq...), which replaces rules and annotators for them | written for Kaon, CC0 |
| `en.kdic` (top 30 000 words) | English words and frequencies; apostrophe-less contractions (dont, im, cant) are added because nobody types the apostrophe in chat | CC BY-SA 4.0 (wordfreq, Google Books) |
| `offensive/hi.txt` (already romanised) and `offensive/hi.extra.txt` | offensive flags | LDNOOBW CC BY 4.0, CC0 |
| `curated/hinglish_bigrams.txt` | conversational next-word pairs | written for Kaon, CC0 |

Nothing from other keyboards' sources, dictionaries or emoji tables is used.

**Choices**

* Spellings of a Hindi word: the Dakshina annotators wrote Wikipedia-style spellings (`men` for में, `yah`, `hame`, `vo`);
  people typing a message write `mein`/`me`, `yeh`, `hume`, `wo`. So the most frequent words come from `chat_words.tsv`, the rest
  from the rules mixed with the annotators (rules count as 4 observations, so a word that 4 annotators wrote counts half and
  half; a spelling must hold 12 % of the word's mass, at most 3 spellings per word). Words that are English in Hindi
  clothes keep the English spelling the annotators gave (company, police, school).
* Ranking: every spelling gets its share of the Hindi word's frequency; English words enter with 15 % of their frequency
  (about a quarter of a Hinglish message is English, and English lists are headed by words Hindi grammar replaces), and
  articles, prepositions and auxiliaries (the, of, and, in...) with a further 35 %. Strings that are both (me, to, hi, is, main,
  bas) add the two parts. The conversational words of `chat_words.tsv` get 3 times their Wikipedia frequency. Words under
  frequency 88 (zipf 2.75) are dropped: 55 859 words, 401 KB (English: 609 KB). The next-word table has followers for the 4 000
  most frequent words only (it would be a third of the file otherwise). It takes the English pairs from `en.kdic`, so the
  never-unprompted list and the spam-magnet rule of step 7 reach it too, and it drops the listed words from its Hindi and
  curated pairs as well. "kya hai" is listed first after "kya" in `curated/hinglish_bigrams.txt`, so the h key after "kya"
  offers "hai" (0.1.7; it was "hua").
* English floor: every English word with frequency 100 or more in `en.kdic` (zipf 3.1) is shipped with at least 109 (zipf 3.4,
  `PredictionConfig.validWordProtectZipf`). The 15 % share would otherwise put words like yay, noon, surf, rage or meta under
  the protection line, and the engine would turn them into the Hindi look-alikes yah, hoon, sirf, rahe, mera. Where a Hindi word
  is also written the same, it still adds its own frequency, so me/main, ho/who, kar/car, bas/bus rank as before (tested). A word
  is above the floor only if it is common in English; rarer English words (naan, 83) stay under the line and may be corrected.
* Risky look-alikes (me/main, ho/who, ye/yes, kar/car, na/no, bas/bus, ki/key): both are valid words, the Hindi one is the
  more frequent, and a valid word of zipf 3.4 or more is never auto-corrected, so none is swapped (tested).
* Offensive: the romanised Hindi list of LDNOOBW, with one rule for all spelling variants: **a strongly abusive word is flagged in
  every spelling** (chut, choot, chutiya, chutiye, chootiya; gaand, gand, gaandu; madarchod, maadarchod; bhadva, bhadwa, bhadve,
  bhadwe; randi, raand; harami, haraami...), and **an ordinary word that is only sometimes used as an insult is flagged in none**
  (kutta, kutte, kuttiya, suar, saala, sala, saali, sali, kamina, kamine, bakchodi; chod, from "leave"; maal; jhat). Strings that
  are also ordinary English words (land) are not flagged either. The ordinary ones are listed in `UNFLAG_HINGLISH`, the extra
  spellings of strong ones in `FLAG_HINGLISH`; `HinglishDictionaryTest` checks that every group is flagged alike. The flag only
  hides a word from suggestions; typed in full it is accepted.
* The words are only a-z: the keyboard has no other keys, and the dictionary language is `hi-latn` (own learned-words file).

**Quality** (on `prediction/src/test/resources/hinglish_corpus.txt`: 151 everyday messages, 687 words, written before the
dictionary and not changed to fit it; `HinglishDictionaryTest` prints the numbers)

* coverage: 100 % of the words are in the dictionary (the corpus was written first and not changed; its three gaps, dawai,
  mangwa and timepass, were then added to `chat_words.tsv` as everyday words, so coverage rose from 99.6 %);
* completion of the typed first letters, the word is the first / among the first three suggestions: 1 letter 12.8 % / 31.4 %,
  2 letters 32.7 % / 56.1 %, 3 letters 51.3 % / 78.3 %;
* auto-correct changes none of the valid words of the corpus, none of the risky pairs, and none of the 23 003 English words of
  `en.kdic` (frequency 100 or more, length 3 or more) typed in full;
* typos: the intended word is in the top three for 9 of 11 mistyped words (bhaee -> bhai is missed; kese is a valid chat
  spelling and is left alone). nhi and thnx are valid chat words now, so the two typo pairs were rewritten to nahii and thankss.

Limits: Hinglish spelling is not standardised, so a user whose habit is "kyu" or "kya" in another spelling than the
two or three kept gets the word suggested only after more letters, and the keyboard learns what they type. The Hindi
vocabulary comes from a Wikipedia-and-news weighted list; chat vocabulary is covered by the frequent words and the chat
list, but slang is thin. There is no Hinglish text corpus of messages that we may use; the evaluation corpus is small.

**Dictation** (not part of this): the voice add-on writes Hindi in Devanagari, so voice typing on the Hinglish layout inserts
Devanagari Hindi for now (docs/VOICE.md). A romanised output would use the same
rules (`hinglish_rules.variants`, first spelling) on the recognised text and run in the keyboard (no change to the add-on);
it is feasible, but the rules give one spelling, English words said in a Hindi sentence come out in Devanagari from the
recogniser and would need a Devanagari-to-English table, and the rules need to be ported to Kotlin.

## Evaluation of the flick-up words (`eval/`)

`PredictionEngine.flickWords` is measured by `FlickEvaluationTest` (module `:prediction`) on held-out text:

* the spoken lines of Oscar Wilde's "The Importance of Being Earnest" (1895), Project Gutenberg eBook #844, public domain;
  `eval/extract_play.py` turns the Gutenberg text into one sentence per line (the result, with the Gutenberg header and
  licence removed, is `prediction/src/test/resources/flick_eval_play_en.txt`). Its first 40 % (the development part) set
  the thresholds; the rest (the test part) was never used for tuning. It is a play of 1895: formal, not chat.
* `flick_eval_chat_en.txt`: 119 everyday messages written for Kaon (CC0) before the thresholds were tuned.
* `flick_eval_chat2_en.txt`: 151 more, written before `curated/en_chat_pairs.txt` and not changed afterwards.

**Neither chat set is independent**: they were written by the same people who wrote the curated tables and chose the
thresholds, so they share their idea of what a message looks like. Read their numbers as a check that the rules do what
they are meant to on chat-like text, not as a neutral benchmark; the play is the only text nobody here wrote.

The numbers are in `prediction/build/reports/prediction/flick-eval.txt` after a test run; `-Pkaon.tune=flick` prints the
calibration table (key precision by estimated probability, on the development part).
