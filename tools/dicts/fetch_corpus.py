#!/usr/bin/env python3
"""Count the words of openly licensed text for the languages that wordfreq has no word list for, reproducibly.

    python fetch_corpus.py --langs mr,te                      # downloads the Dakshina tar (2 GB, streamed) and Common Voice
    python fetch_corpus.py --dakshina /path/to/dakshina_dataset_v1.0 --cache /path/to/cache

It is NOT needed to build the app or the dictionaries: the counts it writes (corpus/<lang>.tsv.gz) are committed, and
build_dicts.py reads them for the languages whose `source` is "corpus" in its LANGS (instead of wordfreq). Run it only to
regenerate them.

Sources (licences in corpus/README.md and app/src/main/assets/dicts/NOTICE.txt, source 10):

* Dakshina (Roark et al., LREC 2020, https://github.com/google-research-datasets/dakshina, CC BY-SA 4.0): the Wikipedia text of
  each of its South Asian languages, filtered by its authors to sentences in the native script
  (<lang>/native_script_wikipedia/<lang>.wiki-filt.{train,valid}.text.shuf.txt.gz); every file is checked against its SHA-256
  (DAKSHINA), so the output is the same on every run. The sentences of its romanised test split
  (<lang>.romanized.rejoined.test.native.txt) are not counted: they are the held-out text of the Latin-letters layouts
  (prediction/src/test/resources/translit/<lang>_heldout.tsv, IndicTransliterationTest).
* Mozilla Common Voice sentences (server/data/<locale>/*.txt, CC0 1.0), at the commit fetch_ngrams.py uses (fetch_ngrams.CV),
  the same files fetch_ngrams.py reads (lists of addresses, cities and single words left out).

Lines in the held-out and tuning buckets of fetch_ngrams.bucket are never counted, as for the next-word counts.

What is counted: every run of letters of the language's script (with its combining marks) is a word. Case-folded where the
script has case; NFC; a zero-width joiner or non-joiner inside a word is dropped, after the Malayalam consonant + virama + ZWJ
of older text is written as the atomic chillu letter (ന്‍ -> ൻ).

Output, corpus/<lang>.tsv.gz (gzip with mtime 0, byte-for-byte reproducible):

    # comment lines: the sources
    # total <TAB> N          every word counted (the denominator of the frequencies)
    word <TAB> count         most frequent first, then by the word

Only words seen at least MIN_COUNT times, at most KEEP of them. Written for Kaon (CC0).
"""
import argparse
import collections
import gzip
import hashlib
import io
import os
import sys
import tarfile
import unicodedata
import urllib.request

import regex

import dakshina_pins
import fetch_ngrams
from build_dicts import excluded

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "corpus")

DAKSHINA_URL = "https://storage.googleapis.com/gresearch/dakshina/dakshina_dataset_v1.0.tar"
# file of the dataset tar -> sha256 of its bytes (v1.0 of 2020-05-27)
DAKSHINA = dakshina_pins.FILES

# Kaon language -> (script of its words, Dakshina language or None, Common Voice locale or None)
LANGS = {
    "mr": ("Devanagari", "mr", None),
    "te": ("Telugu", "te", None),
    "gu": ("Gujarati", "gu", None),
    "kn": ("Kannada", "kn", None),
    "ml": ("Malayalam", "ml", None),
    "pa": ("Gurmukhi", "pa", None),
    # the languages of Common Voice's sentences alone (CC0): enough text for a first dictionary of 17 000-47 000 words
    "az": ("Latin", None, "az"),
    "cy": ("Latin", None, "cy"),
    "eu": ("Latin", None, "eu"),
    "gl": ("Latin", None, "gl"),
    "sw": ("Latin", None, "sw"),
    "uz": ("Latin", None, "uz"),
    "ka": ("Georgian", None, "ka"),
    "hy": ("Armenian", None, "hy-AM"),
}

# Uzbek writes oʻ and gʻ with a turned comma and a glottal stop with an apostrophe, in a text as any of these marks: all are
# the one apostrophe of the keyboard here, and a word may carry it inside (oʻzbek -> o'zbek, oʻgʻil -> o'g'il)
APOSTROPHE_LANGS = {"uz"}
APOSTROPHES = regex.compile("[‘’ʻʼ`´']")

MIN_COUNT = 3
KEEP = 120000

ZW = regex.compile("[‌‍]")
CHILLU = {"ണ": "ൺ", "ന": "ൻ", "ര": "ർ", "ല": "ൽ", "ള": "ൾ", "ക": "ൿ"}
CHILLU_OLD = regex.compile("([ണനരലളക])്‍")


def normalise(word):
    word = unicodedata.normalize("NFC", word)
    if "‍" in word or "‌" in word:
        word = CHILLU_OLD.sub(lambda m: CHILLU[m.group(1)], word)
        word = ZW.sub("", word)
    return word


def dakshina_files(lang):
    return ["%s/native_script_wikipedia/%s.wiki-filt.train.text.shuf.txt.gz" % (lang, lang),
            "%s/native_script_wikipedia/%s.wiki-filt.valid.text.shuf.txt.gz" % (lang, lang),
            "%s/romanized/%s.romanized.rejoined.test.native.txt" % (lang, lang)]


def read_dakshina(lang, directory):
    """The wanted files of [lang], from an extracted dataset or streamed from the tar."""
    want = dakshina_files(lang)
    got = {}
    if directory:
        for k in want:
            with open(os.path.join(directory, k), "rb") as f:
                got[k] = f.read()
    else:
        req = urllib.request.Request(DAKSHINA_URL, headers={"User-Agent": "kaon-dict-build"})
        prefix = "dakshina_dataset_v1.0/"
        with urllib.request.urlopen(req) as resp, tarfile.open(fileobj=resp, mode="r|") as tar:
            for m in tar:
                k = m.name[len(prefix):]
                if k in want:
                    got[k] = tar.extractfile(m).read()
                    if len(got) == len(want):
                        break
    for k, data in got.items():
        sha = hashlib.sha256(data).hexdigest()
        if DAKSHINA.get(k) != sha:
            sys.exit("%s has sha256 %s, expected %s" % (k, sha, DAKSHINA.get(k)))
    return got


def lines_of(lang, args):
    script, dak, cv = LANGS[lang]
    sources = []
    if dak:
        got = read_dakshina(dak, args.dakshina)
        files = dakshina_files(dak)
        test = {fetch_ngrams.loose(l) for l in got[files[2]].decode("utf-8").split("\n") if l.strip()}
        for k in files[:2]:
            sources.append("Dakshina %s (sha256 %s)" % (k, DAKSHINA[k]))
            for line in gzip.decompress(got[k]).decode("utf-8").split("\n"):
                if line.strip() and fetch_ngrams.loose(line) not in test:
                    yield sources, line
    if cv:
        sources.append("Common Voice server/data/%s at %s" % (cv, fetch_ngrams.CV[1]))
        for line in fetch_ngrams.cv_lines(cv, os.path.join(args.cache, cv)):
            yield sources, line


NOT_LETTER = regex.compile("[^\\p{L}\\p{M}']+")


def count(lang, args):
    script, dak, _ = LANGS[lang]
    word_re = regex.compile(r"[\p{Script=%s}\p{M}‌‍]+" % script)
    if lang in APOSTROPHE_LANGS:
        word_re = regex.compile(r"[\p{Script=%s}\p{M}]+(?:'[\p{Script=%s}\p{M}]+)*" % (script, script))
    cased = script in ("Latin", "Cyrillic", "Greek", "Armenian")
    counts = collections.Counter()
    total = 0
    sources = []
    for sources, line in lines_of(lang, args):
        if fetch_ngrams.bucket(line) in (fetch_ngrams.HELDOUT, fetch_ngrams.TUNE):
            continue
        if lang in APOSTROPHE_LANGS:
            line = APOSTROPHES.sub("'", line)
        for m in word_re.finditer(line):
            raw = m.group(0)
            if not dak and NOT_LETTER.search(raw):
                # the Common Voice languages: a script's punctuation and digits (Armenian ։ ՝ ՞) end a word there
                for part in NOT_LETTER.split(raw):
                    if part and regex.match(r"\p{L}", part):
                        w = part.lower() if cased else part
                        counts[normalise(w)] += 1
                        total += 1
                continue
            if not regex.match(r"\p{L}", raw):
                continue  # a stray mark
            w = normalise(raw)
            if lang == "az":
                w = w.replace("I", "ı").replace("İ", "i")  # the dotless and dotted i of Azerbaijani, as Turkish
            if cased:
                w = w.lower()
            if w:
                counts[w] += 1
                total += 1
    return sources, counts, total


def write(lang, sources, counts, total):
    os.makedirs(OUT, exist_ok=True)
    # the words left out by project policy (build_dicts.excluded) are not written; the total still counts them
    rows = sorted(((w, n) for w, n in counts.items() if n >= MIN_COUNT and not excluded(w)), key=lambda x: (-x[1], x[0]))[:KEEP]
    lines = ["# word counts of %s by tools/dicts/fetch_corpus.py; sources:" % lang]
    lines += ["# " + s for s in sources]
    lines.append("# total\t%d" % total)
    lines += ["%s\t%d" % r for r in rows]
    raw = ("\n".join(lines) + "\n").encode("utf-8")
    path = os.path.join(OUT, lang + ".tsv.gz")
    with open(path, "wb") as f:
        with gzip.GzipFile(filename="", mode="wb", fileobj=f, mtime=0, compresslevel=9) as z:
            z.write(raw)
    return len(rows), os.path.getsize(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--dakshina", help="an extracted dakshina_dataset_v1.0 directory (default: stream the tar)")
    ap.add_argument("--cache", default=os.path.join(HERE, ".corpus-cache"), help="where Common Voice is checked out")
    args = ap.parse_args()
    for lang in args.langs.split(","):
        sources, counts, total = count(lang, args)
        n, size = write(lang, sources, counts, total)
        print("%-3s %d words counted, %d distinct, %d kept, %d bytes" % (lang, total, len(counts), n, size))


if __name__ == "__main__":
    main()
