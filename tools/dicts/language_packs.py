#!/usr/bin/env python3
"""The language packs: the data of the languages added after 0.1.30, downloaded on a tap instead of shipped in the APK
(docs/MULTILANGUAGE.md, "Language packs").

A pack is what one language needs besides its layout: its dictionary (.kdic), its next-word table (.kdp, the word pairs of the
dictionary in a file of their own, from language-packs-2 on), its Latin-letters table and rules when it has a Latin-letters
layout, and its emoji names. The files are the ones the dictionary tools build and CI checks (build_dicts.py
--check, build_translit_indic.py --check, tools/test_build_emoji.py); they stay where those tools write them, in
app/src/main/assets/, and app/build.gradle.kts leaves every file named in the catalog out of the APK. The release
language-packs-1 carries each one gzip compressed (Python's gzip, level 9, no name and no time stamp: the same bytes on any
machine with the same zlib).

  * the catalog compiled into the app, app/src/main/assets/langpacks.tsv: for every file its pack, the layouts it serves,
    what it is, its name in the release, the SHA-256 and size of that compressed file (what the phone downloads and checks),
    the SHA-256 and size of the file unpacked, and where it is in this repository. The app downloads only these files, only
    from Kaon's own release, and keeps a file only when its SHA-256 matches.

Usage:
  tools/dicts/language_packs.py --write [--release TAG]
                                                 # writes the catalog from the files in app/src/main/assets/, keeping its
                                                 # release tag (or setting TAG: a changed file needs a new release, see
                                                 # tools/downloads/downloads.py)
  tools/dicts/language_packs.py --check          # fails unless the catalog matches the files (CI, the dictionaries job)
  tools/dicts/language_packs.py --stage DIR      # the release files, compressed, with the notices and notes (no upload)
  tools/dicts/language_packs.py --extras DIR     # only the notices and notes

Nothing here uploads anything: creating the release is the owner's step (tools/dicts/publish_language_packs.sh).
"""
import argparse
import gzip
import hashlib
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
CATALOG = os.path.join(ASSETS, "langpacks.tsv")
TAG_PATTERN = re.compile(r"^language-packs-[1-9][0-9]{0,3}$")
FIRST_TAG = "language-packs-1"
HEADER = "# pack\tlayouts\tkind\tname\tsha256\tbytes\tunpacked_sha256\tunpacked_bytes\tpath"
LINE = re.compile(
    r"^([a-z]{2}(?:-latn|-hant)?)\t([a-z0-9_,]+)\t(dictionary|nextword|translit|rules|emoji)\t([A-Za-z0-9._-]+\.gz)\t([0-9a-f]{64})\t([0-9]+)"
    r"\t([0-9a-f]{64})\t([0-9]+)\tapp/src/main/assets/(dicts|translit|emoji)/([A-Za-z0-9._-]+)$")

# The layouts of the languages added after 0.1.30 (app/src/main/kotlin/.../ime/AddedLayouts.kt, which a test compares with the
# catalog), grouped by the language the user adds. The order is the catalog's.
INDIC_TRANSLIT = ["bn", "mr", "ta", "te", "gu", "kn", "ml", "pa"]
PACKS = [
    *[(l, [l + "_inscript", l + "_translit_qwerty"], l, l, l) for l in INDIC_TRANSLIT],
    ("ur", ["ur_standard"], "ur", None, "ur"),
    ("vi", ["vi_qwerty"], "vi", None, "vi"),
    # Croatian, Bosnian and Serbian in Latin letters type with one dictionary, Serbo-Croatian (sh); each has its own emoji names
    ("hr", ["hr_qwertz"], "sh", None, "hr"),
    ("bs", ["bs_qwertz"], "sh", None, "bs"),
    ("sr-latn", ["sr_latn_qwertz"], "sh", None, "sr_latn"),
    ("sr", ["sr_cyrillic"], "sr", None, "sr"),
    ("az", ["az_qwerty"], "az", None, "az"),
    ("uz", ["uz_qwerty"], "uz", None, "uz"),
    ("sw", ["sw_qwerty"], "sw", None, "sw"),
    ("eu", ["eu_qwerty"], "eu", None, "eu"),
    ("gl", ["gl_qwerty"], "gl", None, "gl"),
    ("cy", ["cy_qwerty"], "cy", None, "cy"),
    ("ka", ["ka_qwerty"], "ka", None, "ka"),
    ("hy", ["hy_phonetic"], "hy", None, "hy"),
    # Korean, Japanese and Chinese (docs/CJK.md, from language-packs-3): one file each, built by tools/dicts/build_cjk.py. No
    # emoji names (emoji search uses the English ones there). Korean's dictionary holds each word as the keys it is typed with.
    ("ko", ["ko_dubeolsik"], "ko", None, None),
    ("ja", ["ja_romaji", "ja_12key"], "ja.kconv", None, None),
    ("zh", ["zh_pinyin"], "zh.kconv", None, None),
    # Traditional Chinese (from language-packs-4): the Chinese dictionary (the same file as zh's) and OpenCC's table that writes
    # its words in Traditional characters, so the Simplified pack does not carry the table
    ("zh-hant", ["zh_hant_pinyin"], ("zh.kconv", "zh-hant.kconv"), None, None),
]


def files_of(pack):
    """(kind, path relative to the repository) of every file of a pack, in a fixed order."""
    _, _, dictionary, translit, emoji = pack
    # a dictionary named by its language is its .kdic; a file name (ja.kconv) is that file; several (zh-hant) are those files
    if isinstance(dictionary, tuple):
        return [("dictionary", "app/src/main/assets/dicts/%s" % d) for d in dictionary]
    out = [("dictionary", "app/src/main/assets/dicts/%s" % (dictionary if "." in dictionary else dictionary + ".kdic"))]
    # the next-word table, when the dictionary has one (tools/dicts/build_dicts.py writes it for the languages after 0.1.30)
    if os.path.isfile(os.path.join(ROOT, "app/src/main/assets/dicts/%s.kdp" % dictionary)):
        out.append(("nextword", "app/src/main/assets/dicts/%s.kdp" % dictionary))
    if translit:
        out.append(("translit", "app/src/main/assets/translit/%s.tsv" % translit))
        out.append(("rules", "app/src/main/assets/translit/%s.rules" % translit))
    if emoji:
        out.append(("emoji", "app/src/main/assets/emoji/names_%s.txt" % emoji))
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
        "# Kaon's language packs: the data of the languages added after 0.1.30, downloaded on a tap (docs/MULTILANGUAGE.md).",
        "# Written by tools/dicts/language_packs.py from the files in app/src/main/assets/ (left out of the APK by",
        "# app/build.gradle.kts); the compressed files are attached to Kaon's release named on the release line. The app",
        "# downloads a file only from that release and keeps it only if its SHA-256 is the one here. Files that change need a",
        "# new release tag (CI compares the pins with tools/downloads/manifests/<tag>.tsv).",
        "release\t" + tag,
        HEADER,
    ]
    pins = []
    for pack in PACKS:
        code, layouts = pack[0], pack[1]
        for kind, path in files_of(pack):
            with open(os.path.join(ROOT, path), "rb") as f:
                raw = f.read()
            packed = compress(raw)
            name = os.path.basename(path) + ".gz"
            pins.append((name, sha256(packed), len(packed)))
            out.append("\t".join([code, ",".join(layouts), kind, name, sha256(packed), str(len(packed)), sha256(raw),
                                  str(len(raw)), path]))
    out += fallback_lines(tag, pins)
    out += older_lines(tag, [(n, sha) for n, sha, _ in dict.fromkeys(pins)])
    return out


def fallback_lines(tag, pins):
    """The files the app may also fetch from the first release, while its own is not published (docs/UPDATES.md, "Language
    packs from the first release"): every file whose name, SHA-256 and size are exactly those of the first release's manifest
    (tools/downloads/manifests/language-packs-1.tsv, which never changes). The pins stay the ones above; a new file (a next-word
    table) or one that changed never comes from the first release."""
    if tag == FIRST_TAG:
        return []
    manifest = os.path.join(ROOT, "tools", "downloads", "manifests", FIRST_TAG + ".tsv")
    with open(manifest, encoding="utf-8") as f:
        first = {tuple(l.split("\t")[:3]) for l in f.read().splitlines() if l and not l.startswith("#")}
    out = ["# fallback\trelease\tname\tsha256\tbytes: these files are byte for byte the first release's"]
    seen = set()
    for name, sha, size in pins:
        if name not in seen and (name, sha, str(size)) in first:
            seen.add(name)
            out.append("\t".join(["fallback", FIRST_TAG, name, sha, str(size)]))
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
        if not line or line.startswith("#") or line.startswith("release\t") or line.startswith("fallback\t") \
                or line.startswith("older\t"):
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
        print("error: %s does not match the files; run tools/dicts/language_packs.py --write" % os.path.relpath(CATALOG, ROOT),
              file=sys.stderr)
        return 1
    print("language pack catalog: %d files of %d packs match their pins" % (len(parse(have)), len(PACKS)))
    return 0


def stage(dest):
    """Writes the compressed files, the notices and the release notes into dest; checks every file against the catalog."""
    os.makedirs(dest, exist_ok=True)
    with open(CATALOG, encoding="utf-8") as f:
        rows = parse(f.read())
    total = 0
    seen = set()
    for code, layouts, kind, name, sha, size, raw_sha, raw_size, path in rows:
        if name in seen:
            continue  # a file two packs list (Serbo-Croatian's dictionary): once
        seen.add(name)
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
    names = sorted(seen)
    print("Ready in %s: %d files, %.1f MB, plus NOTICE-dictionaries.txt, NOTICE-emoji.txt and notes.md." %
          (dest, len(names), total / 1048576.0))
    return names


def extras(dest, rows=None):
    """The release's notices and notes, written from this checkout only (the publish job never takes them from the files it
    was handed)."""
    os.makedirs(dest, exist_ok=True)
    if rows is None:
        with open(CATALOG, encoding="utf-8") as f:
            rows = parse(f.read())
    for src, name in [("dicts/NOTICE.txt", "NOTICE-dictionaries.txt"), ("emoji/NOTICE.txt", "NOTICE-emoji.txt")]:
        with open(os.path.join(ASSETS, src), "rb") as f, open(os.path.join(dest, name), "wb") as o:
            o.write(f.read())
    with open(os.path.join(dest, "notes.md"), "w", encoding="utf-8") as n:
        n.write("Language packs for Kaon: the dictionaries, next-word tables, Latin-letters tables and emoji names of the languages added after "
                "0.1.30. Not an app release: the keyboard downloads the files of one language only when the user adds it in "
                "Settings, Languages, and keeps a file only if its SHA-256 is the one compiled into the app "
                "(app/src/main/assets/langpacks.tsv).\n\n")
        n.write("The files are built from this repository's sources by tools/dicts/ (dictionaries, tables) and tools/emoji/ "
                "(emoji names), gzip compressed. Their sources and licences: NOTICE-dictionaries.txt and NOTICE-emoji.txt.\n\n")
        n.write("| Pack | File | What | SHA-256 | Bytes |\n| --- | --- | --- | --- | --- |\n")
        for code, layouts, kind, name, sha, size, *_ in rows:
            n.write("| %s | `%s` | %s | `%s` | %s |\n" % (code, name, kind, sha, size))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--write", action="store_true")
    g.add_argument("--check", action="store_true")
    g.add_argument("--stage", metavar="DIR")
    g.add_argument("--extras", metavar="DIR", help="write only the release's notices and notes into DIR")
    g.add_argument("--names", action="store_true", help="print the release's file names, one per line")
    ap.add_argument("--release", metavar="TAG", help="with --write: the release tag to write (default: the catalog's)")
    args = ap.parse_args()
    if args.release and not (args.write and TAG_PATTERN.match(args.release)):
        ap.error("--release goes with --write and must look like language-packs-N")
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
