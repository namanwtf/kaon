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

Licence: CC BY-SA 4.0, as their source. Dakshina: Brian Roark, Lawrence Wolf-Sonkin, Christo Kirov, Sabrina J. Mielke,
Cibu Johny, Isin Demirsahin and Keith Hall, "Processing South Asian Languages Written in the Latin Script: the Dakshina
Dataset", LREC 2020, https://github.com/google-research-datasets/dakshina (CC BY-SA 4.0; its text is from Wikipedia, CC
BY-SA). What was changed: the sentences were reduced to word counts (NFC; Malayalam chillu letters in their atomic form;
zero-width joiners removed), and the sentences of Dakshina's romanised test split were left out (they are the held-out text
of the tests). Mozilla Common Voice sentences (CC0), when a language uses them, are counted the same way.
