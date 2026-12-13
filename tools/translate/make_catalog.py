#!/usr/bin/env python3
"""Builds the translation model catalog and stages the files for Kaon's model release (docs/TRANSLATE.md).

The models are Mozilla's Firefox Translations models (MPL-2.0), published in Mozilla's model registry. This script picks one
model per direction from the registry, downloads its three files (model, vocabulary, lexical shortlist; gzip compressed),
checks the model against the uncompressed SHA-256 the registry gives, and writes:

  * the catalog compiled into the app, translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv: per file
    the name it has in Kaon's release, the SHA-256 of that (compressed) file, its size, its size unpacked and where it came
    from. The app downloads only these files, only from Kaon's own release, and keeps a file only when its SHA-256 matches;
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
REGISTRY_URL = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"

# English with each of these, both ways. Every one is in the registry (December 2026).
LANGUAGES = ["hi", "es", "fr", "de", "pt", "it", "ru", "ar", "bn", "ta", "te"]
# smaller first: on a phone the smallest released model of a direction wins
ARCHITECTURES = ["tiny", "base-memory", "base"]
KINDS = {"model": "model", "vocab": "vocab", "lexicalShortlist": "lex"}
HEADER = "# direction\tarchitecture\tkind\tname\tsha256\tbytes\tunpacked_bytes\tsource"
LINE = re.compile(r"^([a-z]{2})-([a-z]{2})\t([a-z-]+)\t(model|vocab|lex)\t([A-Za-z0-9._-]+\.gz)\t([0-9a-f]{64})\t([0-9]+)\t([0-9]+)\t(\S+)$")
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
    lines = [l for l in lines if not l.startswith("release\t")]
    for l in lines:
        m = LINE.match(l)
        if not m:
            raise SystemExit(f"malformed catalog line: {l!r}")
        if m.group(5) in names:
            raise SystemExit(f"file name used twice: {m.group(5)}")
        names.add(m.group(5))
        directions.setdefault(f"{m.group(1)}-{m.group(2)}", set()).add(m.group(4))
    for d, kinds in directions.items():
        if kinds != {"model", "vocab", "lex"}:
            raise SystemExit(f"{d}: needs a model, a vocabulary and a shortlist, has {sorted(kinds)}")
    print(f"{path}: {len(directions)} directions, {len(lines)} files")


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
    for lang in LANGUAGES:
        for direction in (f"en-{lang}", f"{lang}-en"):
            e = pick(reg["models"].get(direction, []))
            if e is None:
                print(f"{direction}: no released model, skipped", file=sys.stderr)
                continue
            for key, kind in KINDS.items():
                spec = e["files"][key]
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
                rows.append(f"{direction}\t{e['architecture']}\t{kind}\t{name}\t{sha}\t{size}\t{raw}\t{spec['path']}")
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
    check()


if __name__ == "__main__":
    main()
