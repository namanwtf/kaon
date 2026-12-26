# tools/dicts/predpacks: the "Better suggestions" downloads

`<lang>.kdlm.gz` is the optional next-word model of one language (docs/PREDICTION_PACKS.md): a smoothed trigram model
(interpolated modified Kneser-Ney, word pairs seen at least twice and word triples at least three times) over the words of
the language's dictionary, in the format of `prediction/docs/kdlm-format.md`. `../build_prediction_packs.py` makes them from
the pinned sources below; `../prediction_packs.py --write` pins them in `app/src/main/assets/predictionpacks.tsv`, and
`../publish_prediction_packs.sh` stages them for the release named there (`prediction-packs-N`). They are not part of the APK:
the app downloads one only when the user taps Download in Settings, Typing, "Better suggestions".

The text itself is not stored: only word-pair and word-triple probabilities over the words of the dictionary.

## Licence: CC BY-SA 4.0

All the models are adapted databases licensed under **Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA
4.0)**, <https://creativecommons.org/licenses/by-sa/4.0/>. They are not covered by the GPL-3.0 licence of Kaon's source code.
If you redistribute them or build on them, credit the sources below, say that they were changed, and share your version
under CC BY-SA 4.0 (or a compatible licence).

Every model's words (its vocabulary) are those of Kaon's dictionary of the language (CC BY-SA 4.0, adapted from wordfreq and
its sources). Its probabilities are counted in (since `prediction-packs-2`, the release these files are for):

| file | probabilities counted in |
|---|---|
| en de fr es it nl pl tr uk cs hu lt `.kdlm.gz` | Mozilla Common Voice sentences (CC0 1.0) and Tatoeba sentences (CC BY 2.0 FR) |
| pt `.kdlm.gz` | Common Voice, Tatoeba, and the Universal Dependencies treebanks UD_Portuguese-Bosque and UD_Portuguese-GSD (CC BY-SA 4.0) |
| ru `.kdlm.gz` | Common Voice, Tatoeba, and UD_Russian-Taiga (CC BY-SA 4.0) |
| da `.kdlm.gz` | Common Voice, Tatoeba, and UD_Danish-DDT (CC BY-SA 4.0) |
| sv `.kdlm.gz` | Common Voice, Tatoeba, and UD_Swedish-Talbanken (CC BY-SA 4.0) |
| fi `.kdlm.gz` | Common Voice, Tatoeba, UD_Finnish-TDT (CC BY-SA 4.0) and UD_Finnish-FTB (CC BY 4.0) |
| he `.kdlm.gz` | Common Voice, Tatoeba, and UD_Hebrew-IAHLTwiki (CC BY-SA 4.0) |
| ca `.kdlm.gz` | Common Voice (Tatoeba has little Catalan) |
| hi-latn `.kdlm.gz` | Hinglish-TOP (Google Research, Apache-2.0): its train split and generated set, Hinglish in Latin letters |

`prediction-packs-1` had en, de, fr, es, it (Common Voice only) and pt (Common Voice and the two Portuguese treebanks).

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
* **Tatoeba**, <https://tatoeba.org>: everyday sentences written and translated by Tatoeba's contributors, licensed under
  [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/) (the few CC0 sentences are counted alike). The export of
  21 December 2024 (`sentences.tar.bz2`, Tatoeba's weekly export), as mirrored on Hugging Face at
  <https://huggingface.co/datasets/Tom9358/tatoeba_21-dec-2024>, revision `f440fffa2d00a669bf3ed9fc2c996e6802527f0e`,
  SHA-256 `b9702e8d50c14faa5f76736ecbc821b866dcf41e06fe8fe0d3cfff0e836b46d0`. Change: the few names its sentences repeat
  ("Tom", "Mary") are left out as unknown words (`build_prediction_packs.tatoeba_names`), and the sentences were reduced to
  word-pair and word-triple probabilities.
* **Hinglish-TOP** (Hinglish only), Google Research, <https://github.com/google-research-datasets/Hinglish-TOP-Dataset> at
  commit `fdd3998a6573130659bfa1ce4b1ebe698df2bf3a`, licensed under the Apache License 2.0 (its text is in the dictionaries'
  notice below): the code-switched side of its train split and its generated set. Change: reduced to word-pair and word-triple probabilities.
* **Universal Dependencies** treebanks of Russian, Danish, Swedish, Finnish and Hebrew, the `# text` sentences, at the commits
  pinned in `../fetch_ngrams.py` (`UD`), licensed under CC BY-SA 4.0 (UD_Finnish-FTB: CC BY 4.0,
  <https://creativecommons.org/licenses/by/4.0/>): UD_Russian-Taiga (Lyashevskaya et al.), UD_Danish-DDT (Johannsen et al.),
  UD_Swedish-Talbanken (Nivre et al.), UD_Finnish-TDT (Ginter et al.), UD_Finnish-FTB (Piitulainen et al.),
  UD_Hebrew-IAHLTwiki (Zeldes et al.); <https://universaldependencies.org>. Change: the sentences were reduced to word-pair and
  word-triple probabilities.
* **Universal Dependencies** treebanks of Portuguese, the `# text` sentences, licensed under CC BY-SA 4.0,
  <https://creativecommons.org/licenses/by-sa/4.0/>:
  * UD_Portuguese-Bosque, <https://github.com/UniversalDependencies/UD_Portuguese-Bosque> at commit
    `036da549f7d74034c666c19c04e5150e305fe43d`; authors (as its README lists them): Rademaker, Freitas, de Souza, Silveira, Cavalcanti, Evelyn, Rocha,
    Soares-Bastos, Bick, Chalub and others;
  * UD_Portuguese-GSD, <https://github.com/UniversalDependencies/UD_Portuguese-GSD> at commit
    `58dccb570416fa13a52b6f6b398b17bea872907c`; authors (as its README lists them): Rademaker, McDonald, Nivre, Zeman,
    Chalub, Ramisch, Belieni, Wille, Pintucci.
  Change: the sentences were reduced to word-pair and word-triple probabilities.

CC BY-SA 4.0, CC BY, Apache-2.0 and CC0 data can be distributed with a GPL-3.0 program. Each release carries this file as
`NOTICE-prediction.txt`, followed by the dictionaries' notice.

## Held out

As for the built-in tables: every line gets a bucket from the SHA-256 of its loose form (`fetch_ngrams.bucket`); buckets 0
and 1 are never counted, nor a line with a sentence of the bench's samples in it, so the bench measures text the models never
saw. Since `prediction-packs-2` also never: a line of Kaon's other held-out text (its English chat and prose, its Hinglish
messages, the flick-up words', the emoji suggestions' and the head-to-head bench's sentences: `HELD_OUT_FILES`), and a line
that holds such a sentence of four words or more whole, or is held whole in one (`Near`: everyday text says the same short
things as chat; "did you remember to lock the door" is in Tatoeba and in Kaon's chat sample, and so is never counted). For
Hinglish the held-out text is Hinglish-TOP's validation and test splits and Kaon's own Hinglish messages.
