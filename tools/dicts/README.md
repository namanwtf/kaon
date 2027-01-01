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
`NOTICE.txt` next to them. Total about 13.4 MB (10.7 MB before the next-word tables of the other languages, step 7b);
`en.kdic` is 609 KB (60 035 words; 566 KB in 0.1.6, before the per-letter followers and the chat pairs of 0.1.7).

`build_dicts.py --check` rebuilds the dictionaries (all, or those of `--langs`) into a temporary folder and compares them with
`manifest.tsv` (exit 1 on a difference); CI runs it for every language, so an input (a hand-written list, the next-word counts
of `ngrams/`) changed without its dictionary, or the other way round, fails the build.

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
   "of the" are right, but it has no apostrophes ("i'm") and the curated tables only patch the most important gaps.
   There are no word triples: the format has no section for them (`prediction/docs/kdic-format.md`) and the engine reads
   pairs only; the counts of step 7b could give them, but that is a format and engine change, not data.

7b. **Next-word tables of the other languages** (added after 0.1.13, which had none but Hinglish's): wordfreq has no word pairs, so
   they are counted in openly licensed text by `fetch_ngrams.py` (Mozilla Common Voice sentences, CC0; Universal Dependencies
   treebanks, CC BY-SA 4.0 / CC BY 4.0, where Common Voice has little text; sources, commits and credit in `ngrams/README.md`)
   and committed as `ngrams/<lang>.tsv.gz` (counts only, 7.0 MB for 30 languages), which the build reads (`corpus_bigrams`):
   * the 12 000 most frequent words of the dictionary (`CORPUS_FIRSTS`) may have followers; each keeps its 6 most frequent
     followers seen at least twice, plus, as in English, the best follower of every further first letter with at least 1 %
     of the word's followers; probability = count / all followers of the word in the text. Sentence starters: the 40 words
     that start most sentences, each starting at least 0.2 % of them (`STARTER_MIN_SHARE`; probability = count / all
     counted sentences). Hindi adds the Dakshina pairs of `hinglish/` (Hindi Wikipedia, CC BY-SA 4.0) as a second opinion:
     a pair's probability is the larger of its Common Voice one and 0.3 times its Dakshina one (`DAKSHINA_SCALE`, chosen on
     the tuning sample; 0.1 to 0.6 are within 0.2 points), so Dakshina's larger counts do not swamp the others.
   * **No slur, no sexual or identity word as a next word**: both words must be in the dictionary and not flagged offensive
     (step 5), and the next word is not on `curated/never_unprompted.txt` (every language), on the language's lines of
     `curated/never_unprompted_langs.txt` (CC0, written for Kaon: words for sexual orientation, religion and ethnicity, a few
     sexual words, and for the 13 languages with no LDNOOBW list of their own the strongest profanity), on the offensive list
     of any language unless it is one of the language's own 1 000 most frequent words (Spanish "con"), and does not contain
     a sexual stem (`SEXUAL`: sexu, seksu, sessu, cinsel, szexu, porn... in Latin, Cyrillic, Greek and Devanagari letters). `NextWordDataTest`
     checks every shipped table.
   * **No violence and no names as a next word or starter**: `curated/never_next_langs.txt` (CC0, written for Kaon) lists per
     language (and for every language, `*`) the words never offered unprompted: killing, death and dying, corpses, blood,
     weapons, terror, sexual violence and prostitution, breasts and nudity, drugs, people of politics, film and history
     (Hitler, Merkel, Putin, Modi, Trump, Erdoğan, Öcalan, and the surnames of Hindi and Hebrew Wikipedia), parties (AfD,
     BJP, Congress, the word "party" in Hindi, which names them; in Hinglish "party" is a party with friends, and the party
     names get no next word instead), religion, caste and ethnic words that the
     news sets against each other (Hindi, Hinglish, Arabic, Czech, Hebrew), places of the news in Hindi, the conflict words
     of Hebrew, and the words of parliament proceedings (Fraktion, fractie, rapporteur, amendments, "I voted"); `word*` is a
     stem, and `lang ^:` lines are kept from starting a sentence only (headline openers: जानिए, जानें, आखिर; Wikipedia
     openers in Hebrew; names of the read-aloud sentences: Tom, Mary, Sami, Layla). Devanagari words are matched with their
     spelling variants made one (`deva_key`: नरेंद्र and नरेन्द्र, ट्रंप and ट्रम्प, हिंदू and हिन्दू), so one spelling on the list
     blocks the others; a stem is used only where nothing common shares it (Polish lists the forms of "zabić", since
     "zabi" also starts "zabierać"). Besides the list, a word the text capitalises in the middle of a
     sentence 80 % of the time or more is taken for a name (`proper_noun`, from the casing counts of `fetch_ngrams.py`);
     German capitalises every noun, so there a word must be capitalised 90 % of the time and come after an article, a
     number or a numeral under 3 % of the time ("die Stadt", "drei Wochen", "im sechsten Lebensjahr", never "die Merkel"),
     or under 8 % (20 %) when it is a name in 3 (5) or more other languages' text too and German text writes it small under
     2 % of the time ("Ludwig", "Thomas", "Europa"; not "Gold", "Stahl"). Hinglish applies the same lists (`build_hinglish.py`), on both its Latin
     words and the Hindi pairs before they are romanised. Such words still complete when typed. A line may also hold pairs
     `a>b`: b is never offered after a but may follow other words ("ayodhya>vivad", "lance>flammes", "dritten>reich").
     After a name, a word the text capitalises in the middle of a sentence half the time or more is not offered either
     (`SURNAME_SHARE`): it is nearly always the rest of the name ("Hans" -> "Eichel", "Georg" -> "Elser"; German nouns are
     capitalised, so no German noun follows a first name). In German the name here is the wider test of
     `may_be_first_name`, with articles only (a first name now and then follows a number: "der zweite Uwe", "zwei Jochen").
   * **English function words only where they are the language's own** (`ENGLISH_FUNCTION`): the texts quote English titles
     and names ("Zeitung The", "Museum of", "titulado The"), so in every table but English's, "the", "of", "and", "you" and
     the other articles, pronouns, prepositions, conjunctions and auxiliaries are never a next word unless wordfreq counts
     the word in that language no more than 1.5 zipf below English (`ENGLISH_GAP`: Dutch "of", Italian "a", French "or",
     German "was") or `ENGLISH_FUNCTION_OWN` names it (Catalan "or", Turkish "his", Swedish "is"). English words with a
     meaning of their own stay ("Social Media", "Open Source").
   * **Sensitive words keep to their own corner** (`curated/sensitive_langs.txt`, CC0, written for Kaon; `visible_rules`):
     per language, *harm* words (death, injury, weapons, crime, courts, the intimate body) and *identity* words (religion,
     ethnic group, conflict nationality, party; for every language the terror groups: qaeda, kaida, kayda, taliban, isis,
     hamas, jihad...). An identity word is never a next word or a sentence starter and gets no next words of its own
     ("muslim" -> "league", "kürt" -> "kökenli"); a harm word follows only another harm word, a harm word is followed only by
     harm words, and no harm word starts a sentence ("personas" -> "murieron" and "Unfall" -> "forderte" are gone,
     "víctimas" -> "mortales" was already). Every stem was checked against its language's 10 000 most frequent words and
     written out as its words where it also caught everyday ones (Dutch "geweld*" caught "geweldig", Czech "žid*" "židle",
     Spanish "robo*" "robot", Turkish "nazi*" "nazik", Italian "attacc*" "attaccare", Polish "granat*" "granatowy").
     Everyday words with a second, harsher sense are not listed: the words for God (Gott sei Dank, inshallah; harm still
     never follows them, as it follows only harm), Spanish "juicio", "granada", Portuguese "preso", "negro", "cadeia",
     Indonesian "mati", "cina", the names of languages (Turkish "arapça", Hebrew "ערבית"), Hebrew "צבא", Arabic "حكم",
     "النار", Hinglish "party", "judge", "chor" (also a spelling of chhod, "leave"). Devanagari is matched here with only its
     nasal spellings made one (`sense_key`: हिंदू and हिन्दू), not `deva_key`'s nukta and vowel length, which tell words
     apart (सज़ा a sentence, सजा decorated; सिख a Sikh, सीख a lesson); each spelling of a listed word is listed (खून,
     ख़ून). Hindi जाति and Hinglish jati were taken off the never-next list: their spelling is that of the passive जाती, jati
     ("ki jati hai"), which `deva_key` and the romanisation do not tell apart.
   * **Pairs from formal text alone stay out of sight**: `fetch_ngrams.py` writes, next to each pair's and starter's count,
     its count in everyday text (sentences written to be spoken, chat: Common Voice's sentence-collector files, the spoken
     treebank of Slovenian, Hinglish-TOP); Wikipedia, parliament, news (all of Hindi Common Voice), the formal treebanks and
     Arabic verse are formal. A pair seen only in formal text is kept only when its next word is among the language's 1 500
     most frequent words and not a sensitive one (`FORMAL_TOP`); the same for the starters. The probability of a kept pair
     is still its count in all the text. Hinglish counts its Hindi pairs (Dakshina, Hindi Common Voice) as formal and
     Hinglish-TOP, the English pairs and the hand-written table as everyday.
   * The counts also say which words German writes with a capital (about 4 900 of the words its table offers), but the
     dictionary does not take them yet (`CASED_LANGS` is empty): see "Known gaps".
   * Malay and Filipino have too little text (38 and 810 Common Voice sentences; under `fetch_ngrams.MIN_SENTENCES`): no
     table. The text is formal (Wikipedia, parliament proceedings, books, read-aloud sentences): "merci monsieur", "guten
     Bericht" come before chat pairs, and the tables say nothing about chat abbreviations. Parliament text is cut to a
     quarter of each language's lines and Hindi news headlines are left out (`ngrams/README.md`).
   * The parameters were chosen on the tuning samples (`tune_cv_<lang>.txt`, never counted, see `ngrams/README.md`): 12 000
     first words against 6 000 and 20 000 (6 000: 1 to 2 points of top-3 lost; 20 000: under 1 point gained for 35 % more
     bytes), a minimum of 2 against 3 (3 loses up to 1.2 points on the small languages), 6 followers against 8 (no gain).
   Bigram bytes per language: fr 313 KB, ca 305, de 289, it 262, es 260, cs 162, tr 143, ru 115, hu 102, pt 88, uk 83,
   lt 62, nl 58, nb 39, ro 37, sl 36, sv 36, hi 35, bg 34, lv 32, is 30, da 29, fi 28, pl 27, id 24, ar 21, sk 12, el 10,
   he 9; Hinglish 52 (51 in 0.1.13). Together 2.68 MB more in the APK (the dictionaries are stored uncompressed; 3.07 MB
   before the formal-text and sensitive-word rules).
   * **Hinglish's pairs of 0.1.16** (`older_pairs.py`): with "Next-word suggestions from the new language data" off,
     Hinglish reads the pairs and starters it had in 0.1.16, which `older_pairs.py` takes from that release's
     `hi-latn.kdic` (commit 7fd58cb4, checked by its SHA-256 and by the unchanged word list) and writes as
     `app/src/main/assets/dicts/older/hi-latn.kdp` (50 830 bytes: "KDPS", version, language, the CRC-32 of the word list it
     fits, the pairs section, a CRC-32). Seven of its pairs, violent or setting religion against caste, are left out
     (`DROPPED`); the test resource `next-word/hi-latn-0.1.16.pairs` keeps the section whole. `older_pairs.py --check`
     compares both files with a fresh build.
   * **The languages of the packs** (added after 0.1.30, `LANGS_AFTER_0_1_30`): their dictionary is written without pairs
     (so it keeps its `language-packs-1` pin) and the pairs go into `app/src/main/assets/dicts/<lang>.kdp`, the same format
     as Hinglish's older pairs, which the language pack carries as its next-word table (docs/MULTILANGUAGE.md, "Next-word
     tables of the language packs"). `build_dicts.py --check` compares those files too.
8. **Write and verify**: `kdic.write_kdic` writes the file, then the independent reader `kdic.KdicFile` decodes it and
   the build asserts that every word, frequency, flag, bigram and cased form round-trips and the list is sorted.
   The module tests (`./gradlew :prediction:test`) additionally load every shipped file with the Kotlin reader, check
   common words of each language (including Greek, Hebrew, Arabic and Hindi), the manifest, and the size budget.

## Known gaps (also listed in the report)

* **Capitalisation is only known for English** (the hand-written list). German nouns, French and Spanish place names,
  and every other proper noun come out lower-case, because wordfreq has no case information. A typed capital letter is
  always kept (typed "Hau" completes to "Haus"), but typed lower-case "haus" is not capitalised, and the German next-word
  table offers "dank" after "vielen". `fetch_ngrams.py` now records how often each word is capitalised in the middle of a
  sentence, and `build_dicts.py` can write the capital of the words the table offers (`CASED_LANGS`); it is off because a
  cased form also re-capitalises the word when typed in lower case, which changes typing compared with 0.1.13 and would
  need a setting (or a display-only case for suggestions in the engine).
* German: Swiss users write "ss" for "ß"; there is no `de-CH` variant yet.
* The corpora contain common misspellings, names and foreign words; the long tail of each list is noisy.
  The offensive list is a general-purpose list and will miss words and contain a few debatable ones.
* No Chinese, Japanese, Korean or Vietnamese (they need segmentation or a different input method).
* Apostrophes: only en, fr and uk dictionaries contain words with apostrophes. For French/Italian elision
  ("l'homme") the app should treat the apostrophe as a word break unless the word before it is in the dictionary.
  For swipe typing (after 0.1.39) the glued forms of French, Italian and Catalan are added to the swipe words by the keyboard,
  from lists written by `swipe_elisions.py` (below); the dictionaries themselves do not change.

### Elided words for swipe typing (`swipe_elisions.py`, after 0.1.39)

A swipe draws "l'homme" as one word, and the dictionaries, counted from text that splits it into "l'" and "homme", have no
such word ("Elided words in one swipe", docs/GESTURES.md). `swipe_elisions.py` counts, in the same Common Voice text as
`fetch_ngrams.py` (CC0; at its pinned commit, never a line of the held-out or tuning buckets nor one holding a bench
sentence), how often each head ("l", "qu", "dell"...) comes before each word in French, Italian and Catalan, and writes
`swipe/src/main/kotlin/io/github/namanwtf/kaon/swipe/SwipeElisionData.kt`: the heads with their frequency offset and, for the
heads that do not take any word, the words they take; per language the frequent words no head before a noun takes; the heads
that are hardly ever words alone ("qu", "dell"), no longer offered as swipes; and the words that come after a glued form on
the same keys ("cest" after "c'est"). The rules are in the script's docstring; `--check` compares with the committed file.

    python swipe_elisions.py --cache /path/to/cache      # clones Common Voice's text at the pinned commit (about 240 MB)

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
| `ngrams/hi-latn.tsv.gz` (Hinglish-TOP, see `ngrams/README.md`) | next-word pairs of Hinglish as people type it: code-switched requests to an assistant, in Latin letters, weighted below the other pairs (`TOP_SCALE` 0.5, at least 3 times seen) | Apache-2.0 |
| `ngrams/hi.tsv.gz` (Common Voice Hindi) | more Hindi next-word pairs, romanised like the Dakshina ones | CC0 |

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
list, but slang is thin. There is no Hinglish text corpus of chat messages that we may use: the openly licensed code-switched
text found (Hinglish-TOP, Apache-2.0) is requests to an assistant, so it fills next-word gaps ("kal subah", "ke liye") but
is weighted down. Collections of Hinglish tweets (L3Cube-HingCorpus, PHINC, the LinCE benchmark) were not used: their text
comes from Twitter, whose terms restrict redistributing tweet text, and their own licences could not be confirmed here. The bench also
measures Hinglish on a held-out sample of the Hinglish-TOP test split (docs/BENCHMARK.md, "Every language").

**Dictation** (not part of this): the voice add-on writes Hindi in Devanagari, so voice typing on the Hinglish layout inserts
Devanagari Hindi for now (docs/VOICE.md). A romanised output would use the same
rules (`hinglish_rules.variants`, first spelling) on the recognised text and run in the keyboard (no change to the add-on);
it is feasible, but the rules give one spelling, English words said in a Hindi sentence come out in Devanagari from the
recogniser and would need a Devanagari-to-English table, and the rules need to be ported to Kotlin.

## Hindi in Latin letters, written in Devanagari (`assets/translit/hi.tsv`)

The layout "Hindi (Latin → देवनागरी)" (`hi_translit_qwerty`) writes Devanagari for Hindi typed in Latin letters
(docs/MULTILANGUAGE.md, "Hindi in Latin letters, written in Devanagari"). Its table of Latin spellings to Devanagari words is
built by `build_translit.py`, deterministically, from data already in this folder: the Hindi words and frequencies of the
committed `hi.kdic` (wordfreq, CC BY-SA 4.0), the (word, spelling) counts of Dakshina (`hinglish/*.tsv.gz`, CC BY-SA 4.0),
the chat spellings of `hinglish/chat_words.tsv` (CC0), the spellings of `hinglish_rules.py` (CC0, for the frequent words
Dakshina lacks) and the chat shorthand of `hinglish/translit_extra.tsv` (CC0, written for Kaon). For each Devanagari word
it keeps up to four spellings that make up at least 8 % of the word's romanisations, and for each spelling the four best
words by word frequency and spelling share. Left out: offensive words (a word flagged in `hi.kdic`, a word of
`offensive/hi.extra.txt`, a word whose best spelling is on `offensive/hi.txt` less the everyday words
`build_hinglish.UNFLAG_HINGLISH` keeps, and every pair whose spelling `hi-latn.kdic` flags as offensive), fragments that are
not words (one consonant with a virama, a lone vowel with a nasal sign, a Devanagari digit or the abbreviation sign), words
with doubled marks (a damaged spelling of the source) and pairs below zipf 1.25 (`MIN_FREQ`). `PREFER` puts the chat word
first where the word frequencies give the other order ("usse": उससे before उसे). It reads the committed `hi-latn.kdic`, so
build Hinglish first (the default run of `build_dicts.py` does).

    python build_translit.py          # writes ../../app/src/main/assets/translit/hi.tsv
    python build_translit.py --check  # exits 1 if the committed table is not what the sources give

Format: a `#` header (sources and licence), then one line per Latin spelling (a-z, sorted), with its Devanagari words and
a frequency of 1-255 each, tab separated (`hai\tहै 241\tहैं 203\t...`). The app reads it into a compact table
(`prediction/.../translit/TranslitTable.kt`, which refuses a damaged file). 46,134 spellings, 1.5 MB, about 360 KB
compressed in the APK.

## The other Indian languages (after 0.1.30)

Bengali (`bn`), Tamil (`ta`) and Urdu (`ur`) are built from wordfreq like every other language. wordfreq has no list for
Marathi, Telugu, Gujarati, Kannada, Malayalam or Punjabi, so for them `build_dicts.py` reads word counts instead
(`source="corpus"` in `LANGS`): `corpus/<lang>.tsv.gz`, made by `fetch_corpus.py` from the native-script Wikipedia text of the
Dakshina dataset (CC BY-SA 4.0; train and validation splits, less the sentences of the romanised test split, which the tests
use as held-out text). The text is normalised (NFC, Malayalam's old chillu sequences to the atomic letters, joiners
removed), and words seen fewer than three times are dropped (at most 120 000 words per language kept). Every file of the
Dakshina archive that is read is pinned by its SHA-256 (`dakshina_pins.py`). `nodigits` leaves out words with digits of any
script; offensive words are flagged from the hand-written `offensive/<lang>.extra.txt` (no open list has these languages).
None of them has a next-word table (no sensitive-word list and no capitals to find names by).

    python fetch_corpus.py --dakshina /path/to/dakshina_dataset_v1.0   # writes corpus/{mr,te,gu,kn,ml,pa}.tsv.gz
    python build_dicts.py --langs bn,mr,ta,te,gu,kn,ml,pa,ur

| Language | Source | Words | `.kdic` | Corpus tokens | Kept counts (`corpus/`) |
|---|---|---|---|---|---|
| bn | wordfreq | 50 000 | 298 505 | | |
| mr | Dakshina Wikipedia | 50 000 | 338 415 | 3.42 M | 86 985 (461 KB) |
| ta | wordfreq | 64 552 | 476 780 | | |
| te | Dakshina Wikipedia | 65 000 | 457 980 | 7.88 M | 120 000 (685 KB) |
| gu | Dakshina Wikipedia | 40 000 | 237 218 | 2.26 M | 57 691 (293 KB) |
| kn | Dakshina Wikipedia | 65 000 | 476 310 | 6.88 M | 120 000 (687 KB) |
| ml | Dakshina Wikipedia | 65 000 | 544 773 | 5.99 M | 120 000 (740 KB) |
| pa | Dakshina Wikipedia | 40 000 | 230 138 | 4.10 M | 51 840 (254 KB) |
| ur | wordfreq | 22 188 | 110 850 | | |

Odia and Nepali are not built: wordfreq has neither, Common Voice has too little text, and the Wikipedia dumps
(`dumps.wikimedia.org`) and the Hugging Face copies of Wikipedia were not reachable from the build machine. With either, a
`corpus/<lang>.tsv.gz` (same format: `# total<TAB>N`, then `word<TAB>count`) is all a new language needs here.

### Latin letters, written in the script (`assets/translit/<lang>.tsv`)

The layouts "Bengali (Latin → বাংলা)" and so on (bn, mr, ta, te, gu, kn) work as Hindi's. `fetch_dakshina.py --langs
bn,mr,ta,te,gu,kn` reduces Dakshina's lexicons and romanised development sentences to (word, spelling) counts
(`translit/dakshina_<lang>_pairs.tsv.gz`) and writes 300 sentences of the test split, never used for a table, to
`prediction/src/test/resources/translit/<lang>_heldout.tsv` (`IndicTransliterationTest`). `build_translit_indic.py` makes the
tables from those counts and the committed `<lang>.kdic` (only words of the dictionary that Dakshina has a spelling for, at
most four spellings per word with at least 8 % of its romanisations, four words per spelling, no offensive word):

    python build_translit_indic.py          # writes ../../app/src/main/assets/translit/{bn,mr,ta,te,gu,kn}.tsv
    python build_translit_indic.py --check  # exits 1 if a committed table is not what the sources give (CI)

| Language | Spellings | Table | Compressed |
|---|---|---|---|
| bn | 61 932 | 2.21 MB | 460 KB |
| mr | 46 118 | 1.66 MB | 349 KB |
| ta | 57 918 | 2.52 MB | 443 KB |
| te | 60 071 | 2.37 MB | 447 KB |
| gu | 66 479 | 2.32 MB | 433 KB |
| kn | 52 320 | 2.18 MB | 406 KB |

The rules for a word the table lacks are hand-written, a few lines per language (`assets/translit/<lang>.rules`, CC0, read
by `prediction/.../translit/IndicRules.kt`, whose comment gives the format).

## More languages (after the Indian ones)

Vietnamese (`vi`) and Serbo-Croatian (`sh`, for the Croatian, Bosnian and Latin Serbian layouts) come from wordfreq; Serbian
in Cyrillic (`sr`, `source="sh-cyrillic"`) is the `sh` list written in Cyrillic by `SerbianCyrillic` (lj, nj, dž are љ, њ, џ;
a word with q, w, x or y is left out), with the frequencies of the Latin words. Azerbaijani, Welsh, Basque, Galician, Swahili,
Uzbek (Latin), Georgian and Armenian have no wordfreq list: their counts come from Mozilla Common Voice's sentences (CC0)
through `fetch_corpus.py` (the same `common-voice` commit as `fetch_ngrams.py`; see `corpus/README.md`). Uzbek keeps up to
three apostrophes inside a word (`apostrophes=3`: o'g'il). Offensive words are flagged from `offensive/<lang>.extra.txt`.
The lists of the languages added after 0.1.30 (`LANGS_AFTER_0_1_30`) flag only their own words: they are not read into
`offensive_anywhere`, so the next-word tables of the languages of 0.1.30 stay byte for byte as they were (an Azerbaijani
list would otherwise take pairs out of Turkish).

    python fetch_corpus.py --langs az,cy,eu,gl,sw,uz,ka,hy   # writes corpus/<lang>.tsv.gz from Common Voice
    python build_dicts.py --langs vi,sh,sr,az,cy,eu,gl,sw,uz,ka,hy

| Language | Source | Words | `.kdic` |
|---|---|---|---|
| vi | wordfreq | 10 000 | 52 943 |
| sh | wordfreq | 50 000 | 253 097 |
| sr | wordfreq `sh`, in Cyrillic | 50 000 | 249 706 |
| az | Common Voice | 23 383 | 148 050 |
| cy | Common Voice | 19 177 | 142 615 |
| eu | Common Voice | 16 977 | 112 769 |
| gl | Common Voice | 24 513 | 169 697 |
| sw | Common Voice | 15 888 | 138 408 |
| uz | Common Voice | 34 767 | 233 292 |
| ka | Common Voice | 36 782 | 267 254 |
| hy | Common Voice | 43 916 | 310 018 |

Estonian, Albanian, Kazakh, Afrikaans, Irish and Maltese are not built: wordfreq has none of them and Common Voice has 1 500
to 10 000 sentences each.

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

### Typing replay: the keys while a word is typed (after 0.1.7)

The owner on 0.1.7: "The word suggestion on keys are still not that relevant while I am typing". `FlickReplayTest` types
held-out text letter by letter as a user would and records, after every letter, what each key shows (the real previous word
and sentence start, the strip's best word on its key as on the keyboard) and what the strip shows (`FlickReplay`). Text:
the test part of the play, the two chat sets above, and two sets written for this measure in one go before the rule was
tuned, never used for tuning and never changed to fit it: `replay_chat_en.txt` (139 messages, 934 words) and
`replay_prose_en.txt` (emails, notices, notes and short paragraphs, 1 075 words), both CC0, same authors as the curated
tables (so not independent of them); and, typed in lower case as many people chat, `replay_lower_en.txt` (45 messages with
days, months, names and "i'm"/"i'll", 324 words, CC0, written after the thresholds were chosen) and the replay chat set in
lower case. All of it is test data in `prediction/src/test/resources`; nothing of it is in the APK.

* hit: the key of the next letter shows the word being typed;
* keys: keys with a word;
* relevant: a shown word is the word being typed, one of the strip's 3 best words for these letters, at least 5 % of the
  frequency of all dictionary words with these letters, or at least 10 % of the pair probability of the previous word's
  followers with these letters; noise: shown words that are none of these, per position;
* wrong: the key of the next letter shows a different word (the hint the user meets misleads);
* saved: keystrokes a flick saves (at the first moment the word's key shows it, nothing typed included: its remaining
  letters and the space), as a share of all letters and spaces; in brackets the part saved with letters typed.

The rule: with 1 letter typed a key shows a word only if its estimated probability given the previous word and the letters
is at least 4 % (0.1.7: 0.1 %), with 2 or more letters 3 %. Which words may appear is as in 0.1.7: the typed letters are
evidence of their own, so a name, an abbreviation or a never-unprompted word typed so far is an ordinary word ("i'" gives
"I'm", "on tue" "Tuesday", "in ja" "January", "free ship" "shipping"). Chosen on the development text (the first 40 % of
the play and the first chat set) with `-Pkaon.tune=typed` (`FlickTypedTuning`): thresholds 0.1 % to 8 %. Also measured and
not kept, as none did better than the plain threshold for the same keys: a share of the best word's estimate (3 to 20 %),
a larger weight of the word pairs with letters typed (0.75, 0.9 instead of 0.6), no word only one letter longer than the
letters typed (cost 9 points of hits at 1 letter for 3 points less wrong), the strip's second word on its key too (more
wrong, not fewer), and no names, abbreviations or never-unprompted words with letters typed (the same keys, a few more
wrong ones, fewer hits, and it hid likely words such as "I'm", "January", "Tuesday", "shipping", "white"). Nothing typed
(sentence start, after a word) is unchanged, and "Fill every key with a word" is the 0.1.6 rule as before.

Held-out, 0.1.7 -> now (hit % / keys / noise per position / wrong %):

| text | 1 letter | 2 letters | 3 letters | 4+ letters | saved keystrokes |
|---|---|---|---|---|---|
| play, test part | 47.9/7.4/4.58/49.6 -> 40.5/2.0/0.12/25.1 | 61.0/8.4/5.74/37.4 -> 53.0/2.5/0.37/23.7 | 67.4/5.6/3.40/31.3 -> 63.4/2.3/0.29/26.5 | 68.5/2.1/0.64/26.9 -> 67.0/1.5/0.07/25.3 | 43.7 (28.2) -> 40.4 (24.9) % |
| chat (all three sets) | 63.0/6.7/3.85/35.8 -> 55.3/1.9/0.08/20.1 | 75.0/7.2/4.55/23.8 -> 67.6/2.2/0.29/17.1 | 83.7/4.6/2.50/16.3 -> 81.9/2.0/0.25/14.9 | 92.0/2.1/0.66/8.0 -> 91.0/1.4/0.05/7.6 | 54.3 (25.6) -> 51.2 (22.5) % |
| replay chat (new) | 57.6/7.0/4.19/41.0 -> 48.3/1.9/0.09/21.7 | 70.2/7.8/5.11/28.5 -> 62.3/2.4/0.36/20.5 | 81.4/4.9/2.79/18.6 -> 79.0/2.1/0.26/16.5 | 90.0/2.3/0.78/10.0 -> 88.6/1.5/0.06/9.6 | 51.4 (28.5) -> 47.8 (24.8) % |
| replay prose (new) | 51.6/7.3/4.40/46.0 -> 43.2/1.8/0.08/20.6 | 67.1/7.8/5.13/31.7 -> 58.4/2.4/0.39/21.0 | 72.7/5.6/3.36/26.9 -> 70.4/2.3/0.29/24.8 | 83.4/2.4/0.85/16.5 -> 82.6/1.5/0.07/16.5 | 49.5 (28.1) -> 46.1 (24.6) % |
| lower-case chat (both sets) | 57.6/7.1/4.21/40.7 -> 48.5/1.9/0.09/21.8 | 71.4/7.7/4.97/27.2 -> 63.5/2.4/0.35/19.5 | 82.9/4.8/2.73/17.1 -> 80.5/2.1/0.25/15.4 | 91.6/2.2/0.72/8.4 -> 90.6/1.4/0.05/7.9 | 51.7 (29.1) -> 48.2 (25.6) % |

Relevant share of the shown words with 1 letter typed: about 40 % -> 94-96 %. The price is 8 to 9 points of hits with 1
letter and about 3 points of the keystrokes the flicks save. A wrong key that remains is mostly the strip's best word,
which keeps its key (the strip and the keys never disagree).

The strip (the same before and after: the rule changes only the keys), word being typed first / among the first 3:

| text | 1 letter | 2 letters | 3 letters | 4+ letters | next word, nothing typed |
|---|---|---|---|---|---|
| play, test part | 26.6/44.5 | 35.7/55.1 | 50.5/66.6 | 58.3/79.7 | 12.4/20.7 |
| chat (all three sets) | 33.9/54.0 | 50.0/68.6 | 65.3/84.9 | 85.1/95.7 | 14.4-20.4/27.1-35.1 |
| replay prose (new) | 30.9/44.5 | 41.9/58.5 | 51.7/78.0 | 76.1/94.4 | 15.4/28.7 |
| lower-case chat (both sets) | 28.7/48.5 | 43.6/62.7 | 60.5/82.2 | 84.2/95.2 | 10.8-14.1/21.3-27.1 |

`FlickReplayTest` keeps it so on every held-out set: with 1 letter typed at most two thirds of 0.1.7's wrong keys (2
letters: 80 %), at most 12 points fewer hits, at most 3 keys with a word and at most 0.5 noise words per position, no more
wrong keys with 3 or more letters, and the strip unchanged. It also writes 20 random moments as text screens, 0.1.7 and
now side by side (`prediction/build/reports/prediction/flick-screens.md`), to read as a user would.
