#!/usr/bin/env python3
"""Draws the held-out (and tuning) sentence samples of the languages that got a next-word table from tools/dicts/fetch_ngrams.py.

    python3 tools/bench/make_heldout.py --cache /path/to/sources            # every language below
    python3 tools/bench/make_heldout.py --langs it,pl --cache /path/to/sources

The sentences come from the same pinned sources as the tables, but only from the buckets the tables never counted
(fetch_ngrams.bucket): bucket HELDOUT for prediction/src/test/resources/bench/cv_<lang>.txt (measuring only) and bucket TUNE
for bench/tune_cv_<lang>.txt (for choosing parameters). Common Voice (CC0) first; where its bucket holds fewer than COUNT
usable sentences, Universal Dependencies sentences of the same bucket fill up (CC BY-SA 4.0 / CC BY 4.0, see the file header).
Hinglish: a sample of the test split (held out) and of the validation split (tuning) of Hinglish-TOP (Apache-2.0), which
the table does not count either. English, German and French keep their existing samples (tools/bench/make_cv_sample.py).

Written for Kaon (CC0).
"""
import argparse
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "dicts"))

import fetch_ngrams as fn  # noqa: E402
import kdic  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "prediction", "src", "test", "resources", "bench")
DICTS = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "dicts")
SEED = 20261208
COUNT = 300
PUNCT = " .,!?;:'-"
UNCASED = {"he", "ar", "hi"}
# languages with a shipped layout and a table (en, de, fr: existing samples; ms, fil: no table)
LANGS = ["hi-latn", "es", "it", "pt", "nl", "sv", "da", "nb", "fi", "pl", "cs", "ru", "uk", "el", "tr", "he", "ar", "hi",
         "ca", "bg", "hu", "ro", "id", "sk", "sl", "lt", "lv", "is"]
# the languages added after 0.1.30, whose tables are in their language packs (fetch_ngrams.LANGS_AFTER_0_1_30): drawn from all
# of their sources (Common Voice first, then the treebanks and Dakshina's Wikipedia text: --dakshina), each line as the table
# counts it (fetch_ngrams.source_lines: Serbo-Croatian in the alphabet of its dictionary, Uzbek apostrophes as the keyboard's)
ADDED = ["bn", "mr", "ta", "te", "gu", "kn", "ml", "pa", "ur", "vi", "sh", "sr", "az", "cy", "eu", "gl", "sw", "uz", "ka", "hy"]
UNCASED |= {"bn", "mr", "ta", "te", "gu", "kn", "ml", "pa", "ur", "ka"}
SENTENCE_PUNCT = {"ar": "؟،", "hi": "।", "ur": "۔؟", "bn": "।", "pa": "।", "mr": "।", "hy": "։"}
# languages whose Common Voice sentences mostly come without a full stop (taken as they are)
NO_FINAL_STOP = {"vi"}


def keep(line, lang, letters):
    words = line.split()
    if not 4 <= len(words) <= 15:
        return False
    end = ".!?" + SENTENCE_PUNCT.get(lang, "")
    if lang != "hi-latn" and lang not in NO_FINAL_STOP and line[-1] not in end:
        return False
    if lang not in UNCASED and lang != "hi-latn" and not line[0].isupper():
        return False
    allowed = letters | {c.upper() for c in letters} | set(PUNCT) | set(SENTENCE_PUNCT.get(lang, ""))
    if lang == "tr":
        allowed |= {"I", "İ"}
    if any(c not in allowed for c in line):
        return False
    if "--" in line or " -" in line or "- " in line:
        return False
    if any(len(w.strip(PUNCT)) > 1 and w.strip(PUNCT).isupper() for w in words):
        return False
    return True


def own_sample(name):
    """A sample this script writes (its sentences are not excluded from drawing it again)."""
    stem = name[:-4]
    for prefix in ("cv_", "tune_cv_", "htop_", "tune_htop_"):
        if stem.startswith(prefix) and stem[len(prefix):] in LANGS + ADDED:
            return True
    return False


def draw(lang, cache, which, dakshina=None):
    letters = set(kdic.KdicFile(open(os.path.join(DICTS, lang + ".kdic"), "rb").read()).alphabet) - {"'"}
    letters |= {"'"} if lang in ("fr", "it", "ca", "uk", "en", "uz") else set()
    rng = random.Random(SEED + (0 if which == "heldout" else 1))
    if lang == "hi-latn":
        lines = fn.hinglish_top(cache, "test" if which == "heldout" else "validation")
        # one query per loose form, and none of the tuning queries is also a test query
        other = {fn.loose(l) for l in fn.hinglish_top(cache, "test")} if which == "tune" else set()
        by_loose = {}
        for l in lines:
            n = fn.norm(l)
            if keep(n, lang, letters) and fn.loose(n) not in other:
                by_loose.setdefault(fn.loose(n), n)
        pool = sorted(set(by_loose.values()))
        return sorted(rng.sample(pool, min(COUNT, len(pool)))), ["Hinglish-TOP " + ("test" if which == "heldout" else "validation")]
    want = fn.HELDOUT if which == "heldout" else fn.TUNE
    skip = fn.excluded_sentences(but=own_sample)
    locale, tbs = fn.LANGS[lang]

    def pool_of(lines):
        by_loose = {}
        for n in sorted(fn.norm(l) for l in lines):
            if fn.loose(n) not in skip and fn.bucket(n) == want and keep(n, lang, letters):
                by_loose.setdefault(fn.loose(n), n)  # near-duplicates (case, punctuation) once
        return sorted(by_loose.values())

    if lang in ADDED:
        return draw_added(lang, cache, want, rng, skip, letters, dakshina)
    pool = pool_of(fn.cv_lines(locale, cache))
    sources = ["Common Voice %s" % locale]
    sample = sorted(rng.sample(pool, min(COUNT, len(pool))))
    if len(sample) < COUNT and tbs:
        have = {fn.loose(x) for x in sample}
        ud = [s for s in pool_of(l for tb in tbs for l in fn.ud_lines(tb, cache)) if fn.loose(s) not in have]
        sample += sorted(rng.sample(ud, min(COUNT - len(sample), len(ud))))
        sources += tbs
    return sample, sources


def draw_added(lang, cache, want, rng, skip, letters, dakshina):
    """draw() for a language of ADDED."""
    locale, tbs = fn.LANGS[lang]
    serbian = fn.SERBIAN_TEXT.get(lang)
    cv = fn.cv_lines(locale, cache) if locale else []
    cv_names = ["Common Voice %s" % locale] if locale else []
    if serbian:
        cv += fn.cv_lines(fn.SERBIAN_CV, cache)
        cv_names.append("Common Voice %s" % fn.SERBIAN_CV)
    rest = [l for tb in tbs for l in fn.ud_lines(tb, cache)]
    rest_names = list(tbs)
    if lang in fn.DAKSHINA_WIKI:
        rest += fn.dakshina_lines(lang, dakshina)
        rest_names.append("Dakshina %s Wikipedia" % lang)

    def pool_of(lines):
        by_loose = {}
        for n in sorted(fn.norm(fn.serbian_alphabet(l, serbian) if serbian else l) for l in lines):
            if fn.loose(n) in skip or fn.bucket(n) != want:
                continue
            t = fn.script_text(n, lang) if lang == "uz" else n
            if keep(t, lang, letters):
                by_loose.setdefault(fn.loose(n), t)
        return sorted(by_loose.values())

    pool = pool_of(cv)
    sample = sorted(rng.sample(pool, min(COUNT, len(pool))))
    sources = cv_names if sample else []
    if len(sample) < COUNT and rest:
        have = {fn.loose(x) for x in sample}
        more = [x for x in pool_of(rest) if fn.loose(x) not in have]
        sample += sorted(rng.sample(more, min(COUNT - len(sample), len(more))))
        sources += rest_names
    return sample, sources


HEADER = {
    "heldout": "# Kaon Bench held-out sample ({lang}): {n} sentences drawn at random (seed {seed}) from {src}, from text the\n"
               "# next-word tables of tools/dicts/fetch_ngrams.py never counted. Drawn by tools/bench/make_heldout.py.\n"
               "# For measuring only.\n",
    "tune": "# Kaon Bench tuning sample ({lang}): {n} sentences drawn at random (seed {seed}) from {src}, from text the\n"
            "# next-word tables of tools/dicts/fetch_ngrams.py never counted (none of it in the held-out sample). Drawn by\n"
            "# tools/bench/make_heldout.py. For choosing parameters.\n",
}
LICENCE = {
    "cv": "# Common Voice: github.com/common-voice/common-voice at commit %s, server/data/<locale>/*.txt, CC0 1.0.\n" % fn.CV[1],
    "ud": "# Universal Dependencies treebanks (the '# text' lines), github.com/UniversalDependencies/<treebank> at the commits in\n"
          "# tools/dicts/fetch_ngrams.py, CC BY-SA 4.0 (UD_Finnish-FTB: CC BY 4.0); credit in tools/dicts/ngrams/README.md.\n",
    "dakshina": "# Dakshina dataset v1.0 (Roark et al., LREC 2020), <lang>/native_script_wikipedia, Wikipedia text, CC BY-SA 4.0.\n",
    "htop": "# Hinglish-TOP (Google Research, 2022), github.com/google-research-datasets/Hinglish-TOP-Dataset at commit %s,\n"
            "# the code-switched query column, Apache License 2.0.\n" % fn.HTOP[1],
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--cache", required=True)
    ap.add_argument("--dakshina", help="an extracted dakshina_dataset_v1.0 directory (the Indian languages of ADDED)")
    args = ap.parse_args()
    for lang in args.langs.split(","):
        for which, prefix in (("heldout", "cv_"), ("tune", "tune_cv_")):
            sample, sources = draw(lang, args.cache, which, args.dakshina)
            name = ("htop_" if which == "heldout" else "tune_htop_") + lang if lang == "hi-latn" else prefix + lang
            with open(os.path.join(OUT, name + ".txt"), "w", encoding="utf-8") as f:
                f.write(HEADER[which].format(lang=lang, n=len(sample), seed=SEED + (0 if which == "heldout" else 1), src=", ".join(sources)))
                if lang == "hi-latn":
                    f.write(LICENCE["htop"])
                else:
                    if any(x.startswith("Common Voice") for x in sources):
                        f.write(LICENCE["cv"])
                    if any(x.startswith("UD_") for x in sources):
                        f.write(LICENCE["ud"])
                    if any(x.startswith("Dakshina") for x in sources):
                        f.write(LICENCE["dakshina"])
                for s in sample:
                    f.write(s + "\n")
            print("%-8s %-7s %3d  %s" % (lang, which, len(sample), ", ".join(sources)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
