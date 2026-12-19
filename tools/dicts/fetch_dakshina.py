#!/usr/bin/env python3
"""Derive Kaon's Hinglish training tables from the Dakshina dataset (Hindi part only).

    python fetch_dakshina.py                       # downloads the dataset tar (2 GB, streamed; stops after the Hindi files)
    python fetch_dakshina.py --dir /path/to/dakshina_dataset_v1.0   # or use an extracted copy

Dakshina (Roark et al., LREC 2020, https://github.com/google-research-datasets/dakshina) is licensed CC BY-SA 4.0.
It is NOT needed to build the app, and not needed to run build_hinglish.py: the two small tables this script writes
are committed in hinglish/ and are what the build reads. Run it only to regenerate them. The input files are checked
against pinned SHA-256 sums, so the output is the same on every run.

Outputs (gzip, mtime 0, so the files are byte-for-byte reproducible):

  hinglish/dakshina_hi_pairs.tsv.gz    native word <TAB> romanisation <TAB> lexicon count <TAB> sentence count
        lexicon count: how many of the annotators wrote this romanisation for this word in the word lexicon
            (hi.translit.sampled.{train,dev,test}.tsv, summed);
        sentence count: how often the aligned token pair occurs in the 10 000 sentences that native speakers
            romanised by hand (hi.romanized.rejoined.aligned.cased_nopunct.tsv), lower-cased; pairs seen once are
            dropped (most of them are alignment slips).
  hinglish/dakshina_hi_bigrams.tsv.gz  native word <TAB> next native word <TAB> count
        adjacent Devanagari word pairs of the Hindi Wikipedia validation text (hi.wiki-filt.valid.text.shuf.txt.gz)
        and of the native side of the romanised sentences; pairs seen fewer than 3 times, and pairs of words
        outside the 14 000 most frequent words of those texts, are dropped.
"""
import argparse
import collections
import gzip
import hashlib
import os
import re
import sys
import tarfile
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "hinglish")
URL = "https://storage.googleapis.com/gresearch/dakshina/dakshina_dataset_v1.0.tar"
PREFIX = "dakshina_dataset_v1.0/hi/"

# input file -> sha256 of its bytes (taken from the dataset tar, v1.0 of 2020-05-27)
FILES = {
    "lexicons/hi.translit.sampled.train.tsv": "4b3f872d3363a91f949dfb640acab6a968ed7d2d65829a22af662c3e99ef7803",
    "lexicons/hi.translit.sampled.dev.tsv": "62019ba0e046ceffd7211a2797daf2d2970da77586ee056dcecaa34c38392bce",
    "lexicons/hi.translit.sampled.test.tsv": "37dccdd2ca18a520267588b472f293ce805a1444a5ca2a99169417da17d9bafd",
    "romanized/hi.romanized.rejoined.aligned.cased_nopunct.tsv": "f35a1eebc6a9cdf6cb22dc262be122b1be541db8e7de340260e6823a05ac5224",
    "romanized/hi.romanized.rejoined.tsv": "b76ed65680986c8f93552a5946c97f02b1c48a2ed9491fa42cea64f094c12894",
    "native_script_wikipedia/hi.wiki-filt.valid.text.shuf.txt.gz": "973a570942a4c904866a41ab7d8e2450da2a91b6517be51f91a19b761957eadd",
}

DEVANAGARI_WORD = re.compile(r"^[ऀ-ॿ]+$")
ROMAN_WORD = re.compile(r"^[a-z]+$")


def read_from_tar():
    """Stream the tar and collect the wanted files; stops as soon as all are found."""
    want = {PREFIX + k: k for k in FILES}
    got = {}
    req = urllib.request.Request(URL, headers={"User-Agent": "kaon-dict-build"})
    with urllib.request.urlopen(req) as resp, tarfile.open(fileobj=resp, mode="r|") as tar:
        for m in tar:
            if m.name in want:
                got[want[m.name]] = tar.extractfile(m).read()
                if len(got) == len(want):
                    break
    return got


def read_from_dir(d):
    got = {}
    for k in FILES:
        with open(os.path.join(d, "hi", k), "rb") as f:
            got[k] = f.read()
    return got


def check(got):
    for k, data in got.items():
        sha = hashlib.sha256(data).hexdigest()
        if sha != FILES[k]:
            sys.exit("input %s has sha256 %s, expected %s" % (k, sha, FILES[k]))


def text(data, gz=False):
    if gz:
        data = gzip.decompress(data)
    return data.decode("utf-8").split("\n")


def build_pairs(got):
    lex = collections.defaultdict(collections.Counter)
    for part in ("train", "dev", "test"):
        for line in text(got["lexicons/hi.translit.sampled.%s.tsv" % part]):
            if not line:
                continue
            native, roman, n = line.split("\t")
            roman = roman.lower()
            if DEVANAGARI_WORD.match(native) and ROMAN_WORD.match(roman):
                lex[native][roman] += int(n)
    sent = collections.defaultdict(collections.Counter)
    for line in text(got["romanized/hi.romanized.rejoined.aligned.cased_nopunct.tsv"]):
        parts = line.split("\t")
        if len(parts) != 2:
            continue
        native, roman = parts[0], parts[1].lower()
        if DEVANAGARI_WORD.match(native) and ROMAN_WORD.match(roman):
            sent[native][roman] += 1
    rows = []
    for native in sorted(set(lex) | set(sent)):
        for roman in sorted(set(lex[native]) | set(sent[native])):
            s = sent[native][roman]
            s = s if s >= 2 else 0  # a pair seen once in the sentences is mostly an alignment slip
            if (lex[native][roman] > 0 or s > 0) and not excluded(roman):
                rows.append((native, roman, lex[native][roman], s))
    return rows


def build_bigrams(got):
    sentences = text(got["native_script_wikipedia/hi.wiki-filt.valid.text.shuf.txt.gz"], gz=True)
    for line in text(got["romanized/hi.romanized.rejoined.tsv"]):
        if "\t" in line:
            sentences.append(line.split("\t")[0])
    uni = collections.Counter()
    seqs = []
    for s in sentences:
        # a clause break ends the pair: danda, comma, quotes and brackets are not words
        for clause in re.split(r"[।॥,;:!?()\[\]\"“”‘’।.]+", s):
            ws = [w for w in clause.split() if DEVANAGARI_WORD.match(w)]
            if len(ws) != len(clause.split()):
                # a digit or Latin word inside: split around it so that no pair spans it
                chunk = []
                for tok in clause.split():
                    if DEVANAGARI_WORD.match(tok):
                        chunk.append(tok)
                    else:
                        if chunk:
                            seqs.append(chunk)
                        chunk = []
                if chunk:
                    seqs.append(chunk)
            elif ws:
                seqs.append(ws)
    for ws in seqs:
        uni.update(ws)
    keep = {w for w, _ in uni.most_common(14000)}
    big = collections.Counter()
    for ws in seqs:
        for a, b in zip(ws, ws[1:]):
            if a in keep and b in keep and a != b:
                big[(a, b)] += 1
    return sorted((a, b, n) for (a, b), n in big.items() if n >= 3)


def write_gz(path, lines):
    raw = ("\n".join(lines) + "\n").encode("utf-8")
    with open(path, "wb") as f:
        with gzip.GzipFile(filename="", mode="wb", fileobj=f, mtime=0, compresslevel=9) as z:
            z.write(raw)


# ---- the other languages of the Latin-letters layouts (after 0.1.30): their romanisations, for build_translit_indic.py ----

# Kaon language -> Unicode script of its words
OTHER = {"bn": "Bengali", "mr": "Devanagari", "ta": "Tamil", "te": "Telugu", "gu": "Gujarati", "kn": "Kannada",
         "ml": "Malayalam", "pa": "Gurmukhi"}
OTHER_OUT = os.path.join(HERE, "translit")
HELDOUT_OUT = os.path.join(HERE, "..", "..", "prediction", "src", "test", "resources", "translit")
HELDOUT_SENTENCES = 300


def other_files(lang):
    return ["%s/lexicons/%s.translit.sampled.%s.tsv" % (lang, lang, part) for part in ("train", "dev", "test")] + [
        "%s/romanized/%s.romanized.rejoined.%s.%s.txt" % (lang, lang, split, side)
        for split in ("dev", "test") for side in ("native", "roman")]


def read_other(lang, directory):
    import dakshina_pins

    want = other_files(lang)
    got = {}
    if directory:
        for k in want:
            with open(os.path.join(directory, k), "rb") as f:
                got[k] = f.read()
    else:
        req = urllib.request.Request(URL, headers={"User-Agent": "kaon-dict-build"})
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
        if dakshina_pins.FILES.get(k) != sha:
            sys.exit("input %s has sha256 %s, expected %s" % (k, sha, dakshina_pins.FILES.get(k)))
    return got


def aligned_words(native_line, roman_line, script):
    """The (native, roman) word pairs of a sentence and its romanisation, when both have the same number of words once
    punctuation and digits are dropped (the romanisations are written word for word); else none."""
    nat = [w for w in re.findall(r"\S+", native_line)]
    rom = [w for w in re.findall(r"\S+", roman_line)]
    letter = regex_script(script)
    nat = ["".join(c for c in w if letter(c)) for w in nat]
    rom = ["".join(c for c in w.lower() if "a" <= c <= "z") for w in rom]
    nat = [w for w in nat if w]
    rom = [w for w in rom if w]
    if len(nat) != len(rom) or not nat:
        return []
    return list(zip(nat, rom))


def regex_script(script):
    import regex
    import unicodedata as ud

    rx = regex.compile(r"[\p{Script=%s}\p{M}]" % script)
    return lambda c: rx.match(c) is not None and ud.category(c) != "Nd"


def build_other(lang, got):
    """(pairs rows, held-out rows): native word, romanisation, lexicon count, count in the dev sentences; and a sample of the
    test sentences (native TAB roman), which build_translit_indic.py never reads."""
    import unicodedata as ud

    from build_dicts import excluded  # the words left out by project policy (build_dicts.EXCLUDED_PREFIXES), in Latin letters too

    script = OTHER[lang]
    letter = regex_script(script)
    lex = collections.defaultdict(collections.Counter)
    for part in ("train", "dev", "test"):
        for line in text(got["%s/lexicons/%s.translit.sampled.%s.tsv" % (lang, lang, part)]):
            if not line:
                continue
            native, roman, n = line.split("\t")
            native = ud.normalize("NFC", native)
            roman = roman.lower()
            if native and all(letter(c) for c in native) and ROMAN_WORD.match(roman):
                lex[native][roman] += int(n)
    sent = collections.defaultdict(collections.Counter)
    nat = text(got["%s/romanized/%s.romanized.rejoined.dev.native.txt" % (lang, lang)])
    rom = text(got["%s/romanized/%s.romanized.rejoined.dev.roman.txt" % (lang, lang)])
    for a, b in zip(nat, rom):
        for n, r in aligned_words(ud.normalize("NFC", a), b, script):
            sent[n][r] += 1
    rows = []
    for native in sorted(set(lex) | set(sent)):
        for roman in sorted(set(lex[native]) | set(sent[native])):
            s = sent[native][roman]
            s = s if s >= 2 else 0
            if (lex[native][roman] > 0 or s > 0) and not excluded(roman):
                rows.append((native, roman, lex[native][roman], s))
    # held out: every k-th test sentence whose words align, at most HELDOUT_SENTENCES
    nat = text(got["%s/romanized/%s.romanized.rejoined.test.native.txt" % (lang, lang)])
    rom = text(got["%s/romanized/%s.romanized.rejoined.test.roman.txt" % (lang, lang)])
    usable = []
    for a, b in zip(nat, rom):
        pairs = aligned_words(ud.normalize("NFC", a), b, script)
        if pairs and not any(excluded(r) for _, r in pairs):
            usable.append((" ".join(n for n, _ in pairs), " ".join(r for _, r in pairs)))
    step = max(1, len(usable) // HELDOUT_SENTENCES)
    held = usable[::step][:HELDOUT_SENTENCES]
    return rows, held


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", help="an extracted dakshina_dataset_v1.0 directory (default: download)")
    ap.add_argument("--langs", default="hi", help="hi (the Hinglish tables), or languages of OTHER (their romanisations)")
    args = ap.parse_args()
    if args.langs != "hi":
        for lang in args.langs.split(","):
            got = read_other(lang, args.dir)
            rows, held = build_other(lang, got)
            os.makedirs(OTHER_OUT, exist_ok=True)
            write_gz(os.path.join(OTHER_OUT, "dakshina_%s_pairs.tsv.gz" % lang), ["%s\t%s\t%d\t%d" % r for r in rows])
            os.makedirs(HELDOUT_OUT, exist_ok=True)
            with open(os.path.join(HELDOUT_OUT, "%s_heldout.tsv" % lang), "w", encoding="utf-8", newline="\n") as f:
                f.write("# %d sentences of the Dakshina %s romanised test split (CC BY-SA 4.0, Roark et al. 2020), native TAB "
                        "Latin, word for word; drawn by tools/dicts/fetch_dakshina.py, never used to build the table\n" % (len(held), lang))
                for a, b in held:
                    f.write(a + "\t" + b + "\n")
            print(lang, "pairs", len(rows), "held-out sentences", len(held))
        return
    got = read_from_dir(args.dir) if args.dir else read_from_tar()
    check(got)
    os.makedirs(OUT, exist_ok=True)
    pairs = build_pairs(got)
    write_gz(os.path.join(OUT, "dakshina_hi_pairs.tsv.gz"), ["%s\t%s\t%d\t%d" % r for r in pairs])
    bigrams = build_bigrams(got)
    write_gz(os.path.join(OUT, "dakshina_hi_bigrams.tsv.gz"), ["%s\t%s\t%d" % r for r in bigrams])
    print("pairs", len(pairs), "bigrams", len(bigrams))


if __name__ == "__main__":
    main()
