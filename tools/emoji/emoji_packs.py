#!/usr/bin/env python3
"""The "Emoji in your languages" downloads: the emoji that whole phrases and topics suggest while typing, for languages
other than English, downloaded on a tap instead of shipped in the APK (docs/EMOJI.md, "Emoji in your languages").

A pack is one language's lists: suggest_<lang>.txt (single words) and chat_<lang>.txt (chat words, short phrases and topics),
and for Korean also its emoji names (names_ko.txt: the APK has none, the search composes Hangul). The files are the ones
tools/emoji/build_emoji.py writes into app/src/main/assets/emoji/ and tools/test_build_emoji.py checks; app/build.gradle.kts
leaves every file named in the catalog out of the APK, so a phone without the download types exactly as Kaon 0.1.37. The
release emoji-packs-1 carries each file gzip compressed (Python's gzip, level 9, no name and no time stamp: the same bytes on
any machine with the same zlib).

  * the catalog compiled into the app, app/src/main/assets/emojipacks.tsv: for every file its pack, the layouts it serves,
    what it is, its name in the release, the SHA-256 and size of that compressed file (what the phone downloads and checks),
    the SHA-256 and size of the file unpacked, and where it is in this repository. The app downloads only these files, only
    from Kaon's own release, and keeps a file only when its SHA-256 matches.

Usage:
  tools/emoji/emoji_packs.py --write [--release TAG]   # writes the catalog from the files, keeping its release tag (or TAG)
  tools/emoji/emoji_packs.py --check                   # fails unless the catalog matches the files (CI)
  tools/emoji/emoji_packs.py --stage DIR               # the release files, compressed, with the notice and notes (no upload)
  tools/emoji/emoji_packs.py --extras DIR              # only the notice and notes
  tools/emoji/emoji_packs.py --names                   # the release's file names

Nothing here uploads anything: creating the release is the owner's step (tools/emoji/publish_emoji_packs.sh).
"""
import argparse
import gzip
import hashlib
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
CATALOG = os.path.join(ASSETS, "emojipacks.tsv")
TAG_PATTERN = re.compile(r"^emoji-packs-[1-9][0-9]{0,3}$")
FIRST_TAG = "emoji-packs-1"
HEADER = "# pack\tlayouts\tkind\tname\tsha256\tbytes\tunpacked_sha256\tunpacked_bytes\tpath"
LINE = re.compile(
    r"^([a-z]{2}(?:-latn)?)\t([a-z_,]+)\t(emojiwords|emoji)\t([A-Za-z0-9._-]+\.gz)\t([0-9a-f]{64})\t([0-9]+)"
    r"\t([0-9a-f]{64})\t([0-9]+)\tapp/src/main/assets/emoji/((?:suggest|chat|names)_[a-z_]+\.txt)$")

# (pack, layouts, the lists' language, names language or None). The layouts are those of Kaon 0.1.37 that type the language
# (a layout of the user's own made from one of them goes with it); "Hindi (Latin to Devanagari)" writes Devanagari: Hindi's.
PACKS = [
    ("es", ["es_qwerty"], "es", None),
    ("fr", ["fr_azerty"], "fr", None),
    ("de", ["de_qwertz"], "de", None),
    ("it", ["it_qwerty"], "it", None),
    ("pt", ["pt_qwerty"], "pt", None),
    ("nl", ["nl_qwerty"], "nl", None),
    ("hi", ["hi_inscript", "hi_translit_qwerty"], "hi", None),
    ("hi-latn", ["hi_latn_qwerty"], "hi_latn", None),
    ("ru", ["ru_jcuken"], "ru", None),
    ("tr", ["tr_q"], "tr", None),
    ("pl", ["pl_qwerty"], "pl", None),
    ("id", ["id_qwerty"], "id", None),
    ("ko", ["ko_dubeolsik"], "ko", "ko"),
]


def files_of(pack):
    """(kind, path relative to the repository) of every file of a pack, in a fixed order."""
    _, _, lang, names = pack
    out = [("emojiwords", "app/src/main/assets/emoji/suggest_%s.txt" % lang),
           ("emojiwords", "app/src/main/assets/emoji/chat_%s.txt" % lang)]
    if names:
        out.append(("emoji", "app/src/main/assets/emoji/names_%s.txt" % names))
    return out


def compress(data):
    """The release's bytes of a file: gzip, level 9, no file name, time stamp 0 (reproducible)."""
    return gzip.compress(data, compresslevel=9, mtime=0)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def release(text=None):
    """The release tag the catalog names (its `release` line); the first tag for a catalog that has none yet."""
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


def lines(tag=None):
    """The catalog's lines, made from the files on disk, for the release [tag] (the catalog's own when None)."""
    tag = tag or release()
    out = [
        "# Kaon's \"Emoji in your languages\" downloads: phrase and topic emoji for languages other than English, downloaded",
        "# on a tap (docs/EMOJI.md). Written by tools/emoji/emoji_packs.py from the files in app/src/main/assets/emoji/ (left",
        "# out of the APK by app/build.gradle.kts); the compressed files are attached to Kaon's release named on the release",
        "# line. The app downloads a file only from that release and keeps it only if its SHA-256 is the one here. Files that",
        "# change need a new release tag (CI compares the pins with tools/downloads/manifests/<tag>.tsv).",
        "release\t" + tag,
        HEADER,
    ]
    for pack in PACKS:
        code, layouts = pack[0], pack[1]
        for kind, path in files_of(pack):
            with open(os.path.join(ROOT, path), "rb") as f:
                raw = f.read()
            packed = compress(raw)
            name = os.path.basename(path) + ".gz"
            out.append("\t".join([code, ",".join(layouts), kind, name, sha256(packed), str(len(packed)), sha256(raw),
                                  str(len(raw)), path]))
    return out


def parse(text):
    rows = []
    for line in text.splitlines():
        if not line or line.startswith("#") or line.startswith("release\t"):
            continue
        m = LINE.match(line)
        if not m:
            raise ValueError("malformed catalog line: %r" % line)
        rows.append(line.split("\t"))
    return rows


def check():
    with open(CATALOG, encoding="utf-8") as f:
        have = f.read()
    parse(have)
    want = "\n".join(lines()) + "\n"
    if have != want:
        for a, b in zip(have.splitlines(), want.splitlines()):
            if a != b:
                print("catalog:  %s\nexpected: %s" % (a, b), file=sys.stderr)
                break
        print("error: %s does not match the files; run tools/emoji/emoji_packs.py --write" % os.path.relpath(CATALOG, ROOT),
              file=sys.stderr)
        return 1
    print("emoji pack catalog: %d files of %d packs match their pins" % (len(parse(have)), len(PACKS)))
    return 0


def stage(dest):
    """Writes the compressed files, the notice and the release notes into dest; checks every file against the catalog."""
    os.makedirs(dest, exist_ok=True)
    with open(CATALOG, encoding="utf-8") as f:
        rows = parse(f.read())
    total = 0
    for code, layouts, kind, name, sha, size, raw_sha, raw_size, path in rows:
        with open(os.path.join(ROOT, path), "rb") as f:
            raw = f.read()
        if sha256(raw) != raw_sha or len(raw) != int(raw_size):
            raise SystemExit("error: %s is not the file pinned in the catalog (run --write, then rebuild the app)" % path)
        packed = compress(raw)
        if sha256(packed) != sha or len(packed) != int(size):
            raise SystemExit("error: %s compresses to other bytes here than in the catalog (another zlib?)" % path)
        out = os.path.join(dest, name)
        if not (os.path.isfile(out) and open(out, "rb").read() == packed):
            with open(out + ".part", "wb") as f:
                f.write(packed)
            os.replace(out + ".part", out)
        total += len(packed)
    extras(dest, rows)
    print("Ready in %s: %d files, %.1f KB, plus NOTICE-emoji.txt and notes.md." % (dest, len(rows), total / 1024.0))
    return [r[3] for r in rows]


def extras(dest, rows=None):
    """The release's notice and notes, written from this checkout only (the publish job never takes them from the files it
    was handed)."""
    os.makedirs(dest, exist_ok=True)
    if rows is None:
        with open(CATALOG, encoding="utf-8") as f:
            rows = parse(f.read())
    with open(os.path.join(ASSETS, "emoji", "NOTICE.txt"), "rb") as f, open(os.path.join(dest, "NOTICE-emoji.txt"), "wb") as o:
        o.write(f.read())
    with open(os.path.join(dest, "notes.md"), "w", encoding="utf-8") as n:
        n.write("Emoji in your languages, for Kaon: the emoji that words, short phrases and topics suggest while typing in "
                "languages other than English, and Korean's emoji names. Not an app release: the keyboard downloads the files of "
                "one language only when the user asks for them in Settings, Typing, and keeps a file only if its SHA-256 is "
                "the one compiled into the app (app/src/main/assets/emojipacks.tsv).\n\n")
        n.write("The files are built from this repository's sources by tools/emoji/build_emoji.py (word lists written for Kaon, "
                "CC0; CLDR emoji names, Unicode License v3), gzip compressed. Sources and licences: NOTICE-emoji.txt.\n\n")
        n.write("| Pack | File | What | SHA-256 | Bytes |\n| --- | --- | --- | --- | --- |\n")
        for code, layouts, kind, name, sha, size, *_ in rows:
            n.write("| %s | `%s` | %s | `%s` | %s |\n" % (code, name, kind, sha, size))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--write", action="store_true")
    g.add_argument("--check", action="store_true")
    g.add_argument("--stage", metavar="DIR")
    g.add_argument("--extras", metavar="DIR", help="write only the release's notice and notes into DIR")
    g.add_argument("--names", action="store_true", help="print the release's file names, one per line")
    ap.add_argument("--release", metavar="TAG", help="with --write: the release tag to write (default: the catalog's)")
    args = ap.parse_args()
    if args.release and not (args.write and TAG_PATTERN.match(args.release)):
        ap.error("--release goes with --write and must look like emoji-packs-N")
    if args.write:
        text = "\n".join(lines(args.release)) + "\n"
        with open(CATALOG, "w", encoding="utf-8") as f:
            f.write(text)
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
