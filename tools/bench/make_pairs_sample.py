#!/usr/bin/env python3
"""Builds the German and French text for measuring "Also das/dass, a/à and the like" (the pairs by the sentence, ContextPairs).

Two sources, both split once into a tune half (read while choosing the word lists) and a test half (only reported):

  * Mozilla Common Voice sentence-collector.txt (CC0 1.0), the same file and commit as tools/bench/make_cv_sample.py; a
    sentence goes to the tune half if the first byte of its SHA-256 is even, else to the test half;
  * Universal Dependencies treebanks of release 2.19 (tag r2.19; CC BY-SA 4.0; the "# text" lines): the train files to
    the tune half, every dev, test and PUD file to the test half (German GSD, PUD; French GSD, ParisStories, Rhapsodie,
    PUD, Sequoia test).

    python3 -I tools/bench/make_pairs_sample.py --lang fr --out /tmp/pairs        # downloads, writes fr_tune.txt, fr_test.txt
    python3 -I tools/bench/make_pairs_sample.py --lang fr --out /tmp/pairs --sample prediction/src/test/resources/bench/pairs_fr.txt

With --sample it also writes the repository's sample: Common Voice sentences only (CC0), 800 of each half drawn with a fixed
seed among those with a word of a pair right after another word. ContextPairsDeFrBench reads the sample, and the full
halves when KAON_PAIRS_CORPUS_DIR names the --out directory. Text is NFC; nothing else is changed.
Written for Kaon (CC0).
"""
import argparse
import hashlib
import os
import random
import re
import sys
import unicodedata
import urllib.request

CV_COMMIT = "607e80594d06b65968af503d15fe60f81b7da2d2"
CV_URL = "https://raw.githubusercontent.com/common-voice/common-voice/{c}/server/data/{l}/sentence-collector.txt"
UD_TAG = "r2.19"  # the Universal Dependencies release, the same tag in every treebank
UD_URL = "https://raw.githubusercontent.com/UniversalDependencies/{tb}/{t}/{f}"
UD = {
    "de": [("UD_German-GSD", "de_gsd-ud-{s}.conllu", ["train", "dev", "test"]), ("UD_German-PUD", "de_pud-ud-{s}.conllu", ["test"])],
    "fr": [
        ("UD_French-GSD", "fr_gsd-ud-{s}.conllu", ["train", "dev", "test"]),
        ("UD_French-ParisStories", "fr_parisstories-ud-{s}.conllu", ["train", "dev", "test"]),
        ("UD_French-Rhapsodie", "fr_rhapsodie-ud-{s}.conllu", ["train", "dev", "test"]),
        ("UD_French-PUD", "fr_pud-ud-{s}.conllu", ["test"]),
        ("UD_French-Sequoia", "fr_sequoia-ud-{s}.conllu", ["test"]),
    ],
}
PAIR_WORDS = {
    "de": {"das", "dass", "den", "denn", "wen", "wenn", "seid", "seit", "wieder", "wider"},
    "fr": {"a", "à", "son", "sont", "on", "ont", "et", "est", "ce", "se", "la", "là", "quelle", "qu'elle", "peu", "peut",
           "ma", "m'a", "ta", "t'a"},
}
SEED = 20261219
SAMPLE = 800
TOKEN = re.compile(r"[^\W\d_][\w'’]*[^\W\d_]|[^\W\d_]")


def fetch(url: str) -> str:
    with urllib.request.urlopen(url) as r:
        return r.read().decode("utf-8")


def has_pair_after_word(line: str, lang: str) -> bool:
    last = -1
    for m in TOKEN.finditer(line):
        if last >= 0 and m.start() > last and line[last:m.start()].strip(" ") == "":
            if m.group().replace("’", "'").lower() in PAIR_WORDS[lang]:
                return True
        last = m.end()
    return False


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True, choices=sorted(UD))
    ap.add_argument("--out", required=True)
    ap.add_argument("--sample")
    a = ap.parse_args()
    nfc = lambda s: unicodedata.normalize("NFC", s.strip())
    cv = [nfc(l) for l in fetch(CV_URL.format(c=CV_COMMIT, l=a.lang)).splitlines() if l.strip()]
    tune = [l for l in cv if hashlib.sha256(l.encode()).digest()[0] % 2 == 0]
    test = [l for l in cv if hashlib.sha256(l.encode()).digest()[0] % 2 == 1]
    cv_tune, cv_test = list(tune), list(test)
    for tb, pattern, splits in UD[a.lang]:
        for s in splits:
            text = fetch(UD_URL.format(tb=tb, t=UD_TAG, f=pattern.format(s=s)))
            lines = [nfc(l[len("# text = "):]) for l in text.splitlines() if l.startswith("# text = ")]
            (tune if s == "train" else test).extend(lines)
    os.makedirs(a.out, exist_ok=True)
    for name, lines in (("tune", tune), ("test", test)):
        with open(os.path.join(a.out, f"{a.lang}_{name}.txt"), "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    print(f"{a.lang}: tune {len(tune)}, test {len(test)}", file=sys.stderr)
    if a.sample:
        rnd = random.Random(SEED)
        out = [
            f"# Kaon Bench text for the {a.lang} pairs by the sentence (ContextPairsDeFrBench): {SAMPLE} sentences of each half of",
            f"# Mozilla Common Voice server/data/{a.lang}/sentence-collector.txt at commit {CV_COMMIT} (CC0 1.0), drawn by",
            "# tools/bench/make_pairs_sample.py among those with a word of a pair right after another word. [tune] was read while",
            "# choosing the word lists, [test] only reported.",
        ]
        for name, pool in (("tune", cv_tune), ("test", cv_test)):
            cand = sorted({l for l in pool if has_pair_after_word(l, a.lang)})
            out.append(f"[{name}]")
            out.extend(rnd.sample(cand, min(SAMPLE, len(cand))))
        with open(a.sample, "w", encoding="utf-8") as f:
            f.write("\n".join(out) + "\n")


if __name__ == "__main__":
    main()
