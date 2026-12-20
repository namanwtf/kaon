# tools/dicts/predpacks: the "Better suggestions" downloads

`<lang>.kdlm.gz` is the optional next-word model of one language (docs/PREDICTION_PACKS.md): a smoothed trigram model
(interpolated modified Kneser-Ney, word pairs seen at least twice and word triples at least three times) over the words of
the language's dictionary, in the format of `prediction/docs/kdlm-format.md`. `../build_prediction_packs.py` makes them from
the pinned sources below; `../prediction_packs.py --write` pins them in `app/src/main/assets/predictionpacks.tsv`, and
`../publish_prediction_packs.sh` stages them for the release named there (`prediction-packs-N`). They are not part of the APK:
the app downloads one only when the user taps Download in Settings, Typing, "Better suggestions".

The text itself is not stored: only word-pair and word-triple probabilities over the words of the dictionary.

## Licence: CC BY-SA 4.0

All six models are adapted databases licensed under **Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA
4.0)**, <https://creativecommons.org/licenses/by-sa/4.0/>. They are not covered by the GPL-3.0 licence of Kaon's source code.
If you redistribute them or build on them, credit the sources below, say that they were changed, and share your version
under CC BY-SA 4.0 (or a compatible licence).

| file | words (the vocabulary) | probabilities counted in |
|---|---|---|
| en de fr es it `.kdlm.gz` | Kaon's dictionary of the language (CC BY-SA 4.0, adapted from wordfreq and its sources) | Mozilla Common Voice sentences (CC0 1.0) |
| pt `.kdlm.gz` | Kaon's Portuguese dictionary (CC BY-SA 4.0, adapted from wordfreq and its sources) | Mozilla Common Voice sentences (CC0 1.0) and two Universal Dependencies treebanks (CC BY-SA 4.0) |

What was changed: each model keeps only the words of Kaon's dictionary of the language (`app/src/main/assets/dicts/<lang>.kdic`,
at most 65 533 words, the most frequent in the text), and the sentences were reduced to smoothed, quantised word-pair and
word-triple probabilities in the KDLM binary format (`prediction/docs/kdlm-format.md`).

## Sources and credit

* **Kaon's dictionaries** (the list of words of each model): adapted databases under CC BY-SA 4.0, built from **wordfreq**
  by Robyn Speer, <https://github.com/rspeer/wordfreq> (version 3.1.1; its data is redistributable under CC BY-SA 4.0), which
  combines Google Books Ngrams, the Leeds Internet Corpus, Wikipedia, ParaCrawl, OPUS OpenSubtitles 2018, the SUBTLEX word
  lists (Marc Brysbaert et al.), NewsCrawl, Global Voices, OSCAR, and word statistics from Reddit and Twitter. The full
  attribution of the dictionaries, with every source's terms, is the dictionaries' notice, repeated in full at the end of
  this file (in Kaon's repository: `app/src/main/assets/dicts/NOTICE.txt`).
* **Mozilla Common Voice**, sentences written or collected for people to read aloud: `server/data/<locale>/*.txt` of
  <https://github.com/common-voice/common-voice> at commit `607e80594d06b65968af503d15fe60f81b7da2d2`, released under
  [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (the `LICENSE` of that folder). Lists (addresses, cities,
  single words) are left out and parliament text is capped at 25 % of the lines, as for Kaon's built-in tables; English is
  counted the same way.
* **Universal Dependencies** treebanks (Portuguese only), the `# text` sentences, licensed under CC BY-SA 4.0,
  <https://creativecommons.org/licenses/by-sa/4.0/>:
  * UD_Portuguese-Bosque, <https://github.com/UniversalDependencies/UD_Portuguese-Bosque> at commit
    `036da549f7d74034c666c19c04e5150e305fe43d`; authors (as its README lists them): Rademaker, Freitas, de Souza, Silveira, Cavalcanti, Evelyn, Rocha,
    Soares-Bastos, Bick, Chalub and others;
  * UD_Portuguese-GSD, <https://github.com/UniversalDependencies/UD_Portuguese-GSD> at commit
    `58dccb570416fa13a52b6f6b398b17bea872907c`; authors (as its README lists them): Rademaker, McDonald, Nivre, Zeman,
    Chalub, Ramisch, Belieni, Wille, Pintucci.
  Change: the sentences were reduced to word-pair and word-triple probabilities.

CC BY-SA 4.0 and CC0 data can be distributed with a GPL-3.0 program. Each release carries this file as
`NOTICE-prediction.txt`, followed by the dictionaries' notice.

## Held out

As for the built-in tables: every line gets a bucket from the SHA-256 of its loose form (`fetch_ngrams.bucket`); buckets 0
and 1 are never counted, nor a line with a sentence of the bench's samples in it, so the bench measures text the models never
saw.
