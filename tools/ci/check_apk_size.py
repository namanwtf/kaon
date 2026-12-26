#!/usr/bin/env python3
"""Fails when a keyboard APK is bigger than it was in 0.1.30 plus half a megabyte.

The language packs and the translation engine are downloads (docs/MULTILANGUAGE.md, docs/TRANSLATE.md): the APK must not grow
again with data a user may never use. The limits are the sizes of the signed release APKs of v0.1.30 on GitHub plus
500,000 bytes. An unsigned APK (CI has no release key) lacks the signing block, so it is held to a limit 16 KiB lower.
What the APK is made of, and what was made smaller to give room back: docs/DECISIONS.md, "The APK's size".

Usage: tools/ci/check_apk_size.py APK...   (app-<abi>-release[-unsigned].apk, every ABI and the universal APK)
"""
import os
import re
import sys

# bytes of kaon-0.1.30-<abi>.apk as published
V0_1_30 = {
    "arm64-v8a": 41_089_588,
    "armeabi-v7a": 35_247_564,
    "x86_64": 45_183_256,
    "universal": 81_523_626,
}
ALLOWANCE = 500_000
UNSIGNED_RESERVE = 16 * 1024


def abi_of(path):
    m = re.match(r"app-(arm64-v8a|armeabi-v7a|x86_64|universal)-(release|qa)(-unsigned)?\.apk$", os.path.basename(path))
    return (m.group(1), m.group(3) is not None) if m else (None, False)


def main(paths):
    if not paths:
        print(__doc__)
        return 2
    rows, failed, seen = [], False, set()
    for p in paths:
        abi, unsigned = abi_of(p)
        if abi is None:
            print(f"error: {p} is not a keyboard APK of a split build", file=sys.stderr)
            return 2
        seen.add(abi)
        size = os.path.getsize(p)
        limit = V0_1_30[abi] + ALLOWANCE - (UNSIGNED_RESERVE if unsigned else 0)
        ok = size <= limit
        failed |= not ok
        rows.append((abi, size, limit, ok, os.path.basename(p)))
    missing = sorted(set(V0_1_30) - seen)
    lines = ["| APK | bytes | limit (0.1.30 + 0.5 MB) | room | |", "|---|---:|---:|---:|---|"]
    for abi, size, limit, ok, name in sorted(rows):
        lines.append(f"| {name} | {size:,} | {limit:,} | {limit - size:,} | {'ok' if ok else 'TOO BIG'} |")
    report = "\n".join(lines)
    print(report)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### Keyboard APK sizes\n\n" + report + "\n")
    if missing:
        print(f"error: no APK for {', '.join(missing)}", file=sys.stderr)
        return 1
    if failed:
        print("error: an APK is bigger than its 0.1.30 size plus 0.5 MB: move the new weight into a download", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
