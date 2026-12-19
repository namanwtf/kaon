#!/usr/bin/env python3
"""Replay swipes recorded on a phone through the swipe benchmark and report accuracy.

Usage: replay_swipes.py FILE [--out report.md] [--check-only]

FILE is the file Kaon's settings share under "Record my swipes to improve swipe typing" (Settings, Gestures and swipe; the
format is in docs/GESTURES.md, "Recorded swipes"): a header line {"format":"kaon-swipes","version":1}, then one JSON object
per swipe. The tool checks every line, prints a summary (how many swipes, which languages and layouts, how many the phone
got wrong and the user fixed), then runs RecordedSwipeBench (the swipe module's tests) on the file with Gradle, which decodes
each stroke with the decoder of this checkout and prints top-1 and top-3 by category and the decode time.

The file holds words the user swiped: it stays on the developer's machine. It is never committed (keep it outside the
repository), never uploaded by this tool, and the bench only reads it. This is a developer tool: run it by hand from the
repository root. It is not part of the build, the tests or CI.
"""

import argparse
import collections
import json
import os
import subprocess
import sys
import tempfile

FORMAT = "kaon-swipes"
VERSION = 1
FIELDS = {"layout": str, "lang": str, "word": str, "offered": list, "keys": str, "cx": list, "cy": list, "box": list,
          "kw": (int, float), "pts": list}


class FormatError(Exception):
    pass


def check_record(obj):
    """Raises FormatError if obj is not a swipe record of the documented format."""
    if not isinstance(obj, dict):
        raise FormatError("not an object")
    for name, kind in FIELDS.items():
        if name not in obj:
            raise FormatError(f"no '{name}'")
        if not isinstance(obj[name], kind) or isinstance(obj[name], bool):
            raise FormatError(f"'{name}' has the wrong type")
    if not obj["word"]:
        raise FormatError("empty word")
    if len(obj["cx"]) != len(obj["keys"]) or len(obj["cy"]) != len(obj["keys"]):
        raise FormatError("a centre for every key is needed")
    if len(obj["box"]) != 2 or not all(isinstance(v, (int, float)) and v > 0 for v in obj["box"]):
        raise FormatError("'box' must be [width, height], both positive")
    pts = obj["pts"]
    if not pts or len(pts) % 3 != 0 or not all(isinstance(v, (int, float)) and not isinstance(v, bool) for v in pts):
        raise FormatError("'pts' must be x, y, t numbers, three per point")
    times = pts[2::3]
    if any(b < a for a, b in zip(times, times[1:])):
        raise FormatError("times must not go back")
    if not all(isinstance(w, str) for w in obj["offered"]):
        raise FormatError("'offered' must be words")


def read(path):
    """Returns the records of the file; raises FormatError with the line number on the first bad line."""
    records = []
    with open(path, encoding="utf-8") as f:
        first = f.readline()
        try:
            header = json.loads(first)
        except json.JSONDecodeError:
            raise FormatError("line 1: not the header of a file of recorded swipes")
        if not isinstance(header, dict) or header.get("format") != FORMAT:
            raise FormatError("line 1: not the header of a file of recorded swipes")
        if header.get("version") != VERSION:
            raise FormatError(f"line 1: version {header.get('version')} (this tool reads version {VERSION})")
        for i, line in enumerate(f, start=2):
            if not line.strip():
                continue
            try:
                obj = json.loads(line)
                check_record(obj)
            except (json.JSONDecodeError, FormatError) as e:
                raise FormatError(f"line {i}: {e}")
            records.append(obj)
    return records


def summary(records):
    langs = collections.Counter(r["lang"] for r in records)
    layouts = collections.Counter(r["layout"] for r in records)
    fixed = sum(1 for r in records if not r["offered"] or r["offered"][0].lower() != r["word"].lower())
    lines = [f"{len(records)} swipes", "languages: " + ", ".join(f"{k} {v}" for k, v in langs.most_common()),
             "layouts: " + ", ".join(f"{k} {v}" for k, v in layouts.most_common())]
    if records:
        lines.append(f"the phone had another word first for {fixed} ({100.0 * fixed / len(records):.1f} %): fixed by the user")
    return "\n".join(lines)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("file")
    p.add_argument("--out", help="also write the bench's report (Markdown) here")
    p.add_argument("--check-only", action="store_true", help="check the file and print the summary, do not run the bench")
    a = p.parse_args(argv)
    try:
        records = read(a.file)
    except FormatError as e:
        print(f"{a.file}: {e}", file=sys.stderr)
        return 2
    except OSError as e:
        print(f"{a.file}: {e}", file=sys.stderr)
        return 2
    print(summary(records))
    if a.check_only or not records:
        return 0
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    out = os.path.abspath(a.out) if a.out else None
    tmp = None
    if out is None:
        fd, tmp = tempfile.mkstemp(prefix="kaon-swipe-replay-", suffix=".md")
        os.close(fd)
        out = tmp
    env = dict(os.environ, KAON_SWIPE_RECORDED=os.path.abspath(a.file), KAON_SWIPE_RECORDED_OUT=out)
    cmd = [os.path.join(root, "gradlew"), "-q", ":swipe:test", "--tests", "*RecordedSwipeBench", "--rerun"]
    try:
        code = subprocess.call(cmd, cwd=root, env=env)
        if code == 0:
            with open(out, encoding="utf-8") as f:
                print(f.read())
        return code
    finally:
        if tmp:
            os.remove(tmp)


if __name__ == "__main__":
    sys.exit(main())
