#!/usr/bin/env python3
"""Kaon's sticker pack (docs/STICKERS.md): Microsoft's Fluent Emoji in 3D (MIT), as small WebP pictures in one archive.

The pack is an optional download (release stickers-N, tools/downloads/downloads.py kind `stickers`): never in the APK. Its
pictures are listed in tools/stickers/fluent_3d.tsv (emoji, path in github.com/microsoft/fluentui-emoji at the pinned commit,
SHA-256 of the source PNG). Each 256 x 256 PNG becomes a lossy WebP (quality 80, alpha kept) named by its place in the list,
and the archive (`kaon-stickers-fluent-3d-<N>.zip`, uncompressed entries, fixed dates and order) holds:

  stickers.txt   `kaon-stickers 1`, comment lines (`# `), then `<file><TAB><emoji>` in the order of Kaon's emoji list
  NOTICE.txt     the source, the licence (MIT) and Microsoft's copyright notice
  0001.webp ...  the stickers

The built archive is committed (tools/stickers/), and the app's catalog (app/src/main/assets/stickers.tsv) pins it, so
publishing it needs neither the network nor Pillow. Building it again gives the same bytes with the same Pillow (and so the
same libwebp) as recorded in the catalog; `--check` rebuilds and compares.

Usage:
  build_stickers.py --cache DIR --write [--release stickers-N]   fetch (or reuse) the PNGs, build the archive, write the catalog
  build_stickers.py --cache DIR --check                          rebuild and compare with the committed archive and its pin
  build_stickers.py --verify                                     the committed archive is the catalog's pin and reads back
  build_stickers.py --names                                      the files the release carries besides its notes and notice
  build_stickers.py --stage DIR                                  copy the archive into DIR and write the notes and the notice
  build_stickers.py --extras DIR                                 only the release notes and the notice, into DIR
Pillow is needed for --write and --check only; everything else is the standard library.
"""
import argparse
import hashlib
import io
import os
import shutil
import sys
import urllib.parse
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
HERE = os.path.join(ROOT, "tools", "stickers")
SOURCES = os.path.join(HERE, "fluent_3d.tsv")
LICENCE = os.path.join(HERE, "LICENSE-fluent-emoji.txt")
CATALOG = os.path.join(ROOT, "app", "src", "main", "assets", "stickers.tsv")
EMOJI = os.path.join(ROOT, "app", "src", "main", "assets", "emoji", "emoji.txt")
PACK = "fluent-3d"
QUALITY = 80
SIDE = 256
DATE = (1980, 1, 1, 0, 0, 0)
RAW = "https://raw.githubusercontent.com/microsoft/fluentui-emoji/{commit}/{path}"


def fail(msg):
    print("error: " + msg, file=sys.stderr)
    sys.exit(1)


def sources():
    """(commit, [(emoji, path, sha256)]) of fluent_3d.tsv."""
    commit, rows = None, []
    with open(SOURCES, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line or line.startswith("# "):
                continue
            cols = line.split("\t")
            if cols[0] == "commit":
                commit = cols[1]
                continue
            if len(cols) != 3:
                fail(f"bad line in {SOURCES}: {line!r}")
            rows.append(tuple(cols))
    if not commit or not rows:
        fail(f"{SOURCES} names no commit or no stickers")
    known = set()
    with open(EMOJI, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if line and not line.startswith("# ") and not line.startswith("=") and not line.startswith("kaon-emoji"):
                known.add(line.split("\t")[0])
    seen = set()
    for e, _, _ in rows:
        if e not in known:
            fail(f"{e!r} is not an emoji of Kaon's emoji list: the stickers are found by its names")
        if e in seen:
            fail(f"{e!r} has two stickers")
        seen.add(e)
    return commit, rows


def catalog():
    """(release, name, sha256, bytes, count) of the app's catalog, or None when it has no pack line yet."""
    if not os.path.exists(CATALOG):
        return None
    release, pack = None, None
    with open(CATALOG, encoding="utf-8") as f:
        for line in f:
            cols = line.rstrip("\n").split("\t")
            if cols[0] == "release":
                release = cols[1]
            elif cols[0] == "pack":
                pack = cols
    if not release or not pack:
        return None
    return release, pack[2], pack[3], int(pack[4]), int(pack[5])


def archive_name(release):
    n = release.rsplit("-", 1)[1]
    return f"kaon-stickers-{PACK}-{n}.zip"


def fetch(cache, commit, path, sha):
    local = os.path.join(cache, sha + ".png")
    if os.path.exists(local):
        with open(local, "rb") as f:
            data = f.read()
    else:
        url = RAW.format(commit=commit, path=urllib.parse.quote(path))
        req = urllib.request.Request(url, headers={"User-Agent": "kaon-build"})
        with urllib.request.urlopen(req, timeout=60) as r:
            data = r.read()
    if hashlib.sha256(data).hexdigest() != sha:
        fail(f"{path} is not the pinned picture")
    if not os.path.exists(local):
        with open(local + ".tmp", "wb") as f:
            f.write(data)
        os.replace(local + ".tmp", local)
    return data


def notice(commit):
    with open(LICENCE, encoding="utf-8") as f:
        mit = f.read().strip()
    return (
        "Kaon's sticker pack: Fluent Emoji (3D) by Microsoft, from https://github.com/microsoft/fluentui-emoji at commit\n"
        f"{commit}, converted to WebP ({SIDE} x {SIDE}, quality {QUALITY}) by Kaon's tools/stickers/build_stickers.py.\n"
        "Used under the MIT License:\n\n" + mit + "\n"
    )


def build(cache):
    """The archive's bytes, made from the pinned PNGs."""
    try:
        from PIL import Image, features
    except ImportError:
        fail("Pillow is needed to build the stickers (pip install Pillow)")
    commit, rows = sources()
    os.makedirs(cache, exist_ok=True)
    index = ["kaon-stickers 1",
             f"# Fluent Emoji (3D) by Microsoft, MIT License (NOTICE.txt). {len(rows)} stickers, WebP {SIDE} x {SIDE}.",
             f"# Built with Pillow {Image.__version__}, libwebp {features.version('webp')}."]
    pictures = []
    for i, (e, path, sha) in enumerate(rows, 1):
        im = Image.open(io.BytesIO(fetch(cache, commit, path, sha)))
        im.load()
        im = im.convert("RGBA")
        if im.size != (SIDE, SIDE):
            im = im.resize((SIDE, SIDE), Image.LANCZOS)
        out = io.BytesIO()
        im.save(out, "WEBP", quality=QUALITY, method=6, exact=False)
        name = f"{i:04d}.webp"
        pictures.append((name, out.getvalue()))
        index.append(f"{name}\t{e}")
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_STORED) as z:
        def put(name, data):
            info = zipfile.ZipInfo(name, DATE)
            info.compress_type = zipfile.ZIP_STORED
            info.create_system = 3
            info.external_attr = 0o644 << 16
            z.writestr(info, data)
        put("stickers.txt", ("\n".join(index) + "\n").encode("utf-8"))
        put("NOTICE.txt", notice(commit).encode("utf-8"))
        for name, data in pictures:
            put(name, data)
    return buf.getvalue(), len(rows)


def read_back(data):
    """The archive reads as the app reads it: an index, a notice, and every listed sticker a WebP."""
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = z.namelist()
        lines = z.read("stickers.txt").decode("utf-8").split("\n")
        if lines[0] != "kaon-stickers 1":
            fail("the index does not start with its header")
        listed = [l.split("\t")[0] for l in lines[1:] if l and not l.startswith("# ")]
        if sorted(listed + ["stickers.txt", "NOTICE.txt"]) != sorted(names):
            fail("the archive holds other files than its index lists")
        for n in listed:
            b = z.read(n)
            if b[:4] != b"RIFF" or b[8:12] != b"WEBP":
                fail(f"{n} is not a WebP picture")
        return len(listed)


def write_catalog(release, name, sha, size, count):
    text = (
        "# Kaon's sticker pack, downloaded on a tap in Settings, Stickers (docs/STICKERS.md). Written by\n"
        "# tools/stickers/build_stickers.py from tools/stickers/ (never in the APK); the archive is attached to Kaon's release named\n"
        "# on the release line. The app downloads it only from that release and keeps it only if its SHA-256 is the one here. A\n"
        "# changed archive needs a new release tag (CI compares the pins with tools/downloads/manifests/<tag>.tsv).\n"
        f"release\t{release}\n"
        "# kind\tpack\tname\tsha256\tbytes\tstickers\n"
        f"pack\t{PACK}\t{name}\t{sha}\t{size}\t{count}\n"
    )
    with open(CATALOG, "w", encoding="utf-8") as f:
        f.write(text)


def committed(name):
    return os.path.join(HERE, name)


def notes(release, size, count):
    return (
        f"# Stickers ({release})\n\n"
        f"Kaon's optional sticker pack: {count} stickers from Microsoft's Fluent Emoji in 3D (MIT License, NOTICE-stickers.txt), "
        f"as WebP pictures in one archive of {size / 1e6:.1f} MB. Downloaded only when you tap Download in Settings, Stickers; the "
        "app keeps the archive only if its SHA-256 is the one compiled into it (app/src/main/assets/stickers.tsv). In Kaon Offline, "
        "pick this file in Settings, Stickers, Import.\n\nThis is a pre-release that is never marked latest: the app's update "
        "check never sees it.\n"
    )


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--cache")
    ap.add_argument("--write", action="store_true")
    ap.add_argument("--release")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--verify", action="store_true")
    ap.add_argument("--names", action="store_true")
    ap.add_argument("--stage")
    ap.add_argument("--extras")
    a = ap.parse_args()
    cat = catalog()
    if a.write:
        if not a.cache:
            fail("--write needs --cache DIR")
        release = a.release or (cat[0] if cat else "stickers-1")
        data, count = build(a.cache)
        read_back(data)
        name = archive_name(release)
        for old in os.listdir(HERE):
            if old.startswith("kaon-stickers-") and old.endswith(".zip") and old != name:
                os.remove(committed(old))
        with open(committed(name), "wb") as f:
            f.write(data)
        write_catalog(release, name, hashlib.sha256(data).hexdigest(), len(data), count)
        print(f"{name}: {count} stickers, {len(data):,} bytes")
        return 0
    if cat is None:
        fail(f"{CATALOG} has no pack yet: run --write")
    release, name, sha, size, count = cat
    path = committed(name)
    if a.check:
        if not a.cache:
            fail("--check needs --cache DIR")
        data, n = build(a.cache)
        if hashlib.sha256(data).hexdigest() != sha or len(data) != size or n != count:
            fail("a fresh build differs from the pinned archive (another Pillow or libwebp?)")
        print("the archive builds again exactly")
    if a.verify or a.stage or a.check:
        with open(path, "rb") as f:
            data = f.read()
        if hashlib.sha256(data).hexdigest() != sha or len(data) != size:
            fail(f"{path} is not the catalog's pin")
        if read_back(data) != count:
            fail("the catalog's count is not the archive's")
    if a.names:
        print(name)
    for dest in (a.stage, a.extras):
        if not dest:
            continue
        os.makedirs(dest, exist_ok=True)
        commit, _ = sources()
        with open(os.path.join(dest, "NOTICE-stickers.txt"), "w", encoding="utf-8") as f:
            f.write(notice(commit))
        with open(os.path.join(dest, "notes.md"), "w", encoding="utf-8") as f:
            f.write(notes(release, size, count))
        if dest == a.stage:
            shutil.copyfile(path, os.path.join(dest, name))
    return 0


if __name__ == "__main__":
    sys.exit(main())
