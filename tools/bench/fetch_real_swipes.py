#!/usr/bin/env python3
"""Download swipes drawn by people for the real-trace swipe bench (RealTraceBench in the swipe module's tests).

Usage: fetch_real_swipes.py [--split test] [--rows 20000] [--out ~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz]

Source: the FUTO swipe-1 data set, https://huggingface.co/datasets/futo-org/swipe.futo.org (MIT licence), read through the
Hugging Face datasets-server rows API, 100 rows per request, from the start of the split. The rows are written as they come
(one JSON object per line, gzip) to a cache folder OUTSIDE the repository: the data is never committed, never bundled in an
APK and never read by the keyboard. Only the bench reads it, on the developer's machine, when KAON_SWIPE_REAL points at it.

Split: use "test" (the default). The keyboard's swipe encoder was not trained on it; "dev" may have been used to choose the
encoder's checkpoint and "train" was trained on, so neither measures anything.

This is a developer tool: run it by hand. It is not part of the build, the tests or CI.
"""

import argparse
import gzip
import json
import os
import sys
import time
import urllib.parse
import urllib.request

API = "https://datasets-server.huggingface.co/rows"
DATASET = "futo-org/swipe.futo.org"
CONFIG = "swipe-1"
PAGE = 100


def fetch(split, offset, length):
    query = urllib.parse.urlencode({"dataset": DATASET, "config": CONFIG, "split": split, "offset": offset, "length": length})
    req = urllib.request.Request(API + "?" + query, headers={"User-Agent": "swipe-bench-fetch"})
    for attempt in range(5):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return json.load(r)
        except Exception as e:  # rate limits and hiccups: wait and try again
            if attempt == 4:
                raise
            print(f"retry after {e}", file=sys.stderr)
            time.sleep(5 * (attempt + 1))
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--split", default="test")
    ap.add_argument("--rows", type=int, default=20000)
    ap.add_argument("--out", default="~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz")
    a = ap.parse_args()
    out = os.path.expanduser(a.out)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    n = 0
    with gzip.open(out + ".part", "wt", encoding="utf-8") as f:
        while n < a.rows:
            page = fetch(a.split, n, min(PAGE, a.rows - n))
            rows = (page or {}).get("rows") or []
            if not rows:
                break
            for r in rows:
                f.write(json.dumps(r.get("row", r), ensure_ascii=False) + "\n")
            n += len(rows)
            print(f"{n} rows", file=sys.stderr)
    os.replace(out + ".part", out)
    print(f"wrote {n} rows of {DATASET} ({CONFIG}, {a.split}) to {out}")
    print(f"run: KAON_SWIPE_REAL={out} ./gradlew :swipe:test --tests '*RealTraceBench*' -i")


if __name__ == "__main__":
    main()
