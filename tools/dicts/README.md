# Dictionary build

Builds Kaon's `.kdic` dictionaries (format: `prediction/docs/kdic-format.md`) into `app/src/main/assets/dicts/`.
The files are committed, so nobody needs Python to build the app; run this only to regenerate them.

```
python -m venv venv
venv/bin/pip install -r requirements.txt        # wordfreq 3.1.1, regex, symspellpy 6.10.2, pyspellchecker
venv/bin/python build_dicts.py                  # all languages, ~40 s
venv/bin/python build_dicts.py --langs en,de    # a subset
```

Outputs: `<lang>.kdic` for 34 languages (the 20 required ones: en de fr es it pt nl sv da nb fi pl cs ru uk el tr he ar hi;
plus ca bg hu ro id sk sl lt lv is mk fa ms fil), `manifest.tsv` (words, bytes, sha-256) and the hand-written
`NOTICE.txt` next to them. Total about 10.2 MB; `en.kdic` is 566 KB (60 035 words).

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
6. **Proper nouns, acronyms, brands** (`proper/en.txt`, hand-written, about 600 entries): `Paris`, `USA`, `iPhone`...
   give the capitalisation flag or an exact-case form. Words missing from wordfreq's list are added with zipf 2.5.
   `i` and every `i'...` get the capitalisation flag, so "im" becomes "I'm". **Names that are also ordinary lower-case
   words stay out of the list** (mars, mason, ken, joe, sam, leo, ben, dan, mike, harry, tom, tony, led, ram, un, hr...):
   a listed entry is capitalised whenever it is typed in lower case, and `CorrectnessRegressionTest` checks the words.
7. **English next-word table**: from the 243 342 Google Books bigrams in symspellpy's data file: both words must be in
   our dictionary and not offensive; the 15 000 most frequent first words keep their 6 most frequent followers
   (probability = count / total of the kept followers). Then merged with `curated/en_bigrams.txt` (about 100 lines of
   conversational pairs and sentence starters I wrote, CC0). **This is book text, not chat**: "i am", "thank you" and
   "of the" are right, but it has no apostrophes ("i'm") and the curated table only patches the most important gaps.
   Other languages have no bigram table (wordfreq has no bigram data); next-word prediction there comes from the user's
   own history only.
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
