#!/usr/bin/env python3
"""Writes the store screenshots (fastlane/metadata/android/en-US/images/phoneScreenshots) from the README's pictures.

F-Droid (and other stores that read fastlane metadata) take PNG or JPEG only, while the README's plates are WebP
(docs/images/plate-*-light.webp, built by tools/readme/make.sh from real emulator screenshots). This converts the light
plates, in the README's order, to JPEG, so the store shows the same real screenshots. Run it after tools/readme/make.sh.

Usage: tools/fastlane/make_screenshots.py [--check]
  --check: writes nothing; fails unless every screenshot is there and no stray file is.
Writing needs Pillow; --check does not.
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "docs", "images")
OUT = os.path.join(ROOT, "fastlane", "metadata", "android", "en-US", "images", "phoneScreenshots")
# The README's order (README.md, "What it does").
PLATES = ["flick", "swipe", "talk", "languages", "emoji", "learn", "yours", "split"]


def targets():
    return [(os.path.join(SRC, f"plate-{p}-light.webp"), os.path.join(OUT, f"{i}_{p}.jpg")) for i, p in enumerate(PLATES, 1)]


def main(argv):
    check = "--check" in argv
    want = targets()
    if check:
        missing = [dst for _, dst in want if not os.path.isfile(dst)]
        stray = sorted(set(os.listdir(OUT)) - {os.path.basename(dst) for _, dst in want}) if os.path.isdir(OUT) else []
        for m in missing:
            print(f"missing: {os.path.relpath(m, ROOT)} (run tools/fastlane/make_screenshots.py)", file=sys.stderr)
        for s in stray:
            print(f"stray file: {s}", file=sys.stderr)
        return 1 if missing or stray else 0
    from PIL import Image

    os.makedirs(OUT, exist_ok=True)
    for name in os.listdir(OUT):
        os.remove(os.path.join(OUT, name))
    for src, dst in want:
        # Fixed settings, no metadata: the same plate always gives the same bytes.
        Image.open(src).convert("RGB").save(dst, "JPEG", quality=88, optimize=True)
        print(f"{os.path.relpath(dst, ROOT)}: {os.path.getsize(dst):,} bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
