#!/usr/bin/env python3
"""Draws the held-out sentence samples of Kaon Bench from Mozilla Common Voice (CC0), reproducibly.

Common Voice's sentence-collector.txt files hold sentences people submitted for voice recording; the project releases
them under CC0 (README of github.com/common-voice/common-voice, "Licensing and content source"). Kaon never used them for
tuning: they were drawn once, after the engine's parameters were fixed, and the bench only reads them.

    python3 -I tools/bench/make_cv_sample.py --lang de --source sentence-collector.txt > prediction/src/test/resources/bench/cv_de.txt

--source is the file as downloaded from
https://raw.githubusercontent.com/common-voice/common-voice/<COMMIT>/server/data/<lang>/sentence-collector.txt
Written for Kaon (CC0).
"""
import argparse
import random
import re
import sys

COMMIT = "607e80594d06b65968af503d15fe60f81b7da2d2"
SEED = 20261207
COUNT = 400

# letters of each language (lower case) that the sample may contain; anything else drops the sentence
LETTERS = {
    "en": "abcdefghijklmnopqrstuvwxyz",
    "de": "abcdefghijklmnopqrstuvwxyzäöüß",
    "fr": "abcdefghijklmnopqrstuvwxyzàâæçéèêëîïôœùûüÿ",
}
PUNCT = " .,!?;:'’-"


def keep(line: str, lang: str) -> bool:
    words = line.split()
    if not 5 <= len(words) <= 15:
        return False
    if not line[0].isupper() or line[-1] not in ".!?":
        return False
    allowed = set(LETTERS[lang]) | set(LETTERS[lang].upper()) | set(PUNCT)
    if any(c not in allowed for c in line):
        return False
    if "--" in line or " -" in line or "- " in line:
        return False
    # no shouted words (all capitals, two letters or more)
    if any(len(w.strip(PUNCT)) > 1 and w.strip(PUNCT).isupper() for w in words):
        return False
    return True


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True, choices=sorted(LETTERS))
    ap.add_argument("--source", required=True)
    args = ap.parse_args()
    with open(args.source, encoding="utf-8") as f:
        lines = sorted({" ".join(l.split()) for l in f if l.strip()})
    pool = [l for l in lines if keep(l, args.lang)]
    sample = sorted(random.Random(SEED).sample(pool, COUNT))
    out = sys.stdout
    out.write(f"# Kaon Bench held-out text ({args.lang}): {COUNT} sentences drawn at random (seed {SEED}) from Mozilla Common Voice,\n")
    out.write(f"# server/data/{args.lang}/sentence-collector.txt at commit {COMMIT} of github.com/common-voice/common-voice.\n")
    out.write("# Licence: CC0 1.0 (public domain dedication), as stated in that repository's README. Drawn by\n")
    out.write(f"# tools/bench/make_cv_sample.py (5 to 15 words, a capital first, ., ! or ? last, only the language's letters and\n")
    out.write(f"# plain punctuation, no digits or quotes): {len(pool)} of the file's {len(lines)} sentences qualified. Never used to tune Kaon.\n")
    for l in sample:
        out.write(l + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
