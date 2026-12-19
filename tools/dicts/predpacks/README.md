# tools/dicts/predpacks: the "Better suggestions" downloads

`<lang>.kdlm.gz` is the optional next-word model of one language (docs/PREDICTION_PACKS.md): a smoothed trigram model
(interpolated modified Kneser-Ney, word pairs seen at least twice and word triples at least three times) over the words of
the language's dictionary, in the format of `prediction/docs/kdlm-format.md`. `../build_prediction_packs.py` makes them from
the pinned sources below; `../prediction_packs.py --write` pins them in `app/src/main/assets/predictionpacks.tsv`, and
`../publish_prediction_packs.sh` stages them for the release named there (`prediction-packs-N`). They are not part of the APK:
the app downloads one only when the user taps Download in Settings, Typing, "Better suggestions".

The text itself is not stored: only word-pair and word-triple probabilities, cut to the words of the dictionary.

| file | sources | licence of the model |
|---|---|---|
| en de fr es it `.kdlm.gz` | Common Voice | CC0 1.0 |
| pt `.kdlm.gz` | Common Voice and Universal Dependencies treebanks | CC BY-SA 4.0 (share-alike of the treebanks) |

## Sources

* **Mozilla Common Voice**, sentences written or collected for people to read aloud: `server/data/<locale>/*.txt` of
  <https://github.com/common-voice/common-voice> at commit `607e80594d06b65968af503d15fe60f81b7da2d2`, released under
  [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (the `LICENSE` of that folder). The same files, with the same
  choices (lists left out, parliament text capped at 25 % of the lines), as `../fetch_ngrams.py` counts for the built-in
  tables (`../ngrams/README.md`); English, which that script leaves out, is counted the same way.
* **Universal Dependencies** treebanks (Portuguese only): UD_Portuguese-Bosque (Rademaker, Freitas, de Souza, Silveira,
  Cavalcanti, Evelyn, Rocha, Soares-Bastos, Bick, Chalub and others) and UD_Portuguese-GSD (Rademaker, McDonald, Nivre, Zeman,
  Chalub, Ramisch, Belieni, Wille, Pintucci), CC BY-SA 4.0, at the commits in `../fetch_ngrams.py`. Change: the `# text`
  sentences were reduced to word-pair and word-triple probabilities.

CC0 and CC BY-SA 4.0 data can be distributed with a GPL-3.0 program. Each release carries this file as
`NOTICE-prediction.txt`.

## Held out

As for the built-in tables: every line gets a bucket from the SHA-256 of its loose form (`fetch_ngrams.bucket`); buckets 0
and 1 are never counted, nor a line with a sentence of the bench's samples in it, so the bench measures text the models never
saw.
