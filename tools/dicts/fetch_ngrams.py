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

Held-out text: every sentence gets a bucket from the SHA-256 of its normalised text (`bucket`). Bucket 0 (5 %) is held out
for measuring (tools/dicts/make_heldout.py draws the bench samples from it) and bucket 1 (5 %) is for tuning; neither is
counted. The sentences of the existing bench files (prediction/src/test/resources/bench/) are never counted either.

Output, ngrams/<lang>.tsv.gz, one record per line, tab-separated:
    word <TAB> next word <TAB> count      a pair (words lower-cased as the keyboard does)
    ^ <TAB> word <TAB> count              a sentence starter
    word <TAB> * <TAB> count              how often the word was followed by any word (the denominator of its pairs)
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
}

# Common Voice files that are lists, not sentences
CV_SKIP = re.compile(r"addresses|cities|singleword|toponym|wikidata")

FIRSTS = 14000
MIN_PAIR = 2
MAX_FOLLOWERS = 10
EXTRA_SHARE = 0.01
MIN_TOTAL = 3
STARTERS = 60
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


def bucket(sentence):
    """0..BUCKETS-1 from the SHA-256 of the normalised sentence: HELDOUT and TUNE are never counted."""
    return int.from_bytes(hashlib.sha256(norm(sentence).encode("utf-8")).digest()[:4], "big") % BUCKETS


def lower(word, lang):
    if lang == "tr":
        word = word.replace("I", "ı").replace("İ", "i")
    return word.lower()


def is_word(tok):
    return all(c.isalpha() or unicodedata.category(c).startswith("M") or c in "'·" for c in tok) and any(c.isalpha() for c in tok)


def sentences_of(text, lang):
    """Lower-cased words of each sentence of a line; a token that is not a word (a number) stays as a gap ("")."""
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
        if heads and "'" in t:
            head, _, tail = t.partition("'")
            if head.lower() in heads:
                t = tail
        w = lower(t, lang) if t and is_word(t) else ""
        cur.append(w)
    if cur:
        yield cur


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
    """The sentences of the bench's existing samples (held-out and tuning), never counted; `but` leaves out the files whose
    name it accepts (tools/bench/make_heldout.py leaves out its own samples, so that drawing them again gives the same)."""
    out = set()
    for p in glob.glob(os.path.join(REPO, "prediction", "src", "test", "resources", "bench", "*.txt")):
        if but(os.path.basename(p)):
            continue
        with open(p, encoding="utf-8") as f:
            out.update(norm(l) for l in f if l.strip() and not l.startswith("#"))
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


def source_lines(lang, cache):
    if lang == "hi-latn":
        return hinglish_top(cache, "train")
    locale, tbs = LANGS[lang]
    lines = cv_lines(locale, cache) if locale else []
    for tb in tbs:
        lines += ud_lines(tb, cache)
    return lines


def dictionary_words(lang):
    """The words of the shipped dictionary and its FIRSTS most frequent ones."""
    sys.path.insert(0, HERE)
    import kdic

    with open(os.path.join(REPO, "app", "src", "main", "assets", "dicts", lang + ".kdic"), "rb") as f:
        words = kdic.KdicFile(f.read()).words
    ranked = sorted(words, key=lambda t: (-t[1], t[0]))
    return {w for w, _, _ in words}, {w for w, _, _ in ranked[:FIRSTS]}


def count(lang, lines, cache=None):
    skip = excluded_sentences()
    if lang == "hi-latn":  # a generated or training query that is also a test or validation query is not counted
        skip |= {norm(l) for split in ("validation", "test") for l in hinglish_top(cache, split)}
    seen = set()
    unigrams = collections.Counter()
    sents = []
    used = 0
    for line in lines:
        n = norm(line)
        if n in seen or n in skip:
            continue  # duplicates (the same sentence in two files) count once
        seen.add(n)
        if lang != "hi-latn" and bucket(n) in (HELDOUT, TUNE):
            continue
        used += 1
        for s in sentences_of(n, lang):
            sents.append(s)
            unigrams.update(w for w in s if w)
    vocab, firsts = dictionary_words(lang)
    pairs = collections.Counter()
    totals = collections.Counter()
    starts = collections.Counter()
    for s in sents:
        if s[0] in vocab:
            starts[s[0]] += 1
        for a, b in zip(s, s[1:]):
            if a in firsts and b:
                totals[a] += 1
                if b in vocab and a != b:
                    pairs[a + "\t" + b] += 1
    return used, len(sents), unigrams, vocab, pairs, totals, starts


def table(pairs, totals, starts):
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
        letters = {b[0] for b, _ in keep}
        for b, c in lst[MAX_FOLLOWERS:]:
            if c / tot < EXTRA_SHARE:
                break
            if b[0] not in letters:
                keep.append((b, c))
                letters.add(b[0])
        rows.append("%s\t*\t%d" % (a, tot))
        rows += ["%s\t%s\t%d" % (a, b, c) for b, c in sorted(keep, key=lambda t: (-t[1], t[0]))]
    for w, c in sorted(starts.items(), key=lambda t: (-t[1], t[0]))[:STARTERS]:
        rows.append("^\t%s\t%d" % (w, c))
    return rows


def write_gz(path, rows):
    raw = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as g:
        g.write(("\n".join(rows) + "\n").encode("utf-8"))
    with open(path, "wb") as f:
        f.write(raw.getvalue())


def read_table(lang):
    """ngrams/<lang>.tsv.gz -> (pairs {a: [(b, count)]}, totals {a: n}, starters [(w, count)]); empty if there is none."""
    path = os.path.join(OUT, lang + ".tsv.gz")
    pairs, totals, starts = collections.defaultdict(list), {}, []
    if not os.path.exists(path):
        return pairs, totals, starts
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            a, b, c = line.rstrip("\n").split("\t")
            if a == "^":
                starts.append((b, int(c)))
            elif b == "*":
                totals[a] = int(c)
            else:
                pairs[a].append((b, int(c)))
    return pairs, totals, starts


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--cache", default=os.path.join(HERE, ".ngram-sources"), help="where the pinned sources are checked out")
    args = ap.parse_args()
    os.makedirs(OUT, exist_ok=True)
    for lang in args.langs.split(","):
        used, n_sent, uni, vocab, pairs, totals, starts = count(lang, source_lines(lang, args.cache), args.cache)
        path = os.path.join(OUT, lang + ".tsv.gz")
        if n_sent < MIN_SENTENCES:
            if os.path.exists(path):
                os.remove(path)
            print("%-7s %d sentences: too few, no table" % (lang, n_sent))
            continue
        rows = table(pairs, totals, starts)
        write_gz(path, rows)
        print("%-7s lines %8d  sentences %8d  tokens %9d  rows %7d  %8d bytes" % (
            lang, used, n_sent, sum(uni.values()), len(rows), os.path.getsize(path)))
        sys.stdout.flush()
    return 0


if __name__ == "__main__":
    sys.exit(main())
