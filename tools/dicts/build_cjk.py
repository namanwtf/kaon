#!/usr/bin/env python3
"""The data of the Korean, Japanese and Chinese layouts (docs/CJK.md), built from pinned open sources.

  ko  app/src/main/assets/dicts/ko.kdic   Korean words, each stored as the keys it is typed with on the 2-set layout
                                          (가방 as ㄱㅏㅂㅏㅇ), so a syllable half typed finds its words. From the Korean list
                                          of FrequencyWords (OpenSubtitles 2018 word counts, CC BY-SA 4.0).

Every source is downloaded from a pinned commit and checked against its SHA-256 before it is read; nothing else is fetched.
The files are written exactly the same way on every machine (sorted, no time stamps), so CI rebuilds them and compares.

Usage:
  python3 -I build_cjk.py [--cache DIR] [ko ...]           # writes the files (all by default)
  python3 -I build_cjk.py --check [--cache DIR] [ko ...]   # exit 1 if a committed file is not what the sources give
"""
import argparse
import hashlib
import math
import os
import sys
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "dicts")
sys.path.insert(0, HERE)
import kdic  # noqa: E402  (the KDIC writer next to this file)

RAW = "https://raw.githubusercontent.com/"

# name: (url, sha256)
SOURCES = {
    "ko_50k.txt": (RAW + "hermitdave/FrequencyWords/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018/ko/ko_50k.txt",
                   "8d00401b6728c8d6feeaa5455583c1a33408dd020aae4aa55609b25004d1d99d"),
}


def fetch(name, cache):
    url, pin = SOURCES[name]
    path = os.path.join(cache, name)
    if not os.path.isfile(path):
        os.makedirs(cache, exist_ok=True)
        tmp = path + ".part"
        with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
            while True:
                b = r.read(1 << 20)
                if not b:
                    break
                f.write(b)
        os.replace(tmp, path)
    with open(path, "rb") as f:
        data = f.read()
    got = hashlib.sha256(data).hexdigest()
    if got != pin:
        raise SystemExit("error: %s has SHA-256 %s, pinned %s (delete %s to fetch it again)" % (name, got, pin, path))
    return data


# ---- Korean ----

HANGUL_BASE = 0xAC00
INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
SPLIT = {"ㅘ": "ㅗㅏ", "ㅙ": "ㅗㅐ", "ㅚ": "ㅗㅣ", "ㅝ": "ㅜㅓ", "ㅞ": "ㅜㅔ", "ㅟ": "ㅜㅣ", "ㅢ": "ㅡㅣ",
         "ㄳ": "ㄱㅅ", "ㄵ": "ㄴㅈ", "ㄶ": "ㄴㅎ", "ㄺ": "ㄹㄱ", "ㄻ": "ㄹㅁ", "ㄼ": "ㄹㅂ", "ㄽ": "ㄹㅅ", "ㄾ": "ㄹㅌ",
         "ㄿ": "ㄹㅍ", "ㅀ": "ㄹㅎ", "ㅄ": "ㅂㅅ"}
KO_MAX_KEYS = 30  # the engine searches words of up to 38 letters (TrieSearch.MAX_DEPTH - 2); a long eojeol is rare anyway
KO_MIN_COUNT = 3


def hangul_keys(word):
    """The keys of the 2-set layout [word] is typed with (Hangul.keys in the app): 값 is ㄱㅏㅂㅅ."""
    out = []
    for c in word:
        i = ord(c) - HANGUL_BASE
        if not 0 <= i < 11172:
            return None
        out.append(INITIALS[i // 588])
        v = VOWELS[(i // 28) % 21]
        out.append(SPLIT.get(v, v))
        t = i % 28
        if t:
            f = FINALS[t - 1]
            out.append(SPLIT.get(f, f))
    return "".join(out)


def build_ko(cache):
    text = fetch("ko_50k.txt", cache).decode("utf-8")
    counts = {}
    for line in text.splitlines():
        parts = line.split(" ")
        if len(parts) != 2:
            continue
        word, n = parts[0], int(parts[1])
        if n < KO_MIN_COUNT:
            continue
        keys = hangul_keys(word)
        if keys is None or len(keys) > KO_MAX_KEYS:
            continue  # a word with anything but Hangul syllables (Latin letters, digits, a lone jamo) is left out
        counts[keys] = counts.get(keys, 0) + n
    total = sum(counts.values())
    offensive = []
    with open(os.path.join(HERE, "offensive", "ko.extra.txt"), encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                offensive.append(hangul_keys(line))
    words = []
    for keys, n in counts.items():
        zipf = math.log10(n * 1e9 / total)
        freq = max(1, min(255, int(round(zipf * 32))))
        flags = kdic.FLAG_OFFENSIVE if any(o in keys for o in offensive) else 0
        words.append((keys, freq, flags))
    return {"ko.kdic": kdic.write_kdic("ko", words)}


BUILDERS = {"ko": build_ko}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--cache", default=os.path.join(ROOT, "build", "cjk-sources"))
    ap.add_argument("langs", nargs="*", default=sorted(BUILDERS))
    args = ap.parse_args()
    bad = 0
    for lang in args.langs:
        for name, data in BUILDERS[lang](args.cache).items():
            path = os.path.join(ASSETS, name)
            if args.check:
                with open(path, "rb") as f:
                    same = f.read() == data
                print("%s %s (%d bytes)" % ("ok  " if same else "DIFF", name, len(data)))
                bad += 0 if same else 1
            else:
                with open(path, "wb") as f:
                    f.write(data)
                print("wrote %s (%d bytes)" % (name, len(data)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
