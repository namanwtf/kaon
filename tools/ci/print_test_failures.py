#!/usr/bin/env python3
"""Prints every failed test of JUnit XML result files in full: the name, the whole message and stack trace, including what the
keyboard tests attach to a failure (the input view's history, the windows on screen and the recent input and ANR log lines; see
DeviceContextOnFailure.kt). Gradle's console shows only the first line of a failure, and the reports are an artifact.

usage: print_test_failures.py <file or directory>...  (directories are searched for TEST-*.xml)
Exits 0 whatever it finds: it only reports.
"""
import pathlib
import sys
import xml.etree.ElementTree as ET

MAX_LINES = 400  # per failure


def files(args):
    for a in args:
        p = pathlib.Path(a)
        if p.is_dir():
            yield from sorted(p.rglob("TEST-*.xml"))
        elif p.is_file():
            yield p


def main(argv) -> int:
    count = 0
    for f in files(argv[1:]):
        try:
            root = ET.parse(f).getroot()
        except ET.ParseError as e:
            print(f"(could not read {f}: {e})")
            continue
        for case in root.iter("testcase"):
            for kind in ("failure", "error"):
                for node in case.findall(kind):
                    count += 1
                    print(f"=== {kind}: {case.get('classname')}.{case.get('name')} ({f.name})")
                    lines = (node.text or node.get("message") or "").splitlines()
                    for line in lines[:MAX_LINES]:
                        print(line)
                    if len(lines) > MAX_LINES:
                        print(f"... ({len(lines) - MAX_LINES} more lines)")
    print(f"--- {count} failed test(s) in the result files")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
