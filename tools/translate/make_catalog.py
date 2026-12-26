#!/usr/bin/env python3
"""Builds the translation model catalog and stages the files for Kaon's model release (docs/TRANSLATE.md).

The models are Mozilla's Firefox Translations models (MPL-2.0), published in Mozilla's model registry. This script picks one
model per direction from the registry, downloads its three files (model, vocabulary, lexical shortlist; gzip compressed),
checks the model against the uncompressed SHA-256 the registry gives, and writes:

  * the catalog compiled into the app, translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv: per file
    the name it has in Kaon's release, the SHA-256 of that (compressed) file, its size and its size unpacked. The app
    downloads only these files, only from Kaon's own release, and keeps a file only when its SHA-256 matches. Since
    translate-models-2 where each file came from in Mozilla's registry is in tools/translate/sources.tsv, not in the app
    (it is only a record, and its random folder names cost the APK some 4 KB);
  * with --stage DIR: the files themselves in DIR, ready to be attached to the release (tools/translate/publish_models.sh).

Usage:
  tools/translate/make_catalog.py --registry models.json --stage DIR      # pick, download, verify, write the catalog
  tools/translate/make_catalog.py --check                                 # only check the committed catalog's format

Nothing here uploads anything: creating the release and attaching the files is the owner's step.
"""
import argparse
import gzip
import hashlib
import json
import os
import re
import sys
import tempfile
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CATALOG = os.path.join(ROOT, "translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv")
SOURCES = os.path.join(ROOT, "tools/translate/sources.tsv")
REGISTRY_URL = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"

# English with each of these, both ways. Every one is in the registry (December 2026). The first eleven are those of
# translate-models-1 (0.1.31), in their order; then the 25 of translate-models-2 (Mozilla's codes: "zh_hant" is Chinese in
# Traditional characters, "tl" Filipino). Each language costs the APK about 0.33 KB of pins: the other Kaon languages with a
# released model each way (bg ca da eu fi gl is lt lv nb sk sl) are left for a later release (docs/TRANSLATE.md).
LANGUAGES = ["hi", "es", "fr", "de", "pt", "it", "ru", "ar", "bn", "ta", "te",
             "ja", "ko", "zh", "zh_hant", "tr", "nl", "pl", "id", "vi", "uk", "fa", "ur", "mr", "gu", "th",
             "kn", "ml", "ms", "tl", "ro", "hu", "el", "cs", "sv", "he"]
# smaller first: on a phone the smallest released model of a direction wins
ARCHITECTURES = ["tiny", "base-memory", "base"]
# a model has one vocabulary for both sides, or (the newer CJK models) one for the source and one for the target
KINDS = {"model": "model", "vocab": "vocab", "srcVocab": "srcvocab", "trgVocab": "trgvocab", "lexicalShortlist": "lex"}
VOCAB_SETS = ({"model", "vocab", "lex"}, {"model", "srcvocab", "trgvocab", "lex"})
HEADER = "# direction\tarchitecture\tkind\tname\tsha256\tbytes\tunpacked_bytes"
CODE = r"[a-z]{2}(?:_[a-z]{4})?"
LINE = re.compile(r"^(" + CODE + r")-(" + CODE + r")\t([a-z-]+)\t(model|vocab|srcvocab|trgvocab|lex)\t([A-Za-z0-9._-]+\.gz)\t([0-9a-f]{64})\t([0-9]+)\t([0-9]+)$")
MAX_FILE = 64 << 20


def pick(entries):
    """The model of one direction to ship: a released one, the Android build when there is one, else the smallest."""
    released = [e for e in entries if (e.get("releaseStatus") or "").startswith("Release")]
    if not released:
        return None
    android = [e for e in released if "Android" in e["releaseStatus"]]
    pool = android or released
    return sorted(pool, key=lambda e: ARCHITECTURES.index(e["architecture"]) if e["architecture"] in ARCHITECTURES else 99)[0]


def fetch(url, dest):
    req = urllib.request.Request(url, headers={"User-Agent": "kaon-catalog"})
    with urllib.request.urlopen(req, timeout=120) as r, open(dest, "wb") as f:
        n = 0
        while True:
            b = r.read(1 << 16)
            if not b:
                break
            n += len(b)
            if n > MAX_FILE:
                raise SystemExit(f"{url}: larger than {MAX_FILE} bytes")
            f.write(b)


def digest(path, unpack=False):
    h = hashlib.sha256()
    size = 0
    opener = gzip.open if unpack else open
    with opener(path, "rb") as f:
        while True:
            b = f.read(1 << 16)
            if not b:
                break
            size += len(b)
            h.update(b)
    return h.hexdigest(), size


TAG_PATTERN = re.compile(r"^translate-models-[1-9][0-9]{0,3}$")
FIRST_TAG = "translate-models-1"


def release(path=CATALOG):
    """The release tag the catalog names (its `release` line); the first tag for a catalog that has none."""
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            for l in f:
                if l.startswith("release\t"):
                    return l.rstrip("\n").split("\t", 1)[1]
    return FIRST_TAG


def check(path=CATALOG):
    names = set()
    directions = {}
    with open(path, encoding="utf-8") as f:
        lines = [l.rstrip("\n") for l in f if l.strip() and not l.startswith("#")]
    tags = [l.split("\t", 1)[1] for l in lines if l.startswith("release\t")]
    if len(tags) != 1 or not TAG_PATTERN.match(tags[0]):
        raise SystemExit(f"the catalog needs one release line (release<TAB>translate-models-N), has {tags}")
    fallbacks = [l.split("\t") for l in lines if l.startswith("fallback\t")]
    lines = [l for l in lines if not l.startswith("release\t") and not l.startswith("fallback\t")]
    for l in lines:
        m = LINE.match(l)
        if not m:
            raise SystemExit(f"malformed catalog line: {l!r}")
        if m.group(5) in names:
            raise SystemExit(f"file name used twice: {m.group(5)}")
        names.add(m.group(5))
        directions.setdefault(f"{m.group(1)}-{m.group(2)}", set()).add(m.group(4))
    for d, kinds in directions.items():
        if kinds not in VOCAB_SETS:
            raise SystemExit(f"{d}: needs a model, a vocabulary (or a source and a target one) and a shortlist, has {sorted(kinds)}")
    for f in fallbacks:
        if len(f) != 3 or not TAG_PATTERN.match(f[1]) or f[1] == tags[0] or f[2] not in directions:
            raise SystemExit(f"malformed fallback line: {f!r}")
    sources = read_sources()
    for n in names:
        if n not in sources:
            raise SystemExit(f"{n}: not in {os.path.relpath(SOURCES, ROOT)}")
    print(f"{path}: {len(directions)} directions, {len(lines)} files, {len(fallbacks)} directions also in an earlier release")


def read_sources(path=SOURCES):
    """{release file name: its path in Mozilla's registry} (tools/translate/sources.tsv)."""
    out = {}
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            for l in f:
                if l.strip() and not l.startswith("#"):
                    name, src = l.rstrip("\n").split("\t")
                    out[name] = src
    return out


def committed_rows(path=CATALOG):
    """The committed catalog's lines by source path: a model already pinned is kept as it is (it was verified when it was
    written), so that only new models are downloaded."""
    rows = {}
    sources = read_sources()
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            for l in f:
                m = LINE.match(l.rstrip("\n"))
                if m and m.group(5) in sources:
                    rows[sources[m.group(5)]] = l.rstrip("\n")
    return rows


def earlier_manifests(tag):
    """{(name, sha256, bytes): earlier tag} from the committed manifests of the releases before [tag] (the newest that has the
    file): what the `fallback` lines name, so that a file the earlier release carries may come from there while [tag] is not
    published (tools/downloads/downloads.py checks the same)."""
    found = {}
    n = int(tag.rsplit("-", 1)[1])
    for k in range(1, n):
        older = f"translate-models-{k}"
        p = os.path.join(ROOT, "tools", "downloads", "manifests", older + ".tsv")
        if not os.path.isfile(p):
            continue
        with open(p, encoding="utf-8") as f:
            for l in f:
                if l.startswith("#") or not l.strip():
                    continue
                name, sha, size = l.rstrip("\n").split("\t")
                found[(name, sha, int(size))] = older
    return found


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--registry", default=REGISTRY_URL, help="the registry JSON (a URL or a file)")
    ap.add_argument("--stage", help="folder to download the files into (for the release)")
    ap.add_argument("--check", action="store_true", help="only check the committed catalog")
    ap.add_argument("--release", help="the release tag to write (default: the catalog's); new pins need a new tag")
    a = ap.parse_args()
    if a.release and not TAG_PATTERN.match(a.release):
        ap.error("--release must look like translate-models-N")
    if a.check:
        check()
        return
    if not a.stage:
        ap.error("--stage DIR is needed to compute the pins")
    if os.path.isfile(a.registry):
        with open(a.registry, encoding="utf-8") as f:
            reg = json.load(f)
    else:
        with urllib.request.urlopen(a.registry, timeout=60) as r:
            reg = json.load(r)
    base = reg["baseUrl"].rstrip("/")
    os.makedirs(a.stage, exist_ok=True)
    rows = []
    known = committed_rows()
    sources = {}
    for lang in LANGUAGES:
        for direction in (f"en-{lang}", f"{lang}-en"):
            e = pick(reg["models"].get(direction, []))
            if e is None:
                print(f"{direction}: no released model, skipped", file=sys.stderr)
                continue
            for key, kind in KINDS.items():
                spec = e["files"].get(key)
                if spec is None:
                    continue
                if spec["path"] in known:
                    rows.append(known[spec["path"]])
                    sources[known[spec["path"]].split("\t")[3]] = spec["path"]
                    print(f"{direction} {kind}: kept as pinned", file=sys.stderr)
                    continue
                name = os.path.basename(spec["path"])
                dest = os.path.join(a.stage, name)
                if not os.path.isfile(dest):
                    fd, tmp = tempfile.mkstemp(dir=a.stage)
                    os.close(fd)
                    fetch(f"{base}/{spec['path']}", tmp)
                    os.replace(tmp, dest)
                sha, size = digest(dest)
                raw_sha, raw = digest(dest, unpack=True)
                if spec.get("uncompressedHash") and raw_sha != spec["uncompressedHash"]:
                    raise SystemExit(f"{name}: unpacked SHA-256 {raw_sha} is not the registry's {spec['uncompressedHash']}")
                if spec.get("uncompressedSize") and raw != spec["uncompressedSize"]:
                    raise SystemExit(f"{name}: unpacked size {raw} is not the registry's {spec['uncompressedSize']}")
                rows.append(f"{direction}\t{e['architecture']}\t{kind}\t{name}\t{sha}\t{size}\t{raw}")
                sources[name] = spec["path"]
                print(f"{direction} {kind}: {name} {size} bytes ({raw} unpacked)", file=sys.stderr)
    tag = a.release or release()
    os.makedirs(os.path.dirname(CATALOG), exist_ok=True)
    with open(CATALOG, "w", encoding="utf-8") as f:
        f.write("# Kaon's translation models: Mozilla's Firefox Translations models (MPL-2.0), from Mozilla's model registry.\n")
        f.write("# Written by tools/translate/make_catalog.py; the files are attached to Kaon's release named on the release line.\n")
        f.write("# The app downloads a file only from that release and keeps it only if its SHA-256 is the one here. Files that\n")
        f.write("# change need a new release tag (CI compares the pins with tools/downloads/manifests/<tag>.tsv).\n")
        f.write("release\t" + tag + "\n")
        f.write(HEADER + "\n")
        for r in rows:
            f.write(r + "\n")
        # a direction all of whose files an earlier release carries byte for byte: while the release above is not published,
        # the app may fetch them from there (the same pins are checked)
        older = earlier_manifests(tag)
        by_direction = {}
        for r in rows:
            c = r.split("\t")
            by_direction.setdefault(c[0], []).append(older.get((c[3], c[4], int(c[5]))))
        also = [(d, ts[0]) for d, ts in by_direction.items() if ts[0] is not None and all(t == ts[0] for t in ts)]
        if also:
            f.write("# Directions whose files an earlier release carries byte for byte: while the release above is not published,\n")
            f.write("# the app may fetch them from there (the same pins are checked): fallback<TAB>release<TAB>direction\n")
            for d, t in also:
                f.write(f"fallback\t{t}\t{d}\n")
    with open(SOURCES, "w", encoding="utf-8") as f:
        f.write("# Where each file of the translation models' catalog (translate/src/main/resources/.../models.tsv) comes from in\n")
        f.write("# Mozilla's model registry, under " + base + "/: name<TAB>path. Written by tools/translate/make_catalog.py.\n")
        for r in rows:
            n = r.split("\t")[3]
            f.write(f"{n}\t{sources[n]}\n")
    check()


if __name__ == "__main__":
    main()
