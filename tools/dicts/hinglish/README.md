# tools/dicts/hinglish: data behind the Hinglish dictionary

## The two `.tsv.gz` tables: derived from Dakshina, CC BY-SA 4.0

`dakshina_hi_pairs.tsv.gz` and `dakshina_hi_bigrams.tsv.gz` are **derived from the Dakshina dataset**
(<https://github.com/google-research-datasets/dakshina>), which is licensed
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The tables stay under **CC BY-SA 4.0** (share-alike); the
rest of the repository's licence is not changed by them, and the shipped `hi-latn.kdic` carries only word frequencies,
flags and next-word counts computed from them.

Credit: Brian Roark, Lawrence Wolf-Sonkin, Christo Kirov, Sabrina J. Mielke, Cibu Johny, Isin Demirsahin and Keith Hall,
"Processing South Asian Languages Written in the Latin Script: the Dakshina Dataset", Proceedings of LREC 2020,
pages 2413-2423. The text of the dataset is taken from Wikipedia (the Hindi Wikipedia, and sentences sampled from it that
native speakers romanised), which is itself licensed CC BY-SA.

What was changed (the tables are not the dataset):

* Only the Hindi (`hi`) part of Dakshina is used.
* The word lexicon (Devanagari word, romanisation written by a native speaker) and the romanised sentences were reduced to
  **counts**: `dakshina_hi_pairs.tsv.gz` has `Devanagari word, spelling, lexicon count, sentence count`, with spellings of
  Latin letters a-z only; the sentences themselves are not stored.
* `dakshina_hi_bigrams.tsv.gz` has `word, next word, count` for adjacent Devanagari words of the Hindi Wikipedia validation text
  and of the native side of the romanised sentences; pairs seen fewer than 3 times, and words outside the 14 000 most
  frequent ones, are dropped.
* `../fetch_dakshina.py` rebuilds both tables from the dataset (inputs pinned by SHA-256, see the script).

Dictionaries built from the tables are not the dataset either: `../build_hinglish.py` mixes the counts with the spelling
rules of `../hinglish_rules.py`, the chat spellings below and the English words of `en.kdic`. The credit is repeated in
`app/src/main/assets/dicts/NOTICE.txt`, in the app under Settings, About, Credits, and in the README.

## `chat_words.tsv`: written for Kaon, CC0

Hand-written chat spellings of the most frequent words (mein/me, yeh/yah, hume, wo) and a few chat words that have no
Devanagari form (nhi, bht, plz, tq, thnx, hii, timepass, ...). Original to this project; no source text was copied.
