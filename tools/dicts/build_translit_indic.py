#!/usr/bin/env python3
"""Build the tables of the "Latin letters -> native script" layouts of the Indian languages other than Hindi (Hindi's table is
build_translit.py's): Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam, Punjabi (LANGS).

    python build_translit_indic.py                  # writes ../../app/src/main/assets/translit/<lang>.tsv for every language
    python build_translit_indic.py --langs bn,ta
    python build_translit_indic.py --check          # exit 1 if a committed table is not what the sources give

Needs only the standard library (and kdic.py). Inputs (licences in README.md and app/src/main/assets/dicts/NOTICE.txt):

* the words and frequencies of the shipped <lang>.kdic (wordfreq 3.1.1 or Dakshina's Wikipedia text, CC BY-SA 4.0); offensive
  words (flagged in the dictionary, or on offensive/<lang>.extra.txt) are left out;
* how native speakers wrote each word in Latin letters: translit/dakshina_<lang>_pairs.tsv.gz (fetch_dakshina.py --langs:
  the Dakshina word lexicons and the word-for-word romanised sentences of its dev split, CC BY-SA 4.0). The sentences of its
  test split are held out (prediction/src/test/resources/translit/<lang>_heldout.tsv) and never read here.

For each word of the dictionary that native speakers romanised, its spellings that make up at least MIN_SHARE of what they
wrote (at most MAX_SPELLINGS), each with the word's frequency times that share; for each spelling, its MAX_WORDS best words.
A word nobody romanised is not in the table: the keyboard's rules write it (prediction/.../translit/IndicRules.kt).

Format: as build_translit.py's (latin TAB word SPACE frequency [TAB ...], best first, sorted by the latin), read by
prediction/.../translit/TranslitTable.kt. Written for Kaon (CC0).
"""
import argparse
import collections
import gzip
import math
import os
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import kdic  # noqa: E402
from build_dicts import excluded  # noqa: E402  (the words left out by project policy, here as Latin spellings)

DICTS = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "dicts")
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "translit")

# Kaon language -> (English name, Unicode block of its script)
LANGS = {
    "bn": ("Bengali", 0x980),
    "mr": ("Marathi", 0x900),
    "ta": ("Tamil", 0xB80),
    "te": ("Telugu", 0xC00),
    "gu": ("Gujarati", 0xA80),
    "kn": ("Kannada", 0xC80),
    "ml": ("Malayalam", 0xD00),
    "pa": ("Punjabi", 0xA00),
}

MAX_SPELLINGS = 4
MIN_SHARE = 0.08
MAX_WORDS = 4
MIN_FREQ = 40          # a (spelling, word) below this (zipf 1.25) is dropped, as for Hindi
MAX_LEN = 20
SENTENCE_WEIGHT = 2    # a spelling seen in the romanised sentences counts this many times per sighting (they are chat-like)


def evidence(lang):
    """{native word: Counter(spelling: count)} from the Dakshina pairs."""
    ev = collections.defaultdict(collections.Counter)
    with gzip.open(os.path.join(HERE, "translit", "dakshina_%s_pairs.tsv.gz" % lang), "rt", encoding="utf-8") as f:
        for line in f:
            native, roman, lex, sent = line.rstrip("\n").split("\t")
            n = int(lex) + SENTENCE_WEIGHT * int(sent)
            if n > 0:
                ev[native][roman] += n
    return ev


def offensive(lang):
    path = os.path.join(HERE, "offensive", lang + ".extra.txt")
    if not os.path.exists(path):
        return set()
    with open(path, encoding="utf-8") as f:
        return {unicodedata.normalize("NFC", l.strip()) for l in f if l.strip() and not l.startswith("#")}


def build(lang, dicts=DICTS):
    _, block = LANGS[lang]
    reader = kdic.KdicFile(open(os.path.join(dicts, lang + ".kdic"), "rb").read())
    off = offensive(lang)
    words = {w: f for w, f, fl in reader.words
             if not fl & kdic.FLAG_OFFENSIVE and w not in off and all(block <= ord(c) < block + 0x80 for c in w)}
    ev = evidence(lang)
    mass = collections.defaultdict(lambda: collections.defaultdict(float))
    for w in sorted(words):
        spell = ev.get(w)
        if not spell:
            continue
        total = sum(spell.values())
        ranked = sorted(((s, c / total) for s, c in spell.items() if 0 < len(s) <= MAX_LEN and not excluded(s)), key=lambda kv: (-kv[1], kv[0]))
        kept = [(s, v) for s, v in ranked[:MAX_SPELLINGS] if v >= MIN_SHARE or s == ranked[0][0]]
        t = sum(v for _, v in kept)
        f = 10 ** (words[w] / 32.0)
        for s, v in kept:
            mass[s][w] += f * v / t
    lines = []
    for s in sorted(mass, key=lambda x: x.encode("ascii")):
        ranked = sorted(mass[s].items(), key=lambda kv: (-kv[1], kv[0]))
        kept = []
        for d, m in ranked[:MAX_WORDS]:
            freq = max(1, min(255, int(round(32 * math.log10(m)))))
            if freq >= MIN_FREQ:
                kept.append((d, freq))
        if kept:
            lines.append(s + "\t" + "\t".join("%s %d" % (d, f) for d, f in kept))
    return lines


def render(lang, lines):
    name = LANGS[lang][0]
    return ("# %s typed in Latin letters, written in its own script: the table of the layout %s_translit_qwerty. Built by\n"
            "# tools/dicts/build_translit_indic.py from the words of %s.kdic and the spellings native speakers wrote for them in the\n"
            "# Dakshina dataset (Roark et al. 2020, CC BY-SA 4.0). Licensed CC BY-SA 4.0, see dicts/NOTICE.txt. Format: latin TAB\n"
            "# word SPACE frequency (32 x zipf) [TAB ...], best first, sorted by the latin.\n" % (name, lang, lang)) + \
        "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--out", default=OUT)
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args()
    bad = 0
    for lang in args.langs.split(","):
        text = render(lang, build(lang))
        path = os.path.join(args.out, lang + ".tsv")
        if args.check:
            same = os.path.exists(path) and open(path, encoding="utf-8").read() == text
            print("%s: translit table %s" % (lang, "up to date" if same else "differs from a fresh build"))
            bad += 0 if same else 1
            continue
        os.makedirs(args.out, exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        print("%s: %d spellings, %d bytes" % (lang, text.count("\n") - 4, len(text.encode("utf-8"))))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
