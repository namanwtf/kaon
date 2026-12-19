# tools/dicts/ngrams: next-word counts of the languages other than English

`<lang>.tsv.gz` holds, for one language, how often a word was followed by another in openly licensed text, how often each
word was followed by any word, how often a word started a sentence (and how many sentences were counted), and for words
often written with a capital in the middle of a sentence how often they were (German also: how often after an article). `../fetch_ngrams.py` derives them from the pinned
sources below (it is not needed to build the app or the dictionaries); `../build_dicts.py` and `../build_hinglish.py` read
them and write the next-word tables of the `.kdic` files. The text itself is not stored: only counts of word pairs, cut to the
words of the language's dictionary and to the most frequent followers of each word (see the script's docstring).

| file | sources | licence of the counts |
|---|---|---|
| de fr es it nl pl cs uk tr ar ca bg hu lt `.tsv.gz` | Common Voice | CC0 1.0 |
| hi `.tsv.gz` | Common Voice (the Hindi table of `hi.kdic` also adds the Dakshina pairs of `../hinglish/`, CC BY-SA 4.0) | CC0 1.0 |
| pt sv da nb fi ru el he ro id sk sl lv is `.tsv.gz` | Common Voice and Universal Dependencies treebanks | CC BY-SA 4.0 (share-alike of the treebanks) |
| hi-latn `.tsv.gz` | Hinglish-TOP | Apache License 2.0 |
| az cy eu gl sw uz ka hy vi sh sr `.tsv.gz` (language packs) | Common Voice, and for vi sh sr az cy uz ka hy Universal Dependencies treebanks | CC BY-SA 4.0 (az uz ka hy vi sh sr cy: share-alike of the treebanks; eu gl sw: CC0 counts, shipped under the dictionaries' CC BY-SA 4.0) |
| bn mr ta te gu kn ml pa ur `.tsv.gz` (language packs) | Common Voice, Dakshina's native-script Wikipedia text, and Universal Dependencies treebanks (bn mr ta te gu ml pa) | CC BY-SA 4.0 |

The languages added after 0.1.30 get their tables in files of their own (`<lang>.kdp`, written by `../build_dicts.py` beside
the unchanged `.kdic`; downloaded with the language pack from release language-packs-2 on, docs/MULTILANGUAGE.md). Text
used for them: Common Voice as below (pa-IN for Punjabi, hr and sr together for Serbo-Croatian in both alphabets, hy-AM for
Armenian); Dakshina's `native_script_wikipedia` text (CC BY-SA 4.0, Wikipedia; source 6 of the dictionaries' NOTICE) for the
Indian languages and Urdu, at most `DAKSHINA_MAX_LINES` (300 000) lines each, without the sentences of its romanised test
split; Wikipedia, news and Welsh-Wikipedia files of Common Voice count as formal (`FORMAL_FILE_ADDED`). Treebanks with a
non-commercial clause (Basque-BDT, Galician-CTG, Tamil-TTB, Urdu-UDTB) or LGPL-LR (Galician-TreeGal) were left out.

No table: Malay (`ms`, 42 sentences in Common Voice) and Filipino (`fil`, 925): too little text to say what follows what.
Macedonian and Persian have dictionaries but no layout, so they are not shipped and get no table.

## Sources

* **Mozilla Common Voice**, sentences written or collected for people to read aloud:
  `server/data/<locale>/*.txt` of <https://github.com/common-voice/common-voice> at commit
  `607e80594d06b65968af503d15fe60f81b7da2d2` (the commit the bench's English, German and French samples come from), released
  under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (the `LICENSE` of that folder). Files that are lists
  rather than sentences (addresses, cities, toponyms, single words, Wikidata templates) are left out. Much of it is
  Wikipedia sentences, parliament proceedings (Europarl) and books: formal written language, not chat. So that parliament
  text does not make up a language's table, the Europarl files are cut to at most 25 % of the counted lines where the
  language has other text (`PARLIAMENT_SHARE`; Polish had 205 000 Europarl lines against 23 000 others, Dutch 251 000
  against 66 000). The Hindi collection is mostly news headlines ("... को गोली मारी"): only its lines that end like a
  sentence (। ? ! .) are counted (`SENTENCES_ONLY`, 5 282 lines), and a colon typed as a visarga ("दिल्लीः") is read as the
  word before it. A question in the style of a headline (a colon, comma, dash, quotes or Latin letters in it, opening with
  जानिए, जानें or आखिर, or ending with a noun rather than a verb: "क्या भाजपा को मिलेगा फायदा?") counts for the word pairs
  but gives no sentence starter (`headline_question`, `HEADLINE_QUESTIONS`).
  Each pair and starter row carries a fourth column: its count in everyday text. Formal are the files of Wikipedia,
  parliament, news and encyclopaedias (`FORMAL_FILE`: wiki*, *europarl*, setimes*, dogc*, dogv*, gencat*, *enciclopedia*),
  all of Hindi (`FORMAL_CV`), the treebanks but the spoken Slovenian one, and Arabic verse (`scripture_line`: a line most of
  whose letters carry short vowels, or with a word of `AR_SCRIPTURE`), which is cut to at most 25 % of the Arabic lines
  (`SCRIPTURE_SHARE`); the rest (sentence-collector and the like, Hinglish-TOP) is everyday. The build offers a pair seen
  only in formal text only for the most frequent next words (`../README.md`, step 7b).
* **Universal Dependencies** treebanks (the `# text` lines, plain sentences), only where Common Voice has little text, and only
  treebanks without a non-commercial clause (Arabic-PADT, Bulgarian-BTB, Greek-GDT, Hebrew-HTB, Hindi-HDTB and
  Russian-SynTagRus were left out for theirs). Licence CC BY-SA 4.0 unless noted; repositories
  `https://github.com/UniversalDependencies/<name>` at the commits in `../fetch_ngrams.py`. Credit (contributors as each
  treebank's README lists them):
  * UD_Norwegian-Bokmaal: Øvrelid, Jørgensen, Hohle, Tollersrud, Dale, Solberg, Kåsen;
  * UD_Finnish-TDT: Ginter, Kanerva, Laippala, Miekka, Missilä, Ojala, Pyysalo;
  * UD_Finnish-FTB (CC BY 4.0): Piitulainen, Nurmi, Rueter;
  * UD_Greek-GUD: Markantonatou, Bompolas, Stamou, Vak;
  * UD_Hebrew-IAHLTwiki: Zeldes, Algom, Ordan, Ben Moshe, Wigderson;
  * UD_Indonesian-GSD: McDonald, Nivre, Zeman, Larasati, Alfina; UD_Indonesian-CSUI: Alfina, Arwidarasti, Hanifmuti,
    Dinakaramani, Manurung, Rashel, Luthfi;
  * UD_Slovak-SNK: Gajdošová, Šimková, Zeman;
  * UD_Slovenian-SSJ: Dobrovoljc, Erjavec, Krek; UD_Slovenian-SST: Dobrovoljc, Nivre;
  * UD_Latvian-LVTB: Pretkalniņa, Rituma, Nešpore-Bērzkalne, Saulīte, Znotiņš, Grūzītis;
  * UD_Icelandic-Modern: Rúnarsson, Arnardóttir, Hafsteinsson, Barkarson, Jónsdóttir, Steingrímsson, Sigurðsson;
    UD_Icelandic-GC: Þorsteinsson, Óladóttir, Arnardóttir, Þórðarson, Símonarson, Ásgeirsdóttir;
  * UD_Swedish-Talbanken: Nivre, Smith, Norrman;
  * UD_Danish-DDT: Johannsen, Martínez Alonso, Plank;
  * UD_Romanian-RRT: Barbu Mititelu, Irimia, Perez, Ion, Simionescu, Popel;
  * UD_Russian-Taiga: Lyashevskaya, Rudina, Vlasova, Zhuravleva (blogs, social media, poetry, news);
  * UD_Portuguese-Bosque: Rademaker, Freitas, de Souza, Silveira, Cavalcanti, Evelyn, Rocha, Soares-Bastos, Bick, Chalub and
    others; UD_Portuguese-GSD: Rademaker, McDonald, Nivre, Zeman, Chalub, Ramisch, Belieni, Wille, Pintucci.
  * for the language packs: UD_Bengali-BRU: Jannat, Rahoman, Sourov, Ferdaousi, Shahzadi, Zeman; UD_Marathi-UFAL: Ravishankar;
    UD_Tamil-MWTT: Kengatharaiyer, Krishnamurthy, Balasubramani; UD_Telugu-MTG: Rama, Vajjala; UD_Gujarati-GujTB: Mehta,
    Jobanputra; UD_Malayalam-UFAL: Stephen, Zeman; UD_Punjabi-PunTB: Arora; UD_Vietnamese-VTB: Nguyễn Thị Lương, Hà Mỹ Linh,
    Lê Hồng Phương, Nguyễn Thị Minh Huyền; UD_Vietnamese-TueCL: Do, Çöltekin; UD_Croatian-SET: Samardžić, Miletić, Ljubešić,
    Agić, Zeman; UD_Serbian-SET: Samardžić, Miletić, Ljubešić; UD_Azerbaijani-TueCL: Eslami, Çöltekin; UD_Welsh-CCG:
    Heinecke, Tyers; UD_Uzbek-UT: Akhundjanova; UD_Uzbek-UzUDT: Matlatipov, Kuriyozov; UD_Georgian-GLC: Lobzhanidze;
    UD_Georgian-GNC: Meurer; UD_Armenian-ArmTDP and UD_Armenian-BSUT: Yavrumyan.
* **Dakshina** (Roark et al., "Processing South Asian Languages Written in the Latin Script: the Dakshina Dataset", LREC
  2020, <https://github.com/google-research-datasets/dakshina>, v1.0, files pinned in `../dakshina_pins.py`), CC BY-SA 4.0:
  the native-script Wikipedia text of bn gu kn ml mr pa ta te ur, for the language packs' tables.
* **Hinglish-TOP** (Google Research; described in "CST5: Data Augmentation for Code-Switched Semantic Parsing", 2022,
  <https://arxiv.org/abs/2211.07514>): <https://github.com/google-research-datasets/Hinglish-TOP-Dataset> at commit
  `fdd3998a6573130659bfa1ce4b1ebe698df2bf3a`, licensed under the
  [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) (its `LICENSE.md`). Only the code-switched query column is
  used: the human-annotated train split and the generated set; its validation split is the tuning sample and its test split
  the held-out sample of the bench (none of their queries is counted). Change: the queries were reduced to word-pair counts.
  The queries are requests to an assistant (alarms, reminders, weather, messages), so `build_hinglish.py` gives their pairs
  less weight than the others (`TOP_SCALE`).

Licences and GPL-3.0: CC0, CC BY 4.0, CC BY-SA 4.0 and Apache-2.0 data can be distributed with a GPL-3.0 program; the
dictionaries are distributed under CC BY-SA 4.0 as before (`app/src/main/assets/dicts/NOTICE.txt`, which repeats this credit).

## Held out

Every line gets a bucket from the SHA-256 of its loose form (`fetch_ngrams.bucket`: case-folded, without punctuation, single
spaces, so that "Ein Satz." and "ein Satz" share a bucket and are counted once); buckets 0 and 1 (10 %) are never counted,
nor a line one of whose sentences is in bucket 0 or 1, nor a line with a sentence of the bench's samples in it.
`tools/bench/make_heldout.py` draws the bench's held-out samples (`prediction/src/test/resources/bench/cv_<lang>.txt`) from
bucket 0 and its tuning samples (`tune_cv_<lang>.txt`) from bucket 1 (one sentence per loose form); the sentences of the
existing English, German and French samples are never counted either. The Hinglish tuning and held-out samples share no query (in their loose form), and
none of them is counted. `tools/dicts/test_fetch_ngrams.py` tests the buckets, the near-duplicates and the counting.
