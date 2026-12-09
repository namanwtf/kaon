#!/usr/bin/env python3
"""Download swipes drawn by people for the real-trace swipe bench (RealTraceBench in the swipe module's tests).

Usage: fetch_real_swipes.py [--split test] [--rows 20000] [--out ~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz]

Source: the FUTO swipe-1 data set, https://huggingface.co/datasets/futo-org/swipe.futo.org (MIT licence), read through the
Hugging Face datasets-server rows API, 100 rows per request, from the start of the split. The rows are written as they come
(one JSON object per line, gzip) to a cache folder OUTSIDE the repository: the data is never committed, never bundled in an
APK and never read by the keyboard. Only the bench reads it, on the developer's machine, when KAON_SWIPE_REAL points at it.

Split: use "test" (the default). The keyboard's swipe encoder was not trained on it; "validation" (the data set's dev split)
may have been used to choose the encoder's checkpoint and "train" was trained on, so neither measures accuracy. Kaon tunes its
own parameters on "validation" (--split validation) and reports only "test".

This is a developer tool: run it by hand. It is not part of the build, the tests or CI.
"""

import argparse
import gzip
import http.client
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = "https://datasets-server.huggingface.co/rows"
DATASET = "futo-org/swipe.futo.org"
CONFIG = "swipe-1"
PAGE = 100
TRIES = 5


class FetchError(Exception):
    pass


def fetch(split, offset, length):
    query = urllib.parse.urlencode({"dataset": DATASET, "config": CONFIG, "split": split, "offset": offset, "length": length})
    req = urllib.request.Request(API + "?" + query, headers={"User-Agent": "swipe-bench-fetch"})
    for attempt in range(TRIES):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return json.load(r)
        except urllib.error.HTTPError as e:
            # a bad request, a missing split, no access: asking again changes nothing (429, too many requests, is retried)
            if 400 <= e.code < 500 and e.code != 429:
                raise FetchError(f"{API} answered {e.code} {e.reason} for split '{split}' at row {offset}") from e
            err = e
        except urllib.error.URLError as e:
            if offset == 0 and attempt == 0:
                # the very first request: no network (or no route to the host) is said at once, not after a minute of retries
                raise FetchError(f"cannot reach {API}: {e.reason}. This tool needs network access.") from e
            err = e
        except (TimeoutError, OSError, ValueError, http.client.HTTPException) as e:
            # a hiccup or a cut-off answer (IncompleteRead): wait and try again
            err = e
        if attempt == TRIES - 1:
            raise FetchError(f"giving up at row {offset} after {TRIES} tries: {err}")
        print(f"retry after {err}", file=sys.stderr)
        time.sleep(5 * (attempt + 1))
    return None


def kept_note(out):
    return " (the earlier file is kept)" if os.path.exists(out) else ""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--split", default="test")
    ap.add_argument("--rows", type=int, default=20000)
    ap.add_argument("--out", default="~/.cache/kaon-swipe/futo_swipe1_test.jsonl.gz")
    a = ap.parse_args()
    out = os.path.expanduser(a.out)
    part = out + ".part"
    os.makedirs(os.path.dirname(out) or ".", exist_ok=True)
    n = 0
    try:
        with gzip.open(part, "wt", encoding="utf-8") as f:
            while n < a.rows:
                page = fetch(a.split, n, min(PAGE, a.rows - n))
                rows = (page or {}).get("rows") or []
                if not rows:
                    break
                for r in rows:
                    f.write(json.dumps(r.get("row", r), ensure_ascii=False) + "\n")
                n += len(rows)
                print(f"{n} rows", file=sys.stderr)
        if n == 0:
            raise FetchError(f"no rows came back for split '{a.split}'")
        os.replace(part, out)
    except FetchError as e:
        sys.exit(f"fetch_real_swipes: {e}{kept_note(out)}")
    except KeyboardInterrupt:
        sys.exit(f"fetch_real_swipes: interrupted{kept_note(out)}")
    finally:
        # whatever happened, nothing half-written is left behind (a good file from an earlier run is only ever replaced whole)
        if os.path.exists(part):
            os.remove(part)
    print(f"wrote {n} rows of {DATASET} ({CONFIG}, {a.split}) to {out}")
    print(f"run: KAON_SWIPE_REAL={out} ./gradlew :swipe:test --tests '*RealTraceBench*' -i")


if __name__ == "__main__":
    main()
