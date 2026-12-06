#!/usr/bin/env python3
"""Prints the centre ("x y") of the first node of a `uiautomator dump` file that matches, or nothing.

usage: ui_find.py DUMP.xml (--text TEXT | --prefix TEXT | --starts TEXT | --class CLASS_SUFFIX | --desc DESC)

--text matches the whole text; --starts a text that begins with TEXT (a button whose label ends in a number from the build); --prefix a text that is TEXT or starts with "TEXT," (a Compose row whose title and summary are merged
into one node).

Used by tools/ci/minified_smoke.sh to walk Kaon's own onboarding on an emulator without any test framework.
"""
import re
import sys
import xml.etree.ElementTree as ET


def main(argv):
    if len(argv) != 4 or argv[2] not in ("--text", "--prefix", "--starts", "--class", "--desc"):
        print(__doc__, file=sys.stderr)
        return 2
    path, kind, wanted = argv[1], argv[2], argv[3]
    try:
        tree = ET.parse(path)
    except (ET.ParseError, OSError):
        return 1
    for node in tree.iter("node"):
        if kind == "--text":
            hit = node.get("text") == wanted
        elif kind == "--prefix":
            text = node.get("text") or ""
            hit = text == wanted or text.startswith(wanted + ",") or text.startswith(wanted + "\n")
        elif kind == "--starts":
            hit = (node.get("text") or "").startswith(wanted)
        elif kind == "--desc":
            hit = node.get("content-desc") == wanted
        else:
            hit = (node.get("class") or "").endswith(wanted)
        if not hit:
            continue
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds") or "")
        if not m:
            continue
        l, t, r, b = map(int, m.groups())
        print((l + r) // 2, (t + b) // 2)
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
