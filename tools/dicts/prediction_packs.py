#!/usr/bin/env python3
"""The "Better suggestions" downloads: one next-word model per language, downloaded on a tap instead of shipped in the APK
(docs/PREDICTION_PACKS.md).

The models are built by tools/dicts/build_prediction_packs.py into tools/dicts/predpacks/<lang>.kdlm.gz (committed, gzip
written with no name and time stamp 0); the release prediction-packs-N carries exactly those files. Its own catalog, compiled
into the app, pins them:

  * app/src/main/assets/predictionpacks.tsv: for every model its language, the language again (the column the language packs
    use for layouts), the kind (prediction), its name in the release, the SHA-256 and size of the compressed file (what the
    phone downloads and checks), the SHA-256 and size of the model unpacked, and where it is in this repository. The app
    downloads only these files, only from Kaon's own release, and keeps one only when its SHA-256 matches.

Usage:
  tools/dicts/prediction_packs.py --write [--release TAG]   # writes the catalog from tools/dicts/predpacks/ (keeps its tag,
                                                            # or sets TAG: a changed file needs a new release)
  tools/dicts/prediction_packs.py --check                   # fails unless the catalog matches the files (CI)
  tools/dicts/prediction_packs.py --stage DIR               # the release files, the notice and the notes (no upload)
  tools/dicts/prediction_packs.py --extras DIR              # only the notice and the notes
  tools/dicts/prediction_packs.py --names                   # the release's file names

Only the standard library. Nothing here uploads anything: creating the release is the owner's step
(tools/dicts/publish_prediction_packs.sh, or the Publish downloads workflow).
"""
import argparse
import gzip
import hashlib
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
PACKS = os.path.join(ROOT, "tools", "dicts", "predpacks")
CATALOG = os.path.join(ROOT, "app", "src", "main", "assets", "predictionpacks.tsv")
DICT_NOTICE = os.path.join(ROOT, "app", "src", "main", "assets", "dicts", "NOTICE.txt")
TAG_PATTERN = re.compile(r"^prediction-packs-[1-9][0-9]{0,3}$")
FIRST_TAG = "prediction-packs-1"
HEADER = "# pack\tlayouts\tkind\tname\tsha256\tbytes\tunpacked_sha256\tunpacked_bytes\tpath"
LINE = re.compile(r"^([a-z]{2}(?:-latn)?)\t\1\tprediction\t(\1\.kdlm\.gz)\t([0-9a-f]{64})\t([0-9]+)\t([0-9a-f]{64})\t([0-9]+)"
                  r"\ttools/dicts/predpacks/\2$")
# the languages with a model, in the catalog's order
LANGS = ["en", "de", "fr", "es", "it", "pt", "nl", "pl", "ru", "tr", "uk", "cs", "hu", "ca", "da", "sv", "fi", "lt", "he", "hi-latn"]


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def release(text=None):
    if text is None:
        if not os.path.isfile(CATALOG):
            return FIRST_TAG
        with open(CATALOG, encoding="utf-8") as f:
            text = f.read()
    for line in text.splitlines():
        if line.startswith("release\t"):
            tag = line.split("\t", 1)[1]
            if not TAG_PATTERN.match(tag):
                raise ValueError("bad release tag in the catalog: %r" % tag)
            return tag
    return FIRST_TAG


def langs():
    return [l for l in LANGS if os.path.isfile(os.path.join(PACKS, l + ".kdlm.gz"))]


def lines(tag=None):
    tag = tag or release()
    out = [
        "# Kaon's \"Better suggestions\" downloads: a next-word model per language, downloaded on a tap (docs/PREDICTION_PACKS.md).",
        "# Written by tools/dicts/prediction_packs.py from tools/dicts/predpacks/ (never in the APK); the files are attached to",
        "# Kaon's release named on the release line. The app downloads a file only from that release and keeps it only if its",
        "# SHA-256 is the one here. Files that change need a new release tag (CI compares the pins with",
        "# tools/downloads/manifests/<tag>.tsv).",
        "release\t" + tag,
        HEADER,
    ]
    pins = []
    for lang in langs():
        name = lang + ".kdlm.gz"
        path = "tools/dicts/predpacks/" + name
        with open(os.path.join(ROOT, path), "rb") as f:
            packed = f.read()
        raw = gzip.decompress(packed)
        out.append("\t".join([lang, lang, "prediction", name, sha256(packed), str(len(packed)), sha256(raw), str(len(raw)), path]))
        pins.append((name, sha256(packed)))
    out += older_lines(tag, pins)
    return out


OLDER_HEADER = "# older\trelease\tname\tsha256\tbytes\tunpacked_bytes: an earlier release's version a phone may still have (kept in use)"


def older_lines(tag, pins, text=None):
    """The catalog's `older` lines (docs/UPDATES.md, "Updating keeps what is on the phone"): the earlier releases' versions of
    files whose pin changed, which a phone that has them keeps using (the pinned version is offered as an update, on a tap).
    Kept from the catalog on disk; with a new release tag, a file whose pin differs from the catalog's on disk gets a line for
    the version it replaces (that release's SHA-256 and sizes, from the catalog). A line for a file no longer pinned, or whose
    version is the pinned one again, goes. [pins]: (name, sha256) of this catalog, in its order."""
    if text is None:
        text = ""
        if os.path.isfile(CATALOG):
            with open(CATALOG, encoding="utf-8") as f:
                text = f.read()
    old_tag = release(text) if text else None
    old_pins = {}
    older = []
    for line in text.splitlines():
        f = line.split("\t")
        if f[0] == "older" and len(f) == 6:
            older.append(tuple(f[1:]))
        elif not line.startswith("#") and len(f) == 9:
            old_pins[f[3]] = (f[4], f[5], f[7])
    pinned = dict(pins)
    if old_tag and old_tag != tag:
        for name, sha in pins:
            was = old_pins.get(name)
            if was is not None and was[0] != sha and not any(o[0] == old_tag and o[1] == name for o in older):
                older.append((old_tag, name) + was)
    order = {name: i for i, (name, _) in enumerate(pins)}
    keep = sorted({o for o in older if o[1] in pinned and o[2] != pinned[o[1]]},
                  key=lambda o: (order[o[1]], -int(o[0].rpartition("-")[2])))
    if not keep:
        return []
    return [OLDER_HEADER] + ["\t".join(("older",) + o) for o in keep]


def parse(text):
    rows = []
    for line in text.splitlines():
        if not line or line.startswith("#") or line.startswith("release\t") or line.startswith("older\t"):
            continue
        if not LINE.match(line):
            raise ValueError("malformed catalog line: %r" % line)
        rows.append(line.split("\t"))
    return rows


def check():
    with open(CATALOG, encoding="utf-8") as f:
        have = f.read()
    parse(have)
    want = "\n".join(lines()) + "\n"
    if have != want:
        print("error: %s does not match tools/dicts/predpacks/; run tools/dicts/prediction_packs.py --write" %
              os.path.relpath(CATALOG, ROOT), file=sys.stderr)
        return 1
    print("prediction pack catalog: %d files match their pins" % len(parse(have)))
    return 0


def stage(dest):
    os.makedirs(dest, exist_ok=True)
    with open(CATALOG, encoding="utf-8") as f:
        rows = parse(f.read())
    total = 0
    for lang, _, _, name, sha, size, raw_sha, raw_size, path in rows:
        with open(os.path.join(ROOT, path), "rb") as f:
            packed = f.read()
        if sha256(packed) != sha or len(packed) != int(size):
            raise SystemExit("error: %s is not the file pinned in the catalog (run --write)" % path)
        raw = gzip.decompress(packed)
        if sha256(raw) != raw_sha or len(raw) != int(raw_size):
            raise SystemExit("error: %s unpacks to other bytes than the catalog says" % path)
        out = os.path.join(dest, name)
        with open(out + ".part", "wb") as f:
            f.write(packed)
        os.replace(out + ".part", out)
        total += len(packed)
    extras(dest, rows)
    print("Ready in %s: %d files, %.1f MB, plus NOTICE-prediction.txt and notes.md." % (dest, len(rows), total / 1048576.0))


def extras(dest, rows=None):
    """The release's notice and notes, written from this checkout only."""
    os.makedirs(dest, exist_ok=True)
    if rows is None:
        with open(CATALOG, encoding="utf-8") as f:
            rows = parse(f.read())
    # the models' notice, then the dictionaries' notice in full: their words are the dictionaries' (CC BY-SA 4.0, wordfreq)
    with open(os.path.join(dest, "NOTICE-prediction.txt"), "wb") as o:
        with open(os.path.join(PACKS, "README.md"), "rb") as f:
            o.write(f.read())
        o.write(b"\n\n" + b"-" * 120 + b"\n\nThe dictionaries' notice (app/src/main/assets/dicts/NOTICE.txt):\n\n")
        with open(DICT_NOTICE, "rb") as f:
            o.write(f.read())
    with open(os.path.join(dest, "notes.md"), "w", encoding="utf-8") as n:
        n.write("\"Better suggestions\" for Kaon: a next-word model per language (a smoothed trigram model of word counts). "
                "Not an app release: the keyboard downloads the model of one language only when the user taps Download in "
                "Settings, Typing, and keeps it only if its SHA-256 is the one compiled into the app "
                "(app/src/main/assets/predictionpacks.tsv). Without it Kaon works exactly as before.\n\n")
        n.write("The models are built by tools/dicts/build_prediction_packs.py over the words of Kaon's dictionaries (CC BY-SA "
                "4.0, adapted from wordfreq and its sources) from Mozilla Common Voice sentences (CC0 1.0), Tatoeba sentences "
                "(CC BY 2.0 FR), for Portuguese, Russian, Danish, Swedish, Finnish and Hebrew also Universal Dependencies "
                "treebanks (CC BY-SA 4.0, one CC BY 4.0), and for Hinglish Google Research's Hinglish-TOP (Apache-2.0). "
                "The models are licensed under CC BY-SA 4.0 "
                "(https://creativecommons.org/licenses/by-sa/4.0/). Sources, licences and credit: NOTICE-prediction.txt.\n\n")
        n.write("| Language | File | SHA-256 | Bytes |\n| --- | --- | --- | --- |\n")
        for lang, _, _, name, sha, size, *_ in rows:
            n.write("| %s | `%s` | `%s` | %s |\n" % (lang, name, sha, size))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--write", action="store_true")
    g.add_argument("--check", action="store_true")
    g.add_argument("--stage", metavar="DIR")
    g.add_argument("--extras", metavar="DIR")
    g.add_argument("--names", action="store_true")
    ap.add_argument("--release", metavar="TAG")
    args = ap.parse_args()
    if args.release and not (args.write and TAG_PATTERN.match(args.release)):
        ap.error("--release goes with --write and must look like prediction-packs-N")
    if args.write:
        with open(CATALOG, "w", encoding="utf-8") as f:
            f.write("\n".join(lines(args.release)) + "\n")
        print("wrote %s" % os.path.relpath(CATALOG, ROOT))
        return 0
    if args.check:
        return check()
    if args.names:
        with open(CATALOG, encoding="utf-8") as f:
            for r in parse(f.read()):
                print(r[3])
        return 0
    if args.extras:
        extras(args.extras)
        return 0
    stage(args.stage)
    return 0


if __name__ == "__main__":
    sys.exit(main())
