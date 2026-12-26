#!/usr/bin/env python3
"""Checks the store metadata that F-Droid (and other stores that read fastlane's layout) shows for Kaon.

fastlane/metadata/android/en-US/: title.txt (at most 50 characters), short_description.txt (at most 80),
full_description.txt (at most 4000), images/icon.png, at least one screenshot in images/phoneScreenshots (PNG or JPEG: F-Droid
takes no WebP), and changelogs/<versionCode>.txt of at most 500 characters. A missing changelog for the versionCode in
app/build.gradle.kts is a warning, not a failure: it is written at release time, with CHANGELOG.md.

Usage: tools/fastlane/check_metadata.py
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
META = os.path.join(ROOT, "fastlane", "metadata", "android", "en-US")
LIMITS = {"title.txt": 50, "short_description.txt": 80, "full_description.txt": 4000}
CHANGELOG_LIMIT = 500


def text(path):
    with open(path, encoding="utf-8") as f:
        return f.read().strip()


def main():
    problems, warnings = [], []
    for name, limit in LIMITS.items():
        path = os.path.join(META, name)
        if not os.path.isfile(path):
            problems.append(f"missing {name}")
            continue
        value = text(path)
        if not value:
            problems.append(f"{name} is empty")
        elif len(value) > limit:
            problems.append(f"{name} has {len(value)} characters, at most {limit}")
    if not os.path.isfile(os.path.join(META, "images", "icon.png")):
        problems.append("missing images/icon.png")
    shots = os.path.join(META, "images", "phoneScreenshots")
    files = sorted(os.listdir(shots)) if os.path.isdir(shots) else []
    if not files:
        problems.append("no screenshot in images/phoneScreenshots")
    for f in files:
        if not re.search(r"\.(png|jpe?g)$", f):
            problems.append(f"images/phoneScreenshots/{f}: F-Droid shows only PNG and JPEG")
    logs = os.path.join(META, "changelogs")
    for f in sorted(os.listdir(logs)) if os.path.isdir(logs) else []:
        if not re.fullmatch(r"\d+\.txt", f):
            problems.append(f"changelogs/{f}: name it <versionCode>.txt")
        elif len(text(os.path.join(logs, f))) > CHANGELOG_LIMIT:
            problems.append(f"changelogs/{f} is longer than {CHANGELOG_LIMIT} characters")
    m = re.search(r"versionCode\s*=\s*(\d+)", text(os.path.join(ROOT, "app", "build.gradle.kts")))
    if not m:
        problems.append("no versionCode in app/build.gradle.kts")
    elif not os.path.isfile(os.path.join(logs, f"{m.group(1)}.txt")):
        warnings.append(f"no changelogs/{m.group(1)}.txt for the current versionCode: add one at release time")
    for w in warnings:
        print(f"::warning::{w}")
    for p in problems:
        print(f"error: fastlane metadata: {p}", file=sys.stderr)
    if not problems:
        print(f"fastlane metadata ok: {len(files)} screenshots")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
