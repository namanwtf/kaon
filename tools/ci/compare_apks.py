#!/usr/bin/env python3
"""Compares two builds of the same APKs, file by file, for the reproducible-build check (docs/UPDATES.md, "Reproducible builds").

Usage: tools/ci/compare_apks.py FIRST_DIR SECOND_DIR
  Pairs the *.apk of both folders by name. Equal APKs print "same"; for an APK that differs it lists every entry that is
  missing from one build, or whose bytes, size, place, compression or date differ, and for a native library also its build id
  (when readelf is on the PATH), so the cause can be found without a diff tool. Exits 1 when anything differs.
"""
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def build_id(data):
    if not shutil.which("readelf"):
        return None
    with tempfile.NamedTemporaryFile(suffix=".so") as t:
        t.write(data)
        t.flush()
        out = subprocess.run(["readelf", "-n", t.name], capture_output=True, text=True).stdout
    for line in out.splitlines():
        if "Build ID" in line:
            return line.split(":", 1)[1].strip()
    return None


def first_difference(a, b):
    for i, (x, y) in enumerate(zip(a, b)):
        if x != y:
            return i
    return min(len(a), len(b))


def entry_differences(first, second):
    """Lines describing how the entries of two APKs differ."""
    out = []
    with zipfile.ZipFile(first) as za, zipfile.ZipFile(second) as zb:
        ia, ib = za.infolist(), zb.infolist()
        na, nb = [i.filename for i in ia], [i.filename for i in ib]
        for name in sorted(set(na) - set(nb)):
            out.append(f"  only in the first build: {name}")
        for name in sorted(set(nb) - set(na)):
            out.append(f"  only in the second build: {name}")
        if [n for n in na if n in set(nb)] != [n for n in nb if n in set(na)]:
            out.append("  the entries are in a different order")
        by_b = {i.filename: i for i in ib}
        for a in ia:
            if a.filename not in by_b:
                continue
            b = by_b[a.filename]
            notes = []
            if a.CRC != b.CRC or a.file_size != b.file_size:
                da, db = za.read(a), zb.read(b)
                notes.append(f"contents differ ({a.file_size:,} vs {b.file_size:,} bytes, first difference at byte {first_difference(da, db):,})")
                if a.filename.endswith(".so"):
                    notes.append(f"build ids {build_id(da)} vs {build_id(db)}")
            elif a.compress_size != b.compress_size or a.compress_type != b.compress_type:
                notes.append(f"compressed differently ({a.compress_size:,} vs {b.compress_size:,} bytes)")
            if a.date_time != b.date_time:
                notes.append(f"dates {a.date_time} vs {b.date_time}")
            if a.header_offset != b.header_offset and not notes:
                notes.append(f"at another place ({a.header_offset:,} vs {b.header_offset:,})")
            if notes:
                out.append(f"  {a.filename}: " + "; ".join(notes))
        if not out:
            out.append("  every entry is the same: the difference is in the zip structure or the signing block")
    return out


def main(argv):
    if len(argv) != 2:
        print(__doc__)
        return 2
    first, second = argv
    a = sorted(f for f in os.listdir(first) if f.endswith(".apk"))
    b = sorted(f for f in os.listdir(second) if f.endswith(".apk"))
    if not a:
        print(f"error: no APK in {first}", file=sys.stderr)
        return 2
    failed = False
    lines = ["| APK | SHA-256 | |", "|---|---|---|"]
    for name in sorted(set(a) | set(b)):
        if name not in a or name not in b:
            failed = True
            lines.append(f"| {name} | | only in the {'first' if name in a else 'second'} build |")
            continue
        ha, hb = sha256(os.path.join(first, name)), sha256(os.path.join(second, name))
        same = ha == hb
        failed |= not same
        lines.append(f"| {name} | `{ha}` | {'same' if same else 'DIFFERENT'} |")
        if not same:
            print(f"{name} differs:")
            print("\n".join(entry_differences(os.path.join(first, name), os.path.join(second, name))))
    report = "\n".join(lines)
    print(report)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### Reproducible build\n\n" + report + "\n")
    if failed:
        print("error: the two builds of the same commit differ (see above)", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
