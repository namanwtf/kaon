#!/usr/bin/env python3
"""Derive Kaon's next-word counts (word pairs and sentence starters) for every shipped language but English from openly
licensed text, reproducibly.

    python fetch_ngrams.py                         # every language; clones the pinned sources into --cache
    python fetch_ngrams.py --langs de,fr --cache /path/to/cache

It is NOT needed to build the app or the dictionaries: the tables it writes (ngrams/<lang>.tsv.gz) are committed and are
what build_dicts.py and build_hinglish.py read. Run it only to regenerate them. Every source is a git repository pinned to a
commit (git checks the content against the commit hash), so the output is the same on every run; the gzip files are written
with mtime 0 and are byte-for-byte reproducible.

Sources (licences in ngrams/README.md and app/src/main/assets/dicts/NOTICE.txt):

* Mozilla Common Voice, server/data/<locale>/*.txt (sentences written or collected for people to read aloud; CC0 1.0), at
  the commit the bench's held-out samples were drawn from. Files that are lists rather than sentences (addresses, cities,
  toponyms, single words, Wikidata templates) are left out.
* Universal Dependencies treebanks (the "# text" lines: plain sentences) for the languages where Common Voice has little text,
  only treebanks licensed CC BY-SA 4.0 or CC BY 4.0 (none with a non-commercial clause).
* Hinglish-TOP (Google Research, Apache-2.0): code-switched Hinglish requests in Latin letters, train split and the
  generated set; its test split is held out (bench), its validation split is for tuning.

Held-out text: every line gets a bucket from the SHA-256 of its loose form (`loose`: case-folded, punctuation and spacing
dropped, so near-duplicates share a bucket). Bucket 0 (5 %) is held out for measuring (tools/bench/make_heldout.py draws the
bench samples from it) and bucket 1 (5 %) is for tuning; neither is counted, and neither is a line one of whose sentences is
in bucket 0 or 1 (a held-out sentence may also sit inside a longer line). The sentences of the existing bench files
(prediction/src/test/resources/bench/) are never counted either, compared in their loose form, nor a line with one of them
in it.

What is counted, per source:
* Hindi Common Voice is mostly news headlines (no sentence-final punctuation: "... को गोली मारी"); only its lines that end
  like a sentence (। ? ! .) are counted (`SENTENCES_ONLY`).
* Parliament proceedings (Europarl files of Common Voice) are at most PARLIAMENT_SHARE of the lines counted where the language
  has other text, chosen by a hash of the line (`PARLIAMENT`): Polish and Dutch would otherwise be mostly Europarl.

Output, ngrams/<lang>.tsv.gz, one record per line, tab-separated:
    word <TAB> next word <TAB> count      a pair (words lower-cased as the keyboard does)
    ^ <TAB> word <TAB> count              a sentence starter
    word <TAB> * <TAB> count              how often the word was followed by any word (the denominator of its pairs)
    ^ <TAB> * <TAB> count                 how many sentences were counted (the denominator of the starters)
    = <TAB> Form <TAB> cap <TAB> mid <TAB> det [<TAB> num]
                                          casing: of the mid sentences occurrences (mid) of the word lower(Form), cap were
                                          capitalised, most often as Form; det of them came right after an article or
                                          determiner, number or numeral, num of those after a number or numeral (German
                                          only, see DETERMINERS and NUMBER_WORDS; num left out when 0). Only words capitalised in at least
                                          half of 3 or more occurrences; build_dicts.py uses it to keep names out of the
                                          tables and to give the words it offers their usual case.
Only words of the language's shipped dictionary (app/src/main/assets/dicts/<lang>.kdic: its word list, which does not depend
on these tables) are kept, and only the FIRSTS most frequent of them get followers (build_dicts.py uses fewer, so a word the
build filters out still leaves enough); per word, its MAX_FOLLOWERS most frequent
followers seen at least MIN_PAIR times, and the most frequent follower of every further first letter if it holds at least
EXTRA_SHARE of the word's followers (the flick-up keys want the best word per letter).

Written for Kaon (CC0).
"""
import argparse
import collections
import glob
import gzip
import hashlib
import io
import os
import re
import subprocess
import sys
import unicodedata

import regex

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "ngrams")
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))

CV = ("https://github.com/common-voice/common-voice", "607e80594d06b65968af503d15fe60f81b7da2d2")
HTOP = ("https://github.com/google-research-datasets/Hinglish-TOP-Dataset", "fdd3998a6573130659bfa1ce4b1ebe698df2bf3a")
UD = {  # treebank -> commit; licence checked in each repository's README ("License: ...") at that commit
    "UD_Norwegian-Bokmaal": "3e6c989e6e7ccc538651cf5dd38d8ffab49d8bc6",   # CC BY-SA 4.0
    "UD_Finnish-TDT": "32b508c0600056003d998ac18b7b463005c79ff9",         # CC BY-SA 4.0
    "UD_Finnish-FTB": "bbf7b93e3af7833d7c03e80044ceb3ef2da6229b",         # CC BY 4.0
    "UD_Greek-GUD": "90c70c051705fbc0818e4090c1b0988e640ee9b8",           # CC BY-SA 4.0
    "UD_Hebrew-IAHLTwiki": "0ee303409ce24e833fb2656d905b3d73b38e5a22",    # CC BY-SA 4.0
    "UD_Indonesian-GSD": "d4c39891f904775a541d55943fb7769f460109b9",      # CC BY-SA 4.0
    "UD_Indonesian-CSUI": "9bee0dc3f3d4b065c516be1f81b604cccc138096",     # CC BY-SA 4.0
    "UD_Slovak-SNK": "757c74c7c78ef427dde3a11553e22280e257c09a",          # CC BY-SA 4.0
    "UD_Slovenian-SSJ": "92437ad68396ac1873dc648335f5374b72a1526f",       # CC BY-SA 4.0
    "UD_Slovenian-SST": "d914eab705a2202845066579ddad51924022e500",       # CC BY-SA 4.0
    "UD_Latvian-LVTB": "972f50182ee0d6ce7886288cef4b225c1a43d4f2",        # CC BY-SA 4.0
    "UD_Icelandic-Modern": "3b8f23134d2f93733a4e3d06ea8629a81f9dff69",    # CC BY-SA 4.0
    "UD_Icelandic-GC": "f66330490f637d35cc01cf5bc8b3898c822a4dda",        # CC BY-SA 4.0
    "UD_Swedish-Talbanken": "0185ae1fb4728ae501bf2a329b958e6c6acb9c8d",   # CC BY-SA 4.0
    "UD_Danish-DDT": "179e9ae3aa9fb644a6fc7a846a0adc10ef631bc1",          # CC BY-SA 4.0
    "UD_Romanian-RRT": "806266ab15439eee0c195779adc315f0cf6fc93a",        # CC BY-SA 4.0
    "UD_Russian-Taiga": "445ea57e47a3adae3146d0a42d2a8876214f2d20",       # CC BY-SA 4.0
    "UD_Portuguese-Bosque": "036da549f7d74034c666c19c04e5150e305fe43d",   # CC BY-SA 4.0
    "UD_Portuguese-GSD": "58dccb570416fa13a52b6f6b398b17bea872907c",      # CC BY-SA 4.0
    # the languages added after 0.1.30 (their tables go into their language packs, not the APK)
    "UD_Bengali-BRU": "73f8e046a61f74ed0accb9edb9a95ca36cc6392c",         # CC BY-SA 4.0
    "UD_Marathi-UFAL": "e43d344100cb1dc84e783b44a23f72ad842bbe4e",        # CC BY-SA 4.0
    "UD_Tamil-MWTT": "77650b3f37c4b88d8fab3e3873460ced43524f0d",          # CC BY-SA 4.0
    "UD_Telugu-MTG": "72b7063462be67d41861992b7a322830af69428e",          # CC BY-SA 4.0
    "UD_Gujarati-GujTB": "5bfe84a32d671e6963529dc73226268ac8fd5fb4",      # CC BY-SA 4.0
    "UD_Malayalam-UFAL": "b4ca7136d4f95553f885ed7f4b52b78427b4f1ff",      # CC BY-SA 4.0
    "UD_Punjabi-PunTB": "e251850fc99b0ab6b09441db1a56156b9a949e7f",       # CC BY-SA 4.0
    "UD_Vietnamese-VTB": "fa7130860b65db9db342542c51dc57badd30fa9e",      # CC BY-SA 4.0
    "UD_Vietnamese-TueCL": "d49b83e4ce3b5d1086f936817a313843036eaf29",    # CC BY-SA 4.0
    "UD_Croatian-SET": "092656de5c69c7832b70e777fff5bde73acf1156",        # CC BY-SA 4.0
    "UD_Serbian-SET": "81798c1cf11f87148e9608ecc6e9ebfaf52b63bc",         # CC BY-SA 4.0
    "UD_Azerbaijani-TueCL": "5193dbc39e3d549900cf6dbf827892a6d6c6d592",   # CC BY-SA 4.0
    "UD_Welsh-CCG": "219e8d4f2f562fc1fb85a9df4ea91b5ea75c7665",           # CC BY-SA 4.0
    "UD_Uzbek-UT": "298d2854bedf843f558d1e6f2f43692921b345d3",            # CC BY-SA 4.0
    "UD_Uzbek-UzUDT": "5fd96b5e89d79c64f46658f62300a46481428c17",         # CC BY-SA 4.0
    "UD_Georgian-GLC": "78debc7128071beed236b69170ad7d4bccf52be1",        # CC BY-SA 4.0
    "UD_Georgian-GNC": "dd446b80fc035f3f2948dba619bd8ad0bfcff24e",        # CC BY-SA 4.0
    "UD_Armenian-ArmTDP": "a9715acf24ed8d75aaea31f12fe0465d6e6679dd",     # CC BY-SA 4.0
    "UD_Armenian-BSUT": "1e2671aab67283cd88e4611ff0b606cc4cc0de68",       # CC BY-SA 4.0
}

# Kaon language -> (Common Voice locale or None, UD treebanks)
LANGS = {
    "de": ("de", []), "fr": ("fr", []), "es": ("es", []), "it": ("it", []),
    "pt": ("pt", ["UD_Portuguese-Bosque", "UD_Portuguese-GSD"]), "nl": ("nl", []),
    "sv": ("sv-SE", ["UD_Swedish-Talbanken"]), "da": ("da", ["UD_Danish-DDT"]),
    "nb": ("nb-NO", ["UD_Norwegian-Bokmaal"]), "fi": ("fi", ["UD_Finnish-TDT", "UD_Finnish-FTB"]),
    "pl": ("pl", []), "cs": ("cs", []), "ru": ("ru", ["UD_Russian-Taiga"]), "uk": ("uk", []),
    "el": ("el", ["UD_Greek-GUD"]), "tr": ("tr", []), "he": ("he", ["UD_Hebrew-IAHLTwiki"]), "ar": ("ar", []),
    "hi": ("hi", []), "ca": ("ca", []), "bg": ("bg", []), "hu": ("hu", []), "ro": ("ro", ["UD_Romanian-RRT"]),
    "id": ("id", ["UD_Indonesian-GSD", "UD_Indonesian-CSUI"]), "sk": ("sk", ["UD_Slovak-SNK"]),
    "sl": ("sl", ["UD_Slovenian-SSJ", "UD_Slovenian-SST"]), "lt": ("lt", []), "lv": ("lv", ["UD_Latvian-LVTB"]),
    "is": ("is", ["UD_Icelandic-Modern", "UD_Icelandic-GC"]), "ms": ("ms", []),
    "fil": ("tl", []),
    "hi-latn": (None, []),  # Hinglish-TOP, see hinglish_top()
    # The languages added after 0.1.30 (LANGS_AFTER_0_1_30): their tables go into their language packs as a file of their own
    # (<lang>.kdp, build_dicts.py), never into the APK. The Indian languages also count the Wikipedia text of the Dakshina
    # dataset (DAKSHINA_WIKI); Serbo-Croatian ("sh") and Serbian in Cyrillic ("sr") count the same text, each in its own
    # alphabet (SERBIAN_TEXT).
    "bn": ("bn", ["UD_Bengali-BRU"]), "mr": ("mr", ["UD_Marathi-UFAL"]), "ta": ("ta", ["UD_Tamil-MWTT"]),
    "te": ("te", ["UD_Telugu-MTG"]), "gu": (None, ["UD_Gujarati-GujTB"]), "kn": ("kn", []),
    "ml": ("ml", ["UD_Malayalam-UFAL"]), "pa": ("pa-IN", ["UD_Punjabi-PunTB"]), "ur": ("ur", []),
    "vi": ("vi", ["UD_Vietnamese-VTB", "UD_Vietnamese-TueCL"]),
    "sh": ("hr", ["UD_Croatian-SET", "UD_Serbian-SET"]), "sr": ("hr", ["UD_Croatian-SET", "UD_Serbian-SET"]),
    "az": ("az", ["UD_Azerbaijani-TueCL"]), "cy": ("cy", ["UD_Welsh-CCG"]), "eu": ("eu", []), "gl": ("gl", []),
    "sw": ("sw", []), "uz": ("uz", ["UD_Uzbek-UT", "UD_Uzbek-UzUDT"]), "ka": ("ka", ["UD_Georgian-GLC", "UD_Georgian-GNC"]),
    "hy": ("hy-AM", ["UD_Armenian-ArmTDP", "UD_Armenian-BSUT"]),
}

# The languages added after 0.1.30, as build_dicts.LANGS_AFTER_0_1_30 (kept equal by test_fetch_ngrams.py).
LANGS_AFTER_0_1_30 = frozenset("bn mr ta te gu kn ml pa ur vi sh sr az cy eu gl sw uz ka hy".split())
# Dakshina (Roark et al., LREC 2020, CC BY-SA 4.0): the Wikipedia text of each Indian language, filtered by its authors to
# sentences in the native script, read from an extracted dakshina_dataset_v1.0 (--dakshina) and checked against the SHA-256 of
# dakshina_pins.py. Wikipedia is formal text. At most DAKSHINA_MAX_LINES of a language's lines are counted (chosen by a stable
# hash, kept_share): enough for the pairs of its 14 000 most frequent words, and the count fits in memory. The sentences of
# Dakshina's romanised test split are never counted (they are the held-out text of the Latin-letters layouts, as in
# fetch_corpus.py).
DAKSHINA_WIKI = {"bn", "gu", "kn", "ml", "mr", "pa", "ta", "te", "ur"}
DAKSHINA_MAX_LINES = 300000
# Serbo-Croatian: the Croatian Common Voice sentences and both SETimes treebanks (Latin letters), and the Serbian Common Voice
# sentences (Cyrillic), each written in the alphabet of the dictionary counted: Latin for "sh", Cyrillic for "sr"
# (build_dicts.SerbianCyrillic, the letter-for-letter conversion its word list was made with).
SERBIAN_TEXT = {"sh": "latin", "sr": "cyrillic"}
SERBIAN_CV = "sr"
# Formal files of the languages added after 0.1.30, by name: Wikipedia (also "hy_wiki", Welsh "wicipedia"), news (Welsh
# "newyddion"); FORMAL_FILE is kept as it was for the languages of 0.1.30.
FORMAL_FILE_ADDED = re.compile(r"wiki|wicipedia|newyddion")

# Common Voice files that are lists, not sentences
CV_SKIP = re.compile(r"addresses|cities|singleword|toponym|wikidata")
# Common Voice files of parliament proceedings: at most PARLIAMENT_SHARE of the counted lines where there is other text
PARLIAMENT = re.compile(r"europarl")
PARLIAMENT_SHARE = 0.25
# Formal text: Wikipedia, parliament, news, official gazettes and encyclopedias (Common Voice files by name), every Universal
# Dependencies treebank but the spoken one (EVERYDAY_TREEBANKS), Hindi Common Voice (news headlines) and scripture
# (scripture_line). Its pairs count for how likely a word is after another, but on their own they may not put a word in the
# slots a user sees: build_dicts.py takes a pair from formal text alone only for the most frequent words (see FORMAL_TOP there).
# The count of each pair and starter in the other text, the everyday text (sentences people wrote or collected for others to
# read aloud, books, translated everyday sentences, Hinglish requests), is written next to its count in all text.
FORMAL_FILE = re.compile(r"^wiki|europarl|^setimes|^dogc|^dogv|^gencat|enciclopedia")
FORMAL_CV = {"hi"}
EVERYDAY_TREEBANKS = {"UD_Slovenian-SST"}
# Arabic Common Voice has verses of the Quran among its sentences, written with the short vowels or without: scripture is
# formal text and, like parliament, at most SCRIPTURE_SHARE of the counted lines.
SCRIPTURE_SHARE = 0.25
AR_VOWELS = regex.compile("[\u064b-\u0652\u0670]")
AR_LETTERS = regex.compile(r"\p{Arabic}")
AR_SCRIPTURE = set("الله لله بالله والله ربك ربهم ربنا ربكم كفروا الكافرين للكافرين آمنوا المؤمنين للمؤمنين عذاب عذابا العذاب "
                   "جهنم الآخرة القيامة يؤمنون يعملون تعملون الصالحات المتقين سبحان رسوله الرسول أنزلنا "
                   # the words of verses written without their vowels (the scripture of the everyday files)
                   "كذبوا ظلموا اشتروا أنعمت خسروا يقيمون خالدون خالدين زفير إبليس يبعثون صالحا ظالمة تولوا آياته "
                   "آياتنا يختلفون الإله وسلموا بعدا يومئذ أنزلناه أنزل فصلت للعالمين فرعون لوط أواب الغيب المبين "
                   "بالباطل نذير يرجعون يكسبون صادقين أقسم أرسلنا نفصل الرحيم الحكيم العليم الرحمن أدراك ينظرون "
                   "يشعرون مثقال يستطيعون صدورهم الفلك يتساءلون ويقدر يشاء الجنة "
                   "المشركين الظالمين المفسدين لعنة الأولين".split())
# languages whose Common Voice text is counted only where a line ends like a sentence (Hindi: the rest are news headlines)
SENTENCES_ONLY = {"hi": "।?!."}
# languages whose questions that read like a news headline (headline_question) count for the word pairs but give no sentence
# starter ("जानिए, कौन है ...?", "क्या भाजपा को मिलेगा फायदा?"): the keys at the start of a sentence are for the user's own
# sentences
HEADLINE_QUESTIONS = {"hi"}
# Hindi: a question that ends with one of these words, or a word with one of these endings, ends with its verb (or a question
# word) as a spoken question does; a headline ends with a noun ("... सगाई?", "... कांग्रेस?")
HI_QUESTION_END_WORDS = set("है हैं था थी थे हो हूँ हूं क्या नहीं न ना कहाँ कहां कौन कब कैसे".split())
HI_QUESTION_ENDINGS = ("गा", "गी", "गे", "ता", "ती", "ते", "या", "ये", "यी", "ई", "ए", "एं", "ें", "ीं", "ो", "ाओ", "ूं", "ूँ")
HEADLINE_MARKS = re.compile(r"[:ः,\-–'‘’\"“”A-Za-z]|\.\.\.|^(जानिए|जानें|जाने|आखिर|आख़िर)")


def scripture_line(line, lang):
    """Arabic: a line of scripture (most of its letters carry short vowels, or it has a word of AR_SCRIPTURE)."""
    if lang != "ar":
        return False
    letters = len(AR_LETTERS.findall(line))
    if letters and len(AR_VOWELS.findall(line)) >= 0.3 * letters:
        return True
    return any(w in AR_SCRIPTURE for w in regex.findall(r"\p{L}+", line))


def headline_question(line, lang):
    """A line of a HEADLINE_QUESTIONS language that is a question in the style of a news headline: it has a headline's
    punctuation (a colon, comma, dash, quotes, "..."), Latin letters, starts like one, or its last word is not a verb."""
    if lang not in HEADLINE_QUESTIONS:
        return False
    l = line.strip().rstrip("\"'”’ ")
    if not l.endswith("?"):
        return False
    body = l[:-1].strip()
    if HEADLINE_MARKS.search(body):
        return True
    words = body.split()
    last = words[-1] if words else ""
    return not (last in HI_QUESTION_END_WORDS or last.endswith(HI_QUESTION_ENDINGS))

FIRSTS = 14000
MIN_PAIR = 2
MAX_FOLLOWERS = 10
EXTRA_SHARE = 0.01
MIN_TOTAL = 3
STARTERS = 60
CASE_MIN = 3  # occurrences mid sentence before a word's casing is written
# German: words after these are nouns rather than names (names rarely take an article: "die Stadt", never "die Merkel")
DETERMINERS = {"de": set("der die das den dem des ein eine einen einem einer eines im am zum zur vom beim ins ans "
                         "diese dieser diesem diesen dieses jede jeder jedem jeden jedes kein keine keinen keinem keiner "
                         "mein meine meinen meinem meiner dein deine sein seine seinen seinem seiner ihr ihre ihren ihrem "
                         "ihrer unser unsere unseren unserem unserer euer eure welche welcher welches alle viele "
                         "meines deines seines ihres unseres eures".split())}
# German: nor a number, a numeral or an ordinal ("drei Wochen", "10 Minuten", "im sechsten Lebensjahr"); a number is the gap
# "" it leaves in the sentence (sentences_of). Counted apart (the num of the casing rows): a first name now and then follows
# one ("der zweite Uwe"), so the surname test of build_dicts.py leaves them out
NUMBER_WORDS = {"de": set("zwei drei vier fünf sechs sieben acht neun zehn elf zwölf zwanzig dreißig vierzig fünfzig "
                          "hundert tausend beide beiden mehrere mehreren einige einigen wenige wenigen paar vielen etliche "
                          "etlichen".split())
                | {o + e for o in "erst zweit dritt viert fünft sechst siebt acht neunt zehnt elft zwölft letzt".split()
                   for e in ("e", "en", "er", "em", "es")} | {""}}
MIN_SENTENCES = 2000  # a language with fewer counted sentences gets no table (too little text to say what comes next)
BUCKETS = 20
HELDOUT, TUNE = 0, 1

# Elision heads (as app/src/main/kotlin/.../ime/Elision.kt): the keyboard takes the word after the apostrophe as the context
# and completes the part after it, so "de l'homme" is counted as the pair (de, homme).
ELISION = {
    "fr": {"l", "d", "j", "n", "s", "c", "m", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu"},
    "it": {"l", "un", "dell", "nell", "sull", "all", "dall", "quest", "quell", "c", "v", "m", "t", "s", "d", "anch", "com",
           "dov", "cos", "sant", "bell", "quant", "tutt", "nient", "gl"},
    "ca": {"l", "d", "m", "t", "s", "n"},
}

# as app/src/main/kotlin/.../ime/TextUtil.kt: a word is letters, marks, digits, apostrophes and the middle dot; these end
# a sentence (the keyboard starts again from the sentence starters after them)
SENTENCE_END = ".!?…。।؟"
TOKEN = regex.compile(r"[\p{L}\p{M}\p{Nd}'\u00b7]+|[" + re.escape(SENTENCE_END) + r"\n]")


def norm(sentence):
    """The form a sentence is compared and hashed in: NFC, straight apostrophe, single spaces."""
    return " ".join(unicodedata.normalize("NFC", sentence).replace("’", "'").split())


LOOSE_DROP = regex.compile(r"[^\p{L}\p{M}\p{N}\s]")


def loose(sentence):
    """The form near-duplicates share: NFC, case-folded, without punctuation, single spaces."""
    return " ".join(LOOSE_DROP.sub(" ", unicodedata.normalize("NFC", sentence).casefold()).split())


def bucket(sentence):
    """0..BUCKETS-1 from the SHA-256 of the sentence's loose form: HELDOUT and TUNE are never counted."""
    return int.from_bytes(hashlib.sha256(loose(sentence).encode("utf-8")).digest()[:4], "big") % BUCKETS


SPLIT = regex.compile(r"(?<=[" + re.escape(".!?…。।؟") + r"])\s+")


def held_out_anywhere(line):
    """True if the line or one of its sentences is in the held-out or tuning bucket (neither is counted)."""
    if bucket(line) in (HELDOUT, TUNE):
        return True
    parts = SPLIT.split(line)
    return len(parts) > 1 and any(bucket(p) in (HELDOUT, TUNE) for p in parts if p.strip())


def kept_share(line, share):
    """A stable choice of about [share] of the lines (by a hash other than the bucket's)."""
    h = int.from_bytes(hashlib.sha256(("kept:" + loose(line)).encode("utf-8")).digest()[:4], "big")
    return h < share * 2 ** 32


def lower(word, lang):
    if lang in ("tr", "az"):
        word = word.replace("I", "ı").replace("İ", "i")
    return word.lower()


def is_word(tok):
    return all(c.isalpha() or unicodedata.category(c).startswith("M") or c in "'·" for c in tok) and any(c.isalpha() for c in tok)


# Uzbek writes oʻ and gʻ with a turned comma and a glottal stop with an apostrophe, in a text as any of these marks: all are the
# one apostrophe of the keyboard and of uz.kdic (as fetch_corpus.py counts the words)
UZ_APOSTROPHES = regex.compile("[‘’ʻʼ`´']")
# The Indian scripts: a zero-width joiner or non-joiner inside a word is dropped, after the Malayalam consonant + virama + ZWJ
# of older text is written as the atomic chillu letter, as fetch_corpus.py counts the words of their dictionaries
ZERO_WIDTH = regex.compile("[\u200c\u200d]")
CHILLU = {"ണ": "ൺ", "ന": "ൻ", "ര": "ർ", "ല": "ൽ", "ള": "ൾ", "ക": "ൿ"}
CHILLU_OLD = regex.compile("([ണനരലളക])്\u200d")
INDIC = {"bn", "mr", "ta", "te", "gu", "kn", "ml", "pa"}
# Urdu ends a sentence with its own full stop, which the keyboard does not take for one (TextUtil.SENTENCE_END): no pair is
# counted across it all the same
URDU_FULL_STOP = "\u06d4"


def script_text(text, lang):
    """A (normalised) line as the words of [lang]'s dictionary are written, for counting: only the languages added after
    0.1.30 change (Uzbek apostrophes, the zero-width joiners of the Indian scripts, the Urdu full stop)."""
    if lang == "uz":
        return UZ_APOSTROPHES.sub("'", text)
    if lang in INDIC:
        if "\u200d" in text or "\u200c" in text:
            text = CHILLU_OLD.sub(lambda m: CHILLU[m.group(1)], text)
            text = ZERO_WIDTH.sub("", text)
        return text
    if lang == "ur":
        return text.replace(URDU_FULL_STOP, ".")
    return text


def tokens_of(text, lang):
    """Each sentence of a line as a list of (word lower-cased, word as written, elided): a token that is not a word (a
    number) stays as a gap (""); elided is true for the part after an elision head ("est" of "C'est")."""
    heads = ELISION.get(lang)
    cur = []
    for m in TOKEN.finditer(text.replace("’", "'")):
        t = m.group(0)
        if t in SENTENCE_END or t == "\n":
            if cur:
                yield cur
            cur = []
            continue
        t = t.strip("'")
        elided = False
        if heads and "'" in t:
            head, _, tail = t.partition("'")
            if head.lower() in heads:
                t, elided = tail, True
        ok = t and is_word(t)
        cur.append((lower(t, lang) if ok else "", t if ok else "", elided))
    if cur:
        yield cur


def sentences_of(text, lang):
    """Lower-cased words of each sentence of a line; a token that is not a word (a number) stays as a gap ("")."""
    for s in tokens_of(text, lang):
        yield [w for w, _, _ in s]


def git_checkout(url, commit, paths, cache):
    """A sparse checkout of [paths] of [url] at [commit] in [cache]; reused when already there."""
    name = url.rstrip("/").split("/")[-1]
    d = os.path.join(cache, name + "-" + commit[:12])
    if not os.path.isdir(os.path.join(d, ".git")):
        os.makedirs(d, exist_ok=True)
        run = lambda *a: subprocess.run(["git", "-C", d] + list(a), check=True, stdout=subprocess.DEVNULL)
        run("init", "-q")
        run("remote", "add", "origin", url)
        if paths:
            run("config", "core.sparseCheckout", "true")
            with open(os.path.join(d, ".git", "info", "sparse-checkout"), "w") as f:
                f.write("\n".join(paths) + "\n")
        run("fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", commit)
        run("checkout", "-q", "FETCH_HEAD")
    head = subprocess.run(["git", "-C", d, "rev-parse", "HEAD"], check=True, capture_output=True, text=True).stdout.strip()
    if head != commit:
        raise SystemExit("%s: checked out %s, want %s" % (d, head, commit))
    return d


def excluded_sentences(but=lambda name: False):
    """The sentences of the bench's existing samples (held-out and tuning) in their loose form, never counted; `but` leaves out
    the files whose name it accepts (tools/bench/make_heldout.py leaves out its own samples, so that drawing them again gives
    the same)."""
    out = set()
    for p in glob.glob(os.path.join(REPO, "prediction", "src", "test", "resources", "bench", "*.txt")):
        if but(os.path.basename(p)):
            continue
        with open(p, encoding="utf-8") as f:
            out.update(loose(l) for l in f if l.strip() and not l.startswith("#"))
    return out


def cv_lines(locale, cache, files=False):
    d = git_checkout(CV[0], CV[1], ["server/data/%s/" % locale], cache)
    out = []
    for p in sorted(glob.glob(os.path.join(d, "server", "data", locale, "*.txt"))):
        if CV_SKIP.search(os.path.basename(p)):
            continue
        with open(p, encoding="utf-8") as f:
            lines = [l.strip() for l in f if l.strip()]
        out.append((os.path.basename(p), lines))
    return out if files else [l for _, ls in out for l in ls]


def capped(part, rest, cap):
    """[part] cut (by a stable hash of each line) to at most [cap] of the lines of [part] and [rest] together."""
    if part and rest and len(part) > cap * (len(part) + len(rest)):
        share = cap * len(rest) / ((1 - cap) * len(part))
        part = [l for l in part if kept_share(l, share)]
    return part


def counted_cv_lines(lang, locale, cache):
    """The Common Voice lines a table counts (before the held-out buckets), each with whether it is formal text (FORMAL_FILE,
    FORMAL_CV, scripture_line): parliament files down to PARLIAMENT_SHARE of the lines where there is other text, scripture
    down to SCRIPTURE_SHARE, and for SENTENCES_ONLY languages only the lines that end like a sentence."""
    files = cv_lines(locale, cache, files=True)
    ends = SENTENCES_ONLY.get(lang)
    if ends:
        files = [(n, [l for l in ls if l.rstrip("\"'”’ ")[-1:] in ends]) for n, ls in files]
    parl = [l for n, ls in files if PARLIAMENT.search(n) for l in ls]
    formal_file = FORMAL_FILE_ADDED if lang in LANGS_AFTER_0_1_30 else FORMAL_FILE
    other = [(l, lang in FORMAL_CV or bool(formal_file.search(n))) for n, ls in files if not PARLIAMENT.search(n) for l in ls]
    parl = capped(parl, other, PARLIAMENT_SHARE)
    holy = [l for l, _ in other if scripture_line(l, lang)]
    if holy:
        rest = [(l, f) for l, f in other if not scripture_line(l, lang)]
        other = rest + [(l, True) for l in capped(holy, rest, SCRIPTURE_SHARE)]
    return other + [(l, True) for l in parl]


def ud_lines(tb, cache, splits=("train", "dev", "test")):
    d = git_checkout("https://github.com/UniversalDependencies/" + tb, UD[tb], [], cache)
    out = []
    for p in sorted(glob.glob(os.path.join(d, "*.conllu"))):
        if not any("-ud-%s" % s in os.path.basename(p) for s in splits):
            continue
        with open(p, encoding="utf-8") as f:
            out += [l[len("# text = "):].strip() for l in f if l.startswith("# text = ")]
    return out


def hinglish_top(cache, split):
    """The code-switched (Hinglish) side of Hinglish-TOP: split 'train' (human train + the generated set), 'validation' or 'test'."""
    d = git_checkout(HTOP[0], HTOP[1], [], cache)
    files = {"train": ["Human Annotated Data/train.tsv", "Synthetically Generated Data/train.tsv"],
             "validation": ["Human Annotated Data/validation.tsv"], "test": ["Human Annotated Data/test.tsv"]}[split]
    out = []
    for name in files:
        with open(os.path.join(d, "Dataset", name), encoding="utf-8") as f:
            rows = f.read().split("\n")
        head = rows[0].split("\t")
        col = head.index("cs_query")
        out += [r.split("\t")[col].strip() for r in rows[1:] if r.strip() and len(r.split("\t")) > col]
    return out


def dakshina_lines(lang, directory):
    """The Wikipedia lines of Dakshina for [lang] (DAKSHINA_WIKI): its train and validation text, each file checked against its
    pin, without the sentences of its romanised test split, cut to DAKSHINA_MAX_LINES by a stable hash."""
    import dakshina_pins

    if not directory:
        raise SystemExit("%s counts Dakshina's text: give --dakshina /path/to/dakshina_dataset_v1.0" % lang)

    def read(name):
        with open(os.path.join(directory, name), "rb") as f:
            data = f.read()
        if dakshina_pins.FILES.get(name) != hashlib.sha256(data).hexdigest():
            raise SystemExit("%s is not the pinned file of Dakshina v1.0" % name)
        return data

    test = {loose(l) for l in read("%s/romanized/%s.romanized.rejoined.test.native.txt" % (lang, lang)).decode("utf-8").split("\n")
            if l.strip()}
    out = []
    for split in ("train", "valid"):
        name = "%s/native_script_wikipedia/%s.wiki-filt.%s.text.shuf.txt.gz" % (lang, lang, split)
        out += [l.strip() for l in gzip.decompress(read(name)).decode("utf-8").split("\n") if l.strip()]
    out = [l for l in out if loose(l) not in test]
    if len(out) > DAKSHINA_MAX_LINES:
        out = [l for l in out if kept_share(l, DAKSHINA_MAX_LINES / len(out))]
    return out


_LATIN_OF = None


def serbian_alphabet(line, alphabet):
    """A Serbo-Croatian line in Latin letters ("latin") or Serbian Cyrillic ("cyrillic"), word by word, keeping a capital
    first letter; a word that has no Cyrillic spelling (q, w, x, y) stays as it is."""
    global _LATIN_OF
    from build_dicts import SerbianCyrillic

    if alphabet == "latin":
        if _LATIN_OF is None:
            _LATIN_OF = {c: l for l, c in SerbianCyrillic.LETTERS.items()}
            _LATIN_OF.update({c: l for l, c in SerbianCyrillic.PAIRS.items()})
            _LATIN_OF.update({c.upper(): l[0].upper() + l[1:] for c, l in list(_LATIN_OF.items())})
        return "".join(_LATIN_OF.get(c, c) for c in line)
    conv = SerbianCyrillic(None)

    def word(m):
        w = m.group(0)
        c = conv.cyrillic(w.lower())
        if c is None:
            return w
        return c[0].upper() + c[1:] if w[0].isupper() else c

    return regex.sub(r"\p{Latin}+", word, line)


def source_lines(lang, cache, dakshina=None):
    """The lines counted for [lang], each with whether it is formal text."""
    if lang == "hi-latn":
        return [(l, False) for l in hinglish_top(cache, "train")]
    locale, tbs = LANGS[lang]
    lines = counted_cv_lines(lang, locale, cache) if locale else []
    if lang in SERBIAN_TEXT:
        lines += counted_cv_lines(lang, SERBIAN_CV, cache)
    for tb in tbs:
        lines += [(l, tb not in EVERYDAY_TREEBANKS) for l in ud_lines(tb, cache)]
    if lang in DAKSHINA_WIKI:
        lines += [(l, True) for l in dakshina_lines(lang, dakshina)]
    if lang in SERBIAN_TEXT:
        lines = [(serbian_alphabet(l, SERBIAN_TEXT[lang]), f) for l, f in lines]
    return lines


def dictionary_words(lang):
    """The words of the shipped dictionary with their frequency byte, and its FIRSTS most frequent ones."""
    sys.path.insert(0, HERE)
    import kdic

    with open(os.path.join(REPO, "app", "src", "main", "assets", "dicts", lang + ".kdic"), "rb") as f:
        words = kdic.KdicFile(f.read()).words
    ranked = sorted(words, key=lambda t: (-t[1], t[0]))
    return {w: f for w, f, _ in words}, {w for w, _, _ in ranked[:FIRSTS]}


VISARGA = "\u0903"


def visarga_colon(w, vocab):
    """Hindi: a word ending in a visarga that is the word before it plus a colon typed as a visarga ("दिल्लीः"): the word.
    A real visarga ending ("अतः") stays, as the word without it is rarer."""
    if w.endswith(VISARGA) and len(w) > 1:
        stem = w[:-1]
        if stem in vocab and vocab[stem] >= vocab.get(w, 0):
            return stem
    return w


def count(lang, lines, cache=None):
    skip = excluded_sentences()
    if lang == "hi-latn":  # a generated or training query that is also a test or validation query is not counted
        skip |= {loose(l) for split in ("validation", "test") for l in hinglish_top(cache, split)}
    seen = set()
    unigrams = collections.Counter()
    sents = []
    used = 0
    for item in lines:
        line, formal = (item, False) if isinstance(item, str) else item
        n = norm(line)
        key = loose(n)
        if key in seen or key in skip or any(loose(p) in skip for p in SPLIT.split(n)):
            continue  # duplicates (the same sentence in two files, or with other punctuation or case) count once, and a
            # line with a sentence of the bench's samples in it is not counted
        seen.add(key)
        if lang != "hi-latn" and held_out_anywhere(n):
            continue
        used += 1
        may_start = not headline_question(line, lang)
        for s in tokens_of(script_text(n, lang), lang):
            sents.append((s, may_start, formal))
            unigrams.update(w for w, _, _ in s if w)
    vocab, firsts = dictionary_words(lang)
    pairs = collections.Counter()
    everyday = collections.Counter()  # pairs and starters ("^\tword") in everyday text
    totals = collections.Counter()
    starts = collections.Counter()
    cased = lang != "hi-latn"
    mid = collections.Counter()
    cap = collections.Counter()
    det = collections.Counter()
    num = collections.Counter()
    forms = collections.defaultdict(collections.Counter)
    numbers = NUMBER_WORDS.get(lang, set())
    dets = DETERMINERS.get(lang, set()) | numbers
    for s, may_start, formal in sents:
        if lang == "hi":
            s = [(visarga_colon(w, vocab), t, e) for w, t, e in s]
        words = [w for w, _, _ in s]
        # a sentence that starts with an elided word ("C'est") starts with the elision head, not with "est"
        if may_start and words[0] in vocab and not s[0][2]:
            starts[words[0]] += 1
            if not formal:
                everyday["^\t" + words[0]] += 1
        for a, b in zip(words, words[1:]):
            if a in firsts and b:
                totals[a] += 1
                if b in vocab and a != b:
                    pairs[a + "\t" + b] += 1
                    if not formal:
                        everyday[a + "\t" + b] += 1
        if cased:
            for i in range(1, len(s)):
                w, t, _ = s[i]
                if not w or w not in vocab or t[:1].lower() == t[:1]:
                    if w in vocab:
                        mid[w] += 1
                        if words[i - 1] in dets:
                            det[w] += 1
                            num[w] += words[i - 1] in numbers
                    continue
                mid[w] += 1
                cap[w] += 1
                forms[w][t] += 1
                if words[i - 1] in dets:
                    det[w] += 1
                    num[w] += words[i - 1] in numbers
    casing = {}
    for w, c in cap.items():
        if mid[w] >= CASE_MIN and 2 * c >= mid[w]:
            form = sorted(forms[w].items(), key=lambda t: (-t[1], t[0]))[0][0]
            casing[w] = (form, c, mid[w], det[w], num[w])
    return used, len(sents), unigrams, vocab, pairs, totals, starts, casing, everyday


def table(pairs, totals, starts, n_sentences=0, casing=None, everyday=None):
    everyday = everyday or {}
    by_first = collections.defaultdict(list)
    for k, c in pairs.items():
        if c >= MIN_PAIR:
            a, b = k.split("\t")
            by_first[a].append((b, c))
    rows = []
    for a in sorted(by_first):
        tot = totals[a]
        if tot < MIN_TOTAL:
            continue
        lst = sorted(by_first[a], key=lambda t: (-t[1], t[0]))
        keep = lst[:MAX_FOLLOWERS]
        # and the followers most seen in everyday text, which the build may prefer to formal ones
        daily = sorted((t for t in lst if everyday.get(a + "\t" + t[0], 0)), key=lambda t: (-everyday[a + "\t" + t[0]], -t[1], t[0]))
        keep += [t for t in daily[:MAX_FOLLOWERS] if t not in keep]
        letters = {b[0] for b, _ in keep}
        for b, c in lst[MAX_FOLLOWERS:]:
            if c / tot < EXTRA_SHARE:
                break
            if b[0] not in letters:
                keep.append((b, c))
                letters.add(b[0])
        rows.append("%s\t*\t%d" % (a, tot))
        rows += ["%s\t%s\t%d\t%d" % (a, b, c, everyday.get(a + "\t" + b, 0)) for b, c in sorted(keep, key=lambda t: (-t[1], t[0]))]
    if n_sentences:
        rows.append("^\t*\t%d" % n_sentences)
    for w, c in sorted(starts.items(), key=lambda t: (-t[1], t[0]))[:STARTERS]:
        rows.append("^\t%s\t%d\t%d" % (w, c, everyday.get("^\t" + w, 0)))
    for w in sorted(casing or {}):
        form, c, m, d, n = casing[w]
        rows.append("=\t%s\t%d\t%d\t%d" % (form, c, m, d) + ("\t%d" % n if n else ""))
    return rows


def write_gz(path, rows):
    raw = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as g:
        g.write(("\n".join(rows) + "\n").encode("utf-8"))
    with open(path, "wb") as f:
        f.write(raw.getvalue())


class Table:
    """A read ngrams/<lang>.tsv.gz: pairs {a: [(b, count)]}, totals {a: n}, starts [(w, count)], sentences (the starters'
    denominator), casing {word: (form, cap, mid, det, num)} and everyday {(a, b): count in everyday text} (a = "^": a starter);
    empty if there is none."""

    def __init__(self):
        self.pairs, self.totals, self.starts, self.sentences, self.casing = collections.defaultdict(list), {}, [], 0, {}
        self.everyday = {}

    def __iter__(self):  # pairs, totals, starts = read_table(lang)
        return iter((self.pairs, self.totals, self.starts))


def read_table(lang):
    """ngrams/<lang>.tsv.gz as a Table."""
    path = os.path.join(OUT, lang + ".tsv.gz")
    t = Table()
    if not os.path.exists(path):
        return t
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            a, b = parts[0], parts[1]
            if a == "=":
                t.casing[b.lower() if lang not in ("tr", "az") else lower(b, lang)] = (b, int(parts[2]), int(parts[3]), int(parts[4]),
                                                                          int(parts[5]) if len(parts) > 5 else 0)
            elif a == "^" and b == "*":
                t.sentences = int(parts[2])
            elif a == "^":
                t.starts.append((b, int(parts[2])))
                if len(parts) > 3:
                    t.everyday[("^", b)] = int(parts[3])
            elif b == "*":
                t.totals[a] = int(parts[2])
            else:
                t.pairs[a].append((b, int(parts[2])))
                if len(parts) > 3:
                    t.everyday[(a, b)] = int(parts[3])
    return t


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--cache", default=os.path.join(HERE, ".ngram-sources"), help="where the pinned sources are checked out")
    ap.add_argument("--dakshina", help="an extracted dakshina_dataset_v1.0 directory (the Indian languages added after 0.1.30)")
    args = ap.parse_args()
    os.makedirs(OUT, exist_ok=True)
    for lang in args.langs.split(","):
        used, n_sent, uni, vocab, pairs, totals, starts, casing, everyday = count(
            lang, source_lines(lang, args.cache, args.dakshina), args.cache)
        path = os.path.join(OUT, lang + ".tsv.gz")
        if n_sent < MIN_SENTENCES:
            if os.path.exists(path):
                os.remove(path)
            print("%-7s %d sentences: too few, no table" % (lang, n_sent))
            continue
        rows = table(pairs, totals, starts, n_sent, casing, everyday)
        write_gz(path, rows)
        print("%-7s lines %8d  sentences %8d  tokens %9d  rows %7d  %8d bytes" % (
            lang, used, n_sent, sum(uni.values()), len(rows), os.path.getsize(path)))
        sys.stdout.flush()
    return 0


if __name__ == "__main__":
    sys.exit(main())
