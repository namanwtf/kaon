# Word counts for the languages wordfreq has no list for

`<lang>.tsv.gz`: the words of openly licensed text and how often each was seen, written by `../fetch_corpus.py` and read
by `../build_dicts.py` for the languages whose `source` is `"corpus"` in its `LANGS`. They are committed so that the
dictionaries can be rebuilt (and checked by CI's "Dictionaries match their inputs") without downloading anything.

Format (gzip, mtime 0, reproducible): `#` comment lines naming the sources and their SHA-256, then `# total<TAB>N` (every
word counted), then `word<TAB>count`, most frequent first. Only words seen at least three times, at most 120 000.

| File | Language | Source | Tokens counted | Words kept |
|---|---|---|---|---|
| `mr.tsv.gz` | Marathi | Dakshina, native-script Wikipedia (train and validation splits) | 3.42 M | 86 985 |
| `te.tsv.gz` | Telugu | same | 7.88 M | 120 000 |
| `gu.tsv.gz` | Gujarati | same | 2.26 M | 57 691 |
| `kn.tsv.gz` | Kannada | same | 6.88 M | 120 000 |
| `ml.tsv.gz` | Malayalam | same | 5.99 M | 120 000 |
| `pa.tsv.gz` | Punjabi (Gurmukhi) | same | 4.10 M | 51 840 |
| `az.tsv.gz` | Azerbaijani | Common Voice sentences (`server/data/az`, commit 607e8059) | 0.64 M | 23 399 |
| `cy.tsv.gz` | Welsh | same (`cy`) | 1.11 M | 19 207 |
| `eu.tsv.gz` | Basque | same (`eu`) | 0.42 M | 16 981 |
| `gl.tsv.gz` | Galician | same (`gl`) | 1.00 M | 24 534 |
| `sw.tsv.gz` | Swahili | same (`sw`) | 0.86 M | 15 918 |
| `uz.tsv.gz` | Uzbek (Latin) | same (`uz`) | 0.88 M | 34 797 |
| `ka.tsv.gz` | Georgian | same (`ka`) | 0.90 M | 36 786 |
| `hy.tsv.gz` | Armenian | same (`hy-AM`) | 1.65 M | 43 953 |

Licence: each file has its source's licence. The Dakshina files (`mr`, `te`, `gu`, `kn`, `ml`, `pa`) are CC BY-SA 4.0;
the Common Voice files (`az`, `cy`, `eu`, `gl`, `sw`, `uz`, `ka`, `hy`) are CC0 1.0.

Dakshina: Brian Roark, Lawrence Wolf-Sonkin, Christo Kirov, Sabrina J. Mielke,
Cibu Johny, Isin Demirsahin and Keith Hall, "Processing South Asian Languages Written in the Latin Script: the Dakshina
Dataset", LREC 2020, https://github.com/google-research-datasets/dakshina (CC BY-SA 4.0; its text is from Wikipedia, CC
BY-SA). What was changed: the sentences were reduced to word counts (NFC; Malayalam chillu letters in their atomic form;
zero-width joiners removed), and the sentences of Dakshina's romanised test split were left out (they are the held-out text
of the tests).

The Common Voice files: Mozilla Common Voice's sentence collection, https://github.com/common-voice/common-voice
(`server/data/<locale>`), CC0 1.0, so these counts are CC0 too. What was changed: the same reduction to word counts; a
script's own punctuation (Armenian ։ ՝ ՞) ends a word; Azerbaijani I and İ are lowered as in Turkish (ı, i); Uzbek's
turned comma and modifier apostrophe (oʻ, gʻ, ʼ) and the other quote marks are the one apostrophe `'` of the keyboard.
Languages with too few sentences there for a dictionary (Estonian, Albanian, Kazakh, Afrikaans, Irish and Maltese have
1 500-10 000 lines each) are not built.
