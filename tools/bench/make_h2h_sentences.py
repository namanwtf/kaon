#!/usr/bin/env python3
"""Picks the English sentences of the head-to-head keyboard bench (.github/workflows/bench-keyboards.yml) from Kaon Bench's
held-out text, so every keyboard types the same words: lower case, letters and single spaces only (the keys every
keyboard has on its first page), 4 to 10 words, sentence punctuation removed, no apostrophes or hyphens. 120 from Kaon's
own replay text and 120 from the Common Voice sample (both CC0, never used for tuning), drawn and mixed with a fixed seed.
The harness gives every part of the bench its own sentences (HeadToHeadBench.PARTS), so no part types text a keyboard
has already seen in an earlier part.

    python3 -I tools/bench/make_h2h_sentences.py > app/src/androidTest/assets/bench/h2h_sentences_en.txt
Written for Kaon (CC0).
"""
import random
import re
import sys

ROOT = "prediction/src/test/resources/"
SEED = 20261207


def pick(files, count, rnd):
    pool = []
    for f in files:
        for line in open(ROOT + f, encoding="utf-8"):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            s = re.sub(r"[.,!?;:]", "", line).lower()
            s = " ".join(s.split())
            if re.fullmatch(r"[a-z ]+", s) and 4 <= len(s.split()) <= 10:
                pool.append(s)
    pool = sorted(set(pool))
    return rnd.sample(pool, count)


def main() -> int:
    rnd = random.Random(SEED)
    kaon = pick(["replay_chat_en.txt", "replay_prose_en.txt", "replay_lower_en.txt"], 120, rnd)
    cv = pick(["bench/cv_en.txt"], 120, rnd)
    both = kaon + cv
    rnd.shuffle(both)
    out = sys.stdout
    out.write("# Head-to-head keyboard bench, English: 120 sentences of Kaon's held-out replay text and 120 of the Common Voice\n")
    out.write("# sample (CC0; see docs/BENCHMARK.md, Text), lower case, letters and spaces only. Made by\n")
    out.write("# tools/bench/make_h2h_sentences.py (seed %d). Never used to tune any keyboard.\n" % SEED)
    for s in both:
        out.write(s + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
